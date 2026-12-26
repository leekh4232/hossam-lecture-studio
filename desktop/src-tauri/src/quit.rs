//! Quitting from the Dock, at log out or at shut down (macOS). The system asks
//! the app first (`applicationShouldTerminate:`), which tao's delegate does not
//! answer, so the app quit then without the question about changes not saved
//! that 끝내기 asks. The app answers it: with nothing to lose it keeps the
//! window's place and quits at once, so a log out goes on; else it stays and
//! closes its window as 끝내기 does, which asks about each thing first and
//! quits once the window is gone. So does the Dock's quit with a recording to
//! close or an update to put in, as a document opened meanwhile is only heard
//! while the app runs (DESIGN 「창과 탭」).

use std::ffi::c_char;
use std::sync::OnceLock;

use objc2::rc::Retained;
use objc2::runtime::{AnyClass, AnyObject, Imp, Sel};
use objc2::{ffi, msg_send, sel};
use objc2_foundation::{NSAppleEventDescriptor, NSAppleEventManager};
use tauri::{AppHandle, Manager};

use crate::docs::MAIN;
use crate::ending;
use crate::record::Phase;

static APP: OnceLock<AppHandle> = OnceLock::new();

/// NSApplicationTerminateReply
const TERMINATE_CANCEL: usize = 0;
const TERMINATE_NOW: usize = 1;

extern "C-unwind" fn should_terminate(_: &AnyObject, _: Sel, _: *mut AnyObject) -> usize {
    let Some(app) = APP.get() else {
        return TERMINATE_NOW;
    };
    ending::set_session(false);
    // the answer of an issue being registered is waited for (feedback/mod.rs),
    // and an update going in, after which the app ends by itself: asking for
    // an administrator, that waits for this thread, as the exit would for it
    if crate::feedback::holds(app) || crate::update::goes_in(app) {
        return TERMINATE_CANCEL;
    }
    let session = logs_out();
    if let Some(window) = app.get_webview_window(MAIN) {
        let ends_slowly = crate::record::phase(app) != Phase::Idle || crate::update::waits(app);
        if ending::asks(app) || (!session && ends_slowly) {
            let _ = window.close();
            return TERMINATE_CANCEL;
        }
        crate::docs::keep_place(&window.as_ref().window());
    }
    ending::set_session(session);
    TERMINATE_NOW
}

/// Whether the quit the system asks about is of a log out, restart or shut
/// down, which its Apple event says; the Dock's says nothing.
fn logs_out() -> bool {
    // kAEQuitReason, and kAEQuitAll, which ends every app and not the session
    const REASON: u32 = u32::from_be_bytes(*b"why?");
    const QUIT_ALL: u32 = u32::from_be_bytes(*b"quia");
    NSAppleEventManager::sharedAppleEventManager()
        .currentAppleEvent()
        .is_some_and(|event| {
            // SAFETY: the types are those of the method, which the crate has
            // only with all of CoreServices
            let reason: Option<Retained<NSAppleEventDescriptor>> =
                unsafe { msg_send![&event, attributeDescriptorForKeyword: REASON] };
            reason.is_some_and(|reason| reason.enumCodeValue() != QUIT_ALL)
        })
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
