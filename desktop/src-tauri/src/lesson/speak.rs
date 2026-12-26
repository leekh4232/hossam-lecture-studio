//! A sentence of a draft said by the computer (docs/VOICE.md 「받아쓰기로
//! 확인」): made up to three times, until what is heard in it is what it was
//! to say. The best of them is the sentence's voice, and one that never was
//! is told of for the user to listen to.

use std::path::{Path, PathBuf};

use serde::Serialize;
use tauri::{AppHandle, State};

use super::voice::{doubt_of, made, part_of, parts, samples_of, voice_in, Part, Sentence, Wrong};
use super::within;
use crate::awake::Awake;
use crate::files::{self, Picked};
use crate::record::{free_space, DISK_LEFT};
use crate::speech::tool::{Speaking, Tool, Voice};
use crate::store::Store;

/// Where a sentence is made, until the best of it is known.
const TAKES: &str = "takes";
const TRIES: usize = 3;
/// How much of what is heard is what was to be said, at least.
const ALIKE: f32 = 0.8;

/// How long `say` may be, in seconds: some 1.6 times the slowest that was right among those measured.
fn longest(say: &str) -> f32 {
    // a letter or a digit is read by its name
    let weight = |c: char| match c {
        _ if c.is_ascii_alphanumeric() => 3,
        _ => c.is_alphanumeric().into(),
    };
    4.0 + 0.4 * say.chars().map(weight).sum::<u32>() as f32
}

// ---------- what is heard ----------

const DIGITS: [char; 10] = ['영', '일', '이', '삼', '사', '오', '육', '칠', '팔', '구'];

/// The number `digits` as it is read; one too long or with a zero first by its digits.
fn read(digits: &str) -> String {
    let by_digits = || {
        let each = digits.chars().filter_map(|c| c.to_digit(10));
        each.map(|digit| DIGITS[digit as usize]).collect()
    };
    if digits.len() > 12 || digits.starts_with('0') {
        return by_digits();
    }
    let digits: Vec<usize> = digits.bytes().map(|b| usize::from(b - b'0')).collect();
    let mut said = String::new();
    let mut group = false;
    for (i, &digit) in digits.iter().enumerate() {
        let place = digits.len() - 1 - i;
        if digit > 0 {
            group = true;
            // 십, 백 and 천 without a one, and 만 when it is all there is
            let unit = [None, Some('십'), Some('백'), Some('천')][place % 4];
            let bare = digit == 1 && (unit.is_some() || place == 4 && i == 0);
            said.extend((!bare).then_some(DIGITS[digit]));
            said.extend(unit);
        }
        if place.is_multiple_of(4) && std::mem::take(&mut group) {
            said.extend([None, Some('만'), Some('억')][place / 4]);
        }
    }
    said
}

/// `text` as it sounds, near enough: its letters alone, the numbers read.
fn plain(text: &str) -> Vec<char> {
    let text: Vec<char> = text.to_lowercase().chars().collect();
    let digit = |i: usize| text.get(i).is_some_and(char::is_ascii_digit);
    let mut said = Vec::new();
    let mut i = 0;
    while i < text.len() {
        if digit(i) {
            let mut number = String::new();
            while digit(i) || text.get(i) == Some(&',') && digit(i + 1) {
                number.extend(text[i].is_ascii_digit().then_some(text[i]));
                i += 1;
            }
            said.extend(read(&number).chars());
            if text.get(i) == Some(&'.') && digit(i + 1) {
                said.push('점');
                i += 1;
                while digit(i) {
                    said.extend(text[i].to_digit(10).map(|digit| DIGITS[digit as usize]));
                    i += 1;
                }
            }
            continue;
        }
        match text[i] {
            '%' => said.extend("퍼센트".chars()),
            c if c.is_alphanumeric() => said.push(c),
            _ => {}
        }
        i += 1;
    }
    said
}

/// How much of `a` and `b` is the same, 0 to 1: what is left of the longer by the changes from one to the other.
fn alike(a: &str, b: &str) -> f32 {
    let (a, b) = (plain(a), plain(b));
    let mut row: Vec<usize> = (0..=b.len()).collect();
    for (i, x) in a.iter().enumerate() {
        let mut corner = std::mem::replace(&mut row[0], i + 1);
        for (j, y) in b.iter().enumerate() {
            let changed = corner + usize::from(x != y);
            corner = row[j + 1];
            row[j + 1] = changed.min(corner + 1).min(row[j] + 1);
        }
    }
    1.0 - row[b.len()] as f32 / a.len().max(b.len()).max(1) as f32
}

// ---------- making it ----------

/// One that can be heard, and how much of it is what was to be said.
struct Take {
    file: PathBuf,
    heard: String,
    alike: f32,
}

/// Has `speaking` say `say`, shown as `text`, in `folder` until it is right:
/// the best of what came, none when all went wrong. An outer none when stopped.
fn takes(
    speaking: &mut Speaking,
    say: &str,
    text: &str,
    folder: &Path,
) -> Result<Option<Option<Take>>, String> {
    let mut best: Option<Take> = None;
    for i in 0..TRIES {
        let file = folder.join(format!("{i}.wav"));
        let Some(said) = speaking.say(say, longest(say), &file)? else {
            return Ok(None);
        };
        let Some(heard) = said.heard.filter(|_| !said.endless) else {
            continue;
        };
        let sound = samples_of(&file).map_err(|e| e.to_string())?;
        if voice_in(&sound).2 == Some(Wrong::Empty) {
            continue;
        }
        let alike = alike(&heard, say).max(alike(&heard, text));
        if best.as_ref().is_none_or(|best| best.alike < alike) {
            best = Some(Take { file, heard, alike });
        }
        if alike > ALIKE {
            break;
        }
    }
    Ok(Some(best))
}

/// What came of a sentence: `part` is none when nothing of it could be used, and the one before stays.
#[derive(Serialize)]
pub struct Spoke {
    stopped: bool,
    part: Option<Part>,
}

/// Makes the voice of `sentence`, shown as `text`, of the draft at `path`.
#[tauri::command(async)]
#[allow(clippy::too_many_arguments)]
pub fn voice_say(
    app: AppHandle,
    path: PathBuf,
    sentence: Sentence,
    text: String,
    voice: Voice,
    tool: State<Tool>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Spoke, String> {
    picked.check(&store, &path)?;
    let parts = made(parts(&path)?)?;
    if free_space(&parts).is_some_and(|free| free < DISK_LEFT * 2) {
        return Err("강의 폴더의 디스크 공간이 1GB보다 적어 음성을 만들 수 없습니다".into());
    }
    let mut speaking = tool.speak(&app, voice)?;
    let _awake = Awake::keep(&app);
    let kind = voice.kind(&app).ok_or(crate::speech::own::NONE)?;
    let folder = made(parts.join(TAKES))?;
    let spoke = takes(&mut speaking, &sentence.say, &text, &folder).and_then(|best| {
        let Some(best) = best else {
            return Ok(Spoke {
                stopped: true,
                part: None,
            });
        };
        let Some(Take { file, heard, alike }) = best else {
            return Ok(Spoke {
                stopped: false,
                part: None,
            });
        };
        let name = sentence.name(&kind);
        let why = |e: std::io::Error| format!("음성을 저장하지 못했습니다: {e}");
        let doubt = doubt_of(&parts, &name);
        if alike > ALIKE {
            files::rename(&file, &parts.join(&name)).map_err(why)?;
            let _ = std::fs::remove_file(doubt);
        } else {
            // before it, so that it is never there without
            files::replace(&doubt, |out| {
                serde_json::to_writer(out, &heard).map_err(Into::into)
            })
            .map_err(why)?;
            files::rename(&file, &parts.join(&name)).map_err(why)?;
        }
        Ok(Spoke {
            stopped: false,
            part: part_of(&parts, &name),
        })
    });
    let _ = std::fs::remove_dir_all(folder);
    spoke
}

/// Ends what is being made, and lets go of the memory it takes.
#[tauri::command(async)]
pub fn voice_say_stop(tool: State<Tool>) {
    tool.stop();
}

/// Takes the voice `file` of the draft at `path`, which the user listened to, as it is.
#[tauri::command(async)]
pub fn voice_accept(
    path: PathBuf,
    file: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Option<Part>, String> {
    picked.check(&store, &path)?;
    let parts = parts(&path)?;
    let file = within(&file)?;
    let name = file.file_name().and_then(|name| name.to_str());
    let name = name.ok_or("음성 파일의 이름이 없습니다")?;
    let _ = std::fs::remove_file(doubt_of(&parts, name));
    Ok(part_of(&parts, name))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_numbers_as_they_are_said() {
        for (number, said) in [
            ("0", "영"),
            ("10", "십"),
            ("68", "육십팔"),
            ("111", "백십일"),
            ("2026", "이천이십육"),
            ("10000", "만"),
            ("15000", "만오천"),
            ("210003", "이십일만삼"),
            ("100000000", "일억"),
            ("007", "영영칠"),
            ("1234567890123", "일이삼사오육칠팔구영일이삼"),
        ] {
            assert_eq!(read(number), said, "{number}");
        }
        let plain = |text| plain(text).into_iter().collect::<String>();
        assert_eq!(plain("약 1,200명, 3.14%!"), "약천이백명삼점일사퍼센트");
        assert_eq!(plain("AI, 그리고 「R」."), "ai그리고r");
    }

    #[test]
    fn tells_how_much_is_the_same() {
        assert_eq!(alike("약 68%의 값이", "약 육십팔 퍼센트의 값이."), 1.0);
        assert_eq!(alike("", ""), 1.0);
        assert_eq!(alike("", "안녕"), 0.0);
        // one of ten changed, and one more
        assert!((alike("가나다라마바사아자차", "가나다라마바사아자카") - 0.9).abs() < 1e-6);
        assert!((alike("가나다라마바사아자", "가나다라마바사아자차") - 0.9).abs() < 1e-6);
        assert!(alike("전혀 다른 말입니다", "평균은 값을 모두 더한 것") < 0.4);
    }

    #[test]
    fn a_longer_sentence_may_last_longer() {
        assert_eq!(longest("네."), 4.4);
        assert_eq!(longest("AI"), 6.4);
    }
}
