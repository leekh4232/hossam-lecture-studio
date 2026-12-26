//! The connection against a stand-in for Google on 127.0.0.1, with the
//! secrets in memory: never the real addresses nor the system's store.

use std::cell::RefCell;
use std::sync::Arc;

use super::*;
use crate::credential::memory;

thread_local! {
    static BASE: RefCell<Option<String>> = const { RefCell::new(None) };
}

/// Where the stand-in of this thread is; a test without one fails here
/// instead of asking Google.
pub(super) fn base() -> String {
    BASE.with_borrow(|base| base.clone()).expect("no stand-in")
}

/// The next requests of this thread go to the stand-in at `listener`.
pub fn goes_to(listener: &TcpListener) {
    BASE.replace(Some(format!("http://{}", listener.local_addr().unwrap())));
}

/// The head and the body of a request.
pub fn request_of(socket: &mut TcpStream) -> (String, Vec<u8>) {
    let mut head = Vec::new();
    let mut byte = [0];
    while !head.ends_with(b"\r\n\r\n") {
        socket.read_exact(&mut byte).unwrap();
        head.push(byte[0]);
    }
    let head = String::from_utf8(head).unwrap();
    let length = head
        .lines()
        .find_map(|line| line.strip_prefix("content-length: "))
        .map_or(0, |length| length.parse().unwrap());
    let mut body = vec![0; length];
    socket.read_exact(&mut body).unwrap();
    (head, body)
}

type Seen = Arc<Mutex<Vec<String>>>;

/// Answers one request after another with `replies`, and keeps the requests.
fn google(replies: Vec<(u16, String)>) -> Seen {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    goes_to(&listener);
    let seen = Seen::default();
    let kept = seen.clone();
    std::thread::spawn(move || {
        for (status, body) in replies {
            let (mut socket, _) = listener.accept().unwrap();
            let (head, sent) = request_of(&mut socket);
            let request = head + &String::from_utf8(sent).unwrap();
            kept.lock().unwrap().push(request);
            write!(
                socket,
                "HTTP/1.1 {status} Reply\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
                body.len()
            )
            .unwrap();
        }
    });
    seen
}

const FILE: &str = r#"{"installed":{"client_id":"1-a.apps.googleusercontent.com","project_id":"p","client_secret":"secret-client"}}"#;

fn tokens(access: &str, scope: &str) -> (u16, String) {
    let body = format!(
        r#"{{"access_token":"{access}","expires_in":3599,"refresh_token":"secret-refresh","scope":"openid {scope}"}}"#
    );
    (200, body)
}

fn refused(status: u16, reason: &str) -> (u16, String) {
    let body = format!(
        r#"{{"error":{{"code":{status},"message":"project 12345","errors":[{{"reason":"{reason}"}}]}}}}"#
    );
    (status, body)
}

fn channel() -> (u16, String) {
    let body = r#"{"items":[{"id":"UC1","snippet":{"title":"나의 채널"}}]}"#;
    (200, body.into())
}

/// Google with the client taken.
fn with_client() -> Google {
    let google = Google::default();
    google.take_client(FILE.as_bytes()).unwrap();
    assert_eq!(google.stage(), Stage::Client);
    google
}

pub fn connected() -> Google {
    let google = with_client();
    let kept = Kept {
        refresh: Some("secret-refresh".into()),
        ..kept().unwrap().unwrap()
    };
    keep(&kept).unwrap();
    google
}

/// The field `name` of the address `url`.
fn asked(url: &str, name: &str) -> String {
    let (_, query) = url.split_once('?').unwrap();
    let mut fields = query.split('&').filter_map(|field| field.split_once('='));
    let (_, value) = fields.find(|(key, _)| *key == name).unwrap();
    percent_decode_str(value).decode_utf8().unwrap().into()
}

/// What a browser gets of `address`, going there for each of `queries`.
fn visit(back: &str, queries: Vec<String>) -> std::thread::JoinHandle<Vec<String>> {
    let address = back.strip_prefix("http://").unwrap().to_string();
    std::thread::spawn(move || {
        let page = |query: String| {
            let mut socket = TcpStream::connect(&address).unwrap();
            write!(socket, "GET {query} HTTP/1.1\r\nHost: {address}\r\n\r\n").unwrap();
            let mut page = String::new();
            socket.read_to_string(&mut page).unwrap();
            page
        };
        queries.into_iter().map(page).collect()
    })
}

#[test]
fn the_file_of_a_desktop_client_only() {
    let google = Google::default();
    for (file, said) in [
        (
            r#"{"web":{"client_id":"1.apps.googleusercontent.com","client_secret":"s"}}"#,
            "데스크톱 앱",
        ),
        (
            r#"{"installed":{"client_id":"1.apps.googleusercontent.com"}}"#,
            "클라이언트 파일이 아닙니다",
        ),
        (
            r#"{"installed":{"client_id":"x","client_secret":"s"}}"#,
            "클라이언트 파일이 아닙니다",
        ),
        ("[]", "클라이언트 파일이 아닙니다"),
    ] {
        let Err(Fail::Say(why)) = google.take_client(file.as_bytes()) else {
            panic!("{file} is taken");
        };
        assert!(why.contains(said), "{why}");
        assert_eq!(google.stage(), Stage::None);
    }
    memory::REFUSES.set(true);
    assert_eq!(google.take_client(FILE.as_bytes()), Err(NO_STORE));
    memory::REFUSES.set(false);
}

#[test]
fn signs_in_with_its_own_state_and_challenge() {
    let seen = google(vec![tokens("secret-access", SCOPE), channel()]);
    let google = with_client();
    let address = RefCell::new(String::new());
    let browser = RefCell::new(None);
    let signed_in = google.sign_in(&Job::default(), |url| {
        address.replace(url.into());
        let state = asked(url, "state");
        browser.replace(Some(visit(
            &asked(url, "redirect_uri"),
            vec![
                "/favicon.ico".into(),
                "/?state=another&code=stolen".into(),
                format!("/?state={state}&code=4%2Fcode&scope=x"),
            ],
        )));
    });
    assert_eq!(signed_in, Ok(()));
    let pages = browser.take().unwrap().join().unwrap();
    assert!(pages[0].contains(" 404 ") && pages[1].contains(" 404 "));
    assert!(pages[2].contains(" 200 ") && pages[2].contains("앱으로 돌아가세요"));

    let url = address.take();
    assert!(url.starts_with("https://accounts.google.com/o/oauth2/v2/auth?"));
    assert!(!url.contains("secret"));
    assert_eq!(asked(&url, "scope"), SCOPE);
    assert_eq!(asked(&url, "code_challenge_method"), "S256");
    assert!(asked(&url, "redirect_uri").starts_with("http://127.0.0.1:"));

    let channel = google.channel(&Job::default()).unwrap().unwrap();
    assert_eq!(channel.title, "나의 채널");
    let seen = seen.lock().unwrap();
    assert!(seen[0].starts_with("POST /token "));
    let form = format!("x?{}", seen[0].split_once("\r\n\r\n").unwrap().1);
    assert_eq!(asked(&form, "code"), "4/code");
    let verifier = asked(&form, "code_verifier");
    let challenge = base64url(&Sha256::digest(&verifier));
    assert_eq!(asked(&url, "code_challenge"), challenge);
    assert!(seen[1].contains("authorization: Bearer secret-access\r\n"));
    // the token of the requests is for this run only
    let kept = credential::load(&KEPT).unwrap().unwrap();
    assert!(kept.contains("secret-refresh") && !kept.contains("secret-access"));
    assert_eq!(google.stage(), Stage::Connected);
}

#[test]
fn a_sign_in_not_allowed() {
    let go = |google: &Google, answer: &'static str| {
        google.sign_in(&Job::default(), |url| {
            let state = asked(url, "state");
            let page = format!("/?state={state}&{answer}");
            visit(&asked(url, "redirect_uri"), vec![page]);
        })
    };
    google(Vec::new());
    let client = with_client();
    assert!(matches!(
        go(&client, "error=access_denied"),
        Err(Fail::Say(_))
    ));

    // the scope left out: what was given is taken back
    let seen = google(vec![tokens("secret-access", "other"), (200, "{}".into())]);
    let Err(Fail::Say(why)) = go(&client, "code=c") else {
        panic!("connected without the scope");
    };
    assert!(why.contains("허락되지 않았습니다"));
    assert!(seen.lock().unwrap()[1].starts_with("POST /revoke "));

    google(vec![(401, r#"{"error":"invalid_client"}"#.into())]);
    let Err(Fail::Say(why)) = go(&client, "code=c") else {
        panic!("connected with a client not taken");
    };
    assert!(why.contains("클라이언트를 받지 않습니다"));
    assert_eq!(client.stage(), Stage::Client);

    let job = Arc::new(Job::default());
    job.stop();
    assert_eq!(client.sign_in(&job, |_| {}), Err(Fail::Stopped));
}

#[test]
fn a_new_token_when_the_one_held_is_not_taken() {
    let renewed = |access: &str| {
        (
            200,
            format!(r#"{{"access_token":"{access}","expires_in":3599}}"#),
        )
    };
    let seen = google(vec![
        renewed("secret-one"),
        refused(401, "authError"),
        renewed("secret-two"),
        channel(),
        channel(),
    ]);
    let google = connected();
    let job = Job::default();
    assert!(google.channel(&job).unwrap().is_some());
    assert!(google.channel(&job).unwrap().is_some());
    let seen = seen.lock().unwrap();
    assert!(seen[0].contains("grant_type=refresh%5Ftoken"));
    assert!(seen[4].contains("Bearer secret-two\r\n"));
}

#[test]
fn a_sign_in_that_ended_or_a_google_out_of_reach() {
    let google_ = connected();
    let job = Job::default();
    google(vec![(503, String::new())]);
    assert_eq!(google_.channel(&job), Err(Fail::Unreachable));
    assert_eq!(google_.stage(), Stage::Connected);

    google(vec![(400, r#"{"error":"invalid_grant"}"#.into())]);
    assert_eq!(google_.channel(&job), Err(Fail::SignedOut));
    // the client stays, to sign in again with
    assert_eq!(google_.stage(), Stage::Client);
}

#[test]
fn why_youtube_refuses_without_its_own_words() {
    let token = (200, r#"{"access_token":"a","expires_in":3599}"#.to_string());
    google(vec![token, refused(403, "accessNotConfigured")]);
    let reason = "accessNotConfigured".into();
    let told = connected().channel(&Job::default());
    assert_eq!(
        told,
        Err(Fail::Refused {
            status: 403,
            reason
        })
    );
}

#[test]
fn disconnects_here_also_when_google_does_not_answer() {
    for (answer, told) in [
        ((200, "{}".to_string()), true),
        ((400, r#"{"error":"invalid_token"}"#.into()), true),
        ((503, String::new()), false),
    ] {
        let seen = google(vec![answer]);
        let google = connected();
        assert_eq!(google.disconnect(&Job::default()), Ok(told));
        assert_eq!(google.stage(), Stage::None);
        assert_eq!(credential::load(&KEPT), Ok(None));
        let seen = seen.lock().unwrap();
        assert!(
            seen[0].starts_with("POST /revoke ") && seen[0].ends_with("token=secret%2Drefresh")
        );
    }
}

#[test]
fn base64url_as_the_standard() {
    let said = ["", "Zg", "Zm8", "Zm9v", "Zm9vYg"];
    for (bytes, said) in ["", "f", "fo", "foo", "foob"].iter().zip(said) {
        assert_eq!(base64url(bytes.as_bytes()), said);
    }
    assert_eq!(base64url(&[0xfb, 0xff]), "-_8");
}

#[test]
fn a_store_that_does_not_give_is_not_an_empty_one() {
    google(Vec::new());
    let google = connected();
    memory::UNREAD.set(true);
    assert_eq!(google.stage(), Stage::Unread);
    // nothing is asked of Google, and the sign-in is not taken for one that ended
    assert_eq!(google.channel(&Job::default()), Err(UNREAD));
    assert_eq!(google.sign_in(&Job::default(), |_| {}), Err(UNREAD));
    memory::UNREAD.set(false);
    assert_eq!(google.stage(), Stage::Connected);

    // the user may still have it forgotten, told that Google was not asked
    memory::UNREAD.set(true);
    assert_eq!(google.disconnect(&Job::default()), Ok(false));
    memory::UNREAD.set(false);
    assert_eq!(google.stage(), Stage::None);
}
