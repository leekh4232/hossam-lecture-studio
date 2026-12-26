//! HTML documents (DESIGN 「html」): a page the user picked shows in a frame
//! of an origin of its own, `hvdoc://<id>` (http://hvdoc.<id>.localhost on
//! Windows), which serves only the files of the document's folder and below, so
//! the page has neither the app's commands, nor any file outside that folder,
//! nor the page and the files of another document.
//! A deck Slidev built is at the top of its origin: its router takes the path
//! for the slide's number, and it looks for its files from there.
//! Every HTML file it serves takes a small script first (html-bridge.js) that
//! tells the tab's page where the document scrolled and hands it the app's
//! keys; the page talks to it by `postMessage` only.

use std::collections::HashMap;
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use percent_encoding::{percent_decode_str, utf8_percent_encode, NON_ALPHANUMERIC};
use sha2::{Digest, Sha256};
use tauri::http::{header, Request, Response, StatusCode, Uri};
use tauri::{AppHandle, Manager, Runtime, State, UriSchemeContext, UriSchemeResponder};

use crate::docs;
use crate::files::{self, Picked};
use crate::store::Store;

/// The scheme of the documents' origin.
pub const SCHEME: &str = "hvdoc";

/// Each HTML document opened, by the id that is its host.
#[derive(Default)]
pub struct Opened(Mutex<HashMap<String, Document>>);

#[derive(Clone)]
struct Document {
    folder: PathBuf,
    /// Its file when it is a deck Slidev built.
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
/// page shows it. Its id is one no page could guess, made of a secret of this
/// computer, and stays the same, and with it what the page keeps in its origin.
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
    hash.update(store.secret("htmlSecret")?);
    hash.update(file.display().to_string());
    let id: String = hash.finalize()[..12]
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    let mut url = if cfg!(windows) {
        format!("http://{SCHEME}.{id}.localhost/")
    } else {
        format!("{SCHEME}://{id}/")
    };
    if !deck {
        url.extend(utf8_percent_encode(&name, NON_ALPHANUMERIC));
    }
    let deck = deck.then(|| file.clone());
    let document = Document { folder, deck };
    opened.0.lock().unwrap().insert(id, document);
    Ok(url)
}

/// Opens the file at `url`, which an HTML document links and the user pressed,
/// as one an md links (docs.rs `open_linked`). The URL is of the document's
/// origin, so the file is in its folder or below.
#[tauri::command]
pub fn open_beside(app: AppHandle, url: String, opened: State<Opened>) -> Result<(), String> {
    let url = url.parse().map_err(|_| "파일의 주소가 아닙니다")?;
    docs::open_found(&app, file_of(&opened, &url))
}

/// Whether `page` is one Slidev built, by the meta tag it puts in.
fn is_deck(page: &[u8]) -> bool {
    let tag = br#"<meta property="slidev:version""#;
    page.windows(tag.len()).any(|at| at == tag)
}

/// Serves a document's origin: the file at the path in its folder, or 404 for
/// one outside the folder or not there. On a thread of its own, as a
/// video may take long to read and the app's windows wait on this one.
pub fn serve<R: Runtime>(
    ctx: UriSchemeContext<'_, R>,
    request: Request<Vec<u8>>,
    responder: UriSchemeResponder,
) {
    let app = ctx.app_handle().clone();
    std::thread::spawn(move || {
        let range = request
            .headers()
            .get(header::RANGE)
            .and_then(|range| range.to_str().ok());
        let given = file_of(&app.state::<Opened>(), request.uri())
            .and_then(|file| answer(&file, range).ok());
        responder.respond(given.unwrap_or_else(|| {
            Response::builder()
                .status(StatusCode::NOT_FOUND)
                .body(Vec::new())
                .unwrap()
        }));
    });
}

/// The most bytes given at once of a file asked for in parts, as Tauri's own
/// asset protocol gives: the web view asks on for the rest.
const PART: u64 = 1000 * 1024;

/// The file, or the part of it the header `range` asks for: a web view moves
/// in a video only when it can ask for parts (WebView2).
fn answer(file: &Path, range: Option<&str>) -> std::io::Result<Response<Vec<u8>>> {
    let kind = kind_of(file);
    let mut response = Response::builder()
        .header(header::CONTENT_SECURITY_POLICY, CSP)
        .header("X-Content-Type-Options", "nosniff")
        .header(header::CACHE_CONTROL, "no-store");
    let body = if kind == "text/html" {
        let (page, kind) = in_utf8(std::fs::read(file)?);
        response = response.header(header::CONTENT_TYPE, kind);
        with_bridge(page)
    } else {
        response = response
            .header(header::CONTENT_TYPE, kind)
            .header(header::ACCEPT_RANGES, "bytes");
        let mut open = std::fs::File::open(file)?;
        let size = open.metadata()?.len();
        match range.and_then(|range| part_of(range, size)) {
            None => std::fs::read(file)?,
            Some(None) => {
                response = response
                    .status(StatusCode::RANGE_NOT_SATISFIABLE)
                    .header(header::CONTENT_RANGE, format!("bytes */{size}"));
                Vec::new()
            }
            Some(Some((first, last))) => {
                response = response.status(StatusCode::PARTIAL_CONTENT).header(
                    header::CONTENT_RANGE,
                    format!("bytes {first}-{last}/{size}"),
                );
                let mut part = Vec::new();
                open.seek(SeekFrom::Start(first))?;
                open.take(last - first + 1).read_to_end(&mut part)?;
                part
            }
        }
    };
    Ok(response.body(body).expect("headers of plain text"))
}

/// The first and last byte `range` asks for of a file of `size`, at most
/// `PART` of them; `Some(None)` when the file has none of them, and `None` for
/// a header that is not one plain part, which gets the whole file.
fn part_of(range: &str, size: u64) -> Option<Option<(u64, u64)>> {
    let (first, last) = range.strip_prefix("bytes=")?.split_once('-')?;
    let number = |text: &str| text.trim().parse::<u64>().ok();
    let (first, last) = match (first.trim(), last.trim()) {
        ("", last) => (size.saturating_sub(number(last)?), u64::MAX),
        (first, "") => (number(first)?, u64::MAX),
        (first, last) => (number(first)?, number(last)?),
    };
    if first >= size || last < first {
        return Some(None);
    }
    Some(Some((first, last.min(size - 1).min(first + PART - 1))))
}

/// The page in UTF-8 and its kind: one in UTF-16, which its first bytes tell
/// as a browser takes them, is put in UTF-8 for the bridge to go in it.
fn in_utf8(page: Vec<u8>) -> (Vec<u8>, &'static str) {
    let unit: fn(&[u8; 2]) -> u16 = match page.get(..2) {
        Some([0xff, 0xfe]) => |two| u16::from_le_bytes(*two),
        Some([0xfe, 0xff]) => |two| u16::from_be_bytes(*two),
        _ => return (page, "text/html"),
    };
    let units: Vec<u16> = page[2..].as_chunks().0.iter().map(unit).collect();
    let text = String::from_utf16_lossy(&units);
    // said here, as the page's own <meta> may still say UTF-16
    (text.into_bytes(), "text/html; charset=utf-8")
}

/// The file at `url`, when it is in the folder of its document or below.
fn file_of(opened: &Opened, url: &Uri) -> Option<PathBuf> {
    // on Windows a host ends with .localhost, and in a link's address starts with the scheme (html_open)
    let host = url.host()?;
    let id = host.strip_suffix(".localhost").unwrap_or(host);
    let id = id.strip_prefix("hvdoc.").unwrap_or(id);
    let Document { folder, deck } = opened.0.lock().unwrap().get(id).cloned()?;
    if let Some(deck) = deck {
        return asked(&folder, &deck, url.path());
    }
    let name = url.path().trim_start_matches('/');
    let mut name = percent_decode_str(name).decode_utf8().ok()?.into_owned();
    if name.is_empty() || name.ends_with('/') {
        name += "index.html";
    }
    file_in(&folder, &folder, &name)
}

/// The file `name` beside `from`, when it is in `folder` or below.
fn file_in(folder: &Path, from: &Path, name: &str) -> Option<PathBuf> {
    let file = from.join(name);
    if !files::same_disk(folder, &file) {
        return None;
    }
    let file = files::spelled(&file)?.canonicalize().ok()?;
    (file.starts_with(folder) && file.is_file()).then_some(file)
}

/// The file at the path `url` of an origin whose top is the document `file`:
/// beside the document, else in `folder`. A deck built for a folder of a web
/// server asks for its files with that folder's name in front, which is let
/// go; and a page of the deck itself is the document again.
pub fn asked(folder: &Path, file: &Path, url: &str) -> Option<PathBuf> {
    let path = url.split(['?', '#']).next()?;
    let path = percent_decode_str(path).decode_utf8().ok()?;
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
        // after the mark that says the page is in UTF-8, which only counts first
        .unwrap_or(if page.starts_with(b"\xef\xbb\xbf") {
            3
        } else {
            0
        });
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
        "txt" | "md" | "csv" | "tsv" | "log" | "xml" | "xhtml" | "yaml" | "yml" | "toml"
        | "ini" | "py" | "java" | "kt" | "c" | "h" | "cpp" | "hpp" | "cs" | "go" | "rs" | "rb"
        | "php" | "swift" | "r" | "ts" | "tsx" | "jsx" | "vue" | "scss" | "sql" | "sh" | "bat"
        | "ps1" => "text/plain; charset=utf-8",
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
    fn gives_a_file_in_parts() {
        let file = std::env::temp_dir().join(format!("hv-part-{}.mp4", std::process::id()));
        let bytes: Vec<u8> = (0..2_500_000u32).map(|n| n as u8).collect();
        std::fs::write(&file, &bytes).unwrap();
        let ask = |range: Option<&str>| {
            let given = answer(&file, range).unwrap();
            let header = given.headers().get(header::CONTENT_RANGE);
            let range = header.map(|range| range.to_str().unwrap().to_string());
            assert_eq!(given.headers()[header::ACCEPT_RANGES], "bytes");
            (given.status().as_u16(), range, given.into_body())
        };
        let part = |range: &str, first: usize, last: usize| {
            let said = format!("bytes {first}-{last}/2500000");
            let given = (206, Some(said), bytes[first..=last].to_vec());
            assert!(ask(Some(range)) == given, "{range}");
        };
        part("bytes=0-1", 0, 1);
        part("bytes=100-", 100, 100 + PART as usize - 1);
        part("bytes=2000000-", 2_000_000, 2_499_999);
        part("bytes=-500", 2_499_500, 2_499_999);
        part("bytes=2499999-9999999", 2_499_999, 2_499_999);
        let none = (416, Some("bytes */2500000".to_string()), Vec::new());
        assert!(ask(Some("bytes=2500000-")) == none);
        for whole in [None, Some("bytes=0-1,5-6"), Some("lines=1-2")] {
            assert!(ask(whole) == (200, None, bytes.clone()), "{whole:?}");
        }
        std::fs::remove_file(file).unwrap();
    }

    #[test]
    fn reads_a_page_in_utf_16() {
        let text = "<html><head><title>한글 😀</title></head></html>";
        let units = || std::iter::once(0xfeff).chain(text.encode_utf16());
        let little: Vec<u8> = units().flat_map(u16::to_le_bytes).collect();
        let big: Vec<u8> = units().flat_map(u16::to_be_bytes).collect();
        for page in [little, big] {
            let (page, kind) = in_utf8(page);
            assert_eq!(kind, "text/html; charset=utf-8");
            assert_eq!(page, text.as_bytes());
        }
        assert_eq!(in_utf8(text.into()), (text.into(), "text/html"));
        // the mark of UTF-8 stays in front of the bridge
        assert!(with_bridge(b"\xef\xbb\xbfhello".to_vec()).starts_with(b"\xef\xbb\xbf<script>"));
    }

    #[test]
    fn knows_the_files_the_bridge_leaves_in_place() {
        // those of `kind_of`, by its text: a match has no list of its arms
        let (_, table) = include_str!("html.rs")
            .split_once("match ext.as_str() {")
            .unwrap();
        let table = table.split_once("_ =>").unwrap().0;
        let elsewhere = ["md", "woff", "woff2", "ttf", "otf", "wasm"];
        let mut known: Vec<&str> = table.split('"').skip(1).step_by(2).collect();
        known.retain(|name| !name.contains('/') && !elsewhere.contains(name));
        let (_, shown) = BRIDGE.split_once(r"const SHOWN = /\.(").unwrap();
        let mut shown: Vec<&str> = shown.split_once(')').unwrap().0.split('|').collect();
        known.sort();
        shown.sort();
        assert_eq!(known, shown);
        for name in ["a.csv", "a.LOG", "a.xml", "a.xhtml", "a.py"] {
            assert_eq!(
                kind_of(Path::new(name)),
                "text/plain; charset=utf-8",
                "{name}"
            );
        }
    }

    #[test]
    fn gives_the_page_of_a_folder() {
        let folder = std::env::temp_dir().join(format!("hv-folder-{}", std::process::id()));
        std::fs::create_dir_all(folder.join("1.2절")).unwrap();
        std::fs::create_dir_all(folder.join("빈 곳")).unwrap();
        let folder = folder.canonicalize().unwrap();
        let page = folder.join("1.2절/index.html");
        std::fs::write(&page, "x").unwrap();
        let opened = Opened::default();
        let document = Document {
            folder: folder.clone(),
            deck: None,
        };
        opened.0.lock().unwrap().insert("aa".into(), document);
        let at = |path: &str| file_of(&opened, &format!("hvdoc://aa/{path}").parse().unwrap());
        assert_eq!(at("1.2%EC%A0%88/").as_ref(), Some(&page));
        assert_eq!(at("%EB%B9%88%20%EA%B3%B3/"), None);
        assert_eq!(at("%2e%2e/"), None);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn keeps_a_document_to_its_own_origin() {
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
        for host in ["bb", "bb.localhost"] {
            assert_eq!(at(format!("hvdoc://{host}/{name}")).as_ref(), Some(&file));
            assert_eq!(at(format!("hvdoc://{host}/3")), None);
        }
        // as a link has it on Windows
        for id in ["aa", "bb"] {
            let url = format!("http://hvdoc.{id}.localhost/{name}");
            assert_eq!(at(url).as_ref(), Some(&file));
        }
        assert_eq!(at(format!("http://hvdoc.cc.localhost/{name}")), None);
        // a link's address: with its part, and never out of the folder
        assert_eq!(
            at(format!("hvdoc://bb/{name}?a#page=2")).as_ref(),
            Some(&file)
        );
        let above = folder.file_name().unwrap().to_str().unwrap();
        for out in ["..%2F", "%2e%2e%2f", "x%2F..%2F..%2F", "%2F"] {
            assert_eq!(
                at(format!("hvdoc://bb/{out}{above}%2F..%2F..%2Fetc%2Fhosts")),
                None,
                "{out}"
            );
        }
        for url in ["bb/aa/", "localhost/bb/", "localhost/", "cc/"] {
            assert_eq!(at(format!("hvdoc://{url}{name}")), None, "{url}");
        }
        std::fs::remove_file(file).unwrap();
    }
}
