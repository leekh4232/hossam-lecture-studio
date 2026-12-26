//! The voice engine: qwentts.cpp (upstream/qwentts.cpp, built by build.rs) by
//! its C API, `qwen.h`. The structs here are that header's at the commit the
//! submodule is at; a test holds them against the engine's own defaults.

use std::ffi::{c_char, c_int, c_void, CStr, CString};
use std::marker::{PhantomData, PhantomPinned};
use std::ptr::null_mut;

/// The rate of what the engine hears and says.
pub const RATE: u32 = 24_000;
/// The voices of the preset model are asked for in this language, and so is the user's.
const LANGUAGE: &CStr = c"korean";

/// `struct qt_context`.
#[repr(C)]
struct Context {
    _data: [u8; 0],
    _marker: PhantomData<(*mut u8, PhantomPinned)>,
}

/// `struct qt_audio`.
#[repr(C)]
struct Audio {
    samples: *mut f32,
    n_samples: c_int,
    sample_rate: c_int,
    channels: c_int,
}

/// `struct qt_init_params`.
#[repr(C)]
struct InitParams {
    abi_version: c_int,
    talker_path: *const c_char,
    codec_path: *const c_char,
    use_fa: bool,
    clamp_fp16: bool,
    max_batch: c_int,
    codec_chunk_sec: f32,
    device: *const c_char,
}

/// `struct qt_voice_ref`.
#[repr(C)]
struct VoiceRef {
    ref_spk_emb: *mut f32,
    ref_spk_dim: c_int,
    ref_codes: *mut i32,
    ref_t: c_int,
    num_codebooks: c_int,
}

/// `struct qt_tts_params`.
#[repr(C)]
struct TtsParams {
    abi_version: c_int,
    text: *const c_char,
    lang: *const c_char,
    instruct: *const c_char,
    speaker: *const c_char,
    ref_audio_24k: *const f32,
    ref_n_samples: c_int,
    ref_text: *const c_char,
    seed: i64,
    max_new_tokens: c_int,
    temperature: f32,
    top_k: c_int,
    top_p: f32,
    repetition_penalty: f32,
    subtalker_temperature: f32,
    subtalker_top_k: c_int,
    subtalker_top_p: f32,
    dump_dir: *const c_char,
    cancel: *const c_void,
    cancel_user_data: *mut c_void,
    on_chunk: *const c_void,
    on_chunk_user_data: *mut c_void,
    ref_spk_emb: *const f32,
    ref_spk_dim: c_int,
    ref_codes: *const i32,
    ref_t: c_int,
}

extern "C" {
    fn qt_last_error() -> *const c_char;
    fn qt_log_set(
        cb: extern "C" fn(level: c_int, msg: *const c_char, user_data: *mut c_void),
        user_data: *mut c_void,
    );
    fn qt_init_default_params(p: *mut InitParams);
    fn qt_init(params: *const InitParams) -> *mut Context;
    fn qt_free(q: *mut Context);
    fn qt_extract_voice_ref(
        q: *mut Context,
        ref_audio_24k: *const f32,
        ref_n_samples: c_int,
        out: *mut VoiceRef,
    ) -> c_int;
    fn qt_voice_ref_free(r: *mut VoiceRef);
    fn qt_tts_default_params(p: *mut TtsParams);
    fn qt_synthesize(q: *mut Context, params: *const TtsParams, out: *mut Audio) -> c_int;
    fn qt_audio_free(a: *mut Audio);
    fn qt_duration_sec_to_tokens(q: *const Context, duration_sec: f32) -> c_int;
}

/// What the engine last failed of on this thread.
fn failed() -> String {
    // SAFETY: a NUL-terminated string the engine keeps until its next failure on this thread
    let why = unsafe { CStr::from_ptr(qt_last_error()) };
    why.to_string_lossy().into_owned()
}

fn text(text: &str) -> Result<CString, String> {
    CString::new(text).map_err(|_| "글에 쓸 수 없는 글자가 있습니다".into())
}

fn defaults<T>(fill: unsafe extern "C" fn(*mut T)) -> T {
    let mut params = std::mem::MaybeUninit::zeroed();
    // SAFETY: plain structs of the header's layout, for which all zeros is a value too
    unsafe {
        fill(params.as_mut_ptr());
        params.assume_init()
    }
}

/// Whether this computer has the instructions the engine is built with: those of every x64 since 2013 or so.
fn runs_here() -> bool {
    #[cfg(target_arch = "x86_64")]
    return is_x86_feature_detected!("avx2")
        && is_x86_feature_detected!("fma")
        && is_x86_feature_detected!("f16c")
        && is_x86_feature_detected!("bmi2");
    #[cfg(not(target_arch = "x86_64"))]
    true
}

/// The user's voice as the engine heard it, and what was said in it.
struct Heard {
    voice: VoiceRef,
    said: CString,
}

impl Drop for Heard {
    fn drop(&mut self) {
        // SAFETY: filled by `qt_extract_voice_ref`, or empty
        unsafe { qt_voice_ref_free(&mut self.voice) }
    }
}

/// Whose voice speaks: one the model has by name, or the one heard.
enum Who {
    Named(CString),
    Heard(Heard),
}

/// The engine with its models in memory.
pub struct Engine {
    context: *mut Context,
    who: Who,
}

/// The voice asked for: the name of one of the model's, or samples at `RATE` and what is said in them.
pub enum Voice<'a> {
    Named(&'a str),
    Of(&'a [f32], &'a str),
}

impl Engine {
    /// Loads the models at `talker` and `codec`, which takes seconds and gigabytes.
    pub fn open(talker: &str, codec: &str, voice: Voice) -> Result<Self, String> {
        if !runs_here() {
            return Err("이 컴퓨터의 CPU(AVX2 없음)에서는 음성을 만들 수 없습니다".into());
        }
        let (talker, codec) = (text(talker)?, text(codec)?);
        let mut params = defaults(qt_init_default_params);
        params.talker_path = talker.as_ptr();
        params.codec_path = codec.as_ptr();
        // SAFETY: the paths outlive the call, and what it returns is freed once, in `drop`
        let context = unsafe {
            qt_log_set(quiet, null_mut());
            qt_init(&params)
        };
        if context.is_null() {
            return Err(failed());
        }
        // made before the voice is known, so that the models are let go of when it cannot be heard
        let mut engine = Engine {
            context,
            who: Who::Named(CString::default()),
        };
        engine.who = match voice {
            Voice::Named(name) => Who::Named(text(name)?),
            Voice::Of(samples, said) => Who::Heard(engine.hear(samples, said)?),
        };
        Ok(engine)
    }

    fn hear(&self, samples: &[f32], said: &str) -> Result<Heard, String> {
        let mut heard = Heard {
            voice: VoiceRef {
                ref_spk_emb: null_mut(),
                ref_spk_dim: 0,
                ref_codes: null_mut(),
                ref_t: 0,
                num_codebooks: 0,
            },
            said: text(said)?,
        };
        let length = samples.len() as c_int;
        // SAFETY: `samples` outlives the call, which fills `voice` or leaves it empty
        let status = unsafe {
            qt_extract_voice_ref(self.context, samples.as_ptr(), length, &mut heard.voice)
        };
        if status == 0 {
            Ok(heard)
        } else {
            Err(failed())
        }
    }

    /// `say` in the voice, as samples at `RATE` of no more than `seconds`; the same `seed` says it the same way.
    pub fn say(
        &mut self,
        say: &str,
        seed: i64,
        temperature: f32,
        seconds: f32,
    ) -> Result<Vec<f32>, String> {
        let say = text(say)?;
        let mut params = defaults(qt_tts_default_params);
        params.text = say.as_ptr();
        params.lang = LANGUAGE.as_ptr();
        params.seed = seed;
        params.temperature = temperature;
        // SAFETY: only reads the rate of the engine's models
        params.max_new_tokens = unsafe { qt_duration_sec_to_tokens(self.context, seconds) };
        match &self.who {
            Who::Named(name) => params.speaker = name.as_ptr(),
            Who::Heard(Heard { voice, said }) => {
                params.ref_spk_emb = voice.ref_spk_emb;
                params.ref_spk_dim = voice.ref_spk_dim;
                params.ref_codes = voice.ref_codes;
                params.ref_t = voice.ref_t;
                params.ref_text = said.as_ptr();
            }
        }
        let mut audio = Audio {
            samples: null_mut(),
            n_samples: 0,
            sample_rate: 0,
            channels: 0,
        };
        // SAFETY: all that `params` points at outlives the call, and the samples are copied before they are freed
        unsafe {
            if qt_synthesize(self.context, &params, &mut audio) != 0 {
                return Err(failed());
            }
            let samples = if audio.samples.is_null() {
                Vec::new()
            } else {
                std::slice::from_raw_parts(audio.samples, audio.n_samples as usize).to_vec()
            };
            qt_audio_free(&mut audio);
            Ok(samples)
        }
    }
}

impl Drop for Engine {
    fn drop(&mut self) {
        // SAFETY: made by `qt_init`, and freed only here
        unsafe { qt_free(self.context) }
    }
}

/// The engine's log is not kept: it has what is said in it.
extern "C" fn quiet(_level: c_int, _message: *const c_char, _data: *mut c_void) {}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_structs_are_the_engines() {
        let init = defaults(qt_init_default_params);
        assert_eq!((init.abi_version, init.max_batch), (6, 1));
        assert!(init.use_fa && !init.clamp_fp16 && init.device.is_null());
        assert_eq!(init.codec_chunk_sec, 24.0);
        let say = defaults(qt_tts_default_params);
        assert_eq!((say.abi_version, say.seed), (6, -1));
        assert_eq!((say.max_new_tokens, say.top_k), (2048, 50));
        assert_eq!((say.temperature, say.repetition_penalty), (0.9, 1.05));
        assert_eq!((say.subtalker_top_k, say.subtalker_top_p), (50, 1.0));
        assert!(say.ref_codes.is_null() && say.ref_t == 0);
    }

    #[test]
    fn models_that_are_not_there_are_an_error() {
        let opened = Engine::open(
            "/없는 곳/talker.gguf",
            "/없는 곳/codec.gguf",
            Voice::Named("sohee"),
        );
        assert!(opened.is_err_and(|why| !why.is_empty()));
    }
}
