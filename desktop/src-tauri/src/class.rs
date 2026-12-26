//! A class kept as a lecture file (docs/LESSON.md 「수업을 강의로 저장하기」,
//! src/class/, src/shell/class.ts): the lecture's folder with a copy of the
//! document, the microphone's sound and what the page tells of the class
//! while it goes on, each written to the disk as it comes, and at the end the
//! sound cut into the scenes' files as the page works them out. A class whose
//! app was cut off is made into its lecture the same way at the next start.
//! Nothing of what is heard or written goes into a log or off the computer.

use std::collections::HashSet;
use std::fs::{File, Metadata};
use std::io::{self, Write};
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
use crate::lesson::{DRAFT, LESSON, MOST};
use crate::record;
use crate::record::tape::{cut, listen, Ear, Microphone, Tape, BYTES, FRAMES};
use crate::store::Store;

/// The folder in 문서 the lectures of classes go in.
const FOLDER: &str = "Hossam Lecture Studio";
/// What a lecture's folder has until it is whole: the sound, 16-bit mono at 48 kHz, and the notes.
const PARTS: &str = "recording";
const SOUND: &str = "sound.pcm";
const NOTES: &str = "notes.jsonl";
/// The folders of the classes not yet made into their lectures, and of the
/// lectures being made, in the app's data folder.
const LEFT: &str = "class.json";
/// The folder of a deck's files in the lecture's.
pub const DECK: &str = "deck";
/// The most a deck's folder may have, which is copied whole.
const DECK_BYTES: u64 = 500 * 1024 * 1024;
const DECK_FILES: usize = 5_000;
/// What is kept free under the most a lecture may have: the notes, and what is heard until the end.
const ROOM: u64 = 64 << 20;

// ---------- the class ----------

// ---------- the class ----------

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
    let documents = documents(&app)?;
    let folder = make_folder(store.root(), &documents, &title, deck.as_deref(), true)?;
    let document = match deck {
        Some(_) => format!("{DECK}/{name}"),
        None => name,
    };
    Ok(Begun { folder, document })
}

/// Makes a new folder for the lecture `title` in `documents`, with the document
/// at `beside` copied into its `DECK`, with its own folder when it needs that
/// (`calls_files`); nothing is left of one that failed. It has its `PARTS` and
/// is one of those left from the start, as the copy may be cut off (`class_left`).
pub fn make_folder(
    root: &Path,
    documents: &Path,
    title: &str,
    beside: Option<&Path>,
    slides: bool,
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
        std::fs::create_dir(folder.join(PARTS))?;
        change_left(root, |left| left.push(folder.clone()))?;
        if let Some(from) = beside.and_then(Path::parent) {
            for file in &files {
                let to = folder.join(DECK).join(file);
                std::fs::create_dir_all(to.parent().unwrap_or(&folder))?;
                std::fs::copy(from.join(file), to)?;
            }
        }
        Ok(())
    };
    if let Err(e) = made() {
        drop_folder(root, &folder);
        return Err(why(e));
    }
    Ok(folder)
}

/// Removes a folder `make_folder` made, for what did not come of it.
pub fn drop_folder(root: &Path, folder: &Path) {
    let _ = remove(folder);
    forget(root, folder);
}

/// Lets go of a folder `make_folder` made, whose lecture is whole.
pub fn made_whole(root: &Path, folder: &Path) {
    forget(root, folder);
    let _ = remove(&folder.join(PARTS));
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
) -> Result<(), String> {
    let parts = folder.join(PARTS);
    let why = |e: io::Error| format!("수업을 저장할 파일을 만들지 못했습니다: {e}");
    let sound = File::create_new(parts.join(SOUND)).map_err(why)?;
    let mut notes = File::create_new(parts.join(NOTES)).map_err(why)?;
    writeln!(notes, "{head}").map_err(why)?;
    let tape = Arc::new(Mutex::new(Tape::new(sound, &microphone)));
    let ear = listen(&microphone, &tape)?;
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
                (lost, tape.bytes(), tape.take_failed())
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
    Ok(tape.ms())
}

/// Opens a microphone that was gone anew.
fn listen_again(classes: &Classes) -> Result<(), String> {
    let gone = {
        let mut class = classes.0.lock().unwrap();
        let class = class.as_mut().ok_or("no class")?;
        let gone = class.tape.lock().unwrap().is_gone();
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
        .map_or(0.0, |class| class.tape.lock().unwrap().take_peak())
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

/// Whether `file` surely has nothing: one that is there but cannot be looked at may have a class.
fn is_empty(file: &Path) -> bool {
    match std::fs::metadata(file) {
        Ok(meta) => meta.len() == 0,
        Err(e) => e.kind() == io::ErrorKind::NotFound,
    }
}

/// Whether nothing of a class was heard into `folder`.
fn is_unheard(folder: &Path) -> bool {
    is_empty(&folder.join(PARTS).join(SOUND))
}

/// Whether the class in `folder` never began: it was cut off while it was being made.
fn is_unbegun(folder: &Path) -> bool {
    is_unheard(folder) && is_empty(&folder.join(PARTS).join(NOTES))
}

/// Whether something was written in the class in `folder`, or may have been, as its notes cannot be read.
fn is_written(folder: &Path) -> bool {
    match std::fs::read_to_string(folder.join(PARTS).join(NOTES)) {
        Ok(notes) => notes.contains("\"ink\""),
        Err(e) => e.kind() != io::ErrorKind::NotFound,
    }
}

/// The folders of the classes ended and not yet made into their lectures, also
/// those of an app cut off; one cut off before its class began is removed.
#[tauri::command(async)]
pub fn class_left(app: AppHandle, store: State<Store>) -> Result<Vec<PathBuf>, String> {
    // the window's page asks as it starts: a class still going lost its page (main.ts `openAgain`)
    end_on_exit(&app);
    let mut left = left_in(store.root())
        .map_err(|e| format!("끝내지 못한 수업의 목록을 읽지 못했습니다: {e}"))?;
    left.retain(|folder| !is_going(&app, folder) && is_to_finish(store.root(), folder));
    Ok(left)
}

/// Whether there is a class to finish in `folder`, one of those left; the others are let go of.
fn is_to_finish(root: &Path, folder: &Path) -> bool {
    if !folder.join(PARTS).is_dir() {
        // moved or thrown away by the user since, and not on a disk that is away
        if folder.parent().is_some_and(Path::is_dir) {
            forget(root, folder);
        }
        return false;
    }
    if !is_unbegun(folder) {
        return true;
    }
    if [LESSON, DRAFT]
        .iter()
        .any(|made| folder.join(made).exists())
    {
        made_whole(root, folder);
    } else {
        drop_folder(root, folder);
    }
    false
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
    made_whole(store.root(), &folder);
    let made = crate::files::real(&made);
    picked.allow(&made);
    Ok(made)
}

fn finish(folder: &Path, lesson: &str, cuts: &[Cut]) -> io::Result<PathBuf> {
    let mut sound = File::open(folder.join(PARTS).join(SOUND))?;
    for Cut { file, from, to } in cuts {
        let path = folder.join(file);
        std::fs::create_dir_all(path.parent().unwrap_or(folder))?;
        cut(&mut sound, &path, *from, *to)?;
    }
    let path = folder.join(LESSON);
    replace(&path, |out| out.write_all(lesson.as_bytes()))?;
    Ok(path)
}

/// Lets go of a class with no sound at all, which makes no lecture. Its folder
/// is removed, but for one something was written in: whether it stays.
#[tauri::command(async)]
pub fn class_drop(folder: PathBuf, app: AppHandle, store: State<Store>) -> Result<bool, String> {
    let made = !folder.join(PARTS).is_dir() || folder.join(LESSON).exists();
    if is_going(&app, &folder) || made || !is_unheard(&folder) {
        return Err("소리 파일을 확인하지 못해 수업 폴더를 그대로 두었습니다".into());
    }
    forget(store.root(), &folder);
    let stays = is_written(&folder);
    if !stays {
        remove(&folder).map_err(|e| e.to_string())?;
    }
    Ok(stays)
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

#[cfg(test)]
mod tests {
    use super::*;
    use crate::lesson::tests::empty;
    use crate::record::tape::{tests::samples_of, wav_header};

    #[test]
    fn makes_the_lecture_of_what_was_kept_and_again_when_cut_off() {
        let folder = empty("class");
        std::fs::create_dir(folder.join(PARTS)).unwrap();
        let sound: Vec<u8> = (0..1000 * 48)
            .flat_map(|i| ((i / 48) as i16).to_le_bytes())
            .collect();
        std::fs::write(folder.join(PARTS).join(SOUND), &sound).unwrap();
        let scene = |file: &str, from, to| Cut {
            file: file.into(),
            from,
            to,
        };
        // more than there is: nothing says it is whole, and what it is made of stays
        assert!(finish(&folder, "{}", &[scene("audio/s001.wav", 0, 1001)]).is_err());
        assert!(!folder.join(LESSON).exists() && !folder.join("audio/s001.wav").exists());
        let cuts = [
            scene("audio/s001.wav", 0, 300),
            scene("audio/s002.wav", 300, 1000),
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
    fn tells_whether_something_was_written() {
        let folder = empty("written");
        let notes = folder.join(PARTS).join(NOTES);
        std::fs::create_dir(folder.join(PARTS)).unwrap();
        assert!(!is_written(&folder));
        std::fs::write(&notes, "{\"title\":\"a\"}\n{\"t\":0,\"page\":1}\n").unwrap();
        assert!(!is_written(&folder));
        std::fs::write(&notes, "{}\n{\"ink\":\"pen\",\"t\":5}\n").unwrap();
        assert!(is_written(&folder));
        // one that cannot be read may have it
        std::fs::remove_file(&notes).unwrap();
        std::fs::create_dir(&notes).unwrap();
        assert!(is_written(&folder));
        // nor is a file that cannot be looked at one with nothing
        std::fs::write(folder.join("a"), "x").unwrap();
        assert!(is_empty(&folder.join("b")));
        #[cfg(unix)]
        assert!(!is_empty(&folder.join("a").join("b")));
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_folder_cut_off_while_it_was_made_is_removed() {
        let root = empty("cut-off");
        let made = |title: &str| make_folder(&root, &root, title, None, false).unwrap();
        let [copying, heard, drafted] = ["복사", "수업", "초안"].map(made);
        assert_eq!(left_in(&root).unwrap().len(), 3);
        std::fs::create_dir(copying.join(DECK)).unwrap();
        std::fs::write(copying.join(DECK).join("half.png"), "x").unwrap();
        std::fs::write(heard.join(PARTS).join(SOUND), "xx").unwrap();
        std::fs::write(drafted.join(DRAFT), "{}").unwrap();
        assert!(!is_to_finish(&root, &copying) && !copying.exists());
        assert!(is_to_finish(&root, &heard));
        // one whose notes began may have a class
        let begun = made("시작");
        std::fs::write(begun.join(PARTS).join(NOTES), "{}\n").unwrap();
        assert!(is_to_finish(&root, &begun) && begun.exists());
        forget(&root, &begun);
        // whole but for the last step: what the user has of it stays
        assert!(!is_to_finish(&root, &drafted));
        assert!(drafted.join(DRAFT).exists() && !drafted.join(PARTS).exists());
        assert_eq!(left_in(&root).unwrap(), [heard]);
        // one the deck cannot be copied into leaves nothing
        let gone = root.join("gone/a.pdf");
        assert!(make_folder(&root, &root, "없음", Some(&gone), false).is_err());
        assert!(!root.join(FOLDER).join("없음").exists());
        assert_eq!(left_in(&root).unwrap().len(), 1);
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
