//! The menu bar (DESIGN 「메뉴」): on macOS at the top of the screen, on
//! Windows under the title of each window. Its items call what the toolbar
//! and the keys of the viewer already do: the page does the items of the
//! document (`menu` event, which the shell hands the tab shown), the app those
//! of files, the window and the system. 최근 문서 and 열린 문서 follow the
//! recent list and the tabs.
//!
//! Windows destroys a window's menu with the window (DestroyWindow), so the
//! window there has a menu bar of its own, as when there was a window for
//! each document; macOS has one bar for the app.

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Mutex;

use tauri::menu::{
    AboutMetadata, CheckMenuItem, Menu, MenuEvent, MenuItem, Submenu, SubmenuBuilder,
};
use tauri::{AppHandle, Emitter, Manager, WebviewWindow, Wry};

use crate::broadcast::{self, Stage};
use crate::class;
use crate::docs::{self, Tabs, APP, MAIN};
use crate::record::{self, Phase};
use crate::store::Store;
use crate::{feedback, youtube};

pub const SITE: &str = "https://hossam.kr/apps/hossam-lecture-studio/";
const MANUAL: &str = "https://hossam.kr/apps/hossam-lecture-studio/manual.html";
pub const GITHUB: &str = "https://github.com/leekh4232/hossam-lecture-studio";
/// What the window of 정보 says of the app as a whole (DESIGN 「메뉴」).
const HOMAGE: &str = "Hossam Lecture Studio는 iCanNote를 오마주했습니다.";
const RECENT: &str = "recent:";
const TAB: &str = "tab:";
const FEEDBACK: &str = "feedback";

/// The (id, text) of each item of a list.
type Entries = Vec<(String, String)>;

/// The submenus of a menu bar whose items change, 최근 문서 and 열린 문서
/// (the tabs), with what they show, none before they are first filled, so that a
/// change of nothing they show leaves them be (the page writes its recent
/// entry each time the reading place settles).
pub struct Lists {
    recent: Submenu<Wry>,
    tabs: Submenu<Wry>,
    recent_shown: Option<Entries>,
    tabs_shown: Option<Entries>,
    /// The items a key of the page does too: action, name, item (`with_key`).
    keyed: Vec<(String, String, MenuItem<Wry>)>,
    /// 「PDF로 내보내기…」, on for the documents it can be done for.
    export: MenuItem<Wry>,
    /// The menu 「방송」: 「화면 방송」, 「방송 제어 창 보기」 and 「일시 정지」.
    cast: (CheckMenuItem<Wry>, MenuItem<Wry>, MenuItem<Wry>),
}

/// The action of 판서 지우기, whose name follows the document shown.
const CLEAR: &str = "clear";

/// The name of 판서 지우기 for the tab shown: a PDF loses the lines of the
/// page shown, an md, a notebook, an HTML or a deck all its lines (owner 2026-12-20).
fn clear_name(app: &AppHandle) -> &'static str {
    match shown_view(app).as_deref() {
        Some(view) if view != "pdf" => "판서 모두 지우기",
        _ => "이 쪽 판서 지우기",
    }
}

/// The viewer of the tab shown (`pdf`, `md`, `html`, `slidev`), none without a tab.
fn shown_view(app: &AppHandle) -> Option<String> {
    let tabs = app.state::<Tabs>();
    let now = tabs.now.lock().unwrap();
    let shown = now.tabs.iter().find(|tab| Some(tab.id) == now.shown);
    shown.map(|tab| tab.view.clone())
}

/// Whether the tab shown can be laid out as a PDF with its lines: an md, a
/// notebook or a Slidev deck's Markdown, not an HTML nor a PDF (DESIGN 「판서 포함 PDF 내보내기」).
fn exports(app: &AppHandle) -> bool {
    matches!(shown_view(app).as_deref(), Some("md" | "slidev"))
}

/// The actions of the recording (DESIGN 「녹화」), whose names follow where it is.
const RECORD: &str = "record";
const PAUSE: &str = "pause";
/// A class kept as a lecture file (class.rs), begun and ended by one item.
const CLASS: &str = "class";

/// The items of the menu 「방송」 (docs/broadcast/ARCHITECTURE.md 「메뉴」).
const CAST: &str = "cast";
const CAST_PANEL: &str = "cast-panel";
const CAST_PAUSE: &str = "cast-pause";

/// The name of a keyed item now: its own, that of 판서 지우기 for the tab
/// shown, or that of the recording for where it is, as of a class being kept.
fn name_now<'a>(action: &str, name: &'a str, clear: &'a str, phase: Phase, class: bool) -> &'a str {
    match action {
        CLEAR => clear,
        CLASS if class => "수업 저장 끝내기",
        RECORD if phase != Phase::Idle => "녹화 끝",
        PAUSE if phase == Phase::Paused => "녹화 다시 시작",
        _ => name,
    }
}

/// The lists of each menu bar, by the label of the window it is on (none
/// for the one bar of macOS).
#[derive(Default)]
pub struct Bars(Mutex<HashMap<String, Lists>>);

/// The first key of each action of 설정 「단축키」 (`menu_keys`), for the menu
/// bars made after.
#[derive(Default)]
pub struct Keys(Mutex<HashMap<String, String>>);

fn item(app: &AppHandle, id: &str, text: &str, keys: Option<&str>) -> tauri::Result<MenuItem<Wry>> {
    MenuItem::with_id(app, id, text, true, keys)
}

/// An item's text with the key of the page that does it too, shown and not
/// taken: as an accelerator a key of one letter would be taken from typing
/// (DESIGN 「메뉴」). Windows shows what follows a tab at the right of the
/// item, and muda 0.22 sets the text as it is given to an item without an
/// accelerator. A macOS title shows a tab as it is, so there the key follows
/// the name, 「지우개 (D)」.
fn with_key(name: &str, key: Option<&String>) -> String {
    match key {
        Some(key) if cfg!(windows) => format!("{name}\t{key}"),
        Some(key) => format!("{name} ({key})"),
        None => name.to_string(),
    }
}

/// A menu's name, with the letter that opens it from the keyboard on Windows.
fn title(name: &str, key: char) -> String {
    if cfg!(windows) {
        format!("{name}(&{key})")
    } else {
        name.to_string()
    }
}

/// The menu bar of the app (macOS).
#[cfg(target_os = "macos")]
pub fn for_app(app: &AppHandle) -> tauri::Result<()> {
    let (bar, lists) = build(app)?;
    app.set_menu(bar)?;
    keep(app, "", lists);
    Ok(())
}

/// Keeps the lists of the menu bar now on window `label`.
pub fn keep(app: &AppHandle, label: &str, lists: Lists) {
    app.state::<Bars>()
        .0
        .lock()
        .unwrap()
        .insert(label.into(), lists);
}

/// The window `label` closed, and its menu bar with it.
pub fn forget(app: &AppHandle, label: &str) {
    app.state::<Bars>().0.lock().unwrap().remove(label);
}

/// What the window of 정보 shows.
pub fn about(app: &AppHandle) -> AboutMetadata<'static> {
    AboutMetadata {
        name: Some(APP.into()),
        version: Some(app.package_info().version.to_string()),
        license: Some("AGPL-3.0-or-later".into()),
        website: Some(SITE.into()),
        // the one text both systems show: macOS under the version, Windows at the end
        copyright: Some(HOMAGE.into()),
        ..Default::default()
    }
}

/// A menu bar, and the submenus that change with the documents, to `keep`
/// once the bar is on its window.
pub fn build(app: &AppHandle) -> tauri::Result<(Menu<Wry>, Lists)> {
    let mac = cfg!(target_os = "macos");
    let about = about(app);
    let keys = app.state::<Keys>().0.lock().unwrap().clone();
    let mut keyed = Vec::new();
    // an item a key of the page does too: its id is the action, after tool: for a tool
    let mut keyed_item = |id: &str, name: &str| -> tauri::Result<MenuItem<Wry>> {
        let action = id.strip_prefix("tool:").unwrap_or(id);
        let item = item(app, id, &with_key(name, keys.get(action)), None)?;
        keyed.push((action.to_string(), name.to_string(), item.clone()));
        Ok(item)
    };
    let recent = SubmenuBuilder::new(app, "최근 문서").build()?;
    let export = MenuItem::with_id(app, "export", "PDF로 내보내기…", exports(app), None::<&str>)?;
    let file = SubmenuBuilder::new(app, title("파일", 'F'))
        .item(&item(app, "open", "열기…", Some("CmdOrCtrl+O"))?)
        .item(&recent)
        .item(&item(app, "begin", "강의 만들기…", None)?)
        .separator()
        .item(&item(app, "save", "저장", Some("CmdOrCtrl+S"))?)
        .item(&item(
            app,
            "save-as",
            "다른 이름으로 저장…",
            Some("CmdOrCtrl+Shift+S"),
        )?)
        .item(&export)
        .separator()
        .item(&item(app, "print", "인쇄…", Some("CmdOrCtrl+P"))?)
        .separator()
        .item(&item(app, "close", "문서 닫기", Some("CmdOrCtrl+W"))?);
    // 설정 is in the app's menu on macOS, before 끝내기 on Windows (DESIGN 「메뉴」)
    #[cfg(not(target_os = "macos"))]
    let file = file
        .separator()
        .item(&item(app, "settings", "설정…", Some("Ctrl+,"))?)
        .separator()
        .item(&item(app, "quit", "끝내기", None)?);
    // Shift+⌘Z redoes on a Mac, Ctrl+Y elsewhere; the viewer takes both
    let redo = if mac { "Cmd+Shift+Z" } else { "Ctrl+Y" };
    let edit = SubmenuBuilder::new(app, title("편집", 'E'))
        .item(&item(app, "undo", "실행 취소", Some("CmdOrCtrl+Z"))?)
        .item(&item(app, "redo", "다시 실행", Some(redo))?)
        .separator()
        .cut_with_text("잘라내기")
        .copy_with_text("복사")
        .paste_with_text("붙여넣기")
        .select_all_with_text("모두 선택")
        .separator()
        .item(&item(app, "find", "찾기…", Some("CmdOrCtrl+F"))?);
    let view = SubmenuBuilder::new(app, title("보기", 'V'))
        .item(&item(app, "zoom-in", "확대", Some("CmdOrCtrl+="))?)
        .item(&item(app, "zoom-out", "축소", Some("CmdOrCtrl+-"))?)
        .item(&item(app, "zoom-reset", "원래 크기", Some("CmdOrCtrl+0"))?)
        .item(&item(app, "fit-page", "쪽 맞춤", None)?)
        .separator()
        .item(&item(app, "sidebar", "사이드바", None)?)
        .separator()
        .item(&keyed_item("present", "발표")?)
        .item(&item(
            app,
            "fullscreen",
            "전체 화면",
            mac.then_some("Ctrl+Cmd+F"),
        )?);
    let go = SubmenuBuilder::new(app, title("이동", 'G'))
        .item(&keyed_item("prev", "이전 쪽")?)
        .item(&keyed_item("next", "다음 쪽")?)
        .separator()
        .item(&item(app, "first", "첫 쪽", None)?)
        .item(&item(app, "last", "마지막 쪽", None)?);
    let mut tools = SubmenuBuilder::new(app, title("도구", 'T'));
    for (tool, name) in [
        ("pen", "펜"),
        ("marker", "형광펜"),
        ("eraser", "지우개"),
        ("text", "글 상자"),
        ("note", "붙임 메모"),
        ("hl", "강조"),
        ("ul", "밑줄"),
        ("st", "취소선"),
        ("shape", "도형"),
    ] {
        tools = tools.item(&keyed_item(&format!("tool:{tool}"), name)?);
    }
    let tools = tools
        .separator()
        .item(&keyed_item(CLEAR, clear_name(app))?)
        .separator()
        .item(&keyed_item(RECORD, "녹화 시작")?)
        .item(&keyed_item(PAUSE, "녹화 일시 정지")?)
        .separator()
        .item(&keyed_item(CLASS, "수업을 강의로 저장…")?);
    let cast = (
        CheckMenuItem::with_id(
            app,
            CAST,
            "화면 방송",
            true,
            false,
            Some("CmdOrCtrl+Shift+B"),
        )?,
        item(app, CAST_PANEL, "방송 제어 창 보기", None)?,
        item(app, CAST_PAUSE, "일시 정지", Some("CmdOrCtrl+Shift+H"))?,
    );
    let broadcast = SubmenuBuilder::new(app, title("방송", 'B'))
        .item(&cast.0)
        .separator()
        .item(&cast.1)
        .item(&cast.2);
    let tabs = SubmenuBuilder::new(app, "열린 문서").build()?;
    let window = SubmenuBuilder::new(
        app,
        if mac {
            "윈도우".into()
        } else {
            title("창", 'W')
        },
    );
    // ⌘M minimizes on a Mac; Windows has no key for it in a menu (the
    // system menu's Alt+Space N), so there it is an item of the app's own
    #[cfg(target_os = "macos")]
    let window = window
        .minimize_with_text("최소화")
        .maximize_with_text("확대/축소");
    #[cfg(not(target_os = "macos"))]
    let window = window.item(&item(app, "minimize", "최소화", None)?);
    let window = window.separator().item(&tabs);
    #[cfg(target_os = "macos")]
    let window = window.separator().item(&item(
        app,
        "close-window",
        "윈도우 닫기",
        Some("Cmd+Shift+W"),
    )?);
    let help = SubmenuBuilder::new(app, title("도움말", 'H'))
        .item(&item(app, "manual", "사용법", None)?)
        .item(&item(app, "site", "소개 페이지", None)?)
        .item(&item(app, "github", "GitHub", None)?)
        .item(&item(app, FEEDBACK, "불편한 점 보내기", None)?)
        .separator()
        .item(&item(app, "update", "업데이트 확인…", None)?);
    #[cfg(not(target_os = "macos"))]
    let help = help
        .separator()
        .about_with_text(format!("{APP} 정보"), Some(about));
    let mut menu = Vec::new();
    #[cfg(target_os = "macos")]
    menu.push(
        SubmenuBuilder::new(app, APP)
            .about_with_text(format!("{APP}에 관하여"), Some(about))
            .separator()
            .item(&item(app, "settings", "설정…", Some("Cmd+,"))?)
            .separator()
            .services_with_text("서비스")
            .separator()
            .hide_with_text(format!("{APP} 가리기"))
            .hide_others_with_text("기타 가리기")
            .separator()
            .item(&item(app, "quit", &format!("{APP} 종료"), Some("Cmd+Q"))?)
            .build()?,
    );
    for submenu in [file, edit, view, go, tools, broadcast, window, help] {
        menu.push(submenu.build()?);
    }
    let items: Vec<&dyn tauri::menu::IsMenuItem<Wry>> = menu.iter().map(|s| s as _).collect();
    let lists = Lists {
        recent,
        tabs,
        recent_shown: None,
        tabs_shown: None,
        keyed,
        export,
        cast,
    };
    Ok((Menu::with_items(app, &items)?, lists))
}

/// Fills `submenu` with `entries`, turned off when there are none.
fn fill(app: &AppHandle, submenu: &Submenu<Wry>, entries: &Entries) -> tauri::Result<()> {
    // by place: `remove` takes out every item of an id, and fails for the next of them
    while submenu.remove_at(0)?.is_some() {}
    submenu.set_enabled(!entries.is_empty())?;
    for (id, text) in entries {
        submenu.append(&item(app, id, text, None)?)?;
    }
    Ok(())
}

/// Brings 최근 문서 and 열린 문서 up to date, on the main thread (at once when
/// called there): another thread waited there for each item with the bars'
/// lock held, which hung the app when a closing window wanted the lock (0.9.0).
pub fn refresh(app: &AppHandle) {
    let handle = app.clone();
    // fails only once the event loop is gone, with no menu left to show
    let _ = app.run_on_main_thread(move || refresh_on_main(&handle));
}

fn refresh_on_main(app: &AppHandle) {
    let recent: Entries = app
        .state::<Store>()
        .recent_files()
        .into_iter()
        .map(|(path, name)| (format!("{RECENT}{}", path.display()), name))
        .collect();
    let tabs: Entries = app
        .state::<Tabs>()
        .now
        .lock()
        .unwrap()
        .tabs
        .iter()
        .map(|tab| {
            let text = tab.name.clone().unwrap_or_else(|| APP.into());
            (format!("{TAB}{}", tab.id), text)
        })
        .collect();
    let clear = clear_name(app);
    let phase = record::phase(app);
    let class = class::on(app);
    let keys = app.state::<Keys>().0.lock().unwrap().clone();
    let exports = exports(app);
    let cast = broadcast::state(app);
    let on = cast.stage == Stage::On;
    for lists in app.state::<Bars>().0.lock().unwrap().values_mut() {
        if lists.export.is_enabled().ok() != Some(exports) {
            let _ = lists.export.set_enabled(exports);
        }
        // written each time: the system may have turned the check as the item was clicked
        let (toggle, panel, pause) = &lists.cast;
        let _ = toggle.set_checked(on);
        let _ = toggle.set_enabled(matches!(cast.stage, Stage::Off | Stage::On));
        let _ = panel.set_enabled(on);
        let _ = pause.set_enabled(on);
        let pause_text = if cast.paused {
            "다시 내보내기"
        } else {
            "일시 정지"
        };
        if pause.text().ok().as_deref() != Some(pause_text) {
            let _ = pause.set_text(pause_text);
        }
        for (action, name, item) in lists
            .keyed
            .iter()
            .filter(|(action, ..)| [CLEAR, RECORD, PAUSE, CLASS].contains(&action.as_str()))
        {
            let text = with_key(
                name_now(action, name, clear, phase, class),
                keys.get(action),
            );
            if item.text().ok().as_deref() != Some(text.as_str()) {
                let _ = item.set_text(text);
            }
            if action == PAUSE {
                let _ = item.set_enabled(matches!(phase, Phase::Recording | Phase::Paused));
            }
        }
        if let Err(error) = update(app, &lists.recent, &recent, &mut lists.recent_shown)
            .and_then(|()| update(app, &lists.tabs, &tabs, &mut lists.tabs_shown))
        {
            eprintln!("cannot update the menu: {error}");
        }
    }
}

/// Fills `submenu` with `entries` unless it shows them already (`shown`).
fn update(
    app: &AppHandle,
    submenu: &Submenu<Wry>,
    entries: &Entries,
    shown: &mut Option<Entries>,
) -> tauri::Result<()> {
    if shown.as_ref() != Some(entries) {
        fill(app, submenu, entries)?;
        *shown = Some(entries.clone());
    }
    Ok(())
}

/// A viewer tells the first key of each action (src/platform/menu.ts), as it
/// starts and after 설정.
#[tauri::command]
pub fn menu_keys(app: AppHandle, keys: HashMap<String, String>) {
    // let go before the items change on the main thread, which may be making a menu bar with them
    {
        let state = app.state::<Keys>();
        let mut kept = state.0.lock().unwrap();
        if *kept == keys {
            return;
        }
        kept.clone_from(&keys);
    }
    let clear = clear_name(&app);
    let phase = record::phase(&app);
    let class = class::on(&app);
    for lists in app.state::<Bars>().0.lock().unwrap().values() {
        for (action, name, item) in &lists.keyed {
            let name = name_now(action, name, clear, phase, class);
            if let Err(error) = item.set_text(with_key(name, keys.get(action))) {
                eprintln!("cannot show the key of a menu item: {error}");
            }
        }
    }
}

/// The items of macOS's one menu bar that belong to a window of its own in
/// front (「불편한 점 보내기」, 「유튜브에 올리기」, the broadcast's and a
/// recording's): there ⌘Z is of the text written and ⌘W of that window, not
/// of the document behind it. False for the other items, and when none is in
/// front.
fn took(app: &AppHandle, id: &str) -> bool {
    let in_front = |window: &WebviewWindow| window.is_focused().unwrap_or(false);
    let own = [
        feedback::LABEL,
        youtube::LABEL,
        broadcast::PANEL,
        record::info::LABEL,
    ];
    let mut windows = own.iter().filter_map(|label| app.get_webview_window(label));
    let Some(window) = windows.find(in_front) else {
        return false;
    };
    let _ = match id {
        "undo" | "redo" => window.eval(format!("document.execCommand('{id}')")),
        "close" | "close-window" => window.close(),
        _ => return false,
    };
    true
}

pub fn clicked(app: &AppHandle, event: MenuEvent) {
    let id = event.id().as_ref();
    if took(app, id) {
        return;
    }
    match app.get_webview_window(MAIN) {
        Some(window) => act(app, &window, id),
        // no window, as while it is being made again: what needs none; nothing is left to ask about before quitting
        None if id == "open" => pick_alone(app),
        None if id == "quit" => {
            if !feedback::holds(app) {
                app.exit(0);
            }
        }
        None => {
            act_alone(app, id);
        }
    }
}

/// Does item `id` when it needs no window: a recent document opens, which
/// makes the window when there is none, and an address opens in the
/// browser. False for an item of the window.
fn act_alone(app: &AppHandle, id: &str) -> bool {
    if let Some(path) = id.strip_prefix(RECENT) {
        if let Err(error) = docs::open(app, PathBuf::from(path)) {
            eprintln!("cannot open a recent document: {error}");
        }
    } else if let Some(url) = page_url(id) {
        browse(url);
    } else if id == FEEDBACK {
        feedback::show(app);
    } else if id == "update" {
        crate::update::check(app, true);
    } else if id == CAST {
        broadcast::toggle(app);
        // off, the start's window opens and nothing changes: the check put back
        refresh(app);
    } else if id == CAST_PANEL {
        broadcast::panel(app);
    } else if id == CAST_PAUSE {
        broadcast::toggle_pause(app);
    } else {
        return false;
    }
    true
}

/// The address of the app's page `id` (manual, site, github).
fn page_url(id: &str) -> Option<&'static str> {
    match id {
        "manual" => Some(MANUAL),
        "site" => Some(SITE),
        "github" => Some(GITHUB),
        _ => None,
    }
}

/// 열기… with no window: the open dialog, on a thread of its own as it waits
/// for the user, and the window made for the file picked (docs.rs).
fn pick_alone(app: &AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        if let Some(path) = crate::files::pick_document(&app) {
            if let Err(error) = docs::open(&app, path) {
                eprintln!("cannot open a document: {error}");
            }
        }
    });
}

/// Closes the app's window, which asks first about what would be lost, as
/// when it is closed; the others close once it is gone (lib.rs), so that they
/// and what they do stay when the user keeps it, and the app ends with the
/// last. None while an issue is being registered, whose answer is waited for.
pub fn close_all(app: &AppHandle) {
    if feedback::holds(app) {
        return;
    }
    if let Some(window) = app.get_webview_window(MAIN) {
        let _ = window.close();
    }
}

/// Does what item `id` stands for, in `window` when it is the document's.
pub fn act(app: &AppHandle, window: &WebviewWindow, id: &str) {
    if act_alone(app, id) {
        return;
    }
    if let Some(tab) = id.strip_prefix(TAB).and_then(|tab| tab.parse::<u32>().ok()) {
        docs::to_front(window);
        let _ = window.emit_to(MAIN, "show-tab", tab);
        return;
    }
    match id {
        // the window asks first about each document with changes not saved, as when it is closed
        "quit" => close_all(app),
        "minimize" => {
            let _ = window.minimize();
        }
        "close-window" => {
            let _ = window.close();
        }
        _ => {
            if let Err(error) = window.emit_to(window.label(), "menu", id) {
                eprintln!("cannot send a menu item to its window: {error}");
            }
        }
    }
}

/// Opens the app's page `page` (site, github) in the default browser, for 설정's 정보.
#[tauri::command]
pub fn open_page(page: String) {
    if let Some(url) = page_url(&page) {
        browse(url);
    }
}

/// Opens the web page or writes the mail of a link the user pressed in a document.
#[tauri::command]
pub fn open_web(url: String) {
    browse_web(&url);
}

/// Opens `url` in the default browser when it is one for it: a document's
/// link may name a file or a program too, which are not opened.
pub fn browse_web(url: &str) {
    match web_url(url) {
        Some(url) => browse(url.as_str()),
        None => eprintln!("not a web address, so not opened"),
    }
}

fn web_url(url: &str) -> Option<tauri::Url> {
    let url: tauri::Url = url.parse().ok()?;
    matches!(url.scheme(), "http" | "https" | "mailto").then_some(url)
}

/// Opens `url` in the default browser.
#[cfg(windows)]
pub fn browse(url: &str) {
    use windows::core::{w, HSTRING};
    use windows::Win32::UI::Shell::ShellExecuteW;
    use windows::Win32::UI::WindowsAndMessaging::SW_SHOWNORMAL;
    // not explorer.exe, which shows a folder for an address with a ? or a comma
    let url = HSTRING::from(url);
    let done = unsafe { ShellExecuteW(None, w!("open"), &url, None, None, SW_SHOWNORMAL) };
    // more than 32 once it is opened
    if done.0 as usize <= 32 {
        // without what is asked there, which a sign-in is told of by
        let page = url.to_string();
        let page = page.split('?').next().unwrap_or_default();
        eprintln!("cannot open {page}: {}", done.0 as usize);
    }
}

#[cfg(not(windows))]
pub fn browse(url: &str) {
    let opener = if cfg!(target_os = "macos") {
        "open"
    } else {
        "xdg-open"
    };
    if let Err(error) = std::process::Command::new(opener).arg(url).spawn() {
        eprintln!("cannot open {url}: {error}");
    }
}

#[cfg(test)]
mod tests {
    use super::web_url;

    #[test]
    fn sends_only_web_links_to_the_browser() {
        for url in [
            "https://hossam.kr/?a=1,2",
            "http://localhost:3000/",
            "mailto:a@example.com",
        ] {
            assert_eq!(web_url(url).unwrap().as_str(), url);
        }
        for url in [
            "file:///Applications/Calculator.app",
            "javascript:alert(1)",
            "ms-settings:",
            r"C:\Windows\System32\calc.exe",
            "a.md",
            "",
        ] {
            assert!(web_url(url).is_none(), "{url}");
        }
    }
}
