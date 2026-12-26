//! What keeps the documents open on Windows when the web view or the system
//! would end them without the question about changes not saved (DESIGN
//! 「창과 탭」): the browser's own keys (F5 reads the page anew), a page whose
//! process died, and a log off or shut down.

use std::sync::{Mutex, OnceLock};
use std::time::Instant;

use tauri::{AppHandle, Manager, Runtime, WebviewWindow};
use tauri_plugin_dialog::{DialogExt, MessageDialogKind};
use webview2_com::Microsoft::Web::WebView2::Win32::{
    ICoreWebView2Settings3, COREWEBVIEW2_PROCESS_FAILED_KIND,
    COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED,
    COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED,
};
use webview2_com::ProcessFailedEventHandler;
use windows::core::w;
use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
use windows::Win32::System::Shutdown::{ShutdownBlockReasonCreate, ShutdownBlockReasonDestroy};
use windows::Win32::UI::Shell::{DefSubclassProc, SetWindowSubclass};
use windows::Win32::UI::WindowsAndMessaging::{WM_ENDSESSION, WM_QUERYENDSESSION};
use windows_core::Interface;

use crate::died::too_often;

/// Turns off the keys WebView2 has as a browser: F5 and Ctrl+R read the page
/// anew, Ctrl+F and Ctrl+P open the browser's own. The page still gets them,
/// and those that edit text stay.
pub fn no_browser_keys<R: Runtime>(window: &WebviewWindow<R>) {
    let _ = window.with_webview(|webview| unsafe {
        let off = || {
            webview
                .controller()
                .CoreWebView2()?
                .Settings()?
                .cast::<ICoreWebView2Settings3>()?
                .SetAreBrowserAcceleratorKeysEnabled(false)
        };
        if let Err(error) = off() {
            eprintln!("cannot turn off the browser's keys: {error}");
        }
    });
}

/// Reads the window's page anew once its process died, which opens its
/// documents again (src/shell/main.ts `openAgain`), as Tauri does on macOS.
/// With the browser's own process gone there is no web view left, and one
/// that dies time after time shows nothing either, as with a broken graphics
/// driver: the app says so and ends, a recording going on ending whole.
pub fn revive(window: &WebviewWindow) {
    let app = window.app_handle().clone();
    let died = Mutex::new(Vec::new());
    let _ = window.with_webview(move |webview| unsafe {
        let Ok(core) = webview.controller().CoreWebView2() else {
            return;
        };
        let handler = ProcessFailedEventHandler::create(Box::new(move |core, args| {
            let mut kind = COREWEBVIEW2_PROCESS_FAILED_KIND::default();
            if let Some(args) = args {
                args.ProcessFailedKind(&mut kind)?;
            }
            crate::died::log(&format!("a WebView2 process failed (kind {})", kind.0));
            match kind {
                COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED
                    if !too_often(&mut died.lock().unwrap(), Instant::now()) =>
                {
                    if let Some(core) = core {
                        core.Reload()?;
                    }
                }
                COREWEBVIEW2_PROCESS_FAILED_KIND_RENDER_PROCESS_EXITED
                | COREWEBVIEW2_PROCESS_FAILED_KIND_BROWSER_PROCESS_EXITED => {
                    let end = app.clone();
                    app.dialog()
                        .message("화면을 그리는 WebView2가 끝나 앱을 계속 쓸 수 없습니다. 앱을 닫습니다. 다시 실행해 주세요.\n\n저장하지 않은 PDF 변경은 임시로 보관된 것이 있으면 다시 열 때 되살릴지 묻습니다.")
                        .title(crate::docs::APP)
                        .kind(MessageDialogKind::Error)
                        .show(move |_| end.exit(1));
                }
                _ => {}
            }
            Ok(())
        }));
        let mut token = 0;
        let _ = core.add_ProcessFailed(&handler, &mut token);
    });
}

static APP: OnceLock<AppHandle> = OnceLock::new();

/// Answers the system before it logs off or shuts down, as quit.rs does on
/// macOS: with something to save or going on the app stays, and
/// asks as its window closes.
pub fn answer_shutdown(window: &WebviewWindow) {
    let _ = APP.set(window.app_handle().clone());
    let Ok(hwnd) = window.hwnd() else {
        return;
    };
    let done = unsafe { SetWindowSubclass(HWND(hwnd.0), Some(proc), 1, 0) };
    if !done.as_bool() {
        eprintln!("cannot answer before a log off");
    }
}

unsafe extern "system" fn proc(
    hwnd: HWND,
    message: u32,
    wparam: WPARAM,
    lparam: LPARAM,
    _id: usize,
    _data: usize,
) -> LRESULT {
    let app = APP.get();
    match message {
        WM_QUERYENDSESSION => {
            crate::ending::set_session(true);
            if !app.is_some_and(stays) {
                return DefSubclassProc(hwnd, message, wparam, lparam);
            }
            // what the system shows for the app that holds it up
            let _ = ShutdownBlockReasonCreate(
                hwnd,
                w!("저장하지 않은 변경이 있거나 하고 있는 일이 있습니다"),
            );
            let window = app.and_then(|app| app.get_webview_window(crate::docs::MAIN));
            // not from inside the window's own procedure
            std::thread::spawn(move || window.map(|window| window.close()));
            LRESULT(0)
        }
        WM_ENDSESSION => {
            // another program or the user may have kept the session
            crate::ending::set_session(wparam.0 != 0);
            let _ = ShutdownBlockReasonDestroy(hwnd);
            if let (true, Some(window)) = (
                wparam.0 != 0,
                app.and_then(|app| app.get_webview_window(crate::docs::MAIN)),
            ) {
                crate::docs::keep_place(&window.as_ref().window());
            }
            DefSubclassProc(hwnd, message, wparam, lparam)
        }
        _ => DefSubclassProc(hwnd, message, wparam, lparam),
    }
}

/// Whether the app is not to end yet.
fn stays(app: &AppHandle) -> bool {
    crate::feedback::holds(app) || crate::ending::asks(app)
}
