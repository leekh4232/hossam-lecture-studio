//! Slidev decks from their Markdown (DESIGN 「Slidev」 md 원본, 「Slidev 실행
//! 환경」): the Node and the Slidev of this computer, found as Open with Slidev
//! finds them, or those the app installs in its data folder when there are
//! none, run a Slidev server for the deck on a free port from 3030, which
//! the tab shows in a frame (src/html/entry.ts). Its pages are of another
//! origin than the app's, so they have neither its commands nor its data, and
//! they take the app's bridge first (slidev-hook.cjs). A server the app
//! started ends with its tab, or with the app; no other process is touched.

use std::collections::{HashMap, HashSet};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{Ipv4Addr, Ipv6Addr, SocketAddr, TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, Instant};

use serde::Serialize;
use serde_json::Value;
use sha2::{Digest, Sha256};
use tauri::{AppHandle, Emitter, Manager};

use crate::files::{plain, Picked};
use crate::store::Store;

/// The Node Slidev 53 needs (its `engines`, DESIGN 「찾기 규칙」).
const NODE_LEAST: (u32, u32, u32) = (22, 22, 0);
/// The Node the app installs when it finds none good enough (DESIGN 「설치할 것」).
const NODE_VERSION: &str = "v26.15.1";
/// The Slidev the app installs, fixed by its lock (DESIGN 「받은 파일 검증」).
const SLIDEV_PACKAGE: &str = include_str!("../slidev-runtime/package.json");
const SLIDEV_LOCK: &str = include_str!("../slidev-runtime/package-lock.json");
const HOOK: &str = include_str!("slidev-hook.cjs");
/// The first port tried, as Open with Slidev's `openWithSlidev.port`.
const FIRST_PORT: u16 = 3030;
/// How long a server may take to answer: the first run of a deck has Vite pre-bundle its dependencies.
const START_WAIT: Duration = Duration::from_secs(180);

/// The servers the app started, by the ids their tabs gave them.
#[derive(Default)]
pub struct Servers {
    running: Mutex<HashMap<String, Server>>,
    /// The ids of the tabs gone, for which none starts any more.
    closed: Mutex<HashSet<String>>,
    /// The port each tab's server had last, also one that ended: the page left
    /// in the tab goes on asking it, and would show another deck that had it.
    ports: Mutex<HashMap<String, u16>>,
}

struct Server {
    child: Child,
    port: u16,
}

/// What runs a deck: a Node good enough and the folder of a `@slidev/cli`, or what is missing.
#[derive(Serialize, Clone)]
pub struct Found {
    node: Option<PathBuf>,
    cli: Option<PathBuf>,
    /// Where the app puts what it installs, for the question before it does.
    install_to: PathBuf,
    /// The deck's folder, and whether the user let the decks of it run.
    folder: PathBuf,
    allowed: bool,
}

/// The PATH of a program run from Finder lacks what a login shell adds
/// (Homebrew, nvm); the login shell's PATH and the usual places are added to it.
pub(crate) fn search_path() -> &'static String {
    static PATH: OnceLock<String> = OnceLock::new();
    PATH.get_or_init(|| {
        let mut parts: Vec<String> = std::env::var("PATH")
            .unwrap_or_default()
            .split(if cfg!(windows) { ';' } else { ':' })
            .map(str::to_string)
            .collect();
        #[cfg(not(windows))]
        {
            let shell = std::env::var("SHELL").unwrap_or_else(|_| "/bin/zsh".into());
            if let Some(out) = output(Command::new(shell).args(["-l", "-c", "printf %s \"$PATH\""]))
            {
                parts.splice(0..0, out.split(':').map(str::to_string));
            }
            parts.extend(["/opt/homebrew/bin", "/usr/local/bin"].map(String::from));
        }
        let mut seen = std::collections::HashSet::new();
        parts.retain(|part| !part.is_empty() && seen.insert(part.clone()));
        parts.join(if cfg!(windows) { ";" } else { ":" })
    })
}

/// A command's standard output when it ends well, waited for at most 20 s.
pub(crate) fn output(command: &mut Command) -> Option<String> {
    let mut out = String::new();
    ends_well(command.stdout(Stdio::piped()))?
        .stdout?
        .read_to_string(&mut out)
        .ok()?;
    Some(out.trim().to_string())
}

/// Runs a command, waited for at most 20 s; none when it does not end well.
pub(crate) fn ends_well(command: &mut Command) -> Option<Child> {
    let mut child = quiet(command)
        .stdin(Stdio::null())
        .stderr(Stdio::null())
        .spawn()
        .ok()?;
    let started = Instant::now();
    loop {
        if let Some(status) = child.try_wait().ok()? {
            return status.success().then_some(child);
        }
        if started.elapsed() > Duration::from_secs(20) {
            let _ = child.kill();
            return None;
        }
        std::thread::sleep(Duration::from_millis(50));
    }
}

/// No console window for a program run on Windows.
fn quiet(command: &mut Command) -> &mut Command {
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        command.creation_flags(0x0800_0000); // CREATE_NO_WINDOW
    }
    command
}

/// The program `name` in the search path (`which`, or `where` on Windows).
fn in_path(name: &str) -> Vec<PathBuf> {
    let finder = if cfg!(windows) { "where" } else { "which" };
    output(Command::new(finder).arg(name).env("PATH", search_path()))
        .map(|out| out.lines().map(|line| PathBuf::from(line.trim())).collect())
        .unwrap_or_default()
}

fn version_of(node: &Path) -> Option<(u32, u32, u32)> {
    let out = output(Command::new(node).arg("-v"))?;
    let mut parts = out
        .trim_start_matches('v')
        .split('.')
        .map(|p| p.parse().ok());
    Some((parts.next()??, parts.next()??, parts.next()??))
}

/// The app's own Node folder and program, where it installs one.
fn own_node(data: &Path) -> (PathBuf, PathBuf) {
    let dir = data.join("runtime").join(format!("node-{NODE_VERSION}"));
    let program = if cfg!(windows) {
        dir.join("node.exe")
    } else {
        dir.join("bin").join("node")
    };
    (dir, program)
}

/// A Node of this computer good enough for Slidev, else the app's own.
fn find_node(data: &Path) -> Option<PathBuf> {
    let name = if cfg!(windows) { "node.exe" } else { "node" };
    in_path(name)
        .into_iter()
        .chain([own_node(data).1])
        .find(|node| node.is_file() && version_of(node).is_some_and(|v| v >= NODE_LEAST))
}

/// A folder of `@slidev/cli` that runs: `bin/slidev.mjs` and `dist/index.mjs` (Open with Slidev's slidevPkgOk).
fn cli_ok(dir: &Path) -> bool {
    dir.join("bin").join("slidev.mjs").is_file() && dir.join("dist").join("index.mjs").is_file()
}

/// The `@slidev/cli` for the deck in `folder`, in Open with Slidev's order:
/// a project's own above the deck, the global one of npm, the one of `slidev`
/// in the search path, the app's own. Which one it was is not kept: one that
/// came with a deck would run for the others too.
fn find_cli(folder: &Path, node: Option<&Path>, store: &Store) -> Option<PathBuf> {
    let local = folder
        .ancestors()
        .map(|dir| dir.join("node_modules").join("@slidev").join("cli"))
        .find(|dir| cli_ok(dir));
    let global = || {
        let npm = npm_of(node?)?;
        let root = output(
            Command::new(node?)
                .arg(npm)
                .args(["root", "-g"])
                .env("PATH", search_path()),
        )?;
        Some(
            PathBuf::from(root.lines().last()?)
                .join("@slidev")
                .join("cli"),
        )
    };
    let from_path = || {
        in_path(if cfg!(windows) {
            "slidev.cmd"
        } else {
            "slidev"
        })
        .into_iter()
        .flat_map(|line| {
            let real = line.canonicalize().unwrap_or(line.clone());
            [
                real.parent().and_then(Path::parent).map(Path::to_path_buf),
                line.parent()
                    .map(|dir| dir.join("node_modules").join("@slidev").join("cli")),
            ]
        })
        .flatten()
        .find(|dir| cli_ok(dir))
    };
    let own = store
        .root()
        .join("slidev")
        .join("node_modules")
        .join("@slidev")
        .join("cli");
    local
        .or_else(|| global().filter(|dir| cli_ok(dir)))
        .or_else(from_path)
        .or_else(|| cli_ok(&own).then_some(own))
}

/// npm's own script, run by `node` itself, as its `npm` in the search path
/// needs `node` there too: beside the Node, where its links lead or where they
/// are (Homebrew keeps npm out of the folder of the Node itself), else the one
/// of the search path.
fn npm_of(node: &Path) -> Option<PathBuf> {
    npm_beside(node).or_else(|| {
        in_path("npm")
            .iter()
            .filter_map(|npm| npm.canonicalize().ok())
            .find(|npm| npm.ends_with("npm-cli.js"))
            .map(|npm| plain(&npm))
    })
}

fn npm_beside(node: &Path) -> Option<PathBuf> {
    let real = plain(&node.canonicalize().ok()?);
    let folders = [real.parent()?, node.parent()?];
    let mut npm = folders.iter().flat_map(|dir| {
        ["../lib", "../libexec/lib", ""]
            .map(|lib| dir.join(lib).join("node_modules/npm/bin/npm-cli.js"))
    });
    npm.find(|file| file.is_file())
}

fn find(store: &Store, folder: &Path) -> Found {
    let node = find_node(store.root());
    let cli = find_cli(folder, node.as_deref(), store);
    Found {
        node,
        cli,
        install_to: store.root().to_path_buf(),
        folder: folder.to_path_buf(),
        allowed: lets(store, folder),
    }
}

/// The folders whose decks the user let run in a tab, kept between runs and
/// shown in 환경 설정 (src/platform/options.ts).
const FOLDERS: &str = "slidevFolders";
/// The error of a deck whose code the user has not let run (src/slidev/leave.ts).
pub const ASKS: &str = "asks:run";

/// Whether the user let the decks of `folder` itself run, not of one above it.
fn lets(store: &Store, folder: &Path) -> bool {
    kept_folders(store).contains(&folder.to_string_lossy().into())
}

fn kept_folders(store: &Store) -> Vec<Value> {
    match store.app(FOLDERS) {
        Some(Value::Array(folders)) => folders,
        _ => Vec::new(),
    }
}

/// Keeps the user's leave for the decks of `folder`.
fn let_run(store: &Store, folder: &Path) -> Result<(), String> {
    if lets(store, folder) {
        return Ok(());
    }
    let mut folders = kept_folders(store);
    folders.push(folder.to_string_lossy().into());
    store.put_app(FOLDERS, folders.into())
}

/// What runs the deck at `path`, one the user picked; what is missing the app may install (slidev_install).
#[tauri::command]
pub async fn slidev_find(app: AppHandle, path: PathBuf) -> Result<Found, String> {
    tauri::async_runtime::spawn_blocking(move || {
        app.state::<Picked>().check(&app.state::<Store>(), &path)?;
        let file = path.canonicalize().map_err(|e| e.to_string())?;
        let folder = file.parent().ok_or("no folder")?;
        Ok(find(&app.state::<Store>(), folder))
    })
    .await
    .map_err(|e| e.to_string())?
}

/// A port of this computer no server listens on, from `from` up and none of
/// `taken`, on both addresses `localhost` may be.
fn free_port(from: u16, taken: &[u16]) -> Option<u16> {
    let free = |address: SocketAddr| {
        !matches!(TcpListener::bind(address), Err(e) if e.kind() == std::io::ErrorKind::AddrInUse)
            // one that listens on every address leaves this one to be taken too
            && TcpStream::connect_timeout(&address, Duration::from_millis(100)).is_err()
    };
    (from..FIRST_PORT + 200)
        .find(|port| !taken.contains(port) && local(*port).into_iter().all(free))
}

/// Both addresses `localhost` may be.
fn local(port: u16) -> [SocketAddr; 2] {
    [
        SocketAddr::from((Ipv4Addr::LOCALHOST, port)),
        SocketAddr::from((Ipv6Addr::LOCALHOST, port)),
    ]
}

/// Whether the server `id` answers the deck's page on `port`: it says so by
/// its hook, and another program's there does not.
fn answers(port: u16, id: &str) -> bool {
    local(port).iter().any(|address| {
        let Ok(mut stream) = TcpStream::connect_timeout(address, Duration::from_millis(500)) else {
            return false;
        };
        let _ = stream.set_read_timeout(Some(Duration::from_secs(5)));
        let asked =
            stream.write_all(b"GET / HTTP/1.0\r\nHost: localhost\r\nAccept: text/html\r\n\r\n");
        let mut head = BufReader::new(stream)
            .lines()
            .map_while(Result::ok)
            .take_while(|line| !line.is_empty());
        asked.is_ok()
            && head
                .next()
                .is_some_and(|line| line.split_whitespace().nth(1) == Some("200"))
            && head.any(|line| {
                line.split_once(':').is_some_and(|(name, value)| {
                    name.eq_ignore_ascii_case("hv-server") && value.trim() == id
                })
            })
    })
}

/// The hook the server is started with: the bridge, then slidev-hook.cjs.
fn hook_file(data: &Path) -> Result<PathBuf, String> {
    let file = data.join("slidev-hook.cjs");
    let bridge = serde_json::to_string(crate::html::BRIDGE).map_err(|e| e.to_string())?;
    let text = format!("const HV_BRIDGE = {bridge};\n{HOOK}");
    if std::fs::read_to_string(&file).ok().as_deref() != Some(text.as_str()) {
        std::fs::create_dir_all(data).map_err(|e| e.to_string())?;
        std::fs::write(&file, text).map_err(|e| e.to_string())?;
    }
    Ok(file)
}

/// The last lines a server wrote, said when it ends before it answers.
fn tail(lines: &Mutex<Vec<String>>) -> String {
    let lines = lines.lock().unwrap();
    lines[lines.len().saturating_sub(12)..].join("\n")
}

/// Starts a Slidev server `id` for the deck at `path`, one the user picked,
/// and waits for it to answer, giving the address the tab shows. What is
/// missing to run it is an error that starts with `missing:`. The tab may
/// stop it by its id while it starts. The deck's code runs with it, so only
/// in a folder the user let, now with `allowed` or before.
#[tauri::command]
pub async fn slidev_start(
    app: AppHandle,
    path: PathBuf,
    id: String,
    allowed: bool,
) -> Result<String, String> {
    tauri::async_runtime::spawn_blocking(move || {
        let store = app.state::<Store>();
        app.state::<Picked>().check(&store, &path)?;
        let file = path.canonicalize().map_err(|e| e.to_string())?;
        let folder = file.parent().ok_or("no folder")?;
        if allowed {
            let_run(&store, folder)?;
        }
        if !lets(&store, folder) {
            return Err(ASKS.into());
        }
        start(&app, &path, id, false)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// The server of a tab's deck, or of a `lecture`'s (lesson/stage.rs), whose
/// pages are kept from the web. The caller has the user's leave to run it.
pub fn start(app: &AppHandle, path: &Path, id: String, lecture: bool) -> Result<String, String> {
    let store = app.state::<Store>();
    app.state::<Picked>().check(&store, path)?;
    let file = path.canonicalize().map_err(|e| e.to_string())?;
    let folder = file.parent().ok_or("no folder")?;
    let found = find(&store, folder);
    let (Some(node), Some(cli)) = (found.node, found.cli) else {
        return Err("missing: Node.js 또는 Slidev".into());
    };
    // a tab starting its deck again lets go of the server it had
    end(app, &id);
    let hook = hook_file(store.root())?;
    let name = file.file_name().ok_or("no name")?;
    let command = |port: u16| {
        let mut command = Command::new(&node);
        command
            .arg("--require")
            .arg(&hook)
            .arg(plain(&cli).join("bin").join("slidev.mjs"))
            .arg(name)
            .args(["--port", &port.to_string()])
            .current_dir(plain(folder))
            .env("PATH", search_path())
            .env("HV_SLIDEV_PORT", port.to_string())
            .env("HV_SLIDEV_ID", &id)
            .env("NO_COLOR", "1")
            .stdin(Stdio::null())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        if lecture {
            let csp = crate::html::csp_offline();
            // Vite tells the page of changes by a WebSocket
            let own = format!("connect-src 'self' ws://localhost:{port}");
            command.env("HV_CSP", csp.replace("connect-src 'self'", &own));
        }
        // its own process group, so it ends with whatever it started
        #[cfg(unix)]
        std::os::unix::process::CommandExt::process_group(&mut command, 0);
        command
    };
    let mut from = FIRST_PORT;
    loop {
        let (port, said) = {
            // held until the server is there with its port, which the decks
            // opened with this one then leave to it
            let state = app.state::<Servers>().inner();
            let mut servers = state.running.lock().unwrap();
            // its tab went while the app looked for what runs it, or while it started
            let gone = state.closed.lock().unwrap().contains(&id);
            if gone || from > FIRST_PORT && !servers.contains_key(&id) {
                return Err("closed".into());
            }
            let mut ports = state.ports.lock().unwrap();
            let taken = ports_of_others(&ports, &id);
            let port = free_port(from, &taken).ok_or("빈 포트를 찾지 못했습니다")?;
            let mut child = quiet(&mut command(port))
                .spawn()
                .map_err(|e| e.to_string())?;
            #[cfg(windows)]
            end_with_app(&child);
            let said = said_by(&mut child);
            servers.insert(id.clone(), Server { child, port });
            ports.insert(id.clone(), port);
            (port, said)
        };
        if let Some(url) = answered(app, &id, port, &said)? {
            if !lecture {
                watch(app.clone(), id, port, said);
            }
            return Ok(url);
        }
        // another program took the port first
        from = port + 1;
    }
}

/// A server that ended by itself, told to its tab (src/html/entry.ts).
#[derive(Clone, Serialize)]
struct Ended {
    id: String,
    said: String,
}

/// Tells the tab of the server `id` on `port` when it ends by itself, as
/// Slidev does at a theme it does not find once the deck changed.
fn watch(app: AppHandle, id: String, port: u16, lines: Arc<Mutex<Vec<String>>>) {
    std::thread::spawn(move || loop {
        std::thread::sleep(Duration::from_secs(1));
        {
            let mut servers = app.state::<Servers>().inner().running.lock().unwrap();
            // stopped by its tab, or another in its place
            let Some(server) = servers.get_mut(&id).filter(|server| server.port == port) else {
                return;
            };
            if !matches!(server.child.try_wait(), Ok(Some(_))) {
                continue;
            }
            servers.remove(&id);
        }
        let said = tail(&lines);
        let _ = app.emit("slidev-ended", Ended { id, said });
        return;
    });
}

/// The last lines `child` writes, as they come.
fn said_by(child: &mut Child) -> Arc<Mutex<Vec<String>>> {
    let said = Arc::new(Mutex::new(Vec::new()));
    for out in [
        child
            .stdout
            .take()
            .map(|o| Box::new(o) as Box<dyn Read + Send>),
        child
            .stderr
            .take()
            .map(|e| Box::new(e) as Box<dyn Read + Send>),
    ]
    .into_iter()
    .flatten()
    {
        let said = said.clone();
        std::thread::spawn(move || {
            for line in BufReader::new(out).lines().map_while(Result::ok) {
                let mut said = said.lock().unwrap();
                said.push(line);
                let over = said.len().saturating_sub(200);
                said.drain(..over);
            }
        });
    }
    said
}

/// Waits for the server `id` to answer on `port` and gives its address, or
/// none when it ended as another program has the port.
fn answered(
    app: &AppHandle,
    id: &str,
    port: u16,
    said: &Mutex<Vec<String>>,
) -> Result<Option<String>, String> {
    let servers = app.state::<Servers>();
    let started = Instant::now();
    loop {
        let ended = match servers.running.lock().unwrap().get_mut(id) {
            // stopped while it started, as its tab closed
            None => return Err("closed".into()),
            Some(server) => server.child.try_wait().ok().flatten(),
        };
        if let Some(status) = ended {
            // what it wrote last may still be on its way
            std::thread::sleep(Duration::from_millis(100));
            let said = tail(said);
            if said.contains("already in use") {
                return Ok(None);
            }
            servers.running.lock().unwrap().remove(id);
            return Err(format!("Slidev가 끝났습니다({status}).\n{said}"));
        }
        if answers(port, id) {
            return Ok(Some(format!("http://localhost:{port}/")));
        }
        if started.elapsed() > START_WAIT {
            stop(app, id);
            return Err(format!(
                "Slidev가 {}초 안에 답하지 않았습니다.\n{}",
                START_WAIT.as_secs(),
                tail(said)
            ));
        }
        std::thread::sleep(Duration::from_millis(300));
    }
}

/// Ends the server `id` for good, whose page is gone: its port is free again.
pub fn stop(app: &AppHandle, id: &str) {
    end(app, id);
    app.state::<Servers>().ports.lock().unwrap().remove(id);
}

/// The ports the tabs other than `id` have or had last.
fn ports_of_others(ports: &HashMap<String, u16>, id: &str) -> Vec<u16> {
    let others = ports.iter().filter(|(tab, _)| *tab != id);
    others.map(|(_, port)| *port).collect()
}

/// Ends the server `id` the app started, with what it started.
fn end(app: &AppHandle, id: &str) {
    let servers = app.state::<Servers>();
    let Some(Server { mut child, .. }) = servers.running.lock().unwrap().remove(id) else {
        return;
    };
    #[cfg(unix)]
    {
        // the group of the server, which is its own id
        let _ = Command::new("kill")
            .args(["-TERM", &format!("-{}", child.id())])
            .status();
    }
    #[cfg(windows)]
    {
        let _ = quiet(Command::new("taskkill").args(["/PID", &child.id().to_string(), "/T", "/F"]))
            .status();
    }
    let _ = child.kill();
    let _ = child.wait();
}

/// Ends the server of a tab closing or showing another document, also one that starts yet.
#[tauri::command]
pub fn slidev_stop(app: AppHandle, id: String) {
    let servers = app.state::<Servers>();
    servers.closed.lock().unwrap().insert(id.clone());
    stop(&app, &id);
}

/// Ends every server the app started, as it quits.
pub fn stop_all(app: &AppHandle) {
    let ids: Vec<String> = app
        .state::<Servers>()
        .running
        .lock()
        .unwrap()
        .keys()
        .cloned()
        .collect();
    for id in ids {
        stop(app, &id);
    }
}

// ---------- servers left by an app cut off ----------

/// Ends the servers an app cut off (killed, or crashed) left running, as the
/// app starts. Windows has none: there they end with the app (`end_with_app`).
#[cfg(unix)]
pub fn end_left(root: &Path) {
    let hook = root.join("slidev-hook.cjs").display().to_string();
    std::thread::spawn(move || {
        // not by `output`, which reads only at the end: this is more than a pipe holds
        let listed = Command::new("ps")
            .args(["-axww", "-o", "pid=,ppid=,pgid=,command="])
            .output();
        let Ok(listed) = listed else { return };
        for id in left_of(&String::from_utf8_lossy(&listed.stdout), &hook) {
            let _ = Command::new("kill")
                .args(["-TERM", &format!("-{id}")])
                .status();
        }
    });
}

/// The servers in what `ps` lists that an app now gone started: Slidev run
/// with `hook`, the file of this app's own data folder that only `start` gives
/// to a server, at the head of its group as `start` makes it, and whose parent
/// is gone (launchd, 1, has it). One the user started has no such file, and
/// one of an app still running has its parent.
#[cfg(unix)]
fn left_of(listed: &str, hook: &str) -> Vec<u32> {
    let ours = format!(" --require {hook} ");
    let server = |line: &str| {
        let mut parts = line.split_whitespace();
        let mut number = || parts.next()?.parse::<u32>().ok();
        let (id, parent, group) = (number()?, number()?, number()?);
        let run = line.contains(&ours) && line.contains("/bin/slidev.mjs ");
        (run && parent == 1 && group == id).then_some(id)
    };
    listed.lines().filter_map(server).collect()
}

/// Puts a server in the app's job, which Windows ends with all in it once the
/// app is gone, however it went.
#[cfg(windows)]
fn end_with_app(child: &Child) {
    use std::os::windows::io::AsRawHandle;
    use windows::Win32::Foundation::HANDLE;
    use windows::Win32::System::JobObjects::{
        AssignProcessToJobObject, CreateJobObjectW, JobObjectExtendedLimitInformation,
        SetInformationJobObject, JOBOBJECT_EXTENDED_LIMIT_INFORMATION,
        JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
    };

    // its handle stays open as long as the app runs
    static JOB: OnceLock<Option<usize>> = OnceLock::new();
    let job = JOB.get_or_init(|| unsafe {
        let job = CreateJobObjectW(None, windows::core::PCWSTR::null()).ok()?;
        let mut limit = JOBOBJECT_EXTENDED_LIMIT_INFORMATION::default();
        limit.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        SetInformationJobObject(
            job,
            JobObjectExtendedLimitInformation,
            std::ptr::from_ref(&limit).cast(),
            size_of_val(&limit) as u32,
        )
        .ok()?;
        Some(job.0 as usize)
    });
    let put = job.map(|job| unsafe {
        AssignProcessToJobObject(HANDLE(job as *mut _), HANDLE(child.as_raw_handle()))
    });
    if !matches!(put, Some(Ok(()))) {
        eprintln!("the Slidev server may outlive an app cut off: {put:?}");
    }
}

// ---------- installing ----------

/// A step of the install the tab shows.
fn said(app: &AppHandle, step: &str) {
    let _ = app.emit("slidev-install", step);
}

/// Runs `command`, which says what failed when it does.
fn run(command: &mut Command, what: &str) -> Result<(), String> {
    let out = quiet(command)
        .stdin(Stdio::null())
        .output()
        .map_err(|e| format!("{what}: {e}"))?;
    if out.status.success() {
        return Ok(());
    }
    let text = String::from_utf8_lossy(&out.stderr);
    let lines: Vec<&str> = text.lines().collect();
    Err(format!(
        "{what}: {}\n{}",
        out.status,
        lines[lines.len().saturating_sub(12)..].join("\n")
    ))
}

/// Downloads `url` to `to` with the system's curl (macOS, Windows 10 and later).
fn download(url: &str, to: &Path) -> Result<(), String> {
    run(
        Command::new(if cfg!(windows) { "curl.exe" } else { "curl" })
            .args([
                "--fail",
                "--location",
                "--silent",
                "--show-error",
                "--output",
            ])
            .arg(to)
            .arg(url),
        &format!("받기 실패 {url}"),
    )
}

/// Installs in the app's data folder what is missing to run Slidev (DESIGN
/// 「설치」): Node from nodejs.org, its SHA-256 checked against the release's
/// SHASUMS256.txt, and Slidev by `npm ci` from the lock the app carries. Each
/// goes to its place only once whole; a failed one leaves nothing behind.
#[tauri::command]
pub async fn slidev_install(app: AppHandle) -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(move || install(&app))
        .await
        .map_err(|e| e.to_string())?
}

/// One install at a time, as they share a folder: another tab's waits, and
/// then finds what the first one put there.
static INSTALLING: Mutex<()> = Mutex::new(());

fn install(app: &AppHandle) -> Result<(), String> {
    let _one = INSTALLING.lock().unwrap_or_else(|gone| gone.into_inner());
    let data = app.state::<Store>().root().to_path_buf();
    let work = data.join("slidev-install");
    let _ = std::fs::remove_dir_all(&work);
    std::fs::create_dir_all(&work).map_err(|e| e.to_string())?;
    let done = install_in(app, &data, &work);
    let _ = std::fs::remove_dir_all(&work);
    done
}

fn install_in(app: &AppHandle, data: &Path, work: &Path) -> Result<(), String> {
    let node = match find_node(data) {
        Some(node) => node,
        None => install_node(app, data, work)?,
    };
    let own = data.join("slidev");
    if cli_ok(&own.join("node_modules").join("@slidev").join("cli")) {
        return Ok(());
    }
    let npm = npm_of(&node).ok_or("npm을 찾지 못했습니다")?;
    said(app, "Slidev 받는 중(npm ci)");
    let staged = work.join("slidev");
    std::fs::create_dir_all(&staged).map_err(|e| e.to_string())?;
    std::fs::write(staged.join("package.json"), SLIDEV_PACKAGE).map_err(|e| e.to_string())?;
    std::fs::write(staged.join("package-lock.json"), SLIDEV_LOCK).map_err(|e| e.to_string())?;
    let node_dir = node.parent().ok_or("no folder")?;
    let path = format!(
        "{}{}{}",
        node_dir.display(),
        if cfg!(windows) { ";" } else { ":" },
        search_path()
    );
    run(
        Command::new(&node)
            .arg(npm)
            .args(["ci", "--no-audit", "--no-fund", "--prefix"])
            .arg(&staged)
            .current_dir(&staged)
            .env("PATH", path),
        "npm ci",
    )?;
    let _ = std::fs::remove_dir_all(&own);
    std::fs::rename(&staged, &own).map_err(|e| e.to_string())?;
    said(app, "설치 끝");
    Ok(())
}

/// Node's release for this computer, checked and put in the app's runtime folder.
fn install_node(app: &AppHandle, data: &Path, work: &Path) -> Result<PathBuf, String> {
    let name = if cfg!(windows) {
        format!("node-{NODE_VERSION}-win-x64.zip")
    } else {
        format!("node-{NODE_VERSION}-darwin-arm64.tar.xz")
    };
    let base = format!("https://nodejs.org/dist/{NODE_VERSION}");
    said(app, "Node.js 받는 중");
    let archive = work.join(&name);
    download(&format!("{base}/{name}"), &archive)?;
    let sums = work.join("SHASUMS256.txt");
    download(&format!("{base}/SHASUMS256.txt"), &sums)?;
    said(app, "Node.js 확인 중(SHA-256)");
    let listed = std::fs::read_to_string(&sums)
        .map_err(|e| e.to_string())?
        .lines()
        .find_map(|line| line.strip_suffix(&format!("  {name}")).map(str::to_string))
        .ok_or("SHASUMS256.txt에 받은 파일이 없습니다")?;
    let bytes = std::fs::read(&archive).map_err(|e| e.to_string())?;
    let got: String = Sha256::digest(bytes)
        .iter()
        .map(|b| format!("{b:02x}"))
        .collect();
    if got != listed {
        return Err(format!("받은 Node.js의 SHA-256이 맞지 않습니다: {got}"));
    }
    said(app, "Node.js 푸는 중");
    run(
        Command::new("tar")
            .arg("-xf")
            .arg(&archive)
            .arg("-C")
            .arg(work),
        "압축 풀기",
    )?;
    let (dir, program) = own_node(data);
    std::fs::create_dir_all(dir.parent().ok_or("no folder")?).map_err(|e| e.to_string())?;
    let _ = std::fs::remove_dir_all(&dir);
    let unpacked = work.join(name.trim_end_matches(".zip").trim_end_matches(".tar.xz"));
    std::fs::rename(unpacked, &dir).map_err(|e| e.to_string())?;
    Ok(program)
}

#[cfg(all(test, unix))]
mod tests {
    use super::{find_cli, free_port, left_of, let_run, lets, npm_beside, ports_of_others};
    use crate::store::Store;

    #[test]
    fn a_port_is_of_its_tab_until_the_tab_is_gone() {
        let ports = [("a".to_string(), 3030), ("b".to_string(), 3031)].into();
        assert_eq!(ports_of_others(&ports, "a"), [3031]);
        let mut all = ports_of_others(&ports, "new");
        all.sort();
        assert_eq!(all, [3030, 3031]);
    }

    #[test]
    fn keeps_a_leave_for_its_folder_and_no_slidev_of_a_deck() {
        let top = std::env::temp_dir().join(format!("hv-leave-{}", std::process::id()));
        let store = || Store::new(top.join("data").join("store"));
        let (one, other) = (top.join("one"), top.join("other"));
        let_run(&store(), &one).unwrap();
        let_run(&store(), &one).unwrap();
        // by the file, as after the app starts again
        let kept = store();
        assert!(lets(&kept, &one));
        assert!(!lets(&kept, &top) && !lets(&kept, &one.join("below")) && !lets(&kept, &other));
        assert_eq!(super::kept_folders(&kept).len(), 1);

        let cli = one.join("node_modules").join("@slidev").join("cli");
        for file in ["bin/slidev.mjs", "dist/index.mjs"] {
            std::fs::create_dir_all(cli.join(file).parent().unwrap()).unwrap();
            std::fs::write(cli.join(file), "").unwrap();
        }
        // as an app before this kept it
        let shown = cli.to_string_lossy().into_owned();
        kept.put_app("slidevCli", shown.into()).unwrap();
        assert_eq!(find_cli(&one, None, &kept).as_ref(), Some(&cli));
        assert_ne!(find_cli(&other, None, &kept).as_ref(), Some(&cli));
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn finds_npm_beside_a_node() {
        let top = std::env::temp_dir().join(format!("hv-npm-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&top);
        let npm = "node_modules/npm/bin/npm-cli.js";
        let put = |file: &std::path::Path| {
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file, "x").unwrap();
        };
        // node's own folders on macOS and on Windows
        for (node, npm) in [
            ("mac/bin/node", format!("mac/lib/{npm}")),
            ("win/node.exe", format!("win/{npm}")),
            ("cellar/node/26/bin/node", format!("brew/lib/{npm}")),
        ] {
            put(&top.join(node));
            assert_eq!(npm_beside(&top.join(node)), None);
            put(&top.join(npm));
        }
        let found = |node: &str| npm_beside(&top.join(node)).is_some_and(|npm| npm.is_file());
        assert!(found("mac/bin/node") && found("win/node.exe"));
        // Homebrew's node is a link, and npm is by the link
        #[cfg(unix)]
        {
            std::fs::create_dir_all(top.join("brew/bin")).unwrap();
            std::os::unix::fs::symlink(
                top.join("cellar/node/26/bin/node"),
                top.join("brew/bin/node"),
            )
            .unwrap();
            assert!(found("brew/bin/node"));
        }
        std::fs::remove_dir_all(top).unwrap();
    }

    #[test]
    fn takes_no_port_another_has() {
        let first = free_port(super::FIRST_PORT, &[]).unwrap();
        let next = free_port(first, &[first]).unwrap();
        assert!(next > first);
        // on one address, and on every one
        for address in ["127.0.0.1", "[::1]", "0.0.0.0", "[::]"] {
            let _other = std::net::TcpListener::bind(format!("{address}:{next}")).unwrap();
            assert!(free_port(next, &[]).unwrap() > next, "{address}");
        }
    }

    #[test]
    fn takes_only_its_own_servers_whose_app_is_gone() {
        let hook = "/Users/a/Library/Application Support/app/slidev-hook.cjs";
        let run = |rest: &str| format!("/opt/node {rest} /cli/bin/slidev.mjs 덱.md --port 3030");
        let ours = run(&format!("--require {hook}"));
        let listed = [
            format!("  101     1   101 {ours}"),
            // an app still running has it, and one in another's group
            format!("  102   900   102 {ours}"),
            format!("  103     1   900 {ours}"),
            // the user's own, another app's, and what only names the file
            format!("  104     1   104 {}", run("")),
            format!(
                "  105     1   105 {}",
                run("--require /else/slidev-hook.cjs")
            ),
            format!("  106     1   106 cat {hook}"),
            "nothing".into(),
        ];
        assert_eq!(left_of(&listed.join("\n"), hook), [101]);
    }
}
