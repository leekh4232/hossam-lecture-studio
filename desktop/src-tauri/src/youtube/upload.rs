//! One lecture's video going to YouTube (docs/YOUTUBE.md 「올리기」). It goes
//! as private, then its cover and subtitles, and only then becomes what the
//! user picked. What was done is kept in the app's data folder, so that it
//! goes on after it stopped and no lecture goes twice; the address to go on
//! at, which lets one upload, in the system's store of credentials.

use std::collections::HashMap;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::time::Duration;

use reqwest::Method;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};

use super::google::{fields, Answer, Call, Channel, Fail, Google, Job};
use crate::credential::{self, random_hex, Place};
use crate::files;
use crate::lesson::approve::{hex, kept};
use crate::lesson::{finish, Made};

/// The folder of what was uploaded in the app's data folder.
const FOLDER: &str = "uploads";
const VIDEOS: &str = "https://youtube.googleapis.com/youtube/v3/videos";
const UPLOADS: &str = "https://youtube.googleapis.com/upload/youtube/v3/";
/// Where an upload may go on: the token goes to no other address.
const GOES_ON_AT: [&str; 2] = [
    "https://youtube.googleapis.com/upload/",
    "https://www.googleapis.com/upload/",
];
/// How much of the video goes at once, a multiple of the 256 KiB YouTube asks for.
const PART: u64 = if cfg!(test) { 256 } else { 8 * 1024 * 1024 };
const PART_WITHIN: Duration = Duration::from_secs(600);
/// How often in a row something is tried again, and the first and longest wait before it.
const TRIES: u32 = 8;
const FIRST_WAIT: Duration = Duration::from_millis(if cfg!(test) { 1 } else { 1000 });
const LONGEST_WAIT: Duration = Duration::from_secs(60);
/// What YouTube takes, in the UTF-16 units that about.ts counts.
const MOST_TITLE: usize = 100;
const MOST_DESCRIPTION: usize = 5000;

const CHANGED: Fail = Fail::Say("올리는 도중에 영상이나 자료, 강의가 바뀌어 멈췄습니다. 유튜브에는 영상이 생기지 않았습니다. 완성본 확인 화면에서 다시 보고 승인하세요.");
const MAYBE: &str = "지난번에 영상의 끝까지 보냈지만 유튜브의 답을 받지 못했습니다. 이미 올라갔을 수 있습니다. 유튜브 스튜디오에서 같은 영상이 없는지 먼저 확인하세요. 없으면 처음부터 올립니다.";

/// The word here for a cover that the channel may not have, which YouTube calls as it does all it forbids.
pub const COVER_FORBIDDEN: &str = "coverForbidden";

/// Who can see a video, from the most closed.
#[derive(Clone, Copy, PartialEq, PartialOrd, Serialize, Deserialize, Debug)]
#[serde(rename_all = "lowercase")]
pub enum Privacy {
    Private,
    Unlisted,
    Public,
}

/// What was done of an upload.
#[derive(Clone, Serialize, Deserialize, Debug)]
pub struct Record {
    path: PathBuf,
    /// The SHA-256 of the video.
    hash: String,
    /// The seal of all that was approved, as it began.
    files: String,
    channel: Channel,
    /// What the user picked, which the video becomes last.
    privacy: Privacy,
    /// How much YouTube has, of how much.
    sent: u64,
    size: u64,
    /// The last part went out and no answer to it came yet.
    maybe: bool,
    /// The video's id, once YouTube has it whole.
    pub video: Option<String>,
    /// It was seen to be private after it went.
    checked: bool,
    /// Whether they are done; none where there is none.
    cover: Option<bool>,
    subtitles: Option<bool>,
    /// YouTube was told to make it what the user picked, which may have been done.
    asked: bool,
    /// It is what the user picked.
    shown: bool,
}

impl Record {
    /// What its file and its place are named by: a lecture goes once to each channel.
    fn key(&self) -> PathBuf {
        self.path.join(&self.channel.id)
    }

    /// Its name in the store of credentials, and in a question about it.
    fn name(&self) -> String {
        hex(&Sha256::digest(self.key().to_string_lossy().as_bytes()))
    }

    fn done(&self) -> bool {
        self.checked && self.shown && self.cover != Some(false) && self.subtitles != Some(false)
    }
}

/// What the user pressed for, as the window showed it.
#[derive(Deserialize)]
pub struct Wish {
    /// The seal of what was shown.
    pub files: String,
    /// The channel's id.
    pub channel: String,
    pub privacy: Privacy,
    /// The uploads, by their names, that the user was asked about and said to go on.
    pub anew: Vec<String>,
    /// To become what was picked without the cover or the subtitles that failed.
    pub without: bool,
}

/// How far it is, for the window.
#[derive(Clone, Serialize, Debug, PartialEq)]
pub struct Step {
    pub text: &'static str,
    /// The part of the video that is there, from 0 to 1.
    pub part: Option<f64>,
}

/// How an upload ended whose video is there.
#[derive(Debug, Default)]
pub struct Outcome {
    /// What of it was not done, and why.
    pub failed: Vec<(&'static str, Fail)>,
    /// What the user has to know besides.
    pub told: Vec<String>,
}

// ---------- what is kept ----------

fn write(root: &Path, record: &Record) -> Result<(), Fail> {
    let bytes = serde_json::to_vec(record).unwrap_or_default();
    std::fs::create_dir_all(root.join(FOLDER))
        .and_then(|()| {
            files::replace(&kept(root, FOLDER, &record.key()), |out| {
                out.write_all(&bytes)
            })
        })
        .map_err(|_| {
            Fail::Say("올린 기록을 적어 두지 못해 멈췄습니다. 디스크에 빈 곳이 있는지 확인하세요.")
        })
}

fn records(root: &Path) -> Vec<Record> {
    let folder = std::fs::read_dir(root.join(FOLDER));
    let files = folder.into_iter().flatten().flatten();
    let read =
        |file: std::fs::DirEntry| serde_json::from_slice(&std::fs::read(file.path()).ok()?).ok();
    files.filter_map(read).collect()
}

/// The upload of the lecture at `path`, to `channel` rather than to another.
pub fn record(root: &Path, path: &Path, channel: Option<&Channel>) -> Option<Record> {
    let path = files::real(path);
    let own = records(root)
        .into_iter()
        .filter(|record| record.path == path);
    own.max_by_key(|record| channel.is_some_and(|channel| channel.id == record.channel.id))
}

/// Forgets the upload of `record`, on this computer alone.
fn forget(root: &Path, record: &Record) {
    let _ = credential::delete(&place(record));
    let _ = std::fs::remove_file(kept(root, FOLDER, &record.key()));
}

/// Forgets where uploads go on, with the connection.
pub fn forget_places(root: &Path) {
    for record in records(root) {
        let _ = credential::delete(&place(&record));
    }
}

/// Whether to send again what may be there already.
fn maybe(record: &Record) -> Fail {
    Fail::Ask {
        about: record.name(),
        why: MAYBE.into(),
    }
}

/// The place of the address where the upload of `record` goes on.
fn place(record: &Record) -> Place {
    Place {
        service: format!("kr.hossam.lecturestudio.desktop.youtube.{}", record.name()).into(),
        account: "upload",
    }
}

// ---------- what goes ----------

/// What was approved, read to be sent: the texts whole, and the video as the
/// hashes of its parts, each of which is looked at again before it goes.
struct Goods {
    made: Made,
    files: String,
    title: String,
    description: String,
    cover: Option<Vec<u8>>,
    subtitles: Option<Vec<u8>>,
    hash: String,
    size: u64,
    parts: Vec<Vec<u8>>,
}

/// The title and the description of the file's `text` (readAbout of about.ts).
pub fn about_of(text: &str) -> (String, String) {
    let text = text.trim_start_matches('\u{feff}').replace("\r\n", "\n");
    let (title, rest) = text.split_once('\n').unwrap_or((&text, ""));
    let rest = match rest.split_once('\n') {
        Some((blank, rest)) if blank.trim().is_empty() => rest,
        None if rest.trim().is_empty() => "",
        _ => rest,
    };
    (title.trim().into(), rest.trim_end().into())
}

/// The language of the subtitles `srt`, by its letters, and its name.
pub fn language_of(srt: &str) -> (&'static str, &'static str) {
    let has = |from: char, to: char| srt.chars().any(|c| (from..=to).contains(&c));
    if has('가', '힣') {
        ("ko", "한국어")
    } else if has('ぁ', 'ヿ') {
        ("ja", "일본어")
    } else if has('一', '鿿') {
        ("zh", "중국어")
    } else {
        ("en", "영어")
    }
}

impl Goods {
    fn read(root: &Path, path: &Path, wish: &Wish, job: &Job) -> Result<Self, Fail> {
        let (made, files) = finish::approved(root, path).map_err(Fail::Words)?;
        if files != wish.files {
            return Err(Fail::Say("이 창을 연 뒤에 영상이나 자료를 다시 승인했습니다. 바뀐 제목을 확인하고 다시 누르세요."));
        }
        let unread = |_| Fail::Say("영상이나 자료 파일을 읽지 못했습니다.");
        let (mut read, mut hashes) = (HashMap::new(), Vec::new());
        let (mut hash, mut size, mut parts) = (String::new(), 0, Vec::new());
        for file in made.all() {
            if file != made.video {
                let bytes = std::fs::read(file).map_err(unread)?;
                hashes.push(hex(&Sha256::digest(&bytes)));
                read.insert(file.to_path_buf(), bytes);
                continue;
            }
            let (mut video, mut whole) = (File::open(file).map_err(unread)?, Sha256::new());
            loop {
                job.check()?;
                let mut part = Vec::new();
                let got = Read::by_ref(&mut video).take(PART).read_to_end(&mut part);
                if got.map_err(unread)? == 0 {
                    break;
                }
                size += part.len() as u64;
                whole.update(&part);
                parts.push(Sha256::digest(&part).to_vec());
            }
            hash = hex(&whole.finalize());
            hashes.push(hash.clone());
        }
        // read once more since it was found approved
        if finish::seal_of(&hashes) != files {
            return Err(CHANGED);
        }
        let mut take = |file: &Option<PathBuf>| file.as_ref().and_then(|file| read.remove(file));
        let about = take(&made.about).unwrap_or_default();
        let (title, description) = about_of(&String::from_utf8_lossy(&about));
        let long = |text: &str, most| text.encode_utf16().count() > most;
        if title.is_empty()
            || long(&title, MOST_TITLE)
            || long(&description, MOST_DESCRIPTION)
            || [&title, &description]
                .iter()
                .any(|text| text.contains(['<', '>']))
        {
            return Err(Fail::Say("제목이나 설명에 유튜브가 받지 않는 글이 있습니다. 완성본 확인 화면에서 고치고 다시 승인하세요."));
        }
        Ok(Self {
            title,
            description,
            cover: take(&made.cover),
            subtitles: take(&made.subtitles),
            files,
            hash,
            size,
            parts,
            made,
        })
    }

    /// The bytes of the video from `at` to the end of the part it is in, when
    /// that part is still what was approved.
    fn part(&self, at: u64) -> Result<Vec<u8>, Fail> {
        let begins = at / PART * PART;
        let mut part = Vec::new();
        File::open(&self.made.video)
            .and_then(|mut video| {
                video.seek(SeekFrom::Start(begins))?;
                video.take(PART).read_to_end(&mut part)
            })
            .map_err(|_| CHANGED)?;
        if self.parts.get((at / PART) as usize) != Some(&Sha256::digest(&part).to_vec()) {
            return Err(CHANGED);
        }
        Ok(part.split_off((at - begins) as usize))
    }
}

// ---------- the upload ----------

/// One upload, with what it is told by.
pub struct Upload<'a> {
    pub google: &'a Google,
    pub root: &'a Path,
    pub path: &'a Path,
    pub job: &'a Job,
    pub tell: &'a dyn Fn(Step),
}

impl Upload<'_> {
    fn say(&self, text: &'static str) {
        (self.tell)(Step { text, part: None });
    }

    fn api<'a>(&self, call: impl Fn() -> Call<'a>) -> Result<Answer, Fail> {
        self.google.api(call, self.job)
    }

    /// Does `ask` until it is answered, some times and with longer waits.
    fn patiently<T>(&self, ask: impl Fn() -> Result<T, Fail>) -> Result<T, Fail> {
        let mut tries = 0;
        loop {
            match ask() {
                Err(Fail::Unreachable) if tries < TRIES / 2 => tries += 1,
                answer => return answer,
            }
            self.job.wait(wait_of(tries))?;
        }
    }

    /// Does what is left of what the user pressed for.
    pub fn go(&self, wish: &Wish) -> Result<Outcome, Fail> {
        self.say("승인한 파일을 확인하는 중입니다…");
        let path = files::real(self.path);
        let looked = finish::glance(self.root, &path).map_err(Fail::Words)?;
        let goods = Goods::read(self.root, &path, wish, self.job)?;
        let channel = self.patiently(|| self.google.channel(self.job))?;
        let channel = channel
            .filter(|channel| channel.id == wish.channel)
            .ok_or(Fail::Say(
                "연결된 채널이 바뀌었습니다. 채널 이름을 확인하고 다시 누르세요.",
            ))?;
        let mut record = match self.begun(&path, &goods, &channel, wish)? {
            Some(record) => record,
            None => Record {
                path,
                hash: goods.hash.clone(),
                files: goods.files.clone(),
                channel,
                privacy: wish.privacy,
                sent: 0,
                size: goods.size,
                maybe: false,
                video: None,
                checked: false,
                cover: goods.cover.as_ref().map(|_| false),
                subtitles: goods.subtitles.as_ref().map(|_| false),
                asked: false,
                shown: false,
            },
        };
        if record.video.is_none() {
            record.privacy = wish.privacy;
            self.video(&goods, &mut record, looked)?;
        }
        self.rest(&goods, &mut record, wish.without)
    }

    /// The upload that goes on; none to begin anew, or why neither.
    fn begun(
        &self,
        path: &Path,
        goods: &Goods,
        channel: &Channel,
        wish: &Wish,
    ) -> Result<Option<Record>, Fail> {
        // of this lecture, or of the same video in another place
        let of = |record: &Record| record.path == path || record.hash == goods.hash;
        let mut all: Vec<_> = records(self.root).into_iter().filter(of).collect();
        let is_here = |record: &Record| record.channel.id == channel.id;
        // of this channel first, and there what it has: it is not asked of
        // another channel for what is left to do here
        all.sort_by_key(|record| (!is_here(record), record.video.is_none()));
        let mut over = Vec::new();
        for record in all {
            let (here, own) = (is_here(&record), record.path == path);
            let answered = wish.anew.contains(&record.name());
            if !here {
                if (record.video.is_some() || record.maybe) && !answered {
                    let went = if record.video.is_some() {
                        "이미 올렸습니다"
                    } else {
                        "이미 올라갔을 수 있습니다"
                    };
                    return Err(Fail::Ask {
                        about: record.name(),
                        why: format!(
                            "이 강의는 다른 채널 「{}」에 {went}. 지금 연결된 「{}」 채널에도 올릴까요?",
                            record.channel.title, channel.title
                        ),
                    });
                }
            } else if let Some(video) = &record.video {
                if self.status(video)?.is_none() {
                    // the user removed it on YouTube
                    forget(self.root, &record);
                } else if own && record.hash == goods.hash && !record.done() {
                    return Ok(Some(record));
                } else {
                    return Err(Fail::Say("이미 이 채널에 올린 강의입니다. 새로 올리려면 유튜브 스튜디오에서 앞의 영상을 먼저 지우세요."));
                }
            } else if own && record.files == goods.files && !(record.maybe && answered) {
                return Ok(Some(record));
            } else if record.maybe && !answered {
                return Err(maybe(&record));
            } else if own {
                over.push(record);
            }
        }
        // only now that nothing is left to ask
        for record in &over {
            forget(self.root, record);
        }
        Ok(None)
    }

    /// Sends the video, from where it stopped.
    fn video(&self, goods: &Goods, record: &mut Record, mut looked: String) -> Result<(), Fail> {
        let place = place(record);
        // twice, as an address that ended has the video begin anew
        for _ in 0..2 {
            // begun anew instead of an address not read, the video would go up twice
            let kept = if record.sent > 0 || record.maybe {
                credential::load(&place).map_err(|_| UNREAD)?
            } else {
                None
            };
            let (address, goes_on) = match kept {
                Some(address) => (address, true),
                None if record.maybe => return Err(maybe(record)),
                None => (self.begin(goods)?, false),
            };
            if !goes_on {
                record.sent = 0;
                write(self.root, record)?;
                credential::save(&place, &address).map_err(|_| {
                    Fail::Say("이 컴퓨터의 자격 증명 저장소를 쓸 수 없어 올리지 않았습니다.")
                })?;
            }
            let sent = self.send(goods, record, &address, goes_on, &mut looked);
            if sent == Err(CHANGED) {
                forget(self.root, record);
            }
            if let Some(video) = sent? {
                record.video = Some(video);
                write(self.root, record)?;
                let _ = credential::delete(&place);
                return Ok(());
            }
            let _ = credential::delete(&place);
        }
        Err(Fail::Unreachable)
    }

    /// Tells YouTube of the video to come; where to send it.
    fn begin(&self, goods: &Goods) -> Result<String, Fail> {
        let body = json!({
            "snippet": { "title": goods.title, "description": goods.description },
            // left out, the video would be public
            "status": { "privacyStatus": Privacy::Private },
        });
        let url = format!("{UPLOADS}videos?uploadType=resumable&part=snippet,status");
        let answer = self.patiently(|| {
            self.api(|| Call {
                method: Method::POST,
                headers: vec![
                    ("content-type", "application/json; charset=UTF-8".into()),
                    ("x-upload-content-type", "video/mp4".into()),
                    ("x-upload-content-length", goods.size.to_string()),
                ],
                body: body.to_string().into_bytes(),
                ..Call::get(&url)
            })?
            .done()
        })?;
        let address = answer
            .headers
            .get("location")
            .and_then(|at| at.to_str().ok());
        address
            .filter(|at| GOES_ON_AT.iter().any(|google| at.starts_with(google)))
            .map(str::to_string)
            .ok_or(Fail::Unreachable)
    }

    /// Sends the parts to `address`; the video's id, or none when the address has ended.
    fn send(
        &self,
        goods: &Goods,
        record: &mut Record,
        address: &str,
        goes_on: bool,
        looked: &mut String,
    ) -> Result<Option<String>, Fail> {
        let size = goods.size;
        // where to go on; none to ask YouTube how much it has
        let mut next = (!goes_on).then_some(0);
        let mut tries = 0;
        loop {
            let (body, range) = match next {
                None => (Vec::new(), format!("bytes */{size}")),
                Some(at) => {
                    self.still(goods, looked)?;
                    let part = goods.part(at)?;
                    let end = at + part.len() as u64;
                    if end == size {
                        record.maybe = true;
                        write(self.root, record)?;
                    }
                    let part_of = Some(at as f64 / size as f64);
                    (self.tell)(Step {
                        text: "영상을 올리는 중입니다…",
                        part: part_of,
                    });
                    (part, format!("bytes {at}-{}/{size}", end - 1))
                }
            };
            let answer = self.api(|| Call {
                method: Method::PUT,
                headers: vec![("content-range", range.clone())],
                body: body.clone(),
                within: PART_WITHIN,
                ..Call::get(address)
            });
            let has = match answer {
                Ok(answer) if matches!(answer.status, 200 | 201) => {
                    let video = answer.json()["id"].as_str().map(str::to_string);
                    return match video.filter(|id| is_id(id)) {
                        Some(video) => Ok(Some(video)),
                        None => Err(maybe(record)),
                    };
                }
                Ok(answer) if answer.status == 308 => Some(has_of(&answer).min(size)),
                Ok(answer) if matches!(answer.status, 404 | 410) => return Ok(None),
                Ok(answer) => match answer.done() {
                    Err(Fail::Unreachable) | Ok(_) => None,
                    Err(fail) => {
                        // refused, so that no video was made of it
                        record.maybe = false;
                        write(self.root, record)?;
                        return Err(fail);
                    }
                },
                Err(Fail::Unreachable) => None,
                Err(fail) => return Err(fail),
            };
            let was = next;
            next = has.filter(|has| *has < size);
            if let Some(has) = has {
                // not whole there, so that no video was made of it yet
                record.maybe = has == size;
                record.sent = has;
                write(self.root, record)?;
            }
            match (was, next) {
                (None, Some(_)) => continue,
                (Some(at), Some(has)) if has > at => {
                    tries = 0;
                    continue;
                }
                _ => {}
            }
            tries += 1;
            if tries > TRIES {
                return Err(Fail::Unreachable);
            }
            (self.tell)(Step {
                text: "인터넷 연결이나 유튜브의 답을 기다리는 중입니다…",
                part: Some(record.sent as f64 / size as f64),
            });
            self.job.wait(wait_of(tries))?;
        }
    }

    /// An error once the lecture, or anything made of it, is not what was
    /// approved any more. Read whole only when a file was written since.
    fn still(&self, goods: &Goods, looked: &mut String) -> Result<(), Fail> {
        let now = finish::glance(self.root, self.path).map_err(|_| CHANGED)?;
        if now != *looked {
            match finish::approved(self.root, self.path) {
                Ok((_, files)) if files == goods.files => *looked = now,
                _ => return Err(CHANGED),
            }
        }
        Ok(())
    }

    /// What comes after the video: that it is private, its cover, its
    /// subtitles, and last what the user picked.
    fn rest(&self, goods: &Goods, record: &mut Record, without: bool) -> Result<Outcome, Fail> {
        let mut outcome = Outcome::default();
        let video = record.video.clone().unwrap_or_default();
        if !record.checked {
            self.say("비공개로 올라갔는지 확인하는 중입니다…");
            if self.settle(&video, Privacy::Private)? > Privacy::Private {
                outcome.told.push("비공개로 올렸는데 유튜브에 더 공개된 상태로 올라가 바로 비공개로 바꾸었습니다.".into());
            }
            record.checked = true;
            write(self.root, record)?;
        }
        if let (Some(false), Some(cover)) = (record.cover, &goods.cover) {
            self.say("표지를 올리는 중입니다…");
            match self.patiently(|| self.cover(&video, cover)) {
                Ok(()) => record.cover = Some(true),
                Err(fail @ (Fail::Stopped | Fail::SignedOut)) => return Err(fail),
                Err(fail) => outcome.failed.push(("표지", fail)),
            }
            write(self.root, record)?;
        }
        if let (Some(false), Some(srt)) = (record.subtitles, &goods.subtitles) {
            self.say("자막을 올리는 중입니다…");
            match self.patiently(|| self.subtitles(&video, srt)) {
                Ok(()) => record.subtitles = Some(true),
                Err(fail @ (Fail::Stopped | Fail::SignedOut)) => return Err(fail),
                Err(fail) => outcome.failed.push(("자막", fail)),
            }
            write(self.root, record)?;
        }
        if !record.shown
            && (record.privacy == Privacy::Private || outcome.failed.is_empty() || without)
        {
            self.say("공개 상태를 확인하는 중입니다…");
            match self.show(&video, record) {
                Ok(told) => {
                    outcome.told.extend(told);
                    record.shown = true;
                    write(self.root, record)?;
                }
                Err(fail @ (Fail::Stopped | Fail::SignedOut)) => return Err(fail),
                Err(fail) => outcome.failed.push(("공개 상태", fail)),
            }
        }
        Ok(outcome)
    }

    fn cover(&self, video: &str, png: &[u8]) -> Result<(), Fail> {
        let query = fields(&[("uploadType", "media"), ("videoId", video)]);
        let url = format!("{UPLOADS}thumbnails/set?{query}");
        let answer = self.api(|| Call {
            method: Method::POST,
            headers: vec![("content-type", "image/png".into())],
            body: png.into(),
            within: PART_WITHIN,
            ..Call::get(&url)
        })?;
        if answer.status == 429 {
            return Err(Fail::Say(
                "짧은 시간에 표지를 많이 올려 유튜브가 잠시 막았습니다. 조금 뒤에 다시 하세요.",
            ));
        }
        match answer.done() {
            Err(Fail::Refused { status, reason }) if reason == "forbidden" => Err(Fail::Refused {
                status,
                reason: COVER_FORBIDDEN.into(),
            }),
            answer => answer.map(drop),
        }
    }

    fn subtitles(&self, video: &str, srt: &[u8]) -> Result<(), Fail> {
        let (language, _) = language_of(&String::from_utf8_lossy(srt));
        let about = json!({ "snippet": { "videoId": video, "language": language, "name": "" } });
        let edge = random_hex(16);
        let mut body = format!("--{edge}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n{about}\r\n--{edge}\r\nContent-Type: application/octet-stream\r\n\r\n").into_bytes();
        body.extend_from_slice(srt);
        body.extend_from_slice(format!("\r\n--{edge}--\r\n").as_bytes());
        let url = format!("{UPLOADS}captions?uploadType=multipart&part=snippet");
        let kind = format!("multipart/related; boundary={edge}");
        let answer = self.api(|| Call {
            method: Method::POST,
            headers: vec![("content-type", kind.clone())],
            body: body.clone(),
            within: PART_WITHIN,
            ..Call::get(&url)
        })?;
        match answer.done() {
            // went before, and its answer did not come
            Err(Fail::Refused { status: 409, .. }) => Ok(()),
            answer => answer.map(drop),
        }
    }

    // ---------- who can see it ----------

    /// The status YouTube has of the video; none when there is no such video.
    fn status(&self, video: &str) -> Result<Option<Value>, Fail> {
        let url = format!("{VIDEOS}?{}", fields(&[("part", "status"), ("id", video)]));
        let answer = self.patiently(|| self.api(|| Call::get(&url))?.done())?;
        let status = &answer.json()["items"][0]["status"];
        Ok(status.is_object().then(|| status.clone()))
    }

    /// Who can see the video as YouTube has it, read again for a while until
    /// it is `wanted`: what was just written may not be there at once.
    fn privacy(&self, video: &str, wanted: Privacy) -> Result<Privacy, Fail> {
        let mut seen = None;
        for tries in 1..=4 {
            let status = self.status(video)?;
            seen = status.and_then(|status| privacy_of(&status)).or(seen);
            if seen == Some(wanted) {
                break;
            }
            self.job.wait(wait_of(tries))?;
        }
        seen.ok_or(Fail::Say("유튜브에서 공개 상태를 읽지 못했습니다. 유튜브 스튜디오에서 영상이 비공개인지 바로 확인하세요."))
    }

    /// Makes the video private when more can see it than `most`; who could.
    fn settle(&self, video: &str, most: Privacy) -> Result<Privacy, Fail> {
        let seen = self.privacy(video, most)?;
        if seen > most {
            const OPEN: Fail = Fail::Say("영상이 고른 것보다 더 공개되어 있고, 비공개로 바꾸지 못했습니다. 지금 유튜브 스튜디오에서 비공개로 바꾸세요.");
            self.set(video, Privacy::Private).map_err(|_| OPEN)?;
            if self.privacy(video, Privacy::Private) != Ok(Privacy::Private) {
                return Err(OPEN);
            }
        }
        Ok(seen)
    }

    fn set(&self, video: &str, privacy: Privacy) -> Result<(), Fail> {
        // what is left out goes back to what it is by default, so all that is there goes too
        let was = self.status(video)?.ok_or(GONE)?;
        let mut status = serde_json::Map::new();
        for key in [
            "embeddable",
            "license",
            "publicStatsViewable",
            "selfDeclaredMadeForKids",
        ] {
            if let Some(value) = was.get(key) {
                status.insert(key.into(), value.clone());
            }
        }
        status.insert("privacyStatus".into(), json!(privacy));
        let body = json!({ "id": video, "status": status }).to_string();
        let url = format!("{VIDEOS}?part=status");
        let answer = self.patiently(|| {
            self.api(|| Call {
                method: Method::PUT,
                headers: vec![("content-type", "application/json; charset=UTF-8".into())],
                body: body.clone().into_bytes(),
                ..Call::get(&url)
            })?
            .done()
        });
        answer.map(drop)
    }

    /// Makes the video what the user picked; what there is to tell of it.
    fn show(&self, video: &str, record: &mut Record) -> Result<Option<String>, Fail> {
        let picked = record.privacy;
        let status = self.status(video)?.ok_or(GONE)?;
        if let Some(why) = refused_of(&status) {
            return Err(Fail::Words(why));
        }
        if privacy_of(&status) == Some(Privacy::Private) {
            if picked == Privacy::Private {
                return Ok(None);
            }
            record.asked = true;
            write(self.root, record)?;
            self.set(video, picked)?;
        } else if !record.asked {
            // the user made it so on YouTube meanwhile: theirs stays
            return Ok(Some(
                "그 사이에 유튜브에서 공개 상태를 바꾸어 그대로 두었습니다.".into(),
            ));
        }
        let seen = self.settle(video, picked)?;
        Ok(if seen > picked {
            Some("고른 것보다 더 공개된 상태가 되어 바로 비공개로 바꾸었습니다. 유튜브 스튜디오에서 공개 상태를 확인하세요.".into())
        } else if seen < picked {
            Some("유튜브가 고른 것보다 더 닫힌 상태로 두었습니다. 유튜브 스튜디오에서 까닭을 확인하세요.".into())
        } else {
            None
        })
    }

    /// Looks whether the video of `record` is still there; the record is
    /// forgotten without one. Why YouTube refused it, when it did.
    pub fn look(&self, record: &Record, channel: &Channel) -> Result<Option<String>, Fail> {
        let Some(video) = record
            .video
            .as_ref()
            .filter(|_| record.channel.id == channel.id)
        else {
            return Ok(None);
        };
        let Some(status) = self.status(video)? else {
            forget(self.root, record);
            return Ok(None);
        };
        Ok(refused_of(&status))
    }
}

const UNREAD: Fail = Fail::Say("이어서 올릴 주소를 이 컴퓨터의 자격 증명 저장소에서 읽지 못해 올리지 않았습니다. 다시 하고, macOS가 키체인을 쓰게 할지 물으면 「허용」을 누르세요.");

const GONE: Fail =
    Fail::Say("유튜브에서 올린 영상을 찾지 못했습니다. 유튜브 스튜디오에서 확인하세요.");

fn wait_of(tries: u32) -> Duration {
    (FIRST_WAIT * 2u32.pow(tries.min(10) - 1)).min(LONGEST_WAIT)
}

fn is_id(id: &str) -> bool {
    let letter = |c: char| c.is_ascii_alphanumeric() || c == '-' || c == '_';
    !id.is_empty() && id.chars().all(letter)
}

/// How much YouTube has, by the range of its answer.
fn has_of(answer: &Answer) -> u64 {
    let range = answer
        .headers
        .get("range")
        .and_then(|range| range.to_str().ok());
    let last = range.and_then(|range| range.rsplit('-').next()?.parse::<u64>().ok());
    last.map_or(0, |last| last + 1)
}

fn privacy_of(status: &Value) -> Option<Privacy> {
    serde_json::from_value(status["privacyStatus"].clone()).ok()
}

/// Why YouTube refused a video it had taken.
fn refused_of(status: &Value) -> Option<String> {
    let text = |key: &str| status[key].as_str().unwrap_or_default();
    match (text("uploadStatus"), text("rejectionReason")) {
        ("rejected", "length") => Some("유튜브가 영상이 길다고 받지 않았습니다. 전화번호로 확인을 마친 채널만 15분이 넘는 영상을 올릴 수 있습니다. 채널을 확인하고, 유튜브 스튜디오에서 이 영상을 지운 뒤 다시 올리세요.".into()),
        ("rejected", "duplicate") => Some("유튜브가 이미 올린 영상과 같다고 받지 않았습니다. 유튜브 스튜디오에서 확인하세요.".into()),
        ("rejected" | "failed", _) => Some("유튜브가 이 영상을 받지 않았습니다. 유튜브 스튜디오에서 까닭을 확인하세요.".into()),
        _ => None,
    }
}

// ---------- for the window ----------

/// What the window shows of the lecture to go.
#[derive(Clone, Serialize, Debug, Default)]
pub struct Lecture {
    title: String,
    cover: bool,
    /// The language of the subtitles.
    subtitles: Option<&'static str>,
    /// The seal of what is shown; none with `wrong`.
    files: Option<String>,
    wrong: Option<String>,
    upload: Option<Begun>,
}

/// What the window shows of an upload begun.
#[derive(Clone, Serialize, Debug)]
struct Begun {
    channel: Channel,
    privacy: Privacy,
    part: f64,
    there: bool,
    shown: bool,
    done: bool,
}

impl Lecture {
    pub fn title(&self) -> &str {
        &self.title
    }

    pub fn of(root: &Path, path: &Path, channel: Option<&Channel>) -> Self {
        let upload = record(root, path, channel).map(|record| Begun {
            part: record.sent as f64 / record.size.max(1) as f64,
            there: record.video.is_some(),
            done: record.done(),
            shown: record.shown,
            privacy: record.privacy,
            channel: record.channel,
        });
        match finish::approved(root, path) {
            Err(wrong) => Self {
                wrong: Some(wrong),
                upload,
                ..Self::default()
            },
            Ok((made, files)) => {
                let text = |file: &Option<PathBuf>| {
                    let bytes = std::fs::read(file.as_ref()?).ok()?;
                    Some(String::from_utf8_lossy(&bytes).into_owned())
                };
                Self {
                    title: about_of(&text(&made.about).unwrap_or_default()).0,
                    cover: made.cover.is_some(),
                    subtitles: text(&made.subtitles).map(|srt| language_of(&srt).1),
                    files: Some(files),
                    wrong: None,
                    upload,
                }
            }
        }
    }
}

#[cfg(test)]
#[path = "upload_tests.rs"]
mod tests;
