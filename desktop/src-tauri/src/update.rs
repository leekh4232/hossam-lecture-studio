//! The app's updates (DESIGN 「배포」): at start and from 도움말 > 업데이트
//! 확인…, the latest release on GitHub. A new version, once the user agrees,
//! comes down with its signature checked while the app goes on, a small panel
//! of the window showing how far it is (src/shell/update.ts). Down, it waits:
//! it goes in as the app quits, whenever the user does so or picks 지금 다시
//! 시작 on the panel, as nothing else may close a window in the middle of a
//! class. Then the app starts again. The installed apps go through the
//! updater's own install; the Windows portable program writes the new program
//! over itself. No copy of the version before is kept.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, Manager, State};
use tauri_plugin_dialog::{DialogExt, MessageDialogButtons, MessageDialogKind};
use tauri_plugin_updater::{Update, UpdaterExt};
use tokio::sync::Notify;

use crate::docs::{APP, MAIN};
use crate::store::Store;

/// The entry of latest.json for the portable program: the program itself, not an installer.
const PORTABLE: &str = "windows-x86_64-portable";
/// How long the look for a new version may take.
const LOOK: Duration = Duration::from_secs(30);
/// How long a download may go without anything coming.
const STALL: Duration = Duration::from_secs(60);
/// What the last update failed for, in the app's data folder, told at the next start.
const FAILED: &str = "update-failed.json";

/// Where an update is; the window's panel is told each (`update-state`).
#[derive(Clone, Debug, Default, PartialEq, Serialize)]
#[serde(tag = "stage", rename_all = "lowercase")]
enum Stage {
    #[default]
    Idle,
    /// Looking for a new version; `asked` when the user waits to hear of it.
    Looking { asked: bool },
    /// The user is asked whether to download it.
    Offering,
    /// Coming down; no `percent` when the server does not say how big it is.
    Getting {
        version: String,
        percent: Option<u8>,
    },
    /// Down, to go in as the app quits.
    Ready { version: String },
}

/// What a look for a new version comes to where one goes on already.
#[derive(Debug, PartialEq)]
enum Next {
    Look,
    /// The panel once more.
    Show,
    Wait,
}

impl Stage {
    /// What to do as the app starts, or as the user `asked` from the menu.
    fn look(&mut self, asked: bool) -> Next {
        match self {
            Stage::Idle => {
                *self = Stage::Looking { asked };
                Next::Look
            }
            Stage::Looking { asked: waits } => {
                *waits |= asked;
                Next::Wait
            }
            Stage::Getting { .. } | Stage::Ready { .. } if asked => Next::Show,
            _ => Next::Wait,
        }
    }
}

#[derive(Default)]
struct Inner {
    stage: Stage,
    /// The version downloaded, to put in as the app quits.
    got: Option<(Update, Vec<u8>)>,
}

#[derive(Default)]
pub struct Updates {
    inner: Mutex<Inner>,
    cancel: Arc<Notify>,
    /// Held while the version goes in, which the app's exit waits for.
    putting: Mutex<()>,
    /// The program to start as the app exits, once a version went in or failed to.
    again: Mutex<Option<PathBuf>>,
}

/// Moves to `stage` and has the panel show it.
fn go(app: &AppHandle, stage: Stage) {
    app.state::<Updates>().inner.lock().unwrap().stage = stage;
    show(app);
}

fn show(app: &AppHandle) {
    let stage = app.state::<Updates>().inner.lock().unwrap().stage.clone();
    let _ = app.emit_to(MAIN, "update-state", stage);
}

/// Looks for a new version; `asked` when the user asked from the menu, who
/// then also hears that there is none, or that it could not look.
pub fn check(app: &AppHandle, asked: bool) {
    let next = app
        .state::<Updates>()
        .inner
        .lock()
        .unwrap()
        .stage
        .look(asked);
    match next {
        Next::Look => {}
        Next::Show => return show(app),
        Next::Wait => return,
    }
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        let found = find(&app).await;
        // the user may have asked while the app looked by itself
        let asked = {
            let updates = app.state::<Updates>();
            let mut inner = updates.inner.lock().unwrap();
            let was = std::mem::replace(
                &mut inner.stage,
                match found {
                    Ok(Some(_)) => Stage::Offering,
                    _ => Stage::Idle,
                },
            );
            was == Stage::Looking { asked: true }
        };
        match found {
            Ok(Some(update)) => offer(app, update),
            Ok(None) if asked => tell(
                &app,
                "최신 판을 쓰고 있습니다.".into(),
                MessageDialogKind::Info,
            ),
            Err(error) if asked => tell(
                &app,
                format!("업데이트를 확인하지 못했습니다.\n\n{error}"),
                MessageDialogKind::Warning,
            ),
            _ => {}
        }
    });
}

async fn find(app: &AppHandle) -> tauri_plugin_updater::Result<Option<Update>> {
    let ends = app.clone();
    let mut builder = app
        .updater_builder()
        .timeout(LOOK)
        // on Windows, where the installer ends the app and starts it again
        .on_before_exit(move || {
            crate::docs::leave(&ends);
            ends.cleanup_before_exit();
        });
    if crate::store::portable().is_some() {
        builder = builder.target(PORTABLE);
    }
    builder.build()?.check().await
}

/// Asks whether to download `update`, and does when the user agrees and it can go in.
fn offer(app: AppHandle, update: Update) {
    let notes = match update.body.as_deref().map(str::trim) {
        Some(notes) if !notes.is_empty() => format!("{notes}\n\n"),
        _ => String::new(),
    };
    let text = format!(
        "새 판 {}이 나왔습니다. 지금 판은 {}입니다.\n\n{notes}받는 동안 앱을 그대로 쓸 수 있습니다. 새 판은 앱을 끝낼 때 설치하고 다시 시작합니다.",
        update.version, update.current_version
    );
    let mut question =
        app.dialog()
            .message(text)
            .title(APP)
            .buttons(MessageDialogButtons::OkCancelCustom(
                "받기".into(),
                "나중에".into(),
            ));
    // over the window: behind it, 업데이트 확인… would seem to do nothing
    if let Some(window) = app.get_webview_window(MAIN) {
        question = question.parent(&window);
    }
    question.show(move |yes| {
        if !yes {
            return go(&app, Stage::Idle);
        }
        if let Some(why) = refused() {
            go(&app, Stage::Idle);
            return tell(&app, why, MessageDialogKind::Warning);
        }
        tauri::async_runtime::spawn(download(app, update));
    });
}

/// Why a new version could not go in where the app is now, known before it is downloaded.
fn refused() -> Option<String> {
    let program = std::env::current_exe().ok()?;
    if crate::store::portable().is_some() {
        let error = crate::store::unwritable(program.parent()?)?;
        return Some(format!(
            "포터블판이 있는 폴더에 쓸 수 없어 새 판을 설치할 수 없습니다. 쓸 수 있는 폴더로 옮긴 뒤 다시 하세요.\n\n{error}"
        ));
    }
    // the folder that has the app: the image it came in, or where macOS runs one just downloaded from
    let app = program
        .ancestors()
        .find(|path| path.extension().is_some_and(|ext| ext == "app"))?;
    is_read_only(app.parent()?).then(|| {
        "앱이 읽기만 할 수 있는 곳에서 실행되고 있어 새 판을 설치할 수 없습니다. 앱을 끝내고 「응용 프로그램」 폴더로 옮긴 뒤 다시 하세요.".into()
    })
}

/// Whether `folder` is on a disk nobody writes to; one that asks for an
/// administrator is not, as the updater asks for one itself.
fn is_read_only(folder: &Path) -> bool {
    let probe = folder.join(format!(".hv-write-check-{}", std::process::id()));
    match std::fs::write(&probe, b"") {
        Ok(()) => {
            let _ = std::fs::remove_file(probe);
            false
        }
        Err(error) => error.kind() == std::io::ErrorKind::ReadOnlyFilesystem,
    }
}

/// How much of `total` bytes `got` is, in percent.
fn percent(got: u64, total: Option<u64>) -> Option<u8> {
    let total = total.filter(|total| *total > 0)?;
    Some((got.saturating_mul(100) / total).min(100) as u8)
}

async fn download(app: AppHandle, update: Update) {
    let getting = |percent| Stage::Getting {
        version: update.version.clone(),
        percent,
    };
    go(&app, getting(None));
    let cancel = app.state::<Updates>().cancel.clone();
    let heard = Mutex::new(Instant::now());
    let (mut got, mut shown) = (0, None);
    let coming = update.download(
        |bytes, total| {
            *heard.lock().unwrap() = Instant::now();
            got += bytes as u64;
            let now = percent(got, total);
            if now != shown {
                shown = now;
                go(&app, getting(now));
            }
        },
        || {},
    );
    let done = tokio::select! {
        done = coming => done.map_err(|error| error.to_string()),
        () = stalled(&heard) => Err(format!("{}초 동안 받은 것이 없습니다. 인터넷 연결을 확인해 주세요.", STALL.as_secs())),
        () = cancel.notified() => return go(&app, Stage::Idle),
    };
    match done {
        Ok(bytes) => {
            let version = update.version.clone();
            app.state::<Updates>().inner.lock().unwrap().got = Some((update, bytes));
            go(&app, Stage::Ready { version });
        }
        Err(error) => {
            go(&app, Stage::Idle);
            tell(
                &app,
                format!("새 판을 받지 못했습니다.\n\n{error}"),
                MessageDialogKind::Warning,
            );
        }
    }
}

/// Ends once nothing was `heard` for `STALL`.
async fn stalled(heard: &Mutex<Instant>) {
    loop {
        let quiet = heard.lock().unwrap().elapsed();
        let Some(left) = STALL.checked_sub(quiet) else {
            return;
        };
        tokio::time::sleep(left.max(Duration::from_millis(1))).await;
    }
}

/// 「취소」 of the panel, while a version comes down.
#[tauri::command]
pub fn update_cancel(updates: State<Updates>) {
    updates.cancel.notify_waiters();
}

/// 「지금 다시 시작」 of the panel: the app quits as from its menu, asking first about what would be lost.
#[tauri::command(async)]
pub fn update_restart(app: AppHandle) {
    crate::menu::close_all(&app);
}

fn tell(app: &AppHandle, text: String, kind: MessageDialogKind) {
    app.dialog()
        .message(text)
        .title(APP)
        .kind(kind)
        .show(|_| {});
}

/// An update that did not go in.
#[derive(Debug, Deserialize, PartialEq, Serialize)]
struct Failed {
    version: String,
    error: String,
}

impl Failed {
    /// Keeps it for the next start, as the app has no window left to tell it.
    fn keep(&self, root: &Path) -> std::io::Result<()> {
        std::fs::write(root.join(FAILED), serde_json::to_vec(self)?)
    }

    /// The one kept in `root`, which is told once; none when the version is
    /// `now` the app's, as it was kept before the installer did its work.
    fn take(root: &Path, now: &str) -> Option<Self> {
        let file = root.join(FAILED);
        let kept = std::fs::read(&file).ok()?;
        let _ = std::fs::remove_file(file);
        serde_json::from_slice(&kept)
            .ok()
            .filter(|failed: &Self| failed.version != now)
    }
}

/// As the app starts: looks for a new version, or tells why the last one did
/// not go in, which looking again would only offer once more.
pub fn start(app: &AppHandle) {
    let now = app.package_info().version.to_string();
    let Some(Failed { version, error }) = Failed::take(app.state::<Store>().root(), &now) else {
        return check(app, false);
    };
    app.dialog()
        .message(format!(
            "새 판 {version}을 설치하지 못해 전에 쓰던 판을 그대로 씁니다. 홈페이지에서 새 판을 받아 설치할 수 있습니다.\n\n{error}"
        ))
        .title(APP)
        .kind(MessageDialogKind::Warning)
        .buttons(MessageDialogButtons::OkCancelCustom(
            "홈페이지 열기".into(),
            "닫기".into(),
        ))
        .show(|open| {
            if open {
                crate::menu::browse(crate::menu::SITE);
            }
        });
}

/// Whether a version downloaded waits for the app to quit (quit.rs).
#[cfg(target_os = "macos")]
pub fn waits(app: &AppHandle) -> bool {
    app.state::<Updates>().inner.lock().unwrap().got.is_some()
}

/// Whether one is going in now (quit.rs).
#[cfg(target_os = "macos")]
pub fn goes_in(app: &AppHandle) -> bool {
    app.state::<Updates>().putting.try_lock().is_err()
}

/// Puts in the version downloaded, if any, once the app's windows are gone,
/// unless the session ends, which would cut it off: the app then offers it
/// anew. The app is to exit next (`start_again`). A user who kept a document
/// open when asked to quit (취소) gets it at the next quit.
pub fn put_in(app: &AppHandle) {
    let updates = app.state::<Updates>();
    let _putting = updates.putting.lock().unwrap();
    if crate::ending::session() {
        return;
    }
    let Some((update, bytes)) = updates.inner.lock().unwrap().got.take() else {
        return;
    };
    let keep = |error: String| {
        let version = update.version.clone();
        if let Err(error) = (Failed { version, error }).keep(app.state::<Store>().root()) {
            eprintln!("cannot keep why the update failed: {error}");
        }
    };
    // before the portable program goes aside under another name
    match std::env::current_exe() {
        Ok(program) => *updates.again.lock().unwrap() = Some(program),
        Err(error) => eprintln!("cannot start the app again: {error}"),
    }
    let put = if crate::store::portable().is_some() {
        overwrite(&bytes).map_err(|e| e.to_string())
    } else {
        // on Windows the app ends in here, and nobody is left to hear of an
        // installer that fails: told at the next start unless the version is there
        if cfg!(windows) {
            keep("설치 프로그램이 설치를 마치지 못했습니다.".into());
        }
        update.install(&bytes).map_err(|e| e.to_string())
    };
    if let Err(error) = put {
        keep(error);
    }
}

/// As the app exits: starts it again after an update, the version before when
/// it did not go in, or for documents opened too late for this run.
pub fn start_again(app: &AppHandle) {
    let updates = app.state::<Updates>();
    // on Windows a log off may come in the middle of it
    let _put = updates.putting.lock().unwrap();
    if crate::ending::session() {
        return;
    }
    let left = crate::docs::leave(app);
    let again = updates.again.lock().unwrap().take();
    if again.is_none() && !left {
        return;
    }
    app.cleanup_before_exit();
    let Some(program) = again.filter(|_| crate::store::portable().is_some()) else {
        tauri::process::restart(&app.env());
    };
    if let Err(error) = std::process::Command::new(program).spawn() {
        eprintln!("cannot start the app again: {error}");
    }
}

/// Puts the program downloaded in the place of the portable one.
fn overwrite(bytes: &[u8]) -> std::io::Result<()> {
    swap(&std::env::current_exe()?, bytes)
}

/// Puts `bytes` in the place of `program`: first written whole under another
/// name, so that one cut short, as when the USB drive is taken out, leaves the
/// program as it was. A running program can be renamed but not written over,
/// so it goes `aside`, which the next start removes. Between the two
/// renames no program is in its place: Windows has no one step for it, as
/// ReplaceFileW too renames twice and documents ending between the two. Both
/// files are whole and beside it then, and only their names differ.
fn swap(program: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let new = program.with_extension("new");
    let written = std::fs::File::create(&new).and_then(|mut file| {
        file.write_all(bytes)?;
        file.sync_all()
    });
    let old = aside(program);
    let put = written
        .and_then(|()| crate::files::rename(program, &old))
        .and_then(|()| {
            crate::files::rename(&new, program).inspect_err(|_| {
                let _ = crate::files::rename(&old, program);
            })
        });
    if put.is_err() {
        let _ = std::fs::remove_file(&new);
    }
    put
}

/// Where the portable program may be put aside.
fn asides(program: &Path) -> impl Iterator<Item = PathBuf> + '_ {
    (0..10).map(|i| match i {
        0 => program.with_extension("old"),
        _ => program.with_extension(format!("old{i}")),
    })
}

/// Where an update of the portable program puts the program before it: a name
/// nothing has. One put aside before may still run, as the bridge of an AI
/// connected then (mcp.rs), and Windows keeps its file.
fn aside(program: &Path) -> PathBuf {
    asides(program)
        .find(|old| {
            let _ = std::fs::remove_file(old);
            !old.exists()
        })
        .unwrap_or_else(|| program.with_extension("old"))
}

/// Removes the programs the updates of the portable program put aside, once
/// they have ended (a few tries, a second apart).
pub fn tidy() {
    let Ok(program) = std::env::current_exe() else {
        return;
    };
    let mut left: Vec<PathBuf> = asides(&program).filter(|old| old.exists()).collect();
    if left.is_empty() {
        return;
    }
    std::thread::spawn(move || {
        for _ in 0..10 {
            left.retain(|old| std::fs::remove_file(old).is_err());
            if left.is_empty() {
                return;
            }
            std::thread::sleep(Duration::from_secs(1));
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    fn getting() -> Stage {
        Stage::Getting {
            version: "2.0.0".into(),
            percent: Some(3),
        }
    }

    #[test]
    fn looks_once_at_a_time() {
        let mut stage = Stage::Idle;
        assert_eq!(stage.look(false), Next::Look);
        // asked from the menu while the app looks by itself: the user hears of it
        assert_eq!(stage.look(true), Next::Wait);
        assert_eq!(stage, Stage::Looking { asked: true });
        assert_eq!(stage.look(false), Next::Wait);
        assert_eq!(stage, Stage::Looking { asked: true });
        assert_eq!(Stage::Offering.look(true), Next::Wait);
    }

    #[test]
    fn shows_the_panel_again_when_asked() {
        let ready = Stage::Ready {
            version: "2.0.0".into(),
        };
        for stage in [getting(), ready] {
            assert_eq!(stage.clone().look(true), Next::Show);
            assert_eq!(stage.clone().look(false), Next::Wait);
        }
    }

    #[test]
    fn tells_the_panel_its_stage() {
        assert_eq!(
            serde_json::to_value(getting()).unwrap(),
            serde_json::json!({ "stage": "getting", "version": "2.0.0", "percent": 3 })
        );
    }

    #[test]
    fn counts_percent() {
        assert_eq!(percent(5, None), None);
        assert_eq!(percent(5, Some(0)), None);
        assert_eq!(percent(1, Some(3)), Some(33));
        assert_eq!(percent(9, Some(3)), Some(100));
    }

    #[test]
    fn keeps_why_it_failed_for_one_start() {
        let root = std::env::temp_dir().join(format!("hv-update-failed-{}", std::process::id()));
        std::fs::create_dir_all(&root).unwrap();
        let failed = || Failed {
            version: "2.0.0".into(),
            error: "잠긴 파일".into(),
        };
        failed().keep(&root).unwrap();
        assert_eq!(Failed::take(&root, "1.0.0"), Some(failed()));
        assert_eq!(Failed::take(&root, "1.0.0"), None);
        // the installer did its work after all
        failed().keep(&root).unwrap();
        assert_eq!(Failed::take(&root, "2.0.0"), None);
        assert_eq!(Failed::take(&root, "1.0.0"), None);
        std::fs::remove_dir_all(root).unwrap();
    }

    #[cfg(target_os = "macos")]
    #[test]
    fn tells_a_read_only_disk() {
        // the system's own volume, which macOS mounts read only
        assert!(is_read_only(Path::new("/")));
        assert!(!is_read_only(&std::env::temp_dir()));
    }

    #[test]
    fn a_program_put_aside_that_still_runs_is_let_be() {
        let folder = std::env::temp_dir().join(format!("hv-update-aside-{}", std::process::id()));
        let program = folder.join("app.exe");
        // a folder is not removed as a file, like the file of a program that runs on Windows
        std::fs::create_dir_all(folder.join("app.old")).unwrap();
        std::fs::write(folder.join("app.old1"), "before").unwrap();
        assert_eq!(aside(&program), folder.join("app.old1"));
        assert!(!folder.join("app.old1").exists());
        assert_eq!(asides(&program).filter(|old| old.exists()).count(), 1);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_program_that_cannot_be_put_in_leaves_the_one_there() {
        let folder = std::env::temp_dir().join(format!("hv-update-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&folder);
        std::fs::create_dir_all(&folder).unwrap();
        let program = folder.join("app.exe");
        std::fs::write(&program, "one").unwrap();
        swap(&program, b"two").unwrap();
        let read = |name: &str| std::fs::read_to_string(folder.join(name)).unwrap();
        assert_eq!(
            (read("app.exe"), read("app.old")),
            ("two".into(), "one".into())
        );
        assert!(!folder.join("app.new").exists());

        // nowhere to write the new one, or to put the one there aside
        std::fs::create_dir(folder.join("app.new")).unwrap();
        assert!(swap(&program, b"three").is_err());
        assert_eq!(read("app.exe"), "two");
        std::fs::remove_dir(folder.join("app.new")).unwrap();
        for old in asides(&program) {
            std::fs::create_dir_all(old.join("in")).unwrap();
        }
        assert!(swap(&program, b"three").is_err());
        assert_eq!(read("app.exe"), "two");
        assert!(!folder.join("app.new").exists());
        std::fs::remove_dir_all(folder).unwrap();
    }
}
