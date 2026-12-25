//! A picture of what the window shows (DESIGN 「AI 연결(MCP)」 지금 화면 그림):
//! the web view's own drawing, as a PNG, never the screen. macOS draws the
//! part of the window at `rect` (WKWebView takeSnapshot); Windows the whole
//! web view (WebView2 CapturePreview), which has no part of its own.

use std::sync::mpsc;
use std::time::Duration;

use tauri::WebviewWindow;

/// How long the web view may take to draw the picture.
const WAIT: Duration = Duration::from_secs(10);

/// The PNG of the window's web view at `rect` (CSS pixels: left, top, width,
/// height), of `scale` pixels to a CSS pixel: more for the text read in it (ocr.rs).
#[cfg(target_os = "macos")]
pub fn png(window: &WebviewWindow, rect: [f64; 4], scale: f64) -> Result<Vec<u8>, String> {
    use block2::RcBlock;
    use objc2::rc::Retained;
    use objc2::MainThreadMarker;
    use objc2_app_kit::{NSBitmapImageFileType, NSBitmapImageRep, NSImage};
    use objc2_core_foundation::{CGPoint, CGRect, CGSize};
    use objc2_foundation::{NSData, NSDictionary, NSError, NSNumber};
    use objc2_web_kit::{WKSnapshotConfiguration, WKWebView};

    let (sent, got) = mpsc::channel();
    window
        .with_webview(move |webview| unsafe {
            let view = &*(webview.inner() as *const WKWebView);
            let config = WKSnapshotConfiguration::new(MainThreadMarker::new_unchecked());
            let [x, y, width, height] = rect;
            config.setRect(CGRect::new(CGPoint::new(x, y), CGSize::new(width, height)));
            // in CSS pixels times `scale`, not the screen's: a smaller picture
            config.setSnapshotWidth(Some(&NSNumber::new_f64(width * scale)));
            let done = RcBlock::new(move |image: *mut NSImage, _: *mut NSError| {
                let png = image
                    .as_ref()
                    .and_then(|image: &NSImage| -> Option<Retained<NSData>> {
                        let tiff = image.TIFFRepresentation()?;
                        let rep = NSBitmapImageRep::imageRepWithData(&tiff)?;
                        rep.representationUsingType_properties(
                            NSBitmapImageFileType::PNG,
                            &NSDictionary::new(),
                        )
                    });
                let _ = sent.send(png.map(|data| data.to_vec()));
            });
            view.takeSnapshotWithConfiguration_completionHandler(Some(&config), &done);
        })
        .map_err(|e| e.to_string())?;
    got.recv_timeout(WAIT)
        .map_err(|_| "화면 그림을 받지 못했습니다".to_string())?
        .ok_or_else(|| "화면 그림을 만들지 못했습니다".into())
}

/// The PNG of the window's whole web view, in the screen's pixels: WebView2
/// draws no part of it alone, nor at another size.
#[cfg(windows)]
pub fn png(window: &WebviewWindow, _rect: [f64; 4], _scale: f64) -> Result<Vec<u8>, String> {
    use webview2_com::CapturePreviewCompletedHandler;
    use webview2_com::Microsoft::Web::WebView2::Win32::COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG;
    use windows::Win32::System::Com::STREAM_SEEK_SET;
    use windows::Win32::UI::Shell::SHCreateMemStream;

    let (sent, got) = mpsc::channel();
    window
        .with_webview(move |webview| unsafe {
            let drawn = (|| {
                let core = webview.controller().CoreWebView2().ok()?;
                let stream = SHCreateMemStream(None)?;
                let into = stream.clone();
                let sent = sent.clone();
                let done = CapturePreviewCompletedHandler::create(Box::new(move |result| {
                    let mut png = Vec::new();
                    if result.is_ok() && into.Seek(0, STREAM_SEEK_SET, None).is_ok() {
                        let mut buffer = [0u8; 65536];
                        loop {
                            let mut read = 0u32;
                            let _ = into.Read(
                                buffer.as_mut_ptr().cast(),
                                buffer.len() as u32,
                                Some(&mut read),
                            );
                            if read == 0 {
                                break;
                            }
                            png.extend_from_slice(&buffer[..read as usize]);
                        }
                    }
                    let _ = sent.send((!png.is_empty()).then_some(png));
                    Ok(())
                }));
                core.CapturePreview(
                    COREWEBVIEW2_CAPTURE_PREVIEW_IMAGE_FORMAT_PNG,
                    &stream,
                    &done,
                )
                .ok()
            })();
            if drawn.is_none() {
                let _ = sent.send(None);
            }
        })
        .map_err(|e| e.to_string())?;
    got.recv_timeout(WAIT)
        .map_err(|_| "화면 그림을 받지 못했습니다".to_string())?
        .ok_or_else(|| "화면 그림을 만들지 못했습니다".into())
}

#[cfg(not(any(target_os = "macos", windows)))]
pub fn png(_window: &WebviewWindow, _rect: [f64; 4], _scale: f64) -> Result<Vec<u8>, String> {
    Err("이 운영체제에서는 화면 그림을 만들지 않습니다".into())
}

/// `data` in base64, as MCP carries a picture.
pub fn base64(data: &[u8]) -> String {
    const ABC: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(data.len().div_ceil(3) * 4);
    for chunk in data.chunks(3) {
        let n = chunk
            .iter()
            .enumerate()
            .fold(0u32, |n, (i, &b)| n | (b as u32) << (16 - 8 * i));
        for i in 0..4 {
            out.push(if i <= chunk.len() {
                ABC[(n >> (18 - 6 * i) & 63) as usize] as char
            } else {
                '='
            });
        }
    }
    out
}

#[cfg(test)]
mod tests {
    #[test]
    fn base64_as_the_standard() {
        assert_eq!(super::base64(b""), "");
        assert_eq!(super::base64(b"f"), "Zg==");
        assert_eq!(super::base64(b"fo"), "Zm8=");
        assert_eq!(super::base64(b"foo"), "Zm9v");
        assert_eq!(super::base64(b"foobar"), "Zm9vYmFy");
    }
}
