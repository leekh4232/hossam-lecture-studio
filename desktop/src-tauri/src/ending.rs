//! What quit.rs (macOS) and guard_win.rs (Windows) answer the system by before
//! the app ends, the same on both, and whether it is the session that ends.

use std::sync::atomic::{AtomicBool, Ordering};

use tauri::{AppHandle, Manager};

/// Whether the closing window has something to ask about (`ENDS` and the tabs
/// of src/shell/main.ts).
pub fn asks(app: &AppHandle) -> bool {
    app.state::<crate::docs::Tabs>().unsaved()
        || crate::broadcast::going(app)
        || crate::class::on(app)
        || crate::lesson::making(app)
        || crate::youtube::uploading(app)
        || crate::export::busy()
}

static SESSION: AtomicBool = AtomicBool::new(false);

/// The system said that it logs off or shuts down, or no longer does.
pub fn set_session(ends: bool) {
    SESSION.store(ends, Ordering::SeqCst);
}

/// Whether the system logs off or shuts down, when no update goes in, which
/// would be cut off, and the app does not start again.
pub fn session() -> bool {
    // heard by the main window alone, which may be gone by then
    #[cfg(windows)]
    {
        use windows::Win32::UI::WindowsAndMessaging::{GetSystemMetrics, SM_SHUTTINGDOWN};
        if unsafe { GetSystemMetrics(SM_SHUTTINGDOWN) } != 0 {
            return true;
        }
    }
    SESSION.load(Ordering::SeqCst)
}
