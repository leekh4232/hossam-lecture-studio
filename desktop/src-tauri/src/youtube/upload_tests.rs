//! Uploads against a stand-in for YouTube on 127.0.0.1, which keeps what it
//! is sent and fails when it is told to.

use std::cell::RefCell;
use std::net::TcpListener;
use std::sync::{Arc, Mutex};

use super::super::google::tests::{connected, goes_to, request_of};
use super::super::{Note, Phase, Youtube};
use super::*;
use crate::credential::memory;
use crate::lesson::finish::tests::{approve_again, approved_lecture};

/// What the stand-in does with a request in place of what it would.
#[derive(Clone, Copy)]
enum Fault {
    /// Answers so, and does nothing.
    Says(u16, &'static str),
    /// Does it, and closes without an answer.
    Silent,
    /// Takes only so much of the part.
    Takes(usize),
}

#[derive(Default)]
struct YouTube {
    channel: &'static str,
    /// The video coming, and those there with their status.
    coming: Vec<u8>,
    videos: Vec<(Vec<u8>, Value)>,
    /// What the first request of a video said.
    about: Value,
    covers: Vec<Vec<u8>>,
    subtitles: Vec<String>,
    /// The next request that has the text in its first line fails so.
    faults: Vec<(&'static str, Fault)>,
    /// A video becomes this in place of what it is told.
    becomes: Option<&'static str>,
    ended: bool,
    asked: Vec<String>,
}

impl YouTube {
    fn answer(&mut self, head: &str, body: &[u8]) -> (u16, String, String) {
        let line = head.lines().next().unwrap().to_string();
        self.asked.push(line.clone());
        let header = |name: &str| {
            let mut lines = head.lines();
            lines.find_map(|line| Some(line.strip_prefix(name)?.to_string()))
        };
        let ok = |body: Value| (200, String::new(), body.to_string());
        let video =
            |i: usize, status: &Value| json!({ "id": format!("video{i}"), "status": status });
        if line.contains("/token") {
            return ok(json!({ "access_token": "a", "expires_in": 3599 }));
        }
        assert_eq!(header("authorization: ").as_deref(), Some("Bearer a"));
        if line.contains("/channels") {
            let snippet = json!({ "title": "나의 채널" });
            return ok(json!({ "items": [{ "id": self.channel, "snippet": snippet }] }));
        }
        if line.starts_with("POST /upload/youtube/v3/videos") {
            self.about = serde_json::from_slice(body).unwrap();
            (self.coming, self.ended) = (Vec::new(), false);
            let at = "Location: https://youtube.googleapis.com/upload/youtube/v3/videos?upload_id=secret\r\n";
            return (200, at.into(), String::new());
        }
        if line.starts_with("PUT /upload/") {
            if self.ended {
                return (404, String::new(), String::new());
            }
            let range = header("content-range: bytes ").unwrap();
            let (part, size) = range.split_once('/').unwrap();
            if let Some((from, _)) = part.split_once('-') {
                assert_eq!(from.parse::<usize>().unwrap(), self.coming.len());
                self.coming.extend_from_slice(body);
            }
            if self.coming.len() < size.parse().unwrap() {
                let has = match self.coming.len() {
                    0 => String::new(),
                    has => format!("Range: bytes=0-{}\r\n", has - 1),
                };
                return (308, has, String::new());
            }
            let mut status = self.about["status"].clone();
            if let Some(becomes) = self.becomes {
                status["privacyStatus"] = becomes.into();
            }
            status["uploadStatus"] = "uploaded".into();
            status["embeddable"] = true.into();
            if self
                .videos
                .last()
                .is_none_or(|(there, _)| *there != self.coming)
            {
                self.videos.push((self.coming.clone(), status));
            }
            let (i, (_, status)) = self.videos.iter().enumerate().next_back().unwrap();
            return (201, String::new(), video(i, status).to_string());
        }
        if line.starts_with("GET /youtube/v3/videos") {
            let there = self.videos.iter().enumerate().filter(|(i, (bytes, _))| {
                line.contains(&format!("id=video{i} ")) && !bytes.is_empty()
            });
            let there: Vec<_> = there.map(|(i, (_, status))| video(i, status)).collect();
            return ok(json!({ "items": there }));
        }
        if line.starts_with("PUT /youtube/v3/videos") {
            let told: Value = serde_json::from_slice(body).unwrap();
            let i: usize = told["id"].as_str().unwrap()[5..].parse().unwrap();
            let status = &mut self.videos[i].1;
            // what is left out goes back to what it is by default
            status["embeddable"] = (told["status"]["embeddable"] == true).into();
            let privacy = &told["status"]["privacyStatus"];
            status["privacyStatus"] = match self.becomes {
                Some(becomes) if privacy != "private" => becomes.into(),
                _ => privacy.clone(),
            };
            return ok(json!({}));
        }
        if line.contains("/thumbnails/set?uploadType=media&videoId=video") {
            self.covers.push(body.into());
            return ok(json!({}));
        }
        if line.contains("/captions?uploadType=multipart") {
            self.subtitles.push(String::from_utf8(body.into()).unwrap());
            return ok(json!({}));
        }
        panic!("{line}");
    }
}

/// One test's lecture, YouTube and window.
struct Desk {
    top: PathBuf,
    root: PathBuf,
    path: PathBuf,
    google: Google,
    youtube: Arc<Mutex<YouTube>>,
    /// Done as the video is about to go on, with how much of it is there.
    going: RefCell<Box<dyn FnMut(f64)>>,
    job: Job,
}

const VIDEO: usize = 1000;

fn desk(name: &str) -> Desk {
    let video: Vec<u8> = (0..VIDEO).map(|i| (i * 7 % 251) as u8).collect();
    let (top, root, path) = approved_lecture(&format!("up-{name}"), &video);
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    goes_to(&listener);
    let youtube = Arc::new(Mutex::new(YouTube {
        channel: "UC1",
        ..Default::default()
    }));
    let kept = youtube.clone();
    std::thread::spawn(move || {
        for socket in listener.incoming() {
            let mut socket = socket.unwrap();
            let (head, mut body) = request_of(&mut socket);
            let mut youtube = kept.lock().unwrap();
            let line = head.lines().next().unwrap();
            let fault = youtube.faults.iter().position(|(of, _)| line.contains(of));
            let fault = fault.map(|i| youtube.faults.remove(i).1);
            if let Some(Fault::Takes(some)) = fault {
                body.truncate(some);
            }
            let (status, headers, said) = match fault {
                Some(Fault::Says(status, reason)) => {
                    let error = json!({ "error": { "errors": [{ "reason": reason }] } });
                    (status, String::new(), error.to_string())
                }
                _ => youtube.answer(&head, &body),
            };
            if !matches!(fault, Some(Fault::Silent)) {
                let length = said.len();
                let _ = write!(socket, "HTTP/1.1 {status} Reply\r\n{headers}Content-Length: {length}\r\nConnection: close\r\n\r\n{said}");
            }
        }
    });
    Desk {
        top,
        root,
        path,
        google: connected(),
        youtube,
        going: RefCell::new(Box::new(|_| {})),
        job: Job::default(),
    }
}

impl Drop for Desk {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.top);
    }
}

impl Desk {
    fn wish(&self, privacy: Privacy) -> Wish {
        let files =
            finish::approved(&self.root, &self.path).map_or(String::new(), |(_, files)| files);
        Wish {
            files,
            channel: self.youtube.lock().unwrap().channel.into(),
            privacy,
            anew: Vec::new(),
            without: false,
        }
    }

    fn go(&self, wish: &Wish) -> Result<Outcome, Fail> {
        let tell = |step: Step| {
            if let Some(part) = step.part {
                self.going.borrow_mut()(part);
            }
        };
        let upload = Upload {
            google: &self.google,
            root: &self.root,
            path: &self.path,
            job: &self.job,
            tell: &tell,
        };
        upload.go(wish)
    }

    fn on(&self, going: impl FnMut(f64) + 'static) {
        *self.going.borrow_mut() = Box::new(going);
    }

    fn fails(&self, faults: Vec<(&'static str, Fault)>) {
        self.youtube.lock().unwrap().faults = faults;
    }

    fn privacy(&self, video: usize) -> String {
        let youtube = self.youtube.lock().unwrap();
        youtube.videos[video].1["privacyStatus"]
            .as_str()
            .unwrap()
            .into()
    }

    fn videos(&self) -> usize {
        self.youtube.lock().unwrap().videos.len()
    }

    fn record(&self) -> Record {
        record(&self.root, &self.path, None).unwrap()
    }

    fn file(&self, name: &str) -> PathBuf {
        self.path.with_file_name(name)
    }
}

/// What `result` asks about, and the wish of one who read `why` and says to go on.
fn answered(wish: Wish, result: Result<Outcome, Fail>, says: &str) -> Wish {
    let Err(Fail::Ask { about, why }) = result else {
        panic!("{result:?}");
    };
    assert!(why.contains(says), "{why}");
    let anew = [wish.anew, vec![about]].concat();
    Wish { anew, ..wish }
}

const LOST: &str = "답을 받지 못했습니다";
const PART_GOES: &str = "PUT /upload/";

fn whole(outcome: Result<Outcome, Fail>) {
    let outcome = outcome.unwrap();
    assert!(
        outcome.failed.is_empty() && outcome.told.is_empty(),
        "{outcome:?}"
    );
}

#[test]
fn goes_whole_as_private_and_becomes_what_was_picked_last() {
    for (privacy, is) in [
        (Privacy::Private, "private"),
        (Privacy::Unlisted, "unlisted"),
        (Privacy::Public, "public"),
    ] {
        let desk = desk(is);
        whole(desk.go(&desk.wish(privacy)));
        assert_eq!(desk.privacy(0), is);
        assert!(desk.record().done());
        assert!(credential::load(&place(&desk.record())) == Ok(None));
        let youtube = desk.youtube.lock().unwrap();
        assert_eq!(
            youtube.videos[0].0,
            std::fs::read(desk.file("v.mp4")).unwrap()
        );
        assert_eq!(youtube.videos[0].1["embeddable"], true);
        assert_eq!(
            youtube.about,
            json!({
                "snippet": { "title": "제목", "description": "설명\n둘째 줄" },
                "status": { "privacyStatus": "private" },
            })
        );
        assert_eq!(youtube.covers, [b"one"]);
        assert!(
            youtube.subtitles[0].contains(r#""language":"ko""#)
                && youtube.subtitles[0].contains("안녕하세요")
        );
        // what it becomes is told after all the rest
        let at = |of: &str| youtube.asked.iter().position(|line| line.contains(of));
        let told = at("PUT /youtube/v3/videos");
        assert_eq!(told.is_some(), privacy != Privacy::Private);
        assert!(
            told.is_none_or(|told| Some(told) > at("/captions") && Some(told) > at("/thumbnails"))
        );
    }
}

#[test]
fn goes_on_where_youtube_has_it() {
    let desk = desk("on");
    desk.fails(vec![
        (PART_GOES, Fault::Takes(100)),
        (PART_GOES, Fault::Silent),
        (PART_GOES, Fault::Says(503, "backendError")),
        ("POST /upload/youtube/v3/videos", Fault::Says(500, "")),
        ("/captions", Fault::Silent),
        ("/captions", Fault::Says(409, "captionExists")),
    ]);
    whole(desk.go(&desk.wish(Privacy::Private)));
    assert_eq!(desk.videos(), 1);

    // the answer to the last part lost: asked, not sent again
    let desk = self::desk("last");
    let youtube = desk.youtube.clone();
    let mut lost = false;
    desk.on(move |part| {
        if part > 0.7 && !std::mem::replace(&mut lost, true) {
            youtube.lock().unwrap().faults = vec![(PART_GOES, Fault::Silent)];
        }
    });
    whole(desk.go(&desk.wish(Privacy::Private)));
    assert_eq!(desk.videos(), 1);
}

/// Stops the upload of `desk` once some of the video is there.
fn stopped_halfway(desk: &Desk) {
    desk.fails(vec![(PART_GOES, Fault::Takes(256))]);
    let youtube = desk.youtube.clone();
    desk.on(move |part| {
        if part > 0.2 {
            youtube.lock().unwrap().faults = vec![(PART_GOES, Fault::Says(503, "")); 40];
        }
    });
    assert_eq!(
        desk.go(&desk.wish(Privacy::Public)).unwrap_err(),
        Fail::Unreachable
    );
    desk.on(|_| {});
    desk.fails(Vec::new());
    assert!(desk.record().sent == 256 && desk.videos() == 0);
}

#[test]
fn goes_on_after_it_stopped_with_what_is_picked_then() {
    let desk = desk("stopped");
    stopped_halfway(&desk);
    // kept where secrets are, and in no file
    let record = std::fs::read_to_string(kept(&desk.root, FOLDER, &desk.record().key())).unwrap();
    assert!(!record.contains("secret"));
    assert!(credential::load(&place(&desk.record()))
        .unwrap()
        .unwrap()
        .contains("secret"));
    whole(desk.go(&desk.wish(Privacy::Private)));
    assert!(desk.videos() == 1 && desk.privacy(0) == "private");
    let asked = &desk.youtube.lock().unwrap().asked;
    let begun = asked
        .iter()
        .filter(|line| line.contains("uploadType=resumable"));
    assert_eq!(begun.count(), 1);
}

#[test]
fn begins_anew_only_when_no_video_can_be_there() {
    let desk = desk("ended");
    stopped_halfway(&desk);
    desk.youtube.lock().unwrap().ended = true;
    whole(desk.go(&desk.wish(Privacy::Private)));
    assert_eq!(desk.videos(), 1);

    // the last part went, and what became of it is not known
    let desk = self::desk("maybe");
    let youtube = desk.youtube.clone();
    desk.on(move |part| {
        if part > 0.7 {
            let mut youtube = youtube.lock().unwrap();
            youtube.faults = vec![(PART_GOES, Fault::Silent)];
            youtube
                .faults
                .extend([(PART_GOES, Fault::Says(503, "")); 40]);
        }
    });
    let wish = desk.wish(Privacy::Private);
    assert_eq!(desk.go(&wish).unwrap_err(), Fail::Unreachable);
    desk.on(|_| {});
    desk.fails(Vec::new());
    desk.youtube.lock().unwrap().ended = true;
    answered(desk.wish(Privacy::Private), desk.go(&wish), LOST);
    let result = desk.go(&wish);
    let wish = answered(wish, result, LOST);
    let begun = |desk: &Desk| {
        let asked = desk.youtube.lock().unwrap().asked.clone();
        asked
            .iter()
            .filter(|line| line.contains("uploadType=resumable"))
            .count()
    };
    assert_eq!(begun(&desk), 1);
    whole(desk.go(&wish));
    assert_eq!(begun(&desk), 2);
}

#[test]
fn not_twice_to_a_channel() {
    let desk = desk("twice");
    let wish = desk.wish(Privacy::Private);
    whole(desk.go(&wish));
    for anew in [vec![], vec![desk.record().name()]] {
        let again = Wish {
            anew,
            ..desk.wish(Privacy::Public)
        };
        assert!(matches!(desk.go(&again), Err(Fail::Say(why)) if why.contains("이미")));
    }
    assert!(desk.videos() == 1 && desk.privacy(0) == "private");

    // another channel, once the user says so
    desk.youtube.lock().unwrap().channel = "UC2";
    let wish = desk.wish(Privacy::Private);
    let result = desk.go(&wish);
    let wish = answered(wish, result, "다른 채널 「나의 채널」에 이미 올렸습니다");
    // the stand-in tells videos by their bytes
    desk.youtube
        .lock()
        .unwrap()
        .videos
        .push((vec![1], json!({})));
    // its cover fails, and what is left is done without another question
    desk.fails(vec![("/thumbnails", Fault::Says(403, "forbidden"))]);
    assert_eq!(desk.go(&wish).unwrap().failed.len(), 1);
    whole(desk.go(&desk.wish(Privacy::Private)));
    assert_eq!(desk.videos(), 3);

    // the first channel is remembered, and one the user removed may go again
    desk.youtube.lock().unwrap().channel = "UC1";
    let wish = desk.wish(Privacy::Private);
    assert!(matches!(desk.go(&wish), Err(Fail::Say(_))));
    desk.youtube.lock().unwrap().videos[0].0.clear();
    desk.youtube
        .lock()
        .unwrap()
        .videos
        .push((vec![1], json!({})));
    let result = desk.go(&wish);
    whole(desk.go(&answered(wish, result, "다른 채널")));
}

#[test]
fn an_answer_is_to_its_own_question_only() {
    let desk = desk("two");
    whole(desk.go(&desk.wish(Privacy::Private)));
    let there = desk.record();
    // to a second channel, where it may be too
    desk.youtube.lock().unwrap().channel = "UC2";
    let mut lost = desk.record();
    lost.channel.id = "UC2".into();
    lost.video = None;
    lost.maybe = true;
    write(&desk.root, &lost).unwrap();

    let first = desk.wish(Privacy::Private);
    let of_lost = answered(desk.wish(Privacy::Private), desk.go(&first), LOST);
    let result = desk.go(&of_lost);
    let both = answered(of_lost, result, "다른 채널");
    // nothing is forgotten while a question is open, and neither answer is the other's
    answered(desk.wish(Privacy::Private), desk.go(&first), LOST);
    let of_there = Wish {
        anew: vec![there.name()],
        ..first
    };
    answered(desk.wish(Privacy::Private), desk.go(&of_there), LOST);
    assert_eq!(desk.videos(), 1);

    desk.youtube
        .lock()
        .unwrap()
        .videos
        .push((vec![1], json!({})));
    whole(desk.go(&both));
    assert_eq!(desk.videos(), 3);
}

#[test]
fn only_what_was_approved_and_shown() {
    let desk = desk("changed");
    let wish = desk.wish(Privacy::Private);
    std::fs::write(desk.file("v.youtube.txt"), "다른 제목\n").unwrap();
    assert!(matches!(desk.go(&wish), Err(Fail::Words(_))));
    // approved again, but not what the window shows
    approve_again(&desk.root, &desk.path);
    assert!(matches!(desk.go(&wish), Err(Fail::Say(why)) if why.contains("다시 누르세요")));
    let other = Wish {
        channel: "UC9".into(),
        ..desk.wish(Privacy::Private)
    };
    assert!(matches!(desk.go(&other), Err(Fail::Say(why)) if why.contains("채널")));
    std::fs::write(desk.file("v.youtube.txt"), "a <b>\n").unwrap();
    approve_again(&desk.root, &desk.path);
    assert!(
        matches!(desk.go(&desk.wish(Privacy::Private)), Err(Fail::Say(why)) if why.contains("받지 않는 글"))
    );
    assert!(desk.youtube.lock().unwrap().about.is_null());
}

#[test]
fn stops_when_something_changes_on_the_way() {
    for (name, text) in [
        ("v.mp4", "other"),
        ("v.youtube.txt", "다른 제목\n"),
        ("a.html", "two"),
    ] {
        let desk = desk(&format!("way-{name}"));
        let file = desk.file(name);
        desk.on(move |part| {
            if part > 0.2 {
                std::fs::write(&file, text).unwrap();
            }
        });
        assert_eq!(desk.go(&desk.wish(Privacy::Private)).unwrap_err(), CHANGED);
        assert!(desk.videos() == 0 && record(&desk.root, &desk.path, None).is_none());
    }

    // written again as it was: goes on
    let desk = desk("way-same");
    let file = desk.file("v.mp4");
    desk.on(move |_| {
        let same = std::fs::read(&file).unwrap();
        std::fs::write(&file, same).unwrap();
    });
    whole(desk.go(&desk.wish(Privacy::Private)));
}

#[test]
fn a_cover_or_subtitles_that_fail_leave_it_private() {
    let desk = desk("cover");
    desk.fails(vec![
        ("/thumbnails", Fault::Says(403, "forbidden")),
        ("/captions", Fault::Says(403, "quotaExceeded")),
    ]);
    let wish = desk.wish(Privacy::Public);
    let outcome = desk.go(&wish).unwrap();
    assert!(
        outcome.failed.len() == 2
            && matches!(&outcome.failed[0].1, Fail::Refused { reason, .. } if reason == COVER_FORBIDDEN)
    );
    assert!(desk.privacy(0) == "private" && !desk.record().shown);

    // one of them again: what was picked at first holds, and the video does not go again
    desk.fails(vec![("/thumbnails", Fault::Says(403, "forbidden"))]);
    assert_eq!(
        desk.go(&desk.wish(Privacy::Private)).unwrap().failed.len(),
        1
    );
    assert_eq!(desk.privacy(0), "private");

    // without it, as the user says
    desk.fails(vec![("/thumbnails", Fault::Says(403, "forbidden"))]);
    let outcome = desk
        .go(&Wish {
            without: true,
            ..wish
        })
        .unwrap();
    assert!(outcome.failed.len() == 1 && desk.privacy(0) == "public");
    whole(desk.go(&desk.wish(Privacy::Private)));
    let youtube = desk.youtube.lock().unwrap();
    assert!(youtube.videos.len() == 1 && youtube.covers.len() == 1 && youtube.subtitles.len() == 1);
}

#[test]
fn never_more_open_than_picked() {
    // public though it was told to be private
    let desk = desk("open");
    desk.youtube.lock().unwrap().becomes = Some("public");
    let outcome = desk.go(&desk.wish(Privacy::Private)).unwrap();
    assert!(outcome.told[0].contains("바로 비공개로") && desk.privacy(0) == "private");

    let desk = self::desk("opener");
    desk.youtube.lock().unwrap().becomes = Some("public");
    let outcome = desk.go(&desk.wish(Privacy::Unlisted)).unwrap();
    assert!(
        outcome.told.len() == 2 && desk.privacy(0) == "private",
        "{outcome:?}"
    );

    // more open, and YouTube refused to have it private: private the next time
    let desk = self::desk("refused");
    desk.youtube.lock().unwrap().becomes = Some("public");
    const TOLD: &str = "PUT /youtube/v3/videos";
    let as_ever = Fault::Takes(usize::MAX);
    let refused = Fault::Says(403, "forbidden");
    desk.fails(vec![(TOLD, as_ever), (TOLD, as_ever), (TOLD, refused)]);
    let wish = desk.wish(Privacy::Unlisted);
    let outcome = desk.go(&wish).unwrap();
    assert!(matches!(outcome.failed[0].1, Fail::Say(why) if why.contains("지금 유튜브")));
    assert_eq!(desk.privacy(0), "public");
    let outcome = desk.go(&wish).unwrap();
    assert!(outcome.told[0].contains("바로 비공개로") && desk.privacy(0) == "private");

    // more closed: told, and left so
    let desk = self::desk("closed");
    desk.youtube.lock().unwrap().becomes = Some("private");
    let outcome = desk.go(&desk.wish(Privacy::Public)).unwrap();
    assert!(outcome.told[0].contains("더 닫힌") && desk.privacy(0) == "private");
}

#[test]
fn a_video_youtube_refuses_is_told_when_the_window_opens() {
    let desk = desk("long");
    whole(desk.go(&desk.wish(Privacy::Private)));
    let status = json!({ "privacyStatus": "private", "uploadStatus": "rejected", "rejectionReason": "length" });
    desk.youtube.lock().unwrap().videos[0].1 = status;
    let channel = desk.record().channel;
    let upload = Upload {
        google: &desk.google,
        root: &desk.root,
        path: &desk.path,
        job: &desk.job,
        tell: &|_| {},
    };
    let why = upload.look(&desk.record(), &channel).unwrap().unwrap();
    assert!(why.contains("15분"));
    desk.youtube.lock().unwrap().videos[0].0.clear();
    assert_eq!(upload.look(&desk.record(), &channel), Ok(None));
    assert!(record(&desk.root, &desk.path, None).is_none());
}

#[test]
fn the_texts_as_the_page_reads_them() {
    for (text, title, description) in [
        ("제목\n\n설명\n", "제목", "설명"),
        (
            "\u{feff} 제목 \r\n\r\n하나\r\n\r\n둘 \r\n",
            "제목",
            "하나\n\n둘",
        ),
        ("제목\n바로\n설명\n", "제목", "바로\n설명"),
        ("제목\n \n", "제목", ""),
        ("제목", "제목", ""),
        ("", "", ""),
    ] {
        assert_eq!(
            about_of(text),
            (title.into(), description.into()),
            "{text:?}"
        );
    }
    let codes = ["안녕 hello", "こんにちは 世界", "你好", "hello"].map(|srt| language_of(srt).0);
    assert_eq!(codes, ["ko", "ja", "zh", "en"]);
}

#[test]
fn not_begun_anew_when_where_to_go_on_is_not_read() {
    let desk = desk("unread");
    stopped_halfway(&desk);
    let wish = desk.wish(Privacy::Private);
    let sent = desk.record().sent;
    memory::UNREAD.set(true);
    let upload = |desk: &Desk| {
        let job = Job::default();
        Upload {
            google: &desk.google,
            root: &desk.root,
            path: &desk.path,
            job: &job,
            tell: &|_| {},
        }
        .go(&wish)
    };
    // the token is held yet: only the address is not read
    assert_eq!(upload(&desk).err(), Some(UNREAD));
    assert_eq!(desk.record().sent, sent);
    memory::UNREAD.set(false);
    whole(upload(&desk));
    assert_eq!(desk.videos(), 1);
}

/// The window's own part (mod.rs), over the same lecture and stand-in.
fn window(desk: &Desk) -> Youtube {
    let youtube = Youtube::default();
    youtube.turn_to(&desk.path).unwrap();
    youtube
}

#[test]
fn the_lecture_is_shown_also_when_its_video_is_not_looked_at() {
    let desk = desk("not-looked");
    whole(desk.go(&desk.wish(Privacy::Private)));
    desk.fails(vec![(
        "GET /youtube/v3/videos",
        Fault::Says(403, "quotaExceeded"),
    )]);
    let youtube = window(&desk);
    youtube.find(&desk.root);
    let now = &youtube.inner.lock().unwrap().now;
    assert!(now.note.text.contains("한도"));
    assert!(now.channel.is_some());
    assert!(now.lecture.as_ref().unwrap().upload.is_some());
}

#[test]
fn another_lecture_takes_the_place_of_the_one_asked_about() {
    let desk = desk("another");
    let youtube = Youtube::default();
    let before = Path::new("/before/lesson.json");
    youtube.turn_to(before).unwrap();
    let again = youtube.run(Phase::Asking, |job| {
        // the same one leaves the asking as it is
        assert_eq!(youtube.turn_to(before), Ok(()));
        assert!(!youtube.run(Phase::Asking, |_| panic!("two at once")));
        assert_eq!(job.check(), Ok(()));
        assert_eq!(youtube.turn_to(&desk.path), Ok(()));
        assert!(!youtube.run(Phase::Asking, |_| panic!("two at once")));
        job.check().map(|_| Note::default())
    });
    assert!(again);
    youtube.find(&desk.root);
    let title = |youtube: &Youtube| {
        let inner = youtube.inner.lock().unwrap();
        inner.now.lecture.as_ref().unwrap().title.clone()
    };
    let shown = title(&youtube);
    assert!(!shown.is_empty());

    // one that goes up stays, and the user is told which
    youtube.run(Phase::Uploading, |job| {
        assert_eq!(youtube.turn_to(before), Err(shown.clone()));
        assert_eq!(youtube.turn_to(&desk.path), Ok(()));
        job.check().map(|_| Note::default())
    });
    assert_eq!(title(&youtube), shown);
}

#[test]
fn another_lecture_does_not_keep_google_from_hearing_of_the_end() {
    let desk = desk("apart");
    let youtube = Arc::new(window(&desk));
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    goes_to(&listener);
    let of_window = youtube.clone();
    std::thread::spawn(move || {
        let (mut socket, _) = listener.accept().unwrap();
        request_of(&mut socket);
        of_window.turn_to(Path::new("/other/lesson.json")).unwrap();
        // longer than a stopped request goes on
        std::thread::sleep(Duration::from_millis(500));
        let _ = write!(
            socket,
            "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\n{{}}"
        );
    });
    youtube.disconnect(&desk.root);
    let now = &youtube.inner.lock().unwrap().now;
    assert!(
        now.note.text.starts_with("연결을 끊고"),
        "{}",
        now.note.text
    );
}
