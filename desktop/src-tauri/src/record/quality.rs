//! The qualities of a recording (DESIGN 「녹화」 품질): 720p, 1080p and 1440p
//! at 30 or 60 frames a second, with the bitrates YouTube's help gives for an
//! SDR upload (support.google.com/youtube/answer/1722171, read 2026-12-20),
//! the one recommended for this computer, and the size a picture takes in one.

use serde::{Deserialize, Serialize};

/// The heights a recording can have, each 16:9 wide.
pub const HEIGHTS: [u32; 3] = [720, 1080, 1440];

/// A quality: the height of the box the picture fits in, and frames a second.
#[derive(Clone, Copy, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct Quality {
    pub height: u32,
    pub fps: u32,
}

impl Quality {
    /// The video bitrate YouTube recommends for it, in bits a second.
    pub fn video_bitrate(self) -> u32 {
        let high = self.fps > 30;
        let mbps = match self.height {
            0..=720 if high => 7.5,
            0..=720 => 5.0,
            721..=1080 if high => 12.0,
            721..=1080 => 8.0,
            _ if high => 24.0,
            _ => 16.0,
        };
        (mbps * 1_000_000.0) as u32
    }

    /// The width of its box, 16:9.
    pub fn width(self) -> u32 {
        self.height * 16 / 9
    }
}

/// The audio of macOS: AAC-LC, 48 kHz stereo. YouTube asks for 384 kbps,
/// above the 320 kbps AudioToolbox's AAC-LC takes in stereo (with 384 the
/// writer fails as it starts, AVFoundation -11861); Windows has its own (win.rs).
pub const AUDIO_BITRATE: u32 = 320_000;

/// A quality 설정 offers, with its bitrate in Mbps as 설정 shows it.
#[derive(Serialize)]
pub struct Offered {
    #[serde(flatten)]
    pub quality: Quality,
    pub mbps: f64,
}

/// Every quality, 30 then 60 fps for each height.
pub fn offered() -> Vec<Offered> {
    HEIGHTS
        .iter()
        .flat_map(|&height| [30, 60].map(|fps| Quality { height, fps }))
        .map(|quality| Offered {
            quality,
            mbps: f64::from(quality.video_bitrate()) / 1_000_000.0,
        })
        .collect()
}

/// What the recommendation goes by.
#[derive(Clone, Copy, Debug, Deserialize)]
pub struct Computer {
    /// The system has an H.264 encoder in hardware.
    pub hardware: bool,
    /// The height in pixels of the screen the window is on.
    pub screen_height: u32,
    /// Logical processors.
    pub cpus: u32,
}

/// The recommended quality and why, as 설정 shows it.
#[derive(Clone, Debug, Serialize)]
pub struct Recommended {
    #[serde(flatten)]
    pub quality: Quality,
    pub why: String,
}

/// The quality recommended for `computer`: the tallest box the screen fills
/// (a box taller than the screen only scales the picture up), at most 1080p
/// without a hardware encoder and 720p when it has fewer than 8 processors
/// too, as the processor then encodes every frame; and 30 frames a second,
/// as a lecture's screen changes little from frame to frame and half the
/// frames take two thirds of the bitrate.
pub fn recommend(computer: Computer) -> Recommended {
    let mut height = HEIGHTS
        .iter()
        .rev()
        .copied()
        .find(|&h| computer.screen_height >= h)
        .unwrap_or(HEIGHTS[0]);
    let mut why = vec![format!("화면 높이 {}픽셀", computer.screen_height)];
    if computer.hardware {
        why.push("하드웨어 H.264 압축기 있음".into());
    } else {
        let cap = if computer.cpus >= 8 { 1080 } else { 720 };
        height = height.min(cap);
        why.push(format!(
            "하드웨어 H.264 압축기 없음(CPU {}개로 압축하므로 {cap}p까지)",
            computer.cpus
        ));
    }
    why.push("강의 화면은 30fps로 충분".into());
    Recommended {
        quality: Quality { height, fps: 30 },
        why: why.join(", "),
    }
}

/// The size of a picture `width`×`height` in the box of `quality`: the same
/// shape, never larger than it was, and even each way, as 4:2:0 needs.
pub fn fit(width: u32, height: u32, quality: Quality) -> (u32, u32) {
    let scale = (quality.width() as f64 / width as f64)
        .min(quality.height as f64 / height as f64)
        .min(1.0);
    let even = |n: f64| ((n.round() as u32) & !1).max(2);
    (even(width as f64 * scale), even(height as f64 * scale))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bitrates_are_youtubes() {
        let rate = |height, fps| Quality { height, fps }.video_bitrate();
        assert_eq!(rate(720, 30), 5_000_000);
        assert_eq!(rate(720, 60), 7_500_000);
        assert_eq!(rate(1080, 30), 8_000_000);
        assert_eq!(rate(1080, 60), 12_000_000);
        assert_eq!(rate(1440, 30), 16_000_000);
        assert_eq!(rate(1440, 60), 24_000_000);
    }

    #[test]
    fn fits_keeping_shape_and_even() {
        let q = Quality {
            height: 1080,
            fps: 30,
        };
        // a 2x window 1280x860: by height
        assert_eq!(fit(2560, 1720, q), (1606, 1080));
        // a wide screen: by width
        assert_eq!(fit(3840, 1600, q), (1920, 800));
        // smaller than the box: as it is, made even
        assert_eq!(fit(1001, 701, q), (1000, 700));
    }

    #[test]
    fn recommends_by_screen_and_encoder() {
        let pick = |hardware, screen_height, cpus| {
            recommend(Computer {
                hardware,
                screen_height,
                cpus,
            })
            .quality
        };
        assert_eq!(
            pick(true, 1964, 10),
            Quality {
                height: 1440,
                fps: 30
            }
        );
        assert_eq!(
            pick(true, 1080, 4),
            Quality {
                height: 1080,
                fps: 30
            }
        );
        assert_eq!(
            pick(true, 900, 4),
            Quality {
                height: 720,
                fps: 30
            }
        );
        assert_eq!(
            pick(false, 2160, 8),
            Quality {
                height: 1080,
                fps: 30
            }
        );
        assert_eq!(
            pick(false, 2160, 4),
            Quality {
                height: 720,
                fps: 30
            }
        );
    }
}
