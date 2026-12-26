//! The MP4 of a lecture on macOS: swift/Lesson.swift (AVAssetWriter), built
//! into the app by build.rs. Used on the thread that made it.

use std::ffi::{c_char, c_void, CString};

use super::Format;
use crate::record::{mac::take, quality::AUDIO_BITRATE};

extern "C" {
    fn hv_lesson_open(
        path: *const c_char,
        width: i32,
        height: i32,
        fps: i32,
        video_bitrate: i32,
        audio_bitrate: i32,
        handle: *mut *mut c_void,
    ) -> *mut c_char;
    fn hv_lesson_sound(handle: *mut c_void, samples: *const f32, frames: i32) -> *mut c_char;
    fn hv_lesson_frame(handle: *mut c_void, nv12: *const u8) -> *mut c_char;
    fn hv_lesson_finish(handle: *mut c_void) -> *mut c_char;
    fn hv_lesson_close(handle: *mut c_void);
}

/// What the Swift side said went wrong, if anything.
fn told(error: *mut c_char) -> Result<(), String> {
    take(error).map_or(Ok(()), Err)
}

pub struct File(*mut c_void);

impl File {
    pub fn open(format: &Format) -> Result<Self, String> {
        let path = CString::new(format.path.display().to_string()).map_err(|e| e.to_string())?;
        let mut handle = std::ptr::null_mut();
        told(unsafe {
            hv_lesson_open(
                path.as_ptr(),
                format.width as i32,
                format.height as i32,
                format.fps as i32,
                format.bitrate() as i32,
                AUDIO_BITRATE as i32,
                &mut handle,
            )
        })?;
        Ok(Self(handle))
    }

    pub fn sound(&mut self, samples: Vec<f32>) -> Result<(), String> {
        told(unsafe { hv_lesson_sound(self.0, samples.as_ptr(), (samples.len() / 2) as i32) })
    }

    /// The next frame.
    pub fn picture(&mut self, nv12: Vec<u8>) -> Result<(), String> {
        told(unsafe { hv_lesson_frame(self.0, nv12.as_ptr()) })
    }

    /// The last frame once more.
    pub fn again(&mut self) -> Result<(), String> {
        told(unsafe { hv_lesson_frame(self.0, std::ptr::null()) })
    }

    pub fn finish(self) -> Result<(), String> {
        told(unsafe { hv_lesson_finish(self.0) })
    }
}

impl Drop for File {
    fn drop(&mut self) {
        unsafe { hv_lesson_close(self.0) }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{lesson::tests::empty, record::mp4};

    #[test]
    fn leaves_only_the_video_in_its_folder() {
        let folder = empty("writer");
        let path = folder.join("a.mp4");
        let format = Format {
            path: path.clone(),
            width: 320,
            height: 240,
            fps: 30,
        };
        let mut file = File::open(&format).unwrap();
        file.picture(vec![128; 320 * 240 * 3 / 2]).unwrap();
        for _ in 1..30 {
            file.again().unwrap();
        }
        file.sound(vec![0.0; 48_000 * 2]).unwrap();
        file.finish().unwrap();

        // the index is moved here, not by the system
        assert!(mp4::fast_start(&path).unwrap());
        let names: Vec<_> = std::fs::read_dir(&folder)
            .unwrap()
            .map(|entry| entry.unwrap().file_name())
            .collect();
        assert_eq!(names, ["a.mp4"]);
        std::fs::remove_dir_all(&folder).unwrap();
    }
}
