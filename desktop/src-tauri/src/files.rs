//! Files the page may read and write: only those the user picked (ARCHITECTURE
//! 「Tauri 명령」), that is chosen in a file dialog, dropped on a window,
//! handed to the app by the system or on its command line, or opened again
//! from the recent list. Every write goes to a temporary file in the same
//! folder that then takes the file's place, so a write cut short never leaves
//! a file half written.

use std::collections::HashSet;
use std::fs::File;
use std::io::{self, BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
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
    let name = path.file_name().ok_or(io::ErrorKind::InvalidInput)?;
    // a read-only file stays as it is: the rename would replace it on macOS, not on Windows
    if std::fs::metadata(path).is_ok_and(|meta| meta.permissions().readonly()) {
        return Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            "the file is read-only",
        ));
    }
    // a recording's name leaves room for these (record.ts `AFTER_NAME`)
    let temp = path.with_file_name(format!(
        ".{}.hv-{}",
        name.to_string_lossy(),
        std::process::id()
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
#[tauri::command]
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
#[tauri::command]
pub fn read_near(
    doc: PathBuf,
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Response, String> {
    picked.check(&store, &doc)?;
    let folder = doc
        .parent()
        .ok_or("no folder")?
        .canonicalize()
        .map_err(|e| e.to_string())?;
    let file = path.canonicalize().map_err(|e| e.to_string())?;
    let picture = file
        .extension()
        .and_then(|ext| ext.to_str())
        .is_some_and(|ext| PICTURES.contains(&ext.to_ascii_lowercase().as_str()));
    if !picture || !file.starts_with(&folder) {
        return Err(format!(
            "not a picture of the document's folder: {}",
            path.display()
        ));
    }
    std::fs::read(&file)
        .map(Response::new)
        .map_err(|e| e.to_string())
}

/// Writes the raw request body over the picked file whose path is in the
/// `path` header, percent-encoded, as header values are ASCII only.
#[tauri::command]
pub fn write_file(
    request: Request<'_>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<(), String> {
    let path = PathBuf::from(&*header(&request, "path")?);
    picked.check(&store, &path)?;
    let bytes = body(&request)?;
    replace(&path, |out| out.write_all(bytes)).map_err(|e| e.to_string())
}

/// What a file is after a write: its SHA-256 in hex, as the page fingerprints files, and its size.
#[derive(Serialize)]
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
/// is written after the file). `size` is how big the page last knew the file
/// to be; a file changed since is left alone.
#[tauri::command]
pub fn write_after(
    request: Request<'_>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Written, String> {
    let path = PathBuf::from(&*header(&request, "path")?);
    picked.check(&store, &path)?;
    let number = |name| {
        header(&request, name)?
            .parse::<u64>()
            .map_err(|e| e.to_string())
    };
    let (keep, size) = (number("keep")?, number("size")?);
    let tail = body(&request)?;
    let mut file = File::open(&path).map_err(|e| e.to_string())?;
    let now = file.metadata().map_err(|e| e.to_string())?.len();
    if now != size || keep > size {
        return Err(format!("the file changed: {now} bytes, not {size}"));
    }
    let mut written = None;
    replace(&path, |out| {
        let mut hashing = Hashing::new(out);
        io::copy(
            &mut BufReader::with_capacity(COPY_BUFFER, (&mut file).take(keep)),
            &mut hashing,
        )?;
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
/// what a browser does with a download. Its name.
#[tauri::command]
pub fn save_download(app: AppHandle, request: Request<'_>) -> Result<String, String> {
    let name = header(&request, "name")?;
    let name = Path::new(&*name)
        .file_name()
        .ok_or("no file name")?
        .to_string_lossy()
        .into_owned();
    download(&app, &name, body(&request)?)
}

/// Writes `bytes` as a new file named `name` in the downloads folder, with a
/// number added when that name is taken (`save_download`); its name.
pub fn download(app: &AppHandle, name: &str, bytes: &[u8]) -> Result<String, String> {
    let folder = app.path().download_dir().map_err(|e| e.to_string())?;
    let (stem, ext) = match name.rsplit_once('.') {
        Some((stem, ext)) if !stem.is_empty() => (stem.to_string(), format!(".{ext}")),
        _ => (name.to_string(), String::new()),
    };
    let path = (0..1000)
        .map(|n| {
            folder.join(if n == 0 {
                name.to_string()
            } else {
                format!("{stem} ({n}){ext}")
            })
        })
        .find(|path| !path.exists())
        .ok_or("no free name")?;
    replace(&path, |out| out.write_all(bytes)).map_err(|e| e.to_string())?;
    Ok(path
        .file_name()
        .unwrap_or_default()
        .to_string_lossy()
        .into_owned())
}
