//! The small window of a recording (src/shell/rec-info.ts): the time
//! recorded, how loud the microphone and the system's sound come in, and
//! the buttons to pause, go on and end. It stays over the other windows from
//! the start of the capture to its end, where it was last moved to, or at the
//! top right of the screen of the app's window, and is left out of what is
//! recorded. Minimized, it is in the taskbar or the Dock.

use tauri::{
    AppHandle, Manager, PhysicalPosition, WebviewUrl, WebviewWindow, WebviewWindowBuilder,
    WindowEvent,
};

use super::Recorder;
use crate::store::Store;

pub const LABEL: &str = "rec-info";
/// Its size, and its distance from the right and the top of the screen, in points.
const SIZE: (f64, f64) = (264.0, 132.0);
const RIGHT: f64 = 16.0;
const TOP: f64 = 48.0;
/// The app's setting that keeps where it was last, `[x, y]` in the units of `unit`.
const KEPT: &str = "recordInfoAt";

/// What a physical length on a screen of `scale` is divided by for the units
/// that all screens share: points on macOS, physical pixels on Windows.
fn unit(scale: f64) -> f64 {
    if cfg!(target_os = "macos") {
        scale
    } else {
        1.0
    }
}

/// Opens the window on the screen of `window`; the recording goes on
/// without it when it cannot be made.
pub fn open(app: &AppHandle, window: &WebviewWindow) {
    close(app);
    let mut builder =
        WebviewWindowBuilder::new(app, LABEL, WebviewUrl::App("rec-info.html".into()))
            .title("녹화")
            .inner_size(SIZE.0, SIZE.1)
            .resizable(false)
            .maximizable(false)
            .decorations(false)
            .always_on_top(true)
            .focused(false);
    let kept = kept_place(app, window);
    if let Some((at, scale)) = kept {
        builder = builder.position(at.x / scale, at.y / scale);
    } else if let Ok(Some(monitor)) = window.current_monitor() {
        let scale = monitor.scale_factor();
        let (at, size) = (
            monitor.position().to_logical::<f64>(scale),
            monitor.size().to_logical::<f64>(scale),
        );
        builder = builder.position(at.x + size.width - SIZE.0 - RIGHT, at.y + TOP);
    }
    #[cfg(windows)]
    let builder = crate::docs::windows_webview(builder);
    match builder.build() {
        Ok(info) => {
            exclude_from_capture(&info);
            // the physical place once more, as for the app's window (docs.rs `new_window`)
            #[cfg(windows)]
            if let Some((at, _)) = kept {
                let _ = info.set_position(at);
            }
            follow_moves(&info);
        }
        Err(e) => eprintln!("cannot open the window of the recording: {e}"),
    }
}

/// Where the window was last, in physical pixels, and the scale of the screen
/// it is on: within that screen, or within the screen of the app's window when
/// it is on none now (a screen taken away).
fn kept_place(app: &AppHandle, window: &WebviewWindow) -> Option<(PhysicalPosition<f64>, f64)> {
    let kept: (f64, f64) = serde_json::from_value(app.state::<Store>().app(KEPT)?).ok()?;
    // the window's left, top, width and height on a screen of `scale`
    let on = |scale: f64| {
        let unit = unit(scale);
        (kept.0 * unit, kept.1 * unit, SIZE.0 * scale, SIZE.1 * scale)
    };
    let holding = app.available_monitors().ok()?.into_iter().find(|screen| {
        let (x, y, w, h) = on(screen.scale_factor());
        let at = screen.position().cast::<f64>();
        let size = screen.size().cast::<f64>();
        (at.x..at.x + size.width).contains(&(x + w / 2.0))
            && (at.y..at.y + size.height).contains(&(y + h / 2.0))
    });
    let (at, size, scale) = match holding {
        Some(screen) => (*screen.position(), *screen.size(), screen.scale_factor()),
        None => {
            let screen = window.current_monitor().ok()??;
            let work = screen.work_area();
            (work.position, work.size, screen.scale_factor())
        }
    };
    let (at, size) = (at.cast::<f64>(), size.cast::<f64>());
    let (x, y, w, h) = on(scale);
    let place = PhysicalPosition::new(
        x.min(at.x + size.width - w).max(at.x),
        y.min(at.y + size.height - h).max(at.y),
    );
    Some((place, scale))
}

/// Notes where the window is as it is moved, for `close` to keep. Minimized,
/// Windows has it far off the screens, which is not a place to keep.
fn follow_moves(info: &WebviewWindow) {
    let window = info.clone();
    info.on_window_event(move |event| {
        let WindowEvent::Moved(at) = event else {
            return;
        };
        if window.is_minimized().unwrap_or(true) {
            return;
        }
        let Ok(scale) = window.scale_factor() else {
            return;
        };
        // into the units kept
        let at = at.to_logical::<f64>(unit(scale));
        *window.state::<Recorder>().info_at.lock().unwrap() = Some((at.x, at.y));
    });
}

/// Closes the window, if it is open, and keeps where it was moved to for the
/// next recording, also of the next run.
pub fn close(app: &AppHandle) {
    let moved = app.state::<Recorder>().info_at.lock().unwrap().take();
    // gone at once, before the file is written
    if let Some(info) = app.get_webview_window(LABEL) {
        let _ = info.destroy();
    }
    if let Some(at) = moved {
        if let Err(e) = app.state::<Store>().put_app(KEPT, serde_json::json!(at)) {
            eprintln!("cannot keep the place of the window of the recording: {e}");
        }
    }
}

/// Leaves `window` out of what the screen's capture sees: on Windows
/// SetWindowDisplayAffinity(WDA_EXCLUDEFROMCAPTURE), Windows 10 2004 and
/// later; on macOS the window's sharingType none, which ScreenCaptureKit
/// heeds up to macOS 14, so the recording and the broadcast also leave the
/// window out by its number (Recorder.swift `HiddenWindows`).
pub fn exclude_from_capture(window: &WebviewWindow) {
    #[cfg(target_os = "macos")]
    if let Ok(number) = crate::capture::mac::window_number(window) {
        super::mac::hide(number, true);
        window.on_window_event(move |event| {
            if matches!(event, WindowEvent::Destroyed) {
                super::mac::hide(number, false);
            }
        });
    }
    if let Err(e) = window.set_content_protected(true) {
        eprintln!("cannot leave {} out of the capture: {e}", window.label());
    }
}
