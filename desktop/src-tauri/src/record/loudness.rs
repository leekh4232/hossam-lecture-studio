//! How loud a voice is as it is heard (ITU-R BS.1770-4), and what keeps its
//! peaks under a ceiling: mono at 48 kHz.

use std::collections::VecDeque;

/// A block the loudness is taken of, 400 ms, and how far apart they begin.
const BLOCK: usize = 4;
const STEP: usize = 4_800;
/// A block quieter than this is no sound at all, and one this much under the others no part of the voice.
const SILENCE: f64 = -70.0;
const UNDER: f64 = 10.0;
/// Heard from both speakers, a mono file is this much louder than from one.
const BOTH: f64 = 3.0103;

/// The two filters of BS.1770 at 48 kHz: b0, b1, b2, a1, a2.
const HEAD: [f64; 5] = [
    1.53512485958697,
    -2.69169618940638,
    1.19839281085285,
    -1.69065929318241,
    0.73248077421585,
];
const LOWS: [f64; 5] = [1.0, -2.0, 1.0, -1.99004745483398, 0.99007225036621];

/// A second order filter, with what it holds.
struct Filter([f64; 5], [f64; 2]);

impl Filter {
    fn run(&mut self, x: f64) -> f64 {
        let ([b0, b1, b2, a1, a2], [z1, z2]) = (self.0, self.1);
        let y = b0 * x + z1;
        self.1 = [b1 * x - a1 * y + z2, b2 * x - a2 * y];
        y
    }
}

/// How loud what it hears is as a whole.
pub struct Loudness {
    filters: [Filter; 2],
    /// The power of each step so far, and the step going on.
    steps: Vec<f64>,
    sum: f64,
    heard: usize,
}

impl Loudness {
    pub fn new() -> Self {
        Self {
            filters: [Filter(HEAD, [0.0; 2]), Filter(LOWS, [0.0; 2])],
            steps: Vec::new(),
            sum: 0.0,
            heard: 0,
        }
    }

    pub fn hear(&mut self, samples: &[f32]) {
        for &sample in samples {
            let [head, lows] = &mut self.filters;
            self.sum += lows.run(head.run(sample.into())).powi(2);
            self.heard += 1;
            if self.heard == STEP {
                self.steps.push(self.sum / STEP as f64);
                (self.sum, self.heard) = (0.0, 0);
            }
        }
    }

    /// The loudness in LUFS, heard from two speakers; none of what is silent or shorter than a block.
    pub fn lufs(&self) -> Option<f64> {
        let loud = |power: f64| -0.691 + 10.0 * power.log10() + BOTH;
        let mean = |blocks: &[f64]| blocks.iter().sum::<f64>() / blocks.len() as f64;
        let over = |blocks: Vec<f64>, least: f64| -> Option<Vec<f64>> {
            let kept: Vec<_> = blocks.into_iter().filter(|b| loud(*b) > least).collect();
            (!kept.is_empty()).then_some(kept)
        };
        let blocks = self.steps.windows(BLOCK).map(mean).collect();
        let heard = over(blocks, SILENCE)?;
        let least = loud(mean(&heard)) - UNDER;
        over(heard, least).map(|voice| loud(mean(&voice)))
    }
}

/// How long before a peak the sound begins to give way, 5 ms, and how much of the way back it goes in each sample after.
const AHEAD: usize = 240;
const BACK: f32 = 1.0 / 2_400.0;

/// Makes `samples` louder by `gain`, giving way around what would go past `ceiling`.
pub fn press(samples: &mut [f32], gain: f32, ceiling: f32) {
    let needs = |x: f32| (ceiling / x.abs().max(f32::EPSILON)).min(1.0);
    // the least any sample of the window needs, let go of slowly, and then its mean over
    // the window: never more than the sample in its middle needs
    let mut least: VecDeque<(usize, f32)> = VecDeque::new();
    let mut window = VecDeque::from(vec![1.0f32; AHEAD]);
    let (mut held, mut sum) = (1.0f32, AHEAD as f64);
    for sample in samples.iter_mut() {
        *sample *= gain;
    }
    // each sample's part is known once `AHEAD` more were looked at
    for i in 0..samples.len() + AHEAD - 1 {
        let need = samples.get(i).map_or(1.0, |&x| needs(x));
        while least.back().is_some_and(|(_, other)| *other >= need) {
            least.pop_back();
        }
        least.push_back((i, need));
        if least[0].0 + AHEAD <= i {
            least.pop_front();
        }
        held = least[0].1.min(held + (1.0 - held) * BACK);
        sum += f64::from(held) - f64::from(window.pop_front().unwrap_or(1.0));
        window.push_back(held);
        if let Some(at) = (i + 1).checked_sub(AHEAD) {
            let part = (sum / AHEAD as f64) as f32;
            samples[at] = (samples[at] * part).clamp(-ceiling, ceiling);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(level: f32, ms: usize) -> Vec<f32> {
        (0..ms * 48)
            .map(|i| (i as f32 * 997.0 * std::f32::consts::TAU / 48_000.0).sin() * level)
            .collect()
    }

    fn lufs(pieces: &[&[f32]]) -> Option<f64> {
        let mut loudness = Loudness::new();
        pieces.iter().for_each(|piece| loudness.hear(piece));
        loudness.lufs()
    }

    #[test]
    fn is_as_loud_as_the_standard_says() {
        // a full tone of 997 Hz from one speaker is -3.01, and from two 0
        assert!(lufs(&[&tone(1.0, 3000)]).unwrap().abs() < 0.05);
        assert!((lufs(&[&tone(0.1, 3000)]).unwrap() + 20.0).abs() < 0.05);
        // neither the silence between nor a murmur makes a voice quieter
        let (voice, still, murmur) = (tone(0.1, 4000), vec![0.0; 48 * 9000], tone(0.005, 9000));
        let all = lufs(&[&voice, &still, &murmur, &voice]).unwrap();
        assert!((all + 20.0).abs() < 0.3, "{all}");
        assert_eq!(lufs(&[&still]), None);
        assert_eq!(lufs(&[&tone(1.0, 300)]), None);
    }

    #[test]
    fn gives_way_to_peaks_alone() {
        let mut sound = tone(0.2, 1000);
        sound[24_000..24_100].fill(0.9);
        let mut pressed = sound.clone();
        press(&mut pressed, 2.0, 0.8);
        assert!(pressed.iter().all(|s| s.abs() <= 0.8));
        // the peak is as loud as may be, and what is far from it as it was asked
        assert!(pressed[24_050] > 0.79);
        for far in [0..20_000, 47_000..48_000] {
            for i in far {
                assert!((pressed[i] - sound[i] * 2.0).abs() < 0.01, "{i}");
            }
        }
        // no step where it gives way
        let part: Vec<f32> = (23_000..24_000)
            .filter(|&i| sound[i].abs() > 0.1)
            .map(|i| pressed[i] / sound[i])
            .collect();
        assert!(part.windows(2).all(|w| (w[0] - w[1]).abs() < 0.3));
    }
}
