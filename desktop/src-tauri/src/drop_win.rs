//! Files dropped on the window on Windows (DESIGN 「끌어 놓기」). The
//! system's drop stays off there, as it would take the web view's own drag
//! and drop (docs.rs); a file the page gets from a drop has no path, so the
//! window's page posts the files to WebView2 (`postMessageWithAdditionalObjects`,
//! src/shell/main.ts), which gives each one's path here. Only the window's own
//! page can post so: the frames of documents apart have no `chrome.webview`.
//! The message also reaches Tauri's IPC, which takes it for no command.

use std::path::PathBuf;

use tauri::WebviewWindow;
use webview2_com::Microsoft::Web::WebView2::Win32::{
    ICoreWebView2File, ICoreWebView2WebMessageReceivedEventArgs2,
};
use webview2_com::{take_pwstr, WebMessageReceivedEventHandler};
use windows_core::{Interface, PWSTR};

/// The message the window's page posts with the files of a drop.
const DROP: &str = "hv-drop";

/// Opens the files the window's page posts as dropped, as on macOS (docs::open_dropped).
pub fn listen(window: &WebviewWindow) {
    // the window itself, which the handler is called for, as docs::open_dropped takes it
    let target = window.as_ref().window();
    let _ = window.with_webview(move |webview| unsafe {
        let Ok(core) = webview.controller().CoreWebView2() else {
            return;
        };
        let handler = WebMessageReceivedEventHandler::create(Box::new(move |_, args| {
            let Some(args) = args else {
                return Ok(());
            };
            let mut text = PWSTR::null();
            if args.TryGetWebMessageAsString(&mut text).is_err() || take_pwstr(text) != DROP {
                return Ok(());
            }
            let objects = args
                .cast::<ICoreWebView2WebMessageReceivedEventArgs2>()?
                .AdditionalObjects()?;
            let mut count = 0;
            objects.Count(&mut count)?;
            let mut paths = Vec::new();
            for index in 0..count {
                let Ok(file) = objects.GetValueAtIndex(index)?.cast::<ICoreWebView2File>() else {
                    continue;
                };
                let mut path = PWSTR::null();
                file.Path(&mut path)?;
                paths.push(PathBuf::from(take_pwstr(path)));
            }
            crate::docs::open_dropped(&target, paths);
            Ok(())
        }));
        let mut token = 0;
        let _ = core.add_WebMessageReceived(&handler, &mut token);
    });
}
