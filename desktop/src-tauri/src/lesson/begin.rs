//! A lecture begun by 「강의 만들기」 (docs/DRAFT.md 「시작하기」, src/shell/begin.ts):
//! its folder in 문서, with a copy of the document to start from when there is
//! one, and a draft.json without scenes, which the user's AI writes.

use std::io::{self, Write};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, State};

use super::DRAFT;
use crate::class::{documents, drop_folder, made_whole, make_folder, DECK};
use crate::files::{self, Picked};
use crate::store::Store;

/// What the user asks of the lecture.
#[derive(Serialize, Deserialize)]
pub struct About {
    topic: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    audience: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    minutes: Option<serde_json::Number>,
    #[serde(skip_serializing_if = "Option::is_none")]
    request: Option<String>,
}

/// A draft.json as it begins, in the order docs/DRAFT.md has it.
#[derive(Serialize)]
struct Draft<'a> {
    format: &'a str,
    version: u8,
    title: &'a str,
    #[serde(skip_serializing_if = "Option::is_none")]
    document: Option<String>,
    about: &'a About,
    scenes: [(); 0],
}

/// Begins the lecture of `about` in a new folder named `title`, from the
/// document at `document` or from nothing; the path of its draft. `slides` is
/// whether an md is a deck.
#[tauri::command(async)]
pub fn draft_begin(
    app: AppHandle,
    title: String,
    about: About,
    document: Option<PathBuf>,
    slides: bool,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<PathBuf, String> {
    if let Some(document) = &document {
        picked.check(&store, document)?;
    }
    let path = begin(
        store.root(),
        &documents(&app)?,
        &title,
        &about,
        document.as_deref(),
        slides,
    )?;
    let path = files::real(&path);
    picked.allow(&path);
    Ok(path)
}

fn begin(
    root: &Path,
    documents: &Path,
    title: &str,
    about: &About,
    document: Option<&Path>,
    slides: bool,
) -> Result<PathBuf, String> {
    // a PDF is all in its file, and by a name as short as the folder's
    let pdf = document.filter(|path| {
        path.extension()
            .is_some_and(|ext| ext.eq_ignore_ascii_case("pdf"))
    });
    let beside = document.filter(|_| pdf.is_none());
    let named = match (pdf, beside.and_then(Path::file_name)) {
        (Some(_), _) => Some(format!("{title}.pdf")),
        (None, Some(name)) => Some(format!("{DECK}/{}", name.to_string_lossy())),
        (None, None) => None,
    };
    let folder = make_folder(root, documents, title, beside, slides)?;
    let write = || -> io::Result<()> {
        if let (Some(from), Some(name)) = (pdf, &named) {
            std::fs::copy(from, folder.join(name))?;
        }
        let draft = Draft {
            format: "hossam-lecture-draft",
            version: 1,
            title: &about.topic,
            document: named,
            about,
            scenes: [],
        };
        let text = serde_json::to_string_pretty(&draft).map_err(io::Error::other)?;
        files::replace(&folder.join(DRAFT), |out| writeln!(out, "{text}"))
    };
    if let Err(e) = write() {
        drop_folder(root, &folder);
        return Err(format!("강의 폴더를 만들지 못했습니다: {e}"));
    }
    made_whole(root, &folder);
    Ok(folder.join(DRAFT))
}

#[cfg(test)]
mod tests {
    use super::super::tests::empty;
    use super::*;

    #[test]
    fn begins_with_a_copy_of_the_document_and_no_scenes() {
        let top = empty("begin");
        let own = top.join("교안");
        std::fs::create_dir_all(own.join("img")).unwrap();
        for (name, text) in [
            ("a.pdf", "pdf"),
            ("alone.md", "# 글"),
            ("notes.md", "![](img/a.png)"),
            ("img/a.png", "png"),
        ] {
            std::fs::write(own.join(name), text).unwrap();
        }
        let about = About {
            topic: "분포: 그림".into(),
            audience: None,
            minutes: Some(5.into()),
            request: Some("쉽게".into()),
        };
        let begun = |document: Option<&str>| {
            let from = document.map(|name| own.join(name));
            let path = begin(&top, &top, "분포_ 그림", &about, from.as_deref(), false).unwrap();
            let draft: serde_json::Value =
                serde_json::from_slice(&std::fs::read(&path).unwrap()).unwrap();
            assert_eq!(draft["title"], "분포: 그림");
            assert_eq!(
                draft["about"],
                serde_json::json!({ "topic": "분포: 그림", "minutes": 5, "request": "쉽게" })
            );
            assert_eq!(draft["scenes"], serde_json::json!([]));
            let folder = path.parent().unwrap().to_path_buf();
            let document = draft["document"].as_str().map(str::to_owned);
            assert!(document.iter().all(|name| folder.join(name).is_file()));
            (folder, document)
        };
        let (first, none) = begun(None);
        assert!(first.ends_with("분포_ 그림") && none.is_none());
        let (second, pdf) = begun(Some("a.pdf"));
        assert!(second.ends_with("분포_ 그림 (2)"));
        assert_eq!(pdf.unwrap(), "분포_ 그림.pdf");
        // one that calls no other file goes alone
        let (alone, document) = begun(Some("alone.md"));
        assert_eq!(document.unwrap(), "deck/alone.md");
        assert_eq!(std::fs::read_dir(alone.join(DECK)).unwrap().count(), 1);
        let (whole, _) = begun(Some("notes.md"));
        assert!(whole.join("deck/img/a.png").is_file());
        // the user's own stay as they were
        assert_eq!(std::fs::read(own.join("a.pdf")).unwrap(), b"pdf");
        std::fs::remove_dir_all(top).unwrap();
    }
}
