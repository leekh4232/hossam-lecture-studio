//! What is said in a voice: whisper.cpp (upstream/whisper.cpp, built by
//! build.rs) by hear.cpp, on the ggml of the voice engine.

use std::ffi::{c_char, c_int, c_void, CStr, CString};

use super::engine::RATE;

/// The rate of what it hears.
const HEARS: usize = 16_000;
/// What the voices speak, as the engine does.
const LANGUAGE: &CStr = c"ko";
/// The most it tells of a sentence, in bytes.
const MOST: usize = 8192;

extern "C" {
    fn hls_hear_open(model: *const c_char) -> *mut c_void;
    fn hls_hear(
        context: *mut c_void,
        samples: *const f32,
        count: c_int,
        language: *const c_char,
        threads: c_int,
        said: *mut c_char,
        room: usize,
    ) -> bool;
    fn hls_hear_close(context: *mut c_void);
}

pub struct Listener(*mut c_void);

impl Listener {
    pub fn open(model: &str) -> Result<Self, String> {
        let model = CString::new(model).map_err(|e| e.to_string())?;
        // SAFETY: the path outlives the call, and what it returns is freed once, in `drop`
        let context = unsafe { hls_hear_open(model.as_ptr()) };
        if context.is_null() {
            return Err(
                "받아쓰기 모델을 열지 못했습니다. 설정 「음성」에서 지우고 다시 받으세요".into(),
            );
        }
        Ok(Self(context))
    }

    /// What is said in `samples`, at the engine's `RATE`.
    pub fn hear(&mut self, samples: &[f32]) -> Result<String, String> {
        let samples = slower(samples);
        let threads = std::thread::available_parallelism().map_or(4, |n| n.get().min(8));
        let mut said = vec![0u8; MOST];
        // SAFETY: the samples and `said`, of the lengths told, outlive the call
        let heard = unsafe {
            hls_hear(
                self.0,
                samples.as_ptr(),
                samples.len() as c_int,
                LANGUAGE.as_ptr(),
                threads as c_int,
                said.as_mut_ptr().cast(),
                said.len(),
            )
        };
        if !heard {
            return Err("만든 음성을 받아쓰지 못했습니다".into());
        }
        let said = CStr::from_bytes_until_nul(&said).map_err(|e| e.to_string())?;
        Ok(said.to_string_lossy().trim().to_owned())
    }
}

impl Drop for Listener {
    fn drop(&mut self) {
        // SAFETY: made by `hls_hear_open`, and freed only here
        unsafe { hls_hear_close(self.0) }
    }
}

/// `samples` at `HEARS`, each between the two it falls among: enough for words to be told by.
fn slower(samples: &[f32]) -> Vec<f32> {
    let rate = RATE as usize;
    (0..samples.len() * HEARS / rate)
        .map(|i| {
            let (at, past) = (i * rate / HEARS, i * rate % HEARS);
            let next = samples.get(at + 1).copied().unwrap_or(samples[at]);
            samples[at] + (next - samples[at]) * past as f32 / HEARS as f32
        })
        .collect()
}
