//! HTML documents (DESIGN 「html」): a page the user picked shows in a frame
//! of an origin of its own, `hvdoc:` (http://hvdoc.localhost on Windows),
//! which serves only the files of the document's folder and below, so the
//! page has neither the app's commands nor any file outside that folder.
//! A deck Slidev built has an origin to itself, at its top: its router takes
//! the path for the slide's number, and it looks for its files from there.
//! Every HTML file it serves takes a small script first (html-bridge.js) that
//! tells the tab's page where the document scrolled and hands it the app's
//! keys; the page talks to it by `postMessage` only.

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use sha2::{Digest, Sha256};
use tauri::http::{header, Request, Response, StatusCode, Uri};
use tauri::{Manager, Runtime, State, UriSchemeContext};

use crate::files::Picked;
use crate::store::Store;

/// The scheme of the documents' origin.
pub const SCHEME: &str = "hvdoc";

/// Each HTML document opened, by the id in its URLs.
#[derive(Default)]
pub struct Opened(Mutex<HashMap<String, Document>>);

#[derive(Clone)]
struct Document {
    folder: PathBuf,
    /// Its file when it is a deck Slidev built, whose id is its host.
    deck: Option<PathBuf>,
}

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

/// What a lecture's document may do (docs/LESSON.md 「인터넷과 코드」): the
/// same, without the web.
pub fn csp_offline() -> String {
    CSP.replace(" https:", "")
}

/// The bridge, after what finds the places it draws on for the AI (places.js).
pub const BRIDGE: &str = concat!(include_str!("places.js"), include_str!("html-bridge.js"));

/// The URL of the HTML document at `path`, one the user picked, as the tab's
/// page shows it. Its id is not one a page could guess, as every document but
/// a deck shares the one origin; a deck's stays the same, and with it what the
/// deck keeps in its origin.
#[tauri::command]
pub fn html_open(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
    opened: State<Opened>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    let file = path.canonicalize().map_err(|e| e.to_string())?;
    let folder = file.parent().ok_or("no folder")?.to_path_buf();
    let name = file.file_name().ok_or("no name")?.to_string_lossy();
    let deck = is_deck(&std::fs::read(&file).map_err(|e| e.to_string())?);
    let mut hash = Sha256::new();
    if !deck {
        let now = SystemTime::now().duration_since(UNIX_EPOCH);
        hash.update(format!("{:?}", now.unwrap_or_default()));
    }
    hash.update(file.display().to_string());
    let id: String = hash.finalize()[..12]
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    let name = percent_encoding::utf8_percent_encode(&name, percent_encoding::NON_ALPHANUMERIC);
    let url = match (deck, cfg!(windows)) {
        (true, true) => format!("http://{SCHEME}.{id}.localhost/"),
        (true, false) => format!("{SCHEME}://{id}/"),
        (false, true) => format!("http://{SCHEME}.localhost/{id}/{name}"),
        (false, false) => format!("{SCHEME}://localhost/{id}/{name}"),
    };
    let deck = deck.then(|| file.clone());
    let document = Document { folder, deck };
    opened.0.lock().unwrap().insert(id, document);
    Ok(url)
}

/// Whether `page` is one Slidev built, by the meta tag it puts in.
fn is_deck(page: &[u8]) -> bool {
    let tag = br#"<meta property="slidev:version""#;
    page.windows(tag.len()).any(|at| at == tag)
}

/// Serves `/<id>/<path in the folder>`, or a deck's own origin: the file, or
/// 404 for one outside the folder or not there.
pub fn serve<R: Runtime>(
    ctx: UriSchemeContext<'_, R>,
    request: Request<Vec<u8>>,
) -> Response<Vec<u8>> {
    let found = file_of(&ctx.app_handle().state::<Opened>(), request.uri())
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

/// The file at `url`, when it is in the folder of its document or below.
fn file_of(opened: &Opened, url: &Uri) -> Option<PathBuf> {
    let get = |id: &str| opened.0.lock().unwrap().get(id).cloned();
    // on Windows a host ends with .localhost
    let host = url.host()?;
    if let Some(document) = get(host.strip_suffix(".localhost").unwrap_or(host)) {
        return asked(&document.folder, &document.deck?, url.path());
    }
    let (id, rest) = url.path().trim_start_matches('/').split_once('/')?;
    let Document { folder, deck: None } = get(id)? else {
        return None;
    };
    let rest = percent_encoding::percent_decode_str(rest)
        .decode_utf8()
        .ok()?;
    file_in(&folder, &folder, &rest)
}

/// The file `name` beside `from`, when it is in `folder` or below.
fn file_in(folder: &Path, from: &Path, name: &str) -> Option<PathBuf> {
    let file = from.join(name).canonicalize().ok()?;
    (file.starts_with(folder) && file.is_file()).then_some(file)
}

/// The file at the path `url` of an origin whose top is the document `file`:
/// beside the document, else in `folder`. A deck built for a folder of a web
/// server asks for its files with that folder's name in front, which is let
/// go; and a page of the deck itself is the document again.
pub fn asked(folder: &Path, file: &Path, url: &str) -> Option<PathBuf> {
    let path = url.split(['?', '#']).next()?;
    let path = percent_encoding::percent_decode_str(path)
        .decode_utf8()
        .ok()?;
    let mut rest = path.trim_start_matches('/');
    let page = !rest.rsplit('/').next()?.contains('.');
    while !rest.is_empty() {
        let name = rest.trim_end_matches('/');
        for from in [file.parent()?, folder] {
            if let Some(found) = file_in(folder, from, name) {
                return Some(found);
            }
        }
        rest = rest.split_once('/').map_or("", |(_, rest)| rest);
    }
    page.then(|| file.to_path_buf())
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn gives_the_files_of_the_folder_alone() {
        let top = std::env::temp_dir().join(format!("hv-html-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&top);
        let folder = top.join("lecture");
        std::fs::create_dir_all(folder.join("deck/assets")).unwrap();
        let top = top.canonicalize().unwrap();
        let folder = top.join("lecture");
        for name in [
            "../secret.txt",
            "deck/index.html",
            "deck/assets/a b.js",
            "pic.png",
        ] {
            std::fs::write(folder.join(name), "x").unwrap();
        }
        let file = folder.join("deck/index.html");
        let at = |url: &str| asked(&folder, &file, url);
        for url in ["/", "/3?clicks=2", "/repo/3", "/index.html"] {
            assert_eq!(at(url).as_ref(), Some(&file), "{url}");
        }
        for url in ["/assets/a%20b.js?v=1", "/repo/assets/a%20b.js"] {
            assert_eq!(at(url), Some(folder.join("deck/assets/a b.js")), "{url}");
        }
        assert_eq!(at("/pic.png"), Some(folder.join("pic.png")));
        for url in [
            "/none.js",
            "/../secret.txt",
            "/%2e%2e/secret.txt",
            "/a/../../secret.txt",
        ] {
            assert_eq!(at(url), None, "{url}");
        }
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn keeps_a_deck_to_its_own_origin() {
        let folder = std::env::temp_dir().canonicalize().unwrap();
        let file = folder.join(format!("hv-deck-{}.html", std::process::id()));
        std::fs::write(&file, "x").unwrap();
        let name = file.file_name().unwrap().to_str().unwrap();
        let opened = Opened::default();
        for (id, deck) in [("aa", Some(file.clone())), ("bb", None)] {
            let folder = folder.clone();
            let document = Document { folder, deck };
            opened.0.lock().unwrap().insert(id.into(), document);
        }
        let at = |url: String| file_of(&opened, &url.parse().unwrap());
        for host in ["aa", "aa.localhost"] {
            assert_eq!(at(format!("hvdoc://{host}/")).as_ref(), Some(&file));
            assert_eq!(at(format!("hvdoc://{host}/3")).as_ref(), Some(&file));
        }
        assert_eq!(
            at(format!("hvdoc://localhost/bb/{name}")).as_ref(),
            Some(&file)
        );
        for url in ["localhost/aa/", "bb/", "localhost/", "cc/"] {
            assert_eq!(at(format!("hvdoc://{url}{name}")), None, "{url}");
        }
        std::fs::remove_file(file).unwrap();
    }
}
