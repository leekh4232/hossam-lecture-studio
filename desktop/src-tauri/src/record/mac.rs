//! The recording of macOS: the capture and the file are swift/Recorder.swift
//! (ScreenCaptureKit, AVCaptureSession, AVAssetWriter), built into the app by
//! build.rs; the sound it hears comes here to be mixed and goes back.

use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::Arc;

use tauri::{AppHandle, Manager, WebviewWindow};

use crate::capture::mac::window_number;

use super::{Capture, Config, Heard, Probe, Shared, Source, Unheard};

type Audio = extern "C" fn(*mut c_void, i32, *const f32, i32, i32, i32, i64);
type Event = extern "C" fn(*mut c_void, *const c_char);

extern "C" {
    fn hv_rec_free(text: *mut c_char);
    fn hv_rec_probe() -> *mut c_char;
    fn hv_rec_request_screen() -> bool;
    fn hv_rec_request_mic() -> bool;
    fn hv_rec_source(window: u32, scope: *const c_char) -> *mut c_char;
    fn hv_rec_start(
        config: *const c_char,
        context: *mut c_void,
        audio: Audio,
        event: Event,
    ) -> *mut c_char;
    fn hv_rec_go();
    fn hv_rec_pause();
    fn hv_rec_resume();
    fn hv_rec_write(samples: *const f32, frames: i32, pos: i64);
    fn hv_hide_window(window: u32, hidden: bool);
    fn hv_rec_stop() -> *mut c_char;
    fn hv_rec_meter_start(
        source: i32,
        id: *const c_char,
        context: *mut c_void,
        audio: Audio,
        meter: *mut *mut c_void,
    ) -> *mut c_char;
    fn hv_rec_meter_stop(meter: *mut c_void);
}

/// What the sources of the Swift side are (Recorder.swift MIC … NO_MIC).
const MIC: i32 = 0;
const SYSTEM: i32 = 1;
const FLUSH: i32 = 2;
const TICK: i32 = 3;
const NO_MIC: i32 = 4;

/// The text the Swift side made, freed; none for a null (also ocr.rs).
pub(crate) fn take(text: *mut c_char) -> Option<String> {
    if text.is_null() {
        return None;
    }
    let owned = unsafe { CStr::from_ptr(text) }
        .to_string_lossy()
        .into_owned();
    unsafe { hv_rec_free(text) };
    Some(owned)
}

pub fn probe() -> Probe {
    let text = take(unsafe { hv_rec_probe() }).unwrap_or_default();
    let mut probe: Probe = serde_json::from_str(&text).unwrap_or_default();
    if !probe.supported {
        probe.reason = format!(
            "macOS 13 이상에서 녹화할 수 있습니다. 이 Mac은 macOS {}입니다",
            probe.os
        );
    }
    probe
}

/// 화면 기록, asked for the first time (macOS shows its own window then and
/// wants the app started again once it is given), and the microphone.
pub fn permit(mic: bool) -> Option<&'static str> {
    if !probe().screen.eq("granted") && !unsafe { hv_rec_request_screen() } {
        return Some("screen");
    }
    if mic && !unsafe { hv_rec_request_mic() } {
        return Some("mic");
    }
    None
}

pub fn open_settings(what: &str) {
    let pane = if what == "mic" {
        "Privacy_Microphone"
    } else {
        "Privacy_ScreenCapture"
    };
    let url = format!("x-apple.systempreferences:com.apple.preference.security?{pane}");
    if let Err(e) = std::process::Command::new("open").arg(url).spawn() {
        eprintln!("cannot open the system's settings: {e}");
    }
}

pub fn source_size(window: &WebviewWindow, scope: &str) -> Result<(u32, u32), String> {
    let scope = CString::new(scope).unwrap();
    let text =
        take(unsafe { hv_rec_source(window_number(window)?, scope.as_ptr()) }).unwrap_or_default();
    let size: serde_json::Value = serde_json::from_str(&text).map_err(|e| e.to_string())?;
    if let Some(error) = size["error"].as_str() {
        return Err(error.into());
    }
    match (size["width"].as_u64(), size["height"].as_u64()) {
        (Some(w), Some(h)) if w > 0 && h > 0 => Ok((w as u32, h as u32)),
        _ => Err("녹화할 크기를 알 수 없습니다".into()),
    }
}

/// Leaves the app's window of number `window` out of every recording and
/// broadcast of a screen, or no more once it is closed.
pub fn hide(window: u32, hidden: bool) {
    unsafe { hv_hide_window(window, hidden) }
}

/// What the Swift side's callbacks reach: the sound's way, and the app to tell.
struct Context {
    shared: Arc<Shared>,
    app: AppHandle,
}

fn write(mixed: Option<(i64, Vec<f32>)>) {
    if let Some((pos, samples)) = mixed {
        unsafe { hv_rec_write(samples.as_ptr(), (samples.len() / 2) as i32, pos) };
    }
}

extern "C" fn on_audio(
    context: *mut c_void,
    source: i32,
    samples: *const f32,
    frames: i32,
    channels: i32,
    rate: i32,
    pos: i64,
) {
    let context = unsafe { &*(context as *const Context) };
    if source == MIC {
        context.shared.mic_alive();
    }
    match source {
        MIC | SYSTEM if !samples.is_null() && frames > 0 => {
            let samples =
                unsafe { std::slice::from_raw_parts(samples, (frames * channels.max(1)) as usize) };
            let source = if source == MIC {
                Source::Mic
            } else {
                Source::System
            };
            context
                .shared
                .hear(source, samples, channels as usize, rate as u32, pos);
        }
        TICK => write(context.shared.mixed(pos)),
        FLUSH => write(context.shared.flush(pos)),
        NO_MIC => context.shared.is_missing(Source::Mic),
        _ => {}
    }
}

extern "C" fn on_event(context: *mut c_void, text: *const c_char) {
    let context = unsafe { &*(context as *const Context) };
    let text = unsafe { CStr::from_ptr(text) }.to_string_lossy();
    let event: serde_json::Value = serde_json::from_str(&text).unwrap_or_default();
    if event["kind"] == "failed" {
        context.shared.fail(
            event["error"]
                .as_str()
                .unwrap_or("녹화가 멈췄습니다")
                .to_string(),
        );
        super::failed_by_itself(&context.app);
    }
}

struct Mac {
    context: *mut Context,
}

// the context is only read by the Swift side's queue until stop frees it
unsafe impl Send for Mac {}

impl Capture for Mac {
    fn go(&mut self) {
        unsafe { hv_rec_go() }
    }
    fn pause(&mut self) {
        unsafe { hv_rec_pause() }
    }
    fn resume(&mut self) {
        unsafe { hv_rec_resume() }
    }
    fn stop(self: Box<Self>) -> Result<(), String> {
        let error = take(unsafe { hv_rec_stop() });
        // no callback comes after stop
        drop(unsafe { Box::from_raw(self.context) });
        error.map_or(Ok(()), Err)
    }
}

pub fn start(
    window: &WebviewWindow,
    config: Config,
    shared: Arc<Shared>,
) -> Result<Box<dyn Capture>, String> {
    let json = serde_json::json!({
        "path": config.path.display().to_string(),
        "scope": config.scope,
        "window": window_number(window)?,
        "width": config.width,
        "height": config.height,
        "fps": config.fps,
        "videoBitrate": config.video_bitrate,
        "audioBitrate": config.audio_bitrate,
        "mic": config.mic,
        "micId": config.mic_id,
        "system": config.system,
        "synthetic": config.synthetic,
        "settle": super::SETTLE.as_millis() as u64,
        "arrive": super::ARRIVE.as_millis() as u64,
        "lost": super::LOST.as_secs_f64(),
        "again": super::AGAIN.as_secs_f64(),
    });
    let json = CString::new(json.to_string()).unwrap();
    let context = Box::into_raw(Box::new(Context {
        shared,
        app: window.app_handle().clone(),
    }));
    match take(unsafe { hv_rec_start(json.as_ptr(), context as *mut c_void, on_audio, on_event) }) {
        None => Ok(Box::new(Mac { context })),
        Some(error) => {
            drop(unsafe { Box::from_raw(context) });
            Err(error)
        }
    }
}

/// A source open for a meter, closed when dropped.
pub struct Meter {
    /// Recorder.swift's Meter.
    open: *mut c_void,
    /// What it calls, kept as long as it is open.
    _heard: Box<Heard>,
}

// the Swift side's meter may be closed from any thread, and `Heard` is Send
unsafe impl Send for Meter {}

impl Drop for Meter {
    fn drop(&mut self) {
        unsafe { hv_rec_meter_stop(self.open) }
    }
}

extern "C" fn on_meter(
    context: *mut c_void,
    _: i32,
    samples: *const f32,
    frames: i32,
    channels: i32,
    rate: i32,
    _: i64,
) {
    if samples.is_null() || frames <= 0 {
        return;
    }
    let heard = unsafe { &*(context as *const Heard) };
    let channels = channels.max(1);
    let samples = unsafe { std::slice::from_raw_parts(samples, (frames * channels) as usize) };
    heard(samples, channels as usize, rate as u32);
}

/// Opens `source` (microphone `id`) for a meter, asking for the microphone the first time.
pub fn meter(source: Source, id: &str, heard: Heard) -> Result<Meter, Unheard> {
    let heard = Box::new(heard);
    let context = &*heard as *const Heard as *mut c_void;
    let id = CString::new(id).unwrap_or_default();
    let source = match source {
        Source::Mic => MIC,
        Source::System => SYSTEM,
    };
    let mut open = std::ptr::null_mut();
    let error =
        take(unsafe { hv_rec_meter_start(source, id.as_ptr(), context, on_meter, &mut open) });
    match error {
        None => Ok(Meter {
            open,
            _heard: heard,
        }),
        Some(error) => Err(serde_json::from_str(&error).unwrap_or_default()),
    }
}
