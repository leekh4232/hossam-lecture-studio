//! The recording of Windows: the picture of the app's window or of its
//! monitor by Windows.Graphics.Capture, the system's sound by WASAPI loopback
//! and the microphone by WASAPI, and the MP4 by Media Foundation's Sink
//! Writer, whose H.264 and AAC are the system's (hardware encoders first).
//!
//! Everything COM of a recording is made and used on its own thread (the
//! interfaces are not Send): one for the frames, one for the file, one for
//! each sound, which opens its device anew when it is gone or, for the
//! system's, another is the default. The time line is clock.rs's. The frames' thread reads the newest frame at the frame rate; the
//! file's thread writes the newest it has at the frame rate, so the file has
//! every frame while the screen does not change, and writes the mix. The
//! first picture is one without the count down (`clean`), put at the start.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc;
use std::sync::{Arc, Mutex};
use std::thread::JoinHandle;
use std::time::{Duration, Instant};

use tauri::{AppHandle, Manager, WebviewWindow};
use windows::core::{Interface, GUID, PCWSTR};
use windows::Graphics::Capture::GraphicsCaptureSession;
use windows::Win32::Media::MediaFoundation::*;

use crate::capture::win::{
    self as capture, com, hwnd, item, media_type, microphones, number, sample_of, wide, Opened,
    Picture, ACCESS_DENIED, NOT_FOUND,
};

use super::clock::{frames, Clock};
use super::{
    convert, Capture, Config, Heard, Probe, Shared, Source, Unheard, AGAIN, ARRIVE, LOST, SETTLE,
};

/// Windows' AAC encoder takes 96, 128, 160 or 192 kbps; the highest, as YouTube's 384 is not one.
const AAC_BYTES_PER_SECOND: u32 = 24_000;
/// 100 ns units, Media Foundation's time.
const SECOND: i64 = 10_000_000;
/// The bytes of pictures that may wait for the encoder, about 80 frames of
/// 1080p. The sink never waits (`live`), so one slower than the screen would
/// have them pile up until the memory is full; past it frames are left out.
const MOST_WAITING: u32 = 256 << 20;

// ---------- what the system has ----------

pub fn probe() -> Probe {
    com();
    let supported = GraphicsCaptureSession::IsSupported().unwrap_or(false);
    let (mics, default_mic) = microphones().unwrap_or_default();
    Probe {
        supported,
        reason: if supported {
            String::new()
        } else {
            "이 Windows는 화면 캡처(Windows.Graphics.Capture)를 지원하지 않습니다".into()
        },
        os: String::new(),
        screen: "granted".into(),
        mic: "granted".into(),
        hardware: hardware_h264(),
        mics,
        default_mic,
    }
}

/// Whether Media Foundation has an H.264 encoder in hardware.
fn hardware_h264() -> bool {
    unsafe {
        if MFStartup(MF_VERSION, MFSTARTUP_FULL).is_err() {
            return false;
        }
        let found = capture::hardware_h264().is_some();
        let _ = MFShutdown();
        found
    }
}

/// Windows asks for nothing to capture the screen; the microphone is found off only as it opens.
pub fn permit(_mic: bool) -> Option<&'static str> {
    None
}

pub fn open_settings(_what: &str) {
    if let Err(e) = std::process::Command::new("explorer")
        .arg("ms-settings:privacy-microphone")
        .spawn()
    {
        eprintln!("cannot open the system's settings: {e}");
    }
}

pub fn source_size(window: &WebviewWindow, scope: &str) -> Result<(u32, u32), String> {
    let hwnd = hwnd(window)?;
    let scope = scope.to_string();
    // a thread of COM of its own, as the caller's may be another kind
    std::thread::spawn(move || {
        com();
        let size = item(hwnd, &scope)
            .and_then(|it| it.item.Size())
            .map_err(|e| e.message())?;
        Ok((size.Width.max(2) as u32, size.Height.max(2) as u32))
    })
    .join()
    .unwrap_or_else(|_| Err("녹화할 크기를 알 수 없습니다".into()))
}

// ---------- the first picture ----------

/// Whether the newest picture, taken `at`, is without the count down that
/// ended at `go`: taken once the screen had settled, or, on a screen that
/// does not change and so gives no new picture, the last to come of those
/// taken by then.
fn clean(at: Instant, now: Instant, go: Instant) -> bool {
    at >= go + SETTLE || now >= go + SETTLE + ARRIVE
}

// ---------- the sound ----------

/// Why `source` cannot be opened.
fn unheard(source: Source, e: &windows::core::Error) -> Unheard {
    let short = match e.code().0 {
        ACCESS_DENIED => "권한 없음",
        NOT_FOUND => "장치 없음",
        _ => "열기 실패",
    };
    let why = match source {
        Source::Mic if e.code().0 == ACCESS_DENIED => "마이크가 꺼져 있습니다. Windows 설정 > 개인 정보 및 보안 > 마이크에서 앱의 마이크 사용을 켜세요".to_string(),
        Source::Mic => format!("마이크를 열지 못했습니다: {}", e.message()),
        Source::System => format!("운영체제 소리를 열지 못했습니다: {}", e.message()),
    };
    Unheard {
        short: short.into(),
        why,
    }
}

/// Captures the default output (loopback) or microphone `id` into `shared`
/// until `stop`. One this computer has no device for is told to `shared`, and
/// opened once there is one, as one gone is opened anew.
fn sound(
    source: Source,
    id: String,
    shared: Arc<Shared>,
    clock: Arc<Mutex<Clock>>,
    stop: Arc<AtomicBool>,
    ready: mpsc::Sender<Result<(), String>>,
) {
    com();
    let mut open = match unsafe { Opened::new(source, &id) } {
        Ok(open) => Some(open),
        Err(e) if e.code().0 == NOT_FOUND => {
            shared.is_missing(source);
            None
        }
        Err(e) => {
            let _ = ready.send(Err(unheard(source, &e).why));
            return;
        }
    };
    let _ = ready.send(Ok(()));
    let (mut looked, mut heard) = (Instant::now(), Instant::now());
    while !stop.load(Ordering::Relaxed) {
        std::thread::sleep(Duration::from_millis(10));
        let read = open.as_ref().map(|open| unsafe {
            open.each_packet(|samples, frames| {
                heard = Instant::now();
                if matches!(source, Source::Mic) {
                    shared.mic_alive();
                }
                if let Some(t) = clock.lock().unwrap().line(heard) {
                    // the packet ended about now
                    let pos = (t * 48_000.0) as i64 - (frames as i64 * 48_000 / open.rate as i64);
                    shared.hear(source, samples, open.channels, open.rate, pos.max(0));
                }
            })
        });
        if matches!(read, Some(Err(_))) {
            open = None;
        }
        if looked.elapsed() < AGAIN {
            continue;
        }
        looked = Instant::now();
        let gone = match source {
            Source::Mic => heard.elapsed() > LOST,
            // nothing is heard of it while nothing plays
            Source::System => open
                .as_ref()
                .is_some_and(|open| !unsafe { open.is_default() }),
        };
        if open.is_none() || gone {
            // closed before it is opened anew
            drop(open.take());
            open = unsafe { Opened::new(source, &id) }.ok();
            heard = Instant::now();
        }
    }
}

// ---------- the picture and the file ----------

/// The file being written, a recording's or a lecture's (src/lesson/win.rs):
/// the Sink Writer and its two streams.
pub struct Writer {
    pub sink: IMFSinkWriter,
    pub video: u32,
    audio: u32,
}

impl Writer {
    /// An MP4 at `config.path`: H.264 High in closed GOPs of two seconds
    /// with two B frames, AAC-LC 48 kHz stereo. The index goes after the
    /// samples, as the sink writes it by default: asked to put it first
    /// (MF_MPEG4SINK_MOOV_BEFORE_MDAT), the sink copies the whole file again
    /// as it finalizes, and a recording failed there with 「액세스가
    /// 거부되었습니다」, its samples written and no index. mp4::fast_start
    /// moves the index to the front afterwards, leaving the file as it was
    /// should that fail. `live` has it take what comes at once, never
    /// waiting for the encoder.
    pub unsafe fn new(config: &Config, live: bool) -> windows::core::Result<Self> {
        unsafe {
            let mut attributes = None;
            MFCreateAttributes(&mut attributes, 3)?;
            let attributes: IMFAttributes = attributes.unwrap();
            attributes.SetUINT32(&MF_READWRITE_ENABLE_HARDWARE_TRANSFORMS, 1)?;
            attributes.SetGUID(&MF_TRANSCODE_CONTAINERTYPE, &MFTranscodeContainerType_MPEG4)?;
            attributes.SetUINT32(&MF_SINK_WRITER_DISABLE_THROTTLING, live as u32)?;
            let path = wide(&config.path.display().to_string());
            let sink = MFCreateSinkWriterFromURL(PCWSTR(path.as_ptr()), None, &attributes)?;

            let size = ((config.width as u64) << 32) | config.height as u64;
            let rate = ((config.fps as u64) << 32) | 1;
            let picture = |kind: &IMFMediaType| -> windows::core::Result<()> {
                kind.SetUINT64(&MF_MT_FRAME_SIZE, size)?;
                kind.SetUINT64(&MF_MT_FRAME_RATE, rate)?;
                kind.SetUINT64(&MF_MT_PIXEL_ASPECT_RATIO, (1 << 32) | 1)?;
                // what convert.rs makes; a player told nothing may take it for BT.601
                kind.SetUINT32(&MF_MT_VIDEO_PRIMARIES, MFVideoPrimaries_BT709.0 as u32)?;
                kind.SetUINT32(&MF_MT_TRANSFER_FUNCTION, MFVideoTransFunc_709.0 as u32)?;
                kind.SetUINT32(&MF_MT_YUV_MATRIX, MFVideoTransferMatrix_BT709.0 as u32)?;
                kind.SetUINT32(&MF_MT_VIDEO_NOMINAL_RANGE, MFNominalRange_16_235.0 as u32)?;
                kind.SetUINT32(&MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive.0 as u32)
            };
            let out = media_type(&MFMediaType_Video, &MFVideoFormat_H264)?;
            picture(&out)?;
            out.SetUINT32(&MF_MT_AVG_BITRATE, config.video_bitrate)?;
            out.SetUINT32(&MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_High.0 as u32)?;
            let video = sink.AddStream(&out)?;
            let input = media_type(&MFMediaType_Video, &MFVideoFormat_NV12)?;
            picture(&input)?;
            input.SetUINT32(&MF_MT_DEFAULT_STRIDE, config.width)?;
            // the rate control goes to the encoder before it takes its types;
            // an encoder that refuses it keeps its own
            if let Err(e) = sink.SetInputMediaType(video, &input, &rate_control(config)?) {
                eprintln!("the encoder does not take the rate control: {e}");
                sink.SetInputMediaType(video, &input, None)?;
            }
            codec(&sink, video, config.fps);

            let out = media_type(&MFMediaType_Audio, &MFAudioFormat_AAC)?;
            out.SetUINT32(&MF_MT_AUDIO_SAMPLES_PER_SECOND, 48_000)?;
            out.SetUINT32(&MF_MT_AUDIO_NUM_CHANNELS, 2)?;
            out.SetUINT32(&MF_MT_AUDIO_BITS_PER_SAMPLE, 16)?;
            out.SetUINT32(&MF_MT_AUDIO_AVG_BYTES_PER_SECOND, AAC_BYTES_PER_SECOND)?;
            let audio = sink.AddStream(&out)?;
            let input = media_type(&MFMediaType_Audio, &MFAudioFormat_PCM)?;
            input.SetUINT32(&MF_MT_AUDIO_SAMPLES_PER_SECOND, 48_000)?;
            input.SetUINT32(&MF_MT_AUDIO_NUM_CHANNELS, 2)?;
            input.SetUINT32(&MF_MT_AUDIO_BITS_PER_SAMPLE, 16)?;
            input.SetUINT32(&MF_MT_AUDIO_BLOCK_ALIGNMENT, 4)?;
            input.SetUINT32(&MF_MT_AUDIO_AVG_BYTES_PER_SECOND, 48_000 * 4)?;
            sink.SetInputMediaType(audio, &input, None)?;
            sink.BeginWriting()?;
            Ok(Self { sink, video, audio })
        }
    }

    /// Whether the encoder is so far behind that no more pictures are to wait for it.
    unsafe fn is_behind(&self) -> bool {
        let mut now = MF_SINK_WRITER_STATISTICS {
            cb: std::mem::size_of::<MF_SINK_WRITER_STATISTICS>() as u32,
            ..Default::default()
        };
        unsafe { self.sink.GetStatistics(self.video, &mut now) }.is_ok()
            && now.dwByteCountQueued > MOST_WAITING
    }

    pub unsafe fn write(
        &self,
        stream: u32,
        data: &[u8],
        time: i64,
        duration: i64,
    ) -> windows::core::Result<()> {
        unsafe {
            self.sink
                .WriteSample(stream, &sample_of(data, time, duration)?)
        }
    }

    /// The mix from frame `pos`, stereo interleaved, as 16-bit samples.
    pub unsafe fn sound(&self, mixed: Option<(i64, Vec<f32>)>) -> windows::core::Result<()> {
        let Some((pos, samples)) = mixed else {
            return Ok(());
        };
        let bytes: Vec<u8> = samples
            .iter()
            .flat_map(|s| ((s.clamp(-1.0, 1.0) * 32_767.0) as i16).to_le_bytes())
            .collect();
        let frames = (samples.len() / 2) as i64;
        unsafe {
            self.write(
                self.audio,
                &bytes,
                pos * SECOND / 48_000,
                frames * SECOND / 48_000,
            )
        }
    }
}

/// How good the picture is kept, 0 to 100, by the encoders that vary the
/// bitrate by quality (Microsoft's H.264 encoder's own default).
const QUALITY: u32 = 70;

/// The encoder's rate control: by quality, not at a constant bitrate. At a
/// constant bitrate Windows' encoders fill every frame up to its share with
/// zeros (a 1080p 30 fps recording had frames of 33,299 bytes, 33,092 of them
/// zeros, 8 Mbps / 30 being 33,333), so that a still screen took as much as
/// a moving one. `config.video_bitrate` stays the mean, should the encoder
/// take that instead.
unsafe fn rate_control(config: &Config) -> windows::core::Result<IMFAttributes> {
    unsafe {
        let mut attributes = None;
        MFCreateAttributes(&mut attributes, 3)?;
        let attributes: IMFAttributes = attributes.unwrap();
        attributes.SetUINT32(
            &CODECAPI_AVEncCommonRateControlMode,
            eAVEncCommonRateControlMode_Quality.0 as u32,
        )?;
        attributes.SetUINT32(&CODECAPI_AVEncCommonQuality, QUALITY)?;
        attributes.SetUINT32(&CODECAPI_AVEncCommonMeanBitRate, config.video_bitrate)?;
        Ok(attributes)
    }
}

/// The encoder's GOP of two seconds and two B frames, where it takes them:
/// a lecture's screen changes little, and a key frame of it costs as much as
/// many frames that only follow it.
unsafe fn codec(sink: &IMFSinkWriter, stream: u32, fps: u32) {
    unsafe {
        let mut raw = std::ptr::null_mut();
        if sink
            .GetServiceForStream(stream, &GUID::zeroed(), &ICodecAPI::IID, &mut raw)
            .is_err()
            || raw.is_null()
        {
            return;
        }
        let api = ICodecAPI::from_raw(raw);
        for (key, value) in [
            (CODECAPI_AVEncMPVGOPSize, fps * 2),
            (CODECAPI_AVEncMPVDefaultBPictureCount, 2),
        ] {
            if let Err(e) = api.SetValue(&key, &number(value)) {
                eprintln!("the encoder does not take {key:?}: {e}");
            }
        }
    }
}

struct Win {
    clock: Arc<Mutex<Clock>>,
    stop: Arc<AtomicBool>,
    thread: Option<JoinHandle<Result<(), String>>>,
}

impl Capture for Win {
    fn go(&mut self) {
        self.clock.lock().unwrap().go(Instant::now());
    }
    fn pause(&mut self) {
        self.clock.lock().unwrap().pause(Instant::now());
    }
    fn resume(&mut self) {
        self.clock.lock().unwrap().resume(Instant::now());
    }
    fn stop(mut self: Box<Self>) -> Result<(), String> {
        self.stop.store(true, Ordering::Relaxed);
        self.thread.take().map_or(Ok(()), |t| {
            t.join().unwrap_or_else(|_| Err("녹화가 멈췄습니다".into()))
        })
    }
}

pub fn start(
    window: &WebviewWindow,
    config: Config,
    shared: Arc<Shared>,
) -> Result<Box<dyn Capture>, String> {
    let hwnd = hwnd(window)?;
    let app = window.app_handle().clone();
    let clock = Arc::new(Mutex::new(Clock::default()));
    let stop = Arc::new(AtomicBool::new(false));
    let (ready, started) = mpsc::channel();
    let thread = {
        let (clock, stop) = (clock.clone(), stop.clone());
        std::thread::spawn(move || record(hwnd, config, shared, clock, stop, app, ready))
    };
    match started.recv() {
        Ok(Ok(())) => Ok(Box::new(Win {
            clock,
            stop,
            thread: Some(thread),
        })),
        Ok(Err(why)) => {
            let _ = thread.join();
            Err(why)
        }
        Err(_) => Err(thread
            .join()
            .ok()
            .and_then(Result::err)
            .unwrap_or_else(|| "녹화를 시작하지 못했습니다".into())),
    }
}

/// Waits for each frame's time in turn: the work between frames does not add
/// to the wait, and a turn missed is skipped, not caught up.
struct Ticks {
    every: Duration,
    next: Instant,
}

impl Ticks {
    fn new(every: Duration) -> Self {
        Self {
            every,
            next: Instant::now(),
        }
    }

    fn wait(&mut self) {
        self.next += self.every;
        let now = Instant::now();
        match self.next.checked_duration_since(now) {
            Some(left) => std::thread::sleep(left),
            None => self.next = now,
        }
    }
}

/// A frame as NV12, with when it was taken.
type Frame = (Vec<u8>, Instant);

/// The frames' thread: makes the capture, tells `ready`, then puts the newest
/// frame as NV12 of `size`, with when it was taken, in `newest` at each turn
/// until `stop`. Its copy and conversion run beside the writing of the file,
/// so neither waits for the other.
fn grab(
    hwnd: isize,
    scope: String,
    (width, height): (u32, u32),
    every: Duration,
    newest: Arc<Mutex<Option<Frame>>>,
    stop: Arc<AtomicBool>,
    ready: mpsc::Sender<Result<(), String>>,
) -> Result<(), String> {
    com();
    // Windows 11 can leave out the yellow border; older ones keep it
    let mut picture = match unsafe { item(hwnd, &scope).and_then(|item| Picture::new(item, false)) }
    {
        Ok(picture) => picture,
        Err(e) => {
            let why = format!("녹화를 시작하지 못했습니다: {}", e.message());
            let _ = ready.send(Err(why.clone()));
            return Err(why);
        }
    };
    let _ = ready.send(Ok(()));
    let mut ticks = Ticks::new(every);
    while !stop.load(Ordering::Relaxed) {
        ticks.wait();
        if picture.is_closed() {
            return Err("녹화하던 화면이 사라졌습니다. 모니터가 빠졌거나 창이 닫혔습니다".into());
        }
        let frame = unsafe {
            picture.newest(|bgra, w, h, pitch| {
                // the window may take another shape
                convert::bgra_to_nv12_boxed(bgra, w, h, pitch, width as usize, height as usize)
            })
        };
        match frame {
            Ok(Some(frame)) => {
                // the frame it takes the place of is freed after the lock
                let old = newest.lock().unwrap().replace(frame);
                drop(old);
            }
            Ok(None) => {}
            Err(e) => return Err(format!("화면을 읽지 못했습니다: {}", e.message())),
        }
    }
    Ok(())
}

/// The file's thread: sets up, tells `ready`, then writes until `stop`.
fn record(
    hwnd: isize,
    config: Config,
    shared: Arc<Shared>,
    clock: Arc<Mutex<Clock>>,
    stop: Arc<AtomicBool>,
    app: AppHandle,
    ready: mpsc::Sender<Result<(), String>>,
) -> Result<(), String> {
    com();
    let fail = |why: String| {
        let _ = ready.send(Err(why.clone()));
        let _ = std::fs::remove_file(&config.path);
        why
    };
    if let Err(e) = unsafe { MFStartup(MF_VERSION, MFSTARTUP_FULL) } {
        return Err(fail(format!(
            "Media Foundation을 쓸 수 없습니다: {}",
            e.message()
        )));
    }
    let every = Duration::from_secs_f64(1.0 / config.fps as f64);
    let newest = Arc::new(Mutex::new(None));
    let (grabbing, grabbed) = mpsc::channel();
    let grabber = {
        let (scope, newest, stop) = (config.scope.clone(), newest.clone(), stop.clone());
        let size = (config.width, config.height);
        std::thread::spawn(move || grab(hwnd, scope, size, every, newest, stop, grabbing))
    };
    if let Ok(Err(why)) = grabbed.recv() {
        let _ = grabber.join();
        return Err(fail(why));
    }
    let writer = match unsafe { Writer::new(&config, true) } {
        Ok(writer) => writer,
        Err(e) => {
            stop.store(true, Ordering::Relaxed);
            let _ = grabber.join();
            return Err(fail(format!("녹화를 시작하지 못했습니다: {}", e.message())));
        }
    };
    let mut sounds = Vec::new();
    for (on, source, id) in [
        (config.mic, Source::Mic, config.mic_id.clone()),
        (config.system, Source::System, String::new()),
    ] {
        if !on {
            continue;
        }
        let (told, heard) = mpsc::channel();
        let (shared, clock, stopped) = (shared.clone(), clock.clone(), stop.clone());
        sounds.push(std::thread::spawn(move || {
            sound(source, id, shared, clock, stopped, told)
        }));
        if let Ok(Err(why)) = heard.recv() {
            stop.store(true, Ordering::Relaxed);
            sounds.into_iter().for_each(|t| drop(t.join()));
            let _ = grabber.join();
            drop(writer);
            return Err(fail(why));
        }
    }
    let _ = ready.send(Ok(()));

    let frame_time = SECOND / config.fps as i64;
    let mut latest: Option<Frame> = None;
    let mut last_frame = -1i64;
    let mut started = false;
    // whether the encoder was behind at the turn before
    let mut behind = false;
    let mut now_pos = 0i64;
    let mut failed = None;
    let mut ticks = Ticks::new(every);
    while !stop.load(Ordering::Relaxed) && failed.is_none() {
        ticks.wait();
        if let Some(frame) = newest.lock().unwrap().take() {
            latest = Some(frame);
        }
        // the frames' thread ends before the recording only when it fails
        if grabber.is_finished() {
            break;
        }
        let now = Instant::now();
        let (line, go) = {
            let mut clock = clock.lock().unwrap();
            (clock.line(now), clock.go)
        };
        let (Some(t), Some(go), Some((frame, at))) = (line, go, &latest) else {
            continue;
        };
        if !started && !clean(*at, now, go) {
            continue;
        }
        now_pos = (t * 48_000.0) as i64;
        let skipped = std::mem::replace(&mut behind, unsafe { writer.is_behind() });
        let due = Some(frames(t, config.fps, last_frame, skipped))
            .filter(|due| !behind && !due.is_empty());
        started = true;
        let written = unsafe {
            due.iter()
                .cloned()
                .flatten()
                .try_for_each(|n| writer.write(writer.video, frame, n * frame_time, frame_time))
                .and_then(|()| writer.sound(shared.mixed(now_pos)))
        };
        match written {
            Ok(()) => last_frame = due.map_or(last_frame, |due| *due.end()),
            Err(e) => failed = Some(format!("녹화 파일을 쓰지 못했습니다: {}", e.message())),
        }
    }
    let by_itself = !stop.load(Ordering::Relaxed);
    stop.store(true, Ordering::Relaxed);
    sounds.into_iter().for_each(|t| drop(t.join()));
    let grabbed = grabber
        .join()
        .unwrap_or_else(|_| Err("화면을 읽지 못했습니다".into()));
    let failed = failed.or(grabbed.err());
    let ended = unsafe {
        if started {
            writer
                .sound(shared.flush(now_pos))
                .and_then(|()| writer.sink.Finalize())
                .map_err(|e| {
                    format!(
                        "녹화 파일을 마무리하지 못해 재생되지 않을 수 있습니다({}). 녹화한 데이터는 이 파일에 남겨 두었습니다",
                        e.message()
                    )
                })
        } else {
            Err("녹화가 시작되기 전에 끝났습니다".into())
        }
    };
    drop(writer);
    let _ = unsafe { MFShutdown() };
    if !started {
        let _ = std::fs::remove_file(&config.path);
    }
    if let Some(why) = failed {
        shared.fail(why);
        if by_itself {
            super::failed_by_itself(&app);
        }
    }
    ended
}

// ---------- the meters ----------

/// A source open for a meter, on a thread of its own; closed when dropped.
pub struct Meter {
    stop: Arc<AtomicBool>,
    thread: Option<JoinHandle<()>>,
}

impl Drop for Meter {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Relaxed);
        if let Some(thread) = self.thread.take() {
            let _ = thread.join();
        }
    }
}

/// Opens `source` (microphone `id`) for a meter. While nothing plays the
/// loopback gives no packets, and the meter reads 0 (`rec_levels`).
pub fn meter(source: Source, id: &str, heard: Heard) -> Result<Meter, Unheard> {
    let stop = Arc::new(AtomicBool::new(false));
    let (told, opened) = mpsc::channel();
    let id = id.to_string();
    let thread = {
        let stop = stop.clone();
        std::thread::spawn(move || {
            com();
            let open = match unsafe { Opened::new(source, &id) } {
                Ok(open) => {
                    let _ = told.send(Ok(()));
                    open
                }
                Err(e) => {
                    let _ = told.send(Err(unheard(source, &e)));
                    return;
                }
            };
            // a device gone gives nothing more: whoever needs to know sees that (tape.rs)
            while !stop.load(Ordering::Relaxed) {
                std::thread::sleep(Duration::from_millis(20));
                let read = unsafe {
                    open.each_packet(|samples, _| heard(samples, open.channels, open.rate))
                };
                if read.is_err() {
                    return;
                }
            }
        })
    };
    let meter = Meter {
        stop,
        thread: Some(thread),
    };
    match opened.recv() {
        Ok(told) => told.map(|()| meter),
        Err(_) => Err(Unheard {
            short: "열기 실패".into(),
            why: "소리 장치를 열지 못했습니다".into(),
        }),
    }
}
