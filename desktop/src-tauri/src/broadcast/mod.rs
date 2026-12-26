//! Screen broadcast (docs/broadcast/ARCHITECTURE.md): the app's window or a
//! whole monitor, with the lines drawn on it, and the microphone, to the
//! browsers of up to 30 viewers on the same LAN. The system captures and
//! encodes (win.rs: Windows.Graphics.Capture and Media Foundation; mac.rs:
//! ScreenCaptureKit and VideoToolbox), the sound is Opus (audio.rs), WebRTC
//! carries both (rtc.rs) and the app's own HTTP gives the viewer page and its
//! signalling (http.rs); access.rs keeps out who is not let in.
//!
//! One state, here, is what the menu 「방송」, every toolbar's button, the
//! window's title and the broadcast window show (`broadcast-state`); the
//! commands only ask, and a request in the wrong stage does nothing.

pub mod access;
mod audio;
mod http;
mod rtc;
mod slot;

#[cfg(target_os = "macos")]
mod mac;
#[cfg(target_os = "macos")]
use mac as engine;
#[cfg(windows)]
mod encode_win;
#[cfg(windows)]
mod win;
#[cfg(windows)]
use win as engine;

use std::net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener, UdpSocket};
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::mpsc::{self, Sender};
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use str0m::crypto::CryptoProvider;
use tauri::ipc::Response;
use tauri::{AppHandle, Emitter, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

use crate::awake::Lit;
use crate::store::Store;

use access::{Access, Subnet, Tried, MAX_VIEWERS};
use audio::{Ear, Sound};
use rtc::{FromRtc, ToRtc};
use slot::{Slot, Turn};

/// The TCP port of the viewer page and the UDP port of WebRTC, the same and
/// fixed, so that a firewall rule is simple.
pub const PORT: u16 = 47800;
/// The size of the start's small picture of what is to be broadcast
/// (src/broadcast/index.html's canvas has it too).
pub const PREVIEW: (usize, usize) = (320, 180);
/// The broadcast window: the start's choices, then the address, the code and the viewers.
pub const PANEL: &str = "broadcast";
/// The small window in a corner while the document window is in full screen.
const BADGE: &str = "broadcast-badge";
const STATE_EVENT: &str = "broadcast-state";

/// Time limits, suggestions not measured (ARCHITECTURE 「시간 제한」).
const START_WITHIN: Duration = Duration::from_secs(10);
const STOP_WITHIN: Duration = Duration::from_secs(5);
const NOBODY_FOR: Duration = Duration::from_secs(60);
const WATCH_EVERY: Duration = Duration::from_secs(2);

/// A key frame costs as much as many others, for every viewer at once: one by
/// itself so seldom, as a viewer who comes in or loses packets asks for one,
/// and those asked for no closer together than this, however many ask.
const KEY_EVERY: Duration = Duration::from_secs(30);
const KEY_APART: Duration = Duration::from_secs(1);
/// How long a picture that no longer changes is still sent at the frame
/// rate: the frame of a new page is coarse, and the next ones sharpen it.
const SETTLE: Duration = Duration::from_millis(500);
/// The time `Quality::burst` is for.
const BURST_WITHIN: Duration = Duration::from_millis(500);
/// The app's setting of the quality picked last.
const QUALITY_SETTING: &str = "castQuality";

/// Where the broadcast is (ARCHITECTURE 「상태」); an error is no stage of its
/// own but off with the last error kept.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Stage {
    #[default]
    Off,
    Starting,
    On,
    Stopping,
}

/// A viewer as the broadcast window lists it.
#[derive(Clone, Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Viewer {
    pub id: u32,
    pub address: String,
    /// When it asked to watch, ms since 1970.
    pub since: u64,
    /// Whether its browser connected.
    pub watching: bool,
}

/// The whole state, sent to every window as it changes.
#[derive(Clone, Debug, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct State {
    pub stage: Stage,
    pub paused: bool,
    /// "window" or "display".
    pub scope: String,
    pub viewers: Vec<Viewer>,
    /// http://<address>:47800/ , where the code is typed.
    pub address: String,
    /// The address with the token, which the QR code holds.
    pub url: String,
    pub code: String,
    /// The QR code of `url`, as SVG.
    pub qr: String,
    /// "on", "off" or "none" (no microphone, or not allowed).
    pub mic: String,
    /// The window or monitor broadcast went away: black until another is picked.
    pub lost: bool,
    /// The window broadcast is minimized: the picture stopped.
    pub minimized: bool,
    /// Windows takes the network for a public one, which may keep the viewers out.
    pub public_network: bool,
    /// Nobody came in the first minute: the firewall may be in the way.
    pub nobody: bool,
    /// A note that is no failure (the microphone left out, the code made anew).
    pub notice: String,
    /// Why the last broadcast could not start or ended by itself.
    pub error: String,
    /// The system's settings `error` points to ("screen"), opened by a button beside it.
    pub settings: String,
    pub serial: u64,
    /// Whether anyone's browser ever connected: the network lets viewers in.
    #[serde(skip)]
    came: bool,
}

impl State {
    /// What is broadcast went away; false once the broadcast is over.
    fn lose(&mut self) -> bool {
        self.lost = matches!(self.stage, Stage::Starting | Stage::On);
        self.lost
    }

    /// The browser of viewer `id` connected.
    fn joined(&mut self, id: u32) {
        self.came = true;
        self.nobody = false;
        if let Some(viewer) = self.viewers.iter_mut().find(|v| v.id == id) {
            viewer.watching = true;
        }
    }

    /// Whether nobody came in all of `on`, the time it has been on; not told of again.
    fn nobody_came(&self, on: Duration) -> bool {
        on >= NOBODY_FOR && !self.came && !self.nobody && self.viewers.is_empty()
    }
}

/// What the broadcast window offers to pick before it starts.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Quality {
    pub height: u32,
    pub fps: u32,
}

impl Quality {
    /// 1080p 30fps first, as picked when none was before (owner, 결정 5,
    /// 2026-12-23): letters sharp and the pen's lines without a halt.
    const OFFERED: [Quality; 4] = [
        Quality {
            height: 1080,
            fps: 30,
        },
        Quality {
            height: 1080,
            fps: 15,
        },
        Quality {
            height: 720,
            fps: 30,
        },
        Quality {
            height: 720,
            fps: 15,
        },
    ];

    pub fn width(self) -> u32 {
        self.height * 16 / 9
    }

    /// The encoder's mean bits a second, which a still screen stays far under:
    /// 30 viewers of the most, 3 Mbps, take under 100 Mbps (unconfirmed, TEST-PLAN R1).
    pub fn bitrate(self) -> u32 {
        match (self.height, self.fps) {
            (0..=720, _) => 2_000_000,
            (_, 0..=15) => 2_500_000,
            _ => 3_000_000,
        }
    }

    /// The most bits in a second, for a page turned or the pen at work: 5 Mbps
    /// at 1080p 30fps, 150 Mbps for 30 viewers, about what one access point carries.
    pub fn peak(self) -> u32 {
        self.bitrate() / 3 * 5
    }

    /// The most bytes in `BURST_WITHIN` at the peak, which one frame may take.
    pub fn burst(self) -> u32 {
        (self.peak() as f64 / 8.0 * BURST_WITHIN.as_secs_f64()) as u32
    }

    /// The quality picked last, else the first offered.
    fn last(app: &AppHandle) -> Self {
        app.state::<Store>()
            .app(QUALITY_SETTING)
            .and_then(|value| serde_json::from_value(value).ok())
            .filter(|quality| Self::OFFERED.contains(quality))
            .unwrap_or(Self::OFFERED[0])
    }
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Monitor {
    pub id: String,
    pub name: String,
    pub primary: bool,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Adapter {
    pub name: String,
    pub address: Ipv4Addr,
    pub prefix: u8,
    /// Windows takes its network for a public one (always false on macOS).
    #[serde(default)]
    pub public: bool,
}

/// What is broadcast: the app's window, or monitor `monitor` (an engine's id).
#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Target {
    pub scope: String,
    #[serde(default)]
    pub monitor: String,
}

impl Target {
    // macOS's engine reads the scope in Swift
    #[cfg_attr(not(windows), allow(dead_code))]
    pub fn display(&self) -> bool {
        self.scope == "display"
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Options {
    #[serde(flatten)]
    target: Target,
    /// The address of the LAN adapter to broadcast on.
    adapter: Ipv4Addr,
    quality: Quality,
}

/// A running capture and encoder of a system (win.rs, mac.rs).
pub trait Engine: Send + Sync {
    /// Sends black in place of the screen, or the screen again; does not wait.
    fn black(&self, on: bool);
    /// Captures `target` from now on, after the one before went away; it
    /// waits for the system, up to several seconds.
    fn retarget(&self, target: &Target) -> Result<(), String>;
    /// Stops the capture first, then the encoder. A `retarget` meanwhile fails.
    fn stop(&self);
}

/// Where an engine's encoded picture goes, and the app to tell.
pub struct Out {
    pub to_rtc: Sender<ToRtc>,
    /// Set when a viewer needs a key frame; the engine takes it.
    pub want_key: Arc<AtomicBool>,
    pub app: AppHandle,
}

/// What an engine tells as it runs.
pub enum Happened {
    /// The window or monitor captured went away.
    Lost,
    /// The window minimized or back (Windows; ScreenCaptureKit only stops sending).
    #[cfg_attr(not(windows), allow(dead_code))]
    Minimized(bool),
    /// The capture or the encoder failed, once more after making it anew.
    Failed(String),
}

/// Something to call once to stop, as a microphone's capture.
pub type Stop = Box<dyn FnOnce() + Send>;

/// What the HTTP side and the WebRTC loop of a broadcast share.
pub struct Hub {
    app: AppHandle,
    access: Mutex<Access>,
    udp: SocketAddr,
    provider: Arc<CryptoProvider>,
    to_rtc: Sender<ToRtc>,
    next: AtomicU32,
}

/// Why a viewer's offer was not taken.
pub enum Refused {
    Key,
    Full,
    Offer(String),
}

impl Hub {
    fn subnet(&self) -> Subnet {
        self.access.lock().unwrap().subnet
    }

    fn try_code(&self, from: IpAddr, code: &str) -> Tried {
        let tried = self.access.lock().unwrap().try_code(from, code);
        if tried == Tried::Renewed {
            let code = self.access.lock().unwrap().code.clone();
            update(&self.app, |s| {
                s.code = code;
                s.notice =
                    "틀린 코드가 많아 코드를 새로 만들었습니다. 새 코드를 알려 주세요".into();
            });
        }
        tried
    }

    fn offer(&self, from: IpAddr, key: &str, offer: &str) -> Result<(u32, String), Refused> {
        if !self.access.lock().unwrap().admits(key) {
            return Err(Refused::Key);
        }
        if state(&self.app).viewers.len() >= MAX_VIEWERS {
            return Err(Refused::Full);
        }
        let (rtc, answer) = rtc::answer(offer, self.udp, &self.provider).map_err(Refused::Offer)?;
        let id = self.next.fetch_add(1, Ordering::Relaxed);
        update(&self.app, |s| {
            s.viewers.push(Viewer {
                id,
                address: from.to_string(),
                since: SystemTime::now()
                    .duration_since(UNIX_EPOCH)
                    .map_or(0, |d| d.as_millis() as u64),
                watching: false,
            })
        });
        let _ = self.to_rtc.send(ToRtc::Viewer(id, Box::new(rtc)));
        Ok((id, answer))
    }

    /// The viewer `id`'s page left, told from its own address only.
    fn leave(&self, from: IpAddr, id: u32) {
        let own = state(&self.app)
            .viewers
            .iter()
            .any(|v| v.id == id && v.address == from.to_string());
        if own {
            let _ = self.to_rtc.send(ToRtc::Kick(id));
        }
    }
}

/// A broadcast's running parts, stopped in the order of ARCHITECTURE 「실패 처리」.
struct Live {
    hub: Arc<Hub>,
    engine: Option<Arc<dyn Engine>>,
    mic: Option<Mic>,
    sound_on: Arc<AtomicBool>,
    server: Option<http::Server>,
    rtc: Option<JoinHandle<()>>,
    /// Set as it ends, so that its watch ends too.
    over: Arc<AtomicBool>,
    adapter: Ipv4Addr,
    started: Instant,
    /// What the viewers' pages were last told.
    said: String,
    /// The screen broadcast stays on while the user only talks.
    _lit: Lit,
}

/// The microphone open for a broadcast.
struct Mic {
    sound: Arc<Sound>,
    stop: Stop,
}

impl Mic {
    /// `into` as `Sound::new` has it.
    fn open(to_rtc: Sender<ToRtc>, on: Arc<AtomicBool>, into: Duration) -> Result<Self, String> {
        let sound = Arc::new(Sound::new(to_rtc, on, into)?);
        let stop = engine::mic_start(sound.clone())?;
        Ok(Self { sound, stop })
    }
}

impl Live {
    /// Ends everything: the capture and the microphone first, then the
    /// viewers told and let go, the sockets, the token and code with the hub.
    fn end(mut self) {
        self.over.store(true, Ordering::Relaxed);
        if let Some(engine) = self.engine.take() {
            engine.stop();
        }
        if let Some(mic) = self.mic.take() {
            (mic.stop)();
        }
        let _ = self.hub.to_rtc.send(ToRtc::Stop);
        if let Some(rtc) = self.rtc.take() {
            let _ = rtc.join();
        }
        if let Some(server) = self.server.take() {
            server.stop();
        }
    }
}

/// The broadcast now, if any, and its state.
#[derive(Default)]
pub struct Broadcaster {
    state: Mutex<State>,
    live: Slot<Live>,
}

/// The engine of the broadcast now, to be called without its lock.
fn engine_now(app: &AppHandle) -> Option<Arc<dyn Engine>> {
    let broadcaster = app.state::<Broadcaster>();
    let live = broadcaster.live.lock();
    live.as_ref()?.engine.clone()
}

/// Lets go of a broadcast on a thread of its own, which quitting waits for.
fn end(app: &AppHandle, live: Option<Live>) {
    if let Some(live) = live {
        app.state::<Broadcaster>().live.end(|| live.end());
    }
}

pub fn state(app: &AppHandle) -> State {
    app.try_state::<Broadcaster>()
        .map(|b| b.state.lock().unwrap().clone())
        .unwrap_or_default()
}

/// Changes the state and shows it everywhere: every window, the menu, the
/// title, the full screen's badge and the viewers' pages.
fn update(app: &AppHandle, change: impl FnOnce(&mut State)) {
    update_if(app, |state| {
        change(state);
        true
    });
}

/// As `update` when `change`, which sees and changes the state under its
/// lock, says it changed it; whether it did.
fn update_if(app: &AppHandle, change: impl FnOnce(&mut State) -> bool) -> bool {
    let now = {
        let broadcaster = app.state::<Broadcaster>();
        let mut state = broadcaster.state.lock().unwrap();
        if !change(&mut state) {
            return false;
        }
        state.serial += 1;
        state.clone()
    };
    let _ = app.emit(STATE_EVENT, &now);
    crate::menu::refresh(app);
    crate::docs::retitle(app);
    follow_full_screen(app);
    tell_viewers(app, &now);
    true
}

/// Tells the viewers' pages whether the broadcast is paused and the microphone on, when it changed.
fn tell_viewers(app: &AppHandle, state: &State) {
    let said = serde_json::json!({
        "paused": state.paused || state.lost,
        "mic": state.mic == "on",
    })
    .to_string();
    let broadcaster = app.state::<Broadcaster>();
    let mut live = broadcaster.live.lock();
    if let Some(live) = live.as_mut().filter(|live| live.said != said) {
        live.said = said.clone();
        let _ = live.hub.to_rtc.send(ToRtc::Say(said));
    }
}

/// Back to off, with `error` as the last error (none when empty).
fn reset(app: &AppHandle, error: String) {
    update(app, |s| {
        *s = State {
            error,
            serial: s.serial,
            ..State::default()
        }
    });
}

/// Whether the broadcast is anything but off, as quitting asks.
#[cfg(target_os = "macos")]
pub fn going(app: &AppHandle) -> bool {
    state(app).stage != Stage::Off
}

/// What a microphone's state says to the viewers and the sound: on unless paused.
fn sound_flows(state: &State) -> bool {
    state.mic == "on" && !state.paused && !state.lost
}

// ---------- the windows ----------

static PANEL_OPENING: AtomicBool = AtomicBool::new(false);

/// Opens the broadcast window, or brings it to the front.
fn show_panel(app: &AppHandle) {
    if let Some(panel) = app.get_webview_window(PANEL) {
        crate::docs::to_front(&panel);
        return;
    }
    // a second press while the window is being made would make another of the same label
    if PANEL_OPENING.swap(true, Ordering::Relaxed) {
        return;
    }
    // made on a thread of its own: making a window in a command or a menu's handler deadlocks on Windows (docs.rs)
    let app = app.clone();
    std::thread::spawn(move || {
        let builder =
            WebviewWindowBuilder::new(&app, PANEL, WebviewUrl::App("broadcast.html".into()))
                .title("화면 방송")
                .inner_size(460.0, 680.0)
                .min_inner_size(380.0, 480.0);
        #[cfg(windows)]
        let builder = crate::docs::windows_webview(builder);
        match builder.build() {
            Ok(panel) => engine::exclude(&panel),
            Err(e) => eprintln!("cannot open the broadcast window: {e}"),
        }
        PANEL_OPENING.store(false, Ordering::Relaxed);
    });
}

static BADGE_OPENING: AtomicBool = AtomicBool::new(false);

/// Shows the badge in a corner while the document window is in full screen and the broadcast on.
pub fn follow_full_screen(app: &AppHandle) {
    let stage = state(app).stage;
    let full = app
        .get_webview_window(crate::docs::MAIN)
        .and_then(|w| w.is_fullscreen().ok())
        .unwrap_or(false);
    let shown = app.get_webview_window(BADGE);
    match (stage == Stage::On && full, shown) {
        // updates come fast: one badge being made at a time
        (true, None) if !BADGE_OPENING.swap(true, Ordering::Relaxed) => {
            let app = app.clone();
            std::thread::spawn(move || {
                let made = open_badge(&app);
                BADGE_OPENING.store(false, Ordering::Relaxed);
                // what it is shown for may have ended while it was being made
                if made {
                    follow_full_screen(&app);
                }
            });
        }
        (false, Some(badge)) => {
            let _ = badge.close();
        }
        _ => {}
    }
}

/// Makes the badge; whether it is there.
fn open_badge(app: &AppHandle) -> bool {
    let Some(main) = app.get_webview_window(crate::docs::MAIN) else {
        return false;
    };
    let (w, h) = (230.0, 48.0);
    let mut builder =
        WebviewWindowBuilder::new(app, BADGE, WebviewUrl::App("broadcast.html?badge".into()))
            .title("방송 중")
            .inner_size(w, h)
            .resizable(false)
            .decorations(false)
            .always_on_top(true)
            .visible_on_all_workspaces(true)
            .skip_taskbar(true)
            .focused(false);
    if let Ok(Some(monitor)) = main.current_monitor() {
        let scale = monitor.scale_factor();
        let at = monitor.position().to_logical::<f64>(scale);
        let size = monitor.size().to_logical::<f64>(scale);
        builder = builder.position(at.x + size.width - w - 16.0, at.y + 16.0);
    }
    #[cfg(windows)]
    let builder = crate::docs::windows_webview(builder);
    match builder.build() {
        Ok(badge) => {
            engine::exclude(&badge);
            true
        }
        Err(e) => {
            eprintln!("cannot open the broadcast badge: {e}");
            false
        }
    }
}

/// Closes the broadcast window and the badge, as the broadcast ends or the
/// document window closes (the app ends only when no window is left).
pub fn close_windows(app: &AppHandle) {
    close(app, &[PANEL, BADGE]);
}

fn close(app: &AppHandle, labels: &[&str]) {
    for label in labels {
        if let Some(window) = app.get_webview_window(label) {
            let _ = window.close();
        }
    }
}

/// Shows the broadcast window for what happened by itself, unless the
/// document window is gone (it would keep the app from ending).
fn show_what_happened(app: &AppHandle) {
    if app.get_webview_window(crate::docs::MAIN).is_some() {
        show_panel(app);
    }
}

// ---------- on and off ----------

/// The menu's 「화면 방송」 and the toolbar's button: off, the broadcast
/// window to start from; starting, cancelled; on, off at once.
pub fn toggle(app: &AppHandle) {
    match state(app).stage {
        Stage::Off => show_panel(app),
        Stage::Starting | Stage::On => stop(app, None),
        Stage::Stopping => {}
    }
}

/// The menu's 「일시 정지」 and its key.
pub fn toggle_pause(app: &AppHandle) {
    let now = state(app);
    if now.stage == Stage::On {
        pause(app, !now.paused);
    }
}

/// The menu's 「방송 제어 창 보기」.
pub fn panel(app: &AppHandle) {
    if state(app).stage != Stage::Off {
        show_panel(app);
    }
}

fn pause(app: &AppHandle, paused: bool) {
    let Some(engine) = engine_now(app) else {
        return;
    };
    engine.black(paused || state(app).lost);
    update(app, |s| s.paused = paused);
    set_sound(app);
}

/// Lets the microphone's sound out or not, as the state says.
fn set_sound(app: &AppHandle) {
    let flows = sound_flows(&state(app));
    if let Some(live) = app.state::<Broadcaster>().live.lock().as_ref() {
        live.sound_on.store(flows, Ordering::Relaxed);
    }
}

/// Stops the broadcast, `why` when it ends by itself, which the broadcast
/// window then shows; the stage goes back to off within STOP_WITHIN whatever is left.
fn stop(app: &AppHandle, why: Option<String>) {
    let broadcaster = app.state::<Broadcaster>();
    // seen and changed under the state's lock, as the start's turning on is (P7 4)
    let mut was = Stage::Off;
    update_if(app, |s| {
        was = s.stage;
        let going = matches!(was, Stage::Starting | Stage::On);
        if going {
            s.stage = Stage::Stopping;
        }
        going
    });
    match was {
        // the start sees it, undoes what it is making and goes back to off
        Stage::Starting => return end(app, broadcaster.live.give_up()),
        Stage::On => end(app, broadcaster.live.give_up()),
        Stage::Off | Stage::Stopping => return,
    }
    let app = app.clone();
    std::thread::spawn(move || {
        let ended = app.state::<Broadcaster>().live.wait_ended(STOP_WITHIN);
        let error = if ended {
            why
        } else {
            Some("방송을 완전히 정리하지 못했습니다. 문제가 계속되면 앱을 다시 켜세요".to_string())
        };
        close(
            &app,
            if error.is_some() {
                &[BADGE]
            } else {
                &[PANEL, BADGE]
            },
        );
        let failed = error.is_some();
        reset(&app, error.unwrap_or_default());
        if failed {
            show_what_happened(&app);
        }
    });
}

/// Ends a broadcast as the app quits, also one being ended already, so that
/// the viewers are told it is over.
pub fn end_on_exit(app: &AppHandle) {
    let Some(broadcaster) = app.try_state::<Broadcaster>() else {
        return;
    };
    end(app, broadcaster.live.give_up());
    broadcaster.live.wait_ended(STOP_WITHIN);
}

/// What an engine told, from its own thread; handled on another, as it
/// takes the broadcast's locks, which the engine's caller may hold.
pub fn happened(app: &AppHandle, what: Happened) {
    let app = app.clone();
    std::thread::spawn(move || told(&app, what));
}

/// What is broadcast is gone: the viewers get a black picture and no sound,
/// and the user hears of it.
fn show_lost(app: &AppHandle) {
    let Some(engine) = engine_now(app) else {
        return;
    };
    engine.black(true);
    set_sound(app);
    show_what_happened(app);
}

fn told(app: &AppHandle, what: Happened) {
    match what {
        Happened::Lost => {
            // kept also while the broadcast still starts, whose end looks at it (`start`)
            if update_if(app, State::lose) {
                show_lost(app);
            }
        }
        Happened::Minimized(minimized) => update(app, |s| s.minimized = minimized),
        Happened::Failed(why) => stop(
            app,
            Some(format!("방송 중 오류가 나 방송을 끝냈습니다. {why}")),
        ),
    }
}

/// The QR code of `text`, as SVG.
fn qr_svg(text: &str) -> String {
    use qrcodegen::{QrCode, QrCodeEcc};
    let Ok(qr) = QrCode::encode_text(text, QrCodeEcc::Medium) else {
        return String::new();
    };
    let size = qr.size();
    let mut path = String::new();
    for y in 0..size {
        for x in 0..size {
            if qr.get_module(x, y) {
                path.push_str(&format!("M{},{}h1v1h-1z", x + 4, y + 4));
            }
        }
    }
    let side = size + 8;
    format!(
        r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {side} {side}" shape-rendering="crispEdges"><rect width="100%" height="100%" fill="#fff"/><path d="{path}" fill="#000"/></svg>"##
    )
}

/// Starts a broadcast of `options` from the window `window`, on a thread of
/// its own; the state follows. Only from off.
fn start(app: &AppHandle, window: Option<WebviewWindow>, options: Options) {
    let turn = {
        let broadcaster = app.state::<Broadcaster>();
        let mut now = broadcaster.state.lock().unwrap();
        if now.stage != Stage::Off {
            return;
        }
        now.stage = Stage::Starting;
        broadcaster.live.begin()
    };
    update(app, |s| {
        s.error.clear();
        s.settings.clear();
        s.notice.clear();
        s.scope = options.target.scope.clone();
    });
    let app = app.clone();
    std::thread::spawn(move || {
        // asked here and not by the window before it starts, so a stop
        // meanwhile finds the broadcast starting (P7 4); before the start's
        // time limit, as the microphone's question waits for the answer
        if permit_screen(&app) {
            return;
        }
        let (done, finished) = mpsc::channel();
        {
            let (app, turn) = (app.clone(), turn.clone());
            std::thread::spawn(move || {
                let _ = done.send(begin(&app, &turn, window, options));
            });
        }
        let broadcaster = app.state::<Broadcaster>();
        let (result, late) = match finished.recv_timeout(START_WITHIN) {
            Ok(result) => (result, false),
            Err(_) => {
                // the start goes on by itself and undoes what it made when it sees this
                end(&app, broadcaster.live.give_up());
                (
                    Err("방송 시작이 10초 안에 끝나지 않았습니다. 다시 시작해 보세요".into()),
                    true,
                )
            }
        };
        // a start stopped on purpose failed for that, which is no error to show
        let result = result.map_err(|e| {
            if late || !turn.is_over() {
                e
            } else {
                String::new()
            }
        });
        match result {
            Ok(()) => {
                // on only while still starting, under the state's lock as a stop is (P7 4)
                let on = update_if(&app, |s| {
                    let on = s.stage == Stage::Starting && !turn.is_over();
                    if on {
                        s.stage = Stage::On;
                    }
                    on
                });
                if on {
                    watch(&app);
                    return;
                }
                // cancelled as it started
                end(&app, broadcaster.live.give_up());
                broadcaster.live.wait_ended(STOP_WITHIN);
                close_windows(&app);
                reset(&app, String::new());
            }
            Err(error) => {
                reset(&app, error);
            }
        }
    });
}

/// Whether 화면 기록 (macOS) is not given, the broadcast then off with what
/// to do; no microphone only leaves the sound out.
fn permit_screen(app: &AppHandle) -> bool {
    if crate::record::permit(true) != Some("screen") {
        return false;
    }
    let (error, settings) = if cfg!(target_os = "macos") {
        (
            "화면 기록 권한이 필요합니다. 시스템 설정 > 개인정보 보호 및 보안 > 화면 및 시스템 오디오 녹음에서 이 앱을 켠 뒤 앱을 다시 실행하세요.",
            "screen",
        )
    } else {
        ("화면을 잡을 권한이 없습니다.", "")
    };
    update(app, |s| {
        *s = State {
            error: error.into(),
            settings: settings.into(),
            serial: s.serial,
            ..State::default()
        }
    });
    true
}

/// The start itself: the sockets, the viewer page and WebRTC, the capture
/// and its encoder, then the microphone; on any failure what was made is undone.
fn begin(
    app: &AppHandle,
    turn: &Turn,
    window: Option<WebviewWindow>,
    options: Options,
) -> Result<(), String> {
    let adapter = engine::adapters()
        .into_iter()
        .find(|a| a.address == options.adapter)
        .ok_or("LAN에 연결되어 있지 않습니다. 네트워크에 연결한 뒤 다시 시작하세요")?;
    let bind = SocketAddr::new(IpAddr::V4(adapter.address), PORT);
    let in_use = |e: std::io::Error| {
        if e.kind() == std::io::ErrorKind::AddrInUse {
            format!(
                "{PORT} 포트를 다른 프로그램이 쓰고 있습니다. 그 프로그램을 닫고 다시 시작하세요"
            )
        } else {
            format!("방송 서버를 열지 못했습니다: {e}")
        }
    };
    let tcp = TcpListener::bind(bind).map_err(in_use)?;
    let udp = UdpSocket::bind(bind).map_err(in_use)?;
    udp.set_nonblocking(true).map_err(in_use)?;
    let subnet = Subnet {
        addr: adapter.address,
        prefix: adapter.prefix,
    };
    let access = Access::new(subnet);
    let url = format!("http://{}:{PORT}/?k={}", adapter.address, access.token);
    let (code, qr) = (access.code.clone(), qr_svg(&url));
    let (to_rtc, inbox) = mpsc::channel();
    let hub = Arc::new(Hub {
        app: app.clone(),
        access: Mutex::new(access),
        udp: bind,
        provider: Arc::new(str0m::crypto::from_feature_flags()),
        to_rtc: to_rtc.clone(),
        next: AtomicU32::new(1),
    });
    let want_key = Arc::new(AtomicBool::new(false));
    let rtc = {
        let (app, want_key) = (app.clone(), want_key.clone());
        std::thread::spawn(move || {
            rtc::run(udp, subnet, inbox, |told| match told {
                FromRtc::Joined(id) => update(&app, |s| s.joined(id)),
                FromRtc::Left(id) => update(&app, |s| s.viewers.retain(|v| v.id != id)),
                FromRtc::WantsKey => want_key.store(true, Ordering::Relaxed),
            })
        })
    };
    let sound_on = Arc::new(AtomicBool::new(false));
    let mut live = Live {
        hub: hub.clone(),
        engine: None,
        mic: None,
        sound_on: sound_on.clone(),
        server: None,
        rtc: Some(rtc),
        over: Arc::new(AtomicBool::new(false)),
        adapter: adapter.address,
        started: Instant::now(),
        said: String::new(),
        _lit: Lit::keep(),
    };
    let made = (|| {
        live.server = Some(http::serve(tcp, hub.clone())?);
        if turn.is_over() {
            return Err("방송 시작을 멈췄습니다".to_string());
        }
        let out = Out {
            to_rtc: to_rtc.clone(),
            want_key,
            app: app.clone(),
        };
        live.engine = Some(engine::start(
            window.as_ref(),
            &options.target,
            options.quality,
            out,
        )?);
        // no microphone, or not allowed: the broadcast goes on without sound (owner, 결정 12)
        let mic = match Mic::open(to_rtc.clone(), sound_on.clone(), live.started.elapsed()) {
            Ok(mic) => {
                live.mic = Some(mic);
                "on"
            }
            Err(why) => {
                eprintln!("the broadcast goes on without the microphone: {why}");
                "none"
            }
        };
        Ok::<_, String>(mic)
    })();
    let mic = match made {
        Ok(mic) => mic,
        Err(why) => {
            live.end();
            return Err(why);
        }
    };
    if let Err(live) = app.state::<Broadcaster>().live.put(turn, live) {
        // given up on while it started (10 seconds past, or stopped)
        live.end();
        return Err("방송 시작을 멈췄습니다".into());
    }
    update_if(app, |s| {
        if turn.is_over() {
            return false;
        }
        s.address = format!("http://{}:{PORT}/", adapter.address);
        s.url = url;
        s.code = code;
        s.qr = qr;
        s.mic = mic.into();
        s.public_network = adapter.public;
        if mic == "none" {
            s.notice = "마이크를 찾지 못했거나 마이크 권한이 없어 소리 없이 방송합니다".into();
        }
        true
    });
    set_sound(app);
    if state(app).lost {
        show_lost(app);
    }
    Ok(())
}

/// While the broadcast is on: the adapter still there, the microphone still
/// heard, and someone come within the first minute.
fn watch(app: &AppHandle) {
    let Some((over, adapter, started)) = app
        .state::<Broadcaster>()
        .live
        .lock()
        .as_ref()
        .map(|l| (l.over.clone(), l.adapter, l.started))
    else {
        return;
    };
    let app = app.clone();
    std::thread::spawn(move || {
        while !over.load(Ordering::Relaxed) {
            std::thread::sleep(WATCH_EVERY);
            if over.load(Ordering::Relaxed) {
                return;
            }
            if !engine::adapters().iter().any(|a| a.address == adapter) {
                stop(
                    &app,
                    Some("네트워크 연결이 바뀌어 방송을 끝냈습니다".into()),
                );
                return;
            }
            look_after_mic(&app);
            if state(&app).nobody_came(started.elapsed()) {
                update(&app, |s| s.nobody = true);
            }
        }
    });
}

/// The microphone is opened by one at a time: the start's watch, or the user's press.
static MIC_OPENING: Mutex<()> = Mutex::new(());

/// Opens a microphone gone silent once more, which one plugged in again or
/// another default needs, and tells of one that does not come back.
fn look_after_mic(app: &AppHandle) {
    let _opening = MIC_OPENING.lock().unwrap();
    let ear = {
        let broadcaster = app.state::<Broadcaster>();
        let live = broadcaster.live.lock();
        let mic = live.as_ref().and_then(|live| live.mic.as_ref());
        mic.map(|mic| mic.sound.ear(Instant::now()))
    };
    let gone = match ear {
        None | Some(Ear::Hears) => false,
        Some(Ear::Silent) => open_mic(app).is_err(),
        Some(Ear::Gone) => true,
    };
    if gone {
        close_mic(app);
        update_if(app, |s| {
            let on = s.stage == Stage::On;
            if on {
                s.mic = "none".into();
                s.notice = "마이크 소리가 끊겨 소리 없이 방송합니다. 마이크를 연결한 뒤 「마이크 켜기」를 누르세요".into();
            }
            on
        });
        set_sound(app);
    }
}

/// Lets go of the broadcast's microphone, not under the lock, as it waits for the system.
fn close_mic(app: &AppHandle) {
    let mic = {
        let broadcaster = app.state::<Broadcaster>();
        let mut live = broadcaster.live.lock();
        live.as_mut().and_then(|live| live.mic.take())
    };
    if let Some(mic) = mic {
        (mic.stop)();
    }
}

/// Opens the microphone anew for the broadcast now, in place of the one before.
fn open_mic(app: &AppHandle) -> Result<(), String> {
    close_mic(app);
    let broadcaster = app.state::<Broadcaster>();
    let (over, to_rtc, sound_on, started) = {
        let live = broadcaster.live.lock();
        let live = live.as_ref().ok_or("방송하고 있지 않습니다")?;
        (
            live.over.clone(),
            live.hub.to_rtc.clone(),
            live.sound_on.clone(),
            live.started,
        )
    };
    let mic = Mic::open(to_rtc, sound_on, started.elapsed())?;
    let mut live = broadcaster.live.lock();
    if let Some(live) = live.as_mut().filter(|live| Arc::ptr_eq(&live.over, &over)) {
        live.mic = Some(mic);
        return Ok(());
    }
    // the broadcast ended meanwhile
    drop(live);
    (mic.stop)();
    Err("방송이 끝났습니다".into())
}

// ---------- commands ----------

/// The state now, for a window or tab that has just started.
#[tauri::command]
pub fn broadcast_status(app: AppHandle) -> State {
    state(&app)
}

/// What the broadcast window offers before the start.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Choices {
    monitors: Vec<Monitor>,
    /// The monitor the document window is on.
    current_monitor: String,
    adapters: Vec<Adapter>,
    qualities: [Quality; 4],
    /// The one of them picked last.
    quality: Quality,
}

#[tauri::command]
pub async fn broadcast_choices(app: AppHandle) -> Choices {
    let main = app.get_webview_window(crate::docs::MAIN);
    Choices {
        monitors: engine::monitors(),
        current_monitor: main.map(|w| engine::monitor_of(&w)).unwrap_or_default(),
        adapters: engine::adapters(),
        qualities: Quality::OFFERED,
        quality: Quality::last(&app),
    }
}

/// A small picture of `target` for the start (ARCHITECTURE 「시작 확인」), as
/// the bytes of RGBA of `PREVIEW`, or why there is none.
#[tauri::command]
pub async fn broadcast_preview(app: AppHandle, target: Target) -> Result<Response, String> {
    let window = app.get_webview_window(crate::docs::MAIN);
    tauri::async_runtime::spawn_blocking(move || engine::preview(window.as_ref(), &target))
        .await
        .map_err(|e| e.to_string())?
        .map(Response::new)
}

#[tauri::command]
pub fn broadcast_toggle(app: AppHandle) {
    toggle(&app);
}

/// Ctrl+Shift+H, which the pages take on Windows, where the web view keeps
/// it from the menu (src/platform/os.ts).
#[tauri::command]
pub fn broadcast_toggle_pause(app: AppHandle) {
    toggle_pause(&app);
}

#[tauri::command]
pub fn broadcast_start(app: AppHandle, options: Options) {
    let quality = serde_json::json!(options.quality);
    if let Err(e) = app.state::<Store>().put_app(QUALITY_SETTING, quality) {
        eprintln!("cannot keep the broadcast's quality: {e}");
    }
    let window = app.get_webview_window(crate::docs::MAIN);
    start(&app, window, options);
}

#[tauri::command]
pub fn broadcast_stop(app: AppHandle) {
    stop(&app, None);
}

#[tauri::command]
pub fn broadcast_pause(app: AppHandle, paused: bool) {
    if state(&app).stage == Stage::On {
        pause(&app, paused);
    }
}

/// The microphone on or off; on again tries to open it when there was none.
#[tauri::command]
pub async fn broadcast_mic(app: AppHandle, on: bool) {
    // a press while the one before still opens it finds it open
    let _opening = MIC_OPENING.lock().unwrap();
    let now = state(&app);
    if now.stage != Stage::On {
        return;
    }
    if on && now.mic == "none" {
        match open_mic(&app) {
            Ok(()) => update(&app, |s| {
                s.mic = "on".into();
                s.notice.clear();
            }),
            Err(why) => update(&app, |s| {
                s.notice = format!("마이크를 켜지 못했습니다. {why}")
            }),
        }
    } else if now.mic != "none" {
        update(&app, |s| s.mic = if on { "on" } else { "off" }.into());
    }
    set_sound(&app);
}

#[tauri::command]
pub fn broadcast_kick(app: AppHandle, id: u32) {
    if let Some(live) = app.state::<Broadcaster>().live.lock().as_ref() {
        let _ = live.hub.to_rtc.send(ToRtc::Kick(id));
    }
}

/// Another window or monitor, after the one broadcast went away.
#[tauri::command]
pub async fn broadcast_retarget(app: AppHandle, target: Target) -> Result<(), String> {
    // not under the broadcast's lock: the viewers coming and going, a pause and the end take it
    let engine = engine_now(&app).ok_or("방송하고 있지 않습니다")?;
    engine.retarget(&target)?;
    engine.black(state(&app).paused);
    update_if(&app, |s| {
        let on = s.stage == Stage::On;
        if on {
            s.lost = false;
            s.minimized = false;
            s.scope = target.scope.clone();
        }
        on
    });
    set_sound(&app);
    Ok(())
}

/// Opens the system's settings: "network" for the network's profile, else
/// the recording's "mic" or "screen".
#[tauri::command]
pub fn broadcast_open_settings(what: String) {
    if what == "network" {
        engine::open_network_settings();
    } else {
        crate::record::rec_open_settings(what);
    }
}

/// The last error or note read and closed.
#[tauri::command]
pub fn broadcast_dismiss(app: AppHandle) {
    update(&app, |s| {
        s.error.clear();
        s.notice.clear();
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn what_is_gone_while_the_broadcast_starts_is_kept() {
        let mut state = State {
            stage: Stage::Starting,
            ..Default::default()
        };
        assert!(state.lose() && state.lost);
        // one told late, once the broadcast is over
        let mut off = State::default();
        assert!(!off.lose() && !off.lost);
    }

    #[test]
    fn nobody_came_is_not_said_once_someone_did() {
        let mut state = State::default();
        assert!(!state.nobody_came(NOBODY_FOR / 2));
        assert!(state.nobody_came(NOBODY_FOR));
        state.viewers.push(Viewer {
            id: 7,
            address: "192.168.0.7".into(),
            since: 0,
            watching: false,
        });
        state.joined(7);
        assert!(state.viewers[0].watching);
        state.viewers.clear();
        assert!(!state.nobody_came(NOBODY_FOR * 9));
    }
}
