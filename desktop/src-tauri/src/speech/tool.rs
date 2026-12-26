//! The engine's process (`--voice`) as the app uses it: started for the first
//! sentence, kept for those after it, and ended when it is stopped, when
//! nothing was asked of it for a while, or with the app.

use std::io::{BufRead, BufReader, Lines, Write};
use std::path::Path;
use std::process::{Child, ChildStdin, ChildStdout, Command, Stdio};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Mutex, MutexGuard};
use std::time::Duration;

use serde::Deserialize;
use serde_json::{json, Value};
use tauri::{AppHandle, Manager};

use super::{models, own};

/// How freely it speaks, as listened to and picked (docs/VOICE.md 「견준 결과」).
const TEMPERATURE: f32 = 0.6;
/// The one of the preset model's voices that is Korean.
const SPEAKER: &str = "sohee";
/// How long its gigabytes are kept with nothing asked.
const IDLE: Duration = Duration::from_secs(60);

/// Whose voice speaks.
#[derive(Deserialize, Clone, Copy)]
#[serde(rename_all = "lowercase")]
pub enum Voice {
    Own,
    Preset,
}

impl Voice {
    /// What the files of what it says are told by: another once the user's voice is recorded anew. None while there is none of theirs.
    pub fn kind(self, app: &AppHandle) -> Option<String> {
        match self {
            Voice::Own => own::mark(app).map(|mark| format!("own-{mark}")),
            Voice::Preset => Some("preset".into()),
        }
    }

    /// The first line for the process.
    fn start(self, app: &AppHandle) -> Result<Value, String> {
        let (id, voice) = match self {
            Voice::Own => ("own", json!({ "of": own::reference(app)? })),
            Voice::Preset => ("preset", json!({ "named": SPEAKER })),
        };
        let [talker, codec, hear] = models::files_of(app, id)?;
        Ok(
            json!({ "talker": talker, "codec": codec, "hear": hear, "temperature": TEMPERATURE, "voice": voice }),
        )
    }
}

/// What it answers of a sentence.
#[derive(Deserialize)]
pub struct Said {
    /// It was not going to end.
    pub endless: bool,
    pub heard: Option<String>,
}

struct Open {
    kind: String,
    stdin: ChildStdin,
    lines: Lines<BufReader<ChildStdout>>,
}

#[derive(Default)]
pub struct Tool {
    open: Mutex<Option<Open>>,
    /// Apart from what it is asked by, so that it is ended in the middle of a sentence.
    child: Mutex<Option<Child>>,
    stopped: AtomicBool,
    uses: AtomicU64,
}

impl Tool {
    /// Has it speak in `voice`, one at a time.
    pub fn speak<'a>(&'a self, app: &'a AppHandle, voice: Voice) -> Result<Speaking<'a>, String> {
        let open = self
            .open
            .try_lock()
            .map_err(|_| "다른 문장의 음성을 만들고 있습니다")?;
        self.stopped.store(false, Ordering::SeqCst);
        self.uses.fetch_add(1, Ordering::SeqCst);
        Ok(Speaking {
            tool: self,
            app,
            voice,
            open,
        })
    }

    /// Ends it, and with it the sentence it makes.
    pub fn stop(&self) {
        self.stopped.store(true, Ordering::SeqCst);
        if let Some(mut child) = self.child.lock().unwrap().take() {
            let _ = child.kill();
            let _ = child.wait();
        }
    }

    /// Whether its process is there still: it may have ended by itself, or after a while with nothing asked.
    fn is_alive(&self) -> bool {
        let mut child = self.child.lock().unwrap();
        child
            .as_mut()
            .is_some_and(|child| matches!(child.try_wait(), Ok(None)))
    }

    /// Starts `command` in place of the process before, to speak in the voice of `kind` that its first `line` tells it of.
    fn start(
        &self,
        open: &mut Option<Open>,
        mut command: Command,
        kind: String,
        line: &Value,
    ) -> Result<(), String> {
        // one model's memory is back before the next takes its own
        *open = None;
        if let Some(mut before) = self.child.lock().unwrap().take() {
            let _ = before.kill();
            let _ = before.wait();
        }
        command.stdin(Stdio::piped()).stdout(Stdio::piped());
        let mut child = command.spawn().map_err(unstarted)?;
        let (stdin, stdout) = (child.stdin.take(), child.stdout.take());
        *self.child.lock().unwrap() = Some(child);
        *open = stdin.zip(stdout).map(|(stdin, stdout)| Open {
            kind,
            stdin,
            lines: BufReader::new(stdout).lines(),
        });
        let started = self.ask(open, line);
        if started.is_err() {
            // it ends once it told why
            *open = None;
        }
        started.map(drop)
    }

    /// The answer to `line`; none when it was stopped.
    fn ask(&self, open: &mut Option<Open>, line: &Value) -> Result<Option<Value>, String> {
        let stopped = || self.stopped.load(Ordering::SeqCst);
        // before it had a process to end
        if stopped() {
            self.stop();
        }
        let answer = open.as_mut().and_then(|open| {
            writeln!(open.stdin, "{line}").ok()?;
            open.lines.next()?.ok()
        });
        let answer = answer.and_then(|line| serde_json::from_str::<Value>(&line).ok());
        let Some(answer) = answer else {
            *open = None;
            return if stopped() {
                Ok(None)
            } else {
                Err("음성 도구가 갑자기 끝났습니다. 메모리가 모자랄 수 있습니다. 다른 프로그램을 닫고 다시 만드세요".into())
            };
        };
        match answer["error"].as_str() {
            Some(why) => Err(format!("음성을 만들지 못했습니다: {why}")),
            None => Ok(Some(answer)),
        }
    }
}

fn unstarted(e: std::io::Error) -> String {
    format!("음성 도구를 켜지 못했습니다: {e}")
}

pub struct Speaking<'a> {
    tool: &'a Tool,
    app: &'a AppHandle,
    voice: Voice,
    open: MutexGuard<'a, Option<Open>>,
}

impl Speaking<'_> {
    /// Writes `say`, of no more than `seconds`, to `file`; none when it was stopped.
    pub fn say(&mut self, say: &str, seconds: f32, file: &Path) -> Result<Option<Said>, String> {
        let kind = self.voice.kind(self.app).ok_or(own::NONE)?;
        let speaks = self.open.as_ref().is_some_and(|open| open.kind == kind);
        if !speaks || !self.tool.is_alive() {
            self.start(kind)?;
        }
        // another each time, so that one that went wrong is not made again
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH);
        let seed = now.unwrap_or_default().as_micros() as u32;
        let line = json!({ "say": say, "seed": seed, "seconds": seconds, "file": file });
        let answer = self.tool.ask(&mut self.open, &line)?;
        answer
            .map(|answer| serde_json::from_value(answer).map_err(|e| e.to_string()))
            .transpose()
    }

    fn start(&mut self, kind: String) -> Result<(), String> {
        let line = self.voice.start(self.app)?;
        let mut command = Command::new(std::env::current_exe().map_err(unstarted)?);
        command.arg("--voice").stderr(Stdio::null());
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            // CREATE_NO_WINDOW, and BELOW_NORMAL_PRIORITY_CLASS as it takes every core for minutes
            command.creation_flags(0x0800_0000 | 0x4000);
        }
        self.tool.start(&mut self.open, command, kind, &line)
    }
}

impl Drop for Speaking<'_> {
    fn drop(&mut self) {
        let used = self.tool.uses.load(Ordering::SeqCst);
        let app = self.app.clone();
        std::thread::spawn(move || {
            std::thread::sleep(IDLE);
            let tool = app.state::<Tool>();
            if tool.uses.load(Ordering::SeqCst) == used {
                tool.stop();
            }
        });
    }
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;

    /// A process that answers its lines with `answers`, one each, and ends.
    fn answering(answers: &[&str]) -> Command {
        let mut command = Command::new("sh");
        let each = answers
            .iter()
            .map(|answer| format!("read line; echo '{answer}'; "));
        command.arg("-c").arg(each.collect::<String>());
        command
    }

    #[test]
    fn one_that_does_not_open_its_models_is_not_asked_again() {
        let (tool, mut open) = (Tool::default(), None);
        let mut start = |command| tool.start(&mut open, command, "preset".into(), &json!({}));
        let why = start(answering(&[r#"{"error":"no memory"}"#])).unwrap_err();
        assert!(why.ends_with("no memory"), "{why}");
        assert!(open.is_none());
    }

    #[test]
    fn one_that_ended_by_itself_is_known_to_have() {
        let (tool, mut open) = (Tool::default(), None);
        assert!(!tool.is_alive());
        let ready = r#"{"ready":true}"#;
        let going_on = answering(&[ready, "{}"]);
        tool.start(&mut open, going_on, "preset".into(), &json!({}))
            .unwrap();
        assert!(open.is_some() && tool.is_alive());
        assert!(tool.ask(&mut open, &json!({})).unwrap().is_some());
        // it ends a moment after its last answer
        let ended = (0..200).any(|_| {
            std::thread::sleep(Duration::from_millis(10));
            !tool.is_alive()
        });
        assert!(ended && open.is_some());
    }
}
