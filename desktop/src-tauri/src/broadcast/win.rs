//! The broadcast of Windows (docs/broadcast/ARCHITECTURE.md 「캡처」,
//! 「부호화」): the app's window or a monitor by Windows.Graphics.Capture
//! (the recording's, src/capture/win.rs), made NV12 of the broadcast's size
//! with black around it and encoded by encode_win.rs, on a thread of its own
//! as COM wants; the microphone by the recording's WASAPI; the monitors, the
//! LAN adapters and whether Windows takes their network for a public one.
//!
//! The picture is encoded when it changed, when a viewer needs a key frame,
//! for `SETTLE` after it changed, and at least once a second, so that a still
//! screen costs little.

use std::ffi::c_void;
use std::net::Ipv4Addr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{self, Receiver, Sender, TryRecvError};
use std::sync::Arc;
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use tauri::WebviewWindow;
use windows::core::{IInspectable, BOOL};
use windows::Foundation::TypedEventHandler;
use windows::Graphics::Capture::GraphicsCaptureItem;
use windows::Win32::Foundation::{ERROR_BUFFER_OVERFLOW, HWND, LPARAM, RECT};
use windows::Win32::Graphics::Gdi::{
    EnumDisplayMonitors, GetMonitorInfoW, MonitorFromWindow, HDC, HMONITOR, MONITORINFO,
    MONITORINFOEXW, MONITOR_DEFAULTTONEAREST,
};
use windows::Win32::Media::MediaFoundation::{MFShutdown, MFStartup, MFSTARTUP_LITE, MF_VERSION};
use windows::Win32::NetworkManagement::IpHelper::{
    GetAdaptersAddresses, GAA_FLAG_SKIP_ANYCAST, GAA_FLAG_SKIP_DNS_SERVER, GAA_FLAG_SKIP_MULTICAST,
    IF_TYPE_SOFTWARE_LOOPBACK, IP_ADAPTER_ADDRESSES_LH,
};
use windows::Win32::NetworkManagement::Ndis::IfOperStatusUp;
use windows::Win32::Networking::NetworkListManager::{
    INetworkListManager, NetworkListManager, NLM_NETWORK_CATEGORY_PUBLIC,
};
use windows::Win32::Networking::WinSock::{AF_INET, SOCKADDR_IN};
use windows::Win32::System::Com::{CoCreateInstance, CLSCTX_ALL};
use windows::Win32::UI::WindowsAndMessaging::{IsIconic, MONITORINFOF_PRIMARY};

use crate::capture::win::{
    com, each_packet, hwnd, item, item_of_monitor, open_sound, Picture, ACCESS_DENIED,
};
use crate::record::{convert, Source};

use super::audio::Sound;
use super::encode_win::{Encoded, Encoder};
use super::rtc::ToRtc;
use super::{
    happened, Adapter, Engine, Happened, Monitor, Out, Quality, Stop, Target, KEY_APART, KEY_EVERY,
    PREVIEW, SETTLE,
};

/// How long a capture has for its first picture.
const FIRST_FRAME: Duration = Duration::from_secs(3);
/// A still picture is sent again so often, for the viewers to know the broadcast is on.
const AT_LEAST: Duration = Duration::from_secs(1);
/// How often the video's thread writes what it did to stderr (TEST-PLAN R1).
const STATS_EVERY: Duration = Duration::from_secs(10);

fn window_of(hwnd: isize) -> HWND {
    HWND(hwnd as *mut c_void)
}

// ---------- the monitors ----------

fn all_monitors() -> Vec<HMONITOR> {
    unsafe extern "system" fn each(monitor: HMONITOR, _: HDC, _: *mut RECT, list: LPARAM) -> BOOL {
        unsafe { (*(list.0 as *mut Vec<HMONITOR>)).push(monitor) };
        true.into()
    }
    let mut list: Vec<HMONITOR> = Vec::new();
    unsafe {
        let _ = EnumDisplayMonitors(None, None, Some(each), LPARAM(&mut list as *mut _ as isize));
    }
    list
}

/// A monitor's device name (its id here), its size in pixels and whether it is the main one.
fn monitor_info(monitor: HMONITOR) -> Option<(String, i32, i32, bool)> {
    let mut info = MONITORINFOEXW::default();
    info.monitorInfo.cbSize = std::mem::size_of::<MONITORINFOEXW>() as u32;
    let got = unsafe { GetMonitorInfoW(monitor, &mut info as *mut _ as *mut MONITORINFO) };
    got.as_bool().then(|| {
        let name = String::from_utf16_lossy(&info.szDevice);
        let r = info.monitorInfo.rcMonitor;
        (
            name.trim_end_matches('\0').to_string(),
            r.right - r.left,
            r.bottom - r.top,
            info.monitorInfo.dwFlags & MONITORINFOF_PRIMARY != 0,
        )
    })
}

pub fn monitors() -> Vec<Monitor> {
    all_monitors()
        .into_iter()
        .filter_map(monitor_info)
        .enumerate()
        .map(|(i, (id, w, h, primary))| Monitor {
            id,
            name: format!(
                "모니터 {} ({w}×{h}{})",
                i + 1,
                if primary { ", 주 모니터" } else { "" }
            ),
            primary,
        })
        .collect()
}

/// The id of the monitor `window` is on.
pub fn monitor_of(window: &WebviewWindow) -> String {
    hwnd(window)
        .ok()
        .and_then(|h| {
            monitor_info(unsafe { MonitorFromWindow(window_of(h), MONITOR_DEFAULTTONEAREST) })
        })
        .map(|(id, ..)| id)
        .unwrap_or_default()
}

// ---------- the network ----------

/// The LAN adapters up with an IPv4 address, loopback and link-local ones left out.
pub fn adapters() -> Vec<Adapter> {
    // a thread of COM of its own, as the caller's may be another kind
    std::thread::spawn(|| {
        com();
        unsafe { list_adapters() }
    })
    .join()
    .unwrap_or_default()
}

unsafe fn list_adapters() -> Vec<Adapter> {
    let flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_SKIP_DNS_SERVER;
    let mut size = 16 * 1024u32;
    // u64 for the structures' alignment
    let mut buffer: Vec<u64> = Vec::new();
    let mut listed = false;
    for _ in 0..3 {
        buffer.resize((size as usize).div_ceil(8), 0);
        let first = buffer.as_mut_ptr() as *mut IP_ADAPTER_ADDRESSES_LH;
        let got =
            unsafe { GetAdaptersAddresses(AF_INET.0 as u32, flags, None, Some(first), &mut size) };
        if got != ERROR_BUFFER_OVERFLOW.0 {
            listed = got == 0;
            break;
        }
    }
    if !listed {
        return Vec::new();
    }
    let public = unsafe { public_adapters() };
    let mut list = Vec::new();
    let mut at = buffer.as_ptr() as *const IP_ADAPTER_ADDRESSES_LH;
    while let Some(adapter) = unsafe { at.as_ref() } {
        at = adapter.Next;
        if adapter.OperStatus != IfOperStatusUp || adapter.IfType == IF_TYPE_SOFTWARE_LOOPBACK {
            continue;
        }
        let id = unsafe { adapter.AdapterName.to_string() }.unwrap_or_default();
        let id = id.trim_matches(['{', '}']);
        let name = unsafe { adapter.FriendlyName.to_string() }.unwrap_or_default();
        let mut unicast = adapter.FirstUnicastAddress;
        while let Some(address) = unsafe { unicast.as_ref() } {
            unicast = address.Next;
            let socket = address.Address.lpSockaddr;
            if socket.is_null() || unsafe { (*socket).sa_family } != AF_INET {
                continue;
            }
            let ip = unsafe { (*(socket as *const SOCKADDR_IN)).sin_addr.S_un.S_addr };
            let ip = Ipv4Addr::from(ip.to_ne_bytes());
            if ip.is_loopback() || ip.is_link_local() {
                continue;
            }
            list.push(Adapter {
                name: name.clone(),
                address: ip,
                prefix: address.OnLinkPrefixLength,
                public: public.iter().any(|g| g.eq_ignore_ascii_case(id)),
            });
        }
    }
    list
}

/// The adapters (their GUIDs) whose network Windows takes for a public one.
unsafe fn public_adapters() -> Vec<String> {
    let mut public = Vec::new();
    let manager: windows::core::Result<INetworkListManager> =
        unsafe { CoCreateInstance(&NetworkListManager, None, CLSCTX_ALL) };
    let Ok(connections) = manager.and_then(|m| unsafe { m.GetNetworkConnections() }) else {
        return public;
    };
    loop {
        let mut one = [None];
        let mut fetched = 0u32;
        if unsafe { connections.Next(&mut one, Some(&mut fetched)) }.is_err() || fetched == 0 {
            return public;
        }
        let Some(connection) = one[0].take() else {
            return public;
        };
        let category = unsafe { connection.GetNetwork().and_then(|n| n.GetCategory()) };
        if category.is_ok_and(|c| c == NLM_NETWORK_CATEGORY_PUBLIC) {
            if let Ok(guid) = unsafe { connection.GetAdapterId() } {
                public.push(format!("{guid:?}"));
            }
        }
    }
}

// ---------- the windows of the broadcast and the settings ----------

/// Leaves `window` out of the captures, so that a monitor's broadcast does not
/// show it: WDA_EXCLUDEFROMCAPTURE, as the window of a recording.
pub use crate::record::info::exclude_from_capture as exclude;

/// Opens the network's settings, where its profile is changed to a private one.
pub fn open_network_settings() {
    if let Err(e) = std::process::Command::new("explorer")
        .arg("ms-settings:network-status")
        .spawn()
    {
        eprintln!("cannot open the network's settings: {e}");
    }
}

// ---------- the microphone ----------

/// Captures the default microphone into `sound` until the returned stop.
pub fn mic_start(sound: Arc<Sound>) -> Result<Stop, String> {
    let stop = Arc::new(AtomicBool::new(false));
    let (told, opened) = mpsc::channel();
    let thread = {
        let stop = stop.clone();
        std::thread::spawn(move || {
            com();
            let (client, capture, channels, rate, float) = match unsafe {
                open_sound(Source::Mic, "")
            } {
                Ok(open) => {
                    let _ = told.send(Ok(()));
                    open
                }
                Err(e) => {
                    let _ = told.send(Err(if e.code().0 == ACCESS_DENIED {
                            "마이크가 꺼져 있습니다. Windows 설정 > 개인 정보 및 보안 > 마이크에서 켜세요".to_string()
                        } else {
                            format!("마이크를 열지 못했습니다: {}", e.message())
                        }));
                    return;
                }
            };
            while !stop.load(Ordering::Relaxed) {
                std::thread::sleep(Duration::from_millis(10));
                unsafe {
                    each_packet(&capture, channels, float, |samples, _| {
                        sound.hear(samples, channels, rate)
                    })
                };
            }
            let _ = unsafe { client.Stop() };
        })
    };
    match opened.recv() {
        Ok(Ok(())) => Ok(Box::new(move || {
            stop.store(true, Ordering::Relaxed);
            let _ = thread.join();
        })),
        Ok(Err(why)) => Err(why),
        Err(_) => Err("마이크를 열지 못했습니다".into()),
    }
}

// ---------- the picture ----------

/// The item of `target`: monitor `target.monitor`, else the window `hwnd` or its monitor.
fn target_item(hwnd: Option<isize>, target: &Target) -> Result<GraphicsCaptureItem, String> {
    if target.display() && !target.monitor.is_empty() {
        let monitor = all_monitors()
            .into_iter()
            .find(|m| monitor_info(*m).is_some_and(|(id, ..)| id == target.monitor))
            .ok_or("고른 모니터를 찾지 못했습니다. 모니터 연결을 확인하세요")?;
        item_of_monitor(monitor)
    } else {
        item(hwnd.ok_or("앱 창을 찾지 못했습니다")?, &target.scope)
    }
    .map_err(|e| format!("화면을 잡지 못했습니다: {}", e.message()))
}

/// The start's small picture of `target`, as RGBA of `PREVIEW`: one frame of
/// a capture without the yellow border, which is the broadcast's sign.
pub fn preview(window: Option<&WebviewWindow>, target: &Target) -> Result<Vec<u8>, String> {
    let hwnd = window.map(hwnd).transpose()?;
    com();
    let item = target_item(hwnd, target)?;
    let mut picture = unsafe { Picture::new(&item, false) }
        .map_err(|e| format!("화면을 잡지 못했습니다: {}", e.message()))?;
    let (w, h) = PREVIEW;
    unsafe {
        first(&mut picture, |bgra, width, height, pitch| {
            convert::bgra_to_rgba_boxed(bgra, width, height, pitch, w, h)
        })
    }
}

/// The first frame of `picture` within `FIRST_FRAME`, as `convert` makes it.
///
/// # Safety
/// On the thread that made `picture`.
unsafe fn first<T>(
    picture: &mut Picture,
    mut convert: impl FnMut(&[u8], usize, usize, usize) -> T,
) -> Result<T, String> {
    let until = Instant::now() + FIRST_FRAME;
    loop {
        match unsafe { picture.newest(&mut convert) } {
            Ok(Some((frame, _))) => return Ok(frame),
            Ok(None) if Instant::now() < until => std::thread::sleep(Duration::from_millis(10)),
            Ok(None) => {
                return Err(
                    "화면을 3초 안에 받지 못했습니다. 창이 최소화되어 있으면 띄운 뒤 다시 하세요"
                        .into(),
                )
            }
            Err(e) => return Err(format!("화면 캡처가 멈췄습니다: {}", e.message())),
        }
    }
}

/// A capture of the window or a monitor, and whether what it captures went away.
struct Capture {
    picture: Picture,
    item: GraphicsCaptureItem,
    token: i64,
    closed: Arc<AtomicBool>,
}

impl Capture {
    /// The capture of `target`: monitor `target.monitor`, else the window `hwnd` or its monitor.
    ///
    /// # Safety
    /// On a thread that called `com`.
    unsafe fn new(hwnd: Option<isize>, target: &Target) -> Result<Self, String> {
        let item = target_item(hwnd, target)?;
        let closed = Arc::new(AtomicBool::new(false));
        let token = {
            let closed = closed.clone();
            item.Closed(
                &TypedEventHandler::<GraphicsCaptureItem, IInspectable>::new(move |_, _| {
                    closed.store(true, Ordering::Relaxed);
                    Ok(())
                }),
            )
        }
        .map_err(|e| format!("화면을 잡지 못했습니다: {}", e.message()))?;
        // the yellow border stays: it shows what is broadcast
        let picture = unsafe { Picture::new(&item, true) }
            .map_err(|e| format!("화면 캡처를 시작하지 못했습니다: {}", e.message()))?;
        Ok(Self {
            picture,
            item,
            token,
            closed,
        })
    }

    /// The newest picture as NV12 of `w`×`h`, if there is a new one.
    unsafe fn frame(&mut self, w: usize, h: usize) -> windows::core::Result<Option<Vec<u8>>> {
        unsafe {
            let newest = self.picture.newest(|bgra, width, height, pitch| {
                convert::bgra_to_nv12_boxed(bgra, width, height, pitch, w, h)
            })?;
            Ok(newest.map(|(picture, _)| picture))
        }
    }

    /// The first picture, within `FIRST_FRAME`.
    unsafe fn first(&mut self, w: usize, h: usize) -> Result<Vec<u8>, String> {
        unsafe {
            first(&mut self.picture, |bgra, width, height, pitch| {
                convert::bgra_to_nv12_boxed(bgra, width, height, pitch, w, h)
            })
        }
    }
}

impl Drop for Capture {
    fn drop(&mut self) {
        let _ = self.item.RemoveClosed(self.token);
    }
}

enum Order {
    Black(bool),
    Retarget(Target, Sender<Result<(), String>>),
    Stop,
}

/// The running broadcast's capture and encoder, on their thread.
struct Win {
    orders: Sender<Order>,
    thread: Option<JoinHandle<()>>,
}

impl Engine for Win {
    fn black(&mut self, on: bool) {
        let _ = self.orders.send(Order::Black(on));
    }

    fn retarget(&mut self, target: &Target) -> Result<(), String> {
        let (reply, replied) = mpsc::channel();
        self.orders
            .send(Order::Retarget(target.clone(), reply))
            .map_err(|_| "화면 캡처가 끝났습니다")?;
        replied
            .recv_timeout(FIRST_FRAME + Duration::from_secs(2))
            .unwrap_or_else(|_| Err("화면을 다시 잡지 못했습니다".into()))
    }

    fn stop(mut self: Box<Self>) {
        let _ = self.orders.send(Order::Stop);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}

/// Starts capturing `target` of `window` and encoding it for `out`.
pub fn start(
    window: Option<&WebviewWindow>,
    target: &Target,
    quality: Quality,
    out: Out,
) -> Result<Box<dyn Engine>, String> {
    let hwnd = window.map(hwnd).transpose()?;
    let (orders, inbox) = mpsc::channel();
    let (ready, started) = mpsc::channel();
    let target = target.clone();
    let thread = std::thread::spawn(move || {
        com();
        if let Err(e) = unsafe { MFStartup(MF_VERSION, MFSTARTUP_LITE) } {
            let _ = ready.send(Err(format!("Media Foundation을 시작하지 못했습니다: {e}")));
            return;
        }
        unsafe { video(hwnd, target, quality, out, inbox, ready) };
        let _ = unsafe { MFShutdown() };
    });
    match started.recv() {
        Ok(Ok(())) => Ok(Box::new(Win {
            orders,
            thread: Some(thread),
        })),
        Ok(Err(why)) => {
            let _ = thread.join();
            Err(why)
        }
        Err(_) => Err("화면 캡처를 시작하지 못했습니다".into()),
    }
}

/// The capture and encoding until `Order::Stop`, the first picture told by `ready`.
///
/// # Safety
/// On a thread that called `com` and `MFStartup`.
unsafe fn video(
    hwnd: Option<isize>,
    mut target: Target,
    quality: Quality,
    out: Out,
    inbox: Receiver<Order>,
    ready: Sender<Result<(), String>>,
) {
    let (w, h) = (quality.width() as usize, quality.height as usize);
    let encoder = |software| unsafe {
        Encoder::new(quality, software)
            .map_err(|e| format!("화면 부호기를 만들지 못했습니다: {}", e.message()))
    };
    let made = (|| unsafe {
        let mut capture = Capture::new(hwnd, &target)?;
        let picture = capture.first(w, h)?;
        Ok::<_, String>((capture, picture, encoder(false)?))
    })();
    let (capture, mut picture, mut encoder_now) = match made {
        Ok(made) => {
            let _ = ready.send(Ok(()));
            made
        }
        Err(why) => {
            let _ = ready.send(Err(why));
            return;
        }
    };
    let mut capture = Some(capture);
    let tell = |what| happened(&out.app, what);
    let start = Instant::now();
    let tick = Duration::from_secs(1) / quality.fps.max(1);
    let black = convert::black_nv12(w, h);
    let (mut dark, mut changed, mut minimized) = (false, true, false);
    let (mut remade_capture, mut remade_encoder) = (false, false);
    let (mut last_sent, mut last_key): (Option<Instant>, Option<Instant>) = (None, None);
    let (mut last_change, mut key_wanted) = (start, false);
    // turns of the loop, new pictures, and the time their reading and conversion took
    let (mut turns, mut captured, mut grabbing) = (0u32, 0u32, Duration::ZERO);
    // of what went out: its bytes, its key frames, and the bytes of the largest frame
    let (mut bytes, mut keys, mut largest) = (0usize, 0u32, 0usize);
    let mut stats_from = Instant::now();
    loop {
        // the next turn is due a tick after this one began, not after its grabbing
        let began = Instant::now();
        turns += 1;
        loop {
            match inbox.try_recv() {
                Ok(Order::Black(on)) => {
                    dark = on;
                    changed = true;
                }
                Ok(Order::Retarget(to, reply)) => {
                    let made = unsafe { Capture::new(hwnd, &to) }
                        .and_then(|mut c| Ok((unsafe { c.first(w, h) }?, c)));
                    let _ = reply.send(made.map(|(first, c)| {
                        capture = Some(c);
                        picture = first;
                        target = to;
                        changed = true;
                        minimized = false;
                    }));
                }
                Ok(Order::Stop) | Err(TryRecvError::Disconnected) => return,
                Err(TryRecvError::Empty) => break,
            }
        }
        if capture
            .as_ref()
            .is_some_and(|c| c.closed.load(Ordering::Relaxed))
        {
            capture = None;
            tell(Happened::Lost);
        }
        if let (false, Some(h)) = (target.display(), hwnd) {
            let now = unsafe { IsIconic(window_of(h)) }.as_bool();
            if now != minimized {
                minimized = now;
                tell(Happened::Minimized(now));
            }
        }
        if let Some(c) = capture.as_mut() {
            let grab = Instant::now();
            let frame = unsafe { c.frame(w, h) };
            grabbing += grab.elapsed();
            match frame {
                Ok(Some(newest)) => {
                    picture = newest;
                    changed = true;
                    captured += 1;
                }
                Ok(None) => {}
                Err(e) if !remade_capture => {
                    remade_capture = true;
                    eprintln!("the broadcast's capture stopped, made anew: {e}");
                    match unsafe { Capture::new(hwnd, &target) } {
                        Ok(again) => capture = Some(again),
                        Err(why) => return tell(Happened::Failed(why)),
                    }
                }
                Err(e) => {
                    return tell(Happened::Failed(format!(
                        "화면 캡처가 멈췄습니다: {}",
                        e.message()
                    )))
                }
            }
        }
        let now = Instant::now();
        key_wanted |= out.want_key.swap(false, Ordering::Relaxed);
        if changed {
            last_change = now;
        }
        let key_after = if key_wanted { KEY_APART } else { KEY_EVERY };
        let key = last_key.is_none_or(|t| now - t >= key_after);
        let send = changed
            || key
            || now - last_change < SETTLE
            || last_sent.is_none_or(|t| now - t >= AT_LEAST);
        let encoded = if send {
            let time = ((now - start).as_nanos() / 100) as i64;
            unsafe { encoder_now.encode(if dark { &black } else { &picture }, time, key) }
        } else {
            unsafe { encoder_now.poll() }.map(|encoded| (encoded, false))
        };
        match encoded {
            Ok((encoded, taken)) => {
                // a frame a busy encoder did not take is tried again at the next turn
                if taken {
                    last_sent = Some(now);
                    changed = false;
                    if key {
                        last_key = Some(now);
                        key_wanted = false;
                    }
                }
                for Encoded { data, key, time } in encoded {
                    bytes += data.len();
                    keys += u32::from(key);
                    largest = largest.max(data.len());
                    let _ = out.to_rtc.send(ToRtc::Video {
                        data: data.into(),
                        key,
                        // Media Foundation's time is in 100 ns
                        at: start + Duration::from_nanos(time.max(0) as u64 * 100),
                    });
                }
            }
            Err(e) if !remade_encoder => {
                remade_encoder = true;
                eprintln!("the broadcast's encoder failed, made anew in software: {e}");
                drop(encoder_now);
                encoder_now = match encoder(true) {
                    Ok(again) => again,
                    Err(why) => return tell(Happened::Failed(why)),
                };
                last_key = None;
            }
            Err(e) => {
                return tell(Happened::Failed(format!(
                    "화면 부호화가 멈췄습니다: {}",
                    e.message()
                )))
            }
        }
        if now - stats_from >= STATS_EVERY {
            let s = encoder_now.stats();
            let per = |n: u32| n as f64 / (now - stats_from).as_secs_f64();
            eprintln!(
                "broadcast {}fps, a second: turns {:.1}, captured {:.1}, fed {:.1}, busy {:.1}, out {:.1}, late {:.1}; ms a turn grabbing {:.1}, a frame fed waiting {:.1}; sent to each viewer {:.0} kbps, key frames in all {keys}, largest frame {:.1} KB",
                quality.fps,
                per(turns),
                per(captured),
                per(s.fed),
                per(s.busy),
                per(s.out),
                per(s.late),
                grabbing.as_secs_f64() * 1000.0 / turns.max(1) as f64,
                s.waited.as_secs_f64() * 1000.0 / s.fed.max(1) as f64,
                bytes as f64 * 8.0 / 1000.0 / (now - stats_from).as_secs_f64(),
                largest as f64 / 1000.0
            );
            (turns, captured, grabbing, stats_from) = (0, 0, Duration::ZERO, now);
            (bytes, keys, largest) = (0, 0, 0);
        }
        std::thread::sleep((began + tick).saturating_duration_since(Instant::now()));
    }
}
