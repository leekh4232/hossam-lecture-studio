//! The voices made by the computer (docs/VOICE.md). The engine runs in a
//! process of its own, this program started with `--voice`: its models take
//! gigabytes that are back when it ends, a stop is its end, and a fault in it
//! does not take the app's unsaved work along. Nothing goes off the computer.

mod convert;
mod engine;
mod hear;
pub mod models;
pub mod own;
pub mod tool;

use std::io::{self, BufRead, Write};
use std::path::PathBuf;

use serde::Deserialize;
use serde_json::{json, Value};

use crate::lesson::voice::{samples_of, write_wav};
use engine::{Engine, Voice, RATE};
use hear::Listener;

/// What `--voice` is started with, its first line: the files of the models and whose voice it is.
#[derive(Deserialize)]
struct Start {
    talker: String,
    codec: String,
    /// That which hears what was made.
    hear: String,
    temperature: f32,
    voice: Whose,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
enum Whose {
    /// One of the preset model's.
    Named(String),
    /// The user's, from the WAV the app wrote of them reading `said`.
    Of { file: PathBuf, said: String },
}

/// Each line after it: a sentence, and the WAV to write of it.
#[derive(Deserialize)]
struct Say {
    say: String,
    seed: i64,
    /// The longest it may be; one that goes on to the end of it was not going to end.
    seconds: f32,
    file: PathBuf,
}

/// The models in memory, and how freely they speak.
struct Speaker {
    engine: Engine,
    listener: Listener,
    temperature: f32,
}

/// `hossam-lecture-studio --voice`: a line of JSON for each line it reads, `{"ready":true}` for the first.
pub fn serve() {
    let mut lines = io::stdin().lock().lines().map_while(Result::ok);
    let Some(first) = lines.next() else { return };
    let mut speaker = match open(&first) {
        Ok(opened) => opened,
        Err(why) => return tell(json!({ "error": why })),
    };
    tell(json!({ "ready": true }));
    for line in lines {
        tell(say(&mut speaker, &line).unwrap_or_else(|why| json!({ "error": why })));
    }
}

fn tell(what: Value) {
    let mut out = io::stdout().lock();
    let _ = writeln!(out, "{what}").and_then(|()| out.flush());
}

fn open(line: &str) -> Result<Speaker, String> {
    let start: Start = serde_json::from_str(line).map_err(|e| e.to_string())?;
    let heard;
    let voice = match &start.voice {
        Whose::Named(name) => Voice::Named(name),
        Whose::Of { file, said } => {
            let samples =
                samples_of(file).map_err(|e| format!("참고 음성을 읽지 못했습니다: {e}"))?;
            heard = halved(&samples);
            Voice::Of(&heard, said)
        }
    };
    Ok(Speaker {
        engine: Engine::open(&start.talker, &start.codec, voice)?,
        listener: Listener::open(&start.hear)?,
        temperature: start.temperature,
    })
}

fn say(speaker: &mut Speaker, line: &str) -> Result<Value, String> {
    let one: Say = serde_json::from_str(line).map_err(|e| e.to_string())?;
    let samples = speaker
        .engine
        .say(&one.say, one.seed, speaker.temperature, one.seconds)?;
    let seconds = samples.len() as f32 / RATE as f32;
    write_wav(&one.file, &doubled(&samples)).map_err(|e| format!("음성을 쓰지 못했습니다: {e}"))?;
    // the engine counts in pieces of 80 ms
    let endless = seconds > one.seconds - 0.1;
    // what does not end is not kept, whatever is said in it
    let heard = (!endless)
        .then(|| speaker.listener.hear(&samples))
        .transpose()?;
    Ok(json!({ "endless": endless, "heard": heard }))
}

/// Half of a filter that lets what is under a quarter of the rate through: its
/// taps at 1, 3, 5… from the middle, a sinc under a Hann window. The taps
/// between are 0 and the middle one is a half.
fn taps() -> [f32; 16] {
    use std::f32::consts::PI;
    std::array::from_fn(|i| {
        let at = (2 * i + 1) as f32;
        let window = (PI * at / 66.0).cos().powi(2);
        (PI * at / 2.0).sin() / (PI * at) * window
    })
}

fn at(samples: &[f32], i: isize) -> f32 {
    let i = usize::try_from(i).ok();
    i.and_then(|i| samples.get(i)).copied().unwrap_or(0.0)
}

/// `samples` at 48 kHz as 24 kHz.
fn halved(samples: &[f32]) -> Vec<f32> {
    let taps = taps();
    let one = |i: isize| {
        let around = |(n, tap): (isize, &f32)| {
            tap * (at(samples, i - 2 * n - 1) + at(samples, i + 2 * n + 1))
        };
        at(samples, i) * 0.5 + (0..).zip(&taps).map(around).sum::<f32>()
    };
    (0..samples.len() as isize).step_by(2).map(one).collect()
}

/// `samples` at 24 kHz as 48 kHz.
fn doubled(samples: &[f32]) -> Vec<f32> {
    let taps = taps();
    let between = |i: isize| {
        let around = |(n, tap): (isize, &f32)| tap * (at(samples, i - n) + at(samples, i + 1 + n));
        2.0 * (0..).zip(&taps).map(around).sum::<f32>()
    };
    (0..samples.len() as isize)
        .flat_map(|i| [at(samples, i), between(i)])
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(hz: f32, rate: f32) -> Vec<f32> {
        let sample = |i| (i as f32 * hz * std::f32::consts::TAU / rate).sin() * 0.5;
        (0..rate as usize / 10).map(sample).collect()
    }

    /// The most two sounds differ by, away from their ends.
    fn apart(a: &[f32], b: &[f32]) -> f32 {
        assert_eq!(a.len(), b.len());
        let inner = 100..a.len() - 100;
        let apart = a[inner.clone()].iter().zip(&b[inner]);
        apart.map(|(a, b)| (a - b).abs()).fold(0.0, f32::max)
    }

    #[test]
    fn a_voice_is_the_same_at_the_engines_rate() {
        for hz in [100.0, 1000.0, 8000.0] {
            let (low, high) = (tone(hz, 24_000.0), tone(hz, 48_000.0));
            assert!(apart(&halved(&high), &low) < 0.005, "{hz}");
            assert!(apart(&doubled(&low), &high) < 0.005, "{hz}");
        }
        // what the engine's rate cannot hold is left out, not folded back into the voice
        let over = halved(&tone(18_000.0, 48_000.0));
        assert!(over[100..2300].iter().all(|s| s.abs() < 0.005));
    }
}
