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
/// The variable the bridge has its key in (mcp.rs).
const KEY: &str = "LECTURE_STUDIO_MCP_KEY";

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

/// The folder the user's shell gives its programs in the variable `var`, which
/// an app opened from Finder does not get: set in the files of a login shell, or of one the
/// user types in (`.zshrc`).
#[cfg(not(windows))]
fn shell_var(var: &str) -> Option<PathBuf> {
    let shell = std::env::var_os("SHELL").unwrap_or_else(|| "/bin/zsh".into());
    ask_shell(Path::new(&shell), var)
}

/// Windows gives an app the user's variables.
#[cfg(windows)]
fn shell_var(_var: &str) -> Option<PathBuf> {
    None
}

/// What a program of `shell` gets in `var`, none for one it does not export
/// (the CLI does not get it either), by a file: its own files may print, and leave
/// programs running that hold its output open.
#[cfg(not(windows))]
fn ask_shell(shell: &Path, var: &str) -> Option<PathBuf> {
    let told = std::env::temp_dir().join(format!(
        "hossam-lecture-studio-{var}-{}",
        std::process::id()
    ));
    let ended = crate::slidev::ends_well(
        Command::new(shell)
            .args(["-l", "-i", "-c"])
            .arg(format!("printenv {var} > \"$HV_TOLD\""))
            .env("HV_TOLD", &told)
            .stdout(std::process::Stdio::null()),
    );
    let value = std::fs::read_to_string(&told);
    let _ = std::fs::remove_file(&told);
    value
        .ok()
        .filter(|_| ended.is_some())
        .map(|value| value.trim_end_matches('\n').to_string())
        .filter(|value| !value.is_empty())
        .map(PathBuf::from)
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
    let home_of = |var: &str, dir: &str| {
        std::env::var_os(var)
            .map(PathBuf::from)
            .or_else(|| match form {
                // it runs in a terminal, with what the user's shell sets
                Form::Cli(_) => shell_var(var),
                Form::App { .. } => None,
            })
            .unwrap_or_else(|| home.join(dir))
    };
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
        let mut server = json!({ "command": program, "args": args, "env": { KEY: key } });
        if let Some(kind) = kind {
            server["type"] = kind.into();
        }
        let first = if ai.id == "copilot" {
            json!({ "tools": ["*"] })
        } else {
            json!({})
        };
        put_json(&file, &server, &first)?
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

/// Changes the settings file `path` by `change`, which gives its new text, none
/// to leave it as it is; false when it was left. A link stays one: what it
/// leads to is changed. The AI may write the file too (Claude Code keeps its own
/// state in it), so it is read again just before the new one takes its place,
/// and one written meanwhile is changed instead.
fn change_settings(
    path: &Path,
    change: impl Fn(&str) -> Result<Option<String>, String>,
) -> Result<bool, String> {
    const TRIES: usize = 5;
    let failed =
        |e: std::io::Error| format!("설정 파일에 쓰지 못했습니다: {} ({e})", path.display());
    let path = &crate::files::real(path);
    if let Some(dir) = path.parent() {
        std::fs::create_dir_all(dir).map_err(failed)?;
    }
    for _ in 0..TRIES {
        let text = read_settings(path)?;
        let Some(new) = change(&text)? else {
            return Ok(false);
        };
        let mut stale = false;
        let written = crate::files::replace_while(
            path,
            |out| out.write_all(new.as_bytes()),
            || {
                stale = read_settings(path).as_ref() != Ok(&text);
                if stale {
                    return Err(std::io::ErrorKind::Interrupted.into());
                }
                Ok(())
            },
        );
        if !stale {
            return written.map(|_| true).map_err(failed);
        }
    }
    Err(format!(
        "다른 프로그램이 설정 파일을 계속 바꾸고 있어 고치지 않았습니다: {}",
        path.display()
    ))
}

/// Puts `server` in the `mcpServers` of the JSON file `path`; false when it was
/// there as it is. One there already keeps all else it has; one that is new,
/// or connected some other way, takes `first` too.
fn put_json(path: &Path, server: &Value, first: &Value) -> Result<bool, String> {
    change_settings(path, |text| {
        let mut doc: Value = if text.trim().is_empty() {
            json!({})
        } else {
            serde_json::from_str(text).map_err(|_| unreadable(path))?
        };
        let servers = doc
            .as_object_mut()
            .and_then(|doc| {
                doc.entry("mcpServers")
                    .or_insert_with(|| json!({}))
                    .as_object_mut()
            })
            .ok_or_else(|| unreadable(path))?;
        let before = servers.get(NAME).cloned();
        let mut entry = before
            .clone()
            .filter(|entry| entry.get("command").is_some())
            .unwrap_or_else(|| first.clone());
        merge(&mut entry, server);
        if before.as_ref() == Some(&entry) {
            return Ok(None);
        }
        servers.insert(NAME.into(), entry);
        let text = serde_json::to_string_pretty(&doc).map_err(|e| e.to_string())?;
        Ok(Some(format!("{text}\n")))
    })
}

/// Puts the values of `new` in `old`, in its objects too, whose other values stay.
fn merge(old: &mut Value, new: &Value) {
    match (old.as_object_mut(), new.as_object()) {
        (Some(old), Some(new)) => {
            for (name, value) in new {
                merge(old.entry(name.as_str()).or_insert(Value::Null), value);
            }
        }
        _ => *old = new.clone(),
    }
}

/// Puts the server in `[mcp_servers]` of Codex's TOML file `path`, keeping its
/// comments and layout, and all else the server has when it is there already;
/// false when it was there as it is.
fn put_toml(path: &Path, program: &str, args: &[String; 2], key: &str) -> Result<bool, String> {
    use toml_edit::{value, Array, DocumentMut, InlineTable, Item, Table};
    change_settings(path, |text| {
        let mut doc: DocumentMut = text.parse().map_err(|_| unreadable(path))?;
        let mut none = Table::new();
        none.set_implicit(true);
        let servers = doc
            .entry("mcp_servers")
            .or_insert(Item::Table(none))
            .as_table_like_mut()
            .ok_or_else(|| unreadable(path))?;
        let there = |server: &Item| server.get("command").is_some();
        if !servers.get(NAME).is_some_and(there) {
            servers.insert(NAME, Item::Table(Table::new()));
        }
        let server = servers
            .get_mut(NAME)
            .and_then(Item::as_table_like_mut)
            .ok_or_else(|| unreadable(path))?;
        let mut changed = false;
        if server.get("command").and_then(Item::as_str) != Some(program) {
            server.insert("command", value(program));
            changed = true;
        }
        let given = server.get("args").and_then(Item::as_array);
        if !given.is_some_and(|given| {
            given
                .iter()
                .map(|arg| arg.as_str())
                .eq(args.iter().map(|arg| Some(arg.as_str())))
        }) {
            server.insert(
                "args",
                value(args.iter().map(String::as_str).collect::<Array>()),
            );
            changed = true;
        }
        if server.get("env").and_then(Item::as_table_like).is_none() {
            server.insert("env", value(InlineTable::new()));
        }
        let env = server
            .get_mut("env")
            .and_then(Item::as_table_like_mut)
            .ok_or_else(|| unreadable(path))?;
        if env.get(KEY).and_then(Item::as_str) != Some(key) {
            env.insert(KEY, value(key));
            changed = true;
        }
        Ok(changed.then(|| doc.to_string()))
    })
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

#[cfg(test)]
mod tests {
    use super::*;

    /// A folder of its own for the test `name`, new.
    fn folder(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("hv-ai-{name}-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        std::fs::create_dir_all(&dir).unwrap();
        dir.canonicalize().unwrap()
    }

    fn server(key: &str) -> Value {
        json!({ "command": "/app", "args": ["--mcp-stdio", "1"], "env": { KEY: key }, "type": "local" })
    }

    fn entry_of(file: &Path) -> Value {
        let doc: Value = serde_json::from_str(&std::fs::read_to_string(file).unwrap()).unwrap();
        doc["mcpServers"][NAME].clone()
    }

    #[test]
    fn a_json_entry_keeps_what_the_user_put_in_it() {
        let dir = folder("json");
        let file = dir.join("settings.json");
        let first = json!({ "tools": ["*"] });
        std::fs::write(&file, "\u{feff}{\"theme\": \"dark\"}").unwrap();
        assert_eq!(put_json(&file, &server("one"), &first), Ok(true));
        assert_eq!(put_json(&file, &server("one"), &first), Ok(false));
        assert_eq!(entry_of(&file)["tools"], json!(["*"]));

        // what the user narrowed and added stays, also when the key is new
        let mut doc: Value =
            serde_json::from_str(&std::fs::read_to_string(&file).unwrap()).unwrap();
        let entry = &mut doc["mcpServers"][NAME];
        entry["tools"] = json!(["viewer_now"]);
        entry["timeout"] = 5.into();
        entry["env"]["OTHER"] = "x".into();
        std::fs::write(&file, doc.to_string()).unwrap();
        assert_eq!(put_json(&file, &server("one"), &first), Ok(false));
        assert_eq!(put_json(&file, &server("two"), &first), Ok(true));
        let entry = entry_of(&file);
        assert_eq!(entry["tools"], json!(["viewer_now"]));
        assert_eq!(entry["timeout"], 5);
        assert_eq!(entry["env"], json!({ KEY: "two", "OTHER": "x" }));
        assert!(std::fs::read_to_string(&file).unwrap().contains("dark"));

        // one connected by an address is made anew: both ways at once is no entry
        let by_url = json!({ "mcpServers": { NAME: { "url": "http://127.0.0.1:1/mcp" } } });
        std::fs::write(&file, by_url.to_string()).unwrap();
        assert_eq!(put_json(&file, &server("two"), &first), Ok(true));
        assert!(entry_of(&file).get("url").is_none());

        std::fs::write(&file, "{ not json").unwrap();
        assert!(put_json(&file, &server("two"), &first).is_err());
        assert_eq!(std::fs::read_to_string(&file).unwrap(), "{ not json");
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn a_toml_entry_keeps_what_the_user_put_in_it() {
        let dir = folder("toml");
        let file = dir.join("config.toml");
        let args = ["--mcp-stdio".to_string(), "1".to_string()];
        let text = || std::fs::read_to_string(&file).unwrap();
        std::fs::write(&file, "# mine\nmodel = \"m\"\n").unwrap();
        assert_eq!(put_toml(&file, "/app", &args, "one"), Ok(true));
        assert_eq!(put_toml(&file, "/app", &args, "one"), Ok(false));
        assert!(text().starts_with("# mine\nmodel = \"m\"\n"));
        assert!(text().contains(&format!("[mcp_servers.{NAME}]")));

        let added = text() + "enabled = false # for now\ntool_timeout_sec = 9\n";
        std::fs::write(&file, added).unwrap();
        assert_eq!(put_toml(&file, "/app", &args, "one"), Ok(false));
        assert_eq!(put_toml(&file, "/new", &args, "two"), Ok(true));
        let doc: toml_edit::DocumentMut = text().parse().unwrap();
        let server = &doc["mcp_servers"][NAME];
        assert_eq!(server["command"].as_str(), Some("/new"));
        assert_eq!(server["env"][KEY].as_str(), Some("two"));
        assert_eq!(server["tool_timeout_sec"].as_integer(), Some(9));
        assert!(text().contains("enabled = false # for now"));

        // servers written in one line, and the variables in a table of their own
        for old in [
            format!("mcp_servers = {{ {NAME} = {{ command = \"/app\", cwd = \"/x\" }} }}\n"),
            format!("[mcp_servers.{NAME}]\ncommand = \"/app\"\ncwd = \"/x\"\n[mcp_servers.{NAME}.env]\nOTHER = \"x\"\n"),
            "mcp_servers = {}\n".to_string(),
        ] {
            std::fs::write(&file, &old).unwrap();
            assert_eq!(put_toml(&file, "/new", &args, "two"), Ok(true));
            let doc: toml_edit::DocumentMut = text().parse().unwrap();
            let server = &doc["mcp_servers"][NAME];
            assert_eq!(server["command"].as_str(), Some("/new"));
            assert_eq!(server["env"][KEY].as_str(), Some("two"));
            assert_eq!(old.contains("cwd"), server.get("cwd").is_some());
            assert_eq!(old.contains("OTHER"), server["env"].get("OTHER").is_some());
        }
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[test]
    fn settings_written_meanwhile_are_not_lost() {
        let dir = folder("meanwhile");
        let file = dir.join("settings");
        std::fs::write(&file, "old").unwrap();
        let tries = std::cell::Cell::new(0);
        // the AI writes its own file between the reading and the writing, once
        let changed = change_settings(&file, |text| {
            tries.set(tries.get() + 1);
            if tries.get() == 1 {
                std::fs::write(&file, "old and new").unwrap();
            }
            Ok(Some(format!("{text}, and ours")))
        });
        assert_eq!(changed, Ok(true));
        assert_eq!(
            std::fs::read_to_string(&file).unwrap(),
            "old and new, and ours"
        );

        // written all along, it is left to the one that writes it
        let changed = change_settings(&file, |text| {
            std::fs::write(&file, format!("{text}+")).unwrap();
            Ok(Some("ours".into()))
        });
        assert!(changed.is_err());
        assert!(std::fs::read_to_string(&file).unwrap().starts_with("old"));
        std::fs::remove_dir_all(dir).unwrap();
    }

    #[cfg(not(windows))]
    #[test]
    fn a_linked_settings_file_stays_a_link() {
        let dir = folder("link");
        let (file, link) = (dir.join("kept.json"), dir.join("settings.json"));
        std::fs::write(&file, "{}").unwrap();
        std::os::unix::fs::symlink(&file, &link).unwrap();
        assert_eq!(put_json(&link, &server("one"), &json!({})), Ok(true));
        assert!(std::fs::symlink_metadata(&link).unwrap().is_symlink());
        assert_eq!(entry_of(&file)["command"], "/app");
        std::fs::remove_dir_all(dir).unwrap();
    }

    /// A shell whose files print, and leave a program running that holds its output.
    #[cfg(not(windows))]
    #[test]
    fn a_folder_set_in_the_shells_files_is_found() {
        use std::os::unix::fs::PermissionsExt;
        let dir = folder("shell");
        let shell = dir.join("shell");
        let text = "#!/bin/sh\necho hello\nexport HV_AI_HOME='/a b'\nHV_AI_OWN=/own\nsleep 5 &\n[ \"$1$2$3\" = -l-i-c ] && eval \"$4\"\n";
        std::fs::write(&shell, text).unwrap();
        std::fs::set_permissions(&shell, std::fs::Permissions::from_mode(0o700)).unwrap();
        let began = std::time::Instant::now();
        assert_eq!(ask_shell(&shell, "HV_AI_HOME"), Some("/a b".into()));
        // the CLI does not get one that is the shell's alone
        assert_eq!(ask_shell(&shell, "HV_AI_OWN"), None);
        assert_eq!(ask_shell(&shell, "HV_AI_NONE"), None);
        assert!(began.elapsed().as_secs() < 4);
        std::fs::remove_dir_all(dir).unwrap();
    }
}
