//! What is kept from sleeping while something goes on.
//!
//! The window's page while it waits for something (`Awake`): WebKit puts one
//! out of sight to sleep after some seconds of nothing, and it would hear of
//! what it waits for only once something else woke it.
//!
//! The screen and the computer while they are recorded or broadcast (`Lit`):
//! someone who only talks over a page touches nothing for minutes, and the
//! screen would go dark or lock in the middle of it.

use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::Duration;

use tauri::{AppHandle, Manager};

/// Wakes the page once a second until it is dropped.
pub struct Awake(Arc<AtomicBool>);

impl Awake {
    pub fn keep(app: &AppHandle) -> Awake {
        let over = Arc::new(AtomicBool::new(false));
        let (app, ended) = (app.clone(), over.clone());
        std::thread::spawn(move || {
            while !ended.load(Ordering::SeqCst) {
                if let Some(window) = app.get_webview_window(crate::docs::MAIN) {
                    let _ = window.eval("0");
                }
                std::thread::sleep(Duration::from_secs(1));
            }
        });
        Awake(over)
    }
}

impl Drop for Awake {
    fn drop(&mut self) {
        self.0.store(true, Ordering::SeqCst);
    }
}

/// Keeps the screen on and the computer awake until it is dropped.
pub struct Lit(#[allow(dead_code)] engine::Lit);

impl Lit {
    pub fn keep() -> Lit {
        Lit(engine::Lit::keep())
    }
}

#[cfg(target_os = "macos")]
mod engine {
    use std::ffi::c_void;

    // swift/Recorder.swift
    extern "C" {
        fn hv_lit_begin() -> *mut c_void;
        fn hv_lit_end(lit: *mut c_void);
    }

    pub struct Lit(*mut c_void);

    // the activity may be ended from any thread
    unsafe impl Send for Lit {}

    impl Lit {
        pub fn keep() -> Lit {
            Lit(unsafe { hv_lit_begin() })
        }
    }

    impl Drop for Lit {
        fn drop(&mut self) {
            unsafe { hv_lit_end(self.0) }
        }
    }
}

#[cfg(windows)]
mod engine {
    use std::sync::mpsc::{channel, Sender};
    use windows::Win32::System::Power::{
        SetThreadExecutionState, ES_CONTINUOUS, ES_DISPLAY_REQUIRED, ES_SYSTEM_REQUIRED,
    };

    /// Windows keeps what a thread asked for until that thread ends: a thread of its own, which ends as this is dropped.
    pub struct Lit(#[allow(dead_code)] Sender<()>);

    impl Lit {
        pub fn keep() -> Lit {
            let (lit, dropped) = channel::<()>();
            std::thread::spawn(move || {
                unsafe {
                    SetThreadExecutionState(
                        ES_CONTINUOUS | ES_DISPLAY_REQUIRED | ES_SYSTEM_REQUIRED,
                    )
                };
                let _ = dropped.recv();
            });
            Lit(lit)
        }
    }
}

#[cfg(all(test, target_os = "macos"))]
mod tests {
    use super::Lit;

    /// Whether macOS has this process keep the display on.
    fn asked() -> bool {
        let out = std::process::Command::new("pmset")
            .args(["-g", "assertions"])
            .output()
            .unwrap();
        let mine = format!("pid {}(", std::process::id());
        String::from_utf8_lossy(&out.stdout)
            .lines()
            .any(|line| line.contains(&mine) && line.contains("PreventUserIdleDisplaySleep"))
    }

    #[test]
    fn keeps_the_screen_on_until_dropped() {
        let lit = Lit::keep();
        assert!(asked());
        drop(lit);
        assert!(!asked());
    }
}
