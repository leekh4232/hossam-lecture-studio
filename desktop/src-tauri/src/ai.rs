//! 「AI와 대화」 (DESIGN 「AI와 대화」): the AIs of this computer that take the
//! app's MCP server as a local (stdio) one, the server written into the
//! chosen one's settings for every folder, and the AI opened: its desktop
//! app when it has one, else its CLI in a new terminal window. A settings
//! file keeps all else it has; one that cannot be read is left alone and
//! nothing opens. The key goes only into the settings file.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::process::Command;

use serde::Serialize;
use serde_json::{json, Value};
use tauri::{AppHandle, Manager};

use crate::slidev::search_path;

/// The server's name in every AI's settings.
const NAME: &str = "hossam-lecture-studio";

/// An AI: its CLI, and its desktop apps that take a local MCP server.
struct Ai {
    id: &'static str,
    name: &'static str,
    cli: &'static str,
    apps: &'static [&'static str],
}

static AIS: [Ai; 4] = [
    Ai {
        id: "claude",
        name: "Claude",
        cli: "claude",
        apps: &["Claude"],
    },
    // the ChatGPT desktop app runs Codex with the CLI's settings too
    Ai {
        id: "codex",
        name: "Codex",
        cli: "codex",
        apps: &["Codex", "ChatGPT"],
    },
    // the desktop apps of Gemini and GitHub Copilot have no documented local MCP settings
    Ai {
        id: "gemini",
        name: "Gemini",
        cli: "gemini",
        apps: &[],
    },
    Ai {
        id: "copilot",
        name: "GitHub Copilot",
        cli: "copilot",
        apps: &[],
    },
];

/// How an AI opens: a desktop app (its bundle on macOS, its Start menu id on Windows), or a CLI.
enum Form {
    App { name: &'static str, target: String },
    Cli(PathBuf),
}

/// An AI found, as the page lists it.
#[derive(Serialize)]
pub struct Found {
    id: &'static str,
    name: &'static str,
    how: String,
}

/// The desktop apps of the AIs installed: each one's name and what opens it.
#[cfg(not(windows))]
fn desktop_apps(app: &AppHandle) -> Vec<(String, String)> {
    let home = app.path().home_dir().unwrap_or_default();
    let dirs = [PathBuf::from("/Applications"), home.join("Applications")];
    AIS.iter()
        .flat_map(|ai| ai.apps)
        .flat_map(|name| {
            dirs.iter()
                .map(move |dir| (name, dir.join(format!("{name}.app"))))
        })
        .filter(|(_, path)| path.is_dir())
        .map(|(name, path)| (name.to_string(), path.display().to_string()))
        .collect()
}

/// The apps of the Start menu, by name, with the ids that open them, packaged (Microsoft Store) or not.
#[cfg(windows)]
fn desktop_apps(_app: &AppHandle) -> Vec<(String, String)> {
    let list = "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-StartApps | ForEach-Object { $_.Name + [char]9 + $_.AppID }";
    crate::slidev::output(Command::new("powershell.exe").args([
        "-NoProfile",
        "-NonInteractive",
        "-Command",
        list,
    ]))
    .map(|out| {
        out.lines()
            .filter_map(|line| line.split_once('\t'))
            .map(|(name, id)| (name.trim().to_string(), id.trim().to_string()))
            .collect()
    })
    .unwrap_or_default()
}

/// Where CLIs are: the search path with the login shell's, and the usual places
/// of installers and npm, which a program opened from Finder may not have.
fn cli_dirs(app: &AppHandle) -> Vec<PathBuf> {
    let path = app.path();
    let home = path.home_dir().unwrap_or_default();
    let mut dirs: Vec<PathBuf> = std::env::split_paths(search_path()).collect();
    if cfg!(windows) {
        dirs.extend([
            path.data_dir().unwrap_or_default().join("npm"),
            home.join(".local").join("bin"),
            path.local_data_dir()
                .unwrap_or_default()
                .join("Microsoft")
                .join("WinGet")
                .join("Links"),
        ]);
    } else {
        dirs.extend(
            [
                ".local/bin",
                ".npm-global/bin",
                ".claude/local",
                ".bun/bin",
                ".volta/bin",
            ]
            .map(|dir| home.join(dir)),
        );
    }
    dirs
}

/// A file there, also an app execution alias of Windows, which has no metadata of its own.
fn is_program(path: &Path) -> bool {
    std::fs::symlink_metadata(path).is_ok_and(|meta| !meta.is_dir())
}

/// The CLI `name` in `dirs`, the first found.
fn program_in(dirs: &[PathBuf], name: &str) -> Option<PathBuf> {
    let names: Vec<String> = if cfg!(windows) {
        ["exe", "cmd", "bat"]
            .map(|ext| format!("{name}.{ext}"))
            .into()
    } else {
        vec![name.to_string()]
    };
    dirs.iter()
        .flat_map(|dir| names.iter().map(move |name| dir.join(name)))
        .find(|path| is_program(path))
}

/// The AIs installed, each with how it opens: its desktop app before its CLI.
fn find_all(app: &AppHandle) -> Vec<(&'static Ai, Form)> {
    let apps = desktop_apps(app);
    let dirs = cli_dirs(app);
    AIS.iter()
        .filter_map(|ai| {
            let desktop = ai.apps.iter().find_map(|name| {
                apps.iter()
                    .find(|(found, _)| found.eq_ignore_ascii_case(name))
                    .map(|(_, target)| Form::App {
                        name,
                        target: target.clone(),
                    })
            });
            let form = desktop.or_else(|| program_in(&dirs, ai.cli).map(Form::Cli))?;
            Some((ai, form))
        })
        .collect()
}

#[tauri::command]
pub async fn ai_find(app: AppHandle) -> Vec<Found> {
    find_all(&app)
        .into_iter()
        .map(|(ai, form)| Found {
            id: ai.id,
            name: ai.name,
            how: match form {
                Form::App { name, .. } if name == ai.name => "데스크톱 앱".into(),
                Form::App { name, .. } => format!("{name} 데스크톱 앱"),
                Form::Cli(_) => format!("CLI({})", ai.cli),
            },
        })
        .collect()
}

/// Writes the server into the settings of the AI `id` for the way it opens, and opens it,
/// in the folder of the document `doc` when it is a CLI; what to tell when the app may need a restart.
#[tauri::command]
pub async fn ai_open(
    app: AppHandle,
    id: String,
    doc: Option<PathBuf>,
) -> Result<Option<String>, String> {
    let (ai, form) = find_all(&app)
        .into_iter()
        .find(|(ai, _)| ai.id == id)
        .ok_or("이 AI를 이 컴퓨터에서 찾지 못했습니다")?;
    let (program, port, key) = crate::mcp::bridge_of(&app)?;
    let args = ["--mcp-stdio".to_string(), port.to_string()];
    let home = app.path().home_dir().map_err(|e| e.to_string())?;
    let home_of =
        |var: &str, dir: &str| std::env::var_os(var).map_or_else(|| home.join(dir), PathBuf::from);
    let changed = if ai.id == "codex" {
        put_toml(
            &home_of("CODEX_HOME", ".codex").join("config.toml"),
            &program,
            &args,
            &key,
        )?
    } else {
        // the file of each, and the kind of server it names, where it names one
        let (file, kind) = match (ai.id, &form) {
            ("claude", Form::App { .. }) => (claude_desktop_config(&app)?, None),
            ("claude", _) => (
                home_of("CLAUDE_CONFIG_DIR", "").join(".claude.json"),
                Some("stdio"),
            ),
            ("gemini", _) => (home.join(".gemini").join("settings.json"), None),
            _ => (
                home_of("COPILOT_HOME", ".copilot").join("mcp-config.json"),
                Some("local"),
            ),
        };
        let mut server =
            json!({ "command": program, "args": args, "env": { "LECTURE_STUDIO_MCP_KEY": key } });
        if let Some(kind) = kind {
            server["type"] = kind.into();
        }
        if ai.id == "copilot" {
            server["tools"] = json!(["*"]);
        }
        put_json(&file, server)?
    };
    match form {
        Form::App { name, target } => {
            open_app(&target)?;
            Ok(changed.then(|| format!("{name} 설정에 Hossam Lecture Studio 연결을 넣었습니다. {name} 앱이 이미 켜져 있었다면 다시 시작해야 Hossam Lecture Studio와 연결됩니다.")))
        }
        Form::Cli(cli) => {
            let dir = doc
                .as_deref()
                .and_then(Path::parent)
                .filter(|dir| dir.is_dir())
                .map_or(home, crate::files::plain);
            open_cli(&cli, &dir)?;
            Ok(None)
        }
    }
}

/// Claude's desktop settings; Claude from the Microsoft Store keeps them in its package's folder.
fn claude_desktop_config(app: &AppHandle) -> Result<PathBuf, String> {
    let path = app.path();
    let packaged = path
        .local_data_dir()
        .ok()
        .and_then(|local| std::fs::read_dir(local.join("Packages")).ok())
        .and_then(|mut dirs| {
            dirs.find_map(|dir| {
                let dir = dir.ok()?;
                dir.file_name()
                    .to_string_lossy()
                    .starts_with("Claude_")
                    .then(|| dir.path().join("LocalCache").join("Roaming").join("Claude"))
            })
        })
        .filter(|dir| dir.is_dir());
    let dir = match packaged {
        Some(dir) => dir,
        None => path.config_dir().map_err(|e| e.to_string())?.join("Claude"),
    };
    Ok(dir.join("claude_desktop_config.json"))
}

// ---------- the settings files ----------

fn unreadable(path: &Path) -> String {
    format!(
        "설정 파일을 읽을 수 없거나 형식이 맞지 않아 고치지 않았습니다: {}",
        path.display()
    )
}

/// The text of the settings file `path`, empty when there is none yet.
fn read_settings(path: &Path) -> Result<String, String> {
    match std::fs::read_to_string(path) {
        Ok(text) => Ok(text.trim_start_matches('\u{feff}').to_string()),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(String::new()),
        Err(_) => Err(unreadable(path)),
    }
}

/// Writes `text` in place of the settings file `path`, through a temporary file beside it.
fn write_settings(path: &Path, text: &str) -> Result<(), String> {
    let failed =
        |e: std::io::Error| format!("설정 파일에 쓰지 못했습니다: {} ({e})", path.display());
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir).map_err(failed)?;
    }
    crate::files::replace(path, |out| out.write_all(text.as_bytes())).map_err(failed)
}

/// Puts `server` in the `mcpServers` of the JSON file `path`; false when it was there as it is.
fn put_json(path: &Path, server: Value) -> Result<bool, String> {
    let text = read_settings(path)?;
    let mut doc: Value = if text.trim().is_empty() {
        json!({})
    } else {
        serde_json::from_str(&text).map_err(|_| unreadable(path))?
    };
    let servers = doc
        .as_object_mut()
        .and_then(|doc| {
            doc.entry("mcpServers")
                .or_insert_with(|| json!({}))
                .as_object_mut()
        })
        .ok_or_else(|| unreadable(path))?;
    if servers.get(NAME) == Some(&server) {
        return Ok(false);
    }
    servers.insert(NAME.into(), server);
    let text = serde_json::to_string_pretty(&doc).map_err(|e| e.to_string())?;
    write_settings(path, &format!("{text}\n"))?;
    Ok(true)
}

/// Puts the server in `[mcp_servers]` of Codex's TOML file `path`, keeping its
/// comments and layout; false when it was there as it is.
fn put_toml(path: &Path, program: &str, args: &[String; 2], key: &str) -> Result<bool, String> {
    use toml_edit::{value, Array, DocumentMut, InlineTable, Item, Table};
    let mut doc: DocumentMut = read_settings(path)?.parse().map_err(|_| unreadable(path))?;
    let mut none = Table::new();
    none.set_implicit(true);
    let servers = doc.entry("mcp_servers").or_insert(Item::Table(none));
    let same = servers
        .get(NAME)
        .and_then(Item::as_table_like)
        .is_some_and(|server| {
            server.get("command").and_then(Item::as_str) == Some(program)
                && server
                    .get("args")
                    .and_then(Item::as_array)
                    .is_some_and(|given| {
                        given
                            .iter()
                            .map(|arg| arg.as_str())
                            .eq(args.iter().map(|arg| Some(arg.as_str())))
                    })
                && server
                    .get("env")
                    .and_then(Item::as_table_like)
                    .and_then(|env| env.get("LECTURE_STUDIO_MCP_KEY"))
                    .and_then(Item::as_str)
                    == Some(key)
        });
    if same {
        return Ok(false);
    }
    let mut server = Table::new();
    server.insert("command", value(program));
    server.insert(
        "args",
        value(args.iter().map(String::as_str).collect::<Array>()),
    );
    let mut env = InlineTable::new();
    env.insert("LECTURE_STUDIO_MCP_KEY", key.into());
    server.insert("env", value(env));
    match servers {
        Item::Table(servers) => {
            servers.insert(NAME, Item::Table(server));
        }
        Item::Value(toml_edit::Value::InlineTable(servers)) => {
            servers.insert(NAME, server.into_inline_table().into());
        }
        _ => return Err(unreadable(path)),
    }
    write_settings(path, &doc.to_string())?;
    Ok(true)
}

// ---------- opening ----------

/// Opens the desktop app at `target`, or brings it to the front.
#[cfg(not(windows))]
fn open_app(target: &str) -> Result<(), String> {
    match Command::new("open").arg(target).status() {
        Ok(status) if status.success() => Ok(()),
        _ => Err("앱을 열지 못했습니다".into()),
    }
}

/// Opens the app of the Start menu id `target`, or brings it to the front.
#[cfg(windows)]
fn open_app(target: &str) -> Result<(), String> {
    Command::new("explorer.exe")
        .arg(format!("shell:AppsFolder\\{target}"))
        .spawn()
        .map(drop)
        .map_err(|e| format!("앱을 열지 못했습니다: {e}"))
}

/// Runs the CLI `cli` in `dir` in a new window of Terminal, by a script that
/// Terminal opens and that removes itself: no permission to control Terminal is asked.
#[cfg(not(windows))]
fn open_cli(cli: &Path, dir: &Path) -> Result<(), String> {
    use std::os::unix::fs::PermissionsExt;
    let quote = |path: &Path| format!("'{}'", path.display().to_string().replace('\'', r"'\''"));
    let stamp = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |time| time.as_nanos());
    let script = std::env::temp_dir().join(format!("hossam-lecture-studio-ai-{stamp}.command"));
    let text = format!(
        "#!/bin/sh\nrm -f \"$0\"\ncd {} || cd\nexec {}\n",
        quote(dir),
        quote(cli)
    );
    std::fs::write(&script, text)
        .and_then(|_| std::fs::set_permissions(&script, std::fs::Permissions::from_mode(0o700)))
        .map_err(|e| format!("터미널을 열지 못했습니다: {e}"))?;
    match Command::new("open")
        .args(["-a", "Terminal"])
        .arg(&script)
        .status()
    {
        Ok(status) if status.success() => Ok(()),
        _ => {
            let _ = std::fs::remove_file(&script);
            Err("터미널을 열지 못했습니다".into())
        }
    }
}

/// Runs the CLI `cli` in `dir` in a new window of Windows Terminal, else of PowerShell.
#[cfg(windows)]
fn open_cli(cli: &Path, dir: &Path) -> Result<(), String> {
    use std::os::windows::process::CommandExt;
    let run = format!("& '{}'", cli.display().to_string().replace('\'', "''"));
    let terminal = std::env::var_os("LOCALAPPDATA")
        .map(|local| PathBuf::from(local).join(r"Microsoft\WindowsApps\wt.exe"))
        .filter(|wt| is_program(wt));
    let started = match terminal {
        Some(wt) => Command::new(wt)
            .arg("-d")
            .arg(dir)
            .args(["powershell.exe", "-NoExit", "-Command", &run])
            .spawn(),
        None => Command::new("powershell.exe")
            .args(["-NoExit", "-Command", &run])
            .current_dir(dir)
            .creation_flags(0x10) // CREATE_NEW_CONSOLE
            .spawn(),
    };
    started
        .map(drop)
        .map_err(|e| format!("터미널을 열지 못했습니다: {e}"))
}
