//! The microphone's sound kept in a file, 16-bit mono at 48 kHz, as long as
//! the clock says it went on: that of a class (class.rs), and of a draft's
//! sentences as the user reads them (lesson/voice.rs).

use std::fs::File;
use std::io::{self, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;
#[cfg(feature = "test-driver")]
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::Deserialize;

use super::mixer::{Mixer, Sound, LATENCY};
use super::{convert, Meter, Source};
use crate::files::replace;

/// Frames to a millisecond, and bytes to a frame.
pub const FRAMES: i64 = 48;
pub const BYTES: u64 = 2;
/// How long the microphone may be silent before it is taken for gone.
const LOST: Duration = Duration::from_secs(3);
/// How far the sound may be off the clock once `LOOKS` frames came, 40 ms and 10 s.
const OFF: i64 = 40 * FRAMES;
const LOOKS: i64 = 10_000 * FRAMES;
/// RNNoise's own two frames, which it holds back.
const HELD: i64 = 960;
/// The microphone's sound on its way to the file, as long as the clock says
/// the class went on: a late piece is waited for, and what drifts off for
/// good is put right by silence or by leaving some out.
pub struct Tape {
    file: BufWriter<File>,
    mixer: Mixer,
    /// Frames heard so far, and those when it last went on, which was `since`; none while paused.
    given: i64,
    base: i64,
    since: Option<Instant>,
    /// When something was last heard.
    heard: Instant,
    /// The least and the most it was behind the clock over the frames `looked` at.
    behind: (i64, i64),
    looked: i64,
    /// Frames still to be left out, as it ran ahead of the clock.
    skip: i64,
    failed: Option<String>,
}

const NO_LOOK: (i64, i64) = (i64::MAX, i64::MIN);

impl Tape {
    pub fn new(file: File, microphone: &Microphone) -> Self {
        Self {
            file: BufWriter::new(file),
            mixer: Mixer::new(Sound {
                mic_on: true,
                mic_volume: microphone.volume,
                denoise: microphone.denoise,
                system_on: false,
                system_volume: 0.0,
            }),
            given: 0,
            base: 0,
            since: None,
            heard: Instant::now(),
            behind: NO_LOOK,
            looked: 0,
            skip: 0,
            failed: None,
        }
    }

    pub fn go(&mut self, now: Instant) {
        self.base = self.given;
        self.since = Some(now);
        self.heard = now;
        self.behind = NO_LOOK;
        self.looked = 0;
        self.skip = 0;
    }

    /// The frames the clock says there are at `now`.
    fn due(&self, now: Instant) -> i64 {
        self.since.map_or(self.given, |since| {
            self.base + (now.duration_since(since).as_micros() as i64) * FRAMES / 1000
        })
    }

    /// Whether nothing was heard for so long that its microphone has to be opened anew.
    pub fn is_gone(&self) -> bool {
        self.heard.elapsed() > LOST
    }

    pub fn is_lost(&self, now: Instant) -> bool {
        self.since.is_some() && now.duration_since(self.heard) > LOST
    }

    /// Mono samples at 48 kHz, the last of them just heard.
    fn hear(&mut self, samples: &[f32], now: Instant) {
        // after the microphone was gone, or the computer asleep, it waits for the user (`watch`)
        if self.is_lost(now) {
            return;
        }
        self.heard = now;
        if self.since.is_none() {
            return;
        }
        let due = self.due(now);
        if self.given == self.base {
            // what came before it went on
            self.skip = (samples.len() as i64 - (due - self.base)).max(0);
        }
        let left_out = self.skip.min(samples.len() as i64);
        self.skip -= left_out;
        let samples = &samples[left_out as usize..];
        let behind = due - self.given - samples.len() as i64;
        self.behind = (self.behind.0.min(behind), self.behind.1.max(behind));
        self.looked += samples.len() as i64;
        if self.looked >= LOOKS {
            let (least, most) = std::mem::replace(&mut self.behind, NO_LOOK);
            self.looked = 0;
            if least > OFF {
                self.push(&vec![0.0; least as usize]);
            } else if most < -OFF {
                self.skip = -most;
            }
        }
        self.push(samples);
    }

    fn push(&mut self, samples: &[f32]) {
        self.mixer.push_mic(self.given, samples);
        self.given += samples.len() as i64;
        let mixed = self.mixer.pull(self.given + LATENCY - HELD);
        self.write(mixed);
    }

    fn write(&mut self, mixed: Option<(i64, Vec<f32>)>) {
        let Some((_, stereo)) = mixed else { return };
        for frame in stereo.as_chunks::<2>().0 {
            let sample = (frame[0] * 32_767.0).round() as i16;
            if let Err(e) = self.file.write_all(&sample.to_le_bytes()) {
                self.failed
                    .get_or_insert(format!("녹음을 쓰지 못했습니다: {e}"));
                return;
            }
        }
    }

    /// Stops at `now`, on a whole millisecond: how many of them there are.
    pub fn pause(&mut self, now: Instant) -> i64 {
        if self.since.is_some() {
            // a microphone that was gone gave nothing to be waited for
            let due = if self.is_lost(now) { 0 } else { self.due(now) };
            let end = (due.max(self.given) + FRAMES - 1) / FRAMES * FRAMES;
            self.push(&vec![0.0; (end - self.given) as usize]);
            let mixed = self.mixer.flush(end);
            self.write(mixed);
            self.since = None;
        }
        if let Err(e) = self.file.flush() {
            self.failed
                .get_or_insert(format!("녹음을 쓰지 못했습니다: {e}"));
        }
        self.given / FRAMES
    }

    /// The milliseconds of it at `now`, by the clock.
    pub fn at(&self, now: Instant) -> i64 {
        self.due(now).max(self.given) / FRAMES
    }

    /// Whether it goes on.
    pub fn is_on(&self) -> bool {
        self.since.is_some()
    }

    /// The milliseconds that are in the file, all of them once it is paused.
    pub fn written(&mut self) -> io::Result<i64> {
        self.file.flush()?;
        let held = if self.is_on() { HELD } else { 0 };
        Ok((self.given - held).max(0) / FRAMES)
    }

    /// The milliseconds heard so far.
    pub fn ms(&self) -> i64 {
        self.given / FRAMES
    }

    pub fn bytes(&self) -> u64 {
        self.given as u64 * BYTES
    }

    /// Why it could not be written, once.
    pub fn take_failed(&mut self) -> Option<String> {
        self.failed.take()
    }

    /// How loud the microphone came in since it was last asked, 0 to 1.
    pub fn take_peak(&mut self) -> f32 {
        self.mixer.take_peak()
    }
}

/// A microphone as 설정 「녹화」 and the start choose it.
#[derive(Clone, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Microphone {
    id: String,
    volume: f32,
    denoise: f32,
    /// The automatic run's tone, which opens no microphone (test-driver builds only).
    #[cfg(feature = "test-driver")]
    #[serde(default)]
    synthetic: bool,
}

/// What gives the sound, until it is dropped.
pub enum Ear {
    Open {
        _meter: Meter,
    },
    #[cfg(feature = "test-driver")]
    Tone(Arc<AtomicBool>),
}

#[cfg(feature = "test-driver")]
impl Drop for Ear {
    fn drop(&mut self) {
        if let Ear::Tone(over) = self {
            over.store(true, Ordering::Relaxed);
        }
    }
}

/// Has `tape` hear `microphone`.
pub fn listen(microphone: &Microphone, tape: &Arc<Mutex<Tape>>) -> Result<Ear, String> {
    let tape = tape.clone();
    #[cfg(feature = "test-driver")]
    if microphone.synthetic {
        return Ok(tone(tape));
    }
    let heard = move |samples: &[f32], channels: usize, rate: u32| {
        let mono = convert::to_48k(&convert::channels(samples, channels, 1), 1, rate);
        tape.lock().unwrap().hear(&mono, Instant::now());
    };
    let source = if std::env::var_os("HV_TEST_LOOPBACK").is_some() { Source::System } else { Source::Mic };
    super::open(source, &microphone.id, Box::new(heard))
        .map(|meter| Ear::Open { _meter: meter })
        .map_err(|unheard| unheard.why)
}

/// A tone that goes up by 100 Hz each second from 300 on and starts again after ten.
#[cfg(feature = "test-driver")]
fn tone(tape: Arc<Mutex<Tape>>) -> Ear {
    let over = Arc::new(AtomicBool::new(false));
    let ended = over.clone();
    std::thread::spawn(move || {
        let (began, mut at) = (Instant::now(), 0usize);
        while !ended.load(Ordering::Relaxed) {
            std::thread::sleep(Duration::from_millis(10));
            let to = began.elapsed().as_millis() as usize * FRAMES as usize;
            let samples: Vec<f32> = (at..to)
                .map(|i| {
                    let hz = 300 + 100 * (i / 48_000 % 10);
                    ((i % 48_000 * hz) as f32 * std::f32::consts::TAU / 48_000.0).sin() * 0.3
                })
                .collect();
            at = to;
            tape.lock().unwrap().hear(&samples, Instant::now());
        }
    });
    Ear::Tone(over)
}

/// The header of a WAV of `length` bytes: 16-bit mono at 48 kHz.
pub fn wav_header(length: u32) -> Vec<u8> {
    const RATE: u32 = 48_000;
    [
        b"RIFF",
        &(length + 36).to_le_bytes()[..],
        b"WAVEfmt ",
        &16u32.to_le_bytes(),
        &1u16.to_le_bytes(), // PCM
        &1u16.to_le_bytes(), // one channel
        &RATE.to_le_bytes(),
        &(RATE * BYTES as u32).to_le_bytes(),
        &(BYTES as u16).to_le_bytes(),
        &16u16.to_le_bytes(),
        b"data",
        &length.to_le_bytes(),
    ]
    .concat()
}

/// The samples of the milliseconds `from` to `to` of what a tape wrote in `sound`.
pub fn samples(sound: &mut File, from: u64, to: u64) -> io::Result<Vec<f32>> {
    let bytes = |ms: u64| ms * FRAMES as u64 * BYTES;
    sound.seek(SeekFrom::Start(bytes(from)))?;
    let mut read = vec![0; bytes(to.saturating_sub(from)) as usize];
    sound.read_exact(&mut read)?;
    Ok(samples_in(&read))
}

/// The samples that `bytes` are.
pub fn samples_in(bytes: &[u8]) -> Vec<f32> {
    let (samples, _) = bytes.as_chunks::<{ BYTES as usize }>();
    let sample = |bytes: &[u8; 2]| f32::from(i16::from_le_bytes(*bytes)) / 32_768.0;
    samples.iter().map(sample).collect()
}

/// Cuts the milliseconds `from` to `to` of what a tape wrote in `sound` into the WAV at `path`.
pub fn cut(sound: &mut File, path: &Path, from: u64, to: u64) -> io::Result<()> {
    let bytes = |ms: u64| ms * FRAMES as u64 * BYTES;
    sound.seek(SeekFrom::Start(bytes(from)))?;
    let length = bytes(to.saturating_sub(from));
    replace(path, |out| {
        out.write_all(&wav_header(length as u32))?;
        if io::copy(&mut sound.take(length), out)? < length {
            return Err(io::ErrorKind::UnexpectedEof.into());
        }
        Ok(())
    })
}

#[cfg(test)]
pub mod tests {
    use super::*;
    use crate::lesson::tests::empty;

    const SOUND: &str = "sound.pcm";

    fn tape(folder: &Path) -> Tape {
        let microphone = Microphone {
            id: String::new(),
            volume: 1.0,
            denoise: 0.0,
            #[cfg(feature = "test-driver")]
            synthetic: true,
        };
        Tape::new(File::create(folder.join(SOUND)).unwrap(), &microphone)
    }

    pub fn samples_of(path: &Path, skip: usize) -> Vec<i16> {
        let bytes = std::fs::read(path).unwrap();
        let (pairs, _) = bytes[skip..].as_chunks::<2>();
        pairs.iter().map(|b| i16::from_le_bytes(*b)).collect()
    }

    /// Has `tape` hear 10 ms pieces from `from` to `to` milliseconds, each `late` after it was said.
    fn say(tape: &mut Tape, start: Instant, from: u64, to: u64, late: impl Fn(u64) -> u64) {
        for ms in (from..to).step_by(10) {
            let at = start + Duration::from_millis(ms + 10 + late(ms));
            tape.hear(&[0.5; 480], at);
        }
    }

    #[test]
    fn keeps_the_sound_to_the_clock() {
        let folder = empty("tape");
        let mut tape = tape(&folder);
        let start = Instant::now();
        tape.go(start);
        // late now and then, which is no gap
        say(&mut tape, start, 0, 1000, |ms| {
            if ms % 100 == 0 {
                30
            } else {
                0
            }
        });
        // where the clock is, and what is in the file so far
        assert_eq!(tape.at(start + Duration::from_millis(1040)), 1040);
        let written = tape.written().unwrap();
        let bytes = std::fs::metadata(folder.join(SOUND)).unwrap().len();
        assert_eq!((written, bytes >= 980 * 96), (980, true));
        assert_eq!(tape.pause(start + Duration::from_millis(1000)), 1000);
        assert_eq!(tape.written().unwrap(), 1000);
        // what is said while paused is not kept
        say(&mut tape, start, 1000, 3000, |_| 0);
        assert_eq!(tape.pause(start + Duration::from_millis(3000)), 1000);
        // half a piece came before it went on
        let again = start + Duration::from_millis(5000);
        tape.go(again);
        tape.hear(&[0.5; 480], again + Duration::from_millis(5));
        say(&mut tape, again, 5, 505, |_| 0);
        assert_eq!(tape.pause(again + Duration::from_millis(505)), 1505);
        let sound = samples_of(&folder.join(SOUND), 0);
        assert_eq!(sound.len(), 1505 * 48);
        assert!(sound.iter().all(|&s| s > 16_000));
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn puts_right_a_sound_that_drifts() {
        let folder = empty("drift");
        // behind by 100 ms for good, then ahead by as much
        for off in [100, -100] {
            let mut tape = tape(&folder);
            let start = Instant::now();
            tape.go(start);
            for ms in (0..25_000).step_by(10) {
                let off = if ms < 1000 { 0 } else { off };
                let at = start + Duration::from_millis((ms + 10 + off) as u64);
                tape.hear(&[0.5; 480], at);
            }
            // paused before the last of it is said, so that nothing is filled up
            let kept = tape.pause(start);
            assert!((kept - 25_000 - off).abs() <= 1, "{off}: {kept}");
        }
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn waits_for_the_user_once_the_microphone_is_gone() {
        let folder = empty("lost");
        let mut tape = tape(&folder);
        let start = Instant::now();
        tape.go(start);
        say(&mut tape, start, 0, 1000, |_| 0);
        let woken = start + Duration::from_secs(3600);
        // an hour asleep is no hour of silence
        tape.hear(&[0.5; 480], woken);
        assert!(tape.is_lost(woken));
        assert_eq!(tape.pause(woken), 1000);
        std::fs::remove_dir_all(folder).unwrap();
    }
}
