//! The pictures of a lecture whose document is not a PDF (docs/LESSON.md
//! 「문서를 화면에 놓는 법」): a hidden window lays the document out at the
//! lecture's own size, brings it to what each scene shows (stage.js), and the
//! web view draws that as a picture of the video's pixels, once for all scenes
//! alike. The player and the video take the same pictures, so that they show
//! the same and nothing half drawn; the screen is not captured.
//!
//! An md or a notebook shows in the app's own md page (src/md/lesson.ts). An
//! HTML, a built Slidev deck too, comes from a server of this computer that
//! lives as long as the window and gives the lecture's files alone: of an
//! origin that has none of the app's commands, and at its top, where a deck
//! built with Slidev's own settings looks for its files. A Slidev md has a
//! Slidev server of its own (slidev.rs).

use std::io::Write;
use std::net::{Ipv4Addr, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::{Duration, Instant};

use serde::Deserialize;
use serde_json::Value;
use tauri::ipc::Response;
use tauri::{AppHandle, Manager, State, Url, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

use super::{file_beside, is_packed, unpack, within, LESSON};
use crate::files::Picked;
use crate::store::Store;
use crate::{docs, html, mcp, slidev};

/// The label of the hidden window, and the id of its Slidev server.
const LABEL: &str = "lesson-stage";
/// Where a .lecture is unpacked while its document shows, in the app's data folder.
const UNPACKED: &str = "lecture-open";
/// The longer side of the page a document is laid out on, in CSS pixels.
const LONG: f64 = 1280.0;
/// How long a scene's page may take: more than stage.js waits, which tells what it waited for.
const WAIT: Duration = Duration::from_secs(150);
/// Between two looks at the page: a frame of the page's.
const LOOK: Duration = Duration::from_millis(16);

/// What the page runs first.
const SCRIPT: &str = concat!(include_str!("../places.js"), include_str!("stage.js"));

/// One lecture is drawn at a time, as there is one hidden window.
static ONE: Mutex<()> = Mutex::new(());

/// Where stage.js says the document is in the window.
#[derive(Deserialize)]
struct Drawn {
    #[serde(rename = "box")]
    place: [f64; 4],
    /// How far the page itself is scrolled.
    #[cfg_attr(not(windows), allow(dead_code))]
    scroll: [f64; 2],
}

/// What each of `views` of the document of the lecture at `path` looks like in
/// a video of `width`×`height`: for each, what stage.js said of it as JSON and
/// its picture as a PNG, each after its length (32 bits, little endian). One
/// that could not be shown has its `error` and no picture. `slidev` is whether
/// a Markdown is a Slidev deck.
#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub async fn lesson_stage(
    app: AppHandle,
    picked: State<'_, Picked>,
    store: State<'_, Store>,
    path: PathBuf,
    document: String,
    slidev: bool,
    width: u32,
    height: u32,
    views: Vec<Value>,
) -> Result<Response, String> {
    picked.check(&store, &path)?;
    tauri::async_runtime::spawn_blocking(move || {
        let _awake = Awake::keep(&app);
        let _one = ONE.lock().unwrap_or_else(|gone| gone.into_inner());
        let unpacked = app.state::<Store>().root().join(UNPACKED);
        let done = file_of(&path, &document, &unpacked)
            .and_then(|(folder, file)| draw(&app, &folder, &file, slidev, (width, height), &views));
        slidev::stop(&app, LABEL);
        let _ = std::fs::remove_dir_all(&unpacked);
        done.map(Response::new)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// Keeps the page that waits for the pictures awake: WebKit puts one out of
/// sight to sleep after some seconds of nothing, and it would hear of them
/// only once something else woke it.
struct Awake(Arc<AtomicBool>);

impl Awake {
    fn keep(app: &AppHandle) -> Awake {
        let over = Arc::new(AtomicBool::new(false));
        let (app, ended) = (app.clone(), over.clone());
        std::thread::spawn(move || {
            while !ended.load(Ordering::SeqCst) {
                if let Some(window) = app.get_webview_window(docs::MAIN) {
                    let _ = window.eval("0");
                }
                std::thread::sleep(Duration::from_secs(1));
            }
        });
        Awake(over)
    }
}

impl Drop for Awake {
    fn drop(&mut self) {
        self.0.store(true, Ordering::SeqCst);
    }
}

/// The folder of the lecture at `path` and `document` in it, a .lecture unpacked into `unpacked`.
fn file_of(path: &Path, document: &str, unpacked: &Path) -> Result<(PathBuf, PathBuf), String> {
    // what an app cut off left
    let _ = std::fs::remove_dir_all(unpacked);
    let lesson = if is_packed(path) {
        unpack(path, unpacked)?;
        unpacked.join(LESSON)
    } else {
        path.to_path_buf()
    };
    let file = file_beside(&lesson, document)?;
    let folder = lesson
        .parent()
        .and_then(|folder| folder.canonicalize().ok());
    Ok((folder.ok_or("강의 폴더가 없습니다")?, file))
}

fn draw(
    app: &AppHandle,
    folder: &Path,
    file: &Path,
    slidev: bool,
    (width, height): (u32, u32),
    views: &[Value],
) -> Result<Vec<u8>, String> {
    // gives the files as long as the window is there
    let mut _site = None;
    let url = if html::kind_of(file) == "text/html" {
        let site = Site::open(folder, file).map_err(|e| e.to_string())?;
        let url = format!("http://localhost:{}/", site.port);
        _site = Some(site);
        WebviewUrl::External(url.parse().map_err(|e| format!("{e}"))?)
    } else {
        // the lecture was picked, and its document with it
        app.state::<Picked>().allow(file);
        if slidev {
            let url = slidev::start(app, file, LABEL.into()).map_err(|error| {
                match error.strip_prefix("missing:") {
                    Some(what) => format!("Slidev md 강의에는{what}가 필요합니다. 덱(md)을 이 앱에서 한 번 열어 설치하거나, 빌드한 html을 쓰세요"),
                    None => error,
                }
            })?;
            WebviewUrl::External(url.parse().map_err(|e| format!("{e}"))?)
        } else {
            WebviewUrl::App(md_page(file)?.into())
        }
    };
    let scale = LONG / f64::from(width.max(height));
    let size = [f64::from(width) * scale, f64::from(height) * scale];
    let window = WebviewWindowBuilder::new(app, LABEL, url)
        .title("강의 화면")
        .inner_size(size[0], size[1])
        .decorations(false)
        .resizable(false)
        .focused(false)
        .skip_taskbar(true)
        .initialization_script(SCRIPT);
    // WebView2 draws no page of a hidden window: there it is out of the screen instead
    let window = if cfg!(windows) {
        window.position(-20_000.0, -20_000.0)
    } else {
        window.visible(false)
    };
    let window = window.build().map_err(|e| e.to_string())?;
    let done = pictures(&window, size, (width, height), views);
    let _ = window.destroy();
    // its name is free again once it is gone
    let gone = Instant::now();
    while app.get_webview_window(LABEL).is_some() && gone.elapsed() < Duration::from_secs(5) {
        std::thread::sleep(LOOK);
    }
    done
}

/// The address of the md page with the document at `file` (src/md/lesson.ts).
fn md_page(file: &Path) -> Result<String, String> {
    let path = file.to_string_lossy();
    // a file URL has no \\?\ of Windows (src/md/paths.ts)
    let plain = match path.strip_prefix(r"\\?\UNC\") {
        Some(share) => format!(r"\\{share}"),
        None => path.strip_prefix(r"\\?\").unwrap_or(&path).to_string(),
    };
    let url = Url::from_file_path(plain).map_err(|()| "문서의 경로를 읽지 못했습니다")?;
    let encoded = |text: &str| {
        percent_encoding::utf8_percent_encode(text, percent_encoding::NON_ALPHANUMERIC).to_string()
    };
    Ok(format!(
        "md/lesson.html?file={}&path={}",
        encoded(url.as_str()),
        encoded(&path)
    ))
}

fn pictures(
    window: &WebviewWindow,
    #[cfg_attr(not(windows), allow(unused_variables))] size: [f64; 2],
    video: (u32, u32),
    views: &[Value],
) -> Result<Vec<u8>, String> {
    #[cfg(windows)]
    lay_out(window, size)?;
    let mut all = Vec::new();
    for (n, view) in views.iter().enumerate() {
        let said = look(window, n + 1, view)?;
        let picture = match serde_json::from_str::<Drawn>(&said) {
            Ok(drawn) => {
                let [_, _, width, height] = drawn.place;
                picture(window, &drawn, fit([width, height], video))?
            }
            // its error is the page's to tell
            Err(_) => Vec::new(),
        };
        for part in [said.as_bytes(), &picture] {
            all.extend_from_slice(&(part.len() as u32).to_le_bytes());
            all.extend_from_slice(part);
        }
    }
    Ok(all)
}

/// The video's pixels to one of a document's `size`: as large as the video
/// holds it, and without an edge left when the two have all but one shape.
fn fit(size: [f64; 2], (width, height): (u32, u32)) -> f64 {
    let [x, y] = [f64::from(width) / size[0], f64::from(height) / size[1]];
    if (x / y - 1.0).abs() < 0.01 {
        x.max(y)
    } else {
        x.min(y)
    }
}

/// Has the page do `view`, the `n`th, and waits for what it says of it. A page
/// that loads anew meanwhile, as Vite has it do, is asked again.
fn look(window: &WebviewWindow, n: usize, view: &Value) -> Result<String, String> {
    let ask = format!("window.__hvStage?.look({n}, {view}) ?? null");
    let began = Instant::now();
    while began.elapsed() < WAIT {
        let (sent, got) = mpsc::channel();
        window
            .eval_with_callback(&ask, move |said| drop(sent.send(said)))
            .map_err(|_| "강의 화면이 닫혔습니다".to_string())?;
        // a page going away does not answer
        if let Ok(said) = got.recv_timeout(Duration::from_secs(5)) {
            if let Ok(Some(said)) = serde_json::from_str::<Option<String>>(&said) {
                return Ok(said);
            }
        }
        std::thread::sleep(LOOK);
    }
    Err("강의의 문서를 제때 그리지 못했습니다".into())
}

/// The document as it is `drawn` in the window, a PNG of `scale` pixels to one of the page's.
#[cfg(not(windows))]
fn picture(window: &WebviewWindow, drawn: &Drawn, scale: f64) -> Result<Vec<u8>, String> {
    // the web view counts in the screen's points, which may have more pixels
    let points = scale / window.scale_factor().map_err(|e| e.to_string())?;
    crate::snapshot::png(window, drawn.place, points)
}

#[cfg(windows)]
fn picture(window: &WebviewWindow, drawn: &Drawn, scale: f64) -> Result<Vec<u8>, String> {
    let ([x, y, width, height], [left, top]) = (drawn.place, drawn.scroll);
    // DevTools counts from the top of the page, not of what shows of it
    let part = serde_json::json!({ "format": "png", "clip":
        { "x": x + left, "y": y + top, "width": width, "height": height, "scale": scale } });
    devtools(window, "Page.captureScreenshot", &part)?["data"]
        .as_str()
        .and_then(crate::export::unbase64)
        .ok_or_else(|| "화면 그림을 만들지 못했습니다".into())
}

/// Lays the page out at `size`, whatever the screen's scale.
#[cfg(windows)]
fn lay_out(window: &WebviewWindow, [width, height]: [f64; 2]) -> Result<(), String> {
    let screen = serde_json::json!({ "width": width.round() as u32, "height": height.round() as u32, "deviceScaleFactor": 1, "mobile": false });
    devtools(window, "Emulation.setDeviceMetricsOverride", &screen).map(drop)
}

/// The answer of WebView2's DevTools to `method`.
#[cfg(windows)]
fn devtools(window: &WebviewWindow, method: &'static str, params: &Value) -> Result<Value, String> {
    let params = params.to_string();
    let (sent, got) = mpsc::channel();
    window
        .with_webview(move |webview| unsafe {
            match webview.controller().CoreWebView2() {
                Ok(core) => crate::export::call(&core, method, &params, move |answer| {
                    drop(sent.send(answer))
                }),
                Err(error) => drop(sent.send(Err(error.message()))),
            }
        })
        .map_err(|e| e.to_string())?;
    let answer = got
        .recv_timeout(Duration::from_secs(20))
        .map_err(|_| "화면 그림을 받지 못했습니다".to_string())??;
    serde_json::from_str(&answer).map_err(|e| e.to_string())
}

/// Closes the hidden window with the app's window, so that the app ends with it.
pub fn close(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(LABEL) {
        let _ = window.destroy();
    }
}

/// Takes away what an app cut off left unpacked, as the app starts.
pub fn tidy(root: &Path) {
    let _ = std::fs::remove_dir_all(root.join(UNPACKED));
}

// ---------- the server of an HTML ----------

/// Gives the files of a lecture to the hidden window until it is dropped.
struct Site {
    port: u16,
    over: Arc<AtomicBool>,
}

impl Site {
    /// `file`, an HTML in the lecture's `folder`, at the top.
    fn open(folder: &Path, file: &Path) -> std::io::Result<Site> {
        let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0))?;
        let port = listener.local_addr()?.port();
        let over = Arc::new(AtomicBool::new(false));
        let (folder, file, ended) = (folder.to_path_buf(), file.to_path_buf(), over.clone());
        std::thread::spawn(move || {
            for stream in listener.incoming().flatten() {
                if ended.load(Ordering::SeqCst) {
                    return;
                }
                let (folder, file) = (folder.clone(), file.clone());
                std::thread::spawn(move || give(&stream, port, &folder, &file));
            }
        });
        Ok(Site { port, over })
    }
}

impl Drop for Site {
    fn drop(&mut self) {
        self.over.store(true, Ordering::SeqCst);
        // wakes the listener, which then lets the port go
        let _ = TcpStream::connect((Ipv4Addr::LOCALHOST, self.port));
    }
}

fn give(mut stream: &TcpStream, port: u16, folder: &Path, file: &Path) {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
    let Some(request) = mcp::read_request(stream) else {
        return;
    };
    // no other name for this computer, by which a web page could read it
    let ours = request.headers.get("host") == Some(&format!("localhost:{port}"));
    let found = (ours && request.method == "GET")
        .then(|| asked(folder, file, &request.path))
        .flatten()
        .and_then(|file| Some((std::fs::read(&file).ok()?, html::kind_of(&file))));
    let (status, kind, bytes) = match found {
        Some((bytes, kind)) => ("200 OK", kind, bytes),
        None => ("404 Not Found", "text/plain", Vec::new()),
    };
    let head = format!(
        "HTTP/1.1 {status}\r\nContent-Type: {kind}\r\nContent-Length: {}\r\nContent-Security-Policy: {}\r\nX-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
        bytes.len(),
        html::CSP
    );
    let _ = stream
        .write_all(head.as_bytes())
        .and_then(|()| stream.write_all(&bytes));
}

/// The file at `url` of the lecture in `folder` whose document `file` is at the
/// top: beside the document, else in the lecture. A deck built for a folder of
/// a web server asks for its files with that folder's name in front, which is
/// let go; and a page of the deck itself is the document again.
fn asked(folder: &Path, file: &Path, url: &str) -> Option<PathBuf> {
    let path = url.split(['?', '#']).next()?;
    let path = percent_encoding::percent_decode_str(path)
        .decode_utf8()
        .ok()?;
    let mut rest = path.trim_start_matches('/');
    let page = !rest.rsplit('/').next()?.contains('.');
    while !rest.is_empty() {
        let name = within(rest.trim_end_matches('/')).ok()?;
        for from in [file.parent()?, folder] {
            let found = from.join(&name).canonicalize().ok();
            if let Some(found) = found.filter(|found| found.starts_with(folder) && found.is_file())
            {
                return Some(found);
            }
        }
        rest = rest.split_once('/').map_or("", |(_, rest)| rest);
    }
    page.then(|| file.to_path_buf())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fills_the_video_with_a_slide_of_nearly_its_shape() {
        let video = (1920, 1080);
        // 980×552, Slidev's own slide, in a window 720 high
        let wide = fit([1278.26, 720.0], video);
        assert!(1278.26 * wide >= 1920.0 && 720.0 * wide < 1083.0);
        assert_eq!(fit([960.0, 720.0], video), 1.5);
        assert_eq!(fit([1280.0, 720.0], (1080, 1920)), 0.84375);
    }

    #[test]
    fn gives_the_files_of_the_lecture_alone() {
        let top = std::env::temp_dir().join(format!("hv-stage-{}", std::process::id()));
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
    fn answers_its_own_name_alone() {
        let folder = std::env::temp_dir().canonicalize().unwrap();
        let file = folder.join(format!("hv-site-{}.html", std::process::id()));
        std::fs::write(&file, "hello").unwrap();
        let site = Site::open(&folder, &file).unwrap();
        let ask = |host: &str| {
            let mut stream = TcpStream::connect((Ipv4Addr::LOCALHOST, site.port)).unwrap();
            write!(stream, "GET / HTTP/1.1\r\nHost: {host}\r\n\r\n").unwrap();
            let mut said = String::new();
            std::io::Read::read_to_string(&mut stream, &mut said).unwrap();
            said
        };
        assert!(ask(&format!("localhost:{}", site.port)).ends_with("\r\n\r\nhello"));
        assert!(ask("evil.example").starts_with("HTTP/1.1 404"));
        std::fs::remove_file(file).unwrap();
    }
}
