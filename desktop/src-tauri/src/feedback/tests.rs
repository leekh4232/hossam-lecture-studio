//! The feedback spec's tables against a stand-in for GitHub on 127.0.0.1,
//! with the tokens in memory: never the real addresses nor the system's store.

use std::cell::RefCell;
use std::io::{Read, Write};
use std::net::TcpListener;
use std::path::PathBuf;
use std::sync::atomic::AtomicUsize;
use std::sync::Arc;

use super::super::{Draft, Feedback, Phase};
use super::*;
use crate::credential::memory;

thread_local! {
    static BASE: RefCell<Option<String>> = const { RefCell::new(None) };
}

/// Where the stand-in of this thread has `url`; a test without one fails
/// here instead of asking GitHub.
pub(super) fn address(url: &str) -> String {
    let base = BASE.with_borrow(|base| base.clone()).expect("no stand-in");
    let path = url
        .strip_prefix("https://api.github.com")
        .or(url.strip_prefix("https://github.com"))
        .expect("not GitHub");
    base + path
}

struct Reply {
    status: u16,
    headers: &'static str,
    /// None closes the connection without an answer.
    body: Option<String>,
    /// Done with the request here and the answer not sent yet.
    before: Option<Box<dyn FnOnce() + Send>>,
}

fn reply(status: u16, body: &str) -> Reply {
    Reply {
        status,
        headers: "",
        body: Some(body.into()),
        before: None,
    }
}

fn with(headers: &'static str, reply: Reply) -> Reply {
    Reply { headers, ..reply }
}

fn silent() -> Reply {
    Reply {
        body: None,
        ..reply(0, "")
    }
}

type Seen = Arc<Mutex<Vec<String>>>;

/// Answers one request after another with `replies`, and keeps the requests.
fn github(replies: Vec<Reply>) -> Seen {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    BASE.replace(Some(format!("http://{}", listener.local_addr().unwrap())));
    let seen = Seen::default();
    let kept = seen.clone();
    std::thread::spawn(move || {
        for reply in replies {
            let (mut socket, _) = listener.accept().unwrap();
            let mut request = Vec::new();
            let mut byte = [0];
            while !request.ends_with(b"\r\n\r\n") {
                socket.read_exact(&mut byte).unwrap();
                request.push(byte[0]);
            }
            let head = String::from_utf8(request).unwrap().to_lowercase();
            let length = head
                .lines()
                .find_map(|line| line.strip_prefix("content-length: "))
                .map_or(0, |length| length.parse().unwrap());
            let mut body = vec![0; length];
            socket.read_exact(&mut body).unwrap();
            kept.lock()
                .unwrap()
                .push(head + &String::from_utf8(body).unwrap());
            if let Some(before) = reply.before {
                before();
            }
            if let Some(body) = reply.body {
                write!(
                    socket,
                    "HTTP/1.1 {} Reply\r\nContent-Length: {}\r\nConnection: close\r\n{}\r\n{body}",
                    reply.status,
                    body.len(),
                    reply.headers
                )
                .unwrap();
            }
        }
    });
    seen
}

const DEVICE_OK: &str = r#"{"device_code":"secret-device","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","expires_in":900,"interval":0}"#;
const TOKENS_OK: &str = r#"{"access_token":"secretnew","expires_in":28800,"refresh_token":"secretnewrefresh","refresh_token_expires_in":15897600}"#;
const PENDING: &str = r#"{"error":"authorization_pending"}"#;
const CREATED: &str =
    r#"{"number":7,"html_url":"https://github.com/leekh4232/hossam-lecture-studio/issues/7"}"#;

fn sign_in_replies() -> Vec<Reply> {
    vec![reply(200, DEVICE_OK), reply(200, TOKENS_OK)]
}

/// Signed in already, with a token that works until `until`.
fn signed_in(until: u64) {
    let tokens = Tokens {
        access: "secretold".into(),
        access_until: until,
        refresh: "secretoldrefresh".into(),
        refresh_until: 0,
    };
    assert!(credential::save(&SIGN_IN, &serde_json::to_string(&tokens).unwrap()).is_ok());
}

fn folder() -> PathBuf {
    static MADE: AtomicUsize = AtomicUsize::new(0);
    let made = MADE.fetch_add(1, Ordering::SeqCst);
    let folder = std::env::temp_dir().join(format!("hv-feedback-{}-{made}", std::process::id()));
    let _ = std::fs::remove_dir_all(&folder);
    folder
}

/// The app with a text written.
fn written() -> Arc<Feedback> {
    let feedback = Arc::new(Feedback::new(folder(), "1.2.3", |_| {}));
    feedback.written(" 제목 ".into(), "내용\n".into());
    feedback.settle();
    feedback
}

fn send(feedback: &Feedback) {
    feedback.work(&feedback.begin(true).expect("a sending"));
}

fn kept(feedback: &Feedback) -> Option<Draft> {
    let bytes = std::fs::read(&feedback.file).ok()?;
    Some(serde_json::from_slice(&bytes).unwrap())
}

/// What the page is told; it never has a token nor the device code.
fn told(feedback: &Feedback) -> String {
    let inner = feedback.inner.lock().unwrap();
    assert!(inner.now.phase == Phase::Idle && inner.job.is_none());
    let told = serde_json::to_string(&inner.now).unwrap();
    assert!(!told.contains("secret"), "{told}");
    told
}

#[test]
fn answers_while_waiting_for_the_sign_in() {
    let five = Duration::from_secs(5);
    let after = |body: &str| step(login_answer(200, body.as_bytes()), five);
    let waits = |step: Step, seconds: u64| {
        assert!(matches!(step, Step::Wait(time) if time == Duration::from_secs(seconds)));
    };
    waits(after(PENDING), 5);
    waits(after(r#"{"error":"slow_down"}"#), 10);
    waits(after(r#"{"error":"slow_down","interval":30}"#), 30);
    waits(step(login_answer(429, b""), five), 10);
    waits(step(login_answer(503, b""), five), 10);
    waits(step(Err(Fail::Unreachable(String::new())), five), 10);
    assert!(matches!(after(TOKENS_OK), Step::In(_)));
    for (error, said) in [
        ("expired_token", "새 코드"),
        ("access_denied", "취소했습니다"),
        ("device_flow_disabled", "기기 로그인이 꺼져"),
        ("incorrect_client_credentials", "Client ID"),
        ("something_else", "something_else"),
    ] {
        let Step::Stop(Fail::No(why)) = after(&format!(r#"{{"error":"{error}"}}"#)) else {
            panic!("{error} does not stop");
        };
        assert!(why.contains(said), "{why}");
    }
}

#[test]
fn no_code_to_sign_in_with() {
    for (status, body, said) in [
        (
            200,
            r#"{"error":"device_flow_disabled"}"#,
            "기기 로그인이 꺼져",
        ),
        (503, "", "조금 뒤에"),
        (429, "", "조금 뒤에"),
        (404, "", "404"),
        (
            200,
            r#"{"device_code":"secret","user_code":"A","verification_uri":"https://example.com/"}"#,
            "실패했습니다",
        ),
    ] {
        let seen = github(vec![reply(status, body)]);
        let feedback = written();
        send(&feedback);
        assert!(told(&feedback).contains(said), "{status}");
        assert!(told(&feedback).contains("쓴 글은 그대로 있습니다."));
        assert_eq!(seen.lock().unwrap().len(), 1);
        assert!(kept(&feedback).is_some_and(|draft| !draft.uncertain));
    }
}

#[test]
fn a_code_that_ended() {
    let ended = DEVICE_OK.replace("900", "0");
    let seen = github(vec![reply(200, &ended)]);
    let feedback = written();
    send(&feedback);
    assert!(told(&feedback).contains("시간이 지났습니다"));
    assert_eq!(seen.lock().unwrap().len(), 1);
}

#[test]
fn signs_in_and_registers() {
    let mut replies = vec![reply(200, DEVICE_OK), reply(200, PENDING)];
    replies.extend([reply(200, TOKENS_OK), reply(201, CREATED)]);
    let seen = github(replies);
    let feedback = written();
    assert_eq!(feedback.account.state(), "out");
    send(&feedback);
    assert!(told(&feedback).contains("이슈 #7 보기"));
    assert_eq!(feedback.account.state(), "in");
    assert!(credential::load(&SIGN_IN)
        .unwrap()
        .unwrap()
        .contains("secretnewrefresh"));
    assert!(kept(&feedback).is_none());
    let seen = seen.lock().unwrap();
    assert_eq!(seen.len(), 4);
    assert!(seen[0].starts_with("post /login/device/code "));
    assert!(seen[0].contains("accept: application/json"));
    assert!(!seen[0].contains("authorization"));
    assert!(seen[1].starts_with("post /login/oauth/access_token "));
    assert!(seen[3].starts_with("post /repos/leekh4232/hossam-lecture-studio/issues "));
    assert!(seen[3].contains("authorization: bearer secretnew\r\n"));
    let sent = parsed(seen[3].split_once("\r\n\r\n").unwrap().1.as_bytes());
    let about = format!("Hossam Lecture Studio 1.2.3 · {}", super::super::system());
    assert_eq!(feedback.about, about);
    assert_eq!(
        sent,
        json!({ "title": "제목", "body": format!("내용\n\n---\n\n{about}") })
    );
}

#[test]
fn renews_the_tokens() {
    signed_in(1);
    let seen = github(vec![reply(200, TOKENS_OK), reply(201, CREATED)]);
    let feedback = written();
    send(&feedback);
    assert!(told(&feedback).contains("보냈습니다."));
    let stored = credential::load(&SIGN_IN).unwrap().unwrap();
    assert!(stored.contains("secretnewrefresh") && !stored.contains("secretold"));
    let seen = seen.lock().unwrap();
    assert!(
        seen[0].contains("grant_type=refresh%5ftoken&refresh_token=secretoldrefresh")
            || seen[0].contains("grant_type=refresh%5Ftoken&refresh_token=secretoldrefresh")
    );
    assert!(!seen[0].contains("client_secret"));
    assert!(seen[1].contains("bearer secretnew\r\n"));
}

#[test]
fn renewing_refused_signs_in_again() {
    signed_in(1);
    let mut replies = vec![reply(200, r#"{"error":"bad_refresh_token"}"#)];
    replies.extend(sign_in_replies());
    replies.push(reply(201, CREATED));
    let seen = github(replies);
    let feedback = written();
    send(&feedback);
    assert!(told(&feedback).contains("보냈습니다."));
    assert_eq!(seen.lock().unwrap().len(), 4);
}

#[test]
fn renewing_out_of_reach_keeps_the_tokens() {
    for unanswered in [reply(500, ""), silent()] {
        signed_in(1);
        let seen = github(vec![unanswered]);
        let feedback = written();
        send(&feedback);
        assert!(told(&feedback).contains("쓴 글은 그대로 있습니다."));
        assert!(credential::load(&SIGN_IN)
            .unwrap()
            .unwrap()
            .contains("secretoldrefresh"));
        assert_eq!(seen.lock().unwrap().len(), 1);
    }
}

#[test]
fn unauthorized_signs_in_again_once() {
    for (last, said) in [
        (reply(201, CREATED), "보냈습니다."),
        (reply(401, "{}"), "로그인을 받지"),
    ] {
        signed_in(0);
        let mut replies = vec![reply(401, "{}")];
        replies.extend(sign_in_replies());
        replies.push(last);
        let seen = github(replies);
        let feedback = written();
        send(&feedback);
        assert!(told(&feedback).contains(said));
        assert_eq!(seen.lock().unwrap().len(), 4);
        assert!(!kept(&feedback).is_some_and(|draft| draft.uncertain));
    }
}

#[test]
fn surely_not_registered() {
    let message = r#"{"message":"because"}"#;
    let elsewhere = "Location: /elsewhere\r\n";
    for (answer, said) in [
        (reply(403, message), "제한 때문일 수"),
        (reply(404, message), "저장소를 찾지 못했거나"),
        (reply(410, message), "이슈를 받지 않습니다"),
        (reply(422, message), "제목이나 내용을"),
        (reply(429, message), "요청이 많아"),
        (
            with("Retry-After: 60\r\n", reply(403, message)),
            "요청이 많아",
        ),
        (
            with("X-RateLimit-Remaining: 0\r\n", reply(403, message)),
            "요청이 많아",
        ),
        (with(elsewhere, reply(302, message)), "HTTP 302"),
        (with(elsewhere, reply(307, message)), "HTTP 307"),
    ] {
        signed_in(0);
        // one more than is to be asked for
        let seen = github(vec![answer, reply(201, CREATED)]);
        let feedback = written();
        send(&feedback);
        let told = told(&feedback);
        assert!(told.contains(said) && told.contains("because"), "{told}");
        assert!(told.contains("쓴 글은 그대로 있습니다."));
        assert_eq!(seen.lock().unwrap().len(), 1);
        let kept = kept(&feedback).unwrap();
        assert!(!kept.uncertain && kept.title == " 제목 " && kept.body == "내용\n");
    }
}

#[test]
fn not_connected() {
    signed_in(0);
    let closed = TcpListener::bind("127.0.0.1:0").unwrap();
    BASE.replace(Some(format!("http://{}", closed.local_addr().unwrap())));
    drop(closed);
    let feedback = written();
    send(&feedback);
    assert!(told(&feedback).contains("연결하지 못해 보내지 못했습니다"));
    assert!(!kept(&feedback).unwrap().uncertain);
}

#[test]
fn maybe_registered_stays_so() {
    for answer in [reply(500, ""), reply(502, ""), silent(), reply(201, "{}")] {
        signed_in(0);
        // kept before the answer, should the app end now
        let feedback = written();
        let before = feedback.clone();
        let answer = Reply {
            before: Some(Box::new(move || {
                assert!(kept(&before).unwrap().uncertain);
            })),
            ..answer
        };
        let seen = github(vec![answer, reply(422, "{}"), reply(201, CREATED)]);
        send(&feedback);
        assert!(told(&feedback).contains("이미 등록됐을 수 있습니다"));
        assert_eq!(seen.lock().unwrap().len(), 1);

        // the next run knows, and does not send it by itself
        let root = feedback.file.parent().unwrap().to_path_buf();
        let next = Feedback::new(root, "1.2.3", |_| {});
        assert!(told(&next).contains("이미 등록됐을 수 있습니다"));
        assert!(next.begin(false).is_none());
        // a failure after it does not make it sure
        send(&next);
        assert!(told(&next).contains("제목이나 내용을"));
        assert!(kept(&next).unwrap().uncertain && next.begin(false).is_none());
        send(&next);
        assert!(told(&next).contains("보냈습니다.") && kept(&next).is_none());
        assert_eq!(seen.lock().unwrap().len(), 3);
    }
}

#[test]
fn cancelled_while_signing_in() {
    let feedback = written();
    let job = feedback.begin(false).unwrap();
    let cancelling = feedback.clone();
    let late = Reply {
        before: Some(Box::new(move || {
            assert!(cancelling.change(|inner| inner.stop(Default::default())));
        })),
        ..reply(200, TOKENS_OK)
    };
    let seen = github(vec![reply(200, DEVICE_OK), late, reply(201, CREATED)]);
    feedback.work(&job);
    told(&feedback);
    assert_eq!(seen.lock().unwrap().len(), 2);
    assert!(credential::load(&SIGN_IN) == Ok(None) && feedback.account.state() == "out");
    assert!(kept(&feedback).is_some_and(|draft| !draft.uncertain));
}

#[test]
fn not_cancelled_once_posting() {
    signed_in(0);
    let feedback = written();
    let cancelling = feedback.clone();
    let created = Reply {
        before: Some(Box::new(move || {
            assert!(!cancelling.change(|inner| inner.stop(Default::default())));
            // nor written over meanwhile
            cancelling.written("다른 글".into(), String::new());
            assert_eq!(kept(&cancelling).unwrap().title, " 제목 ");
        })),
        ..reply(201, CREATED)
    };
    github(vec![created]);
    send(&feedback);
    assert!(told(&feedback).contains("보냈습니다."));
}

#[test]
fn cancel_or_post_never_both() {
    let job = Job::default();
    assert!(job.cancel());
    assert!(matches!(job.start_post(), Err(Fail::Cancelled)));
    assert!(matches!(job.wait(ANSWER_WITHIN), Err(Fail::Cancelled)));
    let job = Job::default();
    assert!(job.start_post().is_ok() && !job.cancel());
    job.back_to_sign_in();
    assert!(job.cancel());
}

#[test]
fn without_the_store() {
    memory::REFUSES.set(true);
    let mut replies = sign_in_replies();
    replies.extend([reply(201, CREATED), reply(201, CREATED)]);
    let seen = github(replies);
    let feedback = written();
    send(&feedback);
    assert_eq!(feedback.account.state(), "memory");
    // signed in still, for this run
    feedback.written("또".into(), String::new());
    send(&feedback);
    assert!(told(&feedback).contains("보냈습니다."));
    assert_eq!(seen.lock().unwrap().len(), 4);
    assert!(feedback.account.sign_out());
    assert_eq!(feedback.account.state(), "out");
}

#[test]
fn one_process_renews_at_a_time() {
    let held = alone().unwrap();
    let path = std::env::temp_dir().join("kr.hossam.lecturestudio.desktop.feedback.lock");
    let other = File::options().write(true).open(path).unwrap();
    assert!(other.try_lock().is_err());
    drop(held);
}

#[test]
fn the_last_letters_are_kept_as_the_window_closes() {
    let feedback = written();
    // one keeping follows for all that is written until then
    assert!(feedback.written("제목".into(), "내용을 ".into()));
    assert!(!feedback.written("제목".into(), "내용을 더".into()));
    assert_eq!(kept(&feedback).unwrap().body, "내용\n");
    feedback.settle();
    assert_eq!(kept(&feedback).unwrap().body, "내용을 더");
    // emptied, nothing is left; what is being sent stays as it is
    assert!(feedback.written(String::new(), String::new()));
    feedback.settle();
    assert!(kept(&feedback).is_none());
    feedback.written("제목".into(), String::new());
    feedback.begin(false).unwrap();
    assert!(!feedback.written("다른 제목".into(), String::new()));
    assert_eq!(feedback.inner.lock().unwrap().draft.title, "제목");
}
