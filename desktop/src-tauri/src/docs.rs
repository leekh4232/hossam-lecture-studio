//! The window and its tabs (DESIGN 「창과 탭」, 「열기」): one window of the
//! one app that runs, with a tab for each document. The window's page (the
//! shell, src/shell/) keeps the tabs; the app hands it the documents to open
//! and keeps what it reports of the tabs for the title and the menu bar.
//!
//! A window made in a synchronous command or an event handler deadlocks
//! with WebView2 on Windows (tauri `WebviewWindowBuilder::new`, 「Known
//! issues」), which a document opened in a window of its own did; the window
//! is made in the setup, or else on a thread of its own (`show`).

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

use serde::{Deserialize, Serialize};
use tauri::webview::NewWindowResponse;
use tauri::{AppHandle, Emitter, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

use crate::files::Picked;
use crate::store::Store;

pub const APP: &str = "Hossam Lecture Studio";
/// The label of the one window.
pub const MAIN: &str = "main";

/// A tab as the shell reports it: its number, the name of the document it
/// shows, none for a tab that shows none, and which viewer shows it (`pdf`,
/// also for the first screen, `md`, `html`, `slidev` or `lesson`).
#[derive(Clone, Deserialize, Serialize)]
pub struct Tab {
    pub id: u32,
    pub name: Option<String>,
    #[serde(default)]
    pub view: String,
}

/// A document for the shell to open, by its path, by which the shell finds a
/// tab showing it and puts it in the recent list once it opens it.
#[derive(Clone, Serialize)]
pub struct Opening {
    path: PathBuf,
}

/// The tabs of the window and the one shown, as the shell last reported them.
#[derive(Clone, Default, Serialize)]
pub struct Shown {
    pub tabs: Vec<Tab>,
    pub shown: Option<u32>,
}

/// The tabs, the documents to open that the shell has not taken yet,
/// whether a thread is making the window, whether the app ends for sure, and
/// whether a document has changes not saved (ending.rs).
#[derive(Default)]
pub struct Tabs {
    pub now: Mutex<Shown>,
    openings: Mutex<Vec<Opening>>,
    making: AtomicBool,
    held: AtomicBool,
    dirty: AtomicBool,
}

impl Tabs {
    /// Whether a tab has changes not saved, for what the system is answered (ending.rs).
    pub fn unsaved(&self) -> bool {
        self.dirty.load(Ordering::SeqCst)
    }
}

/// The window's title: the name of the document of the tab shown, as each
/// system has it (macOS the name alone), or the app's name for none.
fn title(name: Option<&str>) -> String {
    match name {
        None => APP.into(),
        Some(name) if cfg!(target_os = "macos") => name.into(),
        Some(name) => format!("{name} - {APP}"),
    }
}

/// The kinds of document the app opens, by their extensions (DESIGN 「범위」).
pub const KINDS: [&str; 7] = ["pdf", "md", "markdown", "ipynb", "html", "htm", "lecture"];

/// The documents on a command line, as given to this run or to a second
/// one, whose paths may be relative to `cwd`; on Windows a file opened from
/// the system comes this way too (파일 연결).
pub fn documents_in(args: impl IntoIterator<Item = String>, cwd: &Path) -> Vec<PathBuf> {
    args.into_iter()
        .filter(|arg| !arg.starts_with('-'))
        .map(|arg| cwd.join(arg))
        .filter(|path| is_document(path))
        .collect()
}

/// The lecture, or for want of one the draft of it, that `path` is or its folder has.
fn lecture_in(path: &Path) -> Option<PathBuf> {
    crate::lesson::of(path).or_else(|| crate::lesson::draft_of(path))
}

/// Whether the app opens the file at `path`, by its kind; a lecture's folder, its lesson.json and its draft.json too.
fn is_document(path: &Path) -> bool {
    lecture_in(path).is_some()
        || path.is_file()
            && path
                .extension()
                .and_then(|ext| ext.to_str())
                .is_some_and(|ext| KINDS.contains(&ext.to_ascii_lowercase().as_str()))
}

/// The window's size and place as 창 크기·자리 기억 keeps them: its place in
/// physical pixels, as screens of different scales share them (Windows), its
/// size in logical pixels, and whether it was maximized; the size and place
/// are those it had before it was maximized or went full screen.
#[derive(Clone, Copy, Deserialize, Serialize)]
struct Place {
    x: f64,
    y: f64,
    width: f64,
    height: f64,
    maximized: bool,
}

/// The size of the window when no place is kept.
const SIZE: (f64, f64) = (1280.0, 860.0);

fn remembers(store: &Store) -> bool {
    store
        .app("rememberWindow")
        .and_then(|on| on.as_bool())
        .unwrap_or(true)
}

fn kept(store: &Store) -> Option<Place> {
    serde_json::from_value(store.app("window")?).ok()
}

/// Whether the title bar of a window at `at` is on the work area at `[x, y]` of
/// `[width, height]`, in physical pixels. On Windows a window has a border
/// nobody sees, some 7 pixels at 100 %, which is off the screen's left when the
/// window stands at its edge.
fn holds([x, y]: [f64; 2], [width, height]: [f64; 2], scale: f64, at: (f64, f64)) -> bool {
    let border = if cfg!(windows) { 8.0 * scale } else { 1.0 };
    at.0 >= x - border && at.0 < x + width - 40.0 && at.1 >= y - 1.0 && at.1 < y + height - 40.0
}

/// The kept place to make the window at, when the app remembers it, and the
/// scale of the screen its title bar is on, made to fit that screen's work
/// area. A place on no screen now (a screen taken away) keeps its size, made
/// to fit the first screen, and lets the system place the window (no scale).
fn place_to_make(app: &AppHandle) -> Option<(Place, Option<f64>)> {
    let store = app.state::<Store>();
    if !remembers(&store) {
        return None;
    }
    let mut place = kept(&store)?;
    let screens = app.available_monitors().ok()?;
    // the title bar's left end on the screen's work area, in physical pixels
    let holding = screens.iter().find(|screen| {
        let area = screen.work_area();
        holds(
            [area.position.x, area.position.y].map(f64::from),
            [area.size.width, area.size.height].map(f64::from),
            screen.scale_factor(),
            (place.x, place.y),
        )
    });
    if let Some(screen) = holding.or(screens.first()) {
        let area = screen
            .work_area()
            .size
            .to_logical::<f64>(screen.scale_factor());
        place.width = place.width.min(area.width);
        place.height = place.height.min(area.height);
    }
    Some((place, holding.map(|screen| screen.scale_factor())))
}

/// Keeps the window's size and place for the next run (창 크기·자리 기억), as it
/// closes. Maximized or in full screen, the size and place it had before stay.
pub fn keep_place(window: &tauri::Window) {
    let store = window.state::<Store>();
    if !remembers(&store) || window.is_minimized().unwrap_or(true) {
        return;
    }
    let full = window.is_fullscreen().unwrap_or(false);
    let maximized = window.is_maximized().unwrap_or(false);
    let mut place = kept(&store).unwrap_or(Place {
        x: 0.0,
        y: 0.0,
        width: SIZE.0,
        height: SIZE.1,
        maximized: false,
    });
    if !full {
        place.maximized = maximized;
    }
    if !full && !maximized {
        let (Ok(scale), Ok(at), Ok(size)) = (
            window.scale_factor(),
            window.outer_position(),
            window.inner_size(),
        ) else {
            return;
        };
        let size = size.to_logical::<f64>(scale);
        (place.x, place.y) = (f64::from(at.x), f64::from(at.y));
        (place.width, place.height) = (size.width, size.height);
    }
    if let Err(error) = store.put_app("window", serde_json::json!(place)) {
        eprintln!("cannot keep the window's place: {error}");
    }
}

/// What every window of the app's own pages has on Windows: WebView2's data
/// beside the program for the portable zip, not in %LOCALAPPDATA%.
#[cfg(windows)]
pub fn windows_webview<R: tauri::Runtime, M: Manager<R>>(
    builder: WebviewWindowBuilder<'_, R, M>,
) -> WebviewWindowBuilder<'_, R, M> {
    match crate::store::portable() {
        Some(dir) => builder.data_directory(dir.join("webview")),
        None => builder,
    }
}

/// Makes the window, with the shell's page, where it was last (창 크기·자리 기억).
pub fn new_window(app: &AppHandle) -> tauri::Result<WebviewWindow> {
    let mut builder = WebviewWindowBuilder::new(app, MAIN, WebviewUrl::App("index.html".into()))
        .title(APP)
        .inner_size(SIZE.0, SIZE.1)
        .initialization_script_for_all_frames(include_str!("no-reload.js"))
        // a web link of a document, which opens a window of its own, goes to the browser
        .on_new_window(|url, _| {
            crate::menu::browse_web(url.as_str());
            NewWindowResponse::Deny
        });
    #[cfg(feature = "test-driver")]
    if crate::test_driver::hidden() {
        builder = builder.visible(false).focused(false);
    }
    let place = place_to_make(app);
    if let Some((place, scale)) = place {
        builder = builder
            .inner_size(place.width, place.height)
            // on Windows below, once the size it goes back to is right
            .maximized(place.maximized && !cfg!(windows));
        builder = match scale {
            Some(scale) => builder.position(place.x / scale, place.y / scale),
            None => builder.center(),
        };
    }
    // On Windows the system's file drop would take the web view's own drag and
    // drop, which the 「쪽」 mode and the bookmarks reorder with; there a file
    // dropped comes to the page, which hands it over with its path (drop_win.rs).
    #[cfg(windows)]
    let builder = windows_webview(builder.disable_drag_drop_handler());
    // the window's own menu bar on Windows (menu.rs)
    #[cfg(not(target_os = "macos"))]
    let (builder, lists) = {
        let (bar, lists) = crate::menu::build(app)?;
        (builder.menu(bar), lists)
    };
    let window = builder.build()?;
    #[cfg(windows)]
    {
        crate::drop_win::listen(&window);
        crate::guard_win::no_browser_keys(&window);
        crate::guard_win::revive(&window);
        crate::guard_win::answer_shutdown(&window);
    }
    // The size above is the client area before the menu bar comes, which then
    // takes its height from it, so a window kept shrank by the menu bar at each
    // start: the kept size once more, now that the bar is there. Windows also
    // turns the logical place above into physical pixels by another screen's
    // scale when the screens' scales differ: the physical place kept, once more
    // (unconfirmed, ARCHITECTURE 「확인하지 못한 것」)
    #[cfg(windows)]
    if let Some((place, scale)) = place {
        let _ = window.set_size(tauri::LogicalSize::new(place.width, place.height));
        if scale.is_some() {
            let _ = window.set_position(tauri::PhysicalPosition::new(place.x, place.y));
        }
        if place.maximized {
            let _ = window.maximize();
        }
    }
    #[cfg(not(target_os = "macos"))]
    crate::menu::keep(app, MAIN, lists);
    Ok(window)
}

/// Whether the app's window is there or being made, as for a document opened while the app ends.
pub fn has_window(app: &AppHandle) -> bool {
    app.state::<Tabs>().making.load(Ordering::SeqCst) || app.get_webview_window(MAIN).is_some()
}

pub fn to_front(window: &WebviewWindow) {
    #[cfg(feature = "test-driver")]
    if crate::test_driver::hidden() {
        return;
    }
    let _ = window.unminimize();
    let _ = window.show();
    let _ = window.set_focus();
}

/// Brings the window to the front and has the shell take the documents to
/// open. With no window, as while the app quits or after it was closed on
/// macOS, a new one is made on a thread of its own, never in the command or
/// handler that got here, and only one at a time; it takes the documents as it
/// starts. Once the app ends for sure none is made, and they wait for its next start.
fn show(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(MAIN) {
        to_front(&window);
        let _ = window.emit_to(MAIN, "opening", ());
        return;
    }
    if app.state::<Tabs>().held.load(Ordering::SeqCst)
        || app.state::<Tabs>().making.swap(true, Ordering::SeqCst)
    {
        return;
    }
    let app = app.clone();
    std::thread::spawn(move || {
        if let Err(error) = new_window(&app) {
            eprintln!("cannot make the window: {error}");
        }
        app.state::<Tabs>().making.store(false, Ordering::SeqCst);
    });
}

/// What the documents opened as the app ended are kept in, in its data folder.
const LEFT: &str = "open-next.json";

/// The app ends for sure: documents opened from now wait for its next start.
pub fn hold(app: &AppHandle) {
    app.state::<Tabs>().held.store(true, Ordering::SeqCst);
}

/// Keeps the documents opened since `hold` for the app's next start, and gives whether there are any.
pub fn leave(app: &AppHandle) -> bool {
    let tabs = app.state::<Tabs>();
    tabs.held.load(Ordering::SeqCst)
        && leave_in(
            app.state::<Store>().root(),
            &std::mem::take(&mut *tabs.openings.lock().unwrap()),
        )
}

fn leave_in(root: &Path, openings: &[Opening]) -> bool {
    let paths: Vec<_> = openings.iter().map(|opening| &opening.path).collect();
    !paths.is_empty()
        && serde_json::to_vec(&paths)
            .map_err(std::io::Error::from)
            .and_then(|paths| std::fs::write(root.join(LEFT), paths))
            .inspect_err(|error| eprintln!("cannot keep the documents opened: {error}"))
            .is_ok()
}

/// The documents kept in `root` as the app last ended, given once.
pub fn left(root: &Path) -> Vec<PathBuf> {
    let file = root.join(LEFT);
    let Ok(kept) = std::fs::read(&file) else {
        return vec![];
    };
    let _ = std::fs::remove_file(file);
    serde_json::from_slice(&kept).unwrap_or_default()
}

/// Puts the document at `path`, which the user picked, in the line of documents
/// for the shell to open (DESIGN 「열기」, 「창과 탭」).
fn queue(app: &AppHandle, path: PathBuf) -> Result<(), String> {
    let path = crate::files::real(&lecture_in(&path).unwrap_or(path));
    app.state::<Picked>().allow(&path);
    app.state::<Tabs>()
        .openings
        .lock()
        .unwrap()
        .push(Opening { path });
    Ok(())
}

/// Opens the document at `path`, which the user picked, as the shell opens
/// documents: in its tab, the tab shown, a new tab, or in place of the one
/// shown when tabs are off (DESIGN 「창과 탭」).
pub fn open(app: &AppHandle, path: PathBuf) -> Result<(), String> {
    queue(app, path)?;
    show(app);
    Ok(())
}

/// Opens a document the page names: one the user picked, as from the recent list.
#[tauri::command]
pub fn open_document(
    app: AppHandle,
    path: PathBuf,
    picked: tauri::State<Picked>,
    store: tauri::State<Store>,
) -> Result<(), String> {
    picked.check(&store, &path)?;
    open(&app, path)
}

/// Opens the document at `path` that `doc`, one the user picked, links and the
/// user pressed: the press picks it. Only the kinds the app shows.
#[tauri::command]
pub fn open_linked(
    app: AppHandle,
    doc: PathBuf,
    path: PathBuf,
    picked: tauri::State<Picked>,
    store: tauri::State<Store>,
) -> Result<(), String> {
    picked.check(&store, &doc)?;
    open_found(&app, crate::files::spelled(&path))
}

/// Opens the file a document links, if it is there and of a kind the app shows.
pub fn open_found(app: &AppHandle, file: Option<PathBuf>) -> Result<(), String> {
    let file = file.ok_or("파일이 없습니다")?;
    if !is_document(&file) {
        return Err("이 앱에서 여는 형식이 아닙니다".into());
    }
    open(app, file)
}

/// Puts a document the shell opens in a tab at the top of the recent list,
/// and gives the id of its entry, by which the viewer opens it; one the shell
/// does not open (no more tabs, or 취소) never goes in it.
#[tauri::command]
pub fn remember_opening(
    path: PathBuf,
    picked: tauri::State<Picked>,
    store: tauri::State<Store>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    Ok(store.remember(&path))
}

/// The documents to open that the shell has not taken yet, taken now.
#[tauri::command]
pub fn take_openings(tabs: tauri::State<Tabs>) -> Vec<Opening> {
    std::mem::take(&mut *tabs.openings.lock().unwrap())
}

/// The shell's tabs changed: the title is that of the tab shown, and the
/// menu's list of documents follows the tabs; `dirty` is whether a document
/// has changes not saved.
#[tauri::command]
pub fn tabs_changed(window: WebviewWindow, tabs: Vec<Tab>, shown: Option<u32>, dirty: bool) {
    window.state::<Tabs>().dirty.store(dirty, Ordering::SeqCst);
    *window.state::<Tabs>().now.lock().unwrap() = Shown { tabs, shown };
    retitle(window.app_handle());
    crate::menu::refresh(window.app_handle());
}

/// The window's title: that of the tab shown, after 「● 방송 중」 while
/// broadcasting (docs/broadcast/ARCHITECTURE.md 「켜기·끄기와 상태」).
pub fn retitle(app: &AppHandle) {
    let Some(window) = app.get_webview_window(MAIN) else {
        return;
    };
    let name = {
        let tabs = app.state::<Tabs>();
        let now = tabs.now.lock().unwrap();
        now.tabs
            .iter()
            .find(|tab| Some(tab.id) == now.shown)
            .and_then(|tab| tab.name.clone())
    };
    let mut text = title(name.as_deref());
    if crate::broadcast::state(app).stage == crate::broadcast::Stage::On {
        text = format!("● 방송 중 - {text}");
    }
    if window.title().ok().as_deref() != Some(text.as_str()) {
        let _ = window.set_title(&text);
    }
}

/// Opens the files dropped on the window (macOS), as 열기 does: with tabs on
/// each in a tab, with them off the first only, in place of the one shown.
/// The window's page tells of those the app does not open (`unopened`).
pub fn open_dropped(window: &tauri::Window, paths: Vec<PathBuf>) {
    let (mut docs, others): (Vec<PathBuf>, Vec<PathBuf>) =
        paths.into_iter().partition(|path| is_document(path));
    if !others.is_empty() {
        let names: Vec<String> = others
            .iter()
            .map(|path| {
                path.file_name()
                    .unwrap_or(path.as_os_str())
                    .to_string_lossy()
                    .into_owned()
            })
            .collect();
        let _ = window.emit_to(MAIN, "unopened", names);
    }
    // on until the user turns it off (src/platform/app-settings.ts)
    let tabs = window.state::<Store>().app("tabs") != Some(false.into());
    if !tabs {
        docs.truncate(1);
    }
    if !docs.is_empty() {
        open_all(window.app_handle(), docs);
    }
}

/// Opens the documents a run of the app was given or dropped on the window, all
/// together, or brings the window to the front for none.
pub fn open_all(app: &AppHandle, paths: Vec<PathBuf>) {
    for path in paths {
        if let Err(error) = queue(app, path) {
            eprintln!("cannot open a document: {error}");
        }
    }
    show(app);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn documents_opened_as_the_app_ends_open_at_the_next_start() {
        let root = std::env::temp_dir().join(format!("hv-left-{}", std::process::id()));
        std::fs::create_dir_all(&root).unwrap();
        assert!(!leave_in(&root, &[]));
        let path = PathBuf::from("/강의/one.pdf");
        assert!(leave_in(&root, &[Opening { path: path.clone() }]));
        assert_eq!(left(&root), [path]);
        assert!(left(&root).is_empty());
        std::fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn finds_the_screen_a_window_was_on() {
        let on = |scale, x, y| holds([1920.0, 0.0], [1920.0, 1040.0], scale, (x, y));
        assert!(on(1.0, 1920.0, 0.0));
        assert!(on(1.0, 2500.0, 300.0));
        // the title bar out of reach, or on the screen beside it
        assert!(!on(1.0, 3810.0, 0.0));
        assert!(!on(1.0, 2500.0, 1010.0));
        assert!(!on(1.0, 1800.0, 0.0));
        // at the left edge, with the border Windows does not show
        assert_eq!(on(1.0, 1913.0, 0.0), cfg!(windows));
        assert_eq!(on(1.5, 1909.0, 0.0), cfg!(windows));
    }
}
