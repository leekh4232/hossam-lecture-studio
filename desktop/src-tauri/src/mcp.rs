//! The app's local MCP server (DESIGN 「AI 연결(MCP)」): an AI on this
//! computer reads the documents open in the app, above all the page shown.
//! It runs only while the app does and 환경 설정 has it on; it listens on
//! 127.0.0.1 only, answers a request only with the key the app made, and
//! none that a web page sends (one with an `Origin`). Its tools read what the
//! window's page tells of its tabs (src/shell/mcp.ts), the Markdown files open
//! in them, a picture of the window's web view and the text in the pictures
//! of the page shown (ocr.rs); one turns the page of the tab shown, as the
//! user does. Three have the AI draw over it, on the screen only, once
//! 환경 설정 has that on too (src/ink/drawing.ts). None of these writes or
//! opens anything. Those of a lecture file (src/shell/lesson.ts), on by a
//! switch of their own, open the one at a path the AI gives, read no file out
//! of its folder and write a video in the folder of the recordings only. So do
//! those of a draft (docs/DRAFT.md, src/shell/draft.ts), which write nothing:
//! the AI writes the files, and only the user approves them, in the app.
//!
//! Streamable HTTP without sessions or streams: each POST to `/mcp` is one
//! JSON-RPC message and its answer. The same program run with `--mcp-stdio`
//! carries an AI's stdio to it, and says plainly when the app is not running.

use std::collections::HashMap;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::thread::JoinHandle;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tauri::{AppHandle, Emitter, Manager};

use crate::awake::Awake;
use crate::docs::MAIN;
use crate::store::Store;

/// The port the server listens on unless the store says another (`mcpPort`).
const PORT: u16 = 47615;
/// The largest request taken: a JSON-RPC message of an AI is small.
const MOST: usize = 1 << 20;
/// How long the window's page may take to answer.
const WAIT: Duration = Duration::from_secs(15);
/// How long it may take over a lecture file, all of which it checks first.
const WAIT_LESSON: Duration = Duration::from_secs(300);
/// What a tool gives of a long text at once, in characters.
const LIMIT: usize = 20_000;
/// What 지금 화면 says of the text it read in the pictures.
const READ_IN_PICTURES: &str = "picture_text는 문서에 그림으로 들어간 글자(코드 화면 그림 등)를 운영체제 글자 인식으로 읽은 글입니다. 기호·들여쓰기가 틀릴 수 있으니, 정확히 봐야 하면 viewer_picture로 그림을 직접 보세요.";
/// What the bridge says when it reaches no server.
const OFF: &str = "Hossam Lecture Studio가 켜져 있지 않거나 환경 설정의 「AI 연결(MCP)」이 꺼져 있습니다. 앱을 켜고 설정에서 켠 뒤 다시 부르세요.";
/// What it says when the app there does not take its key: another copy of the
/// app, or another user's of this computer, has the port.
const OTHER_KEY: &str = "지금 켜진 Hossam Lecture Studio의 접속 키가 이 연결의 키와 다릅니다. 앱에서 「AI와 대화」를 다시 눌러 이 AI를 연결하고, 대화를 새로 시작하세요.";
/// What the drawing tools say while 환경 설정 has them off.
const LESSON_OFF: &str = "강의 파일 도구가 꺼져 있습니다. Hossam Lecture Studio의 환경 설정 「창과 탭」에서 「강의 파일」을 켜야 합니다. 사용자에게 켜 달라고 하세요.";
const DRAW_OFF: &str = "AI 판서가 꺼져 있어 그리지 않았습니다. Hossam Lecture Studio의 환경 설정 「창과 탭」에서 「AI 판서」를 켜야 합니다. 사용자에게 켜 달라고 하세요.";
/// How a lecture is written, as draft_guide gives it (docs/DRAFT.md).
const GUIDE: &str = include_str!("draft-guide.md");
const VERSIONS: [&str; 3] = ["2025-06-18", "2025-03-26", "2024-11-05"];

/// The thread that takes the connections, until it is told to end.
struct Listening {
    on: Arc<AtomicBool>,
    thread: JoinHandle<()>,
}

impl Listening {
    fn start(listener: TcpListener, serve: impl Fn(TcpStream) + Send + 'static) -> Self {
        let on = Arc::new(AtomicBool::new(true));
        let running = on.clone();
        let thread = std::thread::spawn(move || {
            while running.load(Ordering::SeqCst) {
                match listener.accept() {
                    Ok((stream, _)) => serve(stream),
                    Err(_) => std::thread::sleep(Duration::from_millis(100)),
                }
            }
        });
        Self { on, thread }
    }

    /// Returns once the port is free, for a server started right after.
    fn end(self) {
        self.on.store(false, Ordering::SeqCst);
        let _ = self.thread.join();
    }
}

/// The server while it runs, and the questions to the window's page waiting for their answers.
#[derive(Default)]
pub struct Mcp {
    running: Mutex<Option<Listening>>,
    /// Why it does not run although it is on.
    error: Mutex<Option<String>>,
    asks: Mutex<HashMap<u64, mpsc::Sender<Value>>>,
    next: AtomicU64,
}

/// What 환경 설정 shows: whether it runs, and how an AI connects.
#[derive(Serialize)]
pub struct State {
    on: bool,
    url: String,
    key: String,
    program: String,
    error: Option<String>,
}

fn port(store: &Store) -> u16 {
    store
        .app("mcpPort")
        .and_then(|value| value.as_u64())
        .and_then(|port| u16::try_from(port).ok())
        .unwrap_or(PORT)
}

/// The key an AI connects with, made once and kept, so that a connection made once goes on working.
fn key(store: &Store) -> Result<String, String> {
    if let Some(key) = store
        .app("mcpKey")
        .and_then(|value| value.as_str().map(str::to_string))
    {
        return Ok(key);
    }
    let mut bytes = [0u8; 32];
    getrandom::fill(&mut bytes).map_err(|e| e.to_string())?;
    let key: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    store.put_app("mcpKey", key.clone().into())?;
    Ok(key)
}

fn program() -> String {
    std::env::current_exe()
        .map(|exe| exe.display().to_string())
        .unwrap_or_default()
}

fn state(app: &AppHandle) -> Result<State, String> {
    let store = app.state::<Store>();
    let mcp = app.state::<Mcp>();
    let on = mcp.running.lock().unwrap().is_some();
    let error = mcp.error.lock().unwrap().clone();
    Ok(State {
        on,
        url: format!("http://127.0.0.1:{}/mcp", port(&store)),
        key: key(&store)?,
        program: program(),
        error,
    })
}

/// How an AI starts the stdio bridge: this program, its port and the key (ai.rs).
pub fn bridge_of(app: &AppHandle) -> Result<(String, u16, String), String> {
    let store = app.state::<Store>();
    Ok((program(), port(&store), key(&store)?))
}

#[tauri::command]
pub fn mcp_state(app: AppHandle) -> Result<State, String> {
    state(&app)
}

/// Turns the server on or off as 환경 설정 does, and keeps the choice.
#[tauri::command]
pub fn mcp_set(app: AppHandle, on: bool) -> Result<State, String> {
    app.state::<Store>().put_app("mcp", on.into())?;
    stop(&app);
    if on {
        start(&app);
    }
    state(&app)
}

/// Starts the server as the app starts, when 환경 설정 has it on.
pub fn start_if_on(app: &AppHandle) {
    if app.state::<Store>().app("mcp") == Some(true.into()) {
        start(app);
    }
}

fn stop(app: &AppHandle) {
    let mcp = app.state::<Mcp>();
    *mcp.error.lock().unwrap() = None;
    if let Some(running) = mcp.running.lock().unwrap().take() {
        running.end();
    };
}

/// Starts the server, or keeps why it did not for 환경 설정 to tell.
fn start(app: &AppHandle) {
    let started = try_start(app);
    *app.state::<Mcp>().error.lock().unwrap() = started.err();
}

fn listen(port: u16) -> Result<TcpListener, String> {
    let listener =
        TcpListener::bind((Ipv4Addr::LOCALHOST, port)).map_err(|e| match e.kind() {
            std::io::ErrorKind::AddrInUse => format!("다른 프로그램이나 이 컴퓨터의 다른 사용자가 켠 Hossam Lecture Studio가 127.0.0.1:{port}을 쓰고 있어 켜지 못했습니다. 그것을 끄고 다시 켜세요."),
            _ => format!("127.0.0.1:{port}을 열지 못했습니다: {e}"),
        })?;
    listener.set_nonblocking(true).map_err(|e| e.to_string())?;
    Ok(listener)
}

fn try_start(app: &AppHandle) -> Result<(), String> {
    let store = app.state::<Store>();
    let key = key(&store)?;
    let listener = listen(port(&store))?;
    let served = app.clone();
    let listening = Listening::start(listener, move |stream| {
        let (app, key) = (served.clone(), key.clone());
        std::thread::spawn(move || serve(&app, &key, stream));
    });
    *app.state::<Mcp>().running.lock().unwrap() = Some(listening);
    Ok(())
}

// ---------- HTTP ----------

pub struct Request {
    pub method: String,
    pub path: String,
    pub headers: HashMap<String, String>,
    body: Vec<u8>,
}

pub fn read_request(stream: &TcpStream) -> Option<Request> {
    let mut reader = BufReader::new(stream);
    let mut line = String::new();
    reader.read_line(&mut line).ok()?;
    let mut parts = line.split_whitespace();
    let (method, path) = (parts.next()?.to_string(), parts.next()?.to_string());
    let mut headers = HashMap::new();
    loop {
        line.clear();
        reader.read_line(&mut line).ok()?;
        let Some((name, value)) = line.trim_end().split_once(':') else {
            break;
        };
        headers.insert(name.trim().to_ascii_lowercase(), value.trim().to_string());
    }
    let length: usize = headers
        .get("content-length")
        .and_then(|n| n.parse().ok())
        .unwrap_or(0);
    if length > MOST {
        return None;
    }
    let mut body = vec![0; length];
    reader.read_exact(&mut body).ok()?;
    Some(Request {
        method,
        path,
        headers,
        body,
    })
}

fn respond(mut stream: TcpStream, status: &str, body: Option<&Value>) {
    let text = body.map(Value::to_string).unwrap_or_default();
    let kind = if body.is_some() {
        "Content-Type: application/json\r\n"
    } else {
        ""
    };
    let _ = write!(
        stream,
        "HTTP/1.1 {status}\r\n{kind}Content-Length: {}\r\nConnection: close\r\n\r\n{text}",
        text.len()
    );
}

fn serve(app: &AppHandle, key: &str, stream: TcpStream) {
    let _ = stream.set_nonblocking(false);
    let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
    let Some(request) = read_request(&stream) else {
        return respond(stream, "400 Bad Request", None);
    };
    let error = |message: &str| rpc_error(Value::Null, -32001, message);
    // a web page's request carries its Origin: no page reads the documents
    if request.headers.contains_key("origin") {
        return respond(
            stream,
            "403 Forbidden",
            Some(&error("웹 페이지의 요청은 받지 않습니다")),
        );
    }
    if request.headers.get("authorization").map(String::as_str)
        != Some(format!("Bearer {key}").as_str())
    {
        return respond(
            stream,
            "401 Unauthorized",
            Some(&error("접속 키가 없거나 틀립니다")),
        );
    }
    if request.path.split('?').next() != Some("/mcp") {
        return respond(stream, "404 Not Found", None);
    }
    if request.method != "POST" {
        return respond(stream, "405 Method Not Allowed", None);
    }
    let Ok(message) = serde_json::from_slice::<Value>(&request.body) else {
        return respond(
            stream,
            "400 Bad Request",
            Some(&rpc_error(Value::Null, -32700, "JSON이 아닙니다")),
        );
    };
    match answer(&message, |name, args| call(app, name, args)) {
        Some(reply) => respond(stream, "200 OK", Some(&reply)),
        None => respond(stream, "202 Accepted", None),
    }
}

// ---------- JSON-RPC ----------

fn rpc_error(id: Value, code: i64, message: &str) -> Value {
    json!({ "jsonrpc": "2.0", "id": id, "error": { "code": code, "message": message } })
}

/// The answer to one JSON-RPC message, none to a notification; `call` runs a tool.
fn answer(message: &Value, call: impl Fn(&str, &Value) -> Value) -> Option<Value> {
    let id = message.get("id")?.clone();
    let method = message.get("method").and_then(Value::as_str).unwrap_or("");
    let params = message.get("params").cloned().unwrap_or(Value::Null);
    let result = match method {
        "initialize" => {
            let asked = params
                .get("protocolVersion")
                .and_then(Value::as_str)
                .unwrap_or("");
            json!({
                "protocolVersion": VERSIONS.iter().find(|v| **v == asked).unwrap_or(&VERSIONS[0]),
                "capabilities": { "tools": { "listChanged": false } },
                "serverInfo": { "name": "hossam-lecture-studio", "version": env!("CARGO_PKG_VERSION") },
                "instructions": "Hossam Lecture Studio에 열린 문서를 읽고, 보이는 탭의 쪽을 넘깁니다. 문서를 고치거나 저장하지는 않습니다. 사용자가 지금 보는 쪽이나 화면을 물으면 viewer_now를 먼저 부르세요. viewer_go는 사용자가 쪽을 넘기라고 할 때만 부르세요. viewer_draw는 사용자가 화면에 판서하거나 표시하며 설명하라고 할 때 부르고, 판서는 화면에만 보입니다. 사용자가 강의를 만들어 달라고 하면 draft_guide를 먼저 부르세요.",
            })
        }
        "ping" => json!({}),
        "tools/list" => json!({ "tools": tools() }),
        "tools/call" => {
            let name = params.get("name").and_then(Value::as_str).unwrap_or("");
            call(name, params.get("arguments").unwrap_or(&json!({})))
        }
        _ => return Some(rpc_error(id, -32601, &format!("모르는 요청: {method}"))),
    };
    Some(json!({ "jsonrpc": "2.0", "id": id, "result": result }))
}

fn tools() -> Value {
    let read_only = json!({ "readOnlyHint": true, "destructiveHint": false, "idempotentHint": true, "openWorldHint": false });
    // what changes the screen: the page turned as the user's would, and the AI's drawing
    let changes = json!({ "readOnlyHint": false, "destructiveHint": false, "idempotentHint": false, "openWorldHint": false });
    let noted = |hints: &Value, name: &str, title: &str, description: &str, properties: Value| {
        json!({ "name": name, "title": title, "description": description, "annotations": hints,
                "inputSchema": { "type": "object", "properties": properties, "additionalProperties": false } })
    };
    let tool = |name: &str, title: &str, description: &str, properties: Value| {
        noted(&read_only, name, title, description, properties)
    };
    let changing = |name: &str, title: &str, description: &str, properties: Value| {
        noted(&changes, name, title, description, properties)
    };
    // what a step of viewer_draw points at (src/ink/drawing.ts Target)
    let target = |description: &str| {
        json!({ "type": "object", "description": description, "additionalProperties": false, "properties": {
            "text": { "type": "string", "description": "화면에 보이는 글 그대로. md·ipynb의 수식은 문서에 적은 글($…$)이고 일부만 적어도 됨. 대소문자를 구분하고, 이어진 공백과 줄바꿈은 공백 하나로 봄" },
            "nth": { "type": "integer", "minimum": 1, "description": "그 글이 여럿일 때 쪽(쪽이 없으면 문서)에서 몇 번째인지. 여럿인데 없으면 자리 목록을 돌려줌" },
            "picture": { "type": "integer", "minimum": 0, "description": "쪽(쪽이 없으면 문서)에서 몇 번째 그림인지. 모르면 0을 적어 목록을 받음" },
            "area": { "type": "array", "items": { "type": "number", "minimum": 0, "maximum": 1 }, "minItems": 4, "maxItems": 4, "description": "[왼쪽, 위, 너비, 높이]를 0~1 비율로. picture가 있으면 그 그림 안, 없으면 PDF 쪽이나 Slidev 슬라이드 안. md·ipynb·일반 html은 picture와 함께만 씀" }
        } })
    };
    let go = changing("viewer_go", "쪽 넘기기",
        "보이는 탭의 쪽을 사람이 넘기듯 넘깁니다. 화면이 실제로 바뀌고, Slidev는 쪽이 바뀔 때 판서가 지워집니다. to는 next(다음), prev(이전), first(처음), last(끝)이고, page를 주면 그 쪽으로 갑니다. PDF는 쪽을, Slidev(md, 빌드한 html)는 슬라이드를 넘깁니다. 빌드한 Slidev html은 다음·이전만 되고, 쪽이 없는 md·ipynb·일반 html은 넘기지 않습니다. 넘긴 뒤의 쪽 번호와 전체 쪽 수를 돌려주며, 더 갈 쪽이 없으면 moved가 false입니다.",
        json!({
            "to": { "type": "string", "enum": ["next", "prev", "first", "last"], "description": "넘길 곳. page를 주면 쓰지 않음" },
            "page": { "type": "integer", "minimum": 1, "description": "갈 쪽(슬라이드) 번호" }
        }));
    let step = json!({
        "type": "object",
        "properties": {
            "do": { "type": "string", "enum": ["highlight", "underline", "circle", "box", "arrow", "erase"], "description": "형광펜, 밑줄, 동그라미, 네모, 화살표(target을 가리킴), 지우기(ids, 없으면 그때까지 AI가 그린 것 전부)" },
            "target": target("그릴 대상. erase가 아니면 필요"),
            "from": target("화살표가 시작하는 대상. 없으면 대상의 아래 옆에서 시작"),
            "start_ms": { "type": "number", "minimum": 0, "description": "재생 시작부터 이 동작까지의 밀리초. 없으면 앞 동작이 끝나고 300ms 뒤" },
            "duration_ms": { "type": "number", "minimum": 0, "description": "그리는 데 걸리는 밀리초. 없으면 모양과 글 길이에 맞춤(0.4~2.5초)" },
            "id": { "type": "string", "description": "나중에 이것만 지울 때 쓸 이름. 없으면 앱이 붙여 돌려줌" },
            "color": { "type": "string", "pattern": "^#[0-9a-fA-F]{6}$", "description": "색. 기본은 형광펜 #fff200, 나머지 #ff3b30" },
            "page": { "type": "integer", "minimum": 1, "description": "이 동작만 다른 쪽일 때(PDF)" },
            "ids": { "type": "array", "items": { "type": "string" }, "description": "erase가 지울 id" }
        },
        "required": ["do"],
        "additionalProperties": false
    });
    let mut draw = changing("viewer_draw", "판서 그리기",
        "보이는 문서 위에 형광펜, 밑줄, 동그라미, 네모, 화살표를 사람이 쓰듯 차례로 그립니다. 화면에만 보이고 파일에는 저장하지 않습니다. steps의 대상을 모두 찾은 뒤에 재생을 시작하고 바로 답합니다. 하나라도 못 찾으면 아무것도 그리지 않고 까닭을 돌려줍니다. 대상은 화면에 보이는 글 그대로(viewer_now 참고) text로 가리키고, 글이 없는 그림 위는 picture나 area로 가리킵니다. 대상이 화면 밖이면 그 자리로 스크롤합니다. PDF와 Slidev는 page가 꼭 필요하며, Slidev는 지금 보이는 슬라이드에만 그립니다. 같은 자료를 다시 보내면 전에 그린 것을 지우고 처음부터 똑같이 재생합니다. 예: {\"page\":3,\"steps\":[{\"do\":\"highlight\",\"target\":{\"text\":\"표준편차\"}},{\"do\":\"arrow\",\"target\":{\"area\":[0.5,0.4,0.2,0.1]},\"start_ms\":2000,\"duration_ms\":600}]}",
        json!({
            "page": { "type": "integer", "minimum": 1, "description": "모든 동작의 쪽(슬라이드) 번호. 쪽이 없는 md·ipynb·html은 적지 않음" },
            "steps": { "type": "array", "minItems": 1, "maxItems": 200, "description": "그릴 동작을 순서대로", "items": step }
        }));
    draw["inputSchema"]["required"] = json!(["steps"]);
    let erase = changing("viewer_erase", "판서 지우기",
        "보이는 문서에서 AI가 viewer_draw로 그린 판서를 바로 지웁니다. ids를 주면 그것만, 없으면 AI가 그린 것을 모두 지우고 재생도 멈춥니다. 사람이 그린 판서는 지우지 못합니다.",
        json!({ "ids": { "type": "array", "items": { "type": "string" }, "description": "지울 판서의 id. 없으면 전부" } }));
    let stop = changing("viewer_draw_stop", "판서 재생 멈추기",
        "재생 중인 판서를 그 자리에서 멈춥니다. 그때까지 그린 것은 남고 아직 그리지 않은 동작은 취소됩니다. 이어서 재생하지는 못하며, 다시 보려면 같은 자료로 viewer_draw를 부릅니다.",
        json!({}));
    let lecture = json!({ "type": "string", "description": "강의 파일의 전체 경로. 강의 폴더, 그 안의 lesson.json, .lecture 파일 가운데 하나" });
    let with_path = |mut tool: Value| {
        tool["inputSchema"]["required"] = json!(["path"]);
        tool
    };
    let lesson_check = with_path(tool("lesson_check", "강의 파일 검사",
        "강의 파일(문서, 장면별 음성, 판서를 lesson.json으로 묶은 것)을 검사합니다. 찾은 문제를 하나에서 멈추지 않고 모두 장면 id와 함께 errors(고쳐야 함), warnings(그대로도 됨), hints(앱이 어림으로 찾은 살펴볼 것: 어긋난 판서, 작은 글, 자막에 가린 글, 길이가 이상한 음성)로 돌려주고, 전체 길이, 장면마다의 시작 시각, 챕터 목록(chapters), 대본이 바뀌어 음성을 다시 만들어야 하는 장면(voices_to_remake)을 알려 줍니다. 만든 영상이 있으면 video에 파일의 경로, 지금 강의의 영상인지(of_this_lecture), 유튜브 자료의 문제(about_errors), 사용자가 표시한 고칠 장면(scenes_to_fix), 사용자가 승인했는지(approved)를 줍니다. 영상의 승인은 사용자가 앱에서만 하며 도구로는 할 수 없습니다. 화면은 바뀌지 않습니다. 재생이나 영상 만들기 전에 부르고, 파일을 고친 뒤 다시 부릅니다. 문서는 PDF, Slidev(빌드한 html, md), html, md, ipynb가 됩니다. PDF가 아니면 장면마다의 화면을 그려 보므로 시간이 더 걸립니다. 문서는 인터넷에 연결하지 못하며, 쓰인 인터넷 주소는 warnings로 알려 주니 그 파일을 강의 폴더에 넣습니다. Slidev md는 강의에 든 코드를 실행하므로 사용자가 앱에서 허락해야 하고, 이 도구로는 허락할 수 없습니다.",
        json!({ "path": lecture })));
    let lesson_play = with_path(changing("lesson_play", "강의 재생",
        "강의 파일을 앱의 탭에 열어 음성, 쪽, 판서를 맞춰 재생하고 바로 답합니다. 소리가 납니다. 이미 열린 강의면 파일을 다시 읽습니다. 오류가 있으면 재생하지 않고 모두 알려 줍니다. 창을 앞으로 가져오지는 않습니다. 멈춤 문제가 있는 장면에서는 사용자가 앱에서 답하거나 건너뛸 때까지 기다리며, 도구로 대신 답할 수 없습니다.",
        json!({
            "path": lecture,
            "scene": { "type": ["string", "integer"], "description": "시작할 장면의 id, 또는 1부터 센 번호. 없으면 처음부터" },
            "captions": { "type": "boolean", "description": "자막을 보일지. 기본은 끔" }
        })));
    let lesson_stop = changing("lesson_stop", "강의 멈추기",
        "재생 중인 강의를 그 자리에서 멈추고, 멈춘 장면과 시각을 돌려줍니다. making이 true면 만들고 있는 영상도 취소하고 만들다 만 파일을 지웁니다.",
        json!({ "making": { "type": "boolean", "description": "만들고 있는 영상도 취소할지. 기본 false" } }));
    let lesson_make = with_path(changing("lesson_make", "강의 영상 만들기",
        "강의 파일을 검사하고 MP4 영상과 SRT 자막, 유튜브에 쓸 제목·설명·챕터 목록·표지 그림 만들기를 시작한 뒤 바로 답합니다. 화면을 녹화하지 않으므로 만드는 동안 창을 가리거나 다른 일을 해도 됩니다. 오류가 있으면 만들지 않고 모두 알려 줍니다. 한 번에 하나만 만들며, 영상은 앱의 녹화 저장 폴더에만 저장하고 같은 이름이 있으면 번호를 붙입니다. 진행률과 끝난 파일의 경로는 lesson_status로 봅니다. 끝나면 사용자가 앱의 「완성본 확인」에서 보고 승인하게 합니다.",
        json!({
            "path": lecture,
            "captions": { "type": "boolean", "description": "자막을 영상 안에도 넣을지. 기본 false(SRT 파일로만)" }
        })));
    let lesson_status = tool("lesson_status", "강의 영상 진행",
        "만들고 있거나 마지막으로 만든 강의 영상을 돌려줍니다. state는 idle, making, done, failed, cancelled 가운데 하나이고, 진행률(progress, 0~1), 지금 장면, 남은 장면 수, 끝난 영상(video), 자막(subtitles), 챕터 목록(chapters), 유튜브의 제목과 설명(about. 첫 줄이 제목이고 빈 줄 뒤가 설명이며, 직접 고칠 수 있음. 제목 100자, 설명 5,000자까지이고 <와 >는 쓰지 않음), 표지 그림(cover)의 경로, 실패한 까닭(error)이 있습니다. waiting_for_answer는 재생하다 멈춤 문제에서 사용자의 답을 기다리는 장면의 id 목록입니다.",
        json!({}));
    let draft = json!({ "type": "string", "description": "초안의 전체 경로. 강의 폴더나 그 안의 draft.json" });
    let draft_guide = tool("draft_guide", "강의 쓰는 방법",
        "주제나 교안으로 강의를 만들어 달라는 부탁을 받으면 먼저 부릅니다. 음성을 만들기 전의 강의인 초안(draft.json)의 형식과, 근거를 찾아 슬라이드와 대본을 쓰는 방법을 돌려줍니다. path를 주면 그 초안에 사용자가 적은 주제, 대상, 길이, 부탁(about)과 장면에 남긴 부탁(notes)도 함께 줍니다.",
        json!({ "path": draft }));
    let draft_check = with_path(tool("draft_check", "초안 검사",
        "초안을 검사합니다. 찾은 문제를 하나에서 멈추지 않고 모두 장면 id와 함께 errors(고쳐야 함), warnings(고치는 것이 좋음), hints(앱이 어림으로 찾은 살펴볼 것. 일부러 한 것이면 그대로 둠)로 돌려주고, 어림한 길이(about_ms), 근거가 달린 문장과 확인이 필요한 문장의 수, 장면마다의 문장 수와 길이를 알려 줍니다. 근거의 주소를 열어 보거나 내용이 맞는지 판단하지는 않습니다. 화면은 바뀌지 않습니다. 초안을 쓰거나 고친 뒤마다 부릅니다. Slidev md는 사용자가 앱에서 허락해야 하므로 빌드한 html을 쓰는 편이 낫습니다.",
        json!({ "path": draft })));
    let draft_status = with_path(tool("draft_status", "초안의 단계",
        "초안이 어느 단계인지(stage), 승인되었는지(approved), 사용자가 남기고 아직 답하지 않은 부탁과 그 장면(notes), 오류와 확인이 필요한 문장의 수를 돌려줍니다. 음성이 있으면 voice에 음성이 있는 문장의 수(ready), 사용자가 들어 볼 문장과 까닭(to_listen, why는 empty 소리 없음, quiet 작음, clipped 찢어짐, differs 받아쓴 글(heard)이 대본과 다름), 폴더에 있는 강의 파일(lecture)을 줍니다. 음성 화면이 열려 있으면 by(computer 컴퓨터가 만듦, user 사용자가 녹음함)와 idle(false면 녹음하거나 만드는 중)이 있습니다. 음성을 만드는 중이면 making에 만든 문장 수(done), 전체(of), 남은 시간(left_ms)이 있고, waits_for_user가 true면 앱이 사용자의 답을 기다리는 것이며, said는 화면에 보인 마지막 알림입니다. 승인은 사용자가 앱에서만 하며 도구로는 할 수 없습니다.",
        json!({ "path": draft })));
    let draft_make = with_path(changing("draft_make", "초안의 음성과 강의 만들기",
        "승인된 초안의 음성을 이 컴퓨터에서 만들기 시작하고 바로 답합니다. 음성이 없는 문장만 만들고, 만든 것마다 받아써서 대본과 견줍니다. 모두 맞으면 강의 파일(lesson.json)까지 만듭니다. 목소리는 사용자가 앱에서 골라 둔 것만 쓰며 도구로는 고를 수 없습니다. 승인되지 않았거나, 고른 목소리가 없거나, 모델이나 참고 음성이 없거나, 문서의 코드 실행을 아직 허락하지 않았거나, 사용자가 녹음 화면을 쓰는 중이면 만들지 않고 사용자가 할 일을 알려 줍니다. 진행은 draft_status로 보고, 들어 볼 문장(to_listen)이 남으면 사용자가 앱에서 듣고 정한 뒤 「강의 만들기」를 누르게 합니다. 몇 분에서 수십 분이 걸릴 수 있습니다.",
        json!({ "path": draft })));
    let draft_open = with_path(changing("draft_open", "대본 확인 화면 열기",
        "초안을 앱의 탭에 열어 사용자가 슬라이드와 대본을 보고, 고치고, 부탁을 남기고, 승인하게 합니다. 이미 열린 초안은 파일을 다시 읽습니다. 사용자가 음성 화면을 열어 두었으면 다시 열지 않습니다. draft_check로 오류를 없앤 뒤 부릅니다. 승인하지는 않으며, 사용자가 승인할 때까지 기다립니다. 앱이 창을 앞으로 가져오지는 않습니다.",
        json!({ "path": draft })));
    json!([
        tool("viewer_now", "지금 화면",
            "사용자가 지금 보는 쪽이나 이 화면에 대해 물으면 이 도구를 먼저 부릅니다. 보이는 탭의 파일 정보(이름, 경로, 형식), 지금 쪽(슬라이드) 번호와 전체 쪽 수, 화면에 보이는 부분의 글, 선택한 글을 한 번에 돌려줍니다. 화면에 보이는 그림 속 글자(코드 화면 그림 등)는 운영체제 글자 인식으로 읽어 picture_text로 함께 줍니다. picture가 true면 판서까지 보이는 화면 그림(PNG)도 줍니다.",
            json!({ "picture": { "type": "boolean", "description": "화면 그림도 받을지. 기본 false" } })),
        tool("viewer_read", "문서 글 읽기",
            "열린 문서의 글을 읽습니다. PDF는 쪽마다의 글(쪽 범위를 고를 수 있음), md·ipynb·Slidev md는 원문, html은 본문 글입니다. 긴 글은 offset부터 limit자까지 주고, 남으면 next_offset을 알려 줍니다.",
            json!({
                "tab": { "type": "integer", "minimum": 1, "description": "탭 번호(왼쪽부터 1, viewer_tabs 참고). 없으면 보이는 탭" },
                "pages": { "type": "string", "description": "PDF 쪽 범위. 예: \"3\", \"2-5\". 없으면 전체" },
                "offset": { "type": "integer", "minimum": 0, "description": "몇째 글자부터. 기본 0" },
                "limit": { "type": "integer", "minimum": 1, "maximum": 100000, "description": "몇 글자까지. 기본 20000" }
            })),
        tool("viewer_selection", "선택한 글", "보이는 탭에서 사용자가 선택한 글을 돌려줍니다. 없으면 빈 글입니다.", json!({})),
        tool("viewer_picture", "화면 그림",
            "보이는 문서 화면을 판서까지 넣은 PNG로 돌려줍니다. 앱 화면만 그리며 다른 프로그램이나 화면 전체는 담지 않습니다. Windows는 탭 줄과 툴바가 함께 담깁니다.",
            json!({})),
        tool("viewer_tabs", "열린 탭", "열린 탭마다 번호, 파일 이름, 경로, 형식, 보이는지, 지금 쪽과 전체 쪽 수를 돌려줍니다.", json!({})),
        go,
        draw,
        erase,
        stop,
        lesson_check,
        lesson_play,
        lesson_stop,
        lesson_make,
        lesson_status,
        draft_guide,
        draft_check,
        draft_open,
        draft_status,
        draft_make,
    ])
}

/// A tool's result: its text, and the data it came from.
fn done(data: Value) -> Value {
    let text = serde_json::to_string_pretty(&data).unwrap_or_default();
    json!({ "content": [{ "type": "text", "text": text }], "structuredContent": data })
}

fn failed(message: &str) -> Value {
    json!({ "content": [{ "type": "text", "text": message }], "isError": true })
}

fn call(app: &AppHandle, name: &str, args: &Value) -> Value {
    let run = || -> Result<Value, String> {
        match name {
            "viewer_now" => {
                let mut now = ask(app, json!({ "ask": "now", "pictures": true }))?;
                let mut result = vec![];
                if args.get("picture") == Some(&Value::Bool(true)) {
                    result.push(picture(app, &now)?);
                }
                picture_text(app, &mut now);
                if let Some(now) = now.as_object_mut() {
                    now.remove("rect");
                }
                let mut out = done(now);
                out["content"].as_array_mut().unwrap().extend(result);
                Ok(out)
            }
            "viewer_read" => read(app, args),
            "viewer_selection" => Ok(done(ask(app, json!({ "ask": "selection" }))?)),
            "viewer_picture" => {
                let now = ask(app, json!({ "ask": "now" }))?;
                Ok(json!({ "content": [picture(app, &now)?] }))
            }
            "viewer_tabs" => Ok(done(ask(app, json!({ "ask": "tabs" }))?)),
            "viewer_go" => Ok(done(ask(
                app,
                json!({ "ask": "go", "to": args.get("to"), "page": args.get("page") }),
            )?)),
            "viewer_draw" | "viewer_erase" | "viewer_draw_stop"
                if app.state::<Store>().app("mcpDraw") != Some(true.into()) =>
            {
                Err(DRAW_OFF.into())
            }
            "viewer_draw" => Ok(done(ask(app, json!({ "ask": "draw", "script": args }))?)),
            "viewer_erase" => Ok(done(ask(
                app,
                json!({ "ask": "erase", "ids": args.get("ids") }),
            )?)),
            "viewer_draw_stop" => Ok(done(ask(app, json!({ "ask": "stop" }))?)),
            "lesson_check" | "lesson_play" | "lesson_stop" | "lesson_make" | "lesson_status" => {
                lesson(app, &name["lesson_".len()..], args)
            }
            "draft_guide" | "draft_check" | "draft_open" | "draft_status" | "draft_make" => {
                draft(app, &name["draft_".len()..], args)
            }
            _ => Err(format!("모르는 도구: {name}")),
        }
    };
    run().unwrap_or_else(|message| failed(&message))
}

fn check_lesson_on(app: &AppHandle) -> Result<(), String> {
    if app.state::<Store>().app("mcpLesson") != Some(true.into()) {
        return Err(LESSON_OFF.into());
    }
    Ok(())
}

/// The file the AI names as `path`, which `of` finds and the page may then read; `none` says there is none.
fn named(
    app: &AppHandle,
    args: &Value,
    of: impl Fn(&Path) -> Option<PathBuf>,
    none: impl Fn(&str) -> String,
) -> Result<PathBuf, String> {
    let path = args["path"]
        .as_str()
        .ok_or("path에 강의 파일의 전체 경로를 적으세요")?;
    let file = Path::new(path);
    let found = file.is_absolute().then(|| of(file)).flatten();
    let file = crate::files::real(&found.ok_or_else(|| none(path))?);
    app.state::<crate::files::Picked>().allow(&file);
    Ok(file)
}

/// Does `what` of a draft (docs/DRAFT.md): the page checks it (src/shell/draft.ts), the way of writing one is given here.
fn draft(app: &AppHandle, what: &str, args: &Value) -> Result<Value, String> {
    check_lesson_on(app)?;
    let file = || {
        named(app, args, crate::lesson::draft_of, |path| {
            format!(
                "초안이 없습니다: {path}\ndraft.json이 든 폴더나 draft.json의 전체 경로를 적으세요"
            )
        })
    };
    if what != "guide" {
        let question = json!({ "ask": "draft", "what": what, "path": file()? });
        return ask_within(app, question, WAIT_LESSON).map(done);
    }
    let mut content = vec![json!({ "type": "text", "text": GUIDE })];
    if args.get("path").is_some_and(|path| !path.is_null()) {
        let text = std::fs::read(file()?).map_err(|e| format!("초안을 읽지 못했습니다: {e}"))?;
        let draft = crate::lesson::json_of(&text)
            .map_err(|e| format!("draft.json을 읽지 못했습니다: {e}"))?;
        content.push(json!({ "type": "text", "text": asked_in(&draft) }));
    }
    Ok(json!({ "content": content }))
}

/// What the user asked for in a draft: what it is about, and the notes left on its scenes.
fn asked_in(draft: &Value) -> String {
    let scenes = draft["scenes"].as_array().into_iter().flatten();
    let notes: Vec<Value> = scenes
        .filter(|scene| {
            scene["note"]
                .as_str()
                .is_some_and(|note| !note.trim().is_empty())
        })
        .map(|scene| json!({ "scene": scene["id"], "note": scene["note"] }))
        .collect();
    let asked = json!({ "title": draft["title"], "document": draft["document"], "about": draft["about"], "notes": notes });
    serde_json::to_string_pretty(&asked).unwrap_or_default()
}

/// Has the window's page do `what` of a lecture file (src/shell/lesson.ts), once
/// 환경 설정 lets it: the AI names the file, which the page may then read.
fn lesson(app: &AppHandle, what: &str, args: &Value) -> Result<Value, String> {
    check_lesson_on(app)?;
    let mut question = Value::Object(args.as_object().cloned().unwrap_or_default());
    question["ask"] = "lesson".into();
    question["what"] = what.into();
    if matches!(what, "check" | "play" | "make") {
        let lecture = named(app, args, crate::lesson::of, |path| {
            format!("강의 파일이 없습니다: {path}\nlesson.json이 든 폴더, lesson.json, .lecture 파일 가운데 하나의 전체 경로를 적으세요")
        })?;
        question["path"] = lecture.display().to_string().into();
    }
    ask_within(app, question, WAIT_LESSON).map(done)
}

fn picture(app: &AppHandle, now: &Value) -> Result<Value, String> {
    let rect: [f64; 4] =
        serde_json::from_value(now["rect"].clone()).map_err(|_| "보이는 문서가 없습니다")?;
    let window = app.get_webview_window(MAIN).ok_or("창이 없습니다")?;
    let png = crate::snapshot::png(&window, rect, 1.0)?;
    Ok(json!({ "type": "image", "data": crate::snapshot::base64(&png), "mimeType": "image/png" }))
}

/// A picture on the page shown, as the window's page tells (src/shell/mcp.ts).
#[derive(Deserialize)]
struct Shown {
    rect: [f64; 4],
    page: Option<u32>,
}

/// The text in the pictures the window's page found on screen (ocr.rs), put
/// in `now` with a word of what it is, or why it was not read; nothing when
/// none has text.
fn picture_text(app: &AppHandle, now: &mut Value) {
    let Some(now) = now.as_object_mut() else {
        return;
    };
    let pictures: Vec<Shown> = now
        .remove("pictures")
        .and_then(|p| serde_json::from_value(p).ok())
        .unwrap_or_default();
    let view: [f64; 2] = now
        .remove("view")
        .and_then(|v| serde_json::from_value(v).ok())
        .unwrap_or_default();
    if pictures.is_empty() {
        return;
    }
    let rects: Vec<[f64; 4]> = pictures.iter().map(|p| p.rect).collect();
    let read = app
        .get_webview_window(MAIN)
        .ok_or_else(|| "창이 없습니다".to_string())
        .and_then(|window| crate::ocr::read(&window, &rects, view));
    match read {
        Ok(texts) => {
            let found: Vec<Value> = pictures
                .iter()
                .zip(texts)
                .enumerate()
                .filter(|(_, (_, text))| !text.is_empty())
                .map(|(i, (p, text))| json!({ "picture": i + 1, "page": p.page, "text": text }))
                .collect();
            if !found.is_empty() {
                now.insert("picture_text".into(), found.into());
                now.insert("picture_text_note".into(), READ_IN_PICTURES.into());
            }
        }
        Err(why) => {
            now.insert("picture_text_error".into(), why.into());
        }
    }
}

/// A document's text: the window's page gives that of a PDF or HTML; a Markdown is read from its file.
fn read(app: &AppHandle, args: &Value) -> Result<Value, String> {
    let mut doc = ask(
        app,
        json!({ "ask": "read", "tab": args.get("tab"), "pages": args.get("pages") }),
    )?;
    if doc.get("raw") == Some(&Value::Bool(true)) {
        let path = doc["path"].as_str().ok_or("파일 경로가 없습니다")?;
        doc["text"] = text_of(Path::new(path))?.into();
    }
    if let Some(doc) = doc.as_object_mut() {
        doc.remove("raw");
    }
    part(&mut doc, args)?;
    Ok(done(doc))
}

fn text_of(path: &Path) -> Result<String, String> {
    std::fs::read_to_string(path).map_err(|e| match e.kind() {
        std::io::ErrorKind::InvalidData => "파일이 UTF-8이 아니어서 읽지 못했습니다. 사용자에게 다른 편집기에서 UTF-8로 저장해 달라고 하세요".into(),
        _ => format!("파일을 읽지 못했습니다: {e}"),
    })
}

/// Leaves of the text of `doc` the part `args` asks for, and where the next begins.
fn part(doc: &mut Value, args: &Value) -> Result<(), String> {
    let text = doc["text"].as_str().unwrap_or("").to_string();
    let offset = args.get("offset").and_then(Value::as_u64).unwrap_or(0) as usize;
    let limit = args
        .get("limit")
        .and_then(Value::as_u64)
        .map_or(LIMIT, |n| n as usize);
    if limit == 0 {
        return Err("limit은 1 이상으로 적으세요".into());
    }
    let total = text.chars().count();
    doc["text"] = text
        .chars()
        .skip(offset)
        .take(limit)
        .collect::<String>()
        .into();
    doc["total_chars"] = total.into();
    doc["offset"] = offset.into();
    let next = offset.saturating_add(limit);
    if next < total {
        doc["next_offset"] = next.into();
    }
    Ok(())
}

/// Asks the window's page about its tabs (src/shell/mcp.ts), which answers by mcp_answer.
fn ask(app: &AppHandle, question: Value) -> Result<Value, String> {
    ask_within(app, question, WAIT)
}

fn ask_within(app: &AppHandle, question: Value, wait: Duration) -> Result<Value, String> {
    let mcp = app.state::<Mcp>();
    let id = mcp.next.fetch_add(1, Ordering::SeqCst);
    let (sent, got) = mpsc::channel();
    mcp.asks.lock().unwrap().insert(id, sent);
    let mut question = question;
    question["id"] = id.into();
    let _awake = Awake::keep(app);
    let asked = app.emit_to(MAIN, "mcp-ask", question);
    let answer = asked.ok().and_then(|_| got.recv_timeout(wait).ok());
    mcp.asks.lock().unwrap().remove(&id);
    let answer = answer.ok_or("앱 창이 답하지 않았습니다")?;
    match answer.get("error").and_then(Value::as_str) {
        Some(error) => Err(error.to_string()),
        None => Ok(answer),
    }
}

/// The window's page answers question `id` (src/shell/mcp.ts).
#[tauri::command]
pub fn mcp_answer(app: AppHandle, id: u64, answer: Value) {
    if let Some(sent) = app.state::<Mcp>().asks.lock().unwrap().remove(&id) {
        let _ = sent.send(answer);
    }
}

// ---------- stdio ----------

/// `hossam-lecture-studio --mcp-stdio [port]`, with the key in LECTURE_STUDIO_MCP_KEY: carries an
/// AI's stdio to the app's server. It answers what it can itself, so the AI
/// connects even while the app is not running, and a tool then says so.
pub fn bridge(port: Option<u16>) {
    let port = port.unwrap_or(PORT);
    let key = std::env::var("LECTURE_STUDIO_MCP_KEY").unwrap_or_default();
    let stdout = std::io::stdout();
    for line in std::io::stdin().lock().lines().map_while(Result::ok) {
        let Ok(message) = serde_json::from_str::<Value>(&line) else {
            continue;
        };
        let reply = if message.get("method").and_then(Value::as_str) == Some("tools/call") {
            carried(&message, post(port, &key, &line))
        } else {
            answer(&message, |_, _| failed(OFF))
        };
        if let Some(reply) = reply {
            let mut out = stdout.lock();
            let _ = writeln!(out, "{reply}");
            let _ = out.flush();
        }
    }
}

/// The answer to `message` that the app's server gave with an HTTP status. One it
/// refused has no number of the request, which the AI would wait for: it is told
/// why under its own.
fn carried(message: &Value, given: Option<(u16, String)>) -> Option<Value> {
    let why = match given {
        Some((202, _)) => return None,
        Some((200, body)) => match serde_json::from_str(&body) {
            Ok(reply) => return Some(reply),
            Err(_) => OFF.to_string(),
        },
        Some((401, _)) => OTHER_KEY.to_string(),
        Some((status, _)) => format!(
            "Hossam Lecture Studio가 요청을 받지 않았습니다({status}). 앱을 다시 켜고 부르세요."
        ),
        None => OFF.to_string(),
    };
    answer(message, |_, _| failed(&why))
}

/// One message to the app's server, and the status and body of its answer; none when there is no server.
fn post(port: u16, key: &str, body: &str) -> Option<(u16, String)> {
    let address = SocketAddr::from((Ipv4Addr::LOCALHOST, port));
    let mut stream = TcpStream::connect_timeout(&address, Duration::from_secs(2)).ok()?;
    let _ = stream.set_read_timeout(Some(WAIT_LESSON + Duration::from_secs(5)));
    write!(
        stream,
        "POST /mcp HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer {key}\r\nContent-Type: application/json\r\nAccept: application/json, text/event-stream\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
        body.len()
    )
    .ok()?;
    let mut text = String::new();
    stream.read_to_string(&mut text).ok()?;
    let (head, body) = text.split_once("\r\n\r\n")?;
    let status = head.split_whitespace().nth(1)?.parse().ok()?;
    Some((status, body.to_string()))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_server_turned_off_leaves_its_port_at_once() {
        let listener = listen(0).unwrap();
        let port = listener.local_addr().unwrap().port();
        Listening::start(listener, |_| ()).end();
        assert!(listen(port).is_ok());
    }

    #[test]
    fn a_notification_has_no_answer() {
        assert!(answer(
            &json!({ "jsonrpc": "2.0", "method": "notifications/initialized" }),
            |_, _| json!({})
        )
        .is_none());
    }

    #[test]
    fn initialize_takes_the_version_asked_when_known() {
        let asked = json!({ "jsonrpc": "2.0", "id": 1, "method": "initialize", "params": { "protocolVersion": "2025-03-26" } });
        assert_eq!(
            answer(&asked, |_, _| json!({})).unwrap()["result"]["protocolVersion"],
            "2025-03-26"
        );
        let other = json!({ "jsonrpc": "2.0", "id": 1, "method": "initialize", "params": { "protocolVersion": "1999-01-01" } });
        assert_eq!(
            answer(&other, |_, _| json!({})).unwrap()["result"]["protocolVersion"],
            VERSIONS[0]
        );
    }

    #[test]
    fn only_turning_the_page_and_drawing_change_the_screen() {
        let listed = answer(
            &json!({ "jsonrpc": "2.0", "id": 2, "method": "tools/list" }),
            |_, _| json!({}),
        )
        .unwrap();
        let tools = listed["result"]["tools"].as_array().unwrap();
        assert_eq!(tools.len(), 19);
        let changing = [
            "viewer_go",
            "viewer_draw",
            "viewer_erase",
            "viewer_draw_stop",
            "lesson_play",
            "lesson_stop",
            "lesson_make",
            "draft_open",
            "draft_make",
        ];
        assert!(tools
            .iter()
            .all(|tool| (tool["annotations"]["readOnlyHint"] == true)
                != changing.contains(&tool["name"].as_str().unwrap())));
    }

    #[test]
    fn gives_what_the_user_asked_for_in_a_draft() {
        let draft = json!({ "title": "강의", "about": { "topic": "주제" }, "scenes": [
            { "id": "s1", "note": " " }, { "id": "s2", "note": "더 짧게" }, 3
        ] });
        let asked: Value = serde_json::from_str(&asked_in(&draft)).unwrap();
        assert_eq!(asked["about"]["topic"], "주제");
        assert_eq!(
            asked["notes"],
            json!([{ "scene": "s2", "note": "더 짧게" }])
        );
        assert_eq!(
            serde_json::from_str::<Value>(&asked_in(&json!([]))).unwrap()["notes"],
            json!([])
        );
    }

    #[test]
    fn a_tool_without_the_app_says_so() {
        let asked = json!({ "jsonrpc": "2.0", "id": 3, "method": "tools/call", "params": { "name": "viewer_now" } });
        let reply = answer(&asked, |_, _| failed(OFF)).unwrap();
        assert_eq!(reply["result"]["isError"], true);
        assert_eq!(reply["result"]["content"][0]["text"], OFF);
    }

    #[test]
    fn a_refused_call_is_answered_under_its_own_number() {
        let asked = json!({ "jsonrpc": "2.0", "id": 7, "method": "tools/call", "params": { "name": "viewer_now" } });
        let refused = rpc_error(Value::Null, -32001, "x").to_string();
        for (given, told) in [
            (Some((401, refused.clone())), OTHER_KEY),
            (Some((400, refused)), "(400)"),
            (Some((200, "<html>".into())), OFF),
            (None, OFF),
        ] {
            let reply = carried(&asked, given).unwrap();
            assert_eq!(reply["id"], 7);
            assert_eq!(reply["result"]["isError"], true);
            let text = reply["result"]["content"][0]["text"].as_str().unwrap();
            assert!(text.contains(told));
        }
        let reply = json!({ "jsonrpc": "2.0", "id": 7, "result": {} });
        let given = Some((200, reply.to_string()));
        assert_eq!(carried(&asked, given), Some(reply));
        assert_eq!(carried(&asked, Some((202, String::new()))), None);
    }

    #[test]
    fn the_bridge_reads_the_status_of_the_server() {
        let listener = listen(0).unwrap();
        listener.set_nonblocking(false).unwrap();
        let port = listener.local_addr().unwrap().port();
        let server = std::thread::spawn(move || {
            let (stream, _) = listener.accept().unwrap();
            let request = read_request(&stream).unwrap();
            respond(stream, "401 Unauthorized", Some(&json!({ "id": null })));
            request.headers["authorization"].clone()
        });
        let given = post(port, "key", "{}");
        assert_eq!(given, Some((401, r#"{"id":null}"#.into())));
        assert_eq!(server.join().unwrap(), "Bearer key");
    }

    #[test]
    fn a_port_in_use_says_so() {
        let first = listen(0).unwrap();
        let port = first.local_addr().unwrap().port();
        let why = listen(port).unwrap_err();
        assert!(why.contains(&port.to_string()) && why.contains("쓰고 있어"));
    }

    #[test]
    fn a_long_text_is_given_in_parts_that_go_on() {
        let given = |args: Value| {
            let mut doc = json!({ "text": "가나다라" });
            part(&mut doc, &args).map(|_| doc)
        };
        let first = given(json!({ "limit": 3 })).unwrap();
        assert_eq!(first["text"], "가나다");
        assert_eq!(first["next_offset"], 3);
        let rest = given(json!({ "offset": 3, "limit": u64::MAX })).unwrap();
        assert_eq!(rest["text"], "라");
        assert!(rest.get("next_offset").is_none());
        assert!(given(json!({ "limit": 0 })).is_err());
    }

    #[test]
    fn a_markdown_not_in_utf8_says_why() {
        let path = std::env::temp_dir().join(format!("hv-mcp-{}.md", std::process::id()));
        std::fs::write(&path, [0xb0, 0xa1]).unwrap(); // 가 in CP949
        let why = text_of(&path).unwrap_err();
        std::fs::remove_file(&path).unwrap();
        assert!(why.contains("UTF-8"));
    }
}
