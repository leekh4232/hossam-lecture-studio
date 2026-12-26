//! The video last made of a lecture, for the user to look at and approve
//! (docs/LESSON.md 「완성본 확인」): where it and what goes to YouTube with it
//! are, which scenes the user wants done again, and their approval, all kept
//! in the app's data folder. As with a draft's (approve.rs), no file of a
//! lecture and no tool of the AI's can approve one: an approval is of the
//! SHA-256 of all that was made, and is one only while that is what is there.

use std::io::{ErrorKind, Write};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tauri::ipc::Request;
use tauri::{AppHandle, Manager, State};

use super::approve::{glance_whole, hex, kept, now, seal_whole};
use super::{is_packed, Made, DRAFT};
use crate::files::{self, Picked};
use crate::store::Store;

/// The folder of what was made in the app's data folder.
const FOLDER: &str = "finished";

/// What was made of the lecture at `path`.
#[derive(Serialize, Deserialize, Debug)]
struct Finished {
    path: PathBuf,
    /// When, in milliseconds since 1970.
    at: u64,
    /// The seal of the lecture it was made of; none for one that changed meanwhile, or cannot be sealed.
    lecture: Option<String>,
    made: Made,
    /// The scenes to be done again, by their ids.
    redo: Vec<String>,
    approval: Option<Approval>,
}

#[derive(Serialize, Deserialize, Debug, Clone)]
struct Approval {
    at: u64,
    /// The seal of what was made.
    files: String,
}

/// How what was made of a lecture stands.
#[derive(Serialize, Debug)]
pub struct Standing {
    at: u64,
    made: Made,
    /// The title and the description for YouTube, as they are in their file.
    about: String,
    /// The seal of what was made as it is now; none with `wrong`, for a file that cannot be read or is gone.
    files: Option<String>,
    wrong: Option<String>,
    /// Whether the lecture is still what the video was made of; none where that cannot be told.
    same: Option<bool>,
    redo: Vec<String>,
    /// When the user approved it, and whether that holds.
    approved_at: Option<u64>,
    approved: bool,
    /// The draft beside the lecture.
    draft: Option<PathBuf>,
    /// What tell the video and the cover shown from ones since put in their place.
    video_is: String,
    cover_is: String,
}

/// Tells one state of `file` from another by its size and time.
fn state_of(file: &Path) -> String {
    let meta = file.metadata().ok();
    format!("{:?}", meta.map(|meta| (meta.len(), meta.modified().ok())))
}

impl Made {
    /// All its files, in the order their seal has them.
    pub fn all(&self) -> Vec<&Path> {
        let beside = [&self.subtitles, &self.chapters, &self.about, &self.cover];
        let beside = beside.into_iter().flatten();
        std::iter::once(&self.video)
            .chain(beside)
            .map(PathBuf::as_path)
            .collect()
    }

    fn seal(&self) -> Result<String, String> {
        let hash = |file: &Path| {
            files::hash_of(file).map_err(|e| {
                let name = file.file_name().unwrap_or_default().display();
                match e.kind() {
                    ErrorKind::NotFound => format!("파일이 없어졌습니다: {name}"),
                    _ => format!("파일을 읽지 못했습니다: {name} ({e})"),
                }
            })
        };
        let hashes: Result<Vec<_>, _> = self.all().into_iter().map(hash).collect();
        Ok(seal_of(&hashes?))
    }
}

/// The seal of what was made, of the SHA-256 of each of its files in hex.
pub fn seal_of(hashes: &[String]) -> String {
    hex(&Sha256::digest(hashes.concat()))
}

fn read(root: &Path, path: &Path) -> Option<Finished> {
    let bytes = std::fs::read(kept(root, FOLDER, path)).ok()?;
    let finished: Finished = serde_json::from_slice(&bytes).ok()?;
    (finished.path == path).then_some(finished)
}

fn write(root: &Path, finished: &Finished) -> Result<(), String> {
    let bytes = serde_json::to_vec(finished).map_err(|e| e.to_string())?;
    std::fs::create_dir_all(root.join(FOLDER))
        .and_then(|()| {
            files::replace(&kept(root, FOLDER, &finished.path), |out| {
                out.write_all(&bytes)
            })
        })
        .map_err(|e| format!("완성본의 기록을 적어 두지 못했습니다: {e}"))
}

/// Keeps that `made` was made of the lecture at `path`, in place of what was
/// made of it before; `seal` is what the lecture was as that began.
pub fn keep(root: &Path, path: &Path, seal: Option<String>, made: &Made) -> Result<(), String> {
    let path = files::real(path);
    let mut made = made.clone();
    made.video = files::real(&made.video);
    for file in [
        &mut made.subtitles,
        &mut made.chapters,
        &mut made.about,
        &mut made.cover,
    ] {
        *file = file.take().map(|file| files::real(&file));
    }
    let lecture = seal_whole(&path, &made.all()).ok();
    write(
        root,
        &Finished {
            path,
            at: now(),
            lecture: lecture.filter(|now| Some(now) == seal.as_ref()),
            made,
            redo: Vec::new(),
            approval: None,
        },
    )
}

fn standing(root: &Path, path: &Path) -> Option<Standing> {
    let path = files::real(path);
    let Finished {
        at,
        lecture,
        made,
        redo,
        approval,
        ..
    } = read(root, &path)?;
    let (files, wrong) = match made.seal() {
        Ok(files) => (Some(files), None),
        Err(wrong) => (None, Some(wrong)),
    };
    let same = lecture.map(|was| seal_whole(&path, &made.all()).is_ok_and(|now| now == was));
    let draft = path.with_file_name(DRAFT);
    Some(Standing {
        at,
        video_is: state_of(&made.video),
        cover_is: made.cover.as_deref().map(state_of).unwrap_or_default(),
        about: made
            .about
            .as_ref()
            .and_then(|about| std::fs::read(about).ok())
            .map(|bytes| String::from_utf8_lossy(&bytes).into_owned())
            .unwrap_or_default(),
        made,
        same,
        redo,
        approved_at: approval.as_ref().map(|approval| approval.at),
        approved: same == Some(true)
            && files.is_some()
            && approval.map(|approval| approval.files) == files,
        files,
        wrong,
        draft: (!is_packed(&path) && draft.is_file()).then_some(draft),
    })
}

/// Keeps the user's approval of what was made as it was shown, of `files`; false when it is no longer that.
fn approve(root: &Path, path: &Path, files: &str) -> Result<bool, String> {
    let path = files::real(path);
    let now_is = standing(root, &path).ok_or(NONE)?;
    if now_is.files.as_deref() != Some(files)
        || now_is.same != Some(true)
        || !now_is.redo.is_empty()
    {
        return Ok(false);
    }
    let mut finished = read(root, &path).ok_or(NONE)?;
    finished.approval = Some(Approval {
        at: now(),
        files: files.into(),
    });
    write(root, &finished).map(|()| true)
}

/// What was made of the lecture at `path` and its seal, when the user approved
/// just that and nothing of it or of the lecture changed since.
pub fn approved(root: &Path, path: &Path) -> Result<(Made, String), String> {
    let now_is = standing(root, path).ok_or(NONE)?;
    match now_is.files {
        Some(files) if now_is.approved => Ok((now_is.made, files)),
        _ => Err("승인한 완성본이 아니거나, 승인한 뒤 영상이나 자료, 강의가 바뀌었습니다. 완성본 확인 화면에서 다시 보고 승인하세요.".into()),
    }
}

/// Tells one state of the lecture at `path` and of what was made of it from
/// another by the sizes and times of the files alone.
pub fn glance(root: &Path, path: &Path) -> Result<String, String> {
    let path = files::real(path);
    let made = read(root, &path).ok_or(NONE)?.made;
    let all = made.all();
    let states = all.iter().map(|file| state_of(file));
    Ok(states.collect::<String>() + &glance_whole(&path, &all))
}

const NONE: &str = "이 강의로 만든 영상이 없습니다";

/// What the lecture at `path` is before its video is made; none when that cannot be told.
#[tauri::command(async)]
pub fn finish_seal(path: PathBuf, picked: State<Picked>, store: State<Store>) -> Option<String> {
    picked.check(&store, &path).ok()?;
    seal_whole(&files::real(&path), &[]).ok()
}

/// How the video last made of the lecture at `path` stands; none when there was none.
/// What was made can be shown from here on, and the draft be opened.
#[tauri::command(async)]
pub fn finish_standing(
    app: AppHandle,
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Option<Standing>, String> {
    picked.check(&store, &path)?;
    let standing = standing(store.root(), &path);
    if let Some(Standing { made, draft, .. }) = &standing {
        for file in [Some(&made.video), made.cover.as_ref()]
            .into_iter()
            .flatten()
        {
            let scope = app.asset_protocol_scope();
            scope.allow_file(file).map_err(|e| e.to_string())?;
        }
        if let Some(draft) = draft {
            picked.allow(draft);
        }
    }
    Ok(standing)
}

/// The glance of the lecture at `path`, for the screen to look at every moment.
#[tauri::command(async)]
pub fn finish_glance(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    glance(store.root(), &path)
}

/// Writes `text` as the title and the description; false when what is there is no longer `was`.
#[tauri::command(async)]
pub fn finish_write(
    path: PathBuf,
    was: String,
    text: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<bool, String> {
    picked.check(&store, &path)?;
    let made = read(store.root(), &files::real(&path)).ok_or(NONE)?.made;
    let file = made.about.ok_or(NONE)?;
    let unsaved = |e| format!("제목과 설명을 저장하지 못했습니다: {e}");
    if String::from_utf8_lossy(&std::fs::read(&file).map_err(unsaved)?) != was {
        return Ok(false);
    }
    files::replace(&file, |out| out.write_all(text.as_bytes())).map_err(unsaved)?;
    Ok(true)
}

/// Takes the PNG in the body as the cover.
#[tauri::command(async)]
pub fn finish_cover(
    request: Request<'_>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<(), String> {
    let path = PathBuf::from(&*files::header(&request, "path")?);
    picked.check(&store, &path)?;
    let made = read(store.root(), &files::real(&path)).ok_or(NONE)?.made;
    let file = made.cover.ok_or(NONE)?;
    let bytes = files::body(&request)?;
    files::replace(&file, |out| out.write_all(bytes))
        .map_err(|e| format!("표지 그림을 저장하지 못했습니다: {e}"))
}

/// Keeps which scenes the user wants done again, which is no longer what they approved.
#[tauri::command(async)]
pub fn finish_redo(
    path: PathBuf,
    redo: Vec<String>,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<(), String> {
    picked.check(&store, &path)?;
    let mut finished = read(store.root(), &files::real(&path)).ok_or(NONE)?;
    finished.redo = redo;
    finished.approval = None;
    write(store.root(), &finished)
}

/// Keeps the user's approval, which only the button of the screen asks for (src/lesson/finish.ts).
#[tauri::command(async)]
pub fn finish_approve(
    path: PathBuf,
    files: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<bool, String> {
    picked.check(&store, &path)?;
    approve(store.root(), &path, &files)
}

#[cfg(test)]
pub mod tests {
    use super::super::tests::empty;
    use super::super::LESSON;
    use super::*;

    /// A lecture of a page of the web with its video in the same folder, kept as made of it.
    fn finished(name: &str) -> (PathBuf, PathBuf, PathBuf) {
        let top = files::real(&empty(name));
        let (folder, root) = (top.join("강의"), top.join("app"));
        std::fs::create_dir_all(folder.join("audio")).unwrap();
        let path = folder.join(LESSON);
        let lesson = r#"{"document":"a.html","scenes":[{"audio":"audio/a.wav"},{}]}"#;
        for (file, text) in [
            (LESSON, lesson),
            ("a.html", "one"),
            ("audio/a.wav", "one"),
            ("audio/other.wav", "one"),
        ] {
            std::fs::write(folder.join(file), text).unwrap();
        }
        let seal = seal_whole(&path, &[]).unwrap();
        for file in ["v.mp4", "v.youtube.txt", "v.cover.png"] {
            std::fs::write(folder.join(file), "one").unwrap();
        }
        let made = Made {
            video: folder.join("v.mp4"),
            subtitles: None,
            chapters: None,
            about: Some(folder.join("v.youtube.txt")),
            cover: Some(folder.join("v.cover.png")),
        };
        keep(&root, &path, Some(seal), &made).unwrap();
        (top, root, path)
    }

    /// A lecture whose video is `video`, with all beside it, approved (youtube/upload_tests.rs).
    pub fn approved_lecture(name: &str, video: &[u8]) -> (PathBuf, PathBuf, PathBuf) {
        let (top, root, path) = finished(name);
        let mut made = read(&root, &path).unwrap().made;
        std::fs::write(&made.video, video).unwrap();
        std::fs::write(made.about.as_ref().unwrap(), "제목\n\n설명\n둘째 줄\n").unwrap();
        made.subtitles = Some(path.with_file_name("v.srt"));
        let srt = "1\n00:00:00,000 --> 00:00:01,000\n안녕하세요\n";
        std::fs::write(made.subtitles.as_ref().unwrap(), srt).unwrap();
        keep(&root, &path, None, &made).unwrap();
        let mut finished = read(&root, &path).unwrap();
        finished.lecture = Some(seal_whole(&path, &finished.made.all()).unwrap());
        write(&root, &finished).unwrap();
        approve_again(&root, &path);
        (top, root, path)
    }

    /// Approves what is there now, as the user would having seen it.
    pub fn approve_again(root: &Path, path: &Path) -> String {
        let files = now_is(root, path).files.unwrap();
        assert!(approve(root, path, &files).unwrap());
        files
    }

    fn now_is(root: &Path, path: &Path) -> Standing {
        standing(root, path).unwrap()
    }

    #[test]
    fn an_approval_is_of_what_was_made_and_of_the_lecture_it_was_made_of() {
        let (top, root, path) = finished("finish");
        let shown = now_is(&root, &path);
        assert!(shown.same == Some(true) && !shown.approved && shown.about == "one");
        assert!(!approve(&root, &path, "another").unwrap());
        assert!(approve(&root, &path, &shown.files.unwrap()).unwrap());
        assert!(now_is(&root, &path).approved);

        // a voice it does not have is not of it
        std::fs::write(path.with_file_name("audio").join("other.wav"), "two").unwrap();
        assert!(now_is(&root, &path).approved);
        for file in [
            "v.mp4",
            "v.youtube.txt",
            "v.cover.png",
            "a.html",
            "audio/a.wav",
        ] {
            let file = path.parent().unwrap().join(file);
            std::fs::write(&file, "two").unwrap();
            let changed = now_is(&root, &path);
            assert!(!changed.approved, "{}", file.display());
            let files = changed.files.unwrap();
            // one of another lecture is not approved
            assert_eq!(
                approve(&root, &path, &files).unwrap(),
                changed.same.unwrap()
            );
            std::fs::write(&file, "one").unwrap();
            let files = now_is(&root, &path).files.unwrap();
            assert!(approve(&root, &path, &files).unwrap());
        }
        std::fs::remove_file(path.with_file_name("v.cover.png")).unwrap();
        let gone = now_is(&root, &path);
        assert!(!gone.approved && gone.files.is_none() && gone.wrong.is_some());
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn one_with_scenes_to_do_again_is_not_approved() {
        let (top, root, path) = finished("finish-redo");
        let mut finished = read(&root, &path).unwrap();
        finished.redo = vec!["a".into()];
        write(&root, &finished).unwrap();
        let files = now_is(&root, &path).files.unwrap();
        assert!(!approve(&root, &path, &files).unwrap());

        // a lecture that changed as its video was made is not what it shows
        keep(&root, &path, Some("before".into()), &finished.made).unwrap();
        let made = now_is(&root, &path);
        assert!(made.redo.is_empty() && made.same.is_none());
        assert!(!approve(&root, &path, &files).unwrap());
        std::fs::remove_dir_all(top).unwrap();
    }
}
