//! The system's capture of the screen and the microphone that the recording
//! (src/record/) and the screen broadcast (src/broadcast/) both use
//! (docs/broadcast/ARCHITECTURE.md 「코드 위치」). macOS's is in Swift, built
//! into the app by build.rs (swift/Recorder.swift, swift/Broadcast.swift).

#[cfg(target_os = "macos")]
pub mod mac;
#[cfg(windows)]
pub mod win;
