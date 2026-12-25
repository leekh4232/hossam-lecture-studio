//! HTML documents (DESIGN 「html」): a page the user picked shows in a frame
//! of an origin of its own, `hvdoc:` (http://hvdoc.localhost on Windows),
//! which serves only the files of the document's folder and below, so the
//! page has neither the app's commands nor any file outside that folder.
//! Every HTML file it serves takes a small script first (html-bridge.js) that
//! tells the tab's page where the document scrolled and hands it the app's
//! keys; the page talks to it by `postMessage` only.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use sha2::{Digest, Sha256};
use tauri::http::{header, Request, Response, StatusCode};
use tauri::{Manager, Runtime, State, UriSchemeContext};

use crate::files::Picked;
use crate::store::Store;

/// The scheme of the documents' origin.
pub const SCHEME: &str = "hvdoc";

/// The folder of each HTML document opened, by the id in its URLs.
#[derive(Default)]
pub struct Folders(Mutex<HashMap<String, PathBuf>>);

/// What an HTML document may do (DESIGN 「html」): its own scripts and those
/// of the web (https: a page built with a CDN still works), its folder's
/// files, and no fetch beyond them, nor a form sent elsewhere.
pub const CSP: &str = "default-src 'self'; \
script-src 'self' 'unsafe-inline' 'unsafe-eval' blob: https:; \
style-src 'self' 'unsafe-inline' https:; \
img-src 'self' data: blob: https:; \
font-src 'self' data: https:; \
media-src 'self' data: blob: https:; \
connect-src 'self'; frame-src 'self'; form-action 'self'; base-uri 'self'";

/// The bridge, after what finds the places it draws on for the AI (places.js).
pub const BRIDGE: &str = concat!(include_str!("places.js"), include_str!("html-bridge.js"));

/// The URL of the HTML document at `path`, one the user picked, as the tab's
/// page shows it. Its id is not one a page could guess, as every document
/// shares the one origin.
#[tauri::command]
pub fn html_open(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
    folders: State<Folders>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    let file = path.canonicalize().map_err(|e| e.to_string())?;
    let folder = file.parent().ok_or("no folder")?.to_path_buf();
    let name = file.file_name().ok_or("no name")?.to_string_lossy();
    let mut hash = Sha256::new();
    hash.update(format!(
        "{:?}{}",
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default(),
        file.display()
    ));
    let id: String = hash.finalize()[..12]
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    folders.0.lock().unwrap().insert(id.clone(), folder);
    let name = percent_encoding::utf8_percent_encode(&name, percent_encoding::NON_ALPHANUMERIC);
    Ok(if cfg!(windows) {
        format!("http://{SCHEME}.localhost/{id}/{name}")
    } else {
        format!("{SCHEME}://localhost/{id}/{name}")
    })
}

/// Serves `/<id>/<path in the folder>`: the file, or 404 for one outside the
/// folder or not there.
pub fn serve<R: Runtime>(
    ctx: UriSchemeContext<'_, R>,
    request: Request<Vec<u8>>,
) -> Response<Vec<u8>> {
    let found = file_of(&ctx.app_handle().state::<Folders>(), request.uri().path())
        .and_then(|file| Some((std::fs::read(&file).ok()?, file)));
    let Some((bytes, file)) = found else {
        return Response::builder()
            .status(StatusCode::NOT_FOUND)
            .body(Vec::new())
            .unwrap();
    };
    let kind = kind_of(&file);
    let body = if kind == "text/html" {
        with_bridge(bytes)
    } else {
        bytes
    };
    Response::builder()
        .header(header::CONTENT_TYPE, kind)
        .header(header::CONTENT_SECURITY_POLICY, CSP)
        .header("X-Content-Type-Options", "nosniff")
        .header(header::CACHE_CONTROL, "no-store")
        .body(body)
        .unwrap()
}

/// The file of a URL path, when it is in the folder of its id or below.
fn file_of(folders: &Folders, path: &str) -> Option<PathBuf> {
    let (id, rest) = path.trim_start_matches('/').split_once('/')?;
    let folder = folders.0.lock().unwrap().get(id)?.clone();
    let rest = percent_encoding::percent_decode_str(rest)
        .decode_utf8()
        .ok()?;
    let file = folder.join(rest.as_ref()).canonicalize().ok()?;
    (file.starts_with(&folder) && file.is_file()).then_some(file)
}

/// The bridge, first thing in the page's head, so it hears the keys before
/// the page's own scripts; after `<html>` or the doctype when it has no
/// head, as a script before the doctype would put the page in quirks mode.
fn with_bridge(page: Vec<u8>) -> Vec<u8> {
    let script = format!("<script>{BRIDGE}</script>");
    let lower = page
        .iter()
        .take(4096)
        .map(u8::to_ascii_lowercase)
        .collect::<Vec<_>>();
    let after = |tag: &[u8]| {
        let start = lower.windows(tag.len()).position(|w| w == tag)?;
        lower[start..]
            .iter()
            .position(|&b| b == b'>')
            .map(|end| start + end + 1)
    };
    let at = [&b"<head"[..], b"<html", b"<!doctype"]
        .into_iter()
        .find_map(after)
        .unwrap_or(0);
    [&page[..at], script.as_bytes(), &page[at..]].concat()
}

pub fn kind_of(file: &Path) -> &'static str {
    let ext = file
        .extension()
        .and_then(|e| e.to_str())
        .unwrap_or("")
        .to_ascii_lowercase();
    match ext.as_str() {
        "html" | "htm" => "text/html",
        "css" => "text/css",
        "js" | "mjs" => "text/javascript",
        "json" | "map" => "application/json",
        "svg" => "image/svg+xml",
        "png" => "image/png",
        "jpg" | "jpeg" => "image/jpeg",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "avif" => "image/avif",
        "ico" => "image/x-icon",
        "woff" => "font/woff",
        "woff2" => "font/woff2",
        "ttf" => "font/ttf",
        "otf" => "font/otf",
        "mp4" => "video/mp4",
        "webm" => "video/webm",
        "mp3" => "audio/mpeg",
        "wav" => "audio/wav",
        "ogg" => "audio/ogg",
        "wasm" => "application/wasm",
        "txt" | "md" => "text/plain; charset=utf-8",
        _ => "application/octet-stream",
    }
}
