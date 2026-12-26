//! The user's own connection to Google (docs/YOUTUBE.md 「구글 연결」): the
//! client they made in their project, the sign-in in the system's browser with
//! PKCE, and the requests to YouTube with it. The client's secret and the
//! tokens go in the system's store of credentials and in no log, no message
//! and no argument; what the user reads is written here, never taken from
//! Google's own words, which may tell of the project.

use std::borrow::Cow;
use std::io::{Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Condvar, Mutex};
use std::time::{Duration, Instant};

use percent_encoding::{percent_decode_str, utf8_percent_encode, NON_ALPHANUMERIC};
use reqwest::header::HeaderMap;
use reqwest::Method;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use sha2::{Digest, Sha256};

use crate::credential::{self, random_hex, Place, Unusable};

const SIGN_IN: &str = "https://accounts.google.com/o/oauth2/v2/auth";
const TOKEN: &str = "https://oauth2.googleapis.com/token";
const REVOKE: &str = "https://oauth2.googleapis.com/revoke";
const MY_CHANNEL: &str =
    "https://youtube.googleapis.com/youtube/v3/channels?part=snippet&mine=true";
/// The one scope that takes subtitles; it has all the rest the app does too.
const SCOPE: &str = "https://www.googleapis.com/auth/youtube.force-ssl";

const CONNECT_WITHIN: Duration = Duration::from_secs(15);
const ANSWER_WITHIN: Duration = Duration::from_secs(45);
/// How long the user has to sign in in the browser.
const SIGN_IN_WITHIN: Duration = Duration::from_secs(300);
/// A token is renewed from this long before it ends.
const RENEW_EARLY: Duration = Duration::from_secs(300);
/// How often a wait looks whether it was stopped.
const LOOK: Duration = Duration::from_millis(100);

const KEPT: Place = Place {
    service: Cow::Borrowed("kr.hossam.lecturestudio.desktop.youtube"),
    account: "google",
};

/// Why something was not done.
#[derive(Debug, PartialEq)]
pub enum Fail {
    Stopped,
    /// Google out of reach, or not answering for now.
    Unreachable,
    /// The sign-in does not hold any more, and is forgotten.
    SignedOut,
    /// An answer that refuses, with the short word of its error.
    Refused {
        status: u16,
        reason: String,
    },
    /// In words for the user.
    Say(&'static str),
    Words(String),
    /// Nothing is done until the user says to go on, about the upload named so.
    Ask {
        about: String,
        why: String,
    },
}

const NO_STORE: Fail =
    Fail::Say("이 컴퓨터의 자격 증명 저장소를 쓸 수 없어 구글에 연결할 수 없습니다.");

const UNREAD: Fail = Fail::Say("이 컴퓨터의 자격 증명 저장소에서 구글 연결 정보를 읽지 못했습니다. 정보는 지워지지 않았습니다. 다시 시도하고, macOS가 키체인을 쓰게 할지 물으면 「허용」을 누르세요.");

// ---------- stopping ----------

/// Something the user can stop.
#[derive(Default)]
pub struct Job {
    stopped: Mutex<bool>,
    changed: Condvar,
}

impl Job {
    pub fn stop(&self) {
        *self.stopped.lock().unwrap() = true;
        self.changed.notify_all();
    }

    pub fn check(&self) -> Result<(), Fail> {
        self.wait(Duration::ZERO)
    }

    /// Waits for `time`, or until stopped.
    pub fn wait(&self, time: Duration) -> Result<(), Fail> {
        let stopped = self.stopped.lock().unwrap();
        let (stopped, _) = self
            .changed
            .wait_timeout_while(stopped, time, |stopped| !*stopped)
            .unwrap();
        if *stopped {
            Err(Fail::Stopped)
        } else {
            Ok(())
        }
    }
}

// ---------- requests ----------

pub struct Call<'a> {
    pub method: Method,
    pub url: &'a str,
    pub headers: Vec<(&'static str, String)>,
    pub body: Vec<u8>,
    pub within: Duration,
}

impl<'a> Call<'a> {
    pub fn get(url: &'a str) -> Self {
        Self {
            method: Method::GET,
            url,
            headers: Vec::new(),
            body: Vec::new(),
            within: ANSWER_WITHIN,
        }
    }
}

pub struct Answer {
    pub status: u16,
    pub headers: HeaderMap,
    pub body: Vec<u8>,
}

impl Answer {
    /// The JSON of the answer; null, which has no fields, when it is none.
    pub fn json(&self) -> Value {
        serde_json::from_slice(&self.body).unwrap_or_default()
    }

    /// The answer when it is one of success.
    pub fn done(self) -> Result<Self, Fail> {
        match self.status {
            200..=299 => Ok(self),
            429 | 500.. => Err(Fail::Unreachable),
            status => Err(Fail::Refused {
                status,
                reason: reason(&self.json()),
            }),
        }
    }
}

/// The short word of an error, and only what such a word is made of.
fn reason(answer: &Value) -> String {
    let word = |value: &Value| value.as_str().map(str::to_string);
    let error = &answer["error"];
    word(error)
        .or_else(|| word(&error["errors"][0]["reason"]))
        .or_else(|| word(&error["status"]))
        .unwrap_or_default()
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '_')
        .take(60)
        .collect()
}

/// Sends `call`, with `token` when it is for the API. Redirects are not
/// followed, which would take the token to another address, and nothing is
/// sent twice by itself.
fn send(call: Call, token: Option<&str>, job: &Job) -> Result<Answer, Fail> {
    // reqwest is built without one (feedback/github.rs); refused when there is one
    #[allow(deprecated)]
    let _ = rustls::crypto::ring::default_provider().install_default();
    #[cfg(any(test, feature = "test-driver"))]
    let url = &stand_in(call.url);
    #[cfg(not(any(test, feature = "test-driver")))]
    let url = call.url;
    // the errors of reqwest name the address, which may let one upload: never told
    let request = async {
        let mut request = reqwest::Client::builder()
            .user_agent("hossam-lecture-studio")
            .redirect(reqwest::redirect::Policy::none())
            .retry(reqwest::retry::never())
            .connect_timeout(CONNECT_WITHIN)
            .timeout(call.within)
            .build()?
            .request(call.method, url)
            .body(call.body);
        for (name, value) in call.headers {
            request = request.header(name, value);
        }
        if let Some(token) = token {
            request = request.bearer_auth(token);
        }
        let response = request.send().await?;
        Ok(Answer {
            status: response.status().as_u16(),
            headers: response.headers().clone(),
            body: response.bytes().await?.to_vec(),
        })
    };
    let stopped = async {
        while job.check().is_ok() {
            tokio::time::sleep(LOOK).await;
        }
    };
    tauri::async_runtime::block_on(async {
        tokio::select! {
            answer = request => answer.map_err(|_: reqwest::Error| Fail::Unreachable),
            () = stopped => Err(Fail::Stopped),
        }
    })
}

/// Where the tests have `url`: on this computer alone (HV_TEST_GOOGLE names
/// where for the app built for them). None there is an error, not Google.
#[cfg(any(test, feature = "test-driver"))]
fn stand_in(url: &str) -> String {
    #[cfg(test)]
    let base = tests::base();
    #[cfg(not(test))]
    let base = std::env::var("HV_TEST_GOOGLE").unwrap_or("http://127.0.0.1:9".into());
    let path = url
        .strip_prefix("https://oauth2.googleapis.com")
        .or(url.strip_prefix("https://youtube.googleapis.com"))
        .or(url.strip_prefix("https://www.googleapis.com"));
    base + path.expect("not Google")
}

/// `fields` as a form or a query has them.
pub fn fields(fields: &[(&str, &str)]) -> String {
    let encoded = |(key, value): &(&str, &str)| {
        format!("{key}={}", utf8_percent_encode(value, NON_ALPHANUMERIC))
    };
    fields.iter().map(encoded).collect::<Vec<_>>().join("&")
}

fn ask(url: &str, form: &[(&str, &str)], job: &Job) -> Result<Answer, Fail> {
    let form_type = "application/x-www-form-urlencoded";
    send(
        Call {
            method: Method::POST,
            headers: vec![("content-type", form_type.into())],
            body: fields(form).into_bytes(),
            ..Call::get(url)
        },
        None,
        job,
    )
}

// ---------- the client the user made ----------

#[derive(Clone, Serialize, Deserialize, Debug, PartialEq)]
struct Client {
    id: String,
    secret: String,
}

/// The client of the JSON file that Google's console gives.
fn client_of(json: &[u8]) -> Result<Client, Fail> {
    let file: Value = serde_json::from_slice(json).unwrap_or_default();
    let field = |name: &str| file["installed"][name].as_str().unwrap_or_default().trim();
    let (id, secret) = (field("client_id"), field("client_secret"));
    if file["web"].is_object() {
        return Err(Fail::Say(
            "「웹 애플리케이션」 유형의 파일입니다. 애플리케이션 유형을 「데스크톱 앱」으로 골라 다시 만든 뒤 그 파일을 고르세요.",
        ));
    }
    if !id.ends_with(".apps.googleusercontent.com") || secret.is_empty() {
        return Err(Fail::Say(
            "구글에서 받은 클라이언트 파일이 아닙니다. 「JSON 다운로드」로 받은 client_secret_….json 파일을 고르세요.",
        ));
    }
    Ok(Client {
        id: id.into(),
        secret: secret.into(),
    })
}

// ---------- the connection ----------

/// What is kept in the store.
#[derive(Clone, Serialize, Deserialize)]
struct Kept {
    client: Client,
    /// The token that gives new ones; none before the sign-in.
    refresh: Option<String>,
}

fn kept() -> Result<Option<Kept>, Fail> {
    let text = credential::load(&KEPT).map_err(|Unusable| UNREAD)?;
    Ok(text.and_then(|text| serde_json::from_str(&text).ok()))
}

fn keep(kept: &Kept) -> Result<(), Fail> {
    let text = serde_json::to_string(kept).map_err(|_| NO_STORE)?;
    credential::save(&KEPT, &text).map_err(|Unusable| NO_STORE)
}

/// How far the user has come.
#[derive(Clone, Copy, Default, PartialEq, Serialize, Debug)]
#[serde(rename_all = "lowercase")]
pub enum Stage {
    /// No client yet.
    #[default]
    None,
    /// The store does not give what it may have.
    Unread,
    Client,
    Connected,
}

#[derive(Default)]
pub struct Google {
    /// The token of the requests and when it ends, for this run only.
    access: Mutex<Option<(String, Instant)>>,
}

impl Google {
    pub fn stage(&self) -> Stage {
        match kept() {
            Err(_) => Stage::Unread,
            Ok(None) => Stage::None,
            Ok(Some(Kept { refresh: None, .. })) => Stage::Client,
            Ok(Some(_)) => Stage::Connected,
        }
    }

    /// Takes the client of the file with `json` in it, for a sign-in anew.
    pub fn take_client(&self, json: &[u8]) -> Result<(), Fail> {
        let client = client_of(json)?;
        *self.access.lock().unwrap() = None;
        keep(&Kept {
            client,
            refresh: None,
        })
    }

    /// Signs in in the browser, which `browse` opens, and waits until the
    /// user has.
    pub fn sign_in(&self, job: &Job, browse: impl Fn(&str)) -> Result<(), Fail> {
        let Some(Kept { client, .. }) = kept()? else {
            return Err(Fail::SignedOut);
        };
        let no_port = |_| Fail::Say("로그인 답을 받을 자리를 이 컴퓨터에 열지 못했습니다.");
        let listener = TcpListener::bind("127.0.0.1:0").map_err(no_port)?;
        listener.set_nonblocking(true).map_err(no_port)?;
        let port = listener.local_addr().map_err(no_port)?.port();
        let back = format!("http://127.0.0.1:{port}");
        let (verifier, state) = (random_hex(32), random_hex(32));
        let query = fields(&[
            ("client_id", &client.id),
            ("redirect_uri", &back),
            ("response_type", "code"),
            ("scope", SCOPE),
            ("code_challenge", &base64url(&Sha256::digest(&verifier))),
            ("code_challenge_method", "S256"),
            ("state", &state),
            // a token that gives new ones also to a user who allowed it before
            ("access_type", "offline"),
            ("prompt", "consent"),
        ]);
        browse(&format!("{SIGN_IN}?{query}"));
        let code = code_from(&listener, &state, job)?;
        drop(listener);
        let form = [
            ("grant_type", "authorization_code"),
            ("code", &code),
            ("code_verifier", &verifier),
            ("redirect_uri", &back),
            ("client_id", &client.id),
            ("client_secret", &client.secret),
        ];
        let answer = ask(TOKEN, &form, job)?.done().map_err(client_refused)?;
        let answer = answer.json();
        let text = |name: &str| answer[name].as_str().unwrap_or_default();
        let (access, refresh) = (text("access_token"), text("refresh_token"));
        // the user may leave the scope out on Google's page
        if !text("scope").split(' ').any(|scope| scope == SCOPE) {
            let _ = ask(REVOKE, &[("token", access)], job);
            return Err(Fail::Say(
                "유튜브를 관리하는 권한이 허락되지 않았습니다. 다시 연결하면서 구글의 허락 화면에서 유튜브 항목을 켜세요.",
            ));
        }
        if access.is_empty() || refresh.is_empty() {
            return Err(Fail::Say(
                "구글이 로그인을 유지할 정보를 주지 않았습니다. 다시 연결하세요.",
            ));
        }
        let refresh = refresh.to_string();
        if job.check().is_err() {
            let _ = ask(REVOKE, &[("token", &refresh)], &Job::default());
            return Err(Fail::Stopped);
        }
        keep(&Kept {
            client,
            refresh: Some(refresh),
        })?;
        self.hold(&answer);
        Ok(())
    }

    /// Holds the token of `answer`, and gives it.
    fn hold(&self, answer: &Value) -> String {
        let token = answer["access_token"].as_str().unwrap_or_default();
        let lasts = Duration::from_secs(answer["expires_in"].as_u64().unwrap_or(0));
        let ends = Instant::now() + lasts.saturating_sub(RENEW_EARLY);
        *self.access.lock().unwrap() = Some((token.into(), ends));
        token.into()
    }

    /// A token that works, made anew when the one held is about to end.
    fn token(&self, job: &Job) -> Result<String, Fail> {
        if let Some((token, ends)) = &*self.access.lock().unwrap() {
            if Instant::now() < *ends {
                return Ok(token.clone());
            }
        }
        let Some(Kept {
            client,
            refresh: Some(refresh),
        }) = kept()?
        else {
            return Err(Fail::SignedOut);
        };
        let form = [
            ("grant_type", "refresh_token"),
            ("refresh_token", &refresh),
            ("client_id", &client.id),
            ("client_secret", &client.secret),
        ];
        match ask(TOKEN, &form, job)?.done() {
            Ok(answer) => Ok(self.hold(&answer.json())),
            Err(Fail::Refused { reason, .. }) if reason == "invalid_grant" => {
                // the user took it back, or it was not used for long
                keep(&Kept {
                    client,
                    refresh: None,
                })?;
                Err(Fail::SignedOut)
            }
            Err(fail) => Err(client_refused(fail)),
        }
    }

    /// Asks YouTube with the user's sign-in; once more with a new token when
    /// the one held is not taken.
    pub fn api<'a>(&self, call: impl Fn() -> Call<'a>, job: &Job) -> Result<Answer, Fail> {
        let answer = send(call(), Some(&self.token(job)?), job)?;
        if answer.status != 401 {
            return Ok(answer);
        }
        *self.access.lock().unwrap() = None;
        send(call(), Some(&self.token(job)?), job)
    }

    /// The name of the user's channel; none when the account has no channel.
    pub fn channel(&self, job: &Job) -> Result<Option<Channel>, Fail> {
        let answer = self.api(|| Call::get(MY_CHANNEL), job)?.done()?.json();
        let channel = &answer["items"][0];
        let text = |value: &Value| value.as_str().map(str::to_string);
        Ok(text(&channel["id"])
            .zip(text(&channel["snippet"]["title"]))
            .map(|(id, title)| Channel { id, title }))
    }

    /// Takes the sign-in back at Google and forgets it and the client;
    /// whether Google was told, or an error when the store kept them. Not
    /// stopped half way: the sign-in would go on at Google with none to end it.
    pub fn disconnect(&self) -> Result<bool, Fail> {
        *self.access.lock().unwrap() = None;
        let told = match kept().map(|kept| kept.and_then(|kept| kept.refresh)) {
            Ok(None) => true,
            Ok(Some(token)) => {
                let answer =
                    ask(REVOKE, &[("token", &token)], &Job::default()).and_then(Answer::done);
                // one that does not work any more is as good
                matches!(answer, Ok(_) | Err(Fail::Refused { status: 400, .. }))
            }
            // forgotten all the same, as the user wants it gone
            Err(_) => false,
        };
        credential::delete(&KEPT).map_err(|Unusable| {
            Fail::Say("이 컴퓨터의 자격 증명 저장소에서 연결 정보를 지우지 못했습니다.")
        })?;
        Ok(told)
    }
}

#[derive(Clone, Serialize, Deserialize, Debug, PartialEq)]
pub struct Channel {
    pub id: String,
    pub title: String,
}

/// What a refusal of the client itself is to the user.
fn client_refused(fail: Fail) -> Fail {
    match fail {
        Fail::Refused { reason, .. }
            if ["invalid_client", "unauthorized_client", "deleted_client"]
                .contains(&reason.as_str()) =>
        {
            Fail::Say("구글이 이 클라이언트를 받지 않습니다. 구글 콘솔에서 클라이언트를 지웠거나 비밀을 바꾸었을 수 있습니다. 연결을 끊고 새 파일로 다시 설정하세요.")
        }
        fail => fail,
    }
}

fn base64url(bytes: &[u8]) -> String {
    const LETTERS: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    let letters = |chunk: &[u8]| {
        let bits = chunk
            .iter()
            .fold(0u32, |bits, byte| bits << 8 | u32::from(*byte));
        let bits = bits << (8 * (3 - chunk.len()));
        let letter = move |i: usize| LETTERS[(bits >> (18 - 6 * i) & 63) as usize] as char;
        (0..=chunk.len()).map(letter).collect::<String>()
    };
    bytes.chunks(3).map(letters).collect()
}

// ---------- the browser's way back ----------

/// Waits for the browser to come back with the code of the sign-in `state`
/// names. Whatever else comes to the port is turned away.
fn code_from(listener: &TcpListener, state: &str, job: &Job) -> Result<String, Fail> {
    let asked = Instant::now();
    while asked.elapsed() < SIGN_IN_WITHIN {
        let Ok((mut browser, _)) = listener.accept() else {
            job.wait(LOOK)?;
            continue;
        };
        let query = query_of(&mut browser).unwrap_or_default();
        let field = |name: &str| {
            let mut fields = query.split('&').filter_map(|field| field.split_once('='));
            let (_, value) = fields.find(|(key, _)| *key == name)?;
            let value = value.replace('+', " ");
            Some(percent_decode_str(&value).decode_utf8_lossy().into_owned())
        };
        if field("state").as_deref() != Some(state) {
            say(&mut browser, 404, "이 주소는 로그인할 때만 씁니다.");
            continue;
        }
        if let Some(code) = field("code") {
            say(
                &mut browser,
                200,
                "허락을 받았습니다. 이 탭을 닫고 앱으로 돌아가세요.",
            );
            return Ok(code);
        }
        say(
            &mut browser,
            200,
            "연결하지 않았습니다. 이 탭을 닫고 앱으로 돌아가세요.",
        );
        return Err(Fail::Say("구글에서 허락하지 않아 연결하지 않았습니다."));
    }
    Err(Fail::Say(
        "5분 안에 로그인을 마치지 않아 멈췄습니다. 다시 연결하세요.",
    ))
}

/// The query of the address a browser asks for.
fn query_of(browser: &mut TcpStream) -> Option<String> {
    // Windows hands on that the listener does not wait
    browser.set_nonblocking(false).ok()?;
    browser
        .set_read_timeout(Some(Duration::from_secs(2)))
        .ok()?;
    let mut head = Vec::new();
    let mut part = [0; 1024];
    while !head.windows(4).any(|end| end == b"\r\n\r\n") && head.len() < 16 * 1024 {
        match browser.read(&mut part).ok()? {
            0 => return None,
            read => head.extend_from_slice(&part[..read]),
        }
    }
    let line = String::from_utf8_lossy(&head);
    let address = line.strip_prefix("GET /?")?.split(' ').next()?;
    Some(address.into())
}

fn say(browser: &mut TcpStream, status: u16, text: &str) {
    let page = format!("<!doctype html><html lang=\"ko\"><meta charset=\"utf-8\"><title>{}</title><p style=\"font:18px system-ui;margin:48px\">{text}</p></html>", crate::docs::APP);
    // a browser gone already has nothing to be told
    let _ = write!(
        browser,
        "HTTP/1.1 {status} Answer\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n{page}",
        page.len()
    );
}

#[cfg(test)]
#[path = "google_tests.rs"]
pub mod tests;
