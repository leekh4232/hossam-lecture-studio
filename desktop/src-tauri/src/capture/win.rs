//! Windows' capture: the picture of a window or a monitor by
//! Windows.Graphics.Capture, read back as BGRA, and the sound devices by
//! WASAPI. Its COM interfaces are not Send: each is made and used on one
//! thread, which calls `com` first.

use std::ffi::c_void;
use std::os::windows::ffi::OsStrExt;
use std::time::{Duration, Instant};

use windows::core::{Interface, GUID, PCWSTR};
use windows::Graphics::Capture::{
    Direct3D11CaptureFrame, Direct3D11CaptureFramePool, GraphicsCaptureItem, GraphicsCaptureSession,
};
use windows::Graphics::DirectX::Direct3D11::IDirect3DDevice;
use windows::Graphics::DirectX::DirectXPixelFormat;
use windows::Graphics::SizeInt32;
use windows::Win32::Foundation::{HMODULE, HWND, PROPERTYKEY};
use windows::Win32::Graphics::Direct3D::D3D_DRIVER_TYPE_HARDWARE;
use windows::Win32::Graphics::Direct3D11::*;
use windows::Win32::Graphics::Dxgi::IDXGIDevice;
use windows::Win32::Graphics::Gdi::{MonitorFromWindow, HMONITOR, MONITOR_DEFAULTTONEAREST};
use windows::Win32::Media::Audio::*;
use windows::Win32::Media::MediaFoundation::{
    IMFActivate, IMFMediaType, IMFSample, MFCreateMediaType, MFCreateMemoryBuffer, MFCreateSample,
    MFMediaType_Video, MFTEnumEx, MFVideoFormat_H264, MFT_CATEGORY_VIDEO_ENCODER,
    MFT_ENUM_FLAG_HARDWARE, MFT_ENUM_FLAG_SORTANDFILTER, MFT_REGISTER_TYPE_INFO, MF_MT_MAJOR_TYPE,
    MF_MT_SUBTYPE,
};
use windows::Win32::System::Com::StructuredStorage::PropVariantToStringAlloc;
use windows::Win32::System::Com::{
    CoCreateInstance, CoInitializeEx, CoTaskMemFree, CLSCTX_ALL, COINIT_MULTITHREADED, STGM_READ,
};
use windows::Win32::System::Performance::{QueryPerformanceCounter, QueryPerformanceFrequency};
use windows::Win32::System::Variant::{VARIANT, VT_UI4};
use windows::Win32::System::WinRT::Direct3D11::{
    CreateDirect3D11DeviceFromDXGIDevice, IDirect3DDxgiInterfaceAccess,
};
use windows::Win32::System::WinRT::Graphics::Capture::IGraphicsCaptureItemInterop;

use crate::record::{Device, Source};

/// The name of a sound device (PKEY_Device_FriendlyName).
const FRIENDLY_NAME: PROPERTYKEY = PROPERTYKEY {
    fmtid: GUID::from_u128(0xa45c254e_df1c_4efd_8020_67d146a850e0),
    pid: 14,
};
/// E_ACCESSDENIED: the microphone is off in 개인 정보 설정.
pub const ACCESS_DENIED: i32 = 0x8007_0005_u32 as i32;
/// HRESULT_FROM_WIN32(ERROR_NOT_FOUND): there is no such sound device.
pub const NOT_FOUND: i32 = 0x8007_0490_u32 as i32;

/// The window's handle, as a number to send between threads.
pub fn hwnd(window: &tauri::WebviewWindow) -> Result<isize, String> {
    window
        .hwnd()
        .map(|h| h.0 as isize)
        .map_err(|e| e.to_string())
}

pub fn com() {
    // a thread of COM of its own; already so is fine
    let _ = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
}

pub fn wide(text: &str) -> Vec<u16> {
    std::ffi::OsStr::new(text)
        .encode_wide()
        .chain([0])
        .collect()
}

/// A string COM allocated, freed.
pub fn take(text: windows::core::PWSTR) -> String {
    let owned = unsafe { text.to_string() }.unwrap_or_default();
    unsafe { CoTaskMemFree(Some(text.0 as *const c_void)) };
    owned
}

/// The microphones, and the default one's id.
pub fn microphones() -> windows::core::Result<(Vec<Device>, String)> {
    unsafe {
        let devices: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
        let all = devices.EnumAudioEndpoints(eCapture, DEVICE_STATE_ACTIVE)?;
        let mut mics = Vec::new();
        for i in 0..all.GetCount()? {
            let device = all.Item(i)?;
            let id = take(device.GetId()?);
            let name = device
                .OpenPropertyStore(STGM_READ)
                .and_then(|store| store.GetValue(&FRIENDLY_NAME))
                .and_then(|value| PropVariantToStringAlloc(&value))
                .map(take)
                .unwrap_or_else(|_| id.clone());
            mics.push(Device { id, name });
        }
        let default = devices
            .GetDefaultAudioEndpoint(eCapture, eConsole)
            .and_then(|d| d.GetId())
            .map(take)
            .unwrap_or_default();
        Ok((mics, default))
    }
}

/// What `scope` captures of window `hwnd`: the window, or the monitor it is on.
pub fn item(hwnd: isize, scope: &str) -> windows::core::Result<GraphicsCaptureItem> {
    let window = HWND(hwnd as *mut c_void);
    if scope == "display" {
        item_of_monitor(unsafe { MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST) })
    } else {
        let interop = windows::core::factory::<GraphicsCaptureItem, IGraphicsCaptureItemInterop>()?;
        unsafe { interop.CreateForWindow(window) }
    }
}

/// The capture of monitor `monitor`.
pub fn item_of_monitor(monitor: HMONITOR) -> windows::core::Result<GraphicsCaptureItem> {
    let interop = windows::core::factory::<GraphicsCaptureItem, IGraphicsCaptureItemInterop>()?;
    unsafe { interop.CreateForMonitor(monitor) }
}

/// The client of the sound of `source` (the default output's loopback, or
/// microphone `id`, the default one when empty): its capture, channels, rate
/// and whether its samples are floats.
///
/// # Safety
/// On a thread that called `com`.
pub unsafe fn open_sound(
    source: Source,
    id: &str,
) -> windows::core::Result<(IAudioClient, IAudioCaptureClient, usize, u32, bool)> {
    unsafe {
        let devices: IMMDeviceEnumerator = CoCreateInstance(&MMDeviceEnumerator, None, CLSCTX_ALL)?;
        let device = match source {
            Source::System => devices.GetDefaultAudioEndpoint(eRender, eConsole)?,
            Source::Mic if id.is_empty() => devices.GetDefaultAudioEndpoint(eCapture, eConsole)?,
            Source::Mic => {
                let id = wide(id);
                devices
                    .GetDevice(PCWSTR(id.as_ptr()))
                    .or_else(|_| devices.GetDefaultAudioEndpoint(eCapture, eConsole))?
            }
        };
        let client: IAudioClient = device.Activate(CLSCTX_ALL, None)?;
        let format = client.GetMixFormat()?;
        let flags = if matches!(source, Source::System) {
            AUDCLNT_STREAMFLAGS_LOOPBACK
        } else {
            0
        };
        // 200 ms of buffer
        let initialized =
            client.Initialize(AUDCLNT_SHAREMODE_SHARED, flags, 2_000_000, 0, format, None);
        let (channels, rate, bits) = (
            { (*format).nChannels } as usize,
            { (*format).nSamplesPerSec },
            { (*format).wBitsPerSample },
        );
        CoTaskMemFree(Some(format as *const c_void));
        initialized?;
        let capture: IAudioCaptureClient = client.GetService()?;
        client.Start()?;
        // the shared mode's mix is 32-bit float; 16-bit integers otherwise
        Ok((client, capture, channels.max(1), rate, bits == 32))
    }
}

/// A Media Foundation type of `major` and `sub`, the rest to set.
///
/// # Safety
/// After `MFStartup`.
pub unsafe fn media_type(major: &GUID, sub: &GUID) -> windows::core::Result<IMFMediaType> {
    unsafe {
        let kind = MFCreateMediaType()?;
        kind.SetGUID(&MF_MT_MAJOR_TYPE, major)?;
        kind.SetGUID(&MF_MT_SUBTYPE, sub)?;
        Ok(kind)
    }
}

/// A sample of `data` at `time` for `duration` (100 ns units).
///
/// # Safety
/// After `MFStartup`.
pub unsafe fn sample_of(data: &[u8], time: i64, duration: i64) -> windows::core::Result<IMFSample> {
    unsafe {
        let buffer = MFCreateMemoryBuffer(data.len() as u32)?;
        let mut at = std::ptr::null_mut();
        buffer.Lock(&mut at, None, None)?;
        std::ptr::copy_nonoverlapping(data.as_ptr(), at, data.len());
        buffer.Unlock()?;
        buffer.SetCurrentLength(data.len() as u32)?;
        let sample = MFCreateSample()?;
        sample.AddBuffer(&buffer)?;
        sample.SetSampleTime(time)?;
        sample.SetSampleDuration(duration)?;
        Ok(sample)
    }
}

/// The first hardware H.264 encoder Media Foundation lists, if any.
///
/// # Safety
/// After `MFStartup`.
pub unsafe fn hardware_h264() -> Option<IMFActivate> {
    unsafe {
        let output = MFT_REGISTER_TYPE_INFO {
            guidMajorType: MFMediaType_Video,
            guidSubtype: MFVideoFormat_H264,
        };
        let mut found: *mut Option<IMFActivate> = std::ptr::null_mut();
        let mut count = 0u32;
        let listed = MFTEnumEx(
            MFT_CATEGORY_VIDEO_ENCODER,
            MFT_ENUM_FLAG_HARDWARE | MFT_ENUM_FLAG_SORTANDFILTER,
            None,
            Some(&output),
            &mut found,
            &mut count,
        );
        let mut first = None;
        if !found.is_null() {
            for i in 0..count as usize {
                let activate = std::ptr::read(found.add(i));
                if first.is_none() {
                    first = activate;
                }
            }
            CoTaskMemFree(Some(found as *const c_void));
        }
        listed.ok().and(first)
    }
}

/// A number for an encoder's ICodecAPI.
pub fn number(value: u32) -> VARIANT {
    let mut variant = VARIANT::default();
    unsafe {
        (*variant.Anonymous.Anonymous).vt = VT_UI4;
        (*variant.Anonymous.Anonymous).Anonymous.ulVal = value;
    }
    variant
}

/// The packets a sound capture has now, each as samples (silence as
/// zeros, so the time goes on) and its frames, to `heard`.
///
/// # Safety
/// On the thread that opened it.
pub unsafe fn each_packet(
    capture: &IAudioCaptureClient,
    channels: usize,
    float: bool,
    mut heard: impl FnMut(&[f32], u32),
) {
    while let Ok(n) = unsafe { capture.GetNextPacketSize() } {
        if n == 0 {
            break;
        }
        let (mut data, mut frames, mut flags) = (std::ptr::null_mut(), 0u32, 0u32);
        if unsafe { capture.GetBuffer(&mut data, &mut frames, &mut flags, None, None) }.is_err() {
            break;
        }
        let count = frames as usize * channels;
        let samples: Vec<f32> =
            if data.is_null() || flags & AUDCLNT_BUFFERFLAGS_SILENT.0 as u32 != 0 {
                vec![0.0; count]
            } else if float {
                unsafe { std::slice::from_raw_parts(data as *const f32, count) }.to_vec()
            } else {
                unsafe { std::slice::from_raw_parts(data as *const i16, count) }
                    .iter()
                    .map(|s| *s as f32 / 32_768.0)
                    .collect()
            };
        let _ = unsafe { capture.ReleaseBuffer(frames) };
        heard(&samples, frames);
    }
}

/// The capture of the picture: the device, the frames, and two staging
/// textures to read them by in turn. A frame is copied to one while the one
/// copied the time before is read, so the read does not wait for the copy.
pub struct Picture {
    device: ID3D11Device,
    context: ID3D11DeviceContext,
    winrt: IDirect3DDevice,
    pool: Direct3D11CaptureFramePool,
    session: GraphicsCaptureSession,
    size: SizeInt32,
    staging: [Option<Staging>; 2],
    /// the staging texture the next frame goes to
    turn: usize,
    /// the frame copied the time before, to read next
    copied: Option<Copied>,
}

struct Staging {
    texture: ID3D11Texture2D,
    width: u32,
    height: u32,
}

/// The frame in the staging texture of the last turn: the size of its content and when it was taken.
struct Copied {
    width: usize,
    height: usize,
    taken: Instant,
}

impl Picture {
    /// Starts capturing `item`, with the yellow border around it unless
    /// `border` is false (Windows 11 can leave it out; older ones keep it).
    ///
    /// # Safety
    /// On a thread that called `com`.
    pub unsafe fn new(item: &GraphicsCaptureItem, border: bool) -> windows::core::Result<Self> {
        unsafe {
            let mut device = None;
            let mut context = None;
            D3D11CreateDevice(
                None,
                D3D_DRIVER_TYPE_HARDWARE,
                HMODULE::default(),
                D3D11_CREATE_DEVICE_BGRA_SUPPORT,
                None,
                D3D11_SDK_VERSION,
                Some(&mut device),
                None,
                Some(&mut context),
            )?;
            let device: ID3D11Device = device.unwrap();
            let winrt: IDirect3DDevice =
                CreateDirect3D11DeviceFromDXGIDevice(&device.cast::<IDXGIDevice>()?)?.cast()?;
            let size = item.Size()?;
            let pool = Direct3D11CaptureFramePool::CreateFreeThreaded(
                &winrt,
                DirectXPixelFormat::B8G8R8A8UIntNormalized,
                2,
                size,
            )?;
            let session = pool.CreateCaptureSession(item)?;
            let _ = session.SetIsCursorCaptureEnabled(true);
            if !border {
                let _ = session.SetIsBorderRequired(false);
            }
            session.StartCapture()?;
            Ok(Self {
                device,
                context: context.unwrap(),
                winrt,
                pool,
                session,
                size,
                staging: [None, None],
                turn: 0,
                copied: None,
            })
        }
    }

    /// The frame copied the time before, as `convert` makes it of the BGRA
    /// picture, its width, height and bytes to a row, with when it was taken;
    /// the newest frame since is copied for the next time.
    ///
    /// # Safety
    /// On the thread that made it.
    pub unsafe fn newest<T>(
        &mut self,
        convert: impl FnOnce(&[u8], usize, usize, usize) -> T,
    ) -> windows::core::Result<Option<(T, Instant)>> {
        unsafe {
            let previous = self.copied.take();
            let read = self.turn ^ 1;
            let mut last = None;
            while let Ok(frame) = self.pool.TryGetNextFrame() {
                last = Some(frame);
            }
            if let Some(frame) = last {
                self.copy(&frame)?;
            }
            let Some(Copied {
                width: w,
                height: h,
                taken,
            }) = previous
            else {
                return Ok(None);
            };
            let Some(staging) = &self.staging[read] else {
                return Ok(None);
            };
            let mut mapped = D3D11_MAPPED_SUBRESOURCE::default();
            self.context
                .Map(&staging.texture, 0, D3D11_MAP_READ, 0, Some(&mut mapped))?;
            let pitch = mapped.RowPitch as usize;
            let bgra = std::slice::from_raw_parts(
                mapped.pData as *const u8,
                pitch * staging.height as usize,
            );
            let converted = convert(bgra, w.max(1), h.max(1), pitch);
            self.context.Unmap(&staging.texture, 0);
            Ok(Some((converted, taken)))
        }
    }

    /// Copies `frame` to the staging texture of its turn, made anew for a new size.
    unsafe fn copy(&mut self, frame: &Direct3D11CaptureFrame) -> windows::core::Result<()> {
        unsafe {
            let size = frame.ContentSize()?;
            if size.Width != self.size.Width || size.Height != self.size.Height {
                // the window changed size: the pool follows, the output keeps its size
                self.size = size;
                self.pool.Recreate(
                    &self.winrt,
                    DirectXPixelFormat::B8G8R8A8UIntNormalized,
                    2,
                    size,
                )?;
            }
            let texture: ID3D11Texture2D = frame
                .Surface()?
                .cast::<IDirect3DDxgiInterfaceAccess>()?
                .GetInterface()?;
            let mut desc = D3D11_TEXTURE2D_DESC::default();
            texture.GetDesc(&mut desc);
            let turn = self.turn;
            if self.staging[turn]
                .as_ref()
                .is_none_or(|staging| staging.width != desc.Width || staging.height != desc.Height)
            {
                let staging_desc = D3D11_TEXTURE2D_DESC {
                    Usage: D3D11_USAGE_STAGING,
                    BindFlags: 0,
                    CPUAccessFlags: D3D11_CPU_ACCESS_READ.0 as u32,
                    MiscFlags: 0,
                    ..desc
                };
                let mut made = None;
                self.device
                    .CreateTexture2D(&staging_desc, None, Some(&mut made))?;
                self.staging[turn] = made.map(|texture| Staging {
                    texture,
                    width: desc.Width,
                    height: desc.Height,
                });
            }
            let Some(staging) = &self.staging[turn] else {
                return Ok(());
            };
            self.context.CopyResource(&staging.texture, &texture);
            // the content may be smaller than the texture while the window grows
            self.copied = Some(Copied {
                width: (size.Width as u32).min(desc.Width) as usize,
                height: (size.Height as u32).min(desc.Height) as usize,
                taken: taken(frame),
            });
            self.turn ^= 1;
            Ok(())
        }
    }
}

/// When the system took `frame`, which may have waited in the pool since; now
/// when it does not say. SystemRelativeTime is the performance counter's time
/// in 100 ns.
fn taken(frame: &Direct3D11CaptureFrame) -> Instant {
    let now = Instant::now();
    let (mut count, mut rate) = (0i64, 0i64);
    let read = unsafe {
        QueryPerformanceCounter(&mut count).and_then(|()| QueryPerformanceFrequency(&mut rate))
    };
    match (read, frame.SystemRelativeTime()) {
        (Ok(()), Ok(at)) if rate > 0 => {
            let count = (count as i128 * 10_000_000 / rate as i128) as i64;
            let ago = Duration::from_nanos((count - at.Duration).max(0) as u64 * 100);
            now.checked_sub(ago).unwrap_or(now)
        }
        _ => now,
    }
}

impl Drop for Picture {
    fn drop(&mut self) {
        let _ = self.session.Close();
        let _ = self.pool.Close();
    }
}
