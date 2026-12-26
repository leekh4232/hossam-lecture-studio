//! The app's updates (DESIGN 「배포」): at start and from 도움말 > 업데이트
//! 확인…, the latest release on GitHub. A new version, once the user agrees,
//! comes down with its signature checked, and goes in as the app quits,
//! which the window first asks about each document with changes not saved;
//! then the app starts again. The installed apps go through the updater's
//! own install; the Windows portable program writes the new program over
//! itself. No copy of the version before is kept.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use tauri::{AppHandle, Manager};
use tauri_plugin_dialog::{DialogExt, MessageDialogButtons, MessageDialogKind};
use tauri_plugin_updater::{Update, UpdaterExt};

use crate::docs::APP;

/// The entry of latest.json for the portable program: the program itself, not an installer.
const PORTABLE: &str = "windows-x86_64-portable";

/// A new version downloaded, to put in as the app quits.
#[derive(Default)]
pub struct Ready(Mutex<Option<(Update, Vec<u8>)>>);

/// Looks for a new version; `asked` when the user asked from the menu, who
/// then also hears that there is none, or that it could not look.
pub fn check(app: &AppHandle, asked: bool) {
    if app.state::<Ready>().0.lock().unwrap().is_some() {
        return;
    }
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        match find(&app).await {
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
    let mut builder = app.updater_builder();
    if crate::store::portable().is_some() {
        builder = builder.target(PORTABLE);
    }
    builder.build()?.check().await
}

/// Asks whether to put in `update`, and downloads it when the user agrees.
fn offer(app: AppHandle, update: Update) {
    let notes = match update.body.as_deref().map(str::trim) {
        Some(notes) if !notes.is_empty() => format!("{notes}\n\n"),
        _ => String::new(),
    };
    let text = format!(
        "새 판 {}이 나왔습니다. 지금 판은 {}입니다.\n\n{notes}설치하면 앱을 닫고 다시 시작합니다. 저장하지 않은 문서가 있으면 먼저 묻습니다.",
        update.version, update.current_version
    );
    app.dialog()
        .message(text)
        .title(APP)
        .buttons(MessageDialogButtons::OkCancelCustom(
            "설치하고 다시 시작".into(),
            "나중에".into(),
        ))
        .show(move |yes| {
            if yes {
                tauri::async_runtime::spawn(download(app, update));
            }
        });
}

async fn download(app: AppHandle, update: Update) {
    match update.download(|_, _| {}, || {}).await {
        Ok(bytes) => {
            *app.state::<Ready>().0.lock().unwrap() = Some((update, bytes));
            crate::menu::close_all(&app);
        }
        Err(error) => tell(
            &app,
            format!("새 판을 받지 못했습니다.\n\n{error}"),
            MessageDialogKind::Warning,
        ),
    }
}

fn tell(app: &AppHandle, text: String, kind: MessageDialogKind) {
    app.dialog()
        .message(text)
        .title(APP)
        .kind(kind)
        .show(|_| {});
}

/// Puts in the version downloaded, if any, as the app quits, and starts the
/// app again. A user who kept a document open when asked to quit (취소)
/// gets it at the next quit.
pub fn put_in(app: &AppHandle) {
    let Some((update, bytes)) = app.state::<Ready>().0.lock().unwrap().take() else {
        return;
    };
    if crate::store::portable().is_some() {
        match overwrite(&bytes) {
            Ok(program) => {
                app.cleanup_before_exit();
                if let Err(error) = std::process::Command::new(program).spawn() {
                    eprintln!("cannot start the app again: {error}");
                }
            }
            Err(error) => eprintln!("cannot put in the update: {error}"),
        }
    } else if let Err(error) = update.install(&bytes) {
        eprintln!("cannot put in the update: {error}");
    } else {
        // macOS: the app swapped in place. On Windows the installer ended the
        // app in `install`, and starts it again itself.
        app.cleanup_before_exit();
        tauri::process::restart(&app.env());
    }
}

/// Puts the program downloaded in the place of the portable one.
fn overwrite(bytes: &[u8]) -> std::io::Result<PathBuf> {
    let program = std::env::current_exe()?;
    swap(&program, bytes)?;
    Ok(program)
}

/// Puts `bytes` in the place of `program`: first written whole under another
/// name, so that one cut short, as when the USB drive is taken out, leaves the
/// program as it was. A running program can be renamed but not written over,
/// so it goes aside as `.old`, which the next start removes. Between the two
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
    let _ = std::fs::remove_file(&old);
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

/// Where an update of the portable program puts the program before it.
fn aside(program: &Path) -> PathBuf {
    program.with_extension("old")
}

/// Removes the program the last update of the portable program put aside,
/// once the program before has ended (a few tries, a second apart).
pub fn tidy() {
    let Some(old) = std::env::current_exe().ok().map(|program| aside(&program)) else {
        return;
    };
    if !old.exists() {
        return;
    }
    std::thread::spawn(move || {
        for _ in 0..10 {
            if std::fs::remove_file(&old).is_ok() {
                return;
            }
            std::thread::sleep(std::time::Duration::from_secs(1));
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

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
        std::fs::create_dir_all(folder.join("app.old/in")).unwrap();
        assert!(swap(&program, b"three").is_err());
        assert_eq!(read("app.exe"), "two");
        assert!(!folder.join("app.new").exists());
        std::fs::remove_dir_all(folder).unwrap();
    }
}
