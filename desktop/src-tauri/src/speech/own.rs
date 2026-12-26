//! The user's voice that the engine speaks in (docs/VOICE.md 「본인 목소리」):
//! what the app has them read, recorded on the tape a draft is read on. It is
//! kept in the app's data alone, in no lecture and in no answer to an AI.

use std::fs::{self, File};
use std::path::PathBuf;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tauri::ipc::Response;
use tauri::{AppHandle, State};

use super::models;
use crate::lesson::voice::{samples_of, voice_in, write_wav, Readings, Wrong, READING};
use crate::record::tape::{cut, Microphone, FRAMES};

pub const NONE: &str = "내 목소리가 아직 없습니다. 설정 「음성」에서 먼저 녹음하세요";
/// What they read: every kind of sound Korean has at a sentence's ends, in some ten seconds.
const SAYS: &str = "안녕하세요. 오늘은 평균과 표준편차가 무엇인지, 그리고 둘을 함께 보면 무엇을 알 수 있는지 차근차근 살펴보겠습니다.";
/// How long it may be, in milliseconds.
const LEAST: u64 = 4_000;
const MOST: u64 = 20_000;

const SOUND: &str = "own.wav";
const SAID: &str = "own.json";
/// What was just read, until it is known to be good.
const HEARD: &str = "heard.wav";

/// What was said in the voice there is, which a later version of the app may ask otherwise.
#[derive(Serialize, Deserialize)]
struct Said {
    said: String,
}

fn folder(app: &AppHandle) -> Result<PathBuf, String> {
    Ok(models::data(app)?.join("voice-own"))
}

/// What tells this voice from one recorded before or after it.
pub fn mark(app: &AppHandle) -> Option<String> {
    let hash = crate::files::hash_of(&folder(app).ok()?.join(SOUND)).ok()?;
    Some(hash[..8].into())
}

/// The voice as the engine's process is told of it.
pub fn reference(app: &AppHandle) -> Result<Value, String> {
    let folder = folder(app)?;
    let said = fs::read(folder.join(SAID)).map_err(|_| NONE)?;
    let Said { said } = serde_json::from_slice(&said).map_err(|_| NONE)?;
    Ok(json!({ "file": folder.join(SOUND), "said": said }))
}

#[derive(Serialize)]
pub struct Own {
    /// What to read.
    says: &'static str,
    /// How long the one there is lasts, in milliseconds.
    lasts: Option<u64>,
}

#[tauri::command(async)]
pub fn voice_own(app: AppHandle) -> Result<Own, String> {
    let sound = samples_of(&folder(&app)?.join(SOUND)).ok();
    Ok(Own {
        says: SAYS,
        lasts: sound.map(|sound| sound.len() as u64 / FRAMES as u64),
    })
}

/// Opens `microphone` for it to be read: by what `voice_go`, `voice_pause`, `voice_level` and `voice_close` know it.
#[tauri::command(async)]
pub fn voice_own_open(
    app: AppHandle,
    microphone: Microphone,
    readings: State<Readings>,
) -> Result<PathBuf, String> {
    let folder = folder(&app)?;
    fs::create_dir_all(&folder).map_err(|e| format!("녹음을 둘 폴더를 만들지 못했습니다: {e}"))?;
    readings.open(&app, folder.join(SOUND), folder.clone(), microphone)?;
    Ok(folder.join(SOUND))
}

/// Keeps the milliseconds `from` to `to` of the tape as the user's voice, but not when something is wrong with it.
#[tauri::command(async)]
pub fn voice_own_keep(app: AppHandle, from: u64, to: u64) -> Result<Option<Wrong>, String> {
    let folder = folder(&app)?;
    let why = |e: std::io::Error| format!("녹음을 저장하지 못했습니다: {e}");
    let heard = folder.join(HEARD);
    let mut tape = File::open(folder.join(READING)).map_err(why)?;
    let read = cut(&mut tape, &heard, from, to).and_then(|()| samples_of(&heard));
    let _ = fs::remove_file(&heard);
    let sound = read.map_err(why)?;
    let (from, to, wrong) = voice_in(&sound);
    if wrong.is_some() {
        return Ok(wrong);
    }
    if !(LEAST..=MOST).contains(&(to - from)) {
        return Err(format!(
            "읽은 길이가 {:.1}초라 남기지 않았습니다. 보이는 문장을 처음부터 끝까지 평소 속도로 읽으세요(5~15초)",
            (to - from) as f32 / 1000.0
        ));
    }
    let frames = |ms: u64| ms as usize * FRAMES as usize;
    let said = json!({ "said": SAYS }).to_string();
    fs::write(folder.join(SAID), said)
        .and_then(|()| write_wav(&folder.join(SOUND), &sound[frames(from)..frames(to)]))
        .map_err(why)?;
    Ok(None)
}

/// The voice, for the user to listen to.
#[tauri::command(async)]
pub fn voice_own_sound(app: AppHandle) -> Result<Response, String> {
    let sound = fs::read(folder(&app)?.join(SOUND)).map_err(|_| NONE)?;
    Ok(Response::new(sound))
}

#[tauri::command(async)]
pub fn voice_own_delete(app: AppHandle) -> Result<(), String> {
    models::remove(&folder(&app)?)
}
