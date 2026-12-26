//! What the capture gives, in the form the mixer and the encoder take: sound
//! of any channels and rate as 48 kHz mono or stereo, and (Windows) a BGRA
//! picture as NV12 of the recording's size, the form the system's H.264
//! encoder takes.

/// `samples` of `channels` to a frame as `want` channels (1 or 2): mono is
/// the average, stereo the first two or the one twice.
pub fn channels(samples: &[f32], channels: usize, want: usize) -> Vec<f32> {
    let channels = channels.max(1);
    if channels == want {
        return samples.to_vec();
    }
    samples
        .chunks_exact(channels)
        .flat_map(|frame| {
            let pair = match want {
                1 => [frame.iter().sum::<f32>() / channels as f32, 0.0],
                _ => [frame[0], frame[1.min(channels - 1)]],
            };
            pair.into_iter().take(want)
        })
        .collect()
}

/// `samples` (`channels` to a frame) at `rate` as 48 kHz, by straight lines
/// between samples; each piece on its own, which at a piece's end costs
/// less than a sample's time.
pub fn to_48k(samples: &[f32], channels: usize, rate: u32) -> Vec<f32> {
    if rate == 48_000 || rate == 0 || samples.is_empty() {
        return samples.to_vec();
    }
    let frames = samples.len() / channels;
    let out_frames = (frames as u64 * 48_000 / rate as u64) as usize;
    let step = rate as f64 / 48_000.0;
    let mut out = Vec::with_capacity(out_frames * channels);
    for i in 0..out_frames {
        let at = i as f64 * step;
        let a = (at as usize).min(frames - 1);
        let b = (a + 1).min(frames - 1);
        let t = (at - a as f64) as f32;
        for c in 0..channels {
            out.push(samples[a * channels + c] * (1.0 - t) + samples[b * channels + c] * t);
        }
    }
    out
}

/// The BGRA picture `src` (`width`×`height`, `stride` bytes to a row) as
/// NV12 of `out_w`×`out_h` (both even), each output pixel the average of what
/// it covers of the picture, in BT.709's video range as the recording's
/// colors are (a lecture's video on both systems).
pub fn bgra_to_nv12(
    src: &[u8],
    width: usize,
    height: usize,
    stride: usize,
    out_w: usize,
    out_h: usize,
) -> Vec<u8> {
    let mut out = vec![0u8; out_w * out_h * 3 / 2];
    draw(
        (src, width, height, stride),
        &mut out,
        out_w,
        [0, 0, out_w, out_h],
    );
    out
}

/// As `bgra_to_nv12`, the picture kept in its shape in the middle with
/// black around it (Windows' recording and the broadcast, whose size is fixed while the window's is not).
#[cfg(any(windows, test))]
pub fn bgra_to_nv12_boxed(
    src: &[u8],
    width: usize,
    height: usize,
    stride: usize,
    out_w: usize,
    out_h: usize,
) -> Vec<u8> {
    let mut out = black_nv12(out_w, out_h);
    draw(
        (src, width, height, stride),
        &mut out,
        out_w,
        fit(width, height, out_w, out_h),
    );
    out
}

/// The BGRA picture `src` as RGBA of `out_w`×`out_h`, kept in its shape in
/// the middle with black around it, each pixel the nearest of the picture's
/// (the small picture of the broadcast's start).
#[cfg(windows)]
pub fn bgra_to_rgba_boxed(
    src: &[u8],
    width: usize,
    height: usize,
    stride: usize,
    out_w: usize,
    out_h: usize,
) -> Vec<u8> {
    let mut out = [0, 0, 0, 255].repeat(out_w * out_h);
    let [x0, y0, box_w, box_h] = fit(width, height, out_w, out_h);
    for y in 0..box_h {
        let row = (y * height / box_h).min(height - 1) * stride;
        for x in 0..box_w {
            let i = row + (x * width / box_w).min(width - 1) * 4;
            let o = ((y0 + y) * out_w + x0 + x) * 4;
            out[o..o + 3].copy_from_slice(&[src[i + 2], src[i + 1], src[i]]);
        }
    }
    out
}

/// The box `[x, y, w, h]` (all even) of `out_w`×`out_h` that holds a
/// `width`×`height` picture in its shape, in the middle; all of it for one
/// whose shape is off by no more than the rounding to even.
#[cfg(any(windows, test))]
fn fit(width: usize, height: usize, out_w: usize, out_h: usize) -> [usize; 4] {
    let (box_w, box_h) = if width * out_h > height * out_w {
        (out_w, (height * out_w / width) & !1)
    } else {
        ((width * out_h / height) & !1, out_h)
    };
    if box_w + 2 >= out_w && box_h + 2 >= out_h {
        return [0, 0, out_w, out_h];
    }
    let (box_w, box_h) = (box_w.max(2), box_h.max(2));
    [
        ((out_w - box_w) / 2) & !1,
        ((out_h - box_h) / 2) & !1,
        box_w,
        box_h,
    ]
}

/// A black NV12 picture of `out_w`×`out_h`.
#[cfg(any(windows, test))]
pub fn black_nv12(out_w: usize, out_h: usize) -> Vec<u8> {
    let mut out = vec![16u8; out_w * out_h * 3 / 2];
    out[out_w * out_h..].fill(128);
    out
}

/// The weights of a pixel's columns and of its rows, each adding up to these
/// (6 and 7 bits), so that a color's sum of 8 bits more fits in the 21 bits
/// it has in `spread`.
const COLUMN: u64 = 1 << 6;
const ROW: u64 = 1 << 7;

/// The threads a picture is drawn on at most: a 4K one at 30 fps is too much for one.
const THREADS: usize = 4;

/// Which source pixels each of a line's output pixels covers, and how much
/// of it each is, worked out once and not at each pixel.
struct Shares {
    /// For each output pixel its first source pixel, and where in `weights` its own are.
    of: Vec<(usize, std::ops::Range<usize>)>,
    weights: Vec<u64>,
}

impl Shares {
    /// `from` source pixels over `to` output ones, each one's weights adding up to `one`.
    fn new(from: usize, to: usize, one: u64) -> Self {
        let mut weights = Vec::with_capacity(from + to);
        let of = (0..to)
            .map(|i| {
                // in `to`ths of a source pixel, of which an output pixel covers `from`
                let start = i * from;
                let first = start / to;
                let end = (start + from).div_ceil(to);
                let at = weights.len();
                let mut before = 0;
                for pixel in first..end {
                    let covered = ((pixel + 1) * to - start).min(from) as u64;
                    // the rounded sums' differences, which add up to `one` exactly
                    let sum = (covered * one + from as u64 / 2) / from as u64;
                    weights.push(sum - before);
                    before = sum;
                }
                (first, at..weights.len())
            })
            .collect();
        Self { of, weights }
    }

    /// Output pixel `i`'s first source pixel, and the weights from it on.
    fn of(&self, i: usize) -> (usize, &[u64]) {
        let (first, range) = &self.of[i];
        (*first, &self.weights[range.clone()])
    }
}

/// The BGR pixel `p` with 21 bits for each color, so that one product and
/// one sum do for the three.
fn spread(p: &[u8; 4]) -> u64 {
    let p = u32::from_le_bytes(*p) as u64;
    p & 0xff | (p & 0xff00) << 13 | (p & 0xff_0000) << 26
}

/// The average, `spread` too, of `sum`, a `spread` sum of weights adding up
/// to 1 << `bits`: the three colors rounded at once.
fn average(sum: u64, bits: u32) -> u64 {
    let each = |value: u64| value | value << 21 | value << 42;
    ((sum + each(1 << (bits - 1))) >> bits) & each(0xff)
}

/// The BGR of a `spread` pixel.
fn bgr(pixel: u64) -> [u8; 3] {
    [0, 21, 42].map(|color| (pixel >> color) as u8)
}

/// The BGRA `picture` (its bytes, width, height and bytes to a row) drawn
/// into the box `[x, y, w, h]` (all even) of NV12 `out`, `out_w` wide: each
/// pixel the average of what it covers, so that no thin line of a letter is
/// left out of a smaller picture, and the picture's own pixel at its own size.
fn draw(
    picture: (&[u8], usize, usize, usize),
    out: &mut [u8],
    out_w: usize,
    [x0, y0, box_w, box_h]: [usize; 4],
) {
    let (_, width, height, _) = picture;
    let out_h = out.len() * 2 / 3 / out_w;
    let (luma, chroma) = out.split_at_mut(out_w * out_h);
    let columns = &Shares::new(width, box_w, COLUMN);
    let rows = &Shares::new(height, box_h, ROW);
    let threads = std::thread::available_parallelism().map_or(1, |n| n.get().min(THREADS));
    // each thread has a band of whole pairs of rows, which share a row of chroma
    let pairs = (box_h / 2).div_ceil(threads);
    let luma = luma[y0 * out_w..][..box_h * out_w].chunks_mut(pairs * 2 * out_w);
    let chroma = chroma[y0 / 2 * out_w..][..box_h / 2 * out_w].chunks_mut(pairs * out_w);
    std::thread::scope(|scope| {
        for (band, (luma, chroma)) in luma.zip(chroma).enumerate() {
            let first = band * pairs * 2;
            scope.spawn(move || draw_band(picture, columns, rows, first, luma, chroma, out_w, x0));
        }
    });
}

/// The rows of the box from `first` on (even), into the whole rows `luma` and
/// `chroma` of the output, the box `x0` from their left.
#[allow(clippy::too_many_arguments)]
fn draw_band(
    (src, width, height, stride): (&[u8], usize, usize, usize),
    columns: &Shares,
    rows: &Shares,
    first: usize,
    luma: &mut [u8],
    chroma: &mut [u8],
    out_w: usize,
    x0: usize,
) {
    let box_w = columns.of.len();
    let own_size = (width, height) == (box_w, rows.of.len());
    // a source row averaged along itself, kept as the next output row may share it
    let mut line = vec![0u64; box_w];
    let mut line_of = None;
    let mut pixels = vec![0u64; box_w];
    let mut pair = vec![0u64; box_w / 2];
    let chroma = chroma.chunks_exact_mut(out_w);
    for (i, (luma, chroma)) in luma.chunks_exact_mut(out_w * 2).zip(chroma).enumerate() {
        pair.fill(0);
        for (j, luma) in luma.chunks_exact_mut(out_w).enumerate() {
            let y = first + i * 2 + j;
            if own_size {
                let (from, _) = src[y * stride..].as_chunks::<4>();
                for (pixel, from) in pixels.iter_mut().zip(from) {
                    *pixel = spread(from);
                }
            } else {
                let (from, weights) = rows.of(y);
                pixels.fill(0);
                for (row, &weight) in (from..).zip(weights) {
                    if line_of != Some(row) {
                        average_row(&src[row * stride..], columns, &mut line);
                        line_of = Some(row);
                    }
                    for (sum, &value) in pixels.iter_mut().zip(&line) {
                        *sum += value * weight;
                    }
                }
                for pixel in &mut pixels {
                    *pixel = average(*pixel, (COLUMN * ROW).trailing_zeros());
                }
            }
            for (x, (to, &pixel)) in luma[x0..][..box_w].iter_mut().zip(&pixels).enumerate() {
                *to = luma_of(&bgr(pixel));
                pair[x / 2] += pixel;
            }
        }
        let (chroma, _) = chroma[x0..][..box_w].as_chunks_mut::<2>();
        for (to, &sum) in chroma.iter_mut().zip(&pair) {
            // of four pixels
            *to = chroma_of(&bgr(average(sum, 2)));
        }
    }
}

/// The source row `from` averaged into the output's columns, `spread`.
fn average_row(from: &[u8], columns: &Shares, line: &mut [u64]) {
    let (from, _) = from.as_chunks::<4>();
    for (x, value) in line.iter_mut().enumerate() {
        let (first, weights) = columns.of(x);
        *value = from[first..][..weights.len()]
            .iter()
            .zip(weights)
            .map(|(pixel, weight)| spread(pixel) * weight)
            .sum();
    }
}

/// A half in the 16-bit fixed point of `luma_of` and `chroma_of`, added
/// before the shift to round.
const HALF: i32 = 1 << 15;

/// The Y of the BGR pixel `p`, by BT.709's video range ×65536.
fn luma_of(p: &[u8]) -> u8 {
    let [b, g, r] = [p[0], p[1], p[2]].map(i32::from);
    (((16 << 16) + HALF + 11_967 * r + 40_252 * g + 4_063 * b) >> 16) as u8
}

/// The U and V of the BGR pixel `p`, as `luma_of`.
fn chroma_of(p: &[u8]) -> [u8; 2] {
    let [b, g, r] = [p[0], p[1], p[2]].map(i32::from);
    [
        (128 << 16) + HALF - 6_593 * r - 22_191 * g + 28_783 * b,
        (128 << 16) + HALF + 28_783 * r - 26_142 * g - 2_641 * b,
    ]
    .map(|c| (c >> 16).clamp(0, 255) as u8)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn channels_mix_and_spread() {
        assert_eq!(channels(&[1.0, 0.0, 0.5, 0.5], 2, 1), vec![0.5, 0.5]);
        assert_eq!(channels(&[0.3, 0.6], 1, 2), vec![0.3, 0.3, 0.6, 0.6]);
        assert_eq!(
            channels(&[0.1, 0.2, 0.3, 0.4, 0.5, 0.6], 3, 2),
            vec![0.1, 0.2, 0.4, 0.5]
        );
    }

    #[test]
    fn resamples_to_48k() {
        let samples: Vec<f32> = (0..441).map(|i| i as f32).collect();
        let out = to_48k(&samples, 1, 44_100);
        assert_eq!(out.len(), 480);
        assert!((out[100] - 91.875).abs() < 1e-3);
    }

    #[test]
    fn white_and_black_in_video_range() {
        // 4x2: left half white, right half black
        let mut src = vec![0u8; 4 * 2 * 4];
        for y in 0..2 {
            for x in 0..2 {
                src[(y * 4 + x) * 4..(y * 4 + x) * 4 + 4].copy_from_slice(&[255, 255, 255, 255]);
            }
        }
        let out = bgra_to_nv12(&src, 4, 2, 16, 4, 2);
        assert_eq!(&out[..4], &[235, 235, 16, 16]);
        assert_eq!(&out[8..12], &[128, 128, 128, 128]);
    }

    #[test]
    fn made_smaller_by_the_average() {
        // black and white columns of a pixel, half the size: gray, no column lost
        let src: Vec<u8> = [[0u8; 4], [255; 4]].concat().repeat(2 * 4);
        let out = bgra_to_nv12(&src, 4, 4, 16, 2, 2);
        assert_eq!(out, [126, 126, 126, 126, 128, 128]);
    }

    #[test]
    fn shares_add_up() {
        for (from, to) in [(1440, 1080), (1080, 1080), (700, 1080), (3200, 1728)] {
            let shares = Shares::new(from, to, ROW);
            assert_eq!(shares.of.len(), to);
            for i in 0..to {
                let (first, weights) = shares.of(i);
                assert_eq!(weights.iter().sum::<u64>(), ROW);
                assert!(first + weights.len() <= from);
            }
        }
    }

    #[test]
    fn fixed_point_within_one_of_the_formula() {
        for r in (0..=255).step_by(15) {
            for g in (0..=255).step_by(15) {
                for b in (0..=255).step_by(15) {
                    let [rf, gf, bf] = [r, g, b].map(|c| c as f32);
                    let want = [
                        16.0 + 0.1826 * rf + 0.6142 * gf + 0.0620 * bf,
                        128.0 - 0.1006 * rf - 0.3386 * gf + 0.4392 * bf,
                        128.0 + 0.4392 * rf - 0.3989 * gf - 0.0403 * bf,
                    ];
                    let p = [b as u8, g as u8, r as u8];
                    let [u, v] = chroma_of(&p);
                    for (got, want) in [luma_of(&p), u, v].into_iter().zip(want) {
                        assert!((got as f32 - want.round()).abs() <= 1.0, "{r} {g} {b}");
                    }
                }
            }
        }
    }

    #[test]
    fn boxed_keeps_the_shape() {
        // a white 2x2 square into 8x4: white in the middle 4x4, black at the sides
        let src = vec![255u8; 2 * 2 * 4];
        let out = bgra_to_nv12_boxed(&src, 2, 2, 8, 8, 4);
        assert_eq!(&out[..8], &[16, 16, 235, 235, 235, 235, 16, 16]);
        assert_eq!(&out[32..40], &[128; 8]);
        // a window made wide while it is recorded: bands above and below, its letters as they were
        assert_eq!(fit(2560, 1080, 1440, 1080), [0, 236, 1440, 606]);
        // the size a recording takes of an odd one fills it (quality.rs `fit`)
        assert_eq!(fit(1437, 899, 1436, 898), [0, 0, 1436, 898]);
        assert_eq!(fit(1437, 899, 1726, 1080), [0, 0, 1726, 1080]);
    }
}
