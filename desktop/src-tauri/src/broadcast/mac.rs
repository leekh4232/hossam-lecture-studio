//! The broadcast of macOS: the capture and the encoder are
//! swift/Broadcast.swift (ScreenCaptureKit, VideoToolbox), built into the app
//! by build.rs with the recording's Swift; the microphone is the recording's
//! (its Meter); the displays and the network adapters are asked of it too.

use std::ffi::{c_char, c_void, CStr, CString};
use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::time::Instant;

use tauri::WebviewWindow;

use crate::capture::mac::window_number;
use crate::record::mac::take;

use super::audio::Sound;
use super::rtc::ToRtc;
use super::{
    happened, Adapter, Engine, Happened, Monitor, Out, Quality, Stop, Target, BURST_WITHIN,
    KEY_APART, KEY_EVERY, PREVIEW, SETTLE,
};

type Video = extern "C" fn(*mut c_void, *const u8, usize, bool);
type Want = extern "C" fn(*mut c_void) -> bool;
type Event = extern "C" fn(*mut c_void, *const c_char);
type Audio = extern "C" fn(*mut c_void, i32, *const f32, i32, i32, i32, i64);

extern "C" {
    fn hv_cast_monitors() -> *mut c_char;
    fn hv_cast_monitor_of(window: u32) -> *mut c_char;
    fn hv_cast_adapters() -> *mut c_char;
    fn hv_cast_start(
        config: *const c_char,
        context: *mut c_void,
        video: Video,
        want: Want,
        event: Event,
    ) -> *mut c_char;
    fn hv_cast_black(on: bool);
    fn hv_cast_retarget(config: *const c_char) -> *mut c_char;
    fn hv_cast_exclude(window: u32);
    fn hv_cast_preview(
        config: *const c_char,
        out: *mut u8,
        width: usize,
        height: usize,
    ) -> *mut c_char;
    fn hv_cast_stop();
    fn hv_cast_mic_start(context: *mut c_void, audio: Audio) -> *mut c_char;
    fn hv_cast_mic_stop();
}

fn parsed<T: serde::de::DeserializeOwned + Default>(text: *mut c_char) -> T {
    take(text)
        .and_then(|text| serde_json::from_str(&text).ok())
        .unwrap_or_default()
}

pub fn monitors() -> Vec<Monitor> {
    parsed(unsafe { hv_cast_monitors() })
}

pub fn monitor_of(window: &WebviewWindow) -> String {
    window_number(window)
        .ok()
        .and_then(|number| take(unsafe { hv_cast_monitor_of(number) }))
        .unwrap_or_default()
}

pub fn adapters() -> Vec<Adapter> {
    parsed(unsafe { hv_cast_adapters() })
}

/// The start's small picture of `target`, as RGBA of `PREVIEW`.
pub fn preview(window: Option<&WebviewWindow>, target: &Target) -> Result<Vec<u8>, String> {
    let window = window.map(window_number).transpose()?.unwrap_or(0);
    let (width, height) = PREVIEW;
    // the config of a broadcast of that size (180 × 16 / 9 = 320 wide)
    let size = Quality {
        height: height as u32,
        fps: 1,
    };
    let config = config(window, target, size);
    let mut rgba = vec![0u8; width * height * 4];
    match take(unsafe { hv_cast_preview(config.as_ptr(), rgba.as_mut_ptr(), width, height) }) {
        None => Ok(rgba),
        Some(why) => Err(why),
    }
}

/// Leaves `window` out of a display's capture, now and from now on.
pub fn exclude(window: &WebviewWindow) {
    if let Ok(number) = window_number(window) {
        unsafe { hv_cast_exclude(number) };
    }
}

pub fn open_network_settings() {
    if let Err(e) = std::process::Command::new("open")
        .arg("x-apple.systempreferences:com.apple.Network-Settings.extension")
        .spawn()
    {
        eprintln!("cannot open the network's settings: {e}");
    }
}

// ---------- the picture ----------

extern "C" fn on_video(context: *mut c_void, data: *const u8, len: usize, key: bool) {
    if data.is_null() || len == 0 {
        return;
    }
    let out = unsafe { &*(context as *const Out) };
    let data = unsafe { std::slice::from_raw_parts(data, len) };
    let _ = out.to_rtc.send(ToRtc::Video {
        data: data.into(),
        key,
        at: Instant::now(),
    });
}

extern "C" fn on_want(context: *mut c_void) -> bool {
    let out = unsafe { &*(context as *const Out) };
    out.want_key.swap(false, Ordering::Relaxed)
}

extern "C" fn on_event(context: *mut c_void, text: *const c_char) {
    let out = unsafe { &*(context as *const Out) };
    let text = unsafe { CStr::from_ptr(text) }.to_string_lossy();
    let event: serde_json::Value = serde_json::from_str(&text).unwrap_or_default();
    let what = match event["kind"].as_str() {
        Some("lost") => Happened::Lost,
        Some("failed") => Happened::Failed(
            event["error"]
                .as_str()
                .unwrap_or("화면 캡처가 멈췄습니다")
                .to_string(),
        ),
        _ => return,
    };
    happened(&out.app, what);
}

/// What the Swift side is told to capture.
fn config(window: u32, target: &Target, quality: Quality) -> CString {
    let json = serde_json::json!({
        "scope": target.scope,
        "window": window,
        "monitor": target.monitor,
        "width": quality.width(),
        "height": quality.height,
        "fps": quality.fps,
        "bitrate": quality.bitrate(),
        "burst": quality.burst(),
        "burstWithin": BURST_WITHIN.as_secs_f64(),
        "keyEvery": KEY_EVERY.as_secs_f64(),
        "keyApart": KEY_APART.as_secs_f64(),
        "settle": SETTLE.as_secs_f64(),
    });
    CString::new(json.to_string()).unwrap_or_default()
}

struct Mac {
    context: *mut Out,
    window: u32,
    quality: Quality,
}

// the context is only read by the Swift side's callbacks until stop frees it
unsafe impl Send for Mac {}

impl Engine for Mac {
    fn black(&mut self, on: bool) {
        unsafe { hv_cast_black(on) }
    }

    fn retarget(&mut self, target: &Target) -> Result<(), String> {
        let config = config(self.window, target, self.quality);
        take(unsafe { hv_cast_retarget(config.as_ptr()) }).map_or(Ok(()), Err)
    }

    fn stop(self: Box<Self>) {
        unsafe { hv_cast_stop() };
        // no callback comes after stop
        drop(unsafe { Box::from_raw(self.context) });
    }
}

pub fn start(
    window: Option<&WebviewWindow>,
    target: &Target,
    quality: Quality,
    out: Out,
) -> Result<Box<dyn Engine>, String> {
    let window = window.map(window_number).transpose()?.unwrap_or(0);
    let config = config(window, target, quality);
    let context = Box::into_raw(Box::new(out));
    let started = unsafe {
        hv_cast_start(
            config.as_ptr(),
            context as *mut c_void,
            on_video,
            on_want,
            on_event,
        )
    };
    match take(started) {
        None => Ok(Box::new(Mac {
            context,
            window,
            quality,
        })),
        Some(error) => {
            drop(unsafe { Box::from_raw(context) });
            Err(error)
        }
    }
}

// ---------- the microphone ----------

extern "C" fn on_audio(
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
    let sound = unsafe { &*(context as *const Arc<Sound>) };
    let samples =
        unsafe { std::slice::from_raw_parts(samples, (frames * channels.max(1)) as usize) };
    sound.hear(samples, channels.max(1) as usize, rate as u32);
}

/// The context of the microphone's callback, as a number to send to the stop.
struct Context(usize);

/// Captures the default microphone into `sound` until the returned stop.
pub fn mic_start(sound: Arc<Sound>) -> Result<Stop, String> {
    let context = Context(Box::into_raw(Box::new(sound)) as usize);
    if let Some(error) = take(unsafe { hv_cast_mic_start(context.0 as *mut c_void, on_audio) }) {
        drop(unsafe { Box::from_raw(context.0 as *mut Arc<Sound>) });
        return Err(error);
    }
    Ok(Box::new(move || {
        unsafe { hv_cast_mic_stop() };
        // no sample comes after the stop
        drop(unsafe { Box::from_raw(context.0 as *mut Arc<Sound>) });
    }))
}
