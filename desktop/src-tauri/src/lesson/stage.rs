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
//! Slidev server of its own (slidev.rs), which runs what is in the lecture:
//! only once the user let it (`may_run`).
//!
//! A lecture may come from anyone, so the window is kept from the web
//! (docs/LESSON.md 「인터넷과 코드」): the pages by their policy (html.rs), what
//! no policy covers by the web view's own switches (`fence`), and going to
//! another page, opening a window and saving a file by the window's handlers.

use std::io::Write;
use std::net::{Ipv4Addr, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::time::{Duration, Instant};

use serde::Deserialize;
use serde_json::Value;
use tauri::ipc::Response;
use tauri::webview::NewWindowResponse;
use tauri::{AppHandle, Manager, State, Url, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

use super::{file_beside, is_packed, unpack, LESSON};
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

/// WebView2 for the lecture at `url`, without the web: all but where its pages
/// come from goes by a proxy that is not there, and WebRTC only by it. That is
/// `localhost` for a page of a server, and the app's own two hosts for a md,
/// which nothing else keeps from the servers of this computer. The arguments
/// are those of all windows of a folder, so each has its own. The first
/// argument is that of the app's other windows (wry).
#[cfg(windows)]
fn without_web(url: &Url) -> (&'static str, String) {
    let (folder, pages) = if url.host_str() == Some("localhost") {
        ("lesson-web", "localhost;*.localhost")
    } else {
        ("lesson-web-md", "tauri.localhost:80;ipc.localhost:80")
    };
    (folder, format!("--disable-features=msWebOOUI,msPdfOOUI,msSmartScreenProtection --proxy-server=http://127.0.0.1:9 --proxy-bypass-list=<-loopback>;{pages} --webrtc-ip-handling-policy=disable_non_proxied_udp"))
}

/// The folders whose lectures the user let run their code, until the app ends.
static ALLOWED: Mutex<Vec<PathBuf>> = Mutex::new(Vec::new());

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
/// a Markdown is a Slidev deck, and `allowed` whether the user just let it run.
#[tauri::command]
#[allow(clippy::too_many_arguments)]
pub async fn lesson_stage(
    app: AppHandle,
    picked: State<'_, Picked>,
    store: State<'_, Store>,
    path: PathBuf,
    document: String,
    slidev: bool,
    allowed: bool,
    width: u32,
    height: u32,
    views: Vec<Value>,
) -> Result<Response, String> {
    picked.check(&store, &path)?;
    let runs = may_run(&path, allowed);
    tauri::async_runtime::spawn_blocking(move || {
        let _awake = Awake::keep(&app);
        let _one = ONE.lock().unwrap_or_else(|gone| gone.into_inner());
        let unpacked = app.state::<Store>().root().join(UNPACKED);
        let done = file_of(&path, &document, &unpacked).and_then(|(folder, file)| {
            draw(&app, &folder, &file, slidev, runs, (width, height), &views)
        });
        slidev::stop(&app, LABEL);
        let _ = std::fs::remove_dir_all(&unpacked);
        done.map(Response::new)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// Whether Node may run the Slidev deck of the lecture at `path`, and with it
/// whatever its folder has: its Vite config, setup, components, node_modules.
/// The user's leave holds for that folder; a .lecture is asked of every time.
fn may_run(path: &Path, allowed: bool) -> bool {
    let folder = path.parent().and_then(|folder| folder.canonicalize().ok());
    let Some(folder) = folder.filter(|_| !is_packed(path)) else {
        return allowed;
    };
    let mut all = ALLOWED.lock().unwrap();
    if allowed && !all.contains(&folder) {
        all.push(folder.clone());
    }
    all.contains(&folder)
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
    runs: bool,
    (width, height): (u32, u32),
    views: &[Value],
) -> Result<Vec<u8>, String> {
    // gives the files as long as the window is there
    let mut _site = None;
    let url = if html::kind_of(file) == "text/html" {
        let site = Site::open(folder, file).map_err(|e| e.to_string())?;
        let url = format!("http://localhost:{}/", site.port);
        _site = Some(site);
        url
    } else {
        // the lecture was picked, and its document with it
        app.state::<Picked>().allow(file);
        if slidev {
            if !runs {
                return Err(slidev::ASKS.into());
            }
            slidev::start(app, file, LABEL.into(), true).map_err(|error| {
                match error.strip_prefix("missing:") {
                    Some(what) => format!("Slidev md 강의에는{what}가 필요합니다. 덱(md)을 이 앱에서 한 번 열어 설치하거나, 빌드한 html을 쓰세요"),
                    None => error,
                }
            })?
        } else {
            md_page(app, file)?
        }
    };
    let url: Url = url.parse().map_err(|e| format!("{e}"))?;
    let own = origin_of(&url);
    // nothing of the lecture before the fence is there
    let blank = WebviewUrl::External("about:blank".parse().expect("a URL"));
    let scale = LONG / f64::from(width.max(height));
    let size = [f64::from(width) * scale, f64::from(height) * scale];
    let window = WebviewWindowBuilder::new(app, LABEL, blank)
        .title("강의 화면")
        .inner_size(size[0], size[1])
        .decorations(false)
        .resizable(false)
        .focused(false)
        .skip_taskbar(true)
        .incognito(true)
        .on_navigation(move |to| matches!(to.scheme(), "about" | "blob") || origin_of(to) == own)
        .on_new_window(|_, _| NewWindowResponse::Deny)
        .on_download(|_, _| false)
        .initialization_script_for_all_frames(include_str!("bare.js"))
        .initialization_script(SCRIPT);
    #[cfg(windows)]
    let window = {
        let (web, args) = without_web(&url);
        window
            .data_directory(app.state::<Store>().root().join(web))
            .additional_browser_args(&args)
    };
    // WebView2 draws no page of a hidden window: there it is out of the screen instead
    let window = if cfg!(windows) {
        window.position(-20_000.0, -20_000.0)
    } else {
        window.visible(false)
    };
    let window = window.build().map_err(|e| e.to_string())?;
    let done = fence(&window)
        .and_then(|()| window.navigate(url).map_err(|e| e.to_string()))
        .and_then(|()| pictures(&window, size, (width, height), views));
    let _ = window.destroy();
    // its name is free again once it is gone
    let gone = Instant::now();
    while app.get_webview_window(LABEL).is_some() && gone.elapsed() < Duration::from_secs(5) {
        std::thread::sleep(LOOK);
    }
    done
}

/// The scheme, the host and the port of `url`.
fn origin_of(url: &Url) -> (String, Option<String>, Option<u16>) {
    let host = url.host_str().map(str::to_string);
    (url.scheme().into(), host, url.port_or_known_default())
}

/// Turns off in the window's web view what reaches the web past a page's
/// policy: WebRTC, connecting ahead, service workers, the microphone. WebKit
/// has them as switches of its own, not in its public API; one that lacks a
/// switch is not used. WebView2 has its arguments (`without_web`).
#[cfg(target_os = "macos")]
fn fence(window: &WebviewWindow) -> Result<(), String> {
    use objc2::rc::Retained;
    use objc2::runtime::{AnyClass, AnyObject, Bool};
    use objc2::{msg_send, sel};
    use objc2_foundation::{NSArray, NSString};

    const OFF: [&str; 4] = [
        "PeerConnectionEnabled",
        "LinkPreconnect",
        "ServiceWorkersEnabled",
        // no question about the microphone from a window out of sight
        "MediaDevicesEnabled",
    ];
    let (sent, got) = mpsc::channel();
    window
        .with_webview(move |webview| unsafe {
            let view = &*(webview.inner() as *const AnyObject);
            let config: Retained<AnyObject> = msg_send![view, configuration];
            let settings: Retained<AnyObject> = msg_send![&config, preferences];
            let class: &AnyClass = settings.class();
            let has = |what| -> bool { msg_send![&settings, respondsToSelector: what] };
            let listed: Bool = msg_send![class, respondsToSelector: sel!(_features)];
            let mut off = 0;
            if listed.as_bool() && has(sel!(_setEnabled:forFeature:)) {
                let all: Retained<NSArray<AnyObject>> = msg_send![class, _features];
                for feature in &all {
                    let key: Retained<NSString> = msg_send![&feature, key];
                    if OFF.contains(&key.to_string().as_str()) {
                        let _: () = msg_send![&settings, _setEnabled: false, forFeature: &*feature];
                        off += 1;
                    }
                }
            }
            if has(sel!(_setDNSPrefetchingEnabled:)) {
                let _: () = msg_send![&settings, _setDNSPrefetchingEnabled: false];
            }
            let _ = sent.send(off == OFF.len());
        })
        .map_err(|e| e.to_string())?;
    match got.recv_timeout(Duration::from_secs(20)) {
        Ok(true) => Ok(()),
        _ => Err("이 macOS의 웹 보기로는 강의의 인터넷 연결을 막을 수 없어 열지 않습니다. macOS를 업데이트하거나 PDF 강의를 쓰세요".into()),
    }
}

#[cfg(windows)]
fn fence(_: &WebviewWindow) -> Result<(), String> {
    Ok(())
}

/// The address of the md page with the document at `file` (src/md/lesson.ts).
fn md_page(app: &AppHandle, file: &Path) -> Result<String, String> {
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
    let main = app.get_webview_window(docs::MAIN).ok_or("창이 없습니다")?;
    let app_page = main.url().map_err(|e| e.to_string())?;
    let page = format!(
        "/md/lesson.html?file={}&path={}",
        encoded(url.as_str()),
        encoded(&path)
    );
    app_page
        .join(&page)
        .map(String::from)
        .map_err(|e| e.to_string())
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
    // what a page leaves behind to answer for it later
    let worker = request.headers.contains_key("service-worker");
    let found = (ours && !worker && request.method == "GET")
        .then(|| html::asked(folder, file, &request.path))
        .flatten()
        .and_then(|file| Some((std::fs::read(&file).ok()?, html::kind_of(&file))));
    let (status, kind, bytes) = match found {
        Some((bytes, kind)) => ("200 OK", kind, bytes),
        None => ("404 Not Found", "text/plain", Vec::new()),
    };
    let head = format!(
        "HTTP/1.1 {status}\r\nContent-Type: {kind}\r\nContent-Length: {}\r\nContent-Security-Policy: {}\r\nConnection-Allowlist: (response-origin);webrtc=block\r\nX-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n",
        bytes.len(),
        html::csp_offline()
    );
    let _ = stream
        .write_all(head.as_bytes())
        .and_then(|()| stream.write_all(&bytes));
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
    fn runs_a_deck_only_where_the_user_let_it() {
        let top = std::env::temp_dir().join(format!("hv-runs-{}", std::process::id()));
        let lesson = |name: &str| {
            let folder = top.join(name);
            std::fs::create_dir_all(&folder).unwrap();
            folder.join(LESSON)
        };
        let (one, other) = (lesson("one"), lesson("other"));
        let packed = top.join("one").join("a.lecture");
        assert!(!may_run(&one, false));
        assert!(may_run(&one, true) && may_run(&one, false));
        assert!(!may_run(&other, false));
        // one packed is asked of every time, in a folder let too
        assert!(may_run(&packed, true) && !may_run(&packed, false));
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
        let own = format!("localhost:{}", site.port);
        let page = ask(&own);
        assert!(page.ends_with("\r\n\r\nhello") && !page.contains("https:"));
        let worker = format!("{own}\r\nService-Worker: script");
        assert!(ask(&worker).starts_with("HTTP/1.1 404"));
        assert!(ask("evil.example").starts_with("HTTP/1.1 404"));
        std::fs::remove_file(file).unwrap();
    }
}
