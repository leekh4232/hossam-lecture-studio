//! Video recording (DESIGN 「녹화」, ARCHITECTURE 「녹화」): the app's window
//! or the screen it is on, the microphone and the system's sound, into an MP4
//! for YouTube, with only the system's encoders. The window's page drives it
//! (src/shell/record.ts): it asks where to record, counts 3·2·1, then `go`;
//! this side starts the system's capture (mac.rs, win.rs), mixes the sound
//! (mixer.rs), keeps an eye on the disk and ends the file (mp4.rs).

#[cfg(any(windows, test))]
mod clock;
pub mod convert;
pub mod info;
pub mod loudness;
pub mod mixer;
pub mod mp4;
mod one;
pub mod quality;
pub mod tape;

#[cfg(target_os = "macos")]
pub(crate) mod mac;
#[cfg(target_os = "macos")]
use mac as engine;
#[cfg(windows)]
pub(crate) mod win;
#[cfg(windows)]
use win as engine;

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU32, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, WebviewWindow};

use crate::awake::Lit;
use crate::docs::MAIN;
use mixer::{Mixer, Sound};
use one::One;
use quality::{Computer, Quality, Recommended};

/// Space a recording leaves on its disk: below it the recording ends, kept.
pub const DISK_LEFT: u64 = 500 * 1024 * 1024;
/// How often the disk and the microphone are looked at.
const WATCH_EVERY: Duration = Duration::from_millis(500);
/// How long a microphone may give nothing, silence being something, before
/// it is taken for gone and opened anew (tape.rs, the engines and the broadcast too).
pub const LOST: Duration = Duration::from_secs(3);
/// How long it is waited before one that could not be opened is tried again.
pub const AGAIN: Duration = Duration::from_secs(2);
/// How long after `go` a picture may still show the count down, which the page
/// has taken away but the system not yet from the screen.
const SETTLE: Duration = Duration::from_millis(100);
/// How long a picture taken by then may take to come.
const ARRIVE: Duration = Duration::from_millis(200);

/// What a meter is given each run of samples of its source, how many to a
/// frame and their rate (mac.rs, win.rs).
pub type Heard = Box<dyn Fn(&[f32], usize, u32) + Send + Sync>;
/// A source open apart from a recording, as for a meter (class.rs too).
pub use engine::{meter as open, Meter};

/// Why a source cannot be heard: a word or two for its meter, and in full.
#[derive(Debug, Default, Serialize, Deserialize)]
pub struct Unheard {
    pub short: String,
    pub why: String,
}

/// Where a recording is, as the menu shows it.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Default, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum Phase {
    #[default]
    Idle,
    /// Capturing, before the count down ends: nothing is written yet.
    Ready,
    Recording,
    Paused,
    /// Its file is being closed.
    Ending,
}

/// What the system has for recording, as 설정 and the start show it.
#[derive(Clone, Debug, Default, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Probe {
    pub supported: bool,
    /// Why not, when not.
    #[serde(default)]
    pub reason: String,
    #[serde(default)]
    pub os: String,
    /// granted, ask, denied or restricted.
    pub screen: String,
    pub mic: String,
    pub hardware: bool,
    pub mics: Vec<Device>,
    #[serde(default)]
    pub default_mic: String,
}

#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Device {
    pub id: String,
    pub name: String,
}

/// A recording as 설정 「녹화」 and the start choose it.
#[derive(Clone, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Options {
    /// The folder to save in; none for the system's 동영상 folder.
    pub folder: Option<String>,
    /// "window" or "display".
    pub scope: String,
    pub quality: Quality,
    pub mic_id: String,
    #[serde(flatten)]
    pub sound: Sound,
    /// The file's name without its .mp4, fit for both systems (src/shell/record.ts `fileName`).
    pub name: String,
    /// The automatic run's: a test pattern and two tones (test-driver builds only).
    #[serde(default)]
    pub synthetic: bool,
}

/// What a capture is given to start.
#[cfg_attr(windows, derive(Default))]
pub struct Config {
    pub path: PathBuf,
    pub scope: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub video_bitrate: u32,
    /// macOS's; Windows' AAC takes its own (win.rs AAC_BYTES_PER_SECOND).
    #[cfg_attr(windows, allow(dead_code))]
    pub audio_bitrate: u32,
    pub mic: bool,
    pub mic_id: String,
    pub system: bool,
    /// The automatic run's test pattern and tones, which only macOS has.
    #[cfg_attr(windows, allow(dead_code))]
    pub synthetic: bool,
}

/// The sound of a recording on its way to the file: what the capture hears
/// goes in, the mix comes out (each system's capture writes it).
pub struct Shared {
    mixer: Mutex<Mixer>,
    /// The microphone's loudest sample since the meter last read it (f32 bits).
    peak: AtomicU32,
    /// The system's sound's, since the window of the recording last read it (f32 bits).
    system_peak: AtomicU32,
    /// Which sources are on.
    sound: Sound,
    /// Ended by itself (the capture failed): why.
    pub failed: Mutex<Option<String>>,
    /// When the microphone last gave something, also before `go` and while
    /// paused; none while there has been none.
    mic_at: Mutex<Option<Instant>>,
    /// The sources on that this computer had no device for as the recording began.
    missing: Mutex<Vec<Source>>,
}

/// Which source a capture hears.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Source {
    Mic,
    System,
}

impl Shared {
    fn new(sound: Sound) -> Self {
        Self {
            mixer: Mutex::new(Mixer::new(sound)),
            peak: AtomicU32::new(0),
            system_peak: AtomicU32::new(0),
            sound,
            failed: Mutex::new(None),
            mic_at: Mutex::new(Some(Instant::now())),
            missing: Mutex::new(Vec::new()),
        }
    }

    /// The microphone gave something, whether it is written or not.
    pub fn mic_alive(&self) {
        *self.mic_at.lock().unwrap() = Some(Instant::now());
    }

    /// `source` has no device now; the recording goes on without it, and
    /// hears it should one come.
    pub fn is_missing(&self, source: Source) {
        if source == Source::Mic {
            *self.mic_at.lock().unwrap() = None;
        }
        self.missing.lock().unwrap().push(source);
    }

    /// Samples of `source` (`channels` to a frame, at `rate`) from frame `pos` of the time line.
    pub fn hear(&self, source: Source, samples: &[f32], channels: usize, rate: u32, pos: i64) {
        let want = match source {
            Source::Mic => 1,
            Source::System => 2,
        };
        let samples = convert::to_48k(&convert::channels(samples, channels, want), want, rate);
        let mut mixer = self.mixer.lock().unwrap();
        let (heard, kept) = match source {
            Source::Mic => {
                mixer.push_mic(pos, &samples);
                (mixer.take_peak(), &self.peak)
            }
            Source::System => {
                mixer.push_system(pos, &samples);
                (mixer.take_system_peak(), &self.system_peak)
            }
        };
        keep_loudest(kept, heard);
    }

    /// The mix up to a little before frame `now`, to be written.
    pub fn mixed(&self, now: i64) -> Option<(i64, Vec<f32>)> {
        self.mixer.lock().unwrap().pull(now)
    }

    /// The rest of the mix, as the recording ends at frame `now`.
    pub fn flush(&self, now: i64) -> Option<(i64, Vec<f32>)> {
        self.mixer.lock().unwrap().flush(now)
    }

    pub fn fail(&self, why: String) {
        self.failed.lock().unwrap().get_or_insert(why);
    }
}

/// Keeps `heard` in `kept` (f32 bits) when it is louder.
fn keep_loudest(kept: &AtomicU32, heard: f32) {
    let peak = heard.max(f32::from_bits(kept.load(Ordering::Relaxed)));
    kept.store(peak.to_bits(), Ordering::Relaxed);
}

/// A capture running: what each system's does.
pub trait Capture: Send {
    fn go(&mut self);
    fn pause(&mut self);
    fn resume(&mut self);
    /// Ends the capture and the file; why the file is not whole, if it is not
    /// (why the capture ended by itself is in `Shared::failed`).
    fn stop(self: Box<Self>) -> Result<(), String>;
}

struct Session {
    capture: Box<dyn Capture>,
    shared: Arc<Shared>,
    path: PathBuf,
    /// Set as the session ends, so its watch ends too.
    over: Arc<AtomicBool>,
    _lit: Lit,
}

/// A source open for a meter, and its loudest sample since last read (f32 bits).
struct Metered {
    peak: Arc<AtomicU32>,
    _open: engine::Meter,
}

/// The sources open for the meters of 설정 and 「녹화 범위」, by `Source`.
#[derive(Default)]
struct Meters {
    open: [Option<Metered>; 2],
    /// Counts the stops, so that a source still opening at one is not kept.
    stops: u64,
}

/// The recording now, if any, and where it is.
#[derive(Default)]
pub struct Recorder {
    session: One<Session>,
    phase: Mutex<Phase>,
    /// What the last one the user ended became, for a page that did not see it end (`rec_closed`).
    last: Mutex<Option<Ended>>,
    meters: Mutex<Meters>,
    /// Where the window of the recording was moved to, until it closes (info.rs).
    info_at: Mutex<Option<(f64, f64)>>,
}

/// Where the recording is now.
pub fn phase(app: &AppHandle) -> Phase {
    app.try_state::<Recorder>()
        .map(|r| *r.phase.lock().unwrap())
        .unwrap_or_default()
}

fn set_phase(app: &AppHandle, phase: Phase) {
    *app.state::<Recorder>().phase.lock().unwrap() = phase;
    crate::menu::refresh(app);
}

/// What 설정 「녹화」 and the start show: the system, the recommended quality and the default folder.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Info {
    #[serde(flatten)]
    probe: Probe,
    recommended: Recommended,
    qualities: Vec<quality::Offered>,
    default_folder: String,
    phase: Phase,
}

#[tauri::command]
pub async fn rec_info(app: AppHandle, window: WebviewWindow) -> Info {
    let probe = engine::probe();
    let screen_height = window
        .current_monitor()
        .ok()
        .flatten()
        .map(|monitor| monitor.size().height)
        .unwrap_or(1080);
    let cpus = std::thread::available_parallelism()
        .map(|n| n.get() as u32)
        .unwrap_or(4);
    let recommended = quality::recommend(Computer {
        hardware: probe.hardware,
        screen_height,
        cpus,
    });
    Info {
        default_folder: default_folder(&app).display().to_string(),
        phase: phase(&app),
        probe,
        recommended,
        qualities: quality::offered(),
    }
}

pub fn default_folder(app: &AppHandle) -> PathBuf {
    app.path()
        .video_dir()
        .or_else(|_| app.path().home_dir())
        .unwrap_or_default()
}

/// Asks the system for what a recording needs (화면 기록 on macOS, the
/// microphone when it is on); the first that is not given: "screen" or "mic".
/// The automatic run's synthetic recording needs nothing and asks nothing.
#[tauri::command]
pub async fn rec_permit(mic: bool, synthetic: bool) -> Option<&'static str> {
    if cfg!(feature = "test-driver") && synthetic {
        return None;
    }
    permit(mic)
}

/// As `rec_permit`, for the broadcast's start, which asks the same.
pub fn permit(mic: bool) -> Option<&'static str> {
    engine::permit(mic)
}

/// Opens the system's settings for "screen" or "mic".
#[tauri::command]
pub fn rec_open_settings(what: String) {
    engine::open_settings(&what);
}

/// Starts capturing for a recording of `options`, writing nothing before
/// `rec_go`; the sources it goes on without, as this computer has no device for them.
#[tauri::command]
pub async fn rec_start(
    app: AppHandle,
    window: WebviewWindow,
    options: Options,
) -> Result<Vec<Source>, String> {
    let recorder = app.state::<Recorder>();
    recorder.session.begin()?;
    recorder.last.lock().unwrap().take();
    let opened = open_session(&app, &window, options);
    let (session, answer) = match opened {
        Ok(session) => {
            let missing = session.shared.missing.lock().unwrap().clone();
            (Some(session), Ok(missing))
        }
        Err(why) => (None, Err(why)),
    };
    let failed = session
        .as_ref()
        .map(|session| (session.shared.clone(), session.over.clone()));
    recorder.session.opened(session);
    if let Some((shared, over)) = failed {
        set_phase(&app, Phase::Ready);
        // one that failed while it was still being opened had nothing to end then
        if shared.failed.lock().unwrap().is_some() {
            failed_by_itself(&app);
        }
        watch(app.clone(), shared, over);
    }
    answer
}

fn open_session(
    app: &AppHandle,
    window: &WebviewWindow,
    options: Options,
) -> Result<Session, String> {
    stop_meters(app);
    let folder = options
        .folder
        .clone()
        .filter(|f| !f.is_empty())
        .map(PathBuf::from)
        .unwrap_or_else(|| default_folder(app));
    std::fs::create_dir_all(&folder).map_err(|e| format!("저장 폴더를 만들 수 없습니다: {e}"))?;
    if free_space(&folder).is_some_and(|free| free < DISK_LEFT * 2) {
        return Err("저장 폴더의 디스크 공간이 1GB보다 적어 녹화할 수 없습니다".into());
    }
    let path = unused(&folder, &options.name, &[]);
    let synthetic = cfg!(feature = "test-driver") && options.synthetic;
    // the synthetic recording takes the window's size, without asking the system what is on screen
    let (source_w, source_h) = if synthetic {
        let size = window.inner_size().map_err(|e| e.to_string())?;
        (size.width, size.height)
    } else {
        engine::source_size(window, &options.scope)?
    };
    let (width, height) = quality::fit(source_w, source_h, options.quality);
    let config = Config {
        path: path.clone(),
        scope: options.scope.clone(),
        width,
        height,
        fps: options.quality.fps,
        video_bitrate: options.quality.video_bitrate(),
        audio_bitrate: quality::AUDIO_BITRATE,
        mic: options.sound.mic_on,
        mic_id: options.mic_id.clone(),
        system: options.sound.system_on,
        synthetic,
    };
    let shared = Arc::new(Shared::new(options.sound));
    // the window of the recording opens first, so that macOS's capture finds it to leave out
    info::open(app, window);
    let capture =
        engine::start(window, config, shared.clone()).inspect_err(|_| info::close(app))?;
    Ok(Session {
        capture,
        shared,
        path,
        over: Arc::new(AtomicBool::new(false)),
        _lit: Lit::keep(),
    })
}

/// The count down ended, and the page is drawn without it: the file starts
/// now, its first picture the first without the count (win.rs, Recorder.swift `clean`).
#[tauri::command]
pub fn rec_go(app: AppHandle) -> Result<(), String> {
    let went = app.state::<Recorder>().session.with(|s| s.capture.go());
    // it ended by itself during the count, which `rec-ended` tells
    went.ok_or("녹화가 시작되기 전에 끝났습니다")?;
    set_phase(&app, Phase::Recording);
    Ok(())
}

#[tauri::command]
pub fn rec_pause(app: AppHandle, paused: bool) {
    let turned = app.state::<Recorder>().session.with(|session| {
        if paused {
            session.capture.pause();
            Phase::Paused
        } else {
            session.capture.resume();
            Phase::Recording
        }
    });
    if let Some(phase) = turned {
        set_phase(&app, phase);
    }
}

/// What a recording ended as: the file, kept unless it had nothing, and what the user is to know of it.
#[derive(Clone, Serialize)]
pub struct Ended {
    path: Option<String>,
    error: Option<String>,
}

/// Ends the recording and its file; none when it is ending by itself, which `rec-ended` tells.
#[tauri::command]
pub async fn rec_stop(app: AppHandle) -> Option<Ended> {
    end(&app, None, false)
}

/// What the recording being ended became, once its file is closed, for a page
/// read anew meanwhile, which `rec_stop` no longer answers; none when it ended
/// by itself, which `rec-ended` tells.
#[tauri::command(async)]
pub fn rec_closed(app: AppHandle) -> Option<Ended> {
    let recorder = app.state::<Recorder>();
    recorder.session.wait_closed();
    let last = recorder.last.lock().unwrap().take();
    last
}

/// Ends the recording, `why` when the app does; the window is told as one
/// ending `by_itself` begins to (`rec-ending`).
fn end(app: &AppHandle, why: Option<&str>, by_itself: bool) -> Option<Ended> {
    let recorder = app.state::<Recorder>();
    let session = recorder.session.close()?;
    *recorder.phase.lock().unwrap() = Phase::Ending;
    if by_itself {
        let _ = app.emit_to(MAIN, "rec-ending", ());
    }
    session.over.store(true, Ordering::Relaxed);
    let closed = session.capture.stop();
    info::close(app);
    let failed = session.shared.failed.lock().unwrap().take();
    // a file with nothing in it is not kept
    let kept = std::fs::metadata(&session.path).is_ok_and(|m| m.len() > 0);
    if !kept {
        let _ = std::fs::remove_file(&session.path);
    } else if let Err(e) = mp4::fast_start(&session.path) {
        eprintln!("cannot move the index of {}: {e}", session.path.display());
    }
    let ended = Ended {
        path: kept.then(|| session.path.display().to_string()),
        error: told(why.map(str::to_string).or(failed), closed.err(), kept),
    };
    if !by_itself {
        *recorder.last.lock().unwrap() = Some(ended.clone());
    }
    *recorder.phase.lock().unwrap() = Phase::Idle;
    recorder.session.closed();
    // only now: it waits for the main thread, which waits for the file as the app quits
    crate::menu::refresh(app);
    Some(ended)
}

/// What the user is told of a recording that ended for `why` by itself, and
/// whose file is not whole for `broken`: saved is said only of a whole one.
fn told(why: Option<String>, broken: Option<String>, kept: bool) -> Option<String> {
    match (why, broken) {
        (Some(why), Some(broken)) if !why.contains(&broken) => Some(format!("{why}. {broken}")),
        (Some(why), None) if kept => Some(format!("{why}. 그때까지 녹화한 파일은 저장했습니다")),
        (why, broken) => why.or(broken),
    }
}

/// Ends the recording as the app quits, so that its file is whole, also one
/// whose file is being closed already.
pub fn end_on_exit(app: &AppHandle) {
    if let Some(recorder) = app.try_state::<Recorder>() {
        stop_meters(app);
        end(app, None, false);
        recorder.session.wait_closed();
    }
}

/// Ends the recording by itself, for `why` or what the capture failed for, and tells the window once it has (`rec-ended`).
fn end_by_itself(app: &AppHandle, why: Option<&str>) {
    if let Some(ended) = end(app, why, true) {
        let _ = app.emit_to(MAIN, "rec-ended", ended);
    }
}

/// A capture that failed on its own ends the recording.
pub fn failed_by_itself(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || end_by_itself(&app, None));
}

/// Shows the file `path` in Finder or Explorer.
#[tauri::command]
pub fn rec_reveal(path: String) {
    let path = PathBuf::from(path);
    // only the path is quoted: `arg` would quote `/select,` with it for the spaces
    // of the file's name, and Explorer would then open Documents instead
    #[cfg(windows)]
    let result = {
        use std::os::windows::process::CommandExt;
        std::process::Command::new("explorer")
            .raw_arg(format!("/select,\"{}\"", path.display()))
            .spawn()
    };
    #[cfg(not(windows))]
    let result = if cfg!(target_os = "macos") {
        std::process::Command::new("open")
            .arg("-R")
            .arg(&path)
            .spawn()
    } else {
        std::process::Command::new("xdg-open")
            .arg(path.parent().unwrap_or(&path))
            .spawn()
    };
    if let Err(e) = result {
        eprintln!("cannot show {}: {e}", path.display());
    }
}

/// The folder 설정 「녹화」 saves in, picked.
#[tauri::command]
pub async fn rec_pick_folder(app: AppHandle, now: Option<String>) -> Option<String> {
    use tauri_plugin_dialog::DialogExt;
    let mut dialog = app.dialog().file().set_title("녹화 저장 폴더");
    if let Some(now) = now.filter(|n| !n.is_empty()) {
        dialog = dialog.set_directory(now);
    }
    dialog
        .blocking_pick_folder()
        .and_then(|f| f.into_path().ok())
        .map(|p| p.display().to_string())
}

/// Opens `source` (microphone `id`) for a meter at `volume`, until
/// `rec_meter_stop`; nothing of what it hears is kept but the loudest sample.
#[tauri::command]
pub async fn rec_meter(
    app: AppHandle,
    source: Source,
    id: String,
    volume: f32,
) -> Result<(), Unheard> {
    let recorder = app.state::<Recorder>();
    // closed before it is opened anew, and never under the lock, which `rec_levels` takes
    let (before, stops) = {
        let mut meters = recorder.meters.lock().unwrap();
        (meters.open[source as usize].take(), meters.stops)
    };
    drop(before);
    let peak = Arc::new(AtomicU32::new(0));
    let heard = peak.clone();
    let open = engine::meter(
        source,
        &id,
        Box::new(move |samples: &[f32], _, _| keep_loudest(&heard, mixer::peak(samples, volume))),
    )?;
    let metered = Metered { peak, _open: open };
    let unwanted = {
        let mut meters = recorder.meters.lock().unwrap();
        if meters.stops == stops {
            meters.open[source as usize].replace(metered)
        } else {
            Some(metered)
        }
    };
    drop(unwanted);
    Ok(())
}

/// Closes the meters' sources; they are let go of once it returns.
#[tauri::command]
pub async fn rec_meter_stop(app: AppHandle) {
    stop_meters(&app);
}

fn stop_meters(app: &AppHandle) {
    let recorder = app.state::<Recorder>();
    let open = {
        let mut meters = recorder.meters.lock().unwrap();
        meters.stops += 1;
        std::mem::take(&mut meters.open)
    };
    drop(open);
}

/// How loud each source came in since it was last read, 0 to 1 (and over,
/// as clipped), for the window of the recording and the meters before it.
#[derive(Serialize)]
pub struct Levels {
    mic: Option<f32>,
    system: Option<f32>,
}

/// Of the recording while there is one, none for a source off; else of the
/// sources open for a meter (`rec_meter`).
#[tauri::command]
pub fn rec_levels(app: AppHandle) -> Levels {
    let recorder = app.state::<Recorder>();
    let take = |peak: &AtomicU32| f32::from_bits(peak.swap(0, Ordering::Relaxed));
    let recorded = recorder.session.with(|session| {
        let shared = &session.shared;
        Levels {
            mic: shared.sound.mic_on.then(|| take(&shared.peak)),
            system: shared.sound.system_on.then(|| take(&shared.system_peak)),
        }
    });
    recorded.unwrap_or_else(|| {
        let meters = recorder.meters.lock().unwrap();
        let of = |source: Source| meters.open[source as usize].as_ref().map(|m| take(&m.peak));
        Levels {
            mic: of(Source::Mic),
            system: of(Source::System),
        }
    })
}

/// `name`.mp4 in `folder`, with (2), (3) … when it is taken, or the same name
/// with one of `beside`'s extensions is (counted in record.ts `AFTER_NAME`).
pub fn unused(folder: &Path, name: &str, beside: &[&str]) -> PathBuf {
    let mut path = folder.join(format!("{name}.mp4"));
    let mut n = 2;
    while path.exists() || beside.iter().any(|ext| path.with_extension(ext).exists()) {
        path = folder.join(format!("{name} ({n}).mp4"));
        n += 1;
    }
    path
}

/// Whether the microphone is gone, told once each time that changes. Gone is
/// seen at two looks in a row, as after a sleep it was not heard for long either.
struct MicWatch {
    gone: bool,
    looks: u32,
}

impl MicWatch {
    fn look(&mut self, silent: Duration) -> Option<bool> {
        self.looks = if silent > LOST { self.looks + 1 } else { 0 };
        let gone = self.looks >= 2 || (self.gone && self.looks > 0);
        (gone != std::mem::replace(&mut self.gone, gone)).then_some(gone)
    }
}

/// Looks after a recording: tells the window when its microphone is gone and
/// back (`rec-mic`), which the engines open anew, and ends it, keeping what
/// it has, when its disk runs short.
fn watch(app: AppHandle, shared: Arc<Shared>, over: Arc<AtomicBool>) {
    let folder = app
        .state::<Recorder>()
        .session
        .with(|s| s.path.parent().map_or_else(PathBuf::new, Path::to_path_buf));
    let Some(folder) = folder else { return };
    std::thread::spawn(move || {
        let mut mic = MicWatch {
            // told as the recording began
            gone: shared.missing.lock().unwrap().contains(&Source::Mic),
            looks: 0,
        };
        loop {
            std::thread::sleep(WATCH_EVERY);
            if over.load(Ordering::Relaxed) {
                return;
            }
            if shared.sound.mic_on {
                let at = *shared.mic_at.lock().unwrap();
                let silent = at.map_or(Duration::MAX, |at| at.elapsed());
                if let Some(gone) = mic.look(silent) {
                    let _ = app.emit_to(MAIN, "rec-mic", gone);
                }
            }
            if free_space(&folder).is_some_and(|free| free < DISK_LEFT) {
                return end_by_itself(&app, Some("디스크 공간이 500MB보다 적어 녹화를 끝냈습니다"));
            }
        }
    });
}

/// Bytes free on the disk of `folder`.
#[cfg(unix)]
pub fn free_space(folder: &Path) -> Option<u64> {
    use std::os::unix::ffi::OsStrExt;
    let path = std::ffi::CString::new(folder.as_os_str().as_bytes()).ok()?;
    let mut stat: libc::statvfs = unsafe { std::mem::zeroed() };
    (unsafe { libc::statvfs(path.as_ptr(), &mut stat) } == 0)
        .then(|| stat.f_bavail as u64 * stat.f_frsize as u64)
}

#[cfg(windows)]
pub fn free_space(folder: &Path) -> Option<u64> {
    use std::os::windows::ffi::OsStrExt;
    use windows::core::PCWSTR;
    use windows::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;
    let wide: Vec<u16> = folder.as_os_str().encode_wide().chain([0]).collect();
    let mut free = 0u64;
    unsafe { GetDiskFreeSpaceExW(PCWSTR(wide.as_ptr()), Some(&mut free), None, None) }.ok()?;
    Some(free)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn says_saved_only_of_a_whole_file() {
        let full = || Some("디스크 공간이 모자랍니다".to_string());
        let broken = || Some("재생되지 않을 수 있습니다".to_string());
        assert_eq!(told(None, None, true), None);
        let said = told(full(), None, true).unwrap();
        assert!(said.contains("모자랍니다. ") && said.contains("저장했습니다"));
        let said = told(full(), broken(), true).unwrap();
        assert!(said.contains("모자랍니다") && said.contains("재생되지"));
        assert!(!said.contains("저장했습니다"));
        assert_eq!(told(full(), None, false), full());
        assert_eq!(told(None, broken(), true), broken());
        // the writer that failed says the same twice
        assert_eq!(told(broken(), broken(), true), broken());
    }

    #[test]
    fn tells_of_a_microphone_gone_and_back() {
        let mut mic = MicWatch {
            gone: false,
            looks: 0,
        };
        let second = Duration::from_secs(1);
        assert_eq!(mic.look(second), None);
        // once is a computer just woken
        assert_eq!(mic.look(second * 600), None);
        assert_eq!(mic.look(Duration::ZERO), None);
        assert_eq!(mic.look(second * 4), None);
        assert_eq!(mic.look(second * 5), Some(true));
        assert_eq!(mic.look(second * 6), None);
        assert_eq!(mic.look(Duration::ZERO), Some(false));
        // missing from the start, and told then
        let mut mic = MicWatch {
            gone: true,
            looks: 0,
        };
        assert_eq!(mic.look(second * 9), None);
        assert_eq!(mic.look(Duration::ZERO), Some(false));
    }
}
