//! 「유튜브에 올리기」 (docs/YOUTUBE.md): the window where the user connects
//! the app to their own Google project and sends an approved video to their
//! channel. Everything of the network and the secrets happens here, in
//! google.rs and in upload.rs; the page (src/youtube/) only shows
//! what it is told. Its commands are a plugin's, which Tauri lets only the
//! window of capabilities/youtube.json call, so no page of a document and no
//! tool of the AI's reaches them.

mod google;
mod upload;

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};

use serde::Serialize;
use tauri::ipc::Channel as Page;
use tauri::plugin::TauriPlugin;
use tauri::{AppHandle, Manager, State, WebviewUrl, WebviewWindowBuilder, WindowEvent, Wry};
use tauri_plugin_dialog::DialogExt;

use google::{Channel, Fail, Google, Job, Stage};
use upload::{Lecture, Outcome, Step, Upload, Wish};

use crate::files::Picked;
use crate::store::Store;

pub const LABEL: &str = "youtube";

/// The pages the window opens in the browser, by the names it has for them.
const PAGES: [(&str, &str); 11] = [
    (
        "project",
        "https://console.cloud.google.com/auth/overview/personal",
    ),
    (
        "api",
        "https://console.cloud.google.com/apis/library/youtube.googleapis.com",
    ),
    (
        "guide",
        "https://support.google.com/cloud/answer/15544987?hl=ko",
    ),
    ("permissions", "https://myaccount.google.com/permissions"),
    ("terms", "https://www.youtube.com/t/terms"),
    ("privacy", "https://policies.google.com/privacy"),
    ("channel", "https://www.youtube.com/create_channel"),
    ("verify", "https://www.youtube.com/verify"),
    (
        "rules",
        "https://www.youtube.com/howyoutubeworks/policies/community-guidelines/",
    ),
    ("studio", "https://studio.youtube.com/"),
    (
        "quota",
        "https://console.cloud.google.com/apis/api/youtube.googleapis.com/quotas",
    ),
];

/// A line for the user, and a page to open after it: its name of `PAGES` and
/// the text of its button.
#[derive(Clone, Default, Serialize, Debug)]
struct Note {
    text: String,
    link: Option<(&'static str, &'static str)>,
}

impl Note {
    fn new(text: impl Into<String>) -> Self {
        let text = text.into();
        Self { text, link: None }
    }

    fn with(text: &str, page: &'static str, label: &'static str) -> Self {
        Self {
            link: Some((page, label)),
            ..Self::new(text)
        }
    }

    fn of(fail: Fail) -> Self {
        match fail {
            Fail::Stopped => Self::default(),
            Fail::Unreachable => Self::new(
                "구글이 답하지 않습니다. 인터넷 연결을 확인하고 조금 뒤에 다시 하세요.",
            ),
            Fail::SignedOut => Self::new("구글 로그인이 끝났습니다. 다시 연결하세요."),
            Fail::Say(why) => Self::new(why),
            Fail::Words(why) => Self::new(why),
            Fail::Ask { why, .. } => Self::with(&why, "studio", "유튜브 스튜디오 열기"),
            Fail::Refused { status, reason } => match reason.as_str() {
                "accessNotConfigured" | "SERVICE_DISABLED" => Self::with(
                    "구글 프로젝트에서 YouTube Data API v3가 꺼져 있습니다. 앱에 연결한 프로젝트를 골라 켜고, 몇 분 뒤에 다시 하세요.",
                    "api",
                    "API 페이지 열기",
                ),
                "quotaExceeded" | "dailyLimitExceeded" => Self::with(
                    "구글 프로젝트의 하루 한도를 다 썼습니다. 한도는 미국 태평양 시간 자정(한국 시간 오후 4시, 겨울에는 5시)에 풀립니다.",
                    "quota",
                    "한도 보기",
                ),
                "uploadLimitExceeded" => Self::new(
                    "이 채널이 하루에 올릴 수 있는 영상 수를 넘었습니다. 24시간 뒤에 다시 하세요.",
                ),
                upload::COVER_FORBIDDEN => Self::with(
                    "직접 만든 표지는 전화번호로 확인을 마친 채널만 쓸 수 있습니다. 채널을 확인한 뒤 다시 하세요.",
                    "verify",
                    "채널 확인 페이지 열기",
                ),
                "youtubeSignupRequired" => Self::with(NO_CHANNEL, "channel", "채널 만들기"),
                "insufficientPermissions" | "ACCESS_TOKEN_SCOPE_INSUFFICIENT" => Self::new(
                    "유튜브를 관리하는 권한이 없습니다. 연결을 끊고 다시 연결하면서 권한을 허락하세요.",
                ),
                "" => Self::new(format!("구글이 요청을 받지 않았습니다(HTTP {status}).")),
                _ => Self::new(format!(
                    "구글이 요청을 받지 않았습니다(HTTP {status}, {reason})."
                )),
            },
        }
    }
}

const NO_CHANNEL: &str =
    "이 구글 계정에는 유튜브 채널이 없습니다. 유튜브에서 채널을 만든 뒤 다시 확인하세요.";

/// What is going on.
#[derive(Clone, Copy, Default, PartialEq, Serialize, Debug)]
#[serde(rename_all = "lowercase")]
enum Phase {
    #[default]
    Idle,
    /// Waiting for the user in the browser.
    Login,
    /// Asking Google.
    Asking,
    Uploading,
}

/// What the page shows.
#[derive(Clone, Default, Serialize, Debug)]
struct Now {
    phase: Phase,
    stage: Stage,
    /// The channel of the sign-in, once YouTube has told it.
    channel: Option<Channel>,
    /// The lecture the window was opened for.
    lecture: Option<Lecture>,
    step: Option<Step>,
    note: Note,
    /// The upload that the note asks about: whether to go on all the same.
    asks: Option<String>,
}

#[derive(Default)]
struct Inner {
    now: Now,
    path: Option<PathBuf>,
    page: Option<Page<Now>>,
    job: Option<Arc<Job>>,
    /// Asked for while one that was stopped had yet to end.
    again: bool,
}

#[derive(Default)]
pub struct Youtube {
    google: Google,
    inner: Mutex<Inner>,
}

impl Youtube {
    /// Changes what is known, and tells the page, in the order of the changes.
    fn change<T>(&self, change: impl FnOnce(&mut Inner) -> T) -> T {
        let mut inner = self.inner.lock().unwrap();
        let changed = change(&mut inner);
        if let Some(page) = &inner.page {
            // fails for a window closed since
            let _ = page.send(inner.now.clone());
        }
        changed
    }

    /// Does `work`, one at a time, to its end; what it says is the note then.
    /// True when it was stopped and asked for again since: `find` is to follow.
    fn run(&self, phase: Phase, work: impl FnOnce(&Job) -> Result<Note, Fail>) -> bool {
        let job = Arc::new(Job::default());
        let begun = self.change(|inner| {
            let free = inner.job.is_none();
            if let Some(going) = &inner.job {
                inner.again |= going.check().is_err();
            } else {
                inner.job = Some(job.clone());
                inner.now.phase = phase;
                inner.now.note = Note::default();
                inner.now.asks = None;
            }
            free
        });
        if !begun {
            return false;
        }
        let result = work(&job);
        let asks = match &result {
            Err(Fail::Ask { about, .. }) => Some(about.clone()),
            _ => None,
        };
        let note = result.unwrap_or_else(Note::of);
        let stage = self.google.stage();
        self.change(|inner| {
            inner.job = None;
            inner.now.phase = Phase::Idle;
            inner.now.step = None;
            inner.now.asks = asks;
            inner.now.stage = stage;
            if stage != Stage::Connected {
                inner.now.channel = None;
            }
            inner.now.note = note;
            std::mem::take(&mut inner.again)
        })
    }

    /// Finds the channel of the sign-in there is and how the lecture stands to it, to show them.
    fn find(&self, root: &Path) {
        while self.run(Phase::Asking, |job| self.find_channel(root, job)) && self.connected() {}
    }

    fn connected(&self) -> bool {
        self.inner.lock().unwrap().now.stage == Stage::Connected
    }

    /// Makes the lecture at `path` the window's, in place of another it asks
    /// Google about; the title of the other when that goes up.
    fn turn_to(&self, path: &Path) -> Result<(), String> {
        self.change(|inner| {
            if inner.path.as_deref() == Some(path) && inner.job.is_some() {
                return Ok(());
            }
            if inner.now.phase == Phase::Uploading {
                let title = inner.now.lecture.as_ref().map(Lecture::title);
                return Err(title.unwrap_or_default().into());
            }
            // the sign-in goes on, and asks about the one there is after it
            if let Some(job) = inner
                .job
                .as_ref()
                .filter(|_| inner.now.phase == Phase::Asking)
            {
                job.stop();
            }
            inner.path = Some(path.into());
            inner.now.lecture = None;
            Ok(())
        })
    }

    /// Finds the channel of the sign-in, and how the lecture stands to it.
    fn find_channel(&self, root: &Path, job: &Job) -> Result<Note, Fail> {
        let channel = self.google.channel(job)?;
        self.change(|inner| inner.now.channel.clone_from(&channel));
        let Some(channel) = channel else {
            return Ok(Note::with(NO_CHANNEL, "channel", "채널 만들기"));
        };
        let Some(path) = self.path() else {
            return Ok(Note::default());
        };
        let upload = self.upload(root, &path, job, &|_| {});
        let refused = match upload::record(root, &path, Some(&channel)) {
            Some(record) => upload.look(&record, &channel),
            None => Ok(None),
        };
        // also when YouTube did not tell, for the user to go on from
        self.look(root);
        Ok(refused?.map_or_else(Note::default, |why| {
            Note::with(&why, "studio", "유튜브 스튜디오 열기")
        }))
    }

    fn path(&self) -> Option<PathBuf> {
        self.inner.lock().unwrap().path.clone()
    }

    /// Reads the lecture of the window as it is now, which reads all of its video.
    fn look(&self, root: &Path) {
        let (path, channel) = {
            let inner = self.inner.lock().unwrap();
            (inner.path.clone(), inner.now.channel.clone())
        };
        let lecture = path
            .as_ref()
            .map(|path| Lecture::of(root, path, channel.as_ref()));
        self.change(|inner| {
            // another may have taken its place meanwhile
            if inner.path == path {
                inner.now.lecture = lecture;
            }
        });
    }

    fn upload<'a>(
        &'a self,
        root: &'a Path,
        path: &'a Path,
        job: &'a Job,
        tell: &'a dyn Fn(Step),
    ) -> Upload<'a> {
        Upload {
            google: &self.google,
            root,
            path,
            job,
            tell,
        }
    }

    fn send(&self, root: &Path, wish: &Wish) {
        let Some(path) = self.path() else {
            return;
        };
        self.run(Phase::Uploading, |job| {
            let tell = |step| self.change(|inner| inner.now.step = Some(step));
            let result = self.upload(root, &path, job, &tell).go(wish);
            self.look(root);
            match result {
                Err(Fail::Stopped) => Ok(Note::new("멈췄습니다. 이어서 할 수 있습니다.")),
                result => result.map(note_of),
            }
        });
    }

    fn connect(&self, root: &Path, browse: impl Fn(&str), signed_in: impl FnOnce()) {
        let again = self.run(Phase::Login, |job| {
            self.google.sign_in(job, browse)?;
            signed_in();
            self.change(|inner| {
                inner.now.phase = Phase::Asking;
                inner.now.stage = Stage::Connected;
            });
            self.find_channel(root, job)
        });
        if again && self.connected() {
            self.find(root);
        }
    }

    fn disconnect(&self, root: &Path) {
        self.run(Phase::Asking, |_| {
            upload::forget_places(root);
            Ok(if self.google.disconnect()? {
                Note::new("연결을 끊고 이 컴퓨터의 연결 정보를 지웠습니다. 올린 영상과 구글 프로젝트는 그대로 있습니다.")
            } else {
                Note::with(
                    "이 컴퓨터의 연결 정보를 지웠지만 구글에 알리지 못했습니다. 구글 계정의 연결 페이지에서 이 앱의 연결을 직접 끊으세요.",
                    "permissions",
                    "연결 페이지 열기",
                )
            })
        });
    }

    fn stop(&self) {
        if let Some(job) = &self.inner.lock().unwrap().job {
            job.stop();
        }
    }
}

/// What the user reads of an upload whose video is there.
fn note_of(Outcome { failed, told }: Outcome) -> Note {
    let mut lines = vec![if failed.is_empty() {
        "영상을 올렸습니다.".to_string()
    } else {
        "영상은 올렸지만 끝나지 않은 것이 있습니다.".into()
    }];
    let mut link = None;
    for (what, fail) in failed {
        let note = Note::of(fail);
        lines.push(format!("{what}: {}", note.text));
        link = link.or(note.link);
    }
    lines.extend(told);
    Note {
        text: lines.join("\n"),
        link: link.or(Some(("studio", "유튜브 스튜디오 열기"))),
    }
}

// ---------- the window ----------

static OPENING: AtomicBool = AtomicBool::new(false);

/// Opens the window, or brings it to the front; made on a thread of its own,
/// as making one in a command deadlocks on Windows (docs.rs).
fn show(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(LABEL) {
        crate::docs::to_front(&window);
        return;
    }
    if OPENING.swap(true, Ordering::Relaxed) {
        return;
    }
    let app = app.clone();
    std::thread::spawn(move || {
        if let Err(error) = open(&app) {
            eprintln!("cannot open the window of 유튜브에 올리기: {error}");
        }
        OPENING.store(false, Ordering::Relaxed);
    });
}

fn open(app: &AppHandle) -> tauri::Result<()> {
    let builder = WebviewWindowBuilder::new(app, LABEL, WebviewUrl::App("youtube.html".into()))
        .title("유튜브에 올리기")
        .inner_size(600.0, 680.0)
        .min_inner_size(460.0, 480.0);
    #[cfg(windows)]
    let builder = crate::docs::windows_webview(builder);
    #[cfg(feature = "test-driver")]
    let builder = builder.visible(!crate::test_driver::hidden());
    let window = builder.build()?;
    #[cfg(windows)]
    crate::guard_win::no_browser_keys(&window);
    let app = app.clone();
    window.on_window_event(move |event| {
        if matches!(event, WindowEvent::Destroyed) {
            app.state::<Youtube>().stop();
        }
    });
    Ok(())
}

/// Whether a lecture goes up now.
pub fn uploading(app: &AppHandle) -> bool {
    app.state::<Youtube>().inner.lock().unwrap().now.phase == Phase::Uploading
}

/// Closes the window with the app's own, so that the app ends with it.
pub fn close(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(LABEL) {
        let _ = window.close();
    }
}

/// 완성본 확인 opens the window for the lecture at `path`: the one command
/// for the app's own page. While another goes up the window stays of that
/// one, and its title is given to tell the user.
#[tauri::command(async)]
pub fn youtube_show(
    app: AppHandle,
    path: PathBuf,
    picked: State<Picked>,
    store: State<Store>,
) -> Result<Option<String>, String> {
    picked.check(&store, &path)?;
    if let Err(other) = app.state::<Youtube>().turn_to(&path) {
        return Ok(Some(other));
    }
    // a window made now asks by itself
    if app.get_webview_window(LABEL).is_some() {
        refresh(&app);
    }
    show(&app);
    Ok(None)
}

/// Tells how the lecture and the connection stand now.
fn refresh(app: &AppHandle) {
    let youtube = app.state::<Youtube>();
    let stage = youtube.google.stage();
    youtube.change(|inner| {
        inner.now.stage = stage;
        // not of an upload that goes on
        if inner.job.is_none() {
            inner.now.note = Note::default();
            inner.now.asks = None;
        }
    });
    if stage == Stage::Connected {
        apart(app, |youtube, root| youtube.find(root));
    }
}

// ---------- the commands of the window alone ----------

pub fn plugin() -> TauriPlugin<Wry> {
    tauri::plugin::Builder::new("youtube")
        .invoke_handler(tauri::generate_handler![
            watch,
            pick_client,
            connect,
            check,
            upload_go,
            stop,
            disconnect,
            open_link
        ])
        .build()
}

/// Does `work` on a thread of its own, as it may wait for long; with the app's data folder.
fn apart(app: &AppHandle, work: impl FnOnce(&Youtube, &Path) + Send + 'static) {
    let app = app.clone();
    std::thread::spawn(move || work(&app.state::<Youtube>(), app.state::<Store>().root()));
}

/// The page tells where it hears of each change from now on.
#[tauri::command(async)]
fn watch(app: AppHandle, page: Page<Now>) {
    app.state::<Youtube>().inner.lock().unwrap().page = Some(page);
    refresh(&app);
}

/// Takes the client of a file the user picks, which the page never sees.
#[tauri::command(async)]
fn pick_client(app: AppHandle) {
    let mut dialog = app
        .dialog()
        .file()
        .add_filter("구글 클라이언트 파일", &["json"]);
    if let Some(window) = app.get_webview_window(LABEL) {
        dialog = dialog.set_parent(&window);
    }
    let file = dialog.blocking_pick_file();
    let Some(path) = file.and_then(|file| file.into_path().ok()) else {
        return;
    };
    let youtube = app.state::<Youtube>();
    youtube.run(Phase::Asking, |_| {
        let json = std::fs::read(&path).map_err(|_| Fail::Say("파일을 읽지 못했습니다."))?;
        youtube.google.take_client(&json)?;
        Ok(Note::new("클라이언트 정보를 이 컴퓨터의 자격 증명 저장소에 넣었습니다. 받은 JSON 파일에는 비밀이 들어 있으니, 연결을 마친 뒤 지우세요."))
    });
}

#[tauri::command(async)]
fn connect(app: AppHandle) {
    let to_front = app.clone();
    apart(&app, move |youtube, root| {
        youtube.connect(root, browse, || {
            if let Some(window) = to_front.get_webview_window(LABEL) {
                crate::docs::to_front(&window);
            }
        });
    });
}

#[tauri::command(async)]
fn check(app: AppHandle) {
    refresh(&app);
}

/// Sends what the window showed, by its button alone.
#[tauri::command(async)]
fn upload_go(app: AppHandle, wish: Wish) {
    apart(&app, move |youtube, root| youtube.send(root, &wish));
}

#[tauri::command(async)]
fn stop(app: AppHandle) {
    app.state::<Youtube>().stop();
}

#[tauri::command(async)]
fn disconnect(app: AppHandle) {
    apart(&app, |youtube, root| youtube.disconnect(root));
}

/// Opens one of the window's own links in the browser; the page only names it.
#[tauri::command(async)]
fn open_link(name: String) {
    if let Some((_, url)) = PAGES.iter().find(|(page, _)| *page == name) {
        browse(url);
    }
}

/// Opens `url` in the browser; in the automatic run that checks the app it is
/// written down for the run to open.
fn browse(url: &str) {
    #[cfg(not(feature = "test-driver"))]
    crate::menu::browse(url);
    #[cfg(feature = "test-driver")]
    if let Some(folder) = std::env::var_os("HV_TEST_KEPT") {
        let _ = std::fs::write(std::path::Path::new(&folder).join("browse"), url);
    }
}
