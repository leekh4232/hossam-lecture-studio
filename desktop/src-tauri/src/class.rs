//! A class kept as a lecture file (docs/LESSON.md 「수업을 강의로 저장하기」,
//! src/class/, src/shell/class.ts): the lecture's folder with a copy of the
//! document, the microphone's sound and what the page tells of the class
//! while it goes on, each written to the disk as it comes, and at the end the
//! sound cut into the scenes' files as the page works them out. A class whose
//! app was cut off is made into its lecture the same way at the next start.
//! Nothing of what is heard or written goes into a log or off the computer.

use std::collections::HashSet;
use std::fs::{File, Metadata};
use std::io::{self, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tauri::ipc::Request;
use tauri::{AppHandle, Emitter, Manager, State};

use crate::awake::Awake;
use crate::docs::MAIN;
use crate::files::{body, header, replace, Picked};
use crate::lesson::{LESSON, MOST};
use crate::record::mixer::{Mixer, Sound, LATENCY};
use crate::record::{self, convert, Meter, Source};
use crate::store::Store;

/// The folder in 문서 the lectures of classes go in.
const FOLDER: &str = "Hossam Lecture Studio";
/// What a lecture's folder has until it is whole: the sound, 16-bit mono at 48 kHz, and the notes.
const PARTS: &str = "recording";
const SOUND: &str = "sound.pcm";
const NOTES: &str = "notes.jsonl";
/// The folders of the classes not yet made into their lectures, in the app's data folder.
const LEFT: &str = "class.json";
/// The folder of a deck's files in the lecture's.
pub const DECK: &str = "deck";
/// The most a deck's folder may have, which is copied whole.
const DECK_BYTES: u64 = 500 * 1024 * 1024;
const DECK_FILES: usize = 5_000;
/// Frames to a millisecond, and bytes to a frame.
const FRAMES: i64 = 48;
const BYTES: u64 = 2;
/// What is kept free under the most a lecture may have: the notes, and what is heard until the end.
const ROOM: u64 = 64 << 20;
/// How long the microphone may be silent before it is taken for gone.
const LOST: Duration = Duration::from_secs(3);
/// How far the sound may be off the clock once `LOOKS` frames came, 40 ms and 10 s.
const OFF: i64 = 40 * FRAMES;
const LOOKS: i64 = 10_000 * FRAMES;
/// RNNoise's own two frames, which it holds back.
const HELD: i64 = 960;

// ---------- the sound ----------

/// The microphone's sound on its way to the file, as long as the clock says
/// the class went on: a late piece is waited for, and what drifts off for
/// good is put right by silence or by leaving some out.
struct Tape {
    file: BufWriter<File>,
    mixer: Mixer,
    /// Frames heard so far, and those when it last went on, which was `since`; none while paused.
    given: i64,
    base: i64,
    since: Option<Instant>,
    /// When something was last heard.
    heard: Instant,
    /// The least and the most it was behind the clock over the frames `looked` at.
    behind: (i64, i64),
    looked: i64,
    /// Frames still to be left out, as it ran ahead of the clock.
    skip: i64,
    failed: Option<String>,
}

const NO_LOOK: (i64, i64) = (i64::MAX, i64::MIN);

impl Tape {
    fn new(file: File, sound: Sound) -> Self {
        Self {
            file: BufWriter::new(file),
            mixer: Mixer::new(sound),
            given: 0,
            base: 0,
            since: None,
            heard: Instant::now(),
            behind: NO_LOOK,
            looked: 0,
            skip: 0,
            failed: None,
        }
    }

    fn go(&mut self, now: Instant) {
        self.base = self.given;
        self.since = Some(now);
        self.heard = now;
        self.behind = NO_LOOK;
        self.looked = 0;
        self.skip = 0;
    }

    /// The frames the clock says there are at `now`.
    fn due(&self, now: Instant) -> i64 {
        self.since.map_or(self.given, |since| {
            self.base + (now.duration_since(since).as_micros() as i64) * FRAMES / 1000
        })
    }

    fn is_lost(&self, now: Instant) -> bool {
        self.since.is_some() && now.duration_since(self.heard) > LOST
    }

    /// Mono samples at 48 kHz, the last of them just heard.
    fn hear(&mut self, samples: &[f32], now: Instant) {
        // after the microphone was gone, or the computer asleep, it waits for the user (`watch`)
        if self.since.is_none() || self.is_lost(now) {
            return;
        }
        self.heard = now;
        let due = self.due(now);
        if self.given == self.base {
            // what came before it went on
            self.skip = (samples.len() as i64 - (due - self.base)).max(0);
        }
        let left_out = self.skip.min(samples.len() as i64);
        self.skip -= left_out;
        let samples = &samples[left_out as usize..];
        let behind = due - self.given - samples.len() as i64;
        self.behind = (self.behind.0.min(behind), self.behind.1.max(behind));
        self.looked += samples.len() as i64;
        if self.looked >= LOOKS {
            let (least, most) = std::mem::replace(&mut self.behind, NO_LOOK);
            self.looked = 0;
            if least > OFF {
                self.push(&vec![0.0; least as usize]);
            } else if most < -OFF {
                self.skip = -most;
            }
        }
        self.push(samples);
    }

    fn push(&mut self, samples: &[f32]) {
        self.mixer.push_mic(self.given, samples);
        self.given += samples.len() as i64;
        let mixed = self.mixer.pull(self.given + LATENCY - HELD);
        self.write(mixed);
    }

    fn write(&mut self, mixed: Option<(i64, Vec<f32>)>) {
        let Some((_, stereo)) = mixed else { return };
        for frame in stereo.as_chunks::<2>().0 {
            let sample = (frame[0] * 32_767.0).round() as i16;
            if let Err(e) = self.file.write_all(&sample.to_le_bytes()) {
                self.failed
                    .get_or_insert(format!("녹음을 쓰지 못했습니다: {e}"));
                return;
            }
        }
    }

    /// Stops at `now`, on a whole millisecond: how many of them there are.
    fn pause(&mut self, now: Instant) -> i64 {
        if self.since.is_some() {
            // a microphone that was gone gave nothing to be waited for
            let due = if self.is_lost(now) { 0 } else { self.due(now) };
            let end = (due.max(self.given) + FRAMES - 1) / FRAMES * FRAMES;
            self.push(&vec![0.0; (end - self.given) as usize]);
            let mixed = self.mixer.flush(end);
            self.write(mixed);
            self.since = None;
        }
        if let Err(e) = self.file.flush() {
            self.failed
                .get_or_insert(format!("녹음을 쓰지 못했습니다: {e}"));
        }
        self.given / FRAMES
    }

    fn bytes(&self) -> u64 {
        self.given as u64 * BYTES
    }
}

// ---------- the class ----------

/// The microphone of a class, as 설정 「녹화」 and the start choose it.
#[derive(Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Microphone {
    id: String,
    volume: f32,
    denoise: f32,
    /// The automatic run's tone, which opens no microphone (test-driver builds only).
    #[cfg(feature = "test-driver")]
    #[serde(default)]
    synthetic: bool,
}

/// What gives the sound, until it is dropped.
enum Ear {
    Open {
        _meter: Meter,
    },
    #[cfg(feature = "test-driver")]
    Tone(Arc<AtomicBool>),
}

#[cfg(feature = "test-driver")]
impl Drop for Ear {
    fn drop(&mut self) {
        if let Ear::Tone(over) = self {
            over.store(true, Ordering::Relaxed);
        }
    }
}

struct Class {
    folder: PathBuf,
    notes: File,
    tape: Arc<Mutex<Tape>>,
    microphone: Microphone,
    ear: Option<Ear>,
    /// Set as the class ends, so its watch ends too.
    over: Arc<AtomicBool>,
    /// The page hears of a full disk and of its own buttons also behind other windows.
    _awake: Awake,
}

/// The class going on, if any.
#[derive(Default)]
pub struct Classes(Mutex<Option<Class>>);

/// Whether a class is being kept.
pub fn on(app: &AppHandle) -> bool {
    app.try_state::<Classes>()
        .is_some_and(|classes| classes.0.lock().unwrap().is_some())
}

/// Whether the class going on is the one in `folder`.
fn is_going(app: &AppHandle, folder: &Path) -> bool {
    let class = app.state::<Classes>();
    let class = class.0.lock().unwrap();
    class.as_ref().is_some_and(|class| class.folder == folder)
}

fn listen(microphone: &Microphone, tape: &Arc<Mutex<Tape>>) -> Result<Ear, String> {
    let tape = tape.clone();
    #[cfg(feature = "test-driver")]
    if microphone.synthetic {
        return Ok(tone(tape));
    }
    let heard = move |samples: &[f32], channels: usize, rate: u32| {
        let mono = convert::to_48k(&convert::channels(samples, channels, 1), 1, rate);
        tape.lock().unwrap().hear(&mono, Instant::now());
    };
    record::open(Source::Mic, &microphone.id, Box::new(heard))
        .map(|meter| Ear::Open { _meter: meter })
        .map_err(|unheard| unheard.why)
}

/// A tone that goes up by 100 Hz each second from 300 on and starts again after ten.
#[cfg(feature = "test-driver")]
fn tone(tape: Arc<Mutex<Tape>>) -> Ear {
    let over = Arc::new(AtomicBool::new(false));
    let ended = over.clone();
    std::thread::spawn(move || {
        let (began, mut at) = (Instant::now(), 0usize);
        while !ended.load(Ordering::Relaxed) {
            std::thread::sleep(Duration::from_millis(10));
            let to = began.elapsed().as_millis() as usize * FRAMES as usize;
            let samples: Vec<f32> = (at..to)
                .map(|i| {
                    let hz = 300 + 100 * (i / 48_000 % 10);
                    ((i % 48_000 * hz) as f32 * std::f32::consts::TAU / 48_000.0).sin() * 0.3
                })
                .collect();
            at = to;
            tape.lock().unwrap().hear(&samples, Instant::now());
        }
    });
    Ear::Tone(over)
}

/// The lecture's folder and its document, and what is copied for it.
#[derive(Serialize)]
pub struct Begun {
    folder: PathBuf,
    /// As the lecture says it.
    document: String,
}

/// What is copied of a deck besides its file: the name of its folder, and how many files of how many bytes.
#[derive(Serialize)]
pub struct Beside {
    folder: String,
    files: usize,
    bytes: u64,
}

/// What the lecture of the document at `path` copies its folder for, to be shown
/// before it is made; none when the document is one file. `slides` is whether an md is a deck.
#[tauri::command(async)]
pub fn class_deck(
    app: AppHandle,
    path: PathBuf,
    slides: bool,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Option<Beside>, String> {
    picked.check(&store, &path)?;
    if !calls_files(&path, slides)? {
        return Ok(None);
    }
    let (files, bytes) = files_beside(&path, &documents(&app)?.join(FOLDER))?;
    let folder = path.parent().and_then(Path::file_name);
    Ok(Some(Beside {
        folder: folder.unwrap_or_default().to_string_lossy().into_owned(),
        files: files.len(),
        bytes,
    }))
}

/// Makes the folder of the lecture `title` for the document `name`: a PDF,
/// whose bytes follow (`class_document`), or the deck at `deck`, copied with
/// its folder unless it is one file.
#[tauri::command(async)]
pub fn class_begin(
    app: AppHandle,
    title: String,
    name: String,
    deck: Option<PathBuf>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Begun, String> {
    if on(&app) {
        return Err("이미 수업을 저장하고 있습니다".into());
    }
    if let Some(deck) = &deck {
        picked.check(&store, deck)?;
    }
    let made = |folder: &Path| std::fs::create_dir(folder.join(PARTS));
    let folder = make_folder(&documents(&app)?, &title, deck.as_deref(), true, made)?;
    let document = match deck {
        Some(_) => format!("{DECK}/{name}"),
        None => name,
    };
    Ok(Begun { folder, document })
}

/// Makes a new folder for the lecture `title` in `documents`, with the document
/// at `beside` copied into its `DECK`, with its own folder when it needs that
/// (`calls_files`), and what `rest` puts there; nothing is left of one that failed.
pub fn make_folder(
    documents: &Path,
    title: &str,
    beside: Option<&Path>,
    slides: bool,
    rest: impl FnOnce(&Path) -> io::Result<()>,
) -> Result<PathBuf, String> {
    let top = documents.join(FOLDER);
    // looked at before anything is made
    let files = match beside {
        Some(document) if calls_files(document, slides)? => files_beside(document, &top)?.0,
        Some(document) => vec![document.file_name().ok_or("no file")?.into()],
        None => Vec::new(),
    };
    let why = |e: io::Error| format!("강의 폴더를 만들지 못했습니다: {e}");
    std::fs::create_dir_all(&top).map_err(why)?;
    if record::free_space(&top).is_some_and(|free| free < record::DISK_LEFT * 2) {
        return Err("문서 폴더의 디스크 공간이 1GB보다 적어 강의를 저장할 수 없습니다".into());
    }
    let folder = unused(&top, title).map_err(why)?;
    let made = || -> io::Result<()> {
        if let Some(from) = beside.and_then(Path::parent) {
            for file in &files {
                let to = folder.join(DECK).join(file);
                std::fs::create_dir_all(to.parent().unwrap_or(&folder))?;
                std::fs::copy(from.join(file), to)?;
            }
        }
        rest(&folder)
    };
    if let Err(e) = made() {
        let _ = remove(&folder);
        return Err(why(e));
    }
    Ok(folder)
}

/// The system's 문서, or the automatic run's own (HV_TEST_DOCUMENTS).
pub fn documents(app: &AppHandle) -> Result<PathBuf, String> {
    #[cfg(feature = "test-driver")]
    if let Some(folder) = std::env::var_os("HV_TEST_DOCUMENTS") {
        return Ok(folder.into());
    }
    app.path()
        .document_dir()
        .map_err(|e| format!("문서 폴더를 찾지 못했습니다: {e}"))
}

/// A new folder named `title` in `top`, with (2), (3) … when that is taken.
fn unused(top: &Path, title: &str) -> io::Result<PathBuf> {
    let mut folder = top.join(title);
    let mut n = 2;
    loop {
        match std::fs::create_dir(&folder) {
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
            made => return made.map(|()| folder),
        }
        folder = top.join(format!("{title} ({n})"));
        n += 1;
    }
}

fn unread(e: io::Error) -> String {
    format!("문서의 폴더를 읽지 못했습니다: {e}")
}

/// Whether the document at `deck` is more than its own file: an md that is a
/// deck (`slides`), whose server takes files by their places, or one that names a file of its folder.
fn calls_files(deck: &Path, slides: bool) -> Result<bool, String> {
    let is_md = |ext: &std::ffi::OsStr| {
        ext.eq_ignore_ascii_case("md") || ext.eq_ignore_ascii_case("markdown")
    };
    if slides && deck.extension().is_some_and(is_md) {
        return Ok(true);
    }
    let top = deck.parent().ok_or("no folder")?;
    let page = std::fs::read(deck).map_err(unread)?;
    let page = String::from_utf8_lossy(&page);
    // asked of the system rather than compared: macOS writes a Korean name in more ways than one
    let is_there = |path: &Path| {
        let copied = path.components().all(
            |part| matches!(part, Component::Normal(name) if !is_left_out(&name.to_string_lossy())),
        );
        let file = top.join(path);
        copied
            && file != deck
            && file
                .symlink_metadata()
                .is_ok_and(|meta| meta.is_file() && !is_hidden(&meta))
    };
    let is_beside = |word: &str| {
        let address = word.split(['?', '#']).next().unwrap_or_default();
        let address = percent_encoding::percent_decode_str(address).decode_utf8_lossy();
        // built for a folder of a web server, its files have that folder's name in front (html.rs `asked`)
        let base = address.starts_with('/') && !address.starts_with("//");
        let mut path = address.trim_start_matches("./").trim_start_matches('/');
        while !is_there(Path::new(path)) {
            match path.split_once('/') {
                Some((_, rest)) if base => path = rest,
                _ => return false,
            }
        }
        true
    };
    // whatever may be an address, in quotes or in the code around: a name may have brackets itself
    let words: HashSet<&str> = ["\"'`\\", "\"'`\\()<>[]{}=,;"]
        .iter()
        .flat_map(|ends| page.split(|c: char| c.is_whitespace() || ends.contains(c)))
        .filter(|word| word.contains('.') && word.len() < 1000)
        .collect();
    Ok(words.into_iter().any(is_beside))
}

/// What is not a deck's by its name: hidden, or what npm installed.
pub fn is_left_out(name: &str) -> bool {
    name.starts_with('.') || name == "node_modules"
}

/// Whether Windows hides the file, whatever its name.
pub fn is_hidden(_meta: &Metadata) -> bool {
    #[cfg(windows)]
    return std::os::windows::fs::MetadataExt::file_attributes(_meta) & 2 != 0;
    #[cfg(not(windows))]
    false
}

/// The files of the folder of `deck` and below, by their paths in it, and
/// their bytes: not hidden ones, links, what npm installed, nor those of `lectures`.
fn files_beside(deck: &Path, lectures: &Path) -> Result<(Vec<PathBuf>, u64), String> {
    let top = deck.parent().ok_or("no folder")?;
    let (mut files, mut bytes) = (Vec::new(), 0);
    let mut folders = vec![top.to_path_buf()];
    while let Some(folder) = folders.pop() {
        for entry in std::fs::read_dir(&folder).map_err(unread)? {
            let entry = entry.map_err(unread)?;
            let (path, name) = (entry.path(), entry.file_name());
            let meta = entry.metadata().map_err(unread)?;
            if is_left_out(&name.to_string_lossy()) || is_hidden(&meta) || path == lectures {
                continue;
            }
            if meta.is_dir() {
                folders.push(path);
            } else if meta.is_file() {
                bytes += meta.len();
                files.push(path.strip_prefix(top).unwrap_or(&path).to_path_buf());
            }
            if files.len() > DECK_FILES || bytes > DECK_BYTES {
                return Err(format!(
                    "문서가 든 폴더를 강의에 통째로 복사하는데, 파일이 {DECK_FILES}개나 500MB를 넘습니다. 문서에 쓰는 파일만 든 폴더로 옮긴 뒤 다시 하세요"
                ));
            }
        }
    }
    Ok((files, bytes))
}

/// The bytes of the lecture's document, a PDF as the viewer has it now.
#[tauri::command(async)]
pub fn class_document(request: Request<'_>) -> Result<(), String> {
    let folder = PathBuf::from(header(&request, "folder")?.into_owned());
    let name = header(&request, "name")?;
    // only into a folder being made, by a plain name
    if !folder.join(PARTS).is_dir() || Path::new(&*name).file_name() != Some((*name).as_ref()) {
        return Err("not the folder of a class".into());
    }
    std::fs::write(folder.join(&*name), body(&request)?)
        .map_err(|e| format!("문서를 복사하지 못했습니다: {e}"))
}

/// Starts keeping the class in `folder`: its notes begin with `head`, and its sound with now.
#[tauri::command(async)]
pub fn class_go(
    app: AppHandle,
    folder: PathBuf,
    head: String,
    microphone: Microphone,
    store: State<Store>,
) -> Result<(), String> {
    let parts = folder.join(PARTS);
    let why = |e: io::Error| format!("수업을 저장할 파일을 만들지 못했습니다: {e}");
    let sound = File::create_new(parts.join(SOUND)).map_err(why)?;
    let mut notes = File::create_new(parts.join(NOTES)).map_err(why)?;
    writeln!(notes, "{head}").map_err(why)?;
    let tape = Arc::new(Mutex::new(Tape::new(
        sound,
        Sound {
            mic_on: true,
            mic_volume: microphone.volume,
            denoise: microphone.denoise,
            system_on: false,
            system_volume: 0.0,
        },
    )));
    let ear = listen(&microphone, &tape)?;
    change_left(store.root(), |left| left.push(folder.clone())).map_err(why)?;
    let over = Arc::new(AtomicBool::new(false));
    tape.lock().unwrap().go(Instant::now());
    watch(app.clone(), folder.clone(), tape.clone(), over.clone());
    *app.state::<Classes>().0.lock().unwrap() = Some(Class {
        folder,
        notes,
        tape,
        microphone,
        ear: Some(ear),
        over,
        _awake: Awake::keep(&app),
    });
    crate::menu::refresh(&app);
    Ok(())
}

/// Looks after a class: one whose microphone is gone waits for the user
/// (`class-lost`, with its milliseconds so far), and one that runs out of
/// room is to end (`class-full`, with why).
fn watch(app: AppHandle, folder: PathBuf, tape: Arc<Mutex<Tape>>, over: Arc<AtomicBool>) {
    std::thread::spawn(move || {
        let document = size_of(&folder);
        while !over.load(Ordering::Relaxed) {
            std::thread::sleep(Duration::from_millis(500));
            let now = Instant::now();
            let (lost, bytes, failed) = {
                let mut tape = tape.lock().unwrap();
                let lost = tape.is_lost(now).then(|| tape.pause(now));
                (lost, tape.bytes(), tape.failed.take())
            };
            if let Some(ms) = lost {
                let _ = app.emit_to(MAIN, "class-lost", ms);
            }
            // the scenes' files are cut from the sound, which is let go of after
            let low =
                record::free_space(&folder).is_some_and(|free| free < record::DISK_LEFT + bytes);
            let why = if let Some(why) = failed {
                why
            } else if low {
                "디스크 공간이 모자라 수업 저장을 끝냈습니다. 그때까지의 수업은 저장했습니다".into()
            } else if bytes + document + ROOM > MOST {
                "강의 파일의 상한인 2GB에 가까워 수업 저장을 끝냈습니다. 이어지는 수업은 새로 저장하세요".into()
            } else {
                continue;
            };
            let _ = app.emit_to(MAIN, "class-full", why);
            return;
        }
    });
}

/// The bytes of all in `folder`.
fn size_of(folder: &Path) -> u64 {
    let entries = std::fs::read_dir(folder).into_iter().flatten().flatten();
    entries
        .filter_map(|entry| Some((entry.path(), entry.metadata().ok()?)))
        .map(|(path, meta)| {
            if meta.is_dir() {
                size_of(&path)
            } else {
                meta.len()
            }
        })
        .sum()
}

/// Writes down `note`, a line of the class's notes.
#[tauri::command]
pub fn class_note(note: String, classes: State<Classes>) -> Result<(), String> {
    match classes.0.lock().unwrap().as_mut() {
        Some(class) => writeln!(class.notes, "{note}").map_err(|e| e.to_string()),
        None => Err("no class".into()),
    }
}

/// Pauses the class, or goes on with it: the milliseconds of its sound so far.
#[tauri::command(async)]
pub fn class_pause(paused: bool, classes: State<Classes>) -> Result<i64, String> {
    if !paused {
        listen_again(&classes)?;
    }
    let mut class = classes.0.lock().unwrap();
    let class = class.as_mut().ok_or("no class")?;
    if paused {
        return Ok(class.tape.lock().unwrap().pause(Instant::now()));
    }
    let mut tape = class.tape.lock().unwrap();
    tape.go(Instant::now());
    Ok(tape.given / FRAMES)
}

/// Opens a microphone that was gone anew.
fn listen_again(classes: &Classes) -> Result<(), String> {
    let gone = {
        let mut class = classes.0.lock().unwrap();
        let class = class.as_mut().ok_or("no class")?;
        let gone = class.tape.lock().unwrap().heard.elapsed() > LOST;
        gone.then(|| {
            (
                class.ear.take(),
                class.microphone.clone(),
                class.tape.clone(),
            )
        })
    };
    // not under the locks, which the page's other questions and what it hears take
    let Some((before, microphone, tape)) = gone else {
        return Ok(());
    };
    drop(before);
    let ear = listen(&microphone, &tape)?;
    if let Some(class) = classes.0.lock().unwrap().as_mut() {
        class.ear = Some(ear);
    }
    Ok(())
}

/// Ends the class's sound and its notes, which `class_kept` has.
#[tauri::command(async)]
pub fn class_stop(app: AppHandle) {
    stop(&app);
    crate::menu::refresh(&app);
}

fn stop(app: &AppHandle) {
    let class = app.state::<Classes>().0.lock().unwrap().take();
    if let Some(mut class) = class {
        class.over.store(true, Ordering::Relaxed);
        class.tape.lock().unwrap().pause(Instant::now());
        // not under the tape's lock, which what it hears takes
        drop(class.ear.take());
    }
}

/// Ends a class as the app does; the next start makes its lecture.
pub fn end_on_exit(app: &AppHandle) {
    if app.try_state::<Classes>().is_some() {
        stop(app);
    }
}

/// How loud the microphone came in since it was last asked, 0 to 1.
#[tauri::command]
pub fn class_level(classes: State<Classes>) -> f32 {
    let class = classes.0.lock().unwrap();
    class
        .as_ref()
        .map_or(0.0, |class| class.tape.lock().unwrap().mixer.take_peak())
}

// ---------- the lecture made of it ----------

/// What was kept of a class: its notes, and the milliseconds of its sound.
#[derive(Serialize)]
pub struct Kept {
    notes: String,
    ms: u64,
}

fn left_in(root: &Path) -> io::Result<Vec<PathBuf>> {
    match std::fs::read(root.join(LEFT)) {
        // before there could be more than one, it had one alone
        Ok(left) => Ok(serde_json::from_slice(&left)
            .or_else(|_| serde_json::from_slice(&left).map(|one| vec![one]))?),
        Err(e) if e.kind() == io::ErrorKind::NotFound => Ok(Vec::new()),
        Err(e) => Err(e),
    }
}

/// Changes which classes are left: one may start while another is made into its lecture.
fn change_left(root: &Path, change: impl FnOnce(&mut Vec<PathBuf>)) -> io::Result<()> {
    static CHANGING: Mutex<()> = Mutex::new(());
    let _changing = CHANGING.lock().unwrap();
    let mut left = left_in(root)?;
    change(&mut left);
    replace(&root.join(LEFT), |out| {
        Ok(serde_json::to_writer(out, &left)?)
    })
}

/// Lets go of the class in `folder`.
fn forget(root: &Path, folder: &Path) {
    let _ = change_left(root, |left| left.retain(|one| one != folder));
}

/// The folders of the classes ended and not yet made into their lectures, also those of an app cut off.
#[tauri::command(async)]
pub fn class_left(app: AppHandle, store: State<Store>) -> Result<Vec<PathBuf>, String> {
    let mut left = left_in(store.root())
        .map_err(|e| format!("끝내지 못한 수업의 목록을 읽지 못했습니다: {e}"))?;
    left.retain(|folder| {
        let is_there = folder.join(PARTS).is_dir();
        // moved or thrown away by the user since, and not on a disk that is away
        if !is_there && folder.parent().is_some_and(Path::is_dir) {
            forget(store.root(), folder);
        }
        is_there && !is_going(&app, folder)
    });
    Ok(left)
}

/// Whether the class in `folder` is one of those left.
fn check_left(app: &AppHandle, root: &Path, folder: &PathBuf) -> Result<(), String> {
    let left = left_in(root).map_err(|e| e.to_string())?;
    if !left.contains(folder) || is_going(app, folder) {
        return Err("not a class left".into());
    }
    Ok(())
}

/// What was kept of the class left in `folder`.
#[tauri::command(async)]
pub fn class_kept(folder: PathBuf, app: AppHandle, store: State<Store>) -> Result<Kept, String> {
    check_left(&app, store.root(), &folder)?;
    let parts = folder.join(PARTS);
    let why = |e: io::Error| {
        format!(
            "저장하던 수업을 읽지 못했습니다: {e}\n\n{}",
            folder.display()
        )
    };
    let notes = std::fs::read(parts.join(NOTES)).map_err(why)?;
    let sound = std::fs::metadata(parts.join(SOUND)).map_err(why)?;
    Ok(Kept {
        notes: String::from_utf8_lossy(&notes).into_owned(),
        ms: sound.len() / BYTES / FRAMES as u64,
    })
}

/// A scene's voice: where it goes in the lecture, and the milliseconds of the sound it is.
#[derive(Deserialize)]
pub struct Cut {
    file: String,
    from: u64,
    to: u64,
}

/// Makes the class left in `folder` into its lecture: the voices cut from its sound, and
/// `lesson` as its lesson.json, written last. What it was made of goes only then.
#[tauri::command(async)]
pub fn class_finish(
    folder: PathBuf,
    lesson: String,
    cuts: Vec<Cut>,
    app: AppHandle,
    store: State<Store>,
    picked: State<Picked>,
) -> Result<PathBuf, String> {
    check_left(&app, store.root(), &folder)?;
    let _awake = Awake::keep(&app);
    let made = finish(&folder, &lesson, &cuts)
        .map_err(|e| format!("강의로 마무리하지 못했습니다: {e}\n\n{}", folder.display()))?;
    forget(store.root(), &folder);
    let _ = remove(&folder.join(PARTS));
    let made = crate::files::real(&made);
    picked.allow(&made);
    Ok(made)
}

fn finish(folder: &Path, lesson: &str, cuts: &[Cut]) -> io::Result<PathBuf> {
    let mut sound = File::open(folder.join(PARTS).join(SOUND))?;
    let bytes = |ms: u64| ms * FRAMES as u64 * BYTES;
    for Cut { file, from, to } in cuts {
        let path = folder.join(file);
        std::fs::create_dir_all(path.parent().unwrap_or(folder))?;
        sound.seek(SeekFrom::Start(bytes(*from)))?;
        let length = bytes(to.saturating_sub(*from));
        replace(&path, |out| {
            out.write_all(&wav_header(length as u32))?;
            if io::copy(&mut (&mut sound).take(length), out)? < length {
                return Err(io::ErrorKind::UnexpectedEof.into());
            }
            Ok(())
        })?;
    }
    let path = folder.join(LESSON);
    replace(&path, |out| out.write_all(lesson.as_bytes()))?;
    Ok(path)
}

/// Lets go of the folder of a class that did not start: one with no sound at all.
#[tauri::command(async)]
pub fn class_drop(folder: PathBuf, app: AppHandle, store: State<Store>) -> Result<(), String> {
    let parts = folder.join(PARTS);
    let empty = std::fs::metadata(parts.join(SOUND)).map_or(true, |sound| sound.len() == 0);
    if is_going(&app, &folder) || !parts.is_dir() || !empty || folder.join(LESSON).exists() {
        return Err("not a class that did not start".into());
    }
    forget(store.root(), &folder);
    remove(&folder).map_err(|e| e.to_string())
}

/// Removes a folder made here, one file after another: `remove_dir_all` fails
/// on a 문서 folder that Windows has from another computer.
fn remove(folder: &Path) -> io::Result<()> {
    for entry in std::fs::read_dir(folder)? {
        let entry = entry?;
        if entry.file_type()?.is_dir() {
            remove(&entry.path())?;
        } else {
            std::fs::remove_file(entry.path())?;
        }
    }
    std::fs::remove_dir(folder)
}

/// The header of a WAV of `length` bytes: 16-bit mono at 48 kHz.
fn wav_header(length: u32) -> Vec<u8> {
    const RATE: u32 = 48_000;
    [
        b"RIFF",
        &(length + 36).to_le_bytes()[..],
        b"WAVEfmt ",
        &16u32.to_le_bytes(),
        &1u16.to_le_bytes(), // PCM
        &1u16.to_le_bytes(), // one channel
        &RATE.to_le_bytes(),
        &(RATE * BYTES as u32).to_le_bytes(),
        &(BYTES as u16).to_le_bytes(),
        &16u16.to_le_bytes(),
        b"data",
        &length.to_le_bytes(),
    ]
    .concat()
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lesson::tests::empty;

    fn tape(folder: &Path) -> Tape {
        let sound = Sound {
            mic_on: true,
            mic_volume: 1.0,
            denoise: 0.0,
            system_on: false,
            system_volume: 0.0,
        };
        Tape::new(File::create(folder.join(SOUND)).unwrap(), sound)
    }

    fn samples_of(path: &Path, skip: usize) -> Vec<i16> {
        let bytes = std::fs::read(path).unwrap();
        let (pairs, _) = bytes[skip..].as_chunks::<2>();
        pairs.iter().map(|b| i16::from_le_bytes(*b)).collect()
    }

    /// Has `tape` hear 10 ms pieces from `from` to `to` milliseconds, each `late` after it was said.
    fn say(tape: &mut Tape, start: Instant, from: u64, to: u64, late: impl Fn(u64) -> u64) {
        for ms in (from..to).step_by(10) {
            let at = start + Duration::from_millis(ms + 10 + late(ms));
            tape.hear(&[0.5; 480], at);
        }
    }

    #[test]
    fn keeps_the_sound_to_the_clock() {
        let folder = empty("tape");
        let mut tape = tape(&folder);
        let start = Instant::now();
        tape.go(start);
        // late now and then, which is no gap
        say(&mut tape, start, 0, 1000, |ms| {
            if ms % 100 == 0 {
                30
            } else {
                0
            }
        });
        assert_eq!(tape.pause(start + Duration::from_millis(1000)), 1000);
        // what is said while paused is not kept
        say(&mut tape, start, 1000, 3000, |_| 0);
        assert_eq!(tape.pause(start + Duration::from_millis(3000)), 1000);
        // half a piece came before it went on
        let again = start + Duration::from_millis(5000);
        tape.go(again);
        tape.hear(&[0.5; 480], again + Duration::from_millis(5));
        say(&mut tape, again, 5, 505, |_| 0);
        assert_eq!(tape.pause(again + Duration::from_millis(505)), 1505);
        let sound = samples_of(&folder.join(SOUND), 0);
        assert_eq!(sound.len(), 1505 * 48);
        assert!(sound.iter().all(|&s| s > 16_000));
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn puts_right_a_sound_that_drifts() {
        let folder = empty("drift");
        // behind by 100 ms for good, then ahead by as much
        for off in [100, -100] {
            let mut tape = tape(&folder);
            let start = Instant::now();
            tape.go(start);
            for ms in (0..25_000).step_by(10) {
                let off = if ms < 1000 { 0 } else { off };
                let at = start + Duration::from_millis((ms + 10 + off) as u64);
                tape.hear(&[0.5; 480], at);
            }
            // paused before the last of it is said, so that nothing is filled up
            let kept = tape.pause(start);
            assert!((kept - 25_000 - off).abs() <= 1, "{off}: {kept}");
        }
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn waits_for_the_user_once_the_microphone_is_gone() {
        let folder = empty("lost");
        let mut tape = tape(&folder);
        let start = Instant::now();
        tape.go(start);
        say(&mut tape, start, 0, 1000, |_| 0);
        let woken = start + Duration::from_secs(3600);
        // an hour asleep is no hour of silence
        tape.hear(&[0.5; 480], woken);
        assert!(tape.is_lost(woken));
        assert_eq!(tape.pause(woken), 1000);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn makes_the_lecture_of_what_was_kept_and_again_when_cut_off() {
        let folder = empty("class");
        std::fs::create_dir(folder.join(PARTS)).unwrap();
        let sound: Vec<u8> = (0..1000 * 48)
            .flat_map(|i| ((i / 48) as i16).to_le_bytes())
            .collect();
        std::fs::write(folder.join(PARTS).join(SOUND), &sound).unwrap();
        let cut = |file: &str, from, to| Cut {
            file: file.into(),
            from,
            to,
        };
        // more than there is: nothing says it is whole, and what it is made of stays
        assert!(finish(&folder, "{}", &[cut("audio/s001.wav", 0, 1001)]).is_err());
        assert!(!folder.join(LESSON).exists() && !folder.join("audio/s001.wav").exists());
        let cuts = [
            cut("audio/s001.wav", 0, 300),
            cut("audio/s002.wav", 300, 1000),
        ];
        for _ in 0..2 {
            let made = finish(&folder, "{}", &cuts).unwrap();
            assert_eq!(std::fs::read_to_string(made).unwrap(), "{}");
        }
        let head = std::fs::read(folder.join("audio/s001.wav")).unwrap();
        assert_eq!(head[..44], wav_header(300 * 96));
        let second = samples_of(&folder.join("audio/s002.wav"), 44);
        assert_eq!(
            (second.len(), second[0], second[700 * 48 - 1]),
            (700 * 48, 300, 999)
        );
        assert!(folder.join(PARTS).join(SOUND).exists());
        remove(&folder).unwrap();
        assert!(!folder.exists());
    }

    #[test]
    fn keeps_every_class_left() {
        let root = empty("left");
        let [a, b] = ["수업", "수업 (2)"].map(PathBuf::from);
        for folder in [&a, &b] {
            change_left(&root, |left| left.push(folder.clone())).unwrap();
        }
        assert_eq!(left_in(&root).unwrap(), [a.clone(), b.clone()]);
        forget(&root, &a);
        assert_eq!(left_in(&root).unwrap(), [b]);
        std::fs::write(root.join(LEFT), "\"수업\"").unwrap();
        assert_eq!(left_in(&root).unwrap(), [a]);
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn tells_a_deck_of_one_file() {
        let folder = empty("one");
        std::fs::create_dir(folder.join("assets")).unwrap();
        for name in [
            "assets/a b.js",
            "pic.png",
            "a (1).png",
            ".env",
            "\u{1100}\u{1161}.png",
            "secret.txt",
        ] {
            std::fs::write(folder.join(name), "x").unwrap();
        }
        let deck = folder.join("index.html");
        for (page, calls) in [
            ("<script>x.assets=1;\"index.html\"</script><img src=\"data:image/png;base64,/assets\">", false),
            ("<a href=\"https://a.b/pic.png\">pic</a>", false),
            ("<script src=\"./assets/a%20b.js?v=1\"></script>", true),
            ("<script>f({src:\"/pic.png\"})</script>", true),
            ("<script src=\"/lectures/statistics/assets/a%20b.js\"></script>", true),
            ("<script src=\"/lectures/index.html\"></script>", false),
            ("<img src=\"//a.b/pic.png\">", false),
            ("<style>a{background:url(pic.png)}</style>", true),
            ("<img src='./a%20(1).png'>", true),
            // a hidden file is never copied, so naming it calls for nothing
            ("<script>f('.env', './.env')</script>", false),
            #[cfg(target_os = "macos")]
            ("<img src='\u{ac00}.png'>", true),
        ] {
            std::fs::write(&deck, page).unwrap();
            assert_eq!(calls_files(&deck, true).unwrap(), calls, "{page}");
        }
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn copies_a_deck_without_what_is_not_its() {
        let folder = empty("deck");
        for name in [
            "assets/a.js",
            "node_modules/x/b.js",
            ".git/config",
            "lectures/old/lesson.json",
        ] {
            let file = folder.join(name);
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file, "x").unwrap();
        }
        std::fs::write(folder.join(".env"), "x").unwrap();
        std::fs::write(folder.join("index.html"), "x").unwrap();
        #[cfg(unix)]
        std::os::unix::fs::symlink("/etc", folder.join("out")).unwrap();
        let (mut files, bytes) =
            files_beside(&folder.join("index.html"), &folder.join("lectures")).unwrap();
        assert_eq!(bytes, 2);
        files.sort();
        assert_eq!(
            files,
            [Path::new("assets").join("a.js"), "index.html".into()]
        );
        let names: Vec<_> = (0..3).map(|_| unused(&folder, "수업").unwrap()).collect();
        assert_eq!(
            names,
            ["수업", "수업 (2)", "수업 (3)"].map(|name| folder.join(name))
        );
        std::fs::remove_dir_all(folder).unwrap();
    }
}
