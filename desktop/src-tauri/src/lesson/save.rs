//! A lecture edited in its player (src/lesson/editor.ts), or a draft of one
//! (src/draft/), written back (docs/LESSON.md 「장면 편집」): what lesson.json was at first is kept beside
//! it, the new one takes its place only once it is whole, and one another
//! program changed since it was opened is left alone until the user says so. A
//! .lecture is written anew with all else in it as it was.

use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::UNIX_EPOCH;

use serde::Serialize;
use sha2::{Digest, Sha256};
use tauri::State;
use zip::write::SimpleFileOptions;

use super::{file_beside, is_packed, packed, read_beside, read_packed, DRAFT, LESSON, MOST_FILES};
use crate::files::{self, Picked};
use crate::store::Store;

/// What lesson.json was before the app first saved it.
pub const BEFORE: &str = "lesson.before-edit.json";
/// The same of a draft.json.
pub const DRAFT_BEFORE: &str = "draft.before-edit.json";
/// What stops a save as the lecture changed while it was written.
const CHANGED: &str = "changed";

/// What came of a save, with the lecture's stamp once it is written.
#[derive(Serialize, Debug, PartialEq)]
#[serde(rename_all = "lowercase", tag = "state", content = "stamp")]
pub enum Outcome {
    Saved(String),
    /// Another program changed it since it was opened.
    Changed,
    /// The app may not write there.
    Denied,
}

/// The stamp of a lesson.json or a draft.json that has `text`.
pub fn stamp_of_text(text: &[u8]) -> String {
    format!("{:?}", Sha256::digest(text))
}

/// Which of the two the file at `path` is.
fn name_of(path: &Path) -> &'static str {
    match path.file_name() {
        Some(name) if name == DRAFT => DRAFT,
        _ => LESSON,
    }
}

/// Tells one state of the lecture at `path` from another: by what its
/// lesson.json or draft.json has, and a .lecture also by its size and time.
fn stamp_of(path: &Path) -> Result<String, String> {
    if !is_packed(path) {
        return read_beside(path, name_of(path)).map(|bytes| stamp_of_text(&bytes));
    }
    let info = std::fs::metadata(path).map_err(|e| format!("파일이 없습니다: {e}"))?;
    let time = info
        .modified()
        .ok()
        .and_then(|at| at.duration_since(UNIX_EPOCH).ok())
        .unwrap_or_default();
    let lesson = stamp_of_text(&read_packed(path, LESSON)?);
    Ok(format!("{} {} {lesson}", info.len(), time.as_nanos()))
}

/// Writes `text` as the lesson.json or the draft.json at `path`, what it was kept at the first save.
fn save_beside(path: &Path, text: &str) -> io::Result<()> {
    let name = name_of(path);
    let file = file_beside(path, name).map_err(io::Error::other)?;
    let before = file.with_file_name(if name == DRAFT { DRAFT_BEFORE } else { BEFORE });
    if before.symlink_metadata().is_err() {
        let was = std::fs::read(&file)?;
        files::replace(&before, |out| out.write_all(&was))?;
    }
    files::replace(&file, |out| out.write_all(text.as_bytes()))
}

/// Writes the .lecture at `path` as `to` with `text` as its lesson.json, all
/// else in it copied as it is packed; `still` says at the end whether it may
/// take the place of `to`.
fn repack(
    path: &Path,
    to: &Path,
    text: &str,
    still: impl FnOnce() -> io::Result<()>,
) -> io::Result<()> {
    files::replace(to, |out| {
        let (mut from, entries) = packed(path).map_err(io::Error::other)?;
        let mut zip = zip::ZipWriter::new(out);
        let is = |name: &str| {
            let of_name =
                |(index, path): &(usize, PathBuf)| (path == Path::new(name)).then_some(*index);
            entries.iter().rev().find_map(of_name)
        };
        let lesson = is(LESSON).ok_or_else(|| io::Error::other("lesson.json이 없습니다"))?;
        let first = is(BEFORE).is_none();
        if first && from.len() == MOST_FILES {
            return Err(io::Error::other(format!(
                "묶음에 든 파일이 {MOST_FILES}개라 원래 lesson.json을 남길 수 없습니다"
            )));
        }
        for index in 0..from.len() {
            if index == lesson {
                zip.start_file(LESSON, SimpleFileOptions::default())?;
                zip.write_all(text.as_bytes())?;
            } else {
                zip.raw_copy_file(from.by_index_raw(index)?)?;
            }
        }
        if first {
            zip.start_file(BEFORE, SimpleFileOptions::default())?;
            io::copy(&mut from.by_index(lesson)?, &mut zip)?;
        }
        zip.finish()?;
        still()
    })
}

pub fn save(
    path: &Path,
    to: Option<&Path>,
    stamp: &str,
    text: &str,
    force: bool,
) -> Result<Outcome, String> {
    // one after another: the second finds the file the first wrote changed
    static SAVING: Mutex<()> = Mutex::new(());
    let _saving = SAVING.lock().unwrap_or_else(|e| e.into_inner());
    let same = || {
        if force || to.is_some() || stamp_of(path).map_err(io::Error::other)? == stamp {
            Ok(())
        } else {
            Err(io::Error::other(CHANGED))
        }
    };
    let written = same().and_then(|()| {
        if is_packed(path) {
            repack(path, to.unwrap_or(path), text, same)
        } else {
            save_beside(path, text)
        }
    });
    match written {
        Ok(()) => stamp_of(to.unwrap_or(path)).map(Outcome::Saved),
        Err(e) if e.to_string() == CHANGED => Ok(Outcome::Changed),
        Err(e)
            if matches!(
                e.kind(),
                io::ErrorKind::PermissionDenied | io::ErrorKind::ReadOnlyFilesystem
            ) =>
        {
            Ok(Outcome::Denied)
        }
        Err(e) => Err(format!("강의 파일을 저장하지 못했습니다: {e}")),
    }
}

/// The stamp of the lecture at `path`, asked for before it is read: one that changes meanwhile is told of at the save.
#[tauri::command(async)]
pub fn lesson_stamp(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    stamp_of(&path)
}

/// Saves `text` as the lesson.json of the lecture at `path`, or a .lecture as
/// the new one `to`. One no longer of `stamp` is written over only by `force`.
#[tauri::command(async)]
pub fn lesson_save(
    path: PathBuf,
    to: Option<PathBuf>,
    stamp: String,
    text: String,
    force: bool,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Outcome, String> {
    for each in [Some(&path), to.as_ref()].into_iter().flatten() {
        picked.check(&store, each)?;
    }
    save(&path, to.as_deref(), &stamp, &text, force)
}

#[cfg(test)]
mod tests {
    use super::super::tests::{empty, names, pack};
    use super::*;

    /// Saves over the lecture at `path` as it was `stamp`.
    fn over(path: &Path, stamp: &str, text: &str) -> Outcome {
        save(path, None, stamp, text, false).unwrap()
    }

    fn stamp(saved: Outcome) -> String {
        match saved {
            Outcome::Saved(stamp) => stamp,
            other => panic!("{other:?}"),
        }
    }

    #[test]
    fn keeps_what_a_folder_had_at_first_and_what_another_wrote() {
        let folder = empty("save");
        let lesson = folder.join(LESSON);
        let read = |name: &str| std::fs::read_to_string(folder.join(name)).unwrap();
        std::fs::write(&lesson, "one").unwrap();
        let opened = stamp_of(&lesson).unwrap();
        let second = stamp(over(&lesson, &opened, "two"));
        assert_eq!((read(LESSON), read(BEFORE)), ("two".into(), "one".into()));
        let third = stamp(over(&lesson, &second, "three"));
        assert_eq!((read(LESSON), read(BEFORE)), ("three".into(), "one".into()));

        std::fs::write(&lesson, "theirs").unwrap();
        assert_eq!(over(&lesson, &third, "mine"), Outcome::Changed);
        assert_eq!(read(LESSON), "theirs");
        stamp(save(&lesson, None, &third, "mine", true).unwrap());
        assert_eq!((read(LESSON), read(BEFORE)), ("mine".into(), "one".into()));
        // written over with the same, it is not changed
        std::fs::write(&lesson, "mine").unwrap();
        let same = stamp_of(&lesson).unwrap();
        std::fs::write(&lesson, "mine").unwrap();
        stamp(over(&lesson, &same, "last"));
        assert_eq!(names(&folder), [BEFORE, LESSON]);

        // a draft beside it is saved as itself
        let draft = folder.join(DRAFT);
        std::fs::write(&draft, "draft").unwrap();
        let opened = stamp_of(&draft).unwrap();
        stamp(over(&draft, &opened, "edited"));
        assert_eq!(
            (read(DRAFT), read(DRAFT_BEFORE), read(LESSON)),
            ("edited".into(), "draft".into(), "last".into())
        );
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn writes_a_packed_lecture_anew_with_all_else_in_it() {
        let folder = empty("save-packed");
        let path = folder.join("a.lecture");
        let voice = "voice".repeat(1000);
        let files = [
            ("audio/s01.wav", &*voice),
            (LESSON, "one"),
            ("한글 문서.pdf", "pdf"),
        ];
        pack(&path, &files, None);
        let opened = stamp_of(&path).unwrap();
        let read =
            |path: &Path, name: &str| String::from_utf8(read_packed(path, name).unwrap()).unwrap();
        let second = stamp(over(&path, &opened, "two"));
        assert_eq!(
            (read(&path, LESSON), read(&path, BEFORE)),
            ("two".into(), "one".into())
        );
        assert_eq!(
            (read(&path, "audio/s01.wav"), read(&path, "한글 문서.pdf")),
            (voice.clone(), "pdf".into())
        );
        let third = stamp(over(&path, &second, "three"));
        assert_eq!(
            (read(&path, LESSON), read(&path, BEFORE)),
            ("three".into(), "one".into())
        );
        assert_eq!(packed(&path).unwrap().1.len(), 4);

        // as another file, the first is left as it is
        let other = folder.join("b.lecture");
        stamp(save(&path, Some(&other), "", "four", false).unwrap());
        assert_eq!(
            (read(&other, LESSON), read(&path, LESSON)),
            ("four".into(), "three".into())
        );

        // another program wrote the same lesson with another voice
        pack(&path, &[(LESSON, "three"), ("audio/s01.wav", "new")], None);
        assert_eq!(over(&path, &third, "mine"), Outcome::Changed);
        assert_eq!(read(&path, "audio/s01.wav"), "new");

        // changed while it was written, or cut off: the first stays, and nothing is left
        let bytes = std::fs::read(&path).unwrap();
        assert!(repack(&path, &path, "five", || Err(io::Error::other("cut"))).is_err());
        assert_eq!(std::fs::read(&path).unwrap(), bytes);
        assert_eq!(names(&folder), ["a.lecture", "b.lecture"]);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn of_two_saves_at_once_one_finds_it_changed() {
        let folder = empty("save-at-once");
        let path = folder.join("a.lecture");
        let voice = "voice".repeat(200_000);
        pack(&path, &[("audio/s01.wav", &*voice), (LESSON, "one")], None);
        let opened = stamp_of(&path).unwrap();
        let long = "long".repeat(1000);
        let outcomes: Vec<Outcome> = std::thread::scope(|scope| {
            [&*long, "short"]
                .map(|text| {
                    let (path, opened) = (&path, &opened);
                    scope.spawn(move || over(path, opened, text))
                })
                .map(|thread| thread.join().unwrap())
                .into()
        });
        let saved = outcomes.iter().position(|o| *o != Outcome::Changed);
        assert_eq!(
            outcomes.iter().filter(|o| **o == Outcome::Changed).count(),
            1
        );
        let lesson = String::from_utf8(read_packed(&path, LESSON).unwrap()).unwrap();
        assert_eq!(lesson, [&*long, "short"][saved.unwrap()]);
        std::fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn tells_of_one_it_may_not_write() {
        let folder = empty("save-denied");
        let path = folder.join("a.lecture");
        pack(&path, &[(LESSON, "one")], None);
        let read_only = |on: bool| {
            let mut permissions = std::fs::metadata(&path).unwrap().permissions();
            permissions.set_readonly(on);
            std::fs::set_permissions(&path, permissions).unwrap();
        };
        let opened = stamp_of(&path).unwrap();
        read_only(true);
        assert_eq!(over(&path, &opened, "two"), Outcome::Denied);
        assert_eq!(names(&folder), ["a.lecture"]);
        read_only(false);
        stamp(over(&path, &opened, "two"));
        std::fs::remove_dir_all(folder).unwrap();
    }
}
