//! Commands for the automatic run that checks the app (`--features
//! test-driver`, never in a release): the plan named by HV_TEST_PLAN, its log,
//! the window and its tabs, a second run of the app, a pick and a drop, the menu bar and its items, and the
//! end of the run.

use std::path::PathBuf;

use serde::Serialize;
use tauri::{AppHandle, Manager};

/// Whether this run stays out of sight (HV_TEST_HIDDEN): no window on the
/// screen, no Dock icon and never in front, so that whoever uses the computer
/// is not disturbed. The web view works on, but draws no frames by itself.
pub fn hidden() -> bool {
    std::env::var_os("HV_TEST_HIDDEN").is_some()
}

#[tauri::command]
pub fn test_plan() -> Option<String> {
    std::fs::read_to_string(std::env::var_os("HV_TEST_PLAN")?).ok()
}

#[tauri::command]
pub fn test_log(path: PathBuf, text: String) -> Result<(), String> {
    std::fs::write(path, text).map_err(|e| e.to_string())
}

#[derive(Serialize)]
pub struct Windows {
    windows: Vec<(String, bool)>,
    title: Option<String>,
    #[serde(flatten)]
    now: crate::docs::Shown,
}

/// Every window and whether it has the focus, the title, and the tabs as
/// the shell last reported them.
#[tauri::command]
pub fn test_windows(app: AppHandle) -> Windows {
    Windows {
        title: app
            .get_webview_window(crate::docs::MAIN)
            .and_then(|window| window.title().ok()),
        windows: app
            .webview_windows()
            .iter()
            .map(|(label, window)| (label.clone(), window.is_focused().unwrap_or(false)))
            .collect(),
        now: app.state::<crate::docs::Tabs>().now.lock().unwrap().clone(),
    }
}

/// Starts the app again with `args`, as a second run from the command line,
/// and waits for it to end: it hands them to this run and quits.
#[tauri::command]
pub async fn test_second_run(args: Vec<String>) -> Result<Option<i32>, String> {
    let exe = std::env::current_exe().map_err(|e| e.to_string())?;
    let status = std::process::Command::new(exe)
        .args(args)
        .status()
        .map_err(|e| e.to_string())?;
    Ok(status.code())
}

/// Opens `path` as if the user picked it in the open dialog.
#[tauri::command]
pub fn test_pick(app: AppHandle, path: PathBuf) -> Result<(), String> {
    crate::docs::open(&app, path)
}

/// Opens `paths` as if they were dropped on the window (macOS).
#[tauri::command]
pub fn test_drop(window: tauri::Window, paths: Vec<PathBuf>) {
    crate::docs::open_dropped(&window, paths);
}

/// The window in its own dark or light look, as the system's would give it
/// (the system's own setting stays as it is).
#[tauri::command]
pub fn test_theme(window: tauri::Window, dark: bool) -> Result<(), String> {
    let theme = if dark {
        tauri::Theme::Dark
    } else {
        tauri::Theme::Light
    };
    window.set_theme(Some(theme)).map_err(|e| e.to_string())
}

/// The window's page made `width` by `height`.
#[tauri::command]
pub fn test_size(window: tauri::Window, width: f64, height: f64) -> Result<(), String> {
    window
        .set_size(tauri::LogicalSize::new(width, height))
        .map_err(|e| e.to_string())
}

/// The web view's own picture of the page (`size`) as a PNG at `path`.
#[tauri::command]
pub async fn test_snap(
    window: tauri::WebviewWindow,
    path: PathBuf,
    size: [f64; 2],
) -> Result<(), String> {
    let png = crate::snapshot::png(&window, [0.0, 0.0, size[0], size[1]], 1.0)?;
    std::fs::write(path, png).map_err(|e| e.to_string())
}

/// Runs `script` in the window `label`, one without the driver, and a while
/// `after` takes the picture of its page to `path`.
#[tauri::command]
pub async fn test_window(
    app: AppHandle,
    label: String,
    script: String,
    after: u64,
    path: PathBuf,
) -> Result<(), String> {
    let window = app.get_webview_window(&label).ok_or("no such window")?;
    window.eval(script).map_err(|e| e.to_string())?;
    std::thread::sleep(std::time::Duration::from_millis(after));
    let scale = window.scale_factor().map_err(|e| e.to_string())?;
    let size = window.inner_size().map_err(|e| e.to_string())?;
    let size = size.to_logical::<f64>(scale);
    let png = crate::snapshot::png(&window, [0.0, 0.0, size.width, size.height], 1.0)?;
    std::fs::write(path, png).map_err(|e| e.to_string())
}

#[tauri::command]
pub fn test_exit(app: AppHandle) {
    app.exit(0);
}

/// An item of the menu bar as the driver reads it: its id, text, whether it is
/// on, and its items for a submenu.
#[derive(Serialize)]
pub struct Item {
    id: String,
    text: String,
    enabled: bool,
    items: Vec<Item>,
}

fn item(kind: tauri::menu::MenuItemKind<tauri::Wry>) -> Item {
    use tauri::menu::MenuItemKind;
    let (text, enabled, items) = match &kind {
        MenuItemKind::MenuItem(i) => (i.text(), i.is_enabled(), Ok(Vec::new())),
        MenuItemKind::Submenu(s) => (s.text(), s.is_enabled(), s.items()),
        MenuItemKind::Predefined(p) => (p.text(), Ok(true), Ok(Vec::new())),
        MenuItemKind::Check(c) => (c.text(), c.is_enabled(), Ok(Vec::new())),
        MenuItemKind::Icon(i) => (i.text(), i.is_enabled(), Ok(Vec::new())),
    };
    Item {
        id: kind.id().0.clone(),
        text: text.unwrap_or_default(),
        enabled: enabled.unwrap_or(false),
        items: items.unwrap_or_default().into_iter().map(item).collect(),
    }
}

/// The menu bar of `window` as it is now (on macOS the app's).
#[tauri::command]
pub fn test_menu(window: tauri::WebviewWindow) -> Vec<Item> {
    window
        .menu()
        .and_then(|menu| menu.items().ok())
        .unwrap_or_default()
        .into_iter()
        .map(item)
        .collect()
}

/// Does what the menu item `id` does when it is clicked with `window` in front.
#[tauri::command]
pub fn test_menu_click(app: AppHandle, window: tauri::WebviewWindow, id: String) {
    crate::menu::act(&app, &window, &id);
}

/// The name, version and copyright the window of 정보 shows.
#[tauri::command]
pub fn test_about(app: AppHandle) -> [Option<String>; 3] {
    let about = crate::menu::about(&app);
    [about.name, about.version, about.copyright]
}

/// The synthetic recording of HV_TEST_RECORD (a JSON of the recording's
/// options and `out`, `seconds`, `pause`, `after`), without the page, which
/// a locked screen stops: start, go, pause, go on, stop, its result to `out`,
/// then the app ends.
pub fn record_alone(app: &AppHandle) {
    let Some(spec) = std::env::var_os("HV_TEST_RECORD") else {
        return;
    };
    let app = app.clone();
    std::thread::spawn(move || {
        use crate::record;
        use std::time::{Duration, Instant};
        let spec: serde_json::Value =
            serde_json::from_str(&std::fs::read_to_string(spec).unwrap()).unwrap();
        let secs = |key: &str| Duration::from_secs_f64(spec[key].as_f64().unwrap_or(0.0));
        std::thread::sleep(Duration::from_secs(3));
        let window = app.get_webview_window(crate::docs::MAIN).unwrap();
        let options: record::Options = serde_json::from_value(spec["options"].clone()).unwrap();
        let begun = Instant::now();
        let mut log = serde_json::Map::new();
        // a recording that fails ends by itself and tells the window why
        let ended_alone = std::sync::Arc::new(std::sync::Mutex::new(None::<String>));
        let heard = ended_alone.clone();
        tauri::Listener::listen_any(&app, "rec-ended", move |event| {
            *heard.lock().unwrap() = Some(event.payload().to_string());
        });
        let started =
            tauri::async_runtime::block_on(record::rec_start(app.clone(), window, options));
        log.insert("start".into(), serde_json::json!(started));
        if started.is_ok() {
            record::rec_go(app.clone()).unwrap();
            log.insert("phaseGo".into(), serde_json::json!(record::phase(&app)));
            std::thread::sleep(secs("seconds"));
            record::rec_pause(app.clone(), true);
            log.insert("phasePaused".into(), serde_json::json!(record::phase(&app)));
            std::thread::sleep(secs("pause"));
            record::rec_pause(app.clone(), false);
            std::thread::sleep(secs("after"));
            let ended = tauri::async_runtime::block_on(record::rec_stop(app.clone()));
            log.insert("ended".into(), serde_json::json!(ended));
        }
        log.insert(
            "endedAlone".into(),
            serde_json::json!(*ended_alone.lock().unwrap()),
        );
        log.insert(
            "ms".into(),
            serde_json::json!(begun.elapsed().as_millis() as u64),
        );
        let out = spec["out"].as_str().unwrap();
        std::fs::write(out, serde_json::to_string_pretty(&log).unwrap()).unwrap();
        app.exit(0);
    });
}

/// P2 check, not for a commit: runs `<n>.js` of the folder HV_TEST_EVAL, whose first line is
/// `//<window label>`, and writes its answer to `<n>.out`.
pub fn eval_folder(app: &AppHandle) {
    let Some(dir) = std::env::var_os("HV_TEST_EVAL").map(PathBuf::from) else {
        return;
    };
    let app = app.clone();
    std::thread::spawn(move || loop {
        std::thread::sleep(std::time::Duration::from_millis(30));
        for entry in std::fs::read_dir(&dir).into_iter().flatten().flatten() {
            let path = entry.path();
            if path.extension().is_none_or(|e| e != "js") {
                continue;
            }
            let Ok(text) = std::fs::read_to_string(&path) else { continue };
            let _ = std::fs::remove_file(&path);
            let (label, code) = text.split_once('\n').unwrap_or(("", ""));
            let (out, part) = (path.with_extension("out"), path.with_extension("part"));
            let label = label.trim_start_matches('/').to_string();
            if label == "?" {
                let all: Vec<String> = app.webview_windows().keys().cloned().collect();
                let _ = std::fs::write(&part, serde_json::to_string(&all).unwrap());
                let _ = std::fs::rename(&part, &out);
                continue;
            }
            match app.get_webview_window(&label) {
                Some(window) => {
                    let _ = window.eval_with_callback(code, move |said| {
                        let _ = std::fs::write(&part, said);
                        let _ = std::fs::rename(&part, &out);
                    });
                }
                None => {
                    let _ = std::fs::write(&out, "\"no window\"");
                }
            }
        }
    });
}
