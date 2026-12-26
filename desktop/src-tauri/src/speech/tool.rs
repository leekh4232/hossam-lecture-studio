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
        // ended after a while with nothing asked, which leaves `open` as it was
        let ended = self.tool.child.lock().unwrap().is_none();
        if ended || self.open.as_ref().is_none_or(|open| open.kind != kind) {
            self.start(kind)?;
        }
        // another each time, so that one that went wrong is not made again
        let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH);
        let seed = now.unwrap_or_default().as_micros() as u32;
        let line = json!({ "say": say, "seed": seed, "seconds": seconds, "file": file });
        let answer = self.ask(&line)?;
        answer
            .map(|answer| serde_json::from_value(answer).map_err(|e| e.to_string()))
            .transpose()
    }

    fn start(&mut self, kind: String) -> Result<(), String> {
        let line = self.voice.start(self.app)?;
        // one model's memory is back before the next takes its own
        *self.open = None;
        if let Some(mut before) = self.tool.child.lock().unwrap().take() {
            let _ = before.kill();
            let _ = before.wait();
        }
        let why = |e: std::io::Error| format!("음성 도구를 켜지 못했습니다: {e}");
        let mut command = Command::new(std::env::current_exe().map_err(why)?);
        command
            .arg("--voice")
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::null());
        #[cfg(windows)]
        {
            use std::os::windows::process::CommandExt;
            // CREATE_NO_WINDOW, and BELOW_NORMAL_PRIORITY_CLASS as it takes every core for minutes
            command.creation_flags(0x0800_0000 | 0x4000);
        }
        let mut child = command.spawn().map_err(why)?;
        let (stdin, stdout) = (child.stdin.take(), child.stdout.take());
        *self.tool.child.lock().unwrap() = Some(child);
        *self.open = stdin.zip(stdout).map(|(stdin, stdout)| Open {
            kind,
            stdin,
            lines: BufReader::new(stdout).lines(),
        });
        self.ask(&line).map(drop)
    }

    /// Its answer to `line`; none when it was stopped.
    fn ask(&mut self, line: &Value) -> Result<Option<Value>, String> {
        let stopped = || self.tool.stopped.load(Ordering::SeqCst);
        // before it had a process to end
        if stopped() {
            self.tool.stop();
        }
        let answer = self.open.as_mut().and_then(|open| {
            writeln!(open.stdin, "{line}").ok()?;
            open.lines.next()?.ok()
        });
        let answer = answer.and_then(|line| serde_json::from_str::<Value>(&line).ok());
        let Some(answer) = answer else {
            *self.open = None;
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
