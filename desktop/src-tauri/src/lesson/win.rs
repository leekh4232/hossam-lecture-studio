//! The MP4 of a lecture on Windows: the recording's Media Foundation Sink
//! Writer (src/record/win.rs), which here has the frames wait for the encoder.
//! COM's, so used on the thread that made it.

use windows::Win32::Media::MediaFoundation::{MFShutdown, MFStartup, MFSTARTUP_FULL, MF_VERSION};

use super::Format;
use crate::capture::win::com;
use crate::record::{win::Writer, Config};

/// 100 ns units, Media Foundation's time.
const SECOND: i64 = 10_000_000;

fn told(error: windows::core::Error) -> String {
    format!("영상을 쓰지 못했습니다: {}", error.message())
}

pub struct File {
    /// None once it is let go of, ahead of Media Foundation.
    writer: Option<Writer>,
    fps: i64,
    picture: Vec<u8>,
    frames: i64,
    samples: i64,
}

impl File {
    pub fn open(format: &Format) -> Result<Self, String> {
        com();
        unsafe { MFStartup(MF_VERSION, MFSTARTUP_FULL) }.map_err(told)?;
        let mut file = Self {
            writer: None,
            fps: format.fps as i64,
            picture: Vec::new(),
            frames: 0,
            samples: 0,
        };
        let config = Config {
            path: format.path.clone(),
            width: format.width,
            height: format.height,
            fps: format.fps,
            video_bitrate: format.bitrate(),
            ..Default::default()
        };
        file.writer = Some(unsafe { Writer::new(&config, false) }.map_err(told)?);
        Ok(file)
    }

    fn writer(&self) -> &Writer {
        self.writer.as_ref().unwrap()
    }

    pub fn sound(&mut self, samples: Vec<f32>) -> Result<(), String> {
        let frames = samples.len() as i64 / 2;
        unsafe { self.writer().sound(Some((self.samples, samples))) }.map_err(told)?;
        self.samples += frames;
        Ok(())
    }

    /// The next frame.
    pub fn picture(&mut self, nv12: Vec<u8>) -> Result<(), String> {
        self.picture = nv12;
        self.again()
    }

    /// The last frame once more.
    pub fn again(&mut self) -> Result<(), String> {
        let at = |frame: i64| frame * SECOND / self.fps;
        let (from, to) = (at(self.frames), at(self.frames + 1));
        let writer = self.writer();
        unsafe { writer.write(writer.video, &self.picture, from, to - from) }.map_err(told)?;
        self.frames += 1;
        Ok(())
    }

    pub fn finish(self) -> Result<(), String> {
        unsafe { self.writer().sink.Finalize() }.map_err(told)
    }
}

impl Drop for File {
    fn drop(&mut self) {
        self.writer = None;
        let _ = unsafe { MFShutdown() };
    }
}
