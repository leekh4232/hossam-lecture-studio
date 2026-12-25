//! The broadcast's sound (docs/broadcast/ARCHITECTURE.md 「소리」): the
//! microphone, as each system's capture hears it (the recording's: WASAPI on
//! Windows, AVCaptureSession on macOS), made 48 kHz mono and encoded as Opus
//! at 32 kbps in packets of 20 ms. While the microphone is off or the
//! broadcast paused nothing goes out, but the samples are still counted so
//! that the sound's time goes on with the clock.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::Sender;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use crate::record::convert;

use super::rtc::ToRtc;

/// 20 ms at 48 kHz.
const PACKET: usize = 960;
const BITRATE: i32 = 32_000;

/// What the microphone's capture hands its samples to.
pub struct Sound {
    encoder: Mutex<Encoder>,
    /// Whether the sound goes out: the microphone on, the broadcast not paused.
    pub on: Arc<AtomicBool>,
}

struct Encoder {
    opus: opus::Encoder,
    waiting: Vec<f32>,
    /// The samples before the packet being made, from the start.
    samples: u64,
    to_rtc: Sender<ToRtc>,
}

impl Sound {
    pub fn new(to_rtc: Sender<ToRtc>, on: Arc<AtomicBool>) -> Result<Self, String> {
        let mut opus = opus::Encoder::new(48_000, opus::Channels::Mono, opus::Application::Voip)
            .map_err(|e| format!("소리 부호기를 만들지 못했습니다: {e}"))?;
        let _ = opus.set_bitrate(opus::Bitrate::Bits(BITRATE));
        Ok(Self {
            encoder: Mutex::new(Encoder {
                opus,
                waiting: Vec::with_capacity(PACKET * 2),
                samples: 0,
                to_rtc,
            }),
            on,
        })
    }

    /// Samples of the microphone, `channels` to a frame at `rate`.
    pub fn hear(&self, samples: &[f32], channels: usize, rate: u32) {
        let mono = convert::to_48k(&convert::channels(samples, channels, 1), 1, rate);
        let on = self.on.load(Ordering::Relaxed);
        let mut encoder = self.encoder.lock().unwrap();
        encoder.waiting.extend_from_slice(&mono);
        let mut packet = [0u8; 1500];
        while encoder.waiting.len() >= PACKET {
            let frame: Vec<f32> = encoder.waiting.drain(..PACKET).collect();
            let samples = encoder.samples;
            encoder.samples += PACKET as u64;
            if !on {
                continue;
            }
            match encoder.opus.encode_float(&frame, &mut packet) {
                Ok(n) => {
                    let _ = encoder.to_rtc.send(ToRtc::Audio {
                        data: packet[..n].into(),
                        samples,
                        at: Instant::now(),
                    });
                }
                Err(e) => eprintln!("cannot encode the microphone: {e}"),
            }
        }
    }
}
