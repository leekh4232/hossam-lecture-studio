//! 「불편한 점 보내기」 (DESIGN 「불편한 점 보내기」): the window whose text
//! becomes an issue of the app's GitHub repository, signed in as the user.
//! Everything of the network and the tokens happens here and in github.rs;
//! the page (src/feedback/) only shows what it is told. Its commands are a
//! plugin's, which Tauri lets only the window of capabilities/feedback.json
//! call, so no page of a document reaches them. It connects to github.com
//! and api.github.com only once the user presses 「전송」.

mod github;

use std::io::Write;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde::{Deserialize, Serialize};
use tauri::ipc::Channel;
use tauri::plugin::TauriPlugin;
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindowBuilder, WindowEvent, Wry};

use github::{Account, DeviceCode, Fail, Issue, Job};

pub const LABEL: &str = "feedback";
/// Where the user takes back what the app was allowed.
const REVOKE_PAGE: &str = "https://github.com/settings/apps/authorizations";

/// What the user has written, kept until it is registered.
#[derive(Clone, Default, Deserialize, Serialize)]
struct Draft {
    title: String,
    body: String,
    /// It was sent and may be registered already.
    uncertain: bool,
}

#[derive(Clone, Copy, Default, PartialEq, Serialize)]
#[serde(rename_all = "lowercase")]
enum Phase {
    #[default]
    Idle,
    /// Looking whether the user is signed in.
    Checking,
    /// Waiting for the user to sign in in the browser.
    Login,
    Posting,
}

/// A line for the user, with a link in it: the name `open_link` takes and its text.
#[derive(Clone, Default, Serialize)]
struct Note {
    text: String,
    link: Option<(&'static str, String)>,
    after: &'static str,
}

impl Note {
    fn new(text: impl Into<String>) -> Self {
        Self {
            text: text.into(),
            ..Default::default()
        }
    }

    fn maybe(why: &str) -> Self {
        Self {
            text: format!("{why} 이미 등록됐을 수 있습니다. 다시 보내면 같은 이슈가 두 개 생길 수 있으니 먼저 "),
            link: Some(("issues", "이슈 목록".into())),
            after: "을 확인하세요.",
        }
    }
}

/// What the page shows.
#[derive(Clone, Default, Serialize)]
struct Now {
    phase: Phase,
    /// The code to type in the browser, while signing in.
    code: String,
    note: Note,
    account: &'static str,
    uncertain: bool,
    /// The fields are to be emptied: said once.
    clear: bool,
}

#[derive(Default)]
struct Inner {
    draft: Draft,
    now: Now,
    page: Option<Channel<Now>>,
    job: Option<Arc<Job>>,
    login_page: String,
    issue_page: String,
    /// `draft` is written since its file was.
    unkept: bool,
}

impl Inner {
    /// Whether `job` is the sending going on, not one cancelled before.
    fn sends(&self, job: &Job) -> bool {
        self.job
            .as_deref()
            .is_some_and(|now| std::ptr::eq(now, job))
    }

    fn finish(&mut self, note: Note) {
        self.job = None;
        self.now.phase = Phase::Idle;
        self.now.code.clear();
        self.now.note = note;
    }

    /// Stops the sending with `note` after it; false, saying why, when the
    /// registering has started.
    fn stop(&mut self, note: Note) -> bool {
        if self.job.as_ref().is_some_and(|job| !job.cancel()) {
            self.now.note =
                Note::new("이미 GitHub에 보내는 중입니다. 결과를 받은 뒤에 닫을 수 있습니다.");
            return false;
        }
        self.finish(note);
        true
    }
}

pub struct Feedback {
    file: PathBuf,
    /// The one line sent with the text.
    about: String,
    browse: fn(&str),
    account: Account,
    inner: Mutex<Inner>,
}

impl Feedback {
    /// `folder` is the app's data folder, where the text not registered yet is kept.
    pub fn new(folder: PathBuf, version: &str, browse: fn(&str)) -> Self {
        let file = folder.join("feedback-draft.json");
        let draft: Draft = std::fs::read(&file)
            .ok()
            .and_then(|bytes| serde_json::from_slice(&bytes).ok())
            .unwrap_or_default();
        let mut inner = Inner::default();
        if draft.uncertain {
            inner.now.note = Note::maybe("지난번에 보낸 글의 결과를 받지 못했습니다.");
        }
        inner.draft = draft;
        Self {
            file,
            about: format!("{} {version} · {}", crate::docs::APP, system()),
            browse,
            account: Account::default(),
            inner: Mutex::new(inner),
        }
    }

    /// Changes what is known, and tells the page, in the order of the changes.
    fn change<T>(&self, change: impl FnOnce(&mut Inner) -> T) -> T {
        let mut inner = self.inner.lock().unwrap();
        let changed = change(&mut inner);
        inner.now.uncertain = inner.draft.uncertain;
        if let Some(page) = &inner.page {
            // fails for a window closed since
            let _ = page.send(inner.now.clone());
        }
        inner.now.clear = false;
        changed
    }

    /// Keeps `draft`, in its file too. The text stays in the window when the
    /// file cannot be written, so nothing stops for it.
    fn keep(&self, inner: &mut Inner, draft: Draft) {
        let blank = draft.title.trim().is_empty() && draft.body.trim().is_empty();
        let kept = if blank && !draft.uncertain {
            match std::fs::remove_file(&self.file) {
                Err(error) if error.kind() != std::io::ErrorKind::NotFound => Err(error),
                _ => Ok(()),
            }
        } else {
            self.write(&draft)
        };
        if let Err(error) = kept {
            eprintln!("cannot keep the text of 불편한 점 보내기: {error}");
        }
        inner.draft = draft;
        inner.unkept = false;
    }

    /// Keeps the text written since it was kept last.
    fn settle(&self) {
        let mut inner = self.inner.lock().unwrap();
        if inner.unkept {
            let draft = inner.draft.clone();
            self.keep(&mut inner, draft);
        }
    }

    fn write(&self, draft: &Draft) -> std::io::Result<()> {
        if let Some(folder) = self.file.parent() {
            std::fs::create_dir_all(folder)?;
        }
        let bytes = serde_json::to_vec(draft)?;
        crate::files::replace(&self.file, |out| out.write_all(&bytes))
    }

    /// Takes the text as the user writes it; not while it is being sent.
    /// True when `settle` is to follow, and does not yet.
    fn written(&self, title: String, body: String) -> bool {
        let mut inner = self.inner.lock().unwrap();
        if inner.job.is_some() {
            return false;
        }
        inner.draft.title = title;
        inner.draft.body = body;
        !std::mem::replace(&mut inner.unkept, true)
    }

    /// Registered already, the user says: the text goes.
    fn clear(&self) {
        self.change(|inner| {
            if inner.job.is_none() {
                self.keep(inner, Draft::default());
                inner.now.note = Note::default();
                inner.now.clear = true;
            }
        });
    }

    /// The sending to do now, none while one goes on or without a title.
    /// `again` is the user's word to send a text that may be registered.
    fn begin(&self, again: bool) -> Option<Arc<Job>> {
        self.change(|inner| {
            let draft = &inner.draft;
            if inner.job.is_some() || draft.title.trim().is_empty() || (draft.uncertain && !again) {
                return None;
            }
            let job = Arc::new(Job::default());
            inner.job = Some(job.clone());
            inner.now.phase = Phase::Checking;
            inner.now.note = Note::new("GitHub 로그인을 확인하는 중…");
            Some(job)
        })
    }

    /// Does the sending `job` to its end, and tells how it went.
    fn work(&self, job: &Arc<Job>) {
        let result = catch_unwind(AssertUnwindSafe(|| self.send(job))).unwrap_or_else(|_| {
            Err(if job.posting() {
                Fail::Maybe("보내는 중에 예상하지 못한 오류가 났습니다.".into())
            } else {
                Fail::No("예상하지 못한 오류로 보내지 못했습니다.".into())
            })
        });
        let account = self.account.state();
        self.change(|inner| {
            inner.now.account = account;
            // cancelled meanwhile, and maybe another going on
            if !inner.sends(job) {
                return;
            }
            let note = match result {
                Ok(Issue { number, url }) => {
                    self.keep(inner, Draft::default());
                    inner.now.clear = true;
                    inner.issue_page = url;
                    Note {
                        text: "보냈습니다. ".into(),
                        link: Some(("issue", format!("이슈 #{number} 보기"))),
                        after: "",
                    }
                }
                Err(Fail::Maybe(why)) => Note::maybe(&why),
                Err(Fail::Cancelled) => Note::default(),
                Err(Fail::No(why) | Fail::Unreachable(why) | Fail::Unauthorized(why)) => {
                    Note::new(format!("{why}\n쓴 글은 그대로 있습니다."))
                }
            };
            inner.finish(note);
        });
    }

    fn send(&self, job: &Job) -> Result<Issue, Fail> {
        let draft = self.inner.lock().unwrap().draft.clone();
        let mut token = self.account.token()?;
        loop {
            let signs_in = token.is_none();
            let access = match token.take() {
                Some(token) => token,
                None => self
                    .account
                    .sign_in(job, |code| self.show_code(job, code))?,
            };
            job.start_post()?;
            self.change(|inner| {
                inner.now.phase = Phase::Posting;
                inner.now.code.clear();
                inner.now.note = Note::new("GitHub에 보내는 중…");
                // kept before it goes out, for the next run when the app ends before the answer
                let uncertain = Draft {
                    uncertain: true,
                    ..draft.clone()
                };
                self.keep(inner, uncertain);
            });
            let result = github::register(&access, &draft.title, &draft.body, &self.about);
            let Err(fail @ (Fail::No(_) | Fail::Unauthorized(_))) = result else {
                return result;
            };
            // surely not registered: as it was before, uncertain still from an earlier sending
            self.change(|inner| self.keep(inner, draft.clone()));
            if signs_in || !matches!(fail, Fail::Unauthorized(_)) {
                return Err(fail);
            }
            self.account.sign_out();
            job.back_to_sign_in();
        }
    }

    /// Shows the code to type and opens the page to type it in, unless
    /// `job` was cancelled.
    fn show_code(&self, job: &Job, code: DeviceCode) {
        let shown = self.change(|inner| {
            let current = inner.sends(job);
            if current {
                inner.now.phase = Phase::Login;
                inner.now.code = code.user_code;
                inner.now.account = "out";
                inner.now.note = Note::new("브라우저에서 로그인을 마치기를 기다리는 중…");
                inner.login_page.clone_from(&code.url);
            }
            current
        });
        if shown {
            (self.browse)(&code.url);
        }
    }
}

/// The system's name and version.
#[cfg(target_os = "macos")]
fn system() -> String {
    let version = objc2_foundation::NSProcessInfo::processInfo().operatingSystemVersion();
    format!(
        "macOS {}.{}.{}",
        version.majorVersion, version.minorVersion, version.patchVersion
    )
}

/// The system's name and version. Windows 11 still calls itself 10.0, from build 22000.
#[cfg(windows)]
fn system() -> String {
    use windows::Wdk::System::SystemServices::RtlGetVersion;
    use windows::Win32::System::SystemInformation::OSVERSIONINFOW;

    let mut version = OSVERSIONINFOW {
        dwOSVersionInfoSize: std::mem::size_of::<OSVERSIONINFOW>() as u32,
        ..Default::default()
    };
    // SAFETY: a structure of the size it says, which the call fills
    let _ = unsafe { RtlGetVersion(&mut version) };
    let build = version.dwBuildNumber;
    let name = if build >= 22000 {
        11
    } else {
        version.dwMajorVersion
    };
    format!("Windows {name} (빌드 {build})")
}

// ---------- the window ----------

static OPENING: AtomicBool = AtomicBool::new(false);

/// Opens the window, or brings it to the front; made on a thread of its own,
/// as making one in a command or a menu's handler deadlocks on Windows (docs.rs).
pub fn show(app: &AppHandle) {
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
            eprintln!("cannot open the window of 불편한 점 보내기: {error}");
        }
        OPENING.store(false, Ordering::Relaxed);
    });
}

fn open(app: &AppHandle) -> tauri::Result<()> {
    let builder = WebviewWindowBuilder::new(app, LABEL, WebviewUrl::App("feedback.html".into()))
        .title("불편한 점 보내기")
        .inner_size(560.0, 560.0)
        .min_inner_size(420.0, 460.0);
    #[cfg(feature = "test-driver")]
    let builder = builder.visible(!crate::test_driver::hidden()).focused(!crate::test_driver::hidden());
    #[cfg(windows)]
    let builder = crate::docs::windows_webview(builder);
    let window = builder.build()?;
    #[cfg(windows)]
    crate::guard_win::no_browser_keys(&window);
    let app = app.clone();
    window.on_window_event(move |event| {
        let WindowEvent::CloseRequested { api, .. } = event else {
            return;
        };
        let feedback = app.state::<Feedback>();
        feedback.settle();
        let closes = feedback.change(|inner| {
            // said again when the window opens again
            let note = if inner.draft.uncertain {
                Note::maybe("앞서 보낸 글의 결과를 받지 못했습니다.")
            } else {
                Note::default()
            };
            inner.stop(note)
        });
        if !closes {
            api.prevent_close();
        }
    });
    Ok(())
}

/// Closes the window with the app's own, so that the app ends with it. It
/// stays while an issue is being registered, to say how it went.
pub fn close(app: &AppHandle) {
    if let Some(window) = app.get_webview_window(LABEL) {
        let _ = window.close();
    }
}

/// Whether quitting has to wait for the answer of an issue being
/// registered; the window then says so.
pub fn holds(app: &AppHandle) -> bool {
    let holds = app.state::<Feedback>().change(|inner| {
        let posting = inner.job.as_ref().is_some_and(|job| job.posting());
        posting && !inner.stop(Note::default())
    });
    if holds {
        show(app);
    }
    holds
}

/// 설정 「정보와 라이선스」 opens the window: the one command for the app's own page.
#[tauri::command]
pub fn feedback_show(app: AppHandle) {
    show(&app);
}

// ---------- the commands of the window alone ----------

pub fn plugin() -> TauriPlugin<Wry> {
    tauri::plugin::Builder::new("feedback")
        .invoke_handler(tauri::generate_handler![
            watch, save, send, cancel, clear, sign_out, open_link
        ])
        .build()
}

/// What the page starts with.
#[derive(Serialize)]
struct Start {
    title: String,
    body: String,
    about: String,
}

/// The page tells where it hears of each change from now on.
#[tauri::command(async)]
fn watch(app: AppHandle, page: Channel<Now>) -> Start {
    let feedback = app.state::<Feedback>();
    let account = feedback.account.state();
    feedback.change(|inner| {
        inner.page = Some(page);
        inner.now.account = account;
        Start {
            title: inner.draft.title.clone(),
            body: inner.draft.body.clone(),
            about: feedback.about.clone(),
        }
    })
}

/// Keeps the text written last as the app ends with the window open.
pub fn settle_on_exit(app: &AppHandle) {
    if let Some(feedback) = app.try_state::<Feedback>() {
        feedback.settle();
    }
}

/// Takes the text at each letter, in their order as the commands of the main
/// thread are, and so before the key that closes the window. The file, written
/// whole, follows no more often than this.
#[tauri::command]
fn save(app: AppHandle, title: String, body: String) {
    const APART: Duration = Duration::from_millis(300);
    if app.state::<Feedback>().written(title, body) {
        std::thread::spawn(move || {
            std::thread::sleep(APART);
            app.state::<Feedback>().settle();
        });
    }
}

#[tauri::command(async)]
fn send(app: AppHandle, title: String, body: String, again: bool) {
    let feedback = app.state::<Feedback>();
    feedback.written(title, body);
    feedback.settle();
    if let Some(job) = feedback.begin(again) {
        let app = app.clone();
        std::thread::spawn(move || {
            app.state::<Feedback>().work(&job);
        });
    }
}

#[tauri::command(async)]
fn cancel(app: AppHandle) {
    let note = Note::new("취소했습니다. 쓴 글은 그대로 있습니다.");
    app.state::<Feedback>().change(|inner| inner.stop(note));
}

#[tauri::command(async)]
fn clear(app: AppHandle) {
    app.state::<Feedback>().clear();
}

#[tauri::command(async)]
fn sign_out(app: AppHandle) {
    let feedback = app.state::<Feedback>();
    if feedback.inner.lock().unwrap().job.is_some() {
        return;
    }
    let done = if feedback.account.sign_out() {
        "이 컴퓨터의 로그인 정보를 지웠습니다."
    } else {
        "이 컴퓨터의 자격 증명 저장소에서 로그인 정보를 지우지 못했습니다."
    };
    let account = feedback.account.state();
    feedback.change(|inner| {
        inner.now.account = account;
        inner.now.note = Note {
            text: format!("{done} 앱에 준 허용까지 거두려면 "),
            link: Some(("revoke", "GitHub 설정".into())),
            after: "에서 해제하세요.",
        };
    });
}

/// Opens one of the window's own links in the browser; the page only names it.
#[tauri::command(async)]
fn open_link(app: AppHandle, name: String) {
    let feedback = app.state::<Feedback>();
    let url = {
        let inner = feedback.inner.lock().unwrap();
        match name.as_str() {
            "login" => inner.login_page.clone(),
            "issue" => inner.issue_page.clone(),
            "issues" => format!("{}/issues", crate::menu::GITHUB),
            "revoke" => REVOKE_PAGE.into(),
            _ => return,
        }
    };
    if !url.is_empty() {
        (feedback.browse)(&url);
    }
}
