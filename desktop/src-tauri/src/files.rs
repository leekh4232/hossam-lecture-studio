//! Files the page may read and write: only those the user picked (ARCHITECTURE
//! 「Tauri 명령」), that is chosen in a file dialog, dropped on a window,
//! handed to the app by the system or on its command line, or opened again
//! from the recent list. Every write goes to a temporary file in the same
//! folder that then takes the file's place, so a write cut short never leaves
//! a file half written.

use std::collections::HashSet;
use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Component, Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::Mutex;

use serde::Serialize;
use sha2::{Digest, Sha256};
use tauri::ipc::{InvokeBody, Request, Response};
use tauri::{AppHandle, Manager, State};
use tauri_plugin_dialog::DialogExt;

use crate::store::Store;

/// The files the user picked in this run of the app.
#[derive(Default)]
pub struct Picked(Mutex<HashSet<PathBuf>>);

impl Picked {
    pub fn allow(&self, path: &Path) {
        self.0.lock().unwrap().insert(path.to_path_buf());
    }

    /// Whether the page may read and write `path`: one picked, or one of the
    /// recent list, which only ever holds files picked before.
    pub fn check(&self, store: &Store, path: &Path) -> Result<(), String> {
        if self.0.lock().unwrap().contains(path) || store.recent_has(path) {
            self.allow(path);
            Ok(())
        } else {
            Err(format!("not a file the user picked: {}", path.display()))
        }
    }
}

pub fn header<'a>(
    request: &'a Request<'_>,
    name: &str,
) -> Result<std::borrow::Cow<'a, str>, String> {
    let value = request
        .headers()
        .get(name)
        .and_then(|value| value.to_str().ok())
        .ok_or_else(|| format!("missing {name} header"))?;
    percent_encoding::percent_decode_str(value)
        .decode_utf8()
        .map_err(|e| e.to_string())
}

/// The fingerprint the file written must still have, in the `was` header;
/// empty without one, as the page sends no empty header.
fn was<'a>(request: &'a Request<'_>) -> Result<std::borrow::Cow<'a, str>, String> {
    if request.headers().contains_key("was") {
        header(request, "was")
    } else {
        Ok("".into())
    }
}

/// The path of a file as the app keeps it, its links followed, so that one
/// file has one path whichever way it was opened; a file not made yet keeps
/// its name in its folder's path.
pub fn real(path: &Path) -> PathBuf {
    path.canonicalize()
        .or_else(|_| {
            Ok::<_, io::Error>(
                path.parent()
                    .ok_or(io::ErrorKind::NotFound)?
                    .canonicalize()?
                    .join(path.file_name().ok_or(io::ErrorKind::NotFound)?),
            )
        })
        .unwrap_or_else(|_| path.to_path_buf())
}

/// `path` without the \\\\?\\ of Windows that `canonicalize` puts in front, as
/// other programs take it: Node finds no file by a path that has it.
pub fn plain(path: &Path) -> PathBuf {
    let text = path.to_string_lossy();
    match text.strip_prefix(r"\\?\UNC\") {
        Some(share) => format!(r"\\{share}").into(),
        None => text
            .strip_prefix(r"\\?\")
            .map_or_else(|| path.to_path_buf(), PathBuf::from),
    }
}

/// The file at `path` whichever way its Korean names are written on the disk:
/// those of macOS may be in parts (NFD) where a document names them whole,
/// which are different names to Windows. A document gives the path, which may
/// be of any length: gone down from its top, up to the first name not there.
pub fn spelled(path: &Path) -> Option<PathBuf> {
    use icu_normalizer::{ComposingNormalizerBorrowed, DecomposingNormalizerBorrowed};
    if path.exists() {
        return Some(path.to_path_buf());
    }
    let mut found = PathBuf::new();
    for part in path.components() {
        let next = found.join(part);
        found = match part {
            Component::Normal(name) if !next.exists() => {
                let name = name.to_str()?;
                [
                    ComposingNormalizerBorrowed::new_nfc().normalize(name),
                    DecomposingNormalizerBorrowed::new_nfd().normalize(name),
                ]
                .iter()
                .map(|name| found.join(&**name))
                .find(|file| file.exists())?
            }
            _ => next,
        };
    }
    Some(found)
}

/// Whether `path`, which a document gives, is on the drive or the network
/// share `known` is on, told by its text alone: Windows signs in to another
/// computer as soon as a path of it is looked at.
pub fn same_disk(known: &Path, path: &Path) -> bool {
    let disk = |path: &Path| match plain(path).components().next() {
        Some(Component::Prefix(disk)) => Some(disk.as_os_str().to_ascii_lowercase()),
        _ => None,
    };
    disk(known) == disk(path)
}

/// The raw body of a request, which a page sends file bytes in instead of JSON.
pub fn body<'a>(request: &'a Request<'_>) -> Result<&'a [u8], String> {
    match request.body() {
        InvokeBody::Raw(bytes) => Ok(bytes),
        _ => Err("the body must be raw bytes".into()),
    }
}

/// Writes a new file in place of `path`: `fill` writes it into a temporary
/// file next to it, which then takes its name, with the permissions of the
/// file it replaces.
pub fn replace(
    path: &Path,
    fill: impl FnOnce(&mut BufWriter<File>) -> io::Result<()>,
) -> io::Result<()> {
    replace_while(path, fill, || Ok(()))
}

/// As `replace`; `ready` is asked at the very last, before each try to take
/// the name, and its error leaves the file there is.
pub fn replace_while(
    path: &Path,
    fill: impl FnOnce(&mut BufWriter<File>) -> io::Result<()>,
    ready: impl FnMut() -> io::Result<()>,
) -> io::Result<()> {
    // a read-only file stays as it is: the rename would replace it on macOS, not on Windows
    if std::fs::metadata(path).is_ok_and(|meta| meta.permissions().readonly()) {
        return Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            "the file is read-only",
        ));
    }
    // each write has its own, as two of one file may go on at once; without
    // the file's name, which may be as long as a name can be
    static WRITES: AtomicU64 = AtomicU64::new(0);
    let temp = path.with_file_name(format!(
        ".hv-{}-{}",
        std::process::id(),
        WRITES.fetch_add(1, Ordering::Relaxed)
    ));
    let written = (|| {
        let mut out = BufWriter::new(File::create(&temp)?);
        fill(&mut out)?;
        let file = out.into_inner().map_err(|e| e.into_error())?;
        file.sync_all()?;
        if let Ok(meta) = std::fs::metadata(path) {
            std::fs::set_permissions(&temp, meta.permissions())?;
        }
        rename_while(&temp, path, ready)
    })();
    if written.is_err() {
        let _ = std::fs::remove_file(&temp);
    }
    written
}

/// Renames `from` to `to`. Windows refuses while another program (a virus
/// scanner, the search indexer, a cloud folder's sync) still has a file just
/// closed open: there, a few more tries a moment apart.
pub fn rename(from: &Path, to: &Path) -> io::Result<()> {
    rename_while(from, to, || Ok(()))
}

/// As `rename`, asking `ready` before each try.
fn rename_while(
    from: &Path,
    to: &Path,
    mut ready: impl FnMut() -> io::Result<()>,
) -> io::Result<()> {
    // ERROR_SHARING_VIOLATION
    const IN_USE: i32 = 32;
    let mut tries = 0;
    loop {
        ready()?;
        match std::fs::rename(from, to) {
            Err(e)
                if cfg!(windows)
                    && tries < 10
                    && (e.kind() == io::ErrorKind::PermissionDenied
                        || e.raw_os_error() == Some(IN_USE)) =>
            {
                tries += 1;
                std::thread::sleep(std::time::Duration::from_millis(200));
            }
            done => return done,
        }
    }
}

/// The bytes of a file the user picked, sent to the page raw instead of as JSON.
#[tauri::command(async)]
pub fn read_file(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Response, String> {
    picked.check(&store, &path)?;
    std::fs::read(&path)
        .map(Response::new)
        .map_err(|e| e.to_string())
}

/// The pictures an md document links may be read: files of a picture type
/// in the folder of the document, which the user picked, or below it
/// (DESIGN 「md」).
const PICTURES: [&str; 9] = [
    "png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "avif", "ico",
];

/// The bytes of a picture an md document the user picked links (`PICTURES`).
#[tauri::command(async)]
pub fn read_near(
    doc: PathBuf,
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Response, String> {
    picked.check(&store, &doc)?;
    let outside = || format!("not a picture of the document's folder: {}", path.display());
    if !same_disk(&doc, &path) {
        return Err(outside());
    }
    let folder = doc
        .parent()
        .ok_or("no folder")?
        .canonicalize()
        .map_err(|e| e.to_string())?;
    let file = spelled(&path)
        .unwrap_or(path.clone())
        .canonicalize()
        .map_err(|e| e.to_string())?;
    let picture = file
        .extension()
        .and_then(|ext| ext.to_str())
        .is_some_and(|ext| PICTURES.contains(&ext.to_ascii_lowercase().as_str()));
    if !picture || !file.starts_with(&folder) {
        return Err(outside());
    }
    std::fs::read(&file)
        .map(Response::new)
        .map_err(|e| e.to_string())
}

/// Writes the raw request body over the picked file whose path is in the
/// `path` header, percent-encoded, as header values are ASCII only. One that
/// is there and has not the fingerprint in the `was` header is left alone
/// (`CHANGED`); without a `was` it is written over.
#[tauri::command(async)]
pub fn write_file(
    request: Request<'_>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Written, String> {
    let path = PathBuf::from(&*header(&request, "path")?);
    picked.check(&store, &path)?;
    write_over(&path, &was(&request)?, body(&request)?)
}

/// What a write fails with when another program changed the file since the page read or wrote it.
const CHANGED: &str = "changed";

fn write_over(path: &Path, was: &str, bytes: &[u8]) -> Result<Written, String> {
    if !was.is_empty() {
        match hash_of(path) {
            Ok(now) if now != was => return Err(CHANGED.into()),
            // one taken away meanwhile is written anew
            Err(e) if e.kind() != io::ErrorKind::NotFound => return Err(e.to_string()),
            _ => {}
        }
    }
    let mut written = None;
    replace(path, |out| {
        let mut hashing = Hashing::new(out);
        hashing.write_all(bytes)?;
        written = Some(hashing.finish());
        Ok(())
    })
    .map_err(|e| e.to_string())?;
    written.ok_or_else(|| "nothing written".into())
}

/// What a file is after a write: its SHA-256 in hex, as the page fingerprints files, and its size.
#[derive(Debug, Serialize)]
pub struct Written {
    id: String,
    size: u64,
}

/// Bytes read at a time when copying or hashing a file: big files are hundreds of MB.
const COPY_BUFFER: usize = 1 << 20;

/// A writer that hashes what goes through it.
struct Hashing<W> {
    out: W,
    hash: Sha256,
    size: u64,
}

impl<W: Write> Write for Hashing<W> {
    fn write(&mut self, bytes: &[u8]) -> io::Result<usize> {
        let n = self.out.write(bytes)?;
        self.hash.update(&bytes[..n]);
        self.size += n as u64;
        Ok(n)
    }

    fn flush(&mut self) -> io::Result<()> {
        self.out.flush()
    }
}

impl<W> Hashing<W> {
    fn new(out: W) -> Self {
        Self {
            out,
            hash: Sha256::new(),
            size: 0,
        }
    }

    /// What went through: its fingerprint (SHA-256 in hex) and size.
    fn finish(self) -> Written {
        let id = self
            .hash
            .finalize()
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect();
        Written {
            id,
            size: self.size,
        }
    }
}

/// Keeps the first `keep` bytes of a picked file and writes the raw request
/// body after them, in place of the rest (DESIGN 「큰 파일」: only what changed
/// is written after the file). A file without the fingerprint in the `was`
/// header, which the page last knew it by, is left alone (`CHANGED`).
#[tauri::command(async)]
pub fn write_after(
    request: Request<'_>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Written, String> {
    let path = PathBuf::from(&*header(&request, "path")?);
    picked.check(&store, &path)?;
    let keep = header(&request, "keep")?
        .parse()
        .map_err(|e: std::num::ParseIntError| e.to_string())?;
    write_tail(&path, keep, &was(&request)?, body(&request)?)
}

fn write_tail(path: &Path, keep: u64, was: &str, tail: &[u8]) -> Result<Written, String> {
    let file = File::open(path).map_err(|e| e.to_string())?;
    let mut before = BufReader::with_capacity(COPY_BUFFER, file);
    let mut written = None;
    replace(path, |out| {
        let mut hashing = Hashing::new(out);
        io::copy(&mut (&mut before).take(keep), &mut hashing)?;
        // read to its end, it tells whether it is the file the page knew
        let mut whole = Hashing {
            out: io::sink(),
            hash: hashing.hash.clone(),
            size: hashing.size,
        };
        io::copy(&mut before, &mut whole)?;
        if hashing.size != keep || whole.finish().id != was {
            return Err(io::Error::other(CHANGED));
        }
        hashing.write_all(tail)?;
        written = Some(hashing.finish());
        Ok(())
    })
    .map_err(|e| e.to_string())?;
    written.ok_or_else(|| "nothing written".into())
}

/// The SHA-256 of a picked file in hex, read a part at a time, off the main
/// thread: a file may be hundreds of MB.
#[tauri::command(async)]
pub fn hash_file(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    hash_of(&path).map_err(|e| e.to_string())
}

/// The SHA-256 of the file at `path` in hex, read a part at a time.
pub fn hash_of(path: &Path) -> io::Result<String> {
    let mut hashing = Hashing::new(io::sink());
    io::copy(
        &mut BufReader::with_capacity(COPY_BUFFER, File::open(path)?),
        &mut hashing,
    )?;
    Ok(hashing.finish().id)
}

/// What a file dialog shows: a kind of file and its extensions without the dot.
#[derive(serde::Deserialize)]
pub struct Filter {
    name: String,
    extensions: Vec<String>,
}

fn dialog(
    app: &AppHandle,
    filters: &[Filter],
) -> tauri_plugin_dialog::FileDialogBuilder<tauri::Wry> {
    let mut dialog = app.dialog().file();
    for Filter { name, extensions } in filters {
        let extensions: Vec<&str> = extensions.iter().map(String::as_str).collect();
        dialog = dialog.add_filter(name, &extensions);
    }
    dialog
}

/// The open dialog; the file chosen, now picked, or None when the user cancels.
#[tauri::command]
pub async fn pick_open(app: AppHandle, filters: Vec<Filter>) -> Option<PathBuf> {
    chosen(&app, dialog(&app, &filters).blocking_pick_file()?)
}

/// The open dialog for one document, outside a page (menu.rs); the file chosen, now picked.
pub fn pick_document(app: &AppHandle) -> Option<PathBuf> {
    chosen(
        app,
        app.dialog()
            .file()
            .add_filter("문서", &crate::docs::KINDS)
            .blocking_pick_file()?,
    )
}

/// The file chosen in a dialog, now picked.
fn chosen(app: &AppHandle, file: tauri_plugin_dialog::FilePath) -> Option<PathBuf> {
    let path = real(&file.into_path().ok()?);
    app.state::<Picked>().allow(&path);
    Some(path)
}

/// The save dialog, starting with `name` in `folder` (the downloads,
/// documents or desktop folder) when given; the path chosen, now picked.
#[tauri::command]
pub async fn pick_save(
    app: AppHandle,
    name: Option<String>,
    folder: Option<String>,
    filters: Vec<Filter>,
) -> Option<PathBuf> {
    let mut dialog = dialog(&app, &filters);
    if let Some(name) = name {
        dialog = dialog.set_file_name(name);
    }
    let paths = app.path();
    let start = match folder.as_deref() {
        Some("downloads") => paths.download_dir().ok(),
        Some("documents") => paths.document_dir().ok(),
        Some("desktop") => paths.desktop_dir().ok(),
        _ => None,
    };
    if let Some(start) = start {
        dialog = dialog.set_directory(start);
    }
    chosen(&app, dialog.blocking_save_file()?)
}

/// Writes the raw request body as a new file in the downloads folder, named
/// as the `name` header says, or with a number added when that name is taken:
/// what a browser does with a download. Its path, now picked.
#[tauri::command(async)]
pub fn save_download(
    app: AppHandle,
    request: Request<'_>,
    picked: State<Picked>,
) -> Result<PathBuf, String> {
    let name = file_name(&header(&request, "name")?);
    let path = download(&app, &name, body(&request)?)?;
    picked.allow(&path);
    Ok(path)
}

/// `name` as a file may have it on either system: `_` for what a name cannot hold.
fn file_name(name: &str) -> String {
    name.replace(|c: char| c.is_control() || r#"/\:*?"<>|"#.contains(c), "_")
}

/// Writes `bytes` as a new file named `name` in the downloads folder, with a
/// number added when that name is taken (`save_download`); its path.
pub fn download(app: &AppHandle, name: &str, bytes: &[u8]) -> Result<PathBuf, String> {
    let folder = app.path().download_dir().map_err(|e| e.to_string())?;
    let (stem, ext) = match name.rsplit_once('.') {
        Some((stem, ext)) if !stem.is_empty() => (stem.to_string(), format!(".{ext}")),
        _ => (name.to_string(), String::new()),
    };
    let names = (0..1000).map(|n| {
        folder.join(if n == 0 {
            name.to_string()
        } else {
            format!("{stem} ({n}){ext}")
        })
    });
    let path = take_name(names).map_err(|e| e.to_string())?;
    if let Err(e) = replace(&path, |out| out.write_all(bytes)) {
        let _ = std::fs::remove_file(&path);
        return Err(e.to_string());
    }
    Ok(real(&path))
}

/// Makes an empty file at the first of `paths` where there is none, which no
/// other write at the same time then takes.
fn take_name(paths: impl Iterator<Item = PathBuf>) -> io::Result<PathBuf> {
    for path in paths {
        match File::create_new(&path) {
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
            made => return made.map(|_| path),
        }
    }
    Err(io::Error::other("no free name"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn empty(name: &str) -> PathBuf {
        let folder = std::env::temp_dir().join(format!("hv-files-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&folder);
        std::fs::create_dir_all(&folder).unwrap();
        folder
    }

    #[test]
    fn gives_other_programs_plain_paths() {
        for (kept, given) in [
            (r"\\?\C:\강의\deck.md", r"C:\강의\deck.md"),
            (r"\\?\UNC\server\share\a.md", r"\\server\share\a.md"),
            (r"\\server\share\a.md", r"\\server\share\a.md"),
            ("/Users/a/deck.md", "/Users/a/deck.md"),
        ] {
            assert_eq!(plain(Path::new(kept)), Path::new(given));
        }
    }

    #[test]
    fn finds_a_file_named_in_parts_or_whole() {
        let folder = empty("spelled");
        // 그림/표.png, the folder in parts (NFD) and the file whole
        let parts = "\u{1100}\u{1173}\u{1105}\u{1175}\u{11b7}";
        std::fs::create_dir(folder.join(parts)).unwrap();
        std::fs::write(folder.join(parts).join("표.png"), "x").unwrap();
        for name in ["그림/표.png", "그림/\u{1111}\u{116d}.png"] {
            let found = spelled(&folder.join(name)).unwrap();
            assert_eq!(std::fs::read(found).unwrap(), b"x");
        }
        assert_eq!(spelled(&folder.join("그림/없음.png")), None);
        assert_eq!(spelled(&folder.join("없음/표.png")), None);
        // as long as a document likes
        assert_eq!(spelled(&folder.join("a/".repeat(30_000))), None);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn tells_another_disk_by_the_path_alone() {
        let same = |known: &str, path: &str| same_disk(Path::new(known), Path::new(path));
        assert!(same("/a/b.md", "/a/c.png"));
        if cfg!(windows) {
            assert!(same(r"\\?\C:\a\b.md", r"c:\a\c.png"));
            assert!(same(r"\\?\UNC\pc\share\b.md", r"\\PC\share\c.png"));
            for other in [
                r"\\pc\share\c.png",
                "//pc/share/c.png",
                r"\\?\UNC\pc\share\c.png",
                r"\\.\pipe\c.png",
                r"D:\c.png",
                "///pc/share/c.png",
            ] {
                assert!(!same(r"C:\a\b.md", other), "{other}");
            }
            assert!(!same(r"\\pc\share\b.md", r"\\other\share\c.png"));
        }
    }

    #[test]
    fn leaves_a_file_another_program_changed() {
        let folder = empty("changed");
        let path = folder.join("a.pdf");
        std::fs::write(&path, "opened").unwrap();
        let opened = hash_of(&path).unwrap();
        let first = write_over(&path, &opened, b"saved").unwrap();
        assert_eq!((first.size, first.id.clone()), (5, hash_of(&path).unwrap()));
        let second = write_tail(&path, 5, &first.id, b" more").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"saved more");
        assert_eq!(second.id, hash_of(&path).unwrap());
        // the end of what was written last goes for what is written now
        let third = write_tail(&path, 5, &second.id, b" other").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"saved other");

        // of the same size, or shorter than what is kept
        for theirs in ["saved OTHER", "s"] {
            std::fs::write(&path, theirs).unwrap();
            assert_eq!(write_over(&path, &third.id, b"mine").unwrap_err(), CHANGED);
            assert_eq!(
                write_tail(&path, 5, &third.id, b"mine").unwrap_err(),
                CHANGED
            );
            assert_eq!(std::fs::read(&path).unwrap(), theirs.as_bytes());
        }
        write_over(&path, "", b"mine").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"mine");
        // taken away: the whole is written anew
        std::fs::remove_file(&path).unwrap();
        write_over(&path, &third.id, b"whole").unwrap();
        assert_eq!(std::fs::read_dir(&folder).unwrap().count(), 1);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn names_taken_at_once_are_not_the_same() {
        let folder = empty("names");
        std::fs::write(folder.join("0"), "there").unwrap();
        let taken: std::collections::HashSet<PathBuf> = std::thread::scope(|scope| {
            let takers: Vec<_> = (0..8)
                .map(|_| {
                    scope.spawn(|| take_name((0..100).map(|n| folder.join(n.to_string()))).unwrap())
                })
                .collect();
            takers.into_iter().map(|t| t.join().unwrap()).collect()
        });
        assert_eq!(taken.len(), 8);
        assert_eq!(std::fs::read(folder.join("0")).unwrap(), b"there");
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn writes_of_one_file_at_once_do_not_mix() {
        let folder = empty("at-once");
        let path = folder.join("a.lecture");
        std::thread::scope(|scope| {
            for letter in b'a'..b'i' {
                let path = &path;
                scope.spawn(move || {
                    for size in [300_000, 10] {
                        replace(path, |out| out.write_all(&vec![letter; size])).unwrap();
                    }
                });
            }
        });
        let bytes = std::fs::read(&path).unwrap();
        assert!([300_000, 10].contains(&bytes.len()) && bytes.iter().all(|b| *b == bytes[0]));
        assert_eq!(std::fs::read_dir(&folder).unwrap().count(), 1);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn writes_a_file_whose_name_is_as_long_as_can_be() {
        let folder = empty("long");
        // 255 bytes, the most a name may have
        let path = folder.join(format!("{}{}", "가".repeat(84), "abc"));
        replace(&path, |out| out.write_all(b"a")).unwrap();
        replace(&path, |out| out.write_all(b"b")).unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"b");
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_download_keeps_its_whole_name() {
        assert_eq!(file_name("1/2학기: 강의?.pdf"), "1_2학기_ 강의_.pdf");
        assert_eq!(file_name(r"a\b.pdf"), "a_b.pdf");
    }
}
