//! The user's approval of a draft (docs/DRAFT.md 「승인」): kept in the app's
//! data folder and never in the lecture's, with the draft as it was and the
//! SHA-256 of its document, so that no file of a lecture, and no tool of the
//! AI's (mcp.rs has none), can approve one. What changed since is worked out by
//! the page (src/draft/approval.ts).

use std::fs::Metadata;
use std::io::{self, Write};
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use tauri::State;

use super::{file_beside, is_packed, json_of, read_beside, save, DRAFT, LESSON, MOST, MOST_FILES};
use crate::class::{is_hidden, is_left_out};
use crate::files::{self, Picked};
use crate::store::Store;

/// What of a lecture's folder is made of the draft, or kept of it: none of it takes an approval back.
const MADE: [&str; 6] = [
    DRAFT,
    save::DRAFT_BEFORE,
    LESSON,
    save::BEFORE,
    "audio",
    "recording",
];
/// The folder of the approvals in the app's data folder.
const FOLDER: &str = "approvals";

/// The approval of the draft at `path`.
#[derive(Serialize, Deserialize, Debug)]
pub struct Approval {
    path: PathBuf,
    /// When, in milliseconds since 1970.
    at: u64,
    /// The draft.json approved.
    draft: String,
    /// The seal of its document.
    files: String,
}

/// How a draft stands to its approval.
#[derive(Serialize)]
pub struct Standing {
    /// The seal of its document now; none while it has none that can be read, or `wrong` with it.
    files: Option<String>,
    wrong: Option<String>,
    approval: Option<Approval>,
    /// Whether voices or a lecture were made of it.
    voiced: bool,
}

pub fn hex(hash: &[u8]) -> String {
    hash.iter().map(|byte| format!("{byte:02x}")).collect()
}

/// A file or a link of a document, by its path in the lecture's folder.
type Entry = (String, PathBuf, Metadata);

/// All that the document of the draft at `path` is: a PDF alone, any other with
/// what lies in the lecture's folder, which it may show; links as themselves,
/// not what they lead to.
fn parts(path: &Path, document: &str) -> Result<Vec<Entry>, String> {
    let unread = |e: io::Error| format!("강의 폴더를 읽지 못했습니다: {e}");
    let file = file_beside(path, document)?;
    let meta = file.metadata().map_err(unread)?;
    let mut size = meta.len();
    let itself = (String::new(), file.clone(), meta);
    if file
        .extension()
        .is_some_and(|ext| ext.eq_ignore_ascii_case("pdf"))
    {
        return Ok(vec![itself]);
    }
    // also one the walk leaves out
    let mut all = vec![itself];
    let top = path.parent().ok_or("강의 폴더가 없습니다")?;
    let mut folders = vec![top.to_path_buf()];
    while let Some(folder) = folders.pop() {
        for entry in std::fs::read_dir(&folder).map_err(unread)? {
            let entry = entry.map_err(unread)?;
            let (path, name) = (entry.path(), entry.file_name());
            let name = name.to_string_lossy();
            let meta = entry.metadata().map_err(unread)?;
            let made = folder == top && MADE.contains(&&*name);
            if made || is_left_out(&name) || is_hidden(&meta) || is_packed(&path) {
                continue;
            }
            if meta.is_dir() {
                folders.push(path);
                continue;
            }
            size += meta.len();
            if all.len() > MOST_FILES || size > MOST {
                return Err(format!("강의 폴더에 파일이 {MOST_FILES}개나 2GB를 넘어 승인할 수 없습니다. 강의에 쓰는 파일만 남기세요"));
            }
            let inside = path.strip_prefix(top).unwrap_or(&path);
            let inside: Vec<_> = inside.iter().map(|part| part.to_string_lossy()).collect();
            all.push((inside.join("/"), path, meta));
        }
    }
    all.sort_by(|a, b| a.0.cmp(&b.0));
    Ok(all)
}

/// The seal of `all`: by what each has in it.
fn seal_of(all: Vec<Entry>) -> Result<String, String> {
    let mut seal = Sha256::new();
    for (name, file, meta) in all {
        let unread = |e: io::Error| format!("파일을 읽지 못했습니다: {name} ({e})");
        let (kind, what) = if meta.is_symlink() {
            let to = std::fs::read_link(&file).map_err(unread)?;
            (
                "link",
                hex(&Sha256::digest(to.to_string_lossy().as_bytes())),
            )
        } else {
            ("file", files::hash_of(&file).map_err(unread)?)
        };
        // each of a length told or fixed, so that no two folders read alike
        seal.update(format!("{kind} {} {name} {what} ", name.len()));
    }
    Ok(hex(&seal.finalize()))
}

/// The seal of the document of the draft at `path`: by what all its files have in them.
fn seal(path: &Path, document: &str) -> Result<String, String> {
    seal_of(parts(path, document)?)
}

/// All that the lecture at `path` is, but for `made`, which was made of it.
fn whole(path: &Path, made: &[&Path]) -> Result<Vec<Entry>, String> {
    let unread = |e: io::Error| format!("강의 파일을 읽지 못했습니다: {e}");
    if is_packed(path) {
        let meta = path.metadata().map_err(unread)?;
        return Ok(vec![(String::new(), path.into(), meta)]);
    }
    let lesson = json_of(&read_beside(path, LESSON)?).map_err(|e| e.to_string())?;
    let mut all = parts(path, lesson["document"].as_str().unwrap_or_default())?;
    all.retain(|(_, file, _)| !made.iter().any(|made| files::real(file) == **made));
    let scenes = lesson["scenes"].as_array().into_iter().flatten();
    let voices = scenes.filter_map(|scene| scene["audio"].as_str());
    for name in [LESSON].into_iter().chain(voices) {
        let file = file_beside(path, name)?;
        let meta = file.metadata().map_err(unread)?;
        all.push((name.into(), file, meta));
    }
    Ok(all)
}

/// The seal of the lecture at `path`, but for `made`, which was made of it.
pub fn seal_whole(path: &Path, made: &[&Path]) -> Result<String, String> {
    seal_of(whole(path, made)?)
}

/// Tells one state of the lecture at `path` from another by the sizes and times of its files alone.
pub fn glance_whole(path: &Path, made: &[&Path]) -> String {
    glance_of(whole(path, made).unwrap_or_default())
}

fn glance_of(all: Vec<Entry>) -> String {
    let mut seal = Sha256::new();
    for (name, _, meta) in all {
        seal.update(format!("{name} {} {:?} ", meta.len(), meta.modified().ok()));
    }
    hex(&seal.finalize())
}

/// What the draft.json at `path` has, and the document it names.
fn draft_at(path: &Path) -> Result<(String, Option<String>), String> {
    let text = String::from_utf8(read_beside(path, DRAFT)?).map_err(|e| e.to_string())?;
    let draft = json_of(text.as_bytes()).unwrap_or_default();
    let document = draft["document"].as_str().map(str::to_owned);
    Ok((text, document))
}

/// Where what the app keeps of the file at `path` is, in its own `folder`.
pub fn kept(root: &Path, folder: &str, path: &Path) -> PathBuf {
    let name = hex(&Sha256::digest(path.to_string_lossy().as_bytes()));
    root.join(folder).join(format!("{name}.json"))
}

/// Milliseconds since 1970.
pub fn now() -> u64 {
    let now = SystemTime::now().duration_since(UNIX_EPOCH);
    now.unwrap_or_default().as_millis() as u64
}

/// Whether there is a voice of a scene or of a sentence in the lecture's `folder`.
fn has_voice(folder: &Path) -> bool {
    ["audio", "audio/.parts"].iter().any(|within| {
        let files = std::fs::read_dir(folder.join(within)).into_iter().flatten();
        let mut names = files.flatten().map(|entry| entry.file_name());
        names.any(|name| Path::new(&name).extension().is_some_and(|of| of == "wav"))
    })
}

fn standing(root: &Path, path: &Path) -> Result<Standing, String> {
    let path = &files::real(path);
    let (_, document) = draft_at(path)?;
    let (files, wrong) = match document.map(|document| seal(path, &document)) {
        Some(Ok(files)) => (Some(files), None),
        Some(Err(wrong)) => (None, Some(wrong)),
        None => (None, None),
    };
    let approval = std::fs::read(kept(root, FOLDER, path))
        .ok()
        .and_then(|bytes| serde_json::from_slice(&bytes).ok())
        .filter(|approval: &Approval| approval.path == *path);
    let folder = path.parent().ok_or("강의 폴더가 없습니다")?;
    Ok(Standing {
        files,
        wrong,
        approval,
        voiced: folder.join(LESSON).is_file() || has_voice(folder),
    })
}

/// Keeps the approval of the draft at `path` as it was shown, of `stamp` and
/// its document of `files`; false when either is no longer that.
fn approve(root: &Path, path: &Path, stamp: &str, files: &str) -> Result<bool, String> {
    let path = &files::real(path);
    let (draft, document) = draft_at(path)?;
    let document = document.ok_or("document(보여 줄 문서)가 없습니다")?;
    if save::stamp_of_text(draft.as_bytes()) != stamp || seal(path, &document)? != files {
        return Ok(false);
    }
    let approval = Approval {
        path: path.clone(),
        at: now(),
        // which the page compares, and reads as JSON
        draft: draft.trim_start_matches('\u{feff}').into(),
        files: files.into(),
    };
    let to = kept(root, FOLDER, path);
    let bytes = serde_json::to_vec(&approval).map_err(|e| e.to_string())?;
    std::fs::create_dir_all(root.join(FOLDER))
        .and_then(|()| files::replace(&to, |out| out.write_all(&bytes)))
        .map_err(|e| format!("승인을 적어 두지 못했습니다: {e}"))?;
    Ok(true)
}

/// Whether the draft at `path` is of `stamp` and its document of `files`, those
/// an approval is of; whether it says what was approved is worked out by the page.
pub fn is_still(root: &Path, path: &Path, stamp: &str, files: &str) -> Result<bool, String> {
    let path = &files::real(path);
    let (draft, _) = draft_at(path)?;
    let now = standing(root, path)?;
    let approved = now.approval.is_some_and(|approval| approval.files == files);
    Ok(approved
        && now.files.as_deref() == Some(files)
        && save::stamp_of_text(draft.as_bytes()) == stamp)
}

/// Whether the draft at `path` was approved, as what, and the seal of its document now.
#[tauri::command(async)]
pub fn draft_standing(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Standing, String> {
    picked.check(&store, &path)?;
    standing(store.root(), &path)
}

/// Keeps the user's approval, which only the button of the draft's screen asks for (src/draft/entry.ts).
#[tauri::command(async)]
pub fn draft_approve(
    path: PathBuf,
    stamp: String,
    files: String,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<bool, String> {
    picked.check(&store, &path)?;
    approve(store.root(), &path, &stamp, &files)
}

/// Tells one state of the document of the draft at `path` from another by the
/// sizes and times of its files alone, for the screen to look at every moment.
#[tauri::command(async)]
pub fn draft_glance(
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<String, String> {
    picked.check(&store, &path)?;
    let (_, document) = draft_at(&path)?;
    // one that is not there is told of by the check
    let all = document.and_then(|document| parts(&path, &document).ok());
    Ok(glance_of(all.unwrap_or_default()))
}

/// Opens a source of a draft in the browser: a web address alone.
#[tauri::command]
pub fn open_source(url: String) -> Result<(), String> {
    let url = tauri::Url::parse(&url).map_err(|e| e.to_string())?;
    if !matches!(url.scheme(), "http" | "https") {
        return Err("http나 https로 시작하는 주소만 엽니다".into());
    }
    crate::menu::browse(url.as_str());
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::super::tests::empty;
    use super::*;

    /// A lecture's folder of the draft `draft`, with `files` beside it, and one of the app.
    fn lecture(name: &str, draft: &str, files: &[&str]) -> (PathBuf, PathBuf, PathBuf) {
        let top = empty(name);
        let (folder, root) = (top.join("강의"), top.join("app"));
        for file in files {
            let file = folder.join(file);
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file, "one").unwrap();
        }
        let path = folder.join(DRAFT);
        std::fs::write(&path, draft).unwrap();
        (top, root, path)
    }

    fn is_approved(root: &Path, path: &Path) -> bool {
        let now = standing(root, path).unwrap();
        now.approval.is_some_and(|was| {
            Some(was.files) == now.files && was.draft == draft_at(path).unwrap().0
        })
    }

    fn approve_now(root: &Path, path: &Path) -> bool {
        let stamp = save::stamp_of_text(&std::fs::read(path).unwrap());
        let files = standing(root, path).unwrap().files.unwrap();
        approve(root, path, &stamp, &files).unwrap()
    }

    #[test]
    fn an_approval_is_of_what_was_shown_and_kept_out_of_the_lecture() {
        let (top, root, path) = lecture("approve", r#"{"document":"a.pdf"}"#, &["a.pdf", "b.md"]);
        assert!(!is_approved(&root, &path));
        let files = standing(&root, &path).unwrap().files.unwrap();
        assert!(!approve(&root, &path, "another", &files).unwrap());
        let stamp = save::stamp_of_text(&std::fs::read(&path).unwrap());
        assert!(!approve(&root, &path, &stamp, "another").unwrap());
        assert!(standing(&root, &path).unwrap().approval.is_none());
        assert!(approve_now(&root, &path));
        assert!(is_approved(&root, &path));
        assert_eq!(
            std::fs::read_dir(path.parent().unwrap()).unwrap().count(),
            3
        );

        // what lies beside a PDF is not in it
        std::fs::write(path.with_file_name("b.md"), "two").unwrap();
        assert!(is_approved(&root, &path));
        std::fs::write(path.with_file_name("a.pdf"), "two").unwrap();
        assert!(!is_approved(&root, &path));

        // one moved is another
        let moved = top.join("옮김");
        std::fs::rename(path.parent().unwrap(), &moved).unwrap();
        assert!(standing(&root, &moved.join(DRAFT))
            .unwrap()
            .approval
            .is_none());
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn a_document_is_all_in_its_folder_but_what_is_made_of_the_draft() {
        let (top, root, path) = lecture(
            "approve-folder",
            r#"{"document":"deck/index.html"}"#,
            &["deck/index.html", "deck/audio/a.mp3", "pic.png"],
        );
        let folder = path.parent().unwrap().to_path_buf();
        assert!(approve_now(&root, &path));
        // the folder the microphone's tape is in, with nothing read yet
        std::fs::create_dir_all(folder.join("audio/.parts")).unwrap();
        assert!(!standing(&root, &path).unwrap().voiced);
        for made in [
            "lesson.json",
            "lesson.before-edit.json",
            "draft.before-edit.json",
            "audio/s1.wav",
            "recording/sound.pcm",
            "a.lecture",
            ".git/config",
            "deck/node_modules/x/a.js",
        ] {
            let file = folder.join(made);
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file, "x").unwrap();
            assert!(is_approved(&root, &path), "{made}");
        }
        assert!(standing(&root, &path).unwrap().voiced);
        for shown in ["pic.png", "deck/audio/a.mp3", "new.css"] {
            std::fs::write(folder.join(shown), "two").unwrap();
            assert!(!is_approved(&root, &path), "{shown}");
            assert!(approve_now(&root, &path));
        }
        #[cfg(unix)]
        {
            // by where it leads, not by what is there
            let outside = top.join("outside");
            std::fs::write(&outside, "one").unwrap();
            std::os::unix::fs::symlink(&outside, folder.join("link")).unwrap();
            assert!(!is_approved(&root, &path));
            assert!(approve_now(&root, &path));
            std::fs::write(&outside, "two").unwrap();
            assert!(is_approved(&root, &path));
        }
        std::fs::remove_file(folder.join("deck/index.html")).unwrap();
        let now = standing(&root, &path).unwrap();
        assert!(now.files.is_none() && now.wrong.is_some());
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn opens_only_web_addresses() {
        for url in [
            "file:///etc/passwd",
            "javascript:alert(1)",
            "/etc",
            "ssh://a",
        ] {
            assert!(open_source(url.into()).is_err(), "{url}");
        }
    }

    #[test]
    fn a_file_behind_a_mark_of_windows_is_read_as_any() {
        let draft = r#"{"document":"a.pdf"}"#;
        let (top, root, path) = lecture("approve-bom", &format!("\u{feff}{draft}"), &["a.pdf"]);
        let stamp = save::stamp_of_text(&std::fs::read(&path).unwrap());
        let files = standing(&root, &path).unwrap().files.unwrap();
        assert!(approve(&root, &path, &stamp, &files).unwrap());
        assert!(is_still(&root, &path, &stamp, &files).unwrap());
        // the page reads it as JSON
        assert_eq!(
            standing(&root, &path).unwrap().approval.unwrap().draft,
            draft
        );
        let lesson = path.with_file_name(LESSON);
        std::fs::write(&lesson, format!("\u{feff}{draft}")).unwrap();
        assert!(seal_whole(&lesson, &[]).is_ok());
        std::fs::remove_dir_all(top).unwrap();
    }
}
