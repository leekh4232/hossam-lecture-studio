//! The voice of a draft (docs/VOICE.md): each sentence's in a file of its own
//! in the lecture's folder, named by what it says, and those files made into
//! the scenes' voices and the lesson.json. Where a sentence's file came from
//! is not asked there: here the user reads it, on the same tape as a class
//! (record/tape.rs). Nothing of what is heard goes off the computer.

use std::collections::HashMap;
use std::ffi::OsString;
use std::fs::File;
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tauri::{AppHandle, State};

use super::save::{save, stamp_of_text, Outcome};
use super::{approve, file_beside, within, LESSON};
use crate::awake::Awake;
use crate::files::{self, Picked};
use crate::record::loudness::{press, Loudness};
use crate::record::tape::{
    cut, listen, samples, samples_in, wav_header, Ear, Microphone, Tape, BYTES, FRAMES,
};
use crate::record::{free_space, DISK_LEFT};
use crate::speech::tool::Voice;
use crate::store::Store;

/// The folder of the scenes' voices, and in it that of the sentences'.
const AUDIO: &str = "audio";
const PARTS: &str = ".parts";
/// What the microphone hears while the user reads, and the scenes' voices until all are made.
pub const READING: &str = "reading.pcm";
/// One sentence as it was just read, until it is known to have a voice.
const HEARD: &str = "heard.wav";
const MAKING: &str = "making";
/// What the computer says of a sentence before the best is picked (speak.rs).
pub const TAKES: &str = "takes";
/// What the name of a file there ends in that is the one a new one took the place of.
const HAD: &str = ".before";
/// What the lecture was made of, by which the next making tells what changed.
const MADE: &str = "made.json";
/// What is being put in its place (`Puts`).
const PUTS: &str = "puts.json";

/// The folder of the sentences' voices of the draft at `path`, there or not.
pub fn parts(path: &Path) -> Result<PathBuf, String> {
    let folder = path.parent().and_then(|folder| folder.canonicalize().ok());
    let folder = folder.ok_or("강의 폴더가 없습니다")?;
    let parts = folder.join(AUDIO).join(PARTS);
    // a link in a folder that came from another leads nowhere else
    let within = [MAKING, TAKES].map(|name| parts.join(name));
    for each in [folder.join(AUDIO), parts.clone()].iter().chain(&within) {
        if each.is_symlink() {
            return Err(
                "강의 폴더의 audio나 그 안의 폴더가 다른 곳을 가리키는 링크라 쓰지 않습니다".into(),
            );
        }
    }
    Ok(parts)
}

/// Makes the folder `parts`.
pub fn made(parts: PathBuf) -> Result<PathBuf, String> {
    std::fs::create_dir_all(&parts)
        .map_err(|e| format!("음성을 둘 폴더를 만들지 못했습니다: {e}"))?;
    Ok(parts)
}

// ---------- a sentence ----------

/// A sentence by what is read, and which of those that read alike in the lecture it is.
#[derive(Deserialize)]
pub struct Sentence {
    pub say: String,
    nth: u32,
}

/// The kind of a voice read by the user, among those the computer makes (speech/tool.rs `Voice::kind`).
const MIC: &str = "mic";

impl Sentence {
    fn key(&self) -> String {
        let hash = approve::hex(&Sha256::digest(self.say.as_bytes()));
        format!("{}-{}", &hash[..16], self.nth)
    }

    /// The file of its voice of `kind`.
    pub fn name(&self, kind: &str) -> String {
        format!("{}.{kind}.wav", self.key())
    }
}

/// The sentence and the kind that the file `name` is the voice of.
fn kind_of(name: &str) -> Option<(&str, &str)> {
    name.strip_suffix(".wav")?.split_once('.')
}

/// The voice of `sentence` among the files `names` in `parts`: the user's
/// reading before all, else the one `picked`, else the last made.
fn voice_of(
    parts: &Path,
    names: &[String],
    sentence: &Sentence,
    picked: Option<&str>,
) -> Option<Part> {
    let key = sentence.key();
    let mine = names
        .iter()
        .filter_map(|name| kind_of(name))
        .filter(|(of, _)| *of == key);
    let mut kinds: Vec<&str> = mine.map(|(_, kind)| kind).collect();
    if kinds.contains(&MIC) {
        kinds = vec![MIC];
    } else if let Some(picked) = picked {
        kinds.retain(|kind| *kind == picked);
    }
    let made_at = |kind: &&str| {
        let file = parts.join(sentence.name(kind));
        file.metadata().and_then(|of| of.modified()).ok()
    };
    let kind = kinds.into_iter().max_by_key(made_at)?;
    part_of(parts, &sentence.name(kind))
}

/// What is wrong with a voice, which the user is told of at once.
#[derive(Serialize, Clone, Copy, PartialEq, Debug)]
#[serde(rename_all = "lowercase")]
pub enum Wrong {
    Empty,
    Quiet,
    Clipped,
    /// What is heard in one made by the computer is not what it was to say.
    Differs,
}

/// A sentence's voice: its file beside the draft, and the milliseconds of it that are kept.
#[derive(Serialize, Deserialize, Debug)]
pub struct Part {
    file: String,
    from: u64,
    to: u64,
    #[serde(skip_deserializing)]
    wrong: Option<Wrong>,
    /// What is heard in it, where that differs.
    #[serde(skip_deserializing)]
    heard: Option<String>,
    /// Whether the user read it.
    #[serde(skip_deserializing)]
    mic: bool,
}

/// How long the pieces are by which a voice is told from the quiet around it, 10 ms.
const PIECE: usize = 10 * FRAMES as usize;
/// A voice is no shorter than this many pieces, which a key pressed is, and
/// what is as near to it as `NEAR` is part of it.
const VOICE: usize = 6;
const NEAR: usize = 5;
/// The pieces kept before and after a voice.
const AROUND: usize = 6;
/// What a full tone is at most for a microphone that heard nothing, or too little.
const NOTHING: f32 = 0.0056; // -45 dBFS
const LITTLE: f32 = 0.0126; // -38 dBFS

/// Where the voice in `samples` is, in milliseconds with a little of the quiet around it, and what is wrong with it.
pub fn voice_in(samples: &[f32]) -> (u64, u64, Option<Wrong>) {
    let loud =
        |piece: &[f32; PIECE]| (piece.iter().map(|s| s * s).sum::<f32>() / PIECE as f32).sqrt();
    let pieces: Vec<f32> = samples.as_chunks().0.iter().map(loud).collect();
    let whole = (0, pieces.len() as u64 * 10, Some(Wrong::Empty));
    let mut sorted = pieces.clone();
    sorted.sort_by(f32::total_cmp);
    let (Some(&floor), Some(&voice)) = (
        sorted.get(sorted.len() / 10),
        sorted.get(sorted.len() * 19 / 20),
    ) else {
        return whole;
    };
    if voice < NOTHING && voice < floor * 3.0 || voice < NOTHING / 3.0 {
        return whole;
    }
    // over the murmur of the room, but neither what is far under the voice nor its own soft ends
    let least = (floor * 2.0).clamp(voice * 0.0056, voice * 0.056);
    let is_voice: Vec<bool> = pieces.iter().map(|piece| *piece > least).collect();
    let is_run = |run: &[bool]| run.iter().all(|&on| on);
    let runs = || is_voice.windows(VOICE);
    let (Some(first), Some(last)) = (runs().position(is_run), runs().rposition(is_run)) else {
        return whole;
    };
    let (mut from, mut to) = (first, last + VOICE);
    while let Some(near) = (from.saturating_sub(NEAR)..from).find(|&i| is_voice[i]) {
        from = near;
    }
    while let Some(near) = (to..(to + NEAR).min(is_voice.len())).rfind(|&i| is_voice[i]) {
        to = near + 1;
    }
    let cut_off = |run: &[f32]| run.iter().all(|s| s.abs() > 0.97);
    let wrong = if samples.windows(3).filter(|run| cut_off(run)).count() > 10 {
        Some(Wrong::Clipped)
    } else {
        (voice < LITTLE).then_some(Wrong::Quiet)
    };
    let (from, to) = (from.saturating_sub(AROUND), (to + AROUND).min(pieces.len()));
    (from as u64 * 10, to as u64 * 10, wrong)
}

/// The samples in the WAV at `path`, one the app wrote.
pub fn samples_of(path: &Path) -> io::Result<Vec<f32>> {
    let bytes = std::fs::read(path)?;
    let head = wav_header((bytes.len() as u32).saturating_sub(44));
    let sound = bytes
        .strip_prefix(&*head)
        .ok_or(io::ErrorKind::InvalidData)?;
    Ok(samples_in(sound))
}

/// Where it is kept what is heard in the voice `name`, while that is not what it was to say.
pub fn doubt_of(parts: &Path, name: &str) -> PathBuf {
    parts.join(name).with_extension("json")
}

/// The voice in the file `name` in `parts`; none while there is none that can be read.
pub fn part_of(parts: &Path, name: &str) -> Option<Part> {
    let (from, to, mut wrong) = voice_in(&samples_of(&parts.join(name)).ok()?);
    let made = kind_of(name).is_some_and(|(_, kind)| kind != MIC);
    let doubt = made
        .then(|| std::fs::read(doubt_of(parts, name)).ok())
        .flatten();
    let heard = doubt.map(|heard| serde_json::from_slice(&heard).unwrap_or_default());
    // no microphone to come nearer to
    if made && wrong != Some(Wrong::Empty) {
        wrong = heard.is_some().then_some(Wrong::Differs);
    }
    Some(Part {
        file: format!("{AUDIO}/{PARTS}/{name}"),
        from,
        to,
        wrong,
        heard,
        mic: !made,
    })
}

/// What there is of a draft's voice.
#[derive(Serialize)]
pub struct Voiced {
    parts: Vec<Option<Part>>,
    /// The files in its folder of voices, by their names.
    files: Vec<String>,
    /// The lesson.json that is there.
    lesson: Option<Lesson>,
    /// What the app last made one of, as `voice_make` was given it.
    made: Option<String>,
}

#[derive(Serialize)]
struct Lesson {
    path: PathBuf,
    text: String,
    stamp: String,
}

#[tauri::command(async)]
pub fn voice_parts(
    app: AppHandle,
    path: PathBuf,
    sentences: Vec<Sentence>,
    voice: Option<Voice>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Voiced, String> {
    picked.check(&store, &path)?;
    let parts = parts(&path)?;
    let lesson = files::real(&path.with_file_name(LESSON));
    if let Some(_one) = One::of(&parts) {
        // where that cannot be done the making says why
        let _ = settle(&parts, Some(&lesson));
    }
    let text = match std::fs::read(&lesson) {
        Ok(text) => Some(text),
        Err(e) if e.kind() == io::ErrorKind::NotFound => None,
        Err(e) => return Err(format!("강의 파일을 읽지 못했습니다: {e}")),
    };
    let names = |folder: &Path| -> Vec<String> {
        let entries = std::fs::read_dir(folder).into_iter().flatten().flatten();
        entries
            .map(|entry| entry.file_name().to_string_lossy().into_owned())
            .collect()
    };
    let voices = names(&parts);
    let kind = voice.and_then(|voice| voice.kind(&app));
    Ok(Voiced {
        parts: sentences
            .iter()
            .map(|one| voice_of(&parts, &voices, one, kind.as_deref()))
            .collect(),
        files: names(&parts.with_file_name("")),
        lesson: text.map(|text| Lesson {
            path: lesson,
            stamp: stamp_of_text(&text),
            text: String::from_utf8_lossy(&text).into_owned(),
        }),
        made: std::fs::read_to_string(parts.join(MADE)).ok(),
    })
}

// ---------- read by the user ----------

/// The file of a tape, gone with the reading: what was read is in the sentences' files.
struct TapeFile(PathBuf);

impl Drop for TapeFile {
    fn drop(&mut self) {
        let _ = std::fs::remove_file(&self.0);
    }
}

/// A new file at `path`, never through a link there, which may have come with the folder.
fn fresh(path: &Path) -> io::Result<File> {
    match std::fs::remove_file(path) {
        Err(e) if e.kind() != io::ErrorKind::NotFound => Err(e),
        _ => File::create_new(path),
    }
}

struct Reading {
    /// The draft, or what else is read (speech/own.rs).
    path: PathBuf,
    parts: PathBuf,
    tape: Arc<Mutex<Tape>>,
    microphone: Microphone,
    ear: Option<Ear>,
    _awake: Awake,
    /// The last, as Windows deletes no file that is open: fields are dropped in their order.
    _file: TapeFile,
}

/// The draft being read, if any.
#[derive(Default)]
pub struct Readings(Mutex<Option<Reading>>);

impl Readings {
    /// Opens `microphone` for what is at `path` to be read, its tape in the folder `parts`.
    pub fn open(
        &self,
        app: &AppHandle,
        path: PathBuf,
        parts: PathBuf,
        microphone: Microphone,
    ) -> Result<(), String> {
        if crate::class::on(app) {
            return Err("수업을 저장하는 동안에는 녹음할 수 없습니다".into());
        }
        if free_space(&parts).is_some_and(|free| free < DISK_LEFT * 2) {
            return Err("녹음을 둘 디스크의 공간이 1GB보다 적어 녹음할 수 없습니다".into());
        }
        let mut reading = self.0.lock().unwrap();
        // one microphone is let go of before the next opens
        drop(reading.take());
        let file = TapeFile(parts.join(READING));
        let sound = fresh(&file.0).map_err(|e| format!("녹음할 파일을 만들지 못했습니다: {e}"))?;
        let tape = Arc::new(Mutex::new(Tape::new(sound, &microphone)));
        *reading = Some(Reading {
            ear: Some(listen(&microphone, &tape)?),
            path,
            parts,
            tape,
            microphone,
            _awake: Awake::keep(app),
            _file: file,
        });
        Ok(())
    }

    /// Lets go of the microphone, as the app ends.
    pub fn end(&self) {
        self.0.lock().unwrap().take();
    }
}

/// Opens `microphone` for the draft at `path` to be read; what is heard is kept only between `voice_go` and `voice_pause`.
#[tauri::command(async)]
pub fn voice_open(
    app: AppHandle,
    path: PathBuf,
    microphone: Microphone,
    readings: State<Readings>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<(), String> {
    picked.check(&store, &path)?;
    let parts = made(parts(&path)?)?;
    readings.open(&app, path, parts, microphone)
}

/// The reading of the draft at `path`, which another's takes the microphone from.
fn of<'a>(reading: &'a mut Option<Reading>, path: &Path) -> Result<&'a mut Reading, String> {
    let same = reading.as_mut().filter(|reading| reading.path == path);
    same.ok_or_else(|| "마이크가 열려 있지 않습니다. 녹음 화면을 닫고 다시 여세요".into())
}

/// Keeps what is heard from now on: at which millisecond of the tape that is.
#[tauri::command(async)]
pub fn voice_go(path: PathBuf, readings: State<Readings>) -> Result<i64, String> {
    let mut reading = readings.0.lock().unwrap();
    let reading = of(&mut reading, &path)?;
    let gone = reading.tape.lock().unwrap().is_gone();
    if gone {
        drop(reading.ear.take());
        reading.ear = Some(listen(&reading.microphone, &reading.tape)?);
    }
    let mut tape = reading.tape.lock().unwrap();
    tape.go(Instant::now());
    Ok(tape.ms())
}

/// The millisecond of the tape it is now, where the user went on to the next sentence without a stop.
#[tauri::command(async)]
pub fn voice_mark(path: PathBuf, readings: State<Readings>) -> Result<i64, String> {
    let mut reading = readings.0.lock().unwrap();
    let tape = of(&mut reading, &path)?.tape.lock().unwrap();
    Ok(tape.at(Instant::now()))
}

/// Keeps nothing of what is heard from now on: at which millisecond of the tape that is.
#[tauri::command(async)]
pub fn voice_pause(path: PathBuf, readings: State<Readings>) -> Result<i64, String> {
    let mut reading = readings.0.lock().unwrap();
    let mut tape = of(&mut reading, &path)?.tape.lock().unwrap();
    let at = tape.pause(Instant::now());
    tape.take_failed().map_or(Ok(at), Err)
}

/// How far from where the user went on the quiet between two sentences is looked for, in milliseconds.
const NEAR_BY: u64 = 400;
/// How long that quiet is, in pieces.
const QUIET: usize = 10;

/// Where in `samples` it is the quietest, in milliseconds, the nearest to `at` of those that are as quiet.
fn quietest(samples: &[f32], at: u64) -> u64 {
    let loud: Vec<f32> = samples
        .as_chunks::<PIECE>()
        .0
        .iter()
        .map(|piece| piece.iter().map(|s| s * s).sum())
        .collect();
    let middle = |i: usize| (i + QUIET / 2) as u64 * 10;
    let runs = loud.windows(QUIET).map(|run| run.iter().sum::<f32>());
    let best = runs.enumerate().min_by(|(i, a), (j, b)| {
        let off = |i: usize| middle(i).abs_diff(at);
        a.total_cmp(b).then(off(*i).cmp(&off(*j)))
    });
    best.map_or(at, |(i, _)| middle(i))
}

/// What came of a sentence cut from the tape: its voice, and where it ends, from which the next goes on.
#[derive(Serialize)]
pub struct Cut {
    part: Option<Part>,
    to: u64,
}

/// Keeps the milliseconds `from` to `to` of the tape as the voice of `sentence`,
/// but nothing of it when there is no voice in it: the one before stays. One
/// the user went on from without a stop, `soft`, ends in the quiet near by.
#[tauri::command(async)]
pub fn voice_cut(
    path: PathBuf,
    sentence: Sentence,
    from: u64,
    mut to: u64,
    soft: bool,
    readings: State<Readings>,
) -> Result<Cut, String> {
    let (parts, tape) = {
        let mut reading = readings.0.lock().unwrap();
        let reading = of(&mut reading, &path)?;
        (reading.parts.clone(), reading.tape.clone())
    };
    let why = |e: io::Error| format!("녹음을 저장하지 못했습니다: {e}");
    let mut sound = File::open(parts.join(READING)).map_err(why)?;
    if soft {
        // what comes after it is still to be heard
        let written = loop {
            let mut tape = tape.lock().unwrap();
            let written = tape.written().map_err(why)? as u64;
            if written >= to + NEAR_BY || !tape.is_on() || tape.is_lost(Instant::now()) {
                break written;
            }
            drop(tape);
            std::thread::sleep(Duration::from_millis(20));
        };
        let first = to.saturating_sub(NEAR_BY).max(from);
        let last = (to + NEAR_BY).min(written);
        let near = samples(&mut sound, first, last.max(first)).map_err(why)?;
        to = first + quietest(&near, to.saturating_sub(first));
    }
    let heard = parts.join(HEARD);
    cut(&mut sound, &heard, from, to).map_err(why)?;
    let part = part_of(&parts, HEARD);
    let is_empty = |part: &Part| part.wrong == Some(Wrong::Empty);
    if part.as_ref().is_none_or(is_empty) {
        std::fs::remove_file(&heard).map_err(why)?;
        return Ok(Cut { part, to });
    }
    let name = sentence.name(MIC);
    files::rename(&heard, &parts.join(&name)).map_err(why)?;
    let part = part_of(&parts, &name);
    Ok(Cut { part, to })
}

/// How loud the microphone came in since it was last asked, 0 to 1; none once it is gone.
#[tauri::command(async)]
pub fn voice_level(path: PathBuf, readings: State<Readings>) -> Option<f32> {
    let mut reading = readings.0.lock().unwrap();
    let mut tape = of(&mut reading, &path).ok()?.tape.lock().unwrap();
    (!tape.is_lost(Instant::now())).then(|| tape.take_peak())
}

/// Lets go of the microphone of the draft at `path`.
#[tauri::command(async)]
pub fn voice_close(path: PathBuf, readings: State<Readings>) {
    let mut reading = readings.0.lock().unwrap();
    reading.take_if(|reading| reading.path == path);
}

// ---------- the lecture made of it ----------

/// How loud a lecture is, in LUFS heard from two speakers, and how loud its peaks are at most.
const LOUD: f64 = -16.0;
const CEILING: f32 = 0.8414; // -1.5 dBFS
/// How much louder a voice is made at most, in dB: its murmur grows with it.
const MOST_GAIN: f64 = 30.0;
/// How near to `LOUD` is near enough, and how often it is tried, as pressing the peaks takes some away.
const NEARLY: f64 = 0.2;
const TRIES: usize = 4;
/// How long a sentence fades in and out, in frames.
const FADE: usize = 5 * FRAMES as usize;

/// A scene's voice: its file, and the sentences it is made of.
#[derive(Deserialize)]
pub struct Scene {
    file: String,
    parts: Vec<Part>,
}

/// What came of the making.
#[derive(Serialize)]
pub struct Made {
    path: PathBuf,
    /// Whether it is less loud than it should be, as its voices are too quiet.
    quiet: bool,
}

/// What the voices of one source have alike in the name of `file`, whatever that is.
fn source_of(file: &str) -> &str {
    let name = file.rsplit('/').next();
    name.and_then(kind_of).map_or("", |(_, kind)| kind)
}

/// How much louder the voices of each source are made for all to be as loud as
/// the loudest: a microphone and the computer are not by themselves. None for
/// those of a single one, which are as they are.
fn evened(folder: &Path, scenes: &[Scene]) -> Result<HashMap<String, f32>, String> {
    let mut each: HashMap<String, Loudness> = HashMap::new();
    for part in scenes.iter().flat_map(|scene| &scene.parts) {
        let sound = voice_kept(folder, part)?;
        let loudness = each.entry(source_of(&part.file).into());
        loudness.or_insert_with(Loudness::new).hear(&sound);
    }
    let loud = each
        .iter()
        .filter_map(|(of, each)| Some((of, each.lufs()?)));
    let loud: Vec<_> = loud.collect();
    let most = loud.iter().map(|(_, lufs)| *lufs).fold(f64::MIN, f64::max);
    let gain = |lufs: f64| 10f64.powf((most - lufs).min(MOST_GAIN) / 20.0) as f32;
    Ok(loud
        .into_iter()
        .map(|(of, lufs)| (of.clone(), gain(lufs)))
        .collect())
}

/// The milliseconds of `part` that are kept.
fn voice_kept(folder: &Path, Part { file, from, to, .. }: &Part) -> Result<Vec<f32>, String> {
    let frames = |ms: &u64| *ms as usize * FRAMES as usize;
    let samples = file_beside(&folder.join(LESSON), file)
        .and_then(|path| samples_of(&path).map_err(|e| format!("{file}: {e}")))
        .map_err(|e| format!("문장의 음성을 읽지 못했습니다: {e}"))?;
    let kept = samples.get(frames(from)..frames(to));
    Ok(kept
        .ok_or_else(|| format!("문장의 음성이 짧아졌습니다: {file}"))?
        .to_vec())
}

/// The voice of `scene` of the lecture in `folder`, `between` milliseconds between its sentences, each as much louder as `gains` says of its source.
fn sound_of(
    folder: &Path,
    scene: &Scene,
    between: u64,
    gains: &HashMap<String, f32>,
) -> Result<Vec<f32>, String> {
    let mut sound = Vec::new();
    for (i, part) in scene.parts.iter().enumerate() {
        let mut voice = voice_kept(folder, part)?;
        let gain = gains.get(source_of(&part.file)).copied().unwrap_or(1.0);
        voice.iter_mut().for_each(|sample| *sample *= gain);
        let last = voice.len().saturating_sub(1);
        for at in 0..FADE.min(voice.len() / 2) {
            let part = at as f32 / FADE as f32;
            voice[at] *= part;
            voice[last - at] *= part;
        }
        if i > 0 {
            sound.resize(sound.len() + between as usize * FRAMES as usize, 0.0);
        }
        sound.append(&mut voice);
    }
    Ok(sound)
}

/// Writes `samples` as a WAV the app reads.
pub fn write_wav(path: &Path, samples: &[f32]) -> io::Result<()> {
    files::replace(path, |out| {
        out.write_all(&wav_header((samples.len() as u64 * BYTES) as u32))?;
        for sample in samples {
            out.write_all(&((sample * 32_767.0).round() as i16).to_le_bytes())?;
        }
        Ok(())
    })
}

/// Makes the voices of `scenes` in `making`: those of each source as loud as
/// the others, and then all louder by as much as the lecture needs to be of `LOUD`; whether it could not be.
fn make_voices(
    folder: &Path,
    scenes: &[Scene],
    between: u64,
    making: &Path,
) -> Result<bool, String> {
    let gains = evened(folder, scenes)?;
    let mut before = Loudness::new();
    for scene in scenes {
        before.hear(&sound_of(folder, scene, between, &gains)?);
    }
    let Some(loud) = before.lufs() else {
        return Err("음성에 소리가 없습니다".into());
    };
    let mut gain = (LOUD - loud).min(MOST_GAIN);
    for _ in 0..TRIES {
        let mut after = Loudness::new();
        for (i, scene) in scenes.iter().enumerate() {
            let mut sound = sound_of(folder, scene, between, &gains)?;
            press(&mut sound, 10f32.powf(gain as f32 / 20.0), CEILING);
            after.hear(&sound);
            write_wav(&making.join(format!("{i}.wav")), &sound)
                .map_err(|e| format!("장면의 음성을 쓰지 못했습니다: {e}"))?;
        }
        let off = LOUD - after.lufs().unwrap_or(LOUD);
        if off.abs() < NEARLY || gain >= MOST_GAIN {
            break;
        }
        gain = (gain + off).min(MOST_GAIN);
    }
    Ok(LOUD - loud > MOST_GAIN)
}

/// What is being put in its place, kept in `making` until it is, or is put
/// back: a program that ends halfway leaves a lecture and voices that are not
/// of each other, which the next look tells by this.
#[derive(Serialize, Deserialize)]
struct Puts {
    /// The stamp of the lesson.json that comes last.
    lesson: String,
    /// The voices by their files in the lecture, the first the one of `0.wav`,
    /// and whether there was one before.
    voices: Vec<(String, bool)>,
    /// Whether there was a record before.
    made: bool,
}

impl Puts {
    /// Each file by its name in `making`, its place, and whether there was one before.
    fn each(&self, parts: &Path) -> Vec<(String, PathBuf, bool)> {
        let voices = self
            .voices
            .iter()
            .enumerate()
            .filter_map(|(i, (file, had))| {
                // the folder may have come from another
                let name = scene_file(file).ok()?;
                Some((format!("{i}.wav"), parts.with_file_name(name), *had))
            });
        let made = (MADE.into(), parts.join(MADE), self.made);
        voices.chain([made]).collect()
    }
}

/// The name of the scene's voice `file`, which is in the folder of those.
fn scene_file(file: &str) -> Result<OsString, String> {
    let path = within(file)?;
    let name = path
        .file_name()
        .filter(|_| path.parent() == Some(Path::new(AUDIO)));
    name.map(Into::into)
        .ok_or_else(|| format!("음성은 {AUDIO} 폴더에만 씁니다: {file}"))
}

/// Puts all of `puts` in its place, those there before kept.
fn put(parts: &Path, puts: &Puts) -> io::Result<()> {
    let making = parts.join(MAKING);
    let each = puts.each(parts);
    for (name, place, _) in each.iter().filter(|(.., had)| *had) {
        files::replace(&making.join(format!("{name}{HAD}")), |out| {
            io::copy(&mut File::open(place)?, out).map(drop)
        })?;
    }
    // from here on what is there is told by it
    files::replace(&making.join(PUTS), |out| {
        serde_json::to_writer(out, puts).map_err(Into::into)
    })?;
    for (name, place, _) in &each {
        files::rename(&making.join(name), place)?;
    }
    Ok(())
}

/// Puts back what was there before `puts`, as far as that was not done yet.
fn put_back(parts: &Path, puts: &Puts) -> io::Result<()> {
    let making = parts.join(MAKING);
    for (name, place, had) in puts.each(parts) {
        let before = making.join(format!("{name}{HAD}"));
        let is_new = !making.join(&name).exists();
        if had && before.symlink_metadata().is_ok_and(|of| of.is_file()) {
            files::rename(&before, &place)?;
        } else if !had && is_new && place.exists() {
            std::fs::remove_file(&place)?;
        }
    }
    Ok(())
}

/// Ends a making that failed, or that the program ended in: all of it is as
/// made when its lesson.json is there at `lesson` too, and as it was before
/// otherwise. What cannot be put back stays in `making` for the next time.
fn settle(parts: &Path, lesson: Option<&Path>) -> io::Result<()> {
    let making = parts.join(MAKING);
    let puts = std::fs::read(making.join(PUTS)).ok();
    if let Some(puts) = puts.and_then(|puts| serde_json::from_slice::<Puts>(&puts).ok()) {
        // one made again may be alike to the letter
        let all = puts
            .each(parts)
            .iter()
            .all(|(name, ..)| !making.join(name).exists());
        let text = lesson.and_then(|lesson| std::fs::read(lesson).ok());
        let is_there = text.is_some_and(|text| stamp_of_text(&text) == puts.lesson);
        if !(all && is_there) {
            put_back(parts, &puts)?;
        }
    }
    clear(&making);
    Ok(())
}

/// The making of a lecture of the voices in a folder, one at a time: two would take each other's.
struct One(PathBuf);

static ALL: Mutex<Vec<PathBuf>> = Mutex::new(Vec::new());

impl One {
    /// None while there is one going on.
    fn of(parts: &Path) -> Option<One> {
        let mut all = ALL.lock().unwrap();
        if all.iter().any(|each| each == parts) {
            return None;
        }
        all.push(parts.into());
        Some(One(parts.into()))
    }
}

impl Drop for One {
    fn drop(&mut self) {
        ALL.lock().unwrap().retain(|each| *each != self.0);
    }
}

/// Makes the voices of `scenes` and then `lesson` as the lesson.json beside
/// the draft at `path`, with `record`, what it is made of, kept for the next
/// time. All of it takes its place only once every voice is made, that of a
/// lecture there only while it is still the one of the stamp `was`.
fn make(
    path: &Path,
    was: Option<&str>,
    lesson: &str,
    scenes: &[Scene],
    between: u64,
    record: &str,
) -> Result<Made, String> {
    let parts = made(parts(path)?)?;
    let making = parts.join(MAKING);
    let folder = path.parent().ok_or("강의 폴더가 없습니다")?;
    let why = |e: io::Error| format!("강의를 저장하지 못했습니다: {e}");
    for Scene { file, .. } in scenes {
        scene_file(file)?;
    }
    let path = folder.join(LESSON);
    let _one = One::of(&parts).ok_or("이 강의를 만드는 중입니다. 끝난 뒤에 다시 만드세요")?;
    settle(&parts, Some(&path)).map_err(|e| {
        format!("만들다 만 강의의 음성을 전의 것으로 되돌리지 못해 만들지 않았습니다: {e}")
    })?;
    let same = || match std::fs::read(&path) {
        Ok(text) => Some(&*stamp_of_text(&text)) == was,
        Err(e) => e.kind() == io::ErrorKind::NotFound && was.is_none(),
    };
    let changed = "그 사이에 강의가 바뀌어 만들지 않았습니다. 「강의 만들기」를 다시 누르세요";
    if !same() {
        return Err(changed.into());
    }
    let write = || match was {
        // as one edited is, what it was at first kept
        Some(was) => match save(&path, None, was, lesson, false)? {
            Outcome::Saved(_) => Ok(()),
            Outcome::Changed => Err(changed.into()),
            Outcome::Denied => {
                Err("강의 파일이 읽기 전용이라 바꾸지 못했습니다. 전의 강의는 그대로입니다".into())
            }
        },
        None => files::replace(&path, |out| out.write_all(lesson.as_bytes())).map_err(why),
    };
    let all = || {
        made(making.clone())?;
        // all may be as they were
        let quiet = !scenes.is_empty() && make_voices(folder, scenes, between, &making)?;
        files::replace(&making.join(MADE), |out| out.write_all(record.as_bytes())).map_err(why)?;
        if !same() {
            return Err(changed.into());
        }
        // the record with them, as a lecture that is not of it is not told from one edited
        let puts = Puts {
            lesson: stamp_of_text(lesson.as_bytes()),
            voices: scenes
                .iter()
                .map(|Scene { file, .. }| (file.clone(), folder.join(file).exists()))
                .collect(),
            made: parts.join(MADE).exists(),
        };
        put(&parts, &puts).map_err(|e| format!("장면의 음성을 바꾸지 못했습니다: {e}"))?;
        write()?;
        Ok(quiet)
    };
    let done: Result<_, String> = all();
    match done {
        Ok(_) => clear(&making),
        Err(_) => drop(settle(&parts, None)),
    }
    Ok(Made { quiet: done?, path })
}

/// Whether `name` is of a file the app makes in `making`, also of one it was still writing (`files::replace`).
fn is_ours(name: &str) -> bool {
    let whole = name
        .strip_prefix('.')
        .and_then(|name| name.split_once(".hv-"));
    let name = whole.map_or(name, |(name, _)| name);
    let name = name.strip_suffix(HAD).unwrap_or(name);
    let is_number = |n: &str| !n.is_empty() && n.bytes().all(|b| b.is_ascii_digit());
    [MADE, PUTS].contains(&name) || name.strip_suffix(".wav").is_some_and(is_number)
}

/// Empties `making` of what the app put there.
fn clear(making: &Path) {
    // first of all, tried again on Windows: by one that stayed, voices put since would be put back
    let _ = files::rename(&making.join(PUTS), &making.join(MADE));
    for entry in std::fs::read_dir(making).into_iter().flatten().flatten() {
        if entry.file_name().to_str().is_some_and(is_ours) {
            let _ = std::fs::remove_file(entry.path());
        }
    }
    let _ = std::fs::remove_dir(making);
}

/// Makes the lecture of the draft at `path`, which is `stamp` and its
/// document `files` as the user approved them, and is so still: again when
/// there is one of the stamp `was`.
#[tauri::command(async)]
#[allow(clippy::too_many_arguments)]
pub fn voice_make(
    app: AppHandle,
    path: PathBuf,
    stamp: String,
    files: String,
    was: Option<String>,
    lesson: String,
    scenes: Vec<Scene>,
    between: u64,
    made: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Made, String> {
    picked.check(&store, &path)?;
    if !approve::is_still(store.root(), &path, &stamp, &files)? {
        return Err("초안이나 문서가 승인한 것과 달라 강의를 만들지 않았습니다. 녹음은 남아 있습니다. 바뀐 곳을 확인하고 다시 승인하세요".into());
    }
    let _awake = Awake::keep(&app);
    let mut done = make(&path, was.as_deref(), &lesson, &scenes, between, &made)?;
    done.path = files::real(&done.path);
    picked.allow(&done.path);
    Ok(done)
}

#[cfg(test)]
mod tests {
    use super::super::save::BEFORE;
    use super::super::tests::{empty, names};
    use super::*;

    /// `ms` of a tone as loud as `level`.
    fn tone(level: f32, ms: usize) -> Vec<f32> {
        (0..ms * 48)
            .map(|i| (i as f32 * 440.0 * std::f32::consts::TAU / 48_000.0).sin() * level)
            .collect()
    }

    /// The murmur of a room, `ms` of it.
    fn murmur(level: f32, ms: usize) -> Vec<f32> {
        let mut at = 1u32;
        (0..ms * 48)
            .map(|_| {
                at = at.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                (at as f32 / u32::MAX as f32 * 2.0 - 1.0) * level
            })
            .collect()
    }

    #[test]
    fn finds_the_voice_in_the_quiet_and_not_the_key_pressed() {
        let key = tone(0.3, 20);
        let said = [
            murmur(0.002, 200),
            key.clone(),
            murmur(0.002, 280),
            tone(0.02, 40),
            tone(0.2, 1000),
            // a stop between two syllables
            murmur(0.002, 150),
            tone(0.2, 300),
            tone(0.01, 50),
            murmur(0.002, 400),
            key,
            murmur(0.002, 100),
        ]
        .concat();
        assert_eq!(voice_in(&said), (440, 2100, None));
        // no more than there is of the quiet
        assert_eq!(voice_in(&tone(0.2, 500)), (0, 500, None));
        for nothing in [vec![], vec![0.0; 48_000], murmur(0.004, 2000)] {
            assert_eq!(voice_in(&nothing).2, Some(Wrong::Empty));
        }
        let quiet = [murmur(0.0005, 500), tone(0.01, 500), murmur(0.0005, 500)].concat();
        assert_eq!(voice_in(&quiet), (440, 1060, Some(Wrong::Quiet)));
        let mut torn = tone(1.4, 500);
        torn.iter_mut().for_each(|s| *s = s.clamp(-0.98, 0.98));
        assert_eq!(voice_in(&torn).2, Some(Wrong::Clipped));
    }

    #[test]
    fn parts_two_sentences_in_the_quiet_near_by() {
        // the second begun a little before the user went on, at 400 of it
        let said = [tone(0.2, 150), murmur(0.002, 150), tone(0.2, 500)].concat();
        let at = quietest(&said, 400);
        assert!((200..=250).contains(&at), "{at}");
        // all alike, where the user did; and as much of it as there is
        assert_eq!(quietest(&vec![0.0; 800 * 48], 400), 400);
        assert_eq!(quietest(&tone(0.2, 50), 40), 40);
    }

    #[test]
    fn names_a_voice_by_what_it_says() {
        let of = |say: &str, nth| {
            let sentence = Sentence {
                say: say.into(),
                nth,
            };
            sentence.name(MIC)
        };
        assert_eq!(of("좋습니다.", 0), of("좋습니다.", 0));
        assert_ne!(of("좋습니다.", 0), of("좋습니다.", 1));
        assert_ne!(of("좋습니다.", 0), of("좋습니다", 0));
    }

    #[test]
    fn the_voice_of_a_sentence_is_the_users_before_the_one_picked() {
        let folder = empty("voice-kinds");
        let sentence = Sentence {
            say: "안녕하세요.".into(),
            nth: 0,
        };
        let put = |kind: &str| {
            write_wav(&folder.join(sentence.name(kind)), &tone(0.01, 1000)).unwrap();
            // files made one right after another may be of one time
            std::thread::sleep(Duration::from_millis(20));
        };
        let has = |picked: Option<&str>| {
            let part = voice_of(&folder, &names(&folder), &sentence, picked)?;
            Some((part.file.rsplit_once('/').unwrap().1.to_owned(), part))
        };
        assert!(has(None).is_none());
        put("preset");
        put("own-0a1b2c3d");
        // the last made where none is picked, and none where the one picked is not there
        assert_eq!(has(None).unwrap().0, sentence.name("own-0a1b2c3d"));
        assert_eq!(has(Some("preset")).unwrap().0, sentence.name("preset"));
        assert!(has(Some("own-11111111")).is_none());

        let (name, part) = has(Some("preset")).unwrap();
        // however quiet, as no microphone is to be come nearer to
        assert!(!part.mic && part.wrong.is_none() && part.heard.is_none());
        std::fs::write(doubt_of(&folder, &name), "\"안녕히\"").unwrap();
        let (_, part) = has(Some("preset")).unwrap();
        assert_eq!(part.wrong, Some(Wrong::Differs));
        assert_eq!(part.heard.as_deref(), Some("안녕히"));

        put(MIC);
        let (name, part) = has(Some("preset")).unwrap();
        assert_eq!(name, sentence.name(MIC));
        assert!(part.mic && part.wrong == Some(Wrong::Quiet));
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn voices_of_two_sources_are_as_loud_as_each_other() {
        let folder = empty("voice-sources");
        let parts = made(parts(&folder.join("draft.json")).unwrap()).unwrap();
        // within one the second is quieter, and stays so
        for (name, level) in [
            ("a.mic.wav", 0.02),
            ("b.preset.wav", 0.2),
            ("c.preset.wav", 0.1),
        ] {
            write_wav(&parts.join(name), &tone(level, 1000)).unwrap();
        }
        let scene = |names: &[&str]| Scene {
            file: String::new(),
            parts: names
                .iter()
                .map(|name| Part {
                    file: format!("audio/.parts/{name}"),
                    from: 0,
                    to: 1000,
                    wrong: None,
                    heard: None,
                    mic: false,
                })
                .collect(),
        };
        let gains = evened(&folder, &[scene(&["a.mic.wav", "b.preset.wav"])]).unwrap();
        assert!((gains["mic"] - 10.0).abs() < 0.1 && gains["preset"] == 1.0);
        let gains = evened(&folder, &[scene(&["b.preset.wav", "c.preset.wav"])]).unwrap();
        assert_eq!(gains["preset"], 1.0);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn makes_the_lecture_as_loud_as_it_should_be() {
        let folder = empty("voice");
        let path = folder.join("draft.json");
        let parts = made(parts(&path).unwrap()).unwrap();
        // the second is quieter, and stays so
        for (name, level) in [("a.wav", 0.1), ("b.wav", 0.05)] {
            write_wav(&parts.join(name), &tone(level, 1000)).unwrap();
        }
        let part = |name: &str| Part {
            file: format!("audio/.parts/{name}"),
            from: 100,
            to: 900,
            wrong: None,
            heard: None,
            mic: false,
        };
        let scene = |file: &str, names: &[&str]| Scene {
            file: file.into(),
            parts: names.iter().map(|name| part(name)).collect(),
        };
        let scenes = [
            scene("audio/s 1.wav", &["a.wav", "b.wav"]),
            scene("audio/둘.wav", &["b.wav"]),
        ];
        let made = make(&path, None, "{}", &scenes, 350, "made").unwrap();
        assert!(!made.quiet);
        let [first, second] =
            ["s 1.wav", "둘.wav"].map(|name| samples_of(&folder.join("audio").join(name)).unwrap());
        assert_eq!((first.len(), second.len()), (1950 * 48, 800 * 48));
        assert!(first[810 * 48..1140 * 48].iter().all(|s| *s == 0.0));
        let mut loud = Loudness::new();
        loud.hear(&first);
        loud.hear(&second);
        assert!((loud.lufs().unwrap() - LOUD).abs() < 0.3);
        let most = |sound: &[f32]| sound.iter().fold(0f32, |m, s| m.max(s.abs()));
        let apart = most(&first[..800 * 48]) / most(&second);
        assert!((apart - 2.0).abs() < 0.1, "{apart}");
        assert_eq!(names(&folder), ["audio", LESSON]);
        assert_eq!(names(&parts), ["a.wav", "b.wav", MADE]);

        let first_stamp = stamp_of_text(b"{}");
        // one missing: nothing of what is there changes
        let missing = [
            scene("audio/s 1.wav", &["b.wav"]),
            scene("audio/x.wav", &["c.wav"]),
        ];
        assert!(make(&path, Some(&first_stamp), "other", &missing, 350, "").is_err());
        assert_eq!(std::fs::read_to_string(folder.join(LESSON)).unwrap(), "{}");
        assert_eq!(samples_of(&folder.join("audio/s 1.wav")).unwrap(), first);
        for out in ["../x.wav", "x.wav", "audio/.parts/x.wav", "/x.wav"] {
            assert!(
                make(
                    &path,
                    Some(&first_stamp),
                    "",
                    &[scene(out, &["a.wav"])],
                    0,
                    ""
                )
                .is_err(),
                "{out}"
            );
        }
        // one another program changed meanwhile, or made or took away, is left alone
        for was in [None, Some("other")] {
            assert!(make(&path, was, "again", &scenes[1..], 350, "").is_err());
        }
        assert_eq!(names(&folder), ["audio", LESSON]);
        // one that may not be written keeps its voices, and has no more of them
        let read_only = |on: bool| {
            let path = folder.join(LESSON);
            let mut permissions = std::fs::metadata(&path).unwrap().permissions();
            permissions.set_readonly(on);
            std::fs::set_permissions(&path, permissions).unwrap();
        };
        read_only(true);
        let others = [
            scene("audio/둘.wav", &["a.wav"]),
            scene("audio/new.wav", &["a.wav"]),
        ];
        assert!(make(&path, Some(&first_stamp), "again", &others, 350, "2").is_err());
        read_only(false);
        assert_eq!(samples_of(&folder.join("audio/둘.wav")).unwrap(), second);
        assert_eq!(names(&folder.join("audio")), [PARTS, "s 1.wav", "둘.wav"]);
        assert_eq!(std::fs::read_to_string(parts.join(MADE)).unwrap(), "made");

        // made again, what it was at first is kept, and a voice not made again is as it was
        make(
            &path,
            Some(&first_stamp),
            "again",
            &[scene("audio/둘.wav", &["a.wav"])],
            350,
            "2",
        )
        .unwrap();
        let read = |name: &str| std::fs::read_to_string(folder.join(name)).unwrap();
        assert_eq!((read(LESSON), read(BEFORE)), ("again".into(), "{}".into()));
        assert_eq!(read("audio/.parts/made.json"), "2");
        assert_eq!(samples_of(&folder.join("audio/s 1.wav")).unwrap(), first);
        assert_ne!(samples_of(&folder.join("audio/둘.wav")).unwrap(), second);
        assert_eq!(names(&parts), ["a.wav", "b.wav", MADE]);
        // with no voice to make
        make(&path, Some(&stamp_of_text(b"again")), "{}", &[], 350, "").unwrap();

        // too quiet to be made as loud
        write_wav(&parts.join("a.wav"), &tone(0.002, 1000)).unwrap();
        assert!(
            make(
                &path,
                Some(&first_stamp),
                "{}",
                &[scene("audio/q.wav", &["a.wav"])],
                350,
                ""
            )
            .unwrap()
            .quiet
        );
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_making_that_fails_leaves_all_as_it_was() {
        let folder = empty("voice-failed");
        let path = folder.join("draft.json");
        let parts = made(parts(&path).unwrap()).unwrap();
        write_wav(&parts.join("a.wav"), &tone(0.1, 1000)).unwrap();
        let scene = |file: &str, name: &str| Scene {
            file: file.into(),
            parts: vec![Part {
                file: format!("audio/.parts/{name}"),
                from: 0,
                to: 1000,
                wrong: None,
                heard: None,
                mic: false,
            }],
        };
        let one = [scene("audio/1.wav", "a.wav")];
        let there = [AUDIO, "draft.json", LESSON];
        make(&path, None, "{}", &one, 350, "1").unwrap();
        std::fs::write(&path, "").unwrap();
        let stamp = stamp_of_text(b"{}");

        // its record cannot take its place: the lecture is not made without
        std::fs::remove_file(parts.join(MADE)).unwrap();
        std::fs::create_dir_all(parts.join(MADE).join("in the way")).unwrap();
        assert!(make(&path, Some(&stamp), "2", &one, 350, "2").is_err());
        std::fs::remove_dir_all(parts.join(MADE)).unwrap();
        let read = |file: PathBuf| std::fs::read_to_string(file).unwrap();
        assert_eq!(read(folder.join(LESSON)), "{}");
        assert_eq!(names(&folder), there);
        assert_eq!(names(&parts), ["a.wav"]);

        // the lecture cannot be written: its record is the one before
        std::fs::write(parts.join(MADE), "1").unwrap();
        let lesson = folder.join(LESSON);
        let writable = std::fs::metadata(&lesson).unwrap().permissions();
        let mut readonly = writable.clone();
        readonly.set_readonly(true);
        std::fs::set_permissions(&lesson, readonly).unwrap();
        assert!(make(&path, Some(&stamp), "2", &one, 350, "2").is_err());
        std::fs::set_permissions(&lesson, writable).unwrap();
        assert_eq!(
            (read(lesson), read(parts.join(MADE))),
            ("{}".into(), "1".into())
        );
        assert_eq!(names(&parts), ["a.wav", MADE]);

        // stopped while the voices are made
        std::fs::create_dir_all(parts.join(MAKING).join("0.wav")).unwrap();
        assert!(make(&path, Some(&stamp), "2", &one, 350, "2").is_err());
        assert_eq!(read(parts.join(MADE)), "1");
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_making_the_program_ended_in_is_whole_or_undone() {
        let folder = empty("voice-ended");
        let lesson = folder.join(LESSON);
        let parts = made(parts(&folder.join("draft.json")).unwrap()).unwrap();
        let making = parts.join(MAKING);
        let (old, new) = (folder.join("audio/1.wav"), folder.join("audio/2.wav"));
        let puts = || Puts {
            lesson: stamp_of_text(b"new"),
            voices: vec![("audio/1.wav".into(), true), ("audio/2.wav".into(), false)],
            made: true,
        };
        let write = |file: &Path, text: &str| std::fs::write(file, text).unwrap();
        let read = |file: &Path| std::fs::read_to_string(file).unwrap_or_default();
        let begin = || {
            for (file, text) in [(&lesson, "old"), (&old, "old"), (&parts.join(MADE), "old")] {
                write(file, text);
            }
            let _ = std::fs::remove_file(&new);
            made(making.clone()).unwrap();
            for name in ["0.wav", "1.wav", MADE] {
                write(&making.join(name), "new");
            }
        };
        let state = || [&lesson, &old, &new, &parts.join(MADE)].map(|file| read(file));

        // before the lesson.json, all of the voices in their places or some of them
        for some in [false, true] {
            begin();
            put(&parts, &puts()).unwrap();
            assert_eq!(state(), ["old", "new", "new", "new"]);
            if some {
                std::fs::rename(&new, making.join("1.wav")).unwrap();
            }
            // undone in part, too
            files::rename(&making.join("0.wav.before"), &old).unwrap();
            settle(&parts, Some(&lesson)).unwrap();
            assert_eq!(state(), ["old", "old", "", "old"]);
            assert_eq!(names(&parts), [MADE]);
        }
        // after it
        begin();
        put(&parts, &puts()).unwrap();
        write(&lesson, "new");
        settle(&parts, Some(&lesson)).unwrap();
        assert_eq!(state(), ["new"; 4]);
        assert_eq!(names(&parts), [MADE]);
        // before any was put, the lecture alike to the letter
        begin();
        write(&lesson, "new");
        settle(&parts, Some(&lesson)).unwrap();
        assert_eq!(state(), ["new", "old", "", "old"]);
        // nor out of the folder of the voices, as one that came from another may say
        begin();
        let mut out = puts();
        out.voices[1] = ("lesson.json".into(), false);
        write(&making.join(PUTS), &serde_json::to_string(&out).unwrap());
        std::fs::remove_file(making.join("1.wav")).unwrap();
        settle(&parts, None).unwrap();
        assert_eq!(read(&lesson), "old");
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn one_lecture_is_made_at_a_time() {
        let folder = empty("voice-one");
        let path = folder.join("draft.json");
        let parts = parts(&path).unwrap();
        let one = One::of(&parts).unwrap();
        assert!(make(&path, None, "{}", &[], 0, "").is_err());
        assert!(One::of(&folder).is_some());
        drop(one);
        make(&path, None, "{}", &[], 0, "").unwrap();
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn the_tape_goes_with_the_reading() {
        let folder = empty("voice-tape");
        let file = TapeFile(folder.join(READING));
        std::fs::write(&file.0, "heard").unwrap();
        drop(file);
        assert!(names(&folder).is_empty());
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[cfg(unix)]
    #[test]
    fn writes_nothing_through_a_link_out_of_the_folder() {
        let (folder, outside) = (empty("voice-link"), empty("voice-outside"));
        let link = |to: &Path, at: &Path| std::os::unix::fs::symlink(to, at).unwrap();
        let path = folder.join("draft.json");
        std::fs::write(outside.join("0.wav"), "theirs").unwrap();
        for within in [
            "audio",
            "audio/.parts",
            "audio/.parts/making",
            "audio/.parts/takes",
        ] {
            let at = folder.join(within);
            std::fs::create_dir_all(at.parent().unwrap()).unwrap();
            link(&outside, &at);
            assert!(parts(&path).is_err(), "{within}");
            assert!(make(&path, None, "{}", &[], 0, "").is_err());
            std::fs::remove_file(at).unwrap();
        }
        // nor through one of the files there
        let parts = parts(&path).unwrap();
        let making = made(parts.join(MAKING)).unwrap();
        for name in [MADE, PUTS, "made.json.before", "0.wav.before"] {
            link(&outside.join("0.wav"), &making.join(name));
        }
        link(&outside.join("0.wav"), &parts.join(READING));
        fresh(&parts.join(READING))
            .unwrap()
            .write_all(b"heard")
            .unwrap();
        link(&outside.join("0.wav"), &parts.join(HEARD));
        write_wav(&parts.join(HEARD), &[0.0]).unwrap();
        // and what is not the app's stays
        std::fs::write(making.join("theirs.txt"), "").unwrap();
        make(&path, None, "{}", &[], 0, "").unwrap();
        assert_eq!(names(&making), ["theirs.txt"]);
        assert_eq!(names(&outside), ["0.wav"]);
        assert_eq!(
            std::fs::read_to_string(outside.join("0.wav")).unwrap(),
            "theirs"
        );
        std::fs::remove_dir_all(folder).unwrap();
        std::fs::remove_dir_all(outside).unwrap();
    }
}
