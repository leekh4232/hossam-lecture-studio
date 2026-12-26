//! A lecture file (docs/LESSON.md at the top of the repository, src/lesson/):
//! its files given to the page, those in its folder or its .lecture only, and
//! the MP4 the page's pictures and sound of it are made into.
//!
//! The page works out every frame and asks for them in order; a thread turns
//! them into the encoder's form and writes them, by each system's own (mac.rs,
//! win.rs). The file is made under a name of its own in the folder of the
//! recordings and takes its real one, with its subtitles beside it, only once
//! it is whole: one cancelled or failed leaves nothing, and one that is there
//! already is never written over.

use std::fs::File;
use std::io::{Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::mpsc::{sync_channel, Receiver, SyncSender};
use std::sync::Mutex;
use std::thread::JoinHandle;
use std::time::{Duration, SystemTime};

use icu_normalizer::{ComposingNormalizerBorrowed, DecomposingNormalizerBorrowed};
use serde::{Deserialize, Serialize};
use tauri::ipc::{Request, Response};
use tauri::{AppHandle, Manager, State};

use crate::files::{body, Picked};
use crate::record::{self, convert, mp4, quality};
use crate::store::Store;

pub mod approve;
pub mod begin;
pub mod finish;
pub mod save;
pub mod speak;
pub mod stage;
pub mod voice;

#[cfg(target_os = "macos")]
#[path = "mac.rs"]
mod engine;
#[cfg(windows)]
#[path = "win.rs"]
mod engine;

// ---------- the files of a lecture ----------

/// What a lecture's folder and its .lecture have at the top.
pub const LESSON: &str = "lesson.json";
/// What the folder of a lecture without voices yet has (docs/DRAFT.md).
pub const DRAFT: &str = "draft.json";
/// The most a .lecture may unpack to, and one file of a lecture have, in bytes.
pub const MOST: u64 = 2 << 30;
/// The most files a .lecture may have.
const MOST_FILES: usize = 10_000;

fn is_packed(path: &Path) -> bool {
    path.extension()
        .is_some_and(|ext| ext.eq_ignore_ascii_case("lecture"))
}

/// The lecture `path` is: its .lecture, its lesson.json, or for its folder the lesson.json in it.
pub fn of(path: &Path) -> Option<PathBuf> {
    let file = if path.is_dir() {
        path.join(LESSON)
    } else {
        path.to_path_buf()
    };
    let named = is_packed(&file) || file.file_name().is_some_and(|name| name == LESSON);
    (named && file.is_file()).then_some(file)
}

/// The draft `path` is: its draft.json, or for its folder the draft.json in it.
pub fn draft_of(path: &Path) -> Option<PathBuf> {
    let file = if path.is_dir() {
        path.join(DRAFT)
    } else {
        path.to_path_buf()
    };
    (file.file_name().is_some_and(|name| name == DRAFT) && file.is_file()).then_some(file)
}

/// `name` as a lecture says it, a path within its folder; what is wrong with any other.
fn within(name: &str) -> Result<PathBuf, String> {
    if name.contains("://") {
        return Err(format!("인터넷 주소는 쓰지 않습니다: {name}"));
    }
    if name.contains('\\') {
        return Err(format!("경로는 \\ 대신 /로 적으세요: {name}"));
    }
    // a colon is a drive or a stream of a file on Windows
    if name.starts_with('/') || name.contains(':') {
        return Err(format!(
            "강의 폴더를 기준으로 한 상대 경로만 씁니다: {name}"
        ));
    }
    let path = Path::new(name);
    if path.components().any(|part| part == Component::ParentDir) {
        return Err(format!("강의 폴더 밖의 파일은 읽지 않습니다: {name}"));
    }
    let clean: PathBuf = path
        .components()
        .filter(|part| *part != Component::CurDir)
        .collect();
    if clean.as_os_str().is_empty() {
        return Err("파일 이름이 비었습니다".into());
    }
    Ok(clean)
}

const TOO_BIG: &str = "강의 파일이 너무 큽니다(2GB까지)";

/// `name` with its Hangul whole and taken apart, as macOS may have kept it:
/// Windows takes the two for the names of two files.
fn spelled(name: &Path) -> [PathBuf; 2] {
    let name = name.to_string_lossy();
    [
        ComposingNormalizerBorrowed::new_nfc().normalize(&name),
        DecomposingNormalizerBorrowed::new_nfd().normalize(&name),
    ]
    .map(|name| PathBuf::from(&*name))
}

/// The JSON of `text`, also behind the mark (BOM) that some editors of Windows
/// begin a file with, which the page leaves out as well.
pub fn json_of(text: &[u8]) -> serde_json::Result<serde_json::Value> {
    serde_json::from_slice(text.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(text))
}

/// The file `name` in the folder of the lesson.json at `lesson`, no link leading out of it followed.
fn file_beside(lesson: &Path, name: &str) -> Result<PathBuf, String> {
    let clean = within(name)?;
    let folder = lesson
        .parent()
        .and_then(|folder| folder.canonicalize().ok())
        .ok_or("강의 폴더가 없습니다")?;
    let missing = |_| format!("파일이 없습니다: {name}");
    let mut found = folder.join(&clean).canonicalize();
    if found.is_err() {
        let other = spelled(&clean).into_iter();
        found = other
            .map(|clean| folder.join(clean).canonicalize())
            .find(Result::is_ok)
            .unwrap_or(found);
    }
    let file = found.map_err(missing)?;
    if !file.starts_with(&folder) {
        return Err(format!(
            "강의 폴더 밖을 가리키는 링크는 읽지 않습니다: {name}"
        ));
    }
    let info = file.metadata().map_err(missing)?;
    if !info.is_file() {
        return Err(format!("파일이 아닙니다: {name}"));
    }
    if info.len() > MOST {
        return Err(TOO_BIG.into());
    }
    Ok(file)
}

fn read_beside(lesson: &Path, name: &str) -> Result<Vec<u8>, String> {
    std::fs::read(file_beside(lesson, name)?)
        .map_err(|e| format!("파일을 읽지 못했습니다: {name} ({e})"))
}

fn broken(e: &dyn std::fmt::Display) -> String {
    format!("강의 파일을 풀지 못했습니다: {e}")
}

type Zip = zip::ZipArchive<File>;

/// The .lecture at `lecture` and the files in it, each by its number and its
/// path within the folder. Every name in it is looked at, and one that reaches
/// out of the folder or too much in it is an error.
fn packed(lecture: &Path) -> Result<(Zip, Vec<(usize, PathBuf)>), String> {
    let file = File::open(lecture).map_err(|e| broken(&e))?;
    let mut zip = zip::ZipArchive::new(file).map_err(|e| broken(&e))?;
    if zip.len() > MOST_FILES {
        return Err(format!(
            "강의 파일에 든 파일이 너무 많습니다({MOST_FILES}개까지)"
        ));
    }
    let mut files = Vec::new();
    let mut size = 0u64;
    for index in 0..zip.len() {
        let entry = zip.by_index_raw(index).map_err(|e| broken(&e))?;
        let named = entry.name().map_err(|e| broken(&e))?.into_owned();
        let path = within(&named)?;
        if entry.is_symlink() {
            return Err(format!("강의 파일에 링크가 들어 있습니다: {named}"));
        }
        size = size.saturating_add(entry.size());
        if !entry.is_dir() {
            files.push((index, path));
        }
    }
    if size > MOST {
        return Err(TOO_BIG.into());
    }
    Ok((zip, files))
}

/// The bytes of file `index` of `zip`.
fn entry_of(zip: &mut Zip, index: usize) -> Result<Vec<u8>, String> {
    let entry = zip.by_index(index).map_err(|e| broken(&e))?;
    let size = entry.size();
    let mut bytes = Vec::new();
    // no more than it says it has, whatever its packed bytes make
    entry
        .take(size + 1)
        .read_to_end(&mut bytes)
        .map_err(|e| broken(&e))?;
    if bytes.len() as u64 > size {
        return Err(broken(&"적힌 크기보다 큽니다"));
    }
    Ok(bytes)
}

/// The bytes of `name` in the .lecture at `lecture`, read where it lies: none
/// of it is unpacked to the disk.
fn read_packed(lecture: &Path, name: &str) -> Result<Vec<u8>, String> {
    let clean = within(name)?;
    let (mut zip, files) = packed(lecture)?;
    let found = files.iter().rfind(|(_, path)| *path == clean);
    let (index, _) = found.ok_or_else(|| format!("파일이 없습니다: {name}"))?;
    entry_of(&mut zip, *index)
}

/// Unpacks the .lecture at `lecture` into `folder`, for a document that takes
/// the files beside it (stage.rs).
fn unpack(lecture: &Path, folder: &Path) -> Result<(), String> {
    let (mut zip, files) = packed(lecture)?;
    for (index, path) in files {
        let bytes = entry_of(&mut zip, index)?;
        let to = folder.join(path);
        to.parent()
            .map_or(Ok(()), std::fs::create_dir_all)
            .and_then(|()| std::fs::write(&to, bytes))
            .map_err(|e| broken(&e))?;
    }
    Ok(())
}

/// The bytes of `file` of the lecture at `path`, which the user picked, or an
/// AI named once 환경 설정 lets it (mcp.rs).
#[tauri::command(async)]
pub fn lesson_read(
    path: PathBuf,
    file: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Response, String> {
    picked.check(&store, &path)?;
    let bytes = if is_packed(&path) {
        read_packed(&path, &file)
    } else {
        read_beside(&path, &file)
    };
    bytes.map(Response::new)
}

// ---------- the video ----------

/// What a file being made begins with, and how old one left by an app cut off
/// is before the next video takes it away.
const PART: &str = ".hv-lesson-";
const LEFT_FOR: Duration = Duration::from_secs(3600);
/// The pieces on their way to the encoder at most: it waits for the page, or the page for it.
const WAITING: usize = 4;
/// What the files for YouTube beside a video end with.
const ABOUT: &str = "youtube.txt";
const COVER: &str = "cover.png";

/// What an encoder is given to make a file.
struct Format {
    path: PathBuf,
    width: u32,
    height: u32,
    fps: u32,
}

impl Format {
    fn bitrate(&self) -> u32 {
        // a picture on its side has as much in it
        quality::Quality {
            height: self.width.min(self.height),
            fps: self.fps,
        }
        .video_bitrate()
    }
}

enum Piece {
    /// Stereo interleaved at 48 kHz, following what came before.
    Sound(Vec<f32>),
    /// The next frame, RGBA of the video's size.
    Picture(Vec<u8>),
    /// The last frame this many times more.
    Again(u32),
    End,
}

/// The video being made.
struct Job {
    pieces: SyncSender<Piece>,
    thread: JoinHandle<Result<(), String>>,
    part: PathBuf,
    folder: PathBuf,
    name: String,
    cover: Option<Vec<u8>>,
}

#[derive(Default)]
pub struct Maker(Mutex<Option<Job>>);

/// Where a video made and what was saved beside it are.
#[derive(Serialize, Deserialize, Clone, Debug)]
pub struct Made {
    pub video: PathBuf,
    pub subtitles: Option<PathBuf>,
    chapters: Option<PathBuf>,
    /// The title and the description for YouTube.
    pub about: Option<PathBuf>,
    /// The picture YouTube shows for it.
    pub cover: Option<PathBuf>,
}

/// What is saved beside a video, where it has any.
#[derive(Default)]
struct Beside {
    srt: Option<String>,
    chapters: Option<String>,
    about: Option<String>,
    cover: Option<Vec<u8>>,
}

/// Writes the pieces as they come; an error for a file given up before its end.
fn write(format: &Format, pieces: &Receiver<Piece>) -> Result<(), String> {
    let (width, height) = (format.width as usize, format.height as usize);
    let mut file = engine::File::open(format)?;
    while let Ok(piece) = pieces.recv() {
        match piece {
            Piece::Sound(samples) => file.sound(samples)?,
            Piece::Picture(mut picture) => {
                for pixel in picture.as_chunks_mut::<4>().0 {
                    pixel.swap(0, 2);
                }
                let nv12 = convert::bgra_to_nv12(&picture, width, height, width * 4, width, height);
                file.picture(nv12)?;
            }
            Piece::Again(times) => {
                for _ in 0..times {
                    file.again()?;
                }
            }
            Piece::End => return file.finish(),
        }
    }
    Err("영상 만들기를 취소했습니다".into())
}

fn start(format: Format, folder: PathBuf, name: String) -> Job {
    let (pieces, received) = sync_channel(WAITING);
    let part = format.path.clone();
    let thread = std::thread::spawn(move || {
        let written = write(&format, &received);
        if written.is_err() {
            let _ = std::fs::remove_file(&format.path);
        }
        written
    });
    Job {
        pieces,
        thread,
        part,
        folder,
        name,
        cover: None,
    }
}

impl Job {
    /// Ends without another piece; why the file is no more.
    fn over(self) -> String {
        drop(self.pieces);
        match self.thread.join() {
            Ok(Err(why)) => why,
            _ => "영상 만들기가 멈췄습니다".into(),
        }
    }

    /// Closes the file and gives it and what is beside it names none has.
    fn end(self, beside: Beside) -> Result<Made, String> {
        if self.pieces.send(Piece::End).is_err() {
            return Err(self.over());
        }
        let done = self.thread.join();
        done.unwrap_or_else(|_| Err("영상 만들기가 멈췄습니다".into()))?;
        let made = name_it(&self.part, &self.folder, &self.name, beside);
        if made.is_err() {
            let _ = std::fs::remove_file(&self.part);
        }
        made
    }
}

fn name_it(part: &Path, folder: &Path, name: &str, beside: Beside) -> Result<Made, String> {
    if let Err(e) = mp4::fast_start(part) {
        eprintln!("cannot move the index of {}: {e}", part.display());
    }
    let video = record::unused(folder, name, &["srt", "chapters.txt", ABOUT, COVER]);
    let mut saved = Vec::new();
    let mut save = |what: &str, ext: &str, bytes: Option<Vec<u8>>| {
        let Some(bytes) = bytes else { return Ok(None) };
        let path = video.with_extension(ext);
        let mut file = File::create_new(&path)
            .map_err(|e| format!("{what} 파일을 저장하지 못했습니다: {e}"))?;
        saved.push(path.clone());
        file.write_all(&bytes)
            .map_err(|e| format!("{what} 파일을 저장하지 못했습니다: {e}"))?;
        Ok(Some(path))
    };
    let made = save("자막", "srt", beside.srt.map(Into::into)).and_then(|subtitles| {
        let chapters = save("챕터", "chapters.txt", beside.chapters.map(Into::into))?;
        let about = save("유튜브 자료", ABOUT, beside.about.map(Into::into))?;
        let cover = save("표지 그림", COVER, beside.cover)?;
        crate::files::rename(part, &video)
            .map_err(|e| format!("영상 파일에 이름을 붙이지 못했습니다: {e}"))?;
        Ok(Made {
            video: video.clone(),
            subtitles,
            chapters,
            about,
            cover,
        })
    });
    if made.is_err() {
        for path in saved {
            let _ = std::fs::remove_file(path);
        }
    }
    made
}

/// Takes away what an app cut off while it made a video left in `folder`.
fn tidy(folder: &Path) {
    let old = |entry: &std::fs::DirEntry| {
        entry.file_name().to_string_lossy().starts_with(PART)
            && entry
                .metadata()
                .and_then(|info| info.modified())
                .is_ok_and(|at| SystemTime::now().duration_since(at).unwrap_or_default() > LEFT_FOR)
    };
    for entry in std::fs::read_dir(folder).into_iter().flatten().flatten() {
        if old(&entry) {
            let _ = std::fs::remove_file(entry.path());
        }
    }
}

/// The folder of the recordings (설정 「녹화」), where the videos go too.
fn folder(app: &AppHandle) -> PathBuf {
    let set = app.state::<Store>().app("record");
    let picked = set.as_ref().and_then(|record| record["folder"].as_str());
    match picked {
        Some(folder) if !folder.is_empty() => folder.into(),
        _ => record::default_folder(app),
    }
}

#[tauri::command]
pub fn lesson_folder(app: AppHandle) -> PathBuf {
    folder(&app)
}

/// Starts the video `name` of `width`×`height`; its pieces follow in order.
#[tauri::command(async)]
pub fn lesson_make_begin(
    app: AppHandle,
    maker: State<Maker>,
    name: String,
    width: u32,
    height: u32,
    fps: u32,
) -> Result<(), String> {
    let mut job = maker.0.lock().unwrap();
    if job.is_some() {
        return Err("이미 영상을 만들고 있습니다".into());
    }
    if within(&name)?.components().count() != 1 {
        return Err("영상 이름에 폴더를 넣을 수 없습니다".into());
    }
    let folder = folder(&app);
    std::fs::create_dir_all(&folder).map_err(|e| format!("저장 폴더를 만들 수 없습니다: {e}"))?;
    tidy(&folder);
    if record::free_space(&folder).is_some_and(|free| free < record::DISK_LEFT * 2) {
        return Err("저장 폴더의 디스크 공간이 1GB보다 적어 영상을 만들 수 없습니다".into());
    }
    let format = Format {
        path: folder.join(format!("{PART}{}.mp4", std::process::id())),
        width,
        height,
        fps,
    };
    let _ = std::fs::remove_file(&format.path);
    *job = Some(start(format, folder, name));
    Ok(())
}

/// Hands `piece` to the encoder, waiting while it is behind; once it failed, why.
fn hand(maker: &Maker, piece: Piece) -> Result<(), String> {
    let mut job = maker.0.lock().unwrap();
    let going = job.as_ref().ok_or("만들고 있는 영상이 없습니다")?;
    if going.pieces.send(piece).is_ok() {
        return Ok(());
    }
    Err(job.take().unwrap().over())
}

/// The sound that follows, 32-bit float, stereo interleaved at 48 kHz.
#[tauri::command(async)]
pub fn lesson_make_sound(maker: State<Maker>, request: Request<'_>) -> Result<(), String> {
    let (samples, _) = body(&request)?.as_chunks::<4>();
    let low = {
        let job = maker.0.lock().unwrap();
        let free = job.as_ref().and_then(|job| record::free_space(&job.folder));
        free.is_some_and(|free| free < record::DISK_LEFT)
    };
    if low {
        cancel(&maker);
        return Err("디스크 공간이 500MB보다 적어 영상 만들기를 멈췄습니다".into());
    }
    let samples = samples.iter().map(|b| f32::from_le_bytes(*b)).collect();
    hand(&maker, Piece::Sound(samples))
}

/// The next frame, RGBA.
#[tauri::command(async)]
pub fn lesson_make_picture(maker: State<Maker>, request: Request<'_>) -> Result<(), String> {
    hand(&maker, Piece::Picture(body(&request)?.to_vec()))
}

/// The last frame `times` more.
#[tauri::command(async)]
pub fn lesson_make_again(maker: State<Maker>, times: u32) -> Result<(), String> {
    hand(&maker, Piece::Again(times))
}

/// The picture YouTube shows for the video being made, a PNG.
#[tauri::command(async)]
pub fn lesson_make_cover(maker: State<Maker>, request: Request<'_>) -> Result<(), String> {
    let mut job = maker.0.lock().unwrap();
    let going = job.as_mut().ok_or("만들고 있는 영상이 없습니다")?;
    going.cover = Some(body(&request)?.to_vec());
    Ok(())
}

/// Ends the video of the lecture at `path`, with `srt` as its subtitles, and
/// `chapters` and `about` for YouTube beside it, and keeps that it is to be
/// looked at (finish.rs); `seal` is what the lecture was as it began.
#[tauri::command(async)]
pub fn lesson_make_end(
    maker: State<Maker>,
    store: State<Store>,
    path: PathBuf,
    seal: Option<String>,
    srt: Option<String>,
    chapters: Option<String>,
    about: String,
) -> Result<Made, String> {
    let job = maker.0.lock().unwrap().take();
    let mut job = job.ok_or("만들고 있는 영상이 없습니다")?;
    let cover = job.cover.take();
    let made = job.end(Beside {
        srt,
        chapters,
        about: Some(about),
        cover,
    })?;
    // the video is there, whether or not it can be approved
    if let Err(e) = finish::keep(store.root(), &path, seal, &made) {
        eprintln!("cannot keep what was made of {}: {e}", path.display());
    }
    Ok(made)
}

/// Gives up the video being made, if any, leaving nothing of it.
#[tauri::command(async)]
pub fn lesson_make_cancel(maker: State<Maker>) {
    cancel(&maker);
}

fn cancel(maker: &Maker) {
    let job = maker.0.lock().unwrap().take();
    if let Some(job) = job {
        job.over();
    }
}

/// Whether a video is being made, as quitting asks.
pub fn making(app: &AppHandle) -> bool {
    app.try_state::<Maker>()
        .is_some_and(|maker| maker.0.lock().unwrap().is_some())
}

/// Gives up the video being made as the app ends.
pub fn cancel_on_exit(app: &AppHandle) {
    if let Some(maker) = app.try_state::<Maker>() {
        cancel(&maker);
    }
}

#[cfg(test)]
pub(crate) mod tests {
    use super::*;

    /// An empty folder of its own for a test.
    pub fn empty(name: &str) -> PathBuf {
        let folder = std::env::temp_dir().join(format!("hv-lesson-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&folder);
        std::fs::create_dir_all(&folder).unwrap();
        folder
    }

    #[test]
    fn takes_only_paths_within_the_folder() {
        assert_eq!(
            within("./audio/s01.wav").unwrap(),
            Path::new("audio").join("s01.wav")
        );
        for name in [
            "",
            ".",
            "../a.wav",
            "audio/../../a.wav",
            "/etc/hosts",
            "C:/a.wav",
            "C:\\a.wav",
            "..\\a.wav",
            "https://example.com/a.wav",
        ] {
            assert!(within(name).is_err(), "{name}");
        }
    }

    /// Windows, whose disk tells the two names apart, is where this fails without.
    #[test]
    fn a_name_is_found_with_its_hangul_whole_or_apart() {
        let folder = empty("spelled");
        let [whole, apart] = spelled(Path::new("강의.html"));
        assert_eq!((whole.as_os_str().len(), apart.as_os_str().len()), (11, 20));
        assert_eq!(spelled(&apart), [whole.clone(), apart.clone()]);
        for (there, named) in [(&whole, &apart), (&apart, &whole)] {
            std::fs::write(folder.join(there), "one").unwrap();
            let named = named.to_str().unwrap();
            assert!(file_beside(&folder.join(LESSON), named).is_ok());
            std::fs::remove_file(folder.join(there)).unwrap();
        }
        assert!(file_beside(&folder.join(LESSON), "강의.html").is_err());
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn reads_beside_the_lesson_and_follows_no_link_out() {
        let top = empty("links");
        let folder = top.join("lecture");
        std::fs::create_dir_all(&folder).unwrap();
        std::fs::write(top.join("outside.wav"), "outside").unwrap();
        std::fs::write(folder.join("inside.wav"), "inside").unwrap();
        let lesson = folder.join(LESSON);
        std::fs::write(&lesson, "{}").unwrap();
        assert_eq!(of(&folder).unwrap(), lesson);
        assert_eq!(read_beside(&lesson, "inside.wav").unwrap(), b"inside");
        assert!(read_beside(&lesson, "none.wav")
            .unwrap_err()
            .contains("없습니다"));
        #[cfg(unix)]
        {
            use std::os::unix::fs::symlink;
            symlink(top.join("outside.wav"), folder.join("link.wav")).unwrap();
            symlink(&top, folder.join("up")).unwrap();
            symlink("inside.wav", folder.join("same.wav")).unwrap();
            for name in ["link.wav", "up/outside.wav"] {
                assert!(
                    read_beside(&lesson, name).unwrap_err().contains("링크"),
                    "{name}"
                );
            }
            assert_eq!(read_beside(&lesson, "same.wav").unwrap(), b"inside");
        }
        std::fs::remove_dir_all(top).unwrap();
    }

    /// A .lecture of `files`, by what `add` does more.
    pub fn pack(path: &Path, files: &[(&str, &str)], link: Option<&str>) {
        use zip::write::SimpleFileOptions;
        let mut zip = zip::ZipWriter::new(File::create(path).unwrap());
        for (name, text) in files {
            zip.start_file(*name, SimpleFileOptions::default()).unwrap();
            zip.write_all(text.as_bytes()).unwrap();
        }
        if let Some(name) = link {
            zip.add_symlink(name, "/etc/hosts", SimpleFileOptions::default())
                .unwrap();
        }
        zip.finish().unwrap();
    }

    #[test]
    fn reads_a_packed_lecture_and_refuses_one_that_reaches_out() {
        let folder = empty("packed");
        let good = folder.join("good.lecture");
        pack(&good, &[(LESSON, "{}"), ("audio/s01.wav", "voice")], None);
        assert_eq!(of(&good).unwrap(), good);
        assert_eq!(read_packed(&good, "audio/s01.wav").unwrap(), b"voice");
        assert!(read_packed(&good, "../s01.wav").is_err());
        assert!(read_packed(&good, "audio").is_err());

        let bad = folder.join("bad.lecture");
        pack(&bad, &[(LESSON, "{}"), ("../out.wav", "x")], None);
        assert!(read_packed(&bad, LESSON).unwrap_err().contains("밖"));
        pack(&bad, &[(LESSON, "{}")], Some("link.wav"));
        assert!(read_packed(&bad, LESSON).unwrap_err().contains("링크"));
        std::fs::write(&bad, "not a zip").unwrap();
        assert!(read_packed(&bad, LESSON).is_err());
        std::fs::remove_dir_all(folder).unwrap();
    }

    /// The names in `folder`, in order.
    pub fn names(folder: &Path) -> Vec<String> {
        let mut names: Vec<String> = std::fs::read_dir(folder)
            .unwrap()
            .map(|entry| entry.unwrap().file_name().into_string().unwrap())
            .collect();
        names.sort();
        names
    }

    /// A job in `folder` given `seconds` of a still picture and of silence.
    fn job(folder: &Path, seconds: u32) -> Job {
        let format = Format {
            path: folder.join(format!("{PART}test.mp4")),
            width: 640,
            height: 360,
            fps: 30,
        };
        let job = start(format, folder.into(), "강의".into());
        for second in 0..seconds {
            job.pieces.send(Piece::Sound(vec![0.0; 96_000])).unwrap();
            let picture = [second as u8 * 60, 120, 200, 255].repeat(640 * 360);
            job.pieces.send(Piece::Picture(picture)).unwrap();
            job.pieces.send(Piece::Again(29)).unwrap();
        }
        job
    }

    #[test]
    fn makes_a_video_and_leaves_nothing_of_one_given_up() {
        let folder = empty("video");
        job(&folder, 1).over();
        assert!(names(&folder).is_empty());

        let made = job(&folder, 2)
            .end(Beside {
                srt: Some("1\n".into()),
                chapters: Some("00:00 a\n".into()),
                about: Some("강의\n".into()),
                cover: Some(vec![1]),
            })
            .unwrap();
        assert!(std::fs::metadata(&made.video).unwrap().len() > 1000);
        // what is beside one alone takes a name too
        std::fs::write(folder.join("강의 (2).srt"), "").unwrap();
        std::fs::write(folder.join("강의 (3).chapters.txt"), "").unwrap();
        job(&folder, 1).end(Beside::default()).unwrap();
        let mut all = [
            "강의.mp4",
            "강의.srt",
            "강의.chapters.txt",
            "강의.cover.png",
            "강의.youtube.txt",
            "강의 (2).srt",
            "강의 (3).chapters.txt",
            "강의 (4).mp4",
        ];
        all.sort();
        assert_eq!(names(&folder), all);
        std::fs::remove_dir_all(folder).unwrap();
    }
}
