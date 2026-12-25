//! The sound of a recording (DESIGN 「녹화」 소리): the microphone and the
//! system's sound, each turned on or off and at its own volume, in one stereo
//! track at 48 kHz. The microphone's noise is taken out by RNNoise
//! (nnnoiseless), the same on every system, at a strength from none to all.
//!
//! The capture gives each source's samples at their place on the recording's
//! time line (frames at 48 kHz from its start, the paused time left out), so
//! the mixer only lines them up: a source late by more than `JITTER` gets
//! silence in the gap, one early has its overlap dropped, so that neither
//! drifts from the picture.

use std::collections::VecDeque;

use nnnoiseless::DenoiseState;
use serde::Deserialize;

/// Frames of RNNoise, 10 ms at 48 kHz.
const FRAME: usize = DenoiseState::FRAME_SIZE;
/// How far a source may be off its place before it is put back there, 20 ms.
const JITTER: i64 = 960;
/// How long the mixer waits for a source's samples, 100 ms.
pub const LATENCY: i64 = 4_800;
/// The samples RNNoise works on are those of 16-bit sound.
const SCALE: f32 = 32_768.0;

/// The sound settings of 설정 「녹화」.
#[derive(Clone, Copy, Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Sound {
    pub mic_on: bool,
    /// 1 is the sound as it comes; 설정 goes from 0 to 2.
    pub mic_volume: f32,
    /// 0 leaves the noise, 1 takes out all RNNoise finds.
    pub denoise: f32,
    pub system_on: bool,
    pub system_volume: f32,
}

/// The samples of one source from frame `start`, `channels` to a frame.
struct Track {
    channels: usize,
    start: i64,
    samples: VecDeque<f32>,
}

impl Track {
    fn new(channels: usize) -> Self {
        Self {
            channels,
            start: 0,
            samples: VecDeque::new(),
        }
    }

    fn end(&self) -> i64 {
        self.start + (self.samples.len() / self.channels) as i64
    }

    /// Puts `samples` at frame `pos`, after `from` (frames before it are mixed already).
    fn put(&mut self, pos: i64, samples: &[f32], from: i64) {
        let mut pos = pos;
        let mut samples = samples;
        if self.samples.is_empty() {
            self.start = pos.max(from);
        } else if pos > self.end() + JITTER {
            let gap = (pos - self.end()) as usize * self.channels;
            self.samples.extend(std::iter::repeat_n(0.0, gap));
        } else if pos < self.end() - JITTER {
            let skip = ((self.end() - pos) as usize * self.channels).min(samples.len());
            samples = &samples[skip..];
            pos = self.end();
        } else {
            pos = self.end();
        }
        // frames already mixed are gone
        let late = ((from - pos).max(0) as usize * self.channels).min(samples.len());
        self.samples.extend(&samples[late..]);
    }

    /// The sample of `channel` at frame `at`, silence where there is none.
    fn at(&self, at: i64, channel: usize) -> f32 {
        if at < self.start {
            return 0.0;
        }
        let i = (at - self.start) as usize * self.channels + channel.min(self.channels - 1);
        self.samples.get(i).copied().unwrap_or(0.0)
    }

    /// Lets go of the frames before `at`.
    fn drop_before(&mut self, at: i64) {
        let n = ((at - self.start).max(0) as usize * self.channels).min(self.samples.len());
        self.samples.drain(..n);
        self.start = self.start.max(at);
    }
}

/// RNNoise on the microphone, its strength the share of what it gives in
/// what is heard; the rest is the sound as it came, held back as long as
/// RNNoise holds its own (one frame) so that the two line up.
struct Denoiser {
    state: Box<DenoiseState<'static>>,
    strength: f32,
    /// The samples waiting for a whole frame, and the frame where they start.
    waiting: Vec<f32>,
    waiting_pos: i64,
    /// The frame before, as it came.
    dry: Vec<f32>,
    first: bool,
}

impl Denoiser {
    fn new(strength: f32) -> Self {
        Self {
            state: DenoiseState::new(),
            strength,
            waiting: Vec::with_capacity(FRAME),
            waiting_pos: 0,
            dry: vec![0.0; FRAME],
            first: true,
        }
    }

    /// The frames of `samples` (mono, from frame `pos`) RNNoise is through
    /// with, each with the frame it starts at: RNNoise gives a frame as the
    /// next comes in.
    fn run(&mut self, pos: i64, samples: &[f32]) -> Vec<(i64, Vec<f32>)> {
        if self.waiting.is_empty() {
            self.waiting_pos = pos;
        }
        let mut done = Vec::new();
        for &sample in samples {
            self.waiting.push(sample);
            if self.waiting.len() < FRAME {
                continue;
            }
            let input: Vec<f32> = self.waiting.iter().map(|s| s * SCALE).collect();
            let mut wet = vec![0.0; FRAME];
            self.state.process_frame(&mut wet, &input);
            let dry = std::mem::replace(&mut self.dry, std::mem::take(&mut self.waiting));
            // RNNoise's first frame only starts its window
            if !std::mem::replace(&mut self.first, false) {
                let mixed = wet
                    .iter()
                    .zip(&dry)
                    .map(|(w, d)| w / SCALE * self.strength + d * (1.0 - self.strength))
                    .collect();
                done.push((self.waiting_pos - FRAME as i64, mixed));
            }
            self.waiting = Vec::with_capacity(FRAME);
            self.waiting_pos += FRAME as i64;
        }
        done
    }
}

/// The two sources into one stereo track.
pub struct Mixer {
    sound: Sound,
    mic: Track,
    system: Track,
    denoiser: Option<Denoiser>,
    /// The first frame not yet mixed.
    pos: i64,
    /// The loudest microphone sample since the meter last read it.
    peak: f32,
    /// The loudest sample of the system's sound since the window of the recording last read it.
    system_peak: f32,
}

impl Mixer {
    pub fn new(sound: Sound) -> Self {
        let denoiser =
            (sound.mic_on && sound.denoise > 0.0).then(|| Denoiser::new(sound.denoise.min(1.0)));
        Self {
            sound,
            mic: Track::new(1),
            system: Track::new(2),
            denoiser,
            pos: 0,
            peak: 0.0,
            system_peak: 0.0,
        }
    }

    /// The microphone's samples, mono, from frame `pos`.
    pub fn push_mic(&mut self, pos: i64, samples: &[f32]) {
        if !self.sound.mic_on {
            return;
        }
        let gain = self.sound.mic_volume;
        let put = |track: &mut Track, peak: &mut f32, at: i64, frame: &[f32], from: i64| {
            let louder: Vec<f32> = frame.iter().map(|s| s * gain).collect();
            *peak = louder.iter().fold(*peak, |m, s| m.max(s.abs()));
            track.put(at, &louder, from);
        };
        match &mut self.denoiser {
            Some(denoiser) => {
                for (at, frame) in denoiser.run(pos, samples) {
                    put(&mut self.mic, &mut self.peak, at, &frame, self.pos);
                }
            }
            None => put(&mut self.mic, &mut self.peak, pos, samples, self.pos),
        }
    }

    /// The system's samples, stereo interleaved, from frame `pos`.
    pub fn push_system(&mut self, pos: i64, samples: &[f32]) {
        if self.sound.system_on {
            let gain = self.sound.system_volume;
            let louder: Vec<f32> = samples.iter().map(|s| s * gain).collect();
            self.system_peak = self.system_peak.max(peak(samples, gain));
            self.system.put(pos, &louder, self.pos);
        }
    }

    /// The loudest microphone sample since it was last read, 0 to 1 (and over, as clipped).
    pub fn take_peak(&mut self) -> f32 {
        std::mem::take(&mut self.peak)
    }

    /// The loudest sample of the system's sound since it was last read.
    pub fn take_system_peak(&mut self) -> f32 {
        std::mem::take(&mut self.system_peak)
    }

    /// The mixed track up to `LATENCY` before frame `now` of the time line,
    /// silence where a source gave nothing (nothing playing, or late): its
    /// first frame and its samples, stereo interleaved.
    pub fn pull(&mut self, now: i64) -> Option<(i64, Vec<f32>)> {
        self.pull_to(now - LATENCY)
    }

    /// The rest of the track to frame `now`, or as far as a source gave, as the recording ends.
    pub fn flush(&mut self, now: i64) -> Option<(i64, Vec<f32>)> {
        let ends = [
            (self.sound.mic_on, &self.mic),
            (self.sound.system_on, &self.system),
        ];
        let reached = ends
            .iter()
            .filter(|(on, _)| *on)
            .map(|(_, track)| track.end())
            .max()
            .unwrap_or(0);
        self.pull_to(now.max(reached))
    }

    fn pull_to(&mut self, to: i64) -> Option<(i64, Vec<f32>)> {
        if to <= self.pos {
            return None;
        }
        let from = self.pos;
        let mut out = Vec::with_capacity((to - from) as usize * 2);
        for at in from..to {
            let mic = self.mic.at(at, 0);
            for channel in 0..2 {
                out.push(soft_clip(mic + self.system.at(at, channel)));
            }
        }
        self.pos = to;
        self.mic.drop_before(to);
        self.system.drop_before(to);
        Some((from, out))
    }
}

/// A sample kept within -1 to 1, bending only what goes past 0.9.
fn soft_clip(x: f32) -> f32 {
    const KNEE: f32 = 0.9;
    if x.abs() <= KNEE {
        x
    } else {
        x.signum() * (KNEE + (1.0 - KNEE) * ((x.abs() - KNEE) / (1.0 - KNEE)).tanh())
    }
}

/// The loudest of `samples` at volume `gain`, for the meter of 설정.
pub fn peak(samples: &[f32], gain: f32) -> f32 {
    samples
        .iter()
        .fold(0.0, |m: f32, s| m.max((s * gain).abs()))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sound(mic_volume: f32, system_volume: f32, denoise: f32) -> Sound {
        Sound {
            mic_on: true,
            mic_volume,
            denoise,
            system_on: true,
            system_volume,
        }
    }

    fn tone(hz: f32, from: usize, n: usize) -> Vec<f32> {
        (from..from + n)
            .map(|i| (i as f32 * hz * std::f32::consts::TAU / 48_000.0).sin() * 0.5)
            .collect()
    }

    #[test]
    fn mixes_each_at_its_volume() {
        let mut mixer = Mixer::new(sound(1.0, 0.5, 0.0));
        let mic = tone(440.0, 0, 48_000);
        let system: Vec<f32> = tone(880.0, 0, 48_000)
            .iter()
            .flat_map(|s| [*s, *s])
            .collect();
        mixer.push_mic(0, &mic);
        mixer.push_system(0, &system);
        let (pos, out) = mixer.flush(0).unwrap();
        assert_eq!(pos, 0);
        assert_eq!(out.len(), 96_000);
        for i in [100, 12_345, 40_000] {
            let want = mic[i] + system[i * 2] * 0.5;
            assert!((out[i * 2] - want).abs() < 1e-6, "frame {i}");
            assert!((out[i * 2 + 1] - want).abs() < 1e-6, "frame {i}");
        }
    }

    #[test]
    fn fills_gaps_with_silence() {
        let mut mixer = Mixer::new(Sound {
            system_on: false,
            ..sound(1.0, 1.0, 0.0)
        });
        mixer.push_mic(0, &[0.25; 4_800]);
        // 100 ms missing, then more
        mixer.push_mic(9_600, &[0.25; 9_600]);
        let (pos, out) = mixer.pull(19_200).unwrap();
        assert_eq!((pos, out.len()), (0, 14_400 * 2));
        assert_eq!(out[4_799 * 2], 0.25);
        assert_eq!(out[4_800 * 2], 0.0);
        assert_eq!(out[9_600 * 2], 0.25);
        let (pos, out) = mixer.flush(0).unwrap();
        assert_eq!((pos, out.len()), (14_400, 4_800 * 2));
        // nothing given: silence up to now, less the wait
        let (pos, out) = mixer.pull(30_000).unwrap();
        assert_eq!((pos, out.len()), (19_200, 6_000 * 2));
        assert!(out.iter().all(|s| *s == 0.0));
    }

    #[test]
    fn off_sources_are_silent() {
        let mut mixer = Mixer::new(Sound {
            mic_on: false,
            ..sound(1.0, 1.0, 0.0)
        });
        mixer.push_mic(0, &[0.5; 480]);
        mixer.push_system(0, &[0.1; 960]);
        let (_, out) = mixer.flush(0).unwrap();
        assert!(out.iter().all(|s| (*s - 0.1).abs() < 1e-6));
        assert_eq!(mixer.take_peak(), 0.0);
    }

    #[test]
    fn clips_softly() {
        assert_eq!(soft_clip(0.5), 0.5);
        // within -1 to 1; far past the knee tanh reaches 1 in f32
        assert!(soft_clip(0.95) < 0.95 && soft_clip(0.95) > 0.9);
        assert!(soft_clip(3.0) <= 1.0 && soft_clip(3.0) > 0.99);
        assert!(soft_clip(-3.0) >= -1.0);
    }

    /// RNNoise gives each frame one frame late; the frame it gives goes at
    /// the place of the frame it was, with the dry frame of that place, so
    /// that half and half does not cancel itself.
    #[test]
    fn denoised_lines_up_with_the_dry() {
        // a voice-like sound gliding from 120 to 220 Hz, with harmonics, so that one lag fits best
        let mut phase = 0.0f32;
        let voice: Vec<f32> = (0..48_000)
            .map(|i| {
                phase += (120.0 + 100.0 * i as f32 / 48_000.0) * std::f32::consts::TAU / 48_000.0;
                (1..8)
                    .map(|k| (phase * k as f32).sin() / k as f32)
                    .sum::<f32>()
                    * 0.2
            })
            .collect();
        let mut denoiser = Denoiser::new(1.0);
        let frames = denoiser.run(0, &voice);
        assert_eq!(frames[0].0, 0);
        let wet: Vec<f32> = frames.into_iter().flat_map(|(_, frame)| frame).collect();
        let score = |lag: i64| -> f32 {
            (9_600..38_400)
                .map(|i: i64| wet[i as usize] * voice[(i + lag) as usize])
                .sum()
        };
        let best = (-480..=480)
            .max_by(|a, b| score(*a).total_cmp(&score(*b)))
            .unwrap();
        assert!(
            best.abs() <= 2,
            "RNNoise's frames are {best} frames off the dry's"
        );
    }
}
