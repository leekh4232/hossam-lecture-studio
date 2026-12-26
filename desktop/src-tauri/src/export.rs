//! 「PDF로 내보내기」 of an md, a notebook or a Slidev deck with its lines
//! (DESIGN 「판서 포함 PDF 내보내기」). A hidden window of its own opens the
//! page that lays the document out: the md viewer's (src/md/export.ts) or
//! Slidev's own export page of the deck's server, which export-slidev.js
//! readies. The page is handed its job by a script, and says where its pages
//! are by moving to an address of its own origin (`SIGNAL`), which this stops
//! and reads: the Slidev page has nothing of the app. Then the system's web
//! view prints it, and the file goes where the tab asked.
//!
//! macOS: WKWebView `createPDF` draws each page's part of the page as a PDF
//! page of its size in points, and PDFKit puts them in one file. A print
//! operation (NSPrintOperation) would paginate by itself, but it needs a
//! window on screen and a delegate to tell it is done, and gives blank pages
//! from a web view out of sight. Windows: WebView2's DevTools `Page.printToPDF`,
//! with the screen's CSS for an md (`Emulation.setEmulatedMedia`), which gives
//! the PDF's bytes back.

use std::io::Write;
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc;
use std::time::Duration;

use serde::Deserialize;
use tauri::webview::PageLoadEvent;
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

use crate::files::{self, Picked};
use crate::store::Store;

/// The label of the hidden window, which the window's events leave alone (lib.rs).
pub const LABEL: &str = "export";
/// The address a page moves to to say how its layout went.
const SIGNAL: &str = "/__hv-export";
/// How long a page may take to lay out, and the web view to print it.
const WAIT: Duration = Duration::from_secs(120);
/// What readies Slidev's export page.
const SLIDEV: &str = include_str!("export-slidev.js");

/// Whether a PDF is being made: one at a time, as there is one hidden window.
static BUSY: AtomicBool = AtomicBool::new(false);

/// What a page says of its layout: an error, or where its pages are, as
/// rectangles of the page (macOS), or as the paper in inches, the scale to
/// print the page at, and whether it prints as on screen (Windows); no
/// paper is the page's own CSS page size.
#[derive(Deserialize, Default)]
#[serde(default)]
struct Layout {
    error: Option<String>,
    rects: Vec<[f64; 4]>,
    paper: Option<[f64; 2]>,
    scale: Option<f64>,
    screen: bool,
}

/// Where the PDF goes: the downloads folder under a name, or a file picked.
#[derive(Deserialize)]
#[serde(untagged)]
pub enum To {
    Downloads { downloads: String },
    Path { path: PathBuf },
}

/// Whether a PDF is being made.
pub fn busy() -> bool {
    BUSY.load(Ordering::SeqCst)
}

/// Gives up the PDF being made, with the app's window that asked for it.
pub fn close(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(LABEL) {
        let _ = window.destroy();
    }
}

/// Lays `page` out in a hidden window `width` × `height` (CSS pixels) with
/// `job`, prints it as a PDF and writes it `to`; the name of the file written.
/// `page` is the app's (an md) or a Slidev server's address.
#[tauri::command]
pub async fn export_pdf(
    app: AppHandle,
    page: String,
    width: f64,
    height: f64,
    job: serde_json::Value,
    to: To,
) -> Result<String, String> {
    if BUSY.swap(true, Ordering::SeqCst) {
        return Err("다른 PDF를 내보내는 중입니다".into());
    }
    let done =
        tauri::async_runtime::spawn_blocking(move || run(&app, &page, (width, height), &job, &to))
            .await
            .map_err(|e| e.to_string())
            .and_then(|done| done);
    BUSY.store(false, Ordering::SeqCst);
    done
}

fn run(
    app: &AppHandle,
    page: &str,
    (width, height): (f64, f64),
    job: &serde_json::Value,
    to: &To,
) -> Result<String, String> {
    let slidev = page.starts_with("http://localhost:");
    let url = if slidev {
        WebviewUrl::External(page.parse().map_err(|e| format!("{e}"))?)
    } else {
        WebviewUrl::App(page.into())
    };
    let script = format!(
        "window.__hvExport={job};{}",
        if slidev { SLIDEV } else { "" }
    );
    let (sent, got) = mpsc::channel::<Layout>();
    let window = WebviewWindowBuilder::new(app, LABEL, url)
        .title("PDF로 내보내기")
        .inner_size(width.max(320.0), height.max(240.0))
        .visible(false)
        .focused(false)
        .skip_taskbar(true)
        .on_navigation(move |url| {
            if url.path() != SIGNAL {
                return true;
            }
            let said = url
                .query_pairs()
                .find(|(key, _)| key == "d")
                .map(|(_, value)| value.into_owned())
                .unwrap_or_default();
            let layout = serde_json::from_str(&said).unwrap_or_else(|e| Layout {
                error: Some(format!("쪽 배치를 읽지 못했습니다: {e}")),
                ..Default::default()
            });
            let _ = sent.send(layout);
            false
        })
        .on_page_load(move |window, payload| {
            if payload.event() == PageLoadEvent::Finished && payload.url().path() != SIGNAL {
                if let Err(error) = window.eval(&script) {
                    eprintln!("cannot hand the export page its job: {error}");
                }
            }
        });
    #[cfg(windows)]
    let window = crate::docs::windows_webview(window);
    let window = window.build().map_err(|e| e.to_string())?;
    let done = got
        .recv_timeout(WAIT)
        .map_err(|_| "내보낼 쪽을 제때 준비하지 못했습니다".to_string())
        .and_then(|layout| match layout.error {
            Some(error) => Err(error),
            None => pdf(&window, &layout),
        })
        .and_then(|bytes| save(app, to, &bytes));
    let _ = window.destroy();
    done
}

/// Writes `bytes` where `to` says; the name of the file.
fn save(app: &AppHandle, to: &To, bytes: &[u8]) -> Result<String, String> {
    match to {
        To::Downloads { downloads } => files::download(app, downloads, bytes),
        To::Path { path } => {
            app.state::<Picked>().check(&app.state::<Store>(), path)?;
            files::replace(path, |out| out.write_all(bytes)).map_err(|e| e.to_string())?;
            Ok(path
                .file_name()
                .unwrap_or_default()
                .to_string_lossy()
                .into_owned())
        }
    }
}

/// The PDF of the window's page: a page of each rectangle of the page, in
/// points as CSS pixels, made one file.
#[cfg(target_os = "macos")]
fn pdf(window: &WebviewWindow, layout: &Layout) -> Result<Vec<u8>, String> {
    use block2::RcBlock;
    use objc2::MainThreadMarker;
    use objc2_core_foundation::{CGPoint, CGRect, CGSize};
    use objc2_foundation::{NSData, NSError};
    use objc2_web_kit::{WKPDFConfiguration, WKWebView};

    let count = layout.rects.len();
    if count == 0 {
        return Err("내보낼 쪽이 없습니다".into());
    }
    let rects = layout.rects.clone();
    let (sent, got) = mpsc::channel();
    window
        .with_webview(move |webview| unsafe {
            let view = &*(webview.inner() as *const WKWebView);
            for (i, [x, y, width, height]) in rects.into_iter().enumerate() {
                let config = WKPDFConfiguration::new(MainThreadMarker::new_unchecked());
                config.setRect(CGRect::new(CGPoint::new(x, y), CGSize::new(width, height)));
                let sent = sent.clone();
                let done = RcBlock::new(move |data: *mut NSData, _: *mut NSError| {
                    let _ = sent.send((i, data.as_ref().map(|data: &NSData| data.to_vec())));
                });
                view.createPDFWithConfiguration_completionHandler(Some(&config), &done);
            }
        })
        .map_err(|e| e.to_string())?;
    let mut parts = vec![Vec::new(); count];
    for _ in 0..count {
        let (i, data) = got
            .recv_timeout(WAIT)
            .map_err(|_| "웹 화면이 PDF를 만들지 않았습니다".to_string())?;
        parts[i] = data.ok_or_else(|| format!("{}쪽 PDF를 만들지 못했습니다", i + 1))?;
    }
    join(&parts)
}

/// One PDF of the first pages of `parts`, in order (PDFKit).
#[cfg(target_os = "macos")]
fn join(parts: &[Vec<u8>]) -> Result<Vec<u8>, String> {
    use objc2::AnyThread;
    use objc2_foundation::NSData;
    use objc2_pdf_kit::PDFDocument;

    unsafe {
        let out = PDFDocument::new();
        // each part kept until the file is written, as its page is only lent
        let mut kept = Vec::with_capacity(parts.len());
        for part in parts {
            let doc = PDFDocument::initWithData(PDFDocument::alloc(), &NSData::with_bytes(part))
                .ok_or("쪽 PDF를 읽지 못했습니다")?;
            let page = doc.pageAtIndex(0).ok_or("빈 쪽 PDF입니다")?;
            out.insertPage_atIndex(&page, out.pageCount());
            kept.push(doc);
        }
        out.dataRepresentation()
            .map(|data| data.to_vec())
            .ok_or_else(|| "PDF를 만들지 못했습니다".into())
    }
}

/// Calls DevTools `method`; `then` gets its answer, or what went wrong.
#[cfg(windows)]
pub unsafe fn call(
    core: &webview2_com::Microsoft::Web::WebView2::Win32::ICoreWebView2,
    method: &str,
    params: &str,
    then: impl FnOnce(Result<String, String>) + 'static,
) {
    use webview2_com::CallDevToolsProtocolMethodCompletedHandler;
    use windows::core::HSTRING;

    let handler = CallDevToolsProtocolMethodCompletedHandler::create(Box::new(
        move |result: windows::core::Result<()>, json: String| {
            then(result.map(|()| json).map_err(|e| e.message()));
            Ok(())
        },
    ));
    if let Err(error) =
        core.CallDevToolsProtocolMethod(&HSTRING::from(method), &HSTRING::from(params), &handler)
    {
        eprintln!("cannot call {method}: {error}");
    }
}

/// The PDF of the window's page, printed by WebView2 with DevTools.
#[cfg(windows)]
fn pdf(window: &WebviewWindow, layout: &Layout) -> Result<Vec<u8>, String> {
    let mut options = serde_json::json!({
        "printBackground": true,
        "displayHeaderFooter": false,
        "marginTop": 0, "marginBottom": 0, "marginLeft": 0, "marginRight": 0,
        "scale": layout.scale.unwrap_or(1.0).clamp(0.1, 2.0),
        "preferCSSPageSize": layout.paper.is_none(),
    });
    if let Some([width, height]) = layout.paper {
        options["paperWidth"] = width.into();
        options["paperHeight"] = height.into();
    }
    let options = options.to_string();
    let screen = layout.screen;
    let (sent, got) = mpsc::channel::<Result<String, String>>();

    window
        .with_webview(move |webview| unsafe {
            let core = match webview.controller().CoreWebView2() {
                Ok(core) => core,
                Err(error) => return drop(sent.send(Err(error.message()))),
            };
            let print = {
                let core = core.clone();
                move || {
                    call(&core, "Page.printToPDF", &options, move |answer| {
                        drop(sent.send(answer))
                    })
                }
            };
            if screen {
                call(
                    &core,
                    "Emulation.setEmulatedMedia",
                    r#"{"media":"screen"}"#,
                    move |_| print(),
                );
            } else {
                print();
            }
        })
        .map_err(|e| e.to_string())?;
    let json = got
        .recv_timeout(WAIT)
        .map_err(|_| "웹 화면이 PDF를 만들지 않았습니다".to_string())??;
    let answer: serde_json::Value = serde_json::from_str(&json).map_err(|e| e.to_string())?;
    answer["data"]
        .as_str()
        .and_then(unbase64)
        .ok_or_else(|| "웹 화면이 PDF를 돌려주지 않았습니다".into())
}

#[cfg(not(any(target_os = "macos", windows)))]
fn pdf(_window: &WebviewWindow, _layout: &Layout) -> Result<Vec<u8>, String> {
    Err("이 운영체제에서는 PDF로 내보내지 않습니다".into())
}

/// The bytes of base64 `text`, as DevTools carries a PDF; none for what is not base64.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn unbase64(text: &str) -> Option<Vec<u8>> {
    let value = |c: u8| -> Option<u32> {
        Some(match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a' + 26,
            b'0'..=b'9' => c - b'0' + 52,
            b'+' => 62,
            b'/' => 63,
            _ => return None,
        } as u32)
    };
    let text = text.trim_end_matches('=').as_bytes();
    let mut out = Vec::with_capacity(text.len() * 3 / 4);
    for chunk in text.chunks(4) {
        if chunk.len() == 1 {
            return None;
        }
        let n = chunk
            .iter()
            .enumerate()
            .try_fold(0u32, |n, (i, &c)| Some(n | value(c)? << (18 - 6 * i)))?;
        out.extend_from_slice(&n.to_be_bytes()[1..chunk.len()]);
    }
    Some(out)
}

#[cfg(test)]
mod tests {
    use super::unbase64;

    #[test]
    fn unbase64_as_the_standard() {
        assert_eq!(unbase64(""), Some(vec![]));
        assert_eq!(unbase64("Zg==").as_deref(), Some(&b"f"[..]));
        assert_eq!(unbase64("Zm8=").as_deref(), Some(&b"fo"[..]));
        assert_eq!(unbase64("Zm9v").as_deref(), Some(&b"foo"[..]));
        assert_eq!(unbase64("Zm9vYmFy").as_deref(), Some(&b"foobar"[..]));
        assert_eq!(unbase64("Zm9v!"), None);
    }

    #[test]
    fn unbase64_undoes_the_snapshot_base64() {
        let bytes: Vec<u8> = (0..=255).collect();
        assert_eq!(unbase64(&crate::snapshot::base64(&bytes)), Some(bytes));
    }
}
