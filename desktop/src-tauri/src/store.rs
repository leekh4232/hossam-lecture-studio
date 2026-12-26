//! What the viewer keeps between runs, in the app's data folder instead of
//! the web view's storage (ARCHITECTURE 「크롬 의존 대체표」): the recent
//! documents, signatures, bookmarks, the viewer's settings and the app's own
//! (`app`, DESIGN 「환경 설정」) as JSON lists of records with an `id`, and the
//! changes kept until they are saved (임시 보관) as files of their own, as they
//! are whole PDFs.

use std::collections::hash_map::Entry;
use std::collections::HashMap;
use std::io::{ErrorKind, Write};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use serde_json::{json, Value};
use tauri::ipc::{Request, Response};
use tauri::{AppHandle, Manager, State};
use tauri_plugin_dialog::{DialogExt, MessageDialogKind};

use crate::files::{body, header, rename, replace, Picked};

const STORES: [&str; 6] = ["recent", "signatures", "bookmarks", "settings", "app", "md"];
/// Recent documents kept, as in the extension; older ones are dropped. 최근
/// 문서 개수 (the app's `recentCount`, 0 to this) is how many of them are shown
/// and written to the file; the others stay for this run only.
const RECENT_KEPT: usize = 20;

pub struct Store {
    folder: PathBuf,
    lists: Mutex<HashMap<&'static str, Vec<Value>>>,
    /// The documents opened while the recent list could not be read, which go
    /// in it once it can: the viewer opens a document by its entry.
    unread: Mutex<Vec<Value>>,
}

fn store_name(name: &str) -> Result<&'static str, String> {
    STORES
        .into_iter()
        .find(|s| *s == name)
        .ok_or_else(|| format!("no store {name}"))
}

fn id_of(value: &Value) -> Option<&str> {
    value.get("id")?.as_str()
}

impl Store {
    pub fn new(folder: PathBuf) -> Self {
        Self {
            folder,
            lists: Mutex::default(),
            unread: Mutex::default(),
        }
    }

    /// Runs `with` on the list of store `name`, read from its file the first
    /// time. One that cannot be read, as while another program holds it, is
    /// read again the next time: taken for empty, it would be written so. The
    /// recent documents are those of this run until then.
    fn with<T>(
        &self,
        name: &'static str,
        with: impl FnOnce(&mut Vec<Value>) -> T,
    ) -> Result<T, String> {
        self.with_read(name, |list, _| with(list))
    }

    /// As `with`, which is also told why the list is not that of the file.
    fn with_read<T>(
        &self,
        name: &'static str,
        with: impl FnOnce(&mut Vec<Value>, Result<(), String>) -> T,
    ) -> Result<T, String> {
        let mut lists = self.lists.lock().unwrap();
        let list = match lists.entry(name) {
            Entry::Occupied(entry) => entry.into_mut(),
            Entry::Vacant(entry) => match self.read(name) {
                Ok(mut list) => {
                    if name == "recent" {
                        add_recent(&mut list, std::mem::take(&mut self.unread.lock().unwrap()));
                    }
                    entry.insert(list)
                }
                Err(e) => {
                    eprintln!("cannot read the store {name}: {e}");
                    if name != "recent" {
                        return Err(e.to_string());
                    }
                    return Ok(with(&mut self.unread.lock().unwrap(), Err(e.to_string())));
                }
            },
        };
        Ok(with(list, Ok(())))
    }

    /// Whether the list of store `name` is that of its file.
    fn is_read(&self, name: &str) -> bool {
        self.lists.lock().unwrap().contains_key(name)
    }

    /// The list in the file of store `name`, empty before it is made. A file
    /// that is no list is put aside, and an empty one takes its place.
    fn read(&self, name: &str) -> std::io::Result<Vec<Value>> {
        let file = self.file(name);
        let bytes = match std::fs::read(&file) {
            Err(e) if e.kind() == ErrorKind::NotFound => return Ok(vec![]),
            read => read?,
        };
        serde_json::from_slice(&bytes).or_else(|e| {
            let aside = self.folder.join(format!("{name}.broken-{}.json", now_ms()));
            eprintln!("the store {name} is broken, kept as {aside:?}: {e}");
            rename(&file, &aside)?;
            Ok(vec![])
        })
    }

    /// The app's data folder, which holds the store and what the app installs (slidev.rs).
    pub fn root(&self) -> &Path {
        self.folder.parent().unwrap_or(&self.folder)
    }

    fn file(&self, name: &str) -> PathBuf {
        self.folder.join(format!("{name}.json"))
    }

    /// Changes the list of store `name` with `change` and writes it to its
    /// file, unless that could not be read.
    fn change(
        &self,
        name: &'static str,
        change: impl FnOnce(&mut Vec<Value>),
    ) -> Result<(), String> {
        // read before the lock, which `recent_count` takes too
        let count = (name == "recent").then(|| self.recent_count());
        self.with_read(name, |list, read| {
            change(list);
            read?;
            std::fs::create_dir_all(&self.folder).map_err(|e| e.to_string())?;
            let bytes = match count {
                Some(count) => serde_json::to_vec(&shown(list, count)),
                None => serde_json::to_vec(list),
            }
            .map_err(|e| e.to_string())?;
            replace(&self.file(name), |out| out.write_all(&bytes)).map_err(|e| e.to_string())
        })?
    }

    /// The app's setting `id`, none when it was never changed.
    pub fn app(&self, id: &str) -> Option<Value> {
        self.with("app", |list| {
            list.iter()
                .find(|v| id_of(v) == Some(id))
                .and_then(|v| v.get("value").cloned())
        })
        .ok()?
    }

    /// Sets the app's setting `id` to `value`.
    pub fn put_app(&self, id: &str, value: Value) -> Result<(), String> {
        self.change("app", |list| {
            list.retain(|v| id_of(v) != Some(id));
            list.push(json!({ "id": id, "value": value }));
        })
    }

    /// The random value kept as the app's setting `id`, made at the first need.
    pub fn secret(&self, id: &str) -> Result<String, String> {
        if let Some(Value::String(secret)) = self.app(id) {
            return Ok(secret);
        }
        let mut bytes = [0u8; 32];
        getrandom::fill(&mut bytes).map_err(|e| e.to_string())?;
        let secret: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
        self.put_app(id, secret.clone().into())?;
        Ok(secret)
    }

    /// 최근 문서 개수: how many recent documents are shown and kept.
    fn recent_count(&self) -> usize {
        self.app("recentCount")
            .and_then(|v| v.as_u64())
            .map_or(RECENT_KEPT, |n| (n as usize).min(RECENT_KEPT))
    }

    /// The recent documents shown and kept, the last opened first.
    fn shown_recent(&self) -> Vec<Value> {
        let count = self.recent_count();
        self.with("recent", |list| shown(list, count))
            .unwrap_or_default()
    }

    pub fn recent_has(&self, path: &Path) -> bool {
        let path = path.to_string_lossy();
        self.with("recent", |list| {
            list.iter().any(|entry| same_path(entry, &path))
        })
        .unwrap_or(false)
    }

    /// The files of the recent list and their names, the last opened first.
    pub fn recent_files(&self) -> Vec<(PathBuf, String)> {
        self.shown_recent()
            .iter()
            .filter_map(|entry| {
                let path = entry.get("path")?.as_str()?;
                let name = entry.get("name").and_then(Value::as_str).unwrap_or(path);
                Some((PathBuf::from(path), name.to_string()))
            })
            .collect()
    }

    /// Puts the document at `path` first in the recent list, as the viewer
    /// does when it shows one, and gives the id of its entry. A list that
    /// cannot be read or written stays for this run: the document opens all the same.
    pub fn remember(&self, path: &Path) -> String {
        let path_text = path.to_string_lossy().into_owned();
        let name = path
            .file_name()
            .unwrap_or_default()
            .to_string_lossy()
            .into_owned();
        let opened_at = now_ms();
        let mut id = String::new();
        let kept = self.change("recent", |list| {
            let same = list.iter().position(|entry| same_path(entry, &path_text));
            let mut entry = match same {
                Some(i) => list.remove(i),
                None => json!({ "id": format!("{opened_at:x}-{:x}", rand_part()) }),
            };
            id = id_of(&entry).unwrap_or_default().to_string();
            entry["name"] = json!(name);
            entry["path"] = json!(path_text);
            entry["openedAt"] = json!(opened_at);
            list.insert(0, entry);
            sort_recent(list);
            list.truncate(RECENT_KEPT);
        });
        if let Err(error) = kept {
            eprintln!("cannot keep the recent documents: {error}");
        }
        id
    }

    fn kept_folder(&self) -> PathBuf {
        self.folder.join("kept")
    }
}

/// The first `count` of the recent documents, the last opened first.
fn shown(list: &[Value], count: usize) -> Vec<Value> {
    let mut shown = list.to_vec();
    sort_recent(&mut shown);
    shown.truncate(count);
    shown
}

/// Puts the recent documents in the order they were last opened, the latest first.
fn sort_recent(list: &mut [Value]) {
    let opened = |entry: &Value| entry.get("openedAt").and_then(Value::as_u64).unwrap_or(0);
    list.sort_by_key(|entry| std::cmp::Reverse(opened(entry)));
}

/// Puts `opened` in the recent documents `list`: each keeps the id it was
/// opened by, and what the list had of the same file.
fn add_recent(list: &mut Vec<Value>, opened: Vec<Value>) {
    for entry in opened {
        let path = entry.get("path").and_then(Value::as_str).unwrap_or("");
        let same = list.iter().position(|old| same_path(old, path));
        let mut whole = same.map_or_else(|| json!({}), |i| list.remove(i));
        if let (Some(whole), Value::Object(entry)) = (whole.as_object_mut(), entry) {
            whole.extend(entry);
        }
        list.push(whole);
    }
    sort_recent(list);
    list.truncate(RECENT_KEPT);
}

/// Now, in milliseconds since 1970.
fn now_ms() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |d| d.as_millis() as u64)
}

/// A number that differs from run to run, for ids made in the same millisecond.
fn rand_part() -> u64 {
    use std::hash::{BuildHasher, RandomState};
    RandomState::new().hash_one(std::process::id())
}

#[tauri::command]
pub fn store_all(store: State<Store>, name: String) -> Result<Vec<Value>, String> {
    let name = store_name(&name)?;
    Ok(if name == "recent" {
        store.shown_recent()
    } else {
        store.with(name, |list| list.clone())?
    })
}

#[tauri::command]
pub fn store_get(store: State<Store>, name: String, id: String) -> Result<Option<Value>, String> {
    store.with(store_name(&name)?, |list| {
        list.iter().find(|v| id_of(v) == Some(&id)).cloned()
    })
}

/// Puts `value` in store `name` in place of the record of the same id. A
/// recent document must be a file the user picked, so the list only ever
/// holds files the page may read again.
#[tauri::command]
pub fn store_put(
    app: AppHandle,
    store: State<Store>,
    picked: State<Picked>,
    name: String,
    value: Value,
) -> Result<(), String> {
    let name = store_name(&name)?;
    let id = id_of(&value).ok_or("a record needs an id")?.to_string();
    if name == "recent" {
        let path = PathBuf::from(
            value
                .get("path")
                .and_then(Value::as_str)
                .ok_or("a recent document needs a path")?,
        );
        picked.check(&store, &path)?;
    }
    let mut kept = store.change(name, |list| {
        if name == "recent" {
            drop_others_of_its_file(list, &value);
        }
        match list.iter_mut().find(|v| id_of(v) == Some(&id)) {
            Some(old) => *old = value,
            None => list.push(value),
        }
    });
    // the recent list's file keeps no more than 최근 문서 개수 from now
    if name == "app" && id == "recentCount" {
        kept = kept.and(store.change("recent", |_| {}));
    }
    refresh_menu(&app, name);
    told(&app, name, kept)
}

/// Whether the user heard that a change was not kept, since one last was.
static TOLD: AtomicBool = AtomicBool::new(false);

/// What to say of a change of store `name` not kept: once, until one is kept
/// again, as a slider or a disk that is full gives many. Nothing of the recent
/// documents, which stand in no one's way. `read` is whether the file could be.
fn unkept(name: &str, kept: &Result<(), String>, read: bool, told: &AtomicBool) -> Option<String> {
    let Err(error) = kept else {
        told.store(false, Ordering::SeqCst);
        return None;
    };
    let what = match name {
        "recent" => return None,
        "signatures" => "서명을",
        "bookmarks" => "북마크를",
        _ => "설정을",
    };
    let why = if read {
        "지금은 바뀐 대로 쓰지만, 앱을 다시 켜면 돌아갑니다. 디스크에 남은 공간이 있는지 확인한 뒤 다시 바꿔 주세요."
    } else {
        "전에 저장한 파일을 읽지 못해 지워지지 않게 그대로 두었습니다. 백신이나 동기화 프로그램이 파일을 쓰고 있을 수 있으니 잠시 뒤 다시 바꿔 주세요."
    };
    (!told.swap(true, Ordering::SeqCst))
        .then(|| format!("{what} 저장하지 못했습니다. {why}\n\n{error}"))
}

/// `kept`, once the user heard of it when it failed.
fn told(app: &AppHandle, name: &str, kept: Result<(), String>) -> Result<(), String> {
    let read = app.state::<Store>().is_read(name);
    if let Some(text) = unkept(name, &kept, read, &TOLD) {
        app.dialog()
            .message(text)
            .title(crate::docs::APP)
            .kind(MessageDialogKind::Warning)
            .show(|_| {});
    }
    kept
}

/// The menu shows the recent documents, as many as 최근 문서 개수 (an app setting) says.
fn refresh_menu(app: &AppHandle, name: &str) {
    if name == "recent" || name == "app" {
        crate::menu::refresh(app);
    }
}

#[tauri::command]
pub fn store_delete(
    app: AppHandle,
    store: State<Store>,
    name: String,
    id: String,
) -> Result<(), String> {
    let name = store_name(&name)?;
    let kept = store.change(name, |list| list.retain(|v| id_of(v) != Some(&id)));
    refresh_menu(&app, name);
    told(&app, name, kept)
}

/// Takes the entries of the file of `entry` under another id out of the recent
/// documents `list`: with 최근 문서 개수 0 the page sees none of them, and
/// gives a file that is there already an id of its own.
fn drop_others_of_its_file(list: &mut Vec<Value>, entry: &Value) {
    if let Some(path) = entry.get("path").and_then(Value::as_str) {
        list.retain(|v| id_of(v) == id_of(entry) || !same_path(v, path));
    }
}

/// Whether recent entry `entry` is of the file at `path`.
fn same_path(entry: &Value, path: &str) -> bool {
    entry.get("path").and_then(Value::as_str) == Some(path)
}

/// The files of the changes kept as `id`: the bytes and what is known of
/// them. `id` is the fingerprint of the file changed, then a space and what
/// tells its place (upstream shared/kept.ts), which earlier versions left out.
fn kept_files(store: &Store, id: &str) -> Result<(PathBuf, PathBuf), String> {
    let (file, place) = id.split_once(' ').unwrap_or((id, "0"));
    let plain = |text: &str| text.bytes().all(|b| b.is_ascii_hexdigit() || b == b'-');
    if file.len() != 64 || !(1..=64).contains(&place.len()) || !plain(file) || !plain(place) {
        return Err(format!("not a fingerprint: {id}"));
    }
    let folder = store.kept_folder();
    Ok((
        folder.join(format!("{id}.pdf")),
        folder.join(format!("{id}.json")),
    ))
}

/// Keeps the raw request body as the changes `id` (a header); `kept_record` tells of them then.
#[tauri::command(async)]
pub fn kept_put(store: State<Store>, request: Request<'_>) -> Result<(), String> {
    let (data, _) = kept_files(&store, &header(&request, "id")?)?;
    std::fs::create_dir_all(store.kept_folder()).map_err(|e| e.to_string())?;
    let bytes = body(&request)?;
    replace(&data, |out| out.write_all(bytes)).map_err(|e| e.to_string())
}

/// Keeps what is known of the changes `id` just put: name, path, keptAt, size
/// and how their pages go with those of the file.
#[tauri::command(async)]
pub fn kept_record(store: State<Store>, id: String, record: Value) -> Result<(), String> {
    let (_, info) = kept_files(&store, &id)?;
    let bytes = serde_json::to_vec(&record).map_err(|e| e.to_string())?;
    replace(&info, |out| out.write_all(&bytes)).map_err(|e| e.to_string())
}

/// What is known of the changes kept for file `id`, without their bytes; None when there are none.
#[tauri::command(async)]
pub fn kept_info(store: State<Store>, id: String) -> Result<Option<Value>, String> {
    let (_, info) = kept_files(&store, &id)?;
    Ok(std::fs::read(info)
        .ok()
        .and_then(|bytes| serde_json::from_slice(&bytes).ok()))
}

/// The bytes of the changes kept for file `id`, sent raw.
#[tauri::command(async)]
pub fn kept_get(store: State<Store>, id: String) -> Result<Response, String> {
    let (data, _) = kept_files(&store, &id)?;
    std::fs::read(data)
        .map(Response::new)
        .map_err(|e| e.to_string())
}

/// What is known of every file's kept changes, with their `id`.
#[tauri::command(async)]
pub fn kept_list(store: State<Store>) -> Vec<Value> {
    let Ok(entries) = std::fs::read_dir(store.kept_folder()) else {
        return vec![];
    };
    entries
        .flatten()
        .filter_map(|entry| {
            let path = entry.path();
            if path.extension().and_then(|ext| ext.to_str()) != Some("json") {
                return None;
            }
            let id = path.file_stem()?.to_str()?.to_string();
            let mut record: Value = serde_json::from_slice(&std::fs::read(&path).ok()?).ok()?;
            record["id"] = json!(id);
            Some(record)
        })
        .collect()
}

/// Whether no file is at `path`, the place of a file whose changes are kept.
/// Off the main thread, as a network drive cut off takes long to answer.
#[tauri::command(async)]
pub fn file_gone(path: PathBuf) -> bool {
    !path.exists()
}

#[tauri::command(async)]
pub fn kept_delete(store: State<Store>, id: String) -> Result<(), String> {
    let (data, info) = kept_files(&store, &id)?;
    for file in [data, info] {
        if let Err(e) = std::fs::remove_file(file) {
            if e.kind() != std::io::ErrorKind::NotFound {
                return Err(e.to_string());
            }
        }
    }
    Ok(())
}

/// The store in the app's data folder, or in `data` beside the program for
/// the Windows portable zip.
pub fn init(app: &tauri::App) -> Result<Store, Box<dyn std::error::Error>> {
    let folder = match portable() {
        Some(dir) => dir.clone(),
        None => app.path().app_data_dir()?,
    };
    Ok(Store::new(folder.join("store")))
}

/// The folder `data` beside the program on Windows, when it is there: the
/// portable zip comes with it, and the app keeps all its data in it
/// (DESIGN 「배포」). Found once, so the store, the web view and the updater
/// all go by the same answer.
pub fn portable() -> Option<&'static PathBuf> {
    static PORTABLE: std::sync::OnceLock<Option<PathBuf>> = std::sync::OnceLock::new();
    PORTABLE
        .get_or_init(|| {
            if !cfg!(windows) {
                return None;
            }
            let dir = std::env::current_exe().ok()?.parent()?.join("data");
            dir.is_dir().then_some(dir)
        })
        .as_ref()
}

/// Why the portable program cannot keep its data in `dir`, as in a folder
/// only an administrator writes (Program Files) or on a read-only drive: a
/// file written there and removed again.
pub fn unwritable(dir: &Path) -> Option<String> {
    let probe = dir.join(".write-check");
    match std::fs::write(&probe, b"") {
        Ok(()) => {
            let _ = std::fs::remove_file(probe);
            None
        }
        Err(error) => Some(error.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A store that cannot be written, as on a full disk: its folder is a file.
    fn broken(name: &str) -> (Store, PathBuf) {
        let file = std::env::temp_dir().join(format!("hv-store-{name}-{}", std::process::id()));
        std::fs::write(&file, b"").unwrap();
        (Store::new(file.clone()), file)
    }

    #[test]
    fn a_document_opens_when_the_recent_list_cannot_be_written() {
        let (store, file) = broken("recent");
        let path = Path::new("/lecture/one.pdf");
        let id = store.remember(path);
        assert!(!id.is_empty());
        // the viewer finds it by the id for this run
        assert!(store.recent_has(path));
        assert_eq!(store.remember(path), id);
        std::fs::remove_file(file).unwrap();
    }

    #[test]
    fn a_file_is_once_in_the_recent_list() {
        let entry = |id, path| json!({ "id": id, "path": path });
        let mut list = vec![entry("1", "/a.pdf"), entry("2", "/b.pdf")];
        // the same entry again, a file under a new id, and a file not there yet
        for (id, path, left) in [
            ("1", "/a.pdf", vec!["1", "2"]),
            ("3", "/a.pdf", vec!["2"]),
            ("4", "/c.pdf", vec!["2"]),
        ] {
            drop_others_of_its_file(&mut list, &entry(id, path));
            assert_eq!(list.iter().filter_map(id_of).collect::<Vec<_>>(), left);
        }
    }

    #[test]
    fn tells_once_of_what_is_not_kept() {
        let (store, file) = broken("app");
        let failed = store.put_app("tabs", json!(false));
        assert!(failed.is_err());
        let told = AtomicBool::new(false);
        assert_eq!(unkept("recent", &failed, true, &told), None);
        assert!(unkept("app", &failed, true, &told)
            .unwrap()
            .starts_with("설정을 저장하지 못했습니다. 지금은"));
        assert_eq!(unkept("signatures", &failed, true, &told), None);
        // kept again, then not: told anew
        assert_eq!(unkept("app", &Ok(()), true, &told), None);
        assert!(unkept("signatures", &failed, false, &told)
            .unwrap()
            .starts_with("서명을 저장하지 못했습니다. 전에 저장한 파일을 읽지 못해"));
        std::fs::remove_file(file).unwrap();
    }

    fn store(name: &str) -> Store {
        let folder = std::env::temp_dir().join(format!("hv-store-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&folder);
        std::fs::create_dir_all(&folder).unwrap();
        Store::new(folder)
    }

    #[test]
    fn a_store_that_cannot_be_read_is_not_written_over() {
        let store = store("unread");
        // a folder in the file's place, which cannot be read as a file
        let file = store.file("app");
        std::fs::create_dir(&file).unwrap();
        assert!(store.put_app("theme", json!("dark")).is_err());
        assert_eq!(store.app("theme"), None);
        std::fs::remove_dir(&file).unwrap();
        std::fs::write(&file, r#"[{"id":"tabs","value":false}]"#).unwrap();
        store.put_app("theme", json!("dark")).unwrap();
        let again = Store::new(store.folder.clone());
        assert_eq!(
            (again.app("tabs"), again.app("theme")),
            (Some(json!(false)), Some(json!("dark")))
        );
        std::fs::remove_dir_all(&store.folder).unwrap();
    }

    #[test]
    fn a_document_opens_when_the_recent_list_cannot_be_read() {
        let store = store("unread-recent");
        let file = store.file("recent");
        std::fs::create_dir(&file).unwrap();
        let (one, two) = (Path::new("/lecture/one.pdf"), Path::new("/lecture/two.pdf"));
        let id = store.remember(one);
        assert!(!id.is_empty() && store.recent_has(one));
        assert_eq!(store.remember(one), id);
        // read at last: what it had stays, and the one opened keeps its id
        std::fs::remove_dir(&file).unwrap();
        let had = r#"[{"id":"a","path":"/lecture/one.pdf","openedAt":1,"place":{"page":3}},
            {"id":"b","path":"/lecture/three.pdf","openedAt":2}]"#;
        std::fs::write(&file, had).unwrap();
        store.remember(two);
        let again = Store::new(store.folder.clone());
        let files: Vec<_> = again
            .recent_files()
            .into_iter()
            .map(|(path, _)| path)
            .collect();
        assert_eq!(files, [two, one, Path::new("/lecture/three.pdf")]);
        let entry = again.with("recent", |list| list[1].clone()).unwrap();
        assert_eq!(
            (&entry["id"], &entry["place"]["page"]),
            (&json!(id), &json!(3))
        );
        std::fs::remove_dir_all(&store.folder).unwrap();
    }

    #[test]
    fn a_broken_store_is_kept_aside() {
        let store = store("broken");
        std::fs::write(store.file("signatures"), r#"[{"id":"a""#).unwrap();
        store
            .change("signatures", |list| list.push(json!({ "id": "b" })))
            .unwrap();
        let aside = std::fs::read_dir(&store.folder)
            .unwrap()
            .flatten()
            .find(|entry| entry.file_name().to_string_lossy().contains(".broken-"))
            .unwrap();
        assert_eq!(std::fs::read(aside.path()).unwrap(), br#"[{"id":"a""#);
        std::fs::remove_dir_all(&store.folder).unwrap();
    }

    #[test]
    fn kept_changes_are_found_by_file_and_place() {
        let store = store("kept");
        let file = "a1".repeat(32);
        for id in [
            file.clone(),
            format!("{file} {}", "b2".repeat(32)),
            format!("{file} 0f8fad5b-d9cb-469f-a165-70867728950e"),
        ] {
            assert!(kept_files(&store, &id).is_ok(), "{id}");
        }
        for id in [
            "../a".into(),
            format!("{file} "),
            format!("{file} ../../a"),
            format!("{file} a b"),
            file[1..].to_string(),
        ] {
            assert!(kept_files(&store, &id).is_err(), "{id}");
        }
        std::fs::remove_dir_all(&store.folder).unwrap();
    }
}
