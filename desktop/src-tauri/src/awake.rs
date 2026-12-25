//! The window's page kept awake while it waits for something: WebKit puts one
//! out of sight to sleep after some seconds of nothing, and it would hear of
//! what it waits for only once something else woke it.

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
