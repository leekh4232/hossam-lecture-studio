//! The broadcast's H.264 encoder on Windows (docs/broadcast/ARCHITECTURE.md
//! 「부호화」): Media Foundation's encoder used directly, a hardware one first,
//! the system's software one otherwise. A hardware encoder is asynchronous:
//! it tells by events when it takes a frame and when one is ready. The
//! stream is Constrained Baseline, which every browser decodes, at low
//! latency with no B frames, its bitrate varying up to a peak where the
//! encoder takes that, else constant. What comes out is Annex B with SPS and
//! PPS before each key frame.

use std::ffi::c_void;
use std::mem::ManuallyDrop;
use std::time::{Duration, Instant};

use windows::core::{Interface, GUID, PWSTR};
use windows::Win32::Foundation::{E_FAIL, VARIANT_TRUE};
use windows::Win32::Media::MediaFoundation::*;
use windows::Win32::System::Com::{CoCreateInstance, CoTaskMemFree, CLSCTX_INPROC_SERVER};
use windows::Win32::System::Variant::{VARIANT, VT_BOOL};

use crate::capture::win::{hardware_h264, media_type, number, sample_of, take};

use super::{Quality, KEY_EVERY};

/// 100 ns units, Media Foundation's time.
const SECOND: i64 = 10_000_000;
/// How long a frame waits for a hardware encoder's picture; a later one
/// goes out with the next frame.
const OUTPUT_WITHIN: Duration = Duration::from_millis(30);

/// A picture encoded: Annex B, whether a key frame, and its time from the start in 100 ns.
pub struct Encoded {
    pub data: Vec<u8>,
    pub key: bool,
    pub time: i64,
}

/// What the encoder did since the stats were last taken, to tell why fewer
/// frames come out than the frame rate (TEST-PLAN R1).
#[derive(Default)]
pub struct Stats {
    /// Frames given to the encoder.
    pub fed: u32,
    /// Frames left out, as the asynchronous encoder had not asked for one.
    pub busy: u32,
    /// Pictures that came out.
    pub out: u32,
    /// Frames given whose picture did not come within OUTPUT_WITHIN.
    pub late: u32,
    /// The time waited for pictures after giving frames.
    pub waited: Duration,
}

pub struct Encoder {
    mft: IMFTransform,
    codec: Option<ICodecAPI>,
    /// A hardware encoder's events; none for a synchronous one.
    events: Option<IMFMediaEventGenerator>,
    /// Frames the asynchronous encoder asked for and was not given yet.
    wanted: u32,
    /// The bytes of an output sample, when the encoder does not make its own.
    out_size: Option<u32>,
    /// SPS and PPS, for a key frame that comes without them.
    header: Vec<u8>,
    duration: i64,
    stats: Stats,
}

impl Encoder {
    /// An encoder of NV12 of `quality`: a hardware one unless `software`, the
    /// system's software one when there is none.
    ///
    /// # Safety
    /// On a thread that called `com` and `MFStartup`.
    pub unsafe fn new(quality: Quality, software: bool) -> windows::core::Result<Self> {
        unsafe {
            if !software {
                let made = hardware_h264()
                    .ok_or_else(|| windows::core::Error::new(E_FAIL, "none listed"))
                    .and_then(|activate| {
                        let name = name_of(&activate);
                        let encoder = Self::with(activate.ActivateObject()?, quality)?;
                        Ok((name, encoder))
                    });
                match made {
                    Ok((name, encoder)) => {
                        let kind = if encoder.events.is_some() {
                            "asynchronous"
                        } else {
                            "synchronous"
                        };
                        eprintln!("the broadcast's encoder: hardware, {kind}, {name}");
                        return Ok(encoder);
                    }
                    Err(e) => eprintln!("no hardware H.264 encoder for the broadcast: {e}"),
                }
            }
            let mft: IMFTransform =
                CoCreateInstance(&CLSID_MSH264EncoderMFT, None, CLSCTX_INPROC_SERVER)?;
            eprintln!("the broadcast's encoder: software, CLSID_MSH264EncoderMFT");
            Self::with(mft, quality)
        }
    }

    /// What the encoder did since the last call.
    pub fn stats(&mut self) -> Stats {
        std::mem::take(&mut self.stats)
    }

    unsafe fn with(mft: IMFTransform, quality: Quality) -> windows::core::Result<Self> {
        let (width, height, fps) = (quality.width(), quality.height, quality.fps);
        unsafe {
            let attributes = mft.GetAttributes().ok();
            let events = match &attributes {
                Some(a) if a.GetUINT32(&MF_TRANSFORM_ASYNC).unwrap_or(0) != 0 => {
                    a.SetUINT32(&MF_TRANSFORM_ASYNC_UNLOCK, 1)?;
                    Some(mft.cast::<IMFMediaEventGenerator>()?)
                }
                _ => None,
            };
            let codec = mft.cast::<ICodecAPI>().ok();
            let varies = codec.as_ref().is_some_and(|api| vary(api, quality));
            if let Some(api) = &codec {
                if !varies {
                    keep_constant(api);
                }
                set(
                    api,
                    &CODECAPI_AVEncCommonMeanBitRate,
                    number(quality.bitrate()),
                );
                set(api, &CODECAPI_AVLowLatencyMode, yes());
                set(
                    api,
                    &CODECAPI_AVEncMPVGOPSize,
                    number(fps * KEY_EVERY.as_secs() as u32),
                );
                set(api, &CODECAPI_AVEncMPVDefaultBPictureCount, number(0));
            }
            let size = ((width as u64) << 32) | height as u64;
            let rate = ((fps as u64) << 32) | 1;
            let picture = |kind: &IMFMediaType| -> windows::core::Result<()> {
                kind.SetUINT64(&MF_MT_FRAME_SIZE, size)?;
                kind.SetUINT64(&MF_MT_FRAME_RATE, rate)?;
                kind.SetUINT64(&MF_MT_PIXEL_ASPECT_RATIO, (1 << 32) | 1)?;
                kind.SetUINT32(&MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive.0 as u32)
            };
            let out = media_type(&MFMediaType_Video, &MFVideoFormat_H264)?;
            picture(&out)?;
            out.SetUINT32(&MF_MT_AVG_BITRATE, quality.bitrate())?;
            let set_output = || -> windows::core::Result<()> {
                out.SetUINT32(
                    &MF_MT_MPEG2_PROFILE,
                    eAVEncH264VProfile_ConstrainedBase.0 as u32,
                )?;
                mft.SetOutputType(0, &out, 0).or_else(|_| {
                    // an encoder that knows only Baseline makes it constrained (no FMO, ASO or slice groups)
                    out.SetUINT32(&MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_Base.0 as u32)?;
                    mft.SetOutputType(0, &out, 0)
                })
            };
            let mut taken = set_output();
            if varies && taken.is_err() {
                if let Some(api) = &codec {
                    keep_constant(api);
                }
                taken = set_output();
            }
            taken?;
            let input = media_type(&MFMediaType_Video, &MFVideoFormat_NV12)?;
            picture(&input)?;
            input.SetUINT32(&MF_MT_DEFAULT_STRIDE, width)?;
            mft.SetInputType(0, &input, 0)?;
            let info = mft.GetOutputStreamInfo(0)?;
            let provides = (MFT_OUTPUT_STREAM_PROVIDES_SAMPLES.0
                | MFT_OUTPUT_STREAM_CAN_PROVIDE_SAMPLES.0) as u32;
            let out_size =
                (info.dwFlags & provides == 0).then(|| info.cbSize.max(width * height * 3 / 2));
            mft.ProcessMessage(MFT_MESSAGE_NOTIFY_BEGIN_STREAMING, 0)?;
            mft.ProcessMessage(MFT_MESSAGE_NOTIFY_START_OF_STREAM, 0)?;
            Ok(Self {
                header: sequence_header(&mft),
                mft,
                codec,
                events,
                wanted: 0,
                out_size,
                duration: SECOND / fps.max(1) as i64,
                stats: Stats::default(),
            })
        }
    }

    /// Encodes `nv12` of time `time` (100 ns from the start), a key frame
    /// when `key`; what came out since the last call, and whether it took the
    /// frame, which an asynchronous encoder still busy with the one before does not.
    ///
    /// # Safety
    /// On the thread that made it.
    pub unsafe fn encode(
        &mut self,
        nv12: &[u8],
        time: i64,
        key: bool,
    ) -> windows::core::Result<(Vec<Encoded>, bool)> {
        unsafe {
            let mut out = Vec::new();
            if self.events.is_some() {
                self.pump(&mut out)?;
                if self.wanted == 0 {
                    self.stats.busy += 1;
                    return Ok((out, false));
                }
                self.wanted -= 1;
            } else {
                self.drain(&mut out)?;
            }
            if key {
                if let Some(api) = &self.codec {
                    let _ = api.SetValue(&CODECAPI_AVEncVideoForceKeyFrame, &number(1));
                }
            }
            self.mft
                .ProcessInput(0, &sample_of(nv12, time, self.duration)?, 0)?;
            self.stats.fed += 1;
            if self.events.is_some() {
                let fed = Instant::now();
                let until = fed + OUTPUT_WITHIN;
                while out.is_empty() && Instant::now() < until {
                    std::thread::sleep(Duration::from_millis(2));
                    self.pump(&mut out)?;
                }
                self.stats.waited += fed.elapsed();
                if out.is_empty() {
                    self.stats.late += 1;
                }
            } else {
                self.drain(&mut out)?;
            }
            Ok((out, true))
        }
    }

    /// What an asynchronous encoder made since the last call.
    ///
    /// # Safety
    /// On the thread that made it.
    pub unsafe fn poll(&mut self) -> windows::core::Result<Vec<Encoded>> {
        let mut out = Vec::new();
        unsafe { self.pump(&mut out)? };
        Ok(out)
    }

    /// The events of an asynchronous encoder until there are none.
    unsafe fn pump(&mut self, out: &mut Vec<Encoded>) -> windows::core::Result<()> {
        let Some(events) = self.events.clone() else {
            return Ok(());
        };
        unsafe {
            loop {
                let event = match events.GetEvent(MF_EVENT_FLAG_NO_WAIT) {
                    Ok(event) => event,
                    Err(e) if e.code() == MF_E_NO_EVENTS_AVAILABLE => return Ok(()),
                    Err(e) => return Err(e),
                };
                let kind = event.GetType()?;
                if kind == METransformNeedInput.0 as u32 {
                    self.wanted += 1;
                } else if kind == METransformHaveOutput.0 as u32 {
                    self.take(out)?;
                }
            }
        }
    }

    /// Every picture a synchronous encoder has ready.
    unsafe fn drain(&mut self, out: &mut Vec<Encoded>) -> windows::core::Result<()> {
        unsafe { while self.take(out)? {} }
        Ok(())
    }

    /// One picture out of the encoder, if it has one; whether to ask again.
    unsafe fn take(&mut self, out: &mut Vec<Encoded>) -> windows::core::Result<bool> {
        unsafe {
            let sample = match self.out_size {
                Some(size) => {
                    let sample = MFCreateSample()?;
                    sample.AddBuffer(&MFCreateMemoryBuffer(size)?)?;
                    Some(sample)
                }
                None => None,
            };
            let mut buffers = [MFT_OUTPUT_DATA_BUFFER {
                dwStreamID: 0,
                pSample: ManuallyDrop::new(sample),
                dwStatus: 0,
                pEvents: ManuallyDrop::new(None),
            }];
            let mut status = 0;
            let done = self.mft.ProcessOutput(0, &mut buffers, &mut status);
            let sample = ManuallyDrop::take(&mut buffers[0].pSample);
            drop(ManuallyDrop::take(&mut buffers[0].pEvents));
            match done {
                Err(e) if e.code() == MF_E_TRANSFORM_NEED_MORE_INPUT => return Ok(false),
                Err(e) if e.code() == MF_E_TRANSFORM_STREAM_CHANGE => {
                    let kind = self.mft.GetOutputAvailableType(0, 0)?;
                    self.mft.SetOutputType(0, &kind, 0)?;
                    self.header = sequence_header(&self.mft);
                    return Ok(true);
                }
                Err(e) => return Err(e),
                Ok(()) => {}
            }
            let Some(sample) = sample else {
                return Ok(false);
            };
            let time = sample.GetSampleTime().unwrap_or(0);
            let buffer = sample.ConvertToContiguousBuffer()?;
            let (mut at, mut len) = (std::ptr::null_mut(), 0u32);
            buffer.Lock(&mut at, None, Some(&mut len))?;
            let mut data = std::slice::from_raw_parts(at, len as usize).to_vec();
            buffer.Unlock()?;
            let (key, has_header) = first_slice(&data);
            if key && !has_header {
                if self.header.is_empty() {
                    self.header = sequence_header(&self.mft);
                }
                data.splice(0..0, self.header.iter().copied());
            }
            out.push(Encoded { data, key, time });
            self.stats.out += 1;
            Ok(true)
        }
    }
}

impl Drop for Encoder {
    fn drop(&mut self) {
        // an asynchronous encoder's threads stop only so
        if let Ok(shutdown) = self.mft.cast::<IMFShutdown>() {
            let _ = unsafe { shutdown.Shutdown() };
        }
    }
}

/// An encoder's name as the system lists it.
unsafe fn name_of(activate: &IMFActivate) -> String {
    let (mut name, mut len) = (PWSTR::null(), 0u32);
    let got =
        unsafe { activate.GetAllocatedString(&MFT_FRIENDLY_NAME_Attribute, &mut name, &mut len) };
    match got {
        Ok(()) => take(name),
        Err(_) => "(no name)".into(),
    }
}

/// The SPS and PPS the encoder's output type carries, if it does.
unsafe fn sequence_header(mft: &IMFTransform) -> Vec<u8> {
    unsafe {
        let Ok(kind) = mft.GetOutputCurrentType(0) else {
            return Vec::new();
        };
        let (mut at, mut len) = (std::ptr::null_mut(), 0u32);
        if kind
            .GetAllocatedBlob(&MF_MT_MPEG_SEQUENCE_HEADER, &mut at, &mut len)
            .is_err()
            || at.is_null()
        {
            return Vec::new();
        }
        let header = std::slice::from_raw_parts(at, len as usize).to_vec();
        CoTaskMemFree(Some(at as *const c_void));
        header
    }
}

/// Whether Annex B `data`'s first slice is a key frame (IDR), and whether an SPS comes before it.
fn first_slice(data: &[u8]) -> (bool, bool) {
    let mut has_header = false;
    let mut i = 0;
    while i + 3 < data.len() {
        if data[i..i + 3] != [0, 0, 1] {
            i += 1;
            continue;
        }
        match data[i + 3] & 0x1f {
            7 => has_header = true,
            1 => return (false, has_header),
            5 => return (true, has_header),
            _ => {}
        }
        i += 3;
    }
    (false, has_header)
}

/// Sets the encoder's `key`; whether it takes it.
unsafe fn set(api: &ICodecAPI, key: &GUID, value: VARIANT) -> bool {
    match unsafe { api.SetValue(key, &value) } {
        Ok(()) => true,
        Err(e) => {
            eprintln!("the broadcast's encoder does not take {key:?}: {e}");
            false
        }
    }
}

/// The bitrate varying about its mean up to `quality`'s peak, so that a still
/// screen costs little and a new page gets what it needs, with a buffer of
/// its burst, in bytes for H.264; whether the encoder takes it.
unsafe fn vary(api: &ICodecAPI, quality: Quality) -> bool {
    let mode = number(eAVEncCommonRateControlMode_PeakConstrainedVBR.0 as u32);
    unsafe {
        let varies = set(api, &CODECAPI_AVEncCommonRateControlMode, mode)
            && set(api, &CODECAPI_AVEncCommonMaxBitRate, number(quality.peak()));
        if varies {
            set(
                api,
                &CODECAPI_AVEncCommonBufferSize,
                number(quality.burst()),
            );
        }
        varies
    }
}

/// The bitrate constant, for an encoder that does not take a varying one.
unsafe fn keep_constant(api: &ICodecAPI) {
    eprintln!("the broadcast's encoder keeps a constant bitrate");
    let mode = number(eAVEncCommonRateControlMode_CBR.0 as u32);
    unsafe { set(api, &CODECAPI_AVEncCommonRateControlMode, mode) };
}

fn yes() -> VARIANT {
    let mut variant = VARIANT::default();
    unsafe {
        (*variant.Anonymous.Anonymous).vt = VT_BOOL;
        (*variant.Anonymous.Anonymous).Anonymous.boolVal = VARIANT_TRUE;
    }
    variant
}
