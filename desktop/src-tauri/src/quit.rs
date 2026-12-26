//! Quitting from the Dock, at log out or at shut down (macOS). The system asks
//! the app first (`applicationShouldTerminate:`), which tao's delegate does not
//! answer, so the app quit then without the question about changes not saved
//! that 끝내기 asks. The app answers it: with nothing to lose it keeps the
//! window's place and quits at once, so a log out goes on; else it stays and
//! closes its window as 끝내기 does, which asks about each thing first and
//! quits once the window is gone (DESIGN 「창과 탭」).

use std::ffi::c_char;
use std::sync::OnceLock;

use objc2::runtime::{AnyClass, AnyObject, Imp, Sel};
use objc2::{ffi, sel};
use tauri::{AppHandle, Manager};

use crate::docs::{Tabs, MAIN};

static APP: OnceLock<AppHandle> = OnceLock::new();

/// NSApplicationTerminateReply
const TERMINATE_CANCEL: usize = 0;
const TERMINATE_NOW: usize = 1;

extern "C-unwind" fn should_terminate(_: &AnyObject, _: Sel, _: *mut AnyObject) -> usize {
    let Some(app) = APP.get() else {
        return TERMINATE_NOW;
    };
    // the answer of an issue being registered is waited for (feedback/mod.rs)
    if crate::feedback::holds(app) {
        return TERMINATE_CANCEL;
    }
    let Some(window) = app.get_webview_window(MAIN) else {
        return TERMINATE_NOW;
    };
    if !asks(app) {
        crate::docs::keep_place(&window.as_ref().window());
        return TERMINATE_NOW;
    }
    let _ = window.close();
    TERMINATE_CANCEL
}

/// Whether the closing window has something to ask about (src/shell/main.ts).
fn asks(app: &AppHandle) -> bool {
    app.state::<Tabs>().unsaved()
        || crate::broadcast::going(app)
        || crate::class::on(app)
        || crate::lesson::making(app)
        || crate::youtube::uploading(app)
        || crate::export::busy()
}

/// Answers the system's question before it quits the app, on tao's delegate.
pub fn install(app: &AppHandle) {
    let _ = APP.set(app.clone());
    let Some(class) = AnyClass::get(c"TaoAppDelegateParent") else {
        eprintln!("cannot answer before quitting: no app delegate");
        return;
    };
    // SAFETY: the method's types are those of `applicationShouldTerminate:`
    // (NSUInteger from self, _cmd and the NSApplication), which the function has.
    let added = unsafe {
        let imp: Imp = std::mem::transmute(should_terminate as extern "C-unwind" fn(_, _, _) -> _);
        ffi::class_addMethod(
            class as *const AnyClass as *mut AnyClass,
            sel!(applicationShouldTerminate:),
            imp,
            c"Q@:@".as_ptr() as *const c_char,
        )
    };
    if !added.as_bool() {
        eprintln!("cannot answer before quitting: the delegate answers already");
    }
}
