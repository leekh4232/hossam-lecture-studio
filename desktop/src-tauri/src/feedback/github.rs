//! The app's sign-in to GitHub by a device code, its tokens, and the issue
//! registered with them (the 「불편한 점 보내기」 spec that the Hossam apps
//! share: docs/feedback-spec.md of leekh4232/hossam-repo-sync). Tokens and
//! the `device_code` go in no log, no message and no argument; what the user
//! reads is written here, but for GitHub's own `message`.

use std::borrow::Cow;
use std::fs::File;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Condvar, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use percent_encoding::{utf8_percent_encode, NON_ALPHANUMERIC};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use crate::credential::{self, Place, Unusable};

/// The GitHub App all Hossam apps use; this id is public.
const CLIENT_ID: &str = "Iv23li9tblDqvQfLGF2q";
const HOST: &str = "https://github.com/";
const ISSUES_API: &str = "https://api.github.com/repos/leekh4232/hossam-lecture-studio/issues";
const DEVICE: &str = "https://github.com/login/device/code";
const TOKEN: &str = "https://github.com/login/oauth/access_token";
const DEVICE_GRANT: &str = "urn:ietf:params:oauth:grant-type:device_code";

/// The sign-in's place in the system's store of credentials.
const SIGN_IN: Place = Place {
    service: Cow::Borrowed("kr.hossam.lecturestudio.desktop.feedback"),
    account: "github",
};

/// The connection's limit is well under the whole request's: a request that
/// ran out of time before it was connected is then known not to have gone out.
const CONNECT_WITHIN: Duration = Duration::from_secs(15);
const ANSWER_WITHIN: Duration = Duration::from_secs(45);
/// Added to the wait between two questions when GitHub is slow or out of reach.
const SLOWER: Duration = Duration::from_secs(5);
/// A token is renewed from this long before it ends, in seconds.
const RENEW_EARLY: u64 = 300;

/// Why an issue was not registered, in words for the user; `Maybe` when it
/// may have been, which is never sent again by itself.
#[derive(Debug)]
pub enum Fail {
    No(String),
    Maybe(String),
    Cancelled,
    /// The sign-in's server out of reach, or not answering for now.
    Unreachable(String),
    /// The token is not taken any more (401).
    Unauthorized(String),
}

#[derive(Debug, PartialEq)]
pub struct Issue {
    pub number: u64,
    pub url: String,
}

/// The code the user types in the browser, and where.
pub struct DeviceCode {
    pub user_code: String,
    pub url: String,
}

// ---------- requests ----------

struct Answer {
    status: u16,
    /// The headers say too many requests were made.
    limited: bool,
    body: Vec<u8>,
}

/// No answer came: the request never went out, or it did and what became of
/// it is not known.
enum NoAnswer {
    NotSent,
    Lost,
}

/// Posts `body`, with `token` for the API and without one for the sign-in.
/// Redirects are not followed, which would take the token to another
/// address, and nothing is sent twice. A client for each request: one kept
/// alive could be found closed only once the request was on its way.
fn post(url: &str, token: Option<&str>, body: String) -> Result<Answer, NoAnswer> {
    // reqwest is built without one (the updater's features), and the updater
    // puts it in only as it looks for a new version; refused when there is one
    // (deprecated for having no post-quantum algorithms; the same one as the updater's)
    #[allow(deprecated)]
    let _ = rustls::crypto::ring::default_provider().install_default();
    // the tests' stand-in for GitHub, in no other build
    #[cfg(test)]
    let url = &tests::address(url);
    #[cfg(all(feature = "test-driver", not(test)))]
    let url = &match std::env::var("HV_TEST_GITHUB") {
        Ok(base) => url.replace("https://api.github.com", &base).replace("https://github.com", &base),
        Err(_) => "http://127.0.0.1:9".into(),
    };
    let unsent = |error: reqwest::Error| {
        if error.is_connect() || error.is_builder() {
            NoAnswer::NotSent
        } else {
            NoAnswer::Lost
        }
    };
    tauri::async_runtime::block_on(async {
        let request = reqwest::Client::builder()
            .user_agent("hossam-lecture-studio")
            .redirect(reqwest::redirect::Policy::none())
            .retry(reqwest::retry::never())
            .connect_timeout(CONNECT_WITHIN)
            .timeout(ANSWER_WITHIN)
            .build()
            .map_err(unsent)?
            .post(url)
            .body(body);
        let request = match token {
            Some(token) => request
                .bearer_auth(token)
                .header("Accept", "application/vnd.github+json")
                .header("Content-Type", "application/json")
                .header("X-GitHub-Api-Version", "2026-03-10"),
            None => request
                .header("Accept", "application/json")
                .header("Content-Type", "application/x-www-form-urlencoded"),
        };
        let response = request.send().await.map_err(unsent)?;
        let status = response.status();
        let headers = response.headers();
        let limited = headers.contains_key("retry-after")
            || headers
                .get("x-ratelimit-remaining")
                .is_some_and(|left| left == "0");
        let body = match response.bytes().await {
            Ok(bytes) => bytes.to_vec(),
            Err(_) if status.is_success() => return Err(NoAnswer::Lost),
            // the status alone says why
            Err(_) => Vec::new(),
        };
        Ok(Answer {
            status: status.as_u16(),
            limited,
            body,
        })
    })
}

/// The JSON of an answer; null, which has no fields, when it is none.
fn parsed(body: &[u8]) -> Value {
    serde_json::from_slice(body).unwrap_or_default()
}

fn text<'a>(answer: &'a Value, key: &str) -> &'a str {
    answer[key].as_str().unwrap_or_default()
}

// ---------- one sending ----------

#[derive(Clone, Copy, Default, PartialEq)]
enum Stage {
    #[default]
    Before,
    Posting,
    Cancelled,
}

/// One press of 「전송」. Its one lock decides between 취소 and the start of
/// the registering, so that only one of them happens.
#[derive(Default)]
pub struct Job {
    stage: Mutex<Stage>,
    changed: Condvar,
}

impl Job {
    /// False when the registering has started, which nothing stops.
    pub fn cancel(&self) -> bool {
        let mut stage = self.stage.lock().unwrap();
        if *stage == Stage::Posting {
            return false;
        }
        *stage = Stage::Cancelled;
        self.changed.notify_all();
        true
    }

    pub fn posting(&self) -> bool {
        *self.stage.lock().unwrap() == Stage::Posting
    }

    pub fn start_post(&self) -> Result<(), Fail> {
        let mut stage = self.stage.lock().unwrap();
        if *stage == Stage::Cancelled {
            return Err(Fail::Cancelled);
        }
        *stage = Stage::Posting;
        Ok(())
    }

    /// Surely not registered, and to sign in again: it can be cancelled again.
    pub fn back_to_sign_in(&self) {
        *self.stage.lock().unwrap() = Stage::Before;
    }

    fn check(&self) -> Result<(), Fail> {
        self.wait(Duration::ZERO)
    }

    /// Waits for `time`, or until cancelled.
    fn wait(&self, time: Duration) -> Result<(), Fail> {
        let stage = self.stage.lock().unwrap();
        let (stage, _) = self
            .changed
            .wait_timeout_while(stage, time, |stage| *stage != Stage::Cancelled)
            .unwrap();
        if *stage == Stage::Cancelled {
            Err(Fail::Cancelled)
        } else {
            Ok(())
        }
    }
}

// ---------- signing in ----------

/// The tokens as they are kept; the times are seconds since 1970, 0 for no end.
#[derive(Clone, Deserialize, Serialize)]
struct Tokens {
    access: String,
    access_until: u64,
    refresh: String,
    refresh_until: u64,
}

impl Tokens {
    /// Those of an answer, none in an answer that is an error.
    fn of(answer: &Value) -> Option<Self> {
        let until = |key: &str| answer[key].as_u64().map_or(0, |seconds| now() + seconds);
        let access = text(answer, "access_token");
        (!access.is_empty()).then(|| Self {
            access: access.into(),
            access_until: until("expires_in"),
            refresh: text(answer, "refresh_token").into(),
            refresh_until: until("refresh_token_expires_in"),
        })
    }
}

fn now() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map_or(0, |time| time.as_secs())
}

fn alive(until: u64, early: u64) -> bool {
    until == 0 || now() + early < until
}

/// Asks the sign-in's server. GitHub says also a failure as `{"error": …}`
/// with 200, which is given back as it is.
fn ask(url: &str, fields: &[(&str, &str)]) -> Result<Value, Fail> {
    let body = [("client_id", CLIENT_ID)]
        .iter()
        .chain(fields)
        .map(|(key, value)| format!("{key}={}", utf8_percent_encode(value, NON_ALPHANUMERIC)))
        .collect::<Vec<_>>()
        .join("&");
    match post(url, None, body) {
        Ok(answer) => login_answer(answer.status, &answer.body),
        Err(_) => Err(Fail::Unreachable(
            "GitHub에 연결하지 못했습니다. 인터넷 연결을 확인하고 조금 뒤에 다시 보내세요.".into(),
        )),
    }
}

fn login_answer(status: u16, body: &[u8]) -> Result<Value, Fail> {
    if status == 429 || status >= 500 {
        return Err(Fail::Unreachable(format!(
            "GitHub 로그인이 잠시 되지 않습니다(HTTP {status}). 조금 뒤에 다시 보내세요."
        )));
    }
    let answer = parsed(body);
    if status != 200 && text(&answer, "error").is_empty() {
        return Err(Fail::No(format!(
            "GitHub 로그인을 하지 못했습니다(HTTP {status})."
        )));
    }
    Ok(answer)
}

fn login_error(error: &str) -> Fail {
    Fail::No(match error {
        "expired_token" => {
            "로그인 코드의 시간이 지났습니다. 다시 보내면 새 코드를 받습니다.".into()
        }
        "access_denied" => {
            "GitHub에서 로그인을 취소했습니다. 다시 보내면 새 코드를 받습니다.".into()
        }
        "device_flow_disabled" => {
            "GitHub App의 기기 로그인이 꺼져 있습니다. 앱을 만든 사람이 설정을 고쳐야 합니다."
                .into()
        }
        "incorrect_client_credentials" => {
            "GitHub App의 Client ID 설정이 맞지 않습니다. 앱을 만든 사람이 고쳐야 합니다.".into()
        }
        "" => "GitHub 로그인에 실패했습니다.".into(),
        other => format!("GitHub 로그인에 실패했습니다({other})."),
    })
}

/// What to do after asking whether the user has signed in.
enum Step {
    In(Tokens),
    /// Ask again after this long.
    Wait(Duration),
    Stop(Fail),
}

fn step(answer: Result<Value, Fail>, interval: Duration) -> Step {
    let answer = match answer {
        Ok(answer) => answer,
        // maybe for a moment only: slower, until the code ends
        Err(Fail::Unreachable(_)) => return Step::Wait(interval + SLOWER),
        Err(fail) => return Step::Stop(fail),
    };
    if let Some(tokens) = Tokens::of(&answer) {
        return Step::In(tokens);
    }
    match text(&answer, "error") {
        "authorization_pending" => Step::Wait(interval),
        "slow_down" => {
            let asked = Duration::from_secs(answer["interval"].as_u64().unwrap_or(0));
            Step::Wait(asked.max(interval + SLOWER))
        }
        error => Step::Stop(login_error(error)),
    }
}

/// The app's sign-in, kept in the system's store of credentials, or for this
/// run only where the store cannot be used.
#[derive(Default)]
pub struct Account {
    tokens: Mutex<Option<Tokens>>,
    /// The store did not take the tokens.
    unsaved: AtomicBool,
    /// Held while the tokens are renewed or changed: renewed twice at once,
    /// one of the two new pairs would not work.
    turn: Mutex<()>,
}

impl Account {
    /// `out`, `in`, or `memory` when signed in for this run only.
    pub fn state(&self) -> &'static str {
        if self.unsaved.load(Ordering::SeqCst) {
            "memory"
        } else if self.tokens.lock().unwrap().is_some() || credential::exists(&SIGN_IN) {
            "in"
        } else {
            "out"
        }
    }

    /// A token to use, renewed when it is about to end; none to sign in for.
    pub fn token(&self) -> Result<Option<String>, Fail> {
        let _turn = self.turn.lock().unwrap();
        let held = self.tokens.lock().unwrap().clone();
        let Some(mut tokens) = held.or_else(stored) else {
            return Ok(None);
        };
        if !alive(tokens.access_until, RENEW_EARLY) {
            let _alone = alone().ok_or_else(|| {
                Fail::No("로그인 정보를 갱신하지 못했습니다. 조금 뒤에 다시 보내세요.".into())
            })?;
            // another process may have renewed them while this one waited
            tokens = stored().unwrap_or(tokens);
            if !alive(tokens.access_until, RENEW_EARLY) {
                let fresh = renew(&tokens)?;
                self.keep(fresh.clone());
                let Some(fresh) = fresh else {
                    return Ok(None);
                };
                tokens = fresh;
            }
        }
        let access = tokens.access.clone();
        *self.tokens.lock().unwrap() = Some(tokens);
        Ok(Some(access))
    }

    /// Signs in by a device code, told by `show`, and waits until the user
    /// has done it in the browser.
    pub fn sign_in(&self, job: &Job, show: impl Fn(DeviceCode)) -> Result<String, Fail> {
        let asked = Instant::now();
        let device = ask(DEVICE, &[])?;
        job.check()?;
        let code = DeviceCode {
            user_code: text(&device, "user_code").into(),
            url: text(&device, "verification_uri").into(),
        };
        let device_code = text(&device, "device_code");
        if device_code.is_empty() || code.user_code.is_empty() || !code.url.starts_with(HOST) {
            return Err(login_error(text(&device, "error")));
        }
        let ends = Duration::from_secs(device["expires_in"].as_u64().unwrap_or(900));
        let mut interval = Duration::from_secs(device["interval"].as_u64().unwrap_or(5));
        show(code);
        loop {
            job.wait(interval)?;
            if asked.elapsed() >= ends {
                return Err(login_error("expired_token"));
            }
            let fields = [("device_code", device_code), ("grant_type", DEVICE_GRANT)];
            let answer = ask(TOKEN, &fields);
            // tokens that come after 취소 are thrown away
            job.check()?;
            match step(answer, interval) {
                Step::In(tokens) => {
                    let access = tokens.access.clone();
                    let _turn = self.turn.lock().unwrap();
                    let _alone = alone();
                    self.keep(Some(tokens));
                    if let Err(cancelled) = job.check() {
                        self.keep(None);
                        return Err(cancelled);
                    }
                    return Ok(access);
                }
                Step::Wait(time) => interval = time,
                Step::Stop(fail) => return Err(fail),
            }
        }
    }

    /// Forgets the sign-in on this computer; false when the store kept it.
    pub fn sign_out(&self) -> bool {
        let _turn = self.turn.lock().unwrap();
        let _alone = alone();
        self.keep(None)
    }

    /// Changes the tokens for new ones, or for none; false when the store
    /// did not do it. New ones it does not take are kept for this run, and
    /// the old ones, which no longer work, go from it.
    fn keep(&self, tokens: Option<Tokens>) -> bool {
        let saved = tokens.as_ref().map(|tokens| {
            let text = serde_json::to_string(tokens).map_err(|_| Unusable);
            text.and_then(|text| credential::save(&SIGN_IN, &text))
                .is_ok()
        });
        *self.tokens.lock().unwrap() = tokens;
        self.unsaved.store(saved == Some(false), Ordering::SeqCst);
        saved == Some(true) || credential::delete(&SIGN_IN).is_ok()
    }
}

/// The tokens in the store; none also when it refuses, to sign in again.
fn stored() -> Option<Tokens> {
    serde_json::from_str(&credential::load(&SIGN_IN).ok()??).ok()
}

/// New tokens for `tokens`; none when GitHub refuses or they have ended. An
/// error when it could not be asked, which leaves the old ones.
fn renew(tokens: &Tokens) -> Result<Option<Tokens>, Fail> {
    if tokens.refresh.is_empty() || !alive(tokens.refresh_until, 0) {
        return Ok(None);
    }
    let fields = [
        ("grant_type", "refresh_token"),
        ("refresh_token", tokens.refresh.as_str()),
    ];
    Ok(Tokens::of(&ask(TOKEN, &fields)?))
}

/// Waits until this is the only process that changes the tokens, until the
/// file is dropped. In the user's temporary folder, which the installed app
/// and the portable one share as they do the store of credentials.
fn alone() -> Option<File> {
    let path = std::env::temp_dir().join("kr.hossam.lecturestudio.desktop.feedback.lock");
    let file = File::options()
        .create(true)
        .truncate(false)
        .write(true)
        .open(path)
        .ok()?;
    file.lock().ok()?;
    Some(file)
}

// ---------- the issue ----------

/// The issue's text: what the user wrote and the one line `about` the app
/// and the system, as the window showed it.
fn issue_text(body: &str, about: &str) -> String {
    format!("{}\n\n---\n\n{about}", body.trim())
        .trim_start()
        .into()
}

pub fn register(token: &str, title: &str, body: &str, about: &str) -> Result<Issue, Fail> {
    let issue = json!({ "title": title.trim(), "body": issue_text(body, about) });
    registered(post(ISSUES_API, Some(token), issue.to_string()))
}

fn registered(answer: Result<Answer, NoAnswer>) -> Result<Issue, Fail> {
    let unknown = || Fail::Maybe("GitHub의 응답을 받지 못해 등록됐는지 알 수 없습니다.".into());
    let answer =
        match answer {
            Ok(answer) => answer,
            Err(NoAnswer::NotSent) => return Err(Fail::No(
                "GitHub에 연결하지 못해 보내지 못했습니다. 인터넷 연결을 확인한 뒤 다시 보내세요."
                    .into(),
            )),
            Err(NoAnswer::Lost) => return Err(unknown()),
        };
    let said = parsed(&answer.body);
    let status = answer.status;
    let reason = match status {
        200..=299 => {
            let url = text(&said, "html_url");
            return match said["number"].as_u64() {
                Some(number) if url.starts_with(HOST) => Ok(Issue {
                    number,
                    url: url.into(),
                }),
                _ => Err(unknown()),
            };
        }
        // it may have failed only after registering
        500.. => return Err(unknown()),
        401 => {
            return Err(Fail::Unauthorized(
                "GitHub이 로그인을 받지 않았습니다. 로그아웃한 뒤 다시 보내세요.".into(),
            ))
        }
        429 => LIMITED,
        403 if answer.limited => LIMITED,
        403 => "이 계정으로는 이슈를 등록할 수 없다고 GitHub이 답했습니다. 앱의 권한이나 저장소·계정의 제한 때문일 수 있습니다",
        404 => "저장소를 찾지 못했거나 이 로그인으로는 이슈를 등록할 수 없습니다. 앱의 권한이나 저장소 설정 때문일 수 있습니다",
        410 => "이 저장소는 지금 이슈를 받지 않습니다",
        422 => "GitHub이 제목이나 내용을 받지 않았습니다",
        _ => "GitHub이 요청을 받지 않았습니다",
    };
    let mut why = format!("{reason}(HTTP {status}).");
    let message: String = text(&said, "message").chars().take(300).collect();
    if !message.is_empty() {
        why += &format!("\nGitHub의 답: {message}");
    }
    Err(Fail::No(why))
}

const LIMITED: &str = "짧은 시간에 요청이 많아 GitHub이 잠시 막았습니다. 조금 뒤에 다시 보내세요";

#[cfg(test)]
#[path = "tests.rs"]
pub mod tests;
