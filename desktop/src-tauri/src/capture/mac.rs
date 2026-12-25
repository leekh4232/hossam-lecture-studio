//! What macOS's captures share: the number ScreenCaptureKit knows a window by.

use tauri::WebviewWindow;

/// The number of the window as ScreenCaptureKit knows it (NSWindow windowNumber).
pub fn window_number(window: &WebviewWindow) -> Result<u32, String> {
    use objc2::msg_send;
    use objc2::runtime::AnyObject;
    let ns_window = window.ns_window().map_err(|e| e.to_string())? as *mut AnyObject;
    let number: isize = unsafe { msg_send![&*ns_window, windowNumber] };
    Ok(number as u32)
}
