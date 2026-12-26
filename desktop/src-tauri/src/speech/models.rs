//! The models of the voices (docs/VOICE.md 「모델」): Qwen's own weights at one
//! commit, changed on this computer into what the engine reads (`convert`),
//! and Whisper's at one of whisper.cpp's. Gigabytes that the installer does
//! not bring: got when asked for, went on with after a stop, and used only
//! when their SHA-256 is the one written here.

use std::fs::{self, File, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde::Serialize;
use tauri::{AppHandle, Manager, State};

use super::convert::{self, Tell};
use super::tool::Tool;
use crate::awake::Awake;
use crate::record::free_space;
use crate::store;

/// A file of a repository at Hugging Face.
struct Source {
    path: &'static str,
    size: u64,
    sha256: &'static str,
}

const fn source(path: &'static str, size: u64, sha256: &'static str) -> Source {
    Source { path, size, sha256 }
}

type Make = fn(&Path, &Path, Tell) -> Result<(), String>;

/// A file the engine reads, and what it is made of.
struct Piece {
    file: &'static str,
    /// What it takes, about.
    size: u64,
    /// The repository and its commit.
    from: &'static str,
    sources: &'static [Source],
    /// Makes it of the folder of its sources; the only one is it already when there is none.
    make: Option<Make>,
}

const BASE: &str = "Qwen/Qwen3-TTS-12Hz-1.7B-Base/resolve/fd4b254389122332181a7c3db7f27e918eec64e3";
const MERGES: Source = source(
    "merges.txt",
    1_671_839,
    "599bab54075088774b1733fde865d5bd747cbcc7a547c5bc12610e874e26f5e3",
);
const VOCABULARY: Source = source(
    "vocab.json",
    2_776_833,
    "ca10d7e9fb3ed18575dd1e277a2579c16d108e32f27439684afa0e10b1440910",
);
const TOKENIZER: Source = source(
    "tokenizer_config.json",
    7_344,
    "dc3c31c3bdaedd5016382bb3cbe07323026775ad51f5a4fb564505992ae4a670",
);
const GENERATION: Source = source(
    "generation_config.json",
    245,
    "f1b90b4513f3b34c62851049e2492d7b4c5940daf1276f89c82b8ef04127f3aa",
);

static CODEC: Piece = Piece {
    file: "codec.gguf",
    size: 291_150_624,
    from: BASE,
    sources: &[
        source(
            "speech_tokenizer/config.json",
            2_336,
            "ee65bb901c876664ab8707c487157aa1a6ee57c65969b28fb5ec9dc211e68167",
        ),
        source(
            "speech_tokenizer/model.safetensors",
            682_293_092,
            "836b7b357f5ea43e889936a3709af68dfe3751881acefe4ecf0dbd30ba571258",
        ),
    ],
    make: Some(convert::codec),
};
static OWN: Piece = Piece {
    file: "own.gguf",
    size: 2_079_448_256,
    from: BASE,
    sources: &[
        source(
            "config.json",
            4_494,
            "b4f01752d15a488abde3e1ab44723ae4f4b9e68a4037257b098b3737893cc1f9",
        ),
        GENERATION,
        TOKENIZER,
        MERGES,
        VOCABULARY,
        source(
            "model.safetensors",
            3_857_413_744,
            "38fc7fc51c5e776e840414b6fd443962e9411b9654888fd7913e4da643cb857c",
        ),
    ],
    make: Some(convert::talker),
};
static PRESET: Piece = Piece {
    file: "preset.gguf",
    size: 2_042_834_304,
    from: "Qwen/Qwen3-TTS-12Hz-1.7B-CustomVoice/resolve/0c0e3051f131929182e2c023b9537f8b1c68adfe",
    sources: &[
        source(
            "config.json",
            4_908,
            "17a07f527a1c25ea30b4e023a184482a23d3e279d697b1dc81b1bde498d29cf9",
        ),
        GENERATION,
        TOKENIZER,
        MERGES,
        VOCABULARY,
        source(
            "model.safetensors",
            3_833_402_552,
            "38b1d5971bdbd982b561cccec982669a53b0537c3cf5e9bd4778ed07bb2f5137",
        ),
    ],
    make: Some(convert::talker),
};
static HEAR: Piece = Piece {
    file: "hear.bin",
    size: 574_041_195,
    from: "ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1",
    sources: &[source(
        "ggml-large-v3-turbo-q5_0.bin",
        574_041_195,
        "394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2",
    )],
    make: None,
};

/// What the user gets: the user's voice, a preset one, and the check of what was made by hearing it.
static MODELS: [(&str, &[&Piece]); 3] = [
    ("own", &[&CODEC, &OWN]),
    ("preset", &[&CODEC, &PRESET]),
    ("hear", &[&HEAR]),
];

/// Kept free on the disk beside what the models take.
const SPARE: u64 = 1_000_000_000;
/// How often a break in the connection is taken up again with nothing got in between.
const TRIES: u32 = 5;
const STOPPED: &str = "";

impl Piece {
    /// Its sources, whole or in part, until it is made.
    fn parts(&self, folder: &Path) -> PathBuf {
        folder.join("parts").join(self.file)
    }

    fn there(&self, folder: &Path) -> bool {
        folder.join(self.file).is_file()
    }

    /// The bytes to get for it, and those of them already here.
    fn bytes(&self, folder: &Path) -> (u64, u64) {
        if self.there(folder) {
            return (0, 0);
        }
        let parts = self.parts(folder);
        let have = |source: &Source| {
            let whole = parts.join(name(source));
            let size = |path: &Path| fs::metadata(path).map_or(0, |of| of.len());
            size(&whole).max(size(&part(&whole))).min(source.size)
        };
        let sum = |of: &dyn Fn(&Source) -> u64| self.sources.iter().map(of).sum();
        (sum(&|source| source.size), sum(&have))
    }
}

fn name(source: &Source) -> &'static str {
    source.path.rsplit('/').next().unwrap_or(source.path)
}

fn part(of: &Path) -> PathBuf {
    of.with_added_extension("part")
}

/// The pieces of the models `ids`, each once.
fn pieces(ids: &[String]) -> Vec<&'static Piece> {
    let mut all: Vec<&Piece> = Vec::new();
    for (_, pieces) in MODELS.iter().filter(|(id, _)| ids.iter().any(|i| i == id)) {
        for piece in *pieces {
            if !all.iter().any(|one| one.file == piece.file) {
                all.push(piece);
            }
        }
    }
    all
}

/// The bytes that must be free to get `pieces`, at the fullest moment: the
/// sources of one are deleted once it is made.
fn room(folder: &Path, pieces: &[&Piece]) -> u64 {
    let (mut now, mut most) = (0i64, 0i64);
    for piece in pieces.iter().filter(|piece| !piece.there(folder)) {
        let (size, have) = piece.bytes(folder);
        now += (size - have) as i64;
        if piece.make.is_some() {
            most = most.max(now + piece.size as i64);
            now += piece.size as i64 - size as i64;
        }
        most = most.max(now);
    }
    match most {
        0 => 0,
        most => most as u64 + SPARE,
    }
}

// ---------- what is going on ----------

#[derive(Default)]
pub struct Models {
    now: Mutex<Now>,
    stop: Arc<AtomicBool>,
}

#[derive(Default)]
struct Now {
    going: Option<Going>,
    /// Why the last one did not end well.
    failed: Option<String>,
}

#[derive(Clone, Serialize)]
struct Going {
    models: Vec<String>,
    /// "get", "check" or "make".
    step: &'static str,
    done: u64,
    size: u64,
}

#[derive(Serialize)]
struct Model {
    id: &'static str,
    ready: bool,
    /// The bytes to get in all, and those of them already here.
    size: u64,
    have: u64,
    /// The bytes that must be free to get the rest, and those it keeps once made.
    room: u64,
    keeps: u64,
}

#[derive(Serialize)]
pub struct Standing {
    folder: String,
    free: Option<u64>,
    going: Option<Going>,
    failed: Option<String>,
    models: Vec<Model>,
}

/// Beside the web view's data and not the settings: on Windows what is in the
/// other folder may be carried from computer to computer.
pub fn data(app: &AppHandle) -> Result<PathBuf, String> {
    match store::portable() {
        Some(folder) => Ok(folder.clone()),
        None => app.path().app_local_data_dir().map_err(|e| e.to_string()),
    }
}

fn folder(app: &AppHandle) -> Result<PathBuf, String> {
    Ok(data(app)?.join("voice-models"))
}

/// The files the voice `id` is made with: its own, the codec, and that by which it is heard.
pub fn files_of(app: &AppHandle, id: &str) -> Result<[PathBuf; 3], String> {
    let folder = folder(app)?;
    let own = if id == "own" { &OWN } else { &PRESET };
    let pieces = [own, &CODEC, &HEAR];
    if !pieces.iter().all(|piece| piece.there(&folder)) {
        return Err("음성을 만들 모델이 없습니다. 설정 「음성」에서 먼저 받으세요".into());
    }
    Ok(pieces.map(|piece| folder.join(piece.file)))
}

#[tauri::command(async)]
pub fn voice_models(app: AppHandle, models: State<Models>) -> Result<Standing, String> {
    let folder = folder(&app)?;
    let of = |(id, pieces): &(&'static str, &[&Piece])| {
        let bytes = pieces.iter().map(|piece| piece.bytes(&folder));
        let (size, have) = bytes.fold((0, 0), |all, one| (all.0 + one.0, all.1 + one.1));
        Model {
            id,
            ready: pieces.iter().all(|piece| piece.there(&folder)),
            size,
            have,
            room: room(&folder, pieces),
            keeps: pieces.iter().map(|piece| piece.size).sum(),
        }
    };
    let now = models.now.lock().unwrap();
    Ok(Standing {
        // the disk is asked by a folder that is there
        free: folder.ancestors().find(|f| f.is_dir()).and_then(free_space),
        models: MODELS.iter().map(of).collect(),
        going: now.going.clone(),
        failed: now.failed.clone(),
        folder: folder.display().to_string(),
    })
}

/// Starts getting the models `ids`, or goes on with them.
#[tauri::command(async)]
pub fn voice_models_get(
    app: AppHandle,
    models: State<Models>,
    ids: Vec<String>,
) -> Result<(), String> {
    let folder = folder(&app)?;
    let pieces = pieces(&ids);
    let room = room(&folder, &pieces);
    fs::create_dir_all(&folder).map_err(|e| format!("모델을 둘 폴더를 만들지 못했습니다: {e}"))?;
    if let Some(free) = free_space(&folder).filter(|free| *free < room) {
        let gigabytes = |bytes: u64| format!("{:.1}GB", bytes as f64 / 1e9);
        return Err(format!(
            "빈 공간이 모자랍니다. {}가 비어 있어야 하는데 {} 남았습니다",
            gigabytes(room),
            gigabytes(free)
        ));
    }
    let mut now = models.now.lock().unwrap();
    if now.going.is_some() {
        return Err("이미 모델을 받고 있습니다".into());
    }
    *now = Now {
        going: Some(Going {
            models: ids,
            step: "get",
            done: 0,
            size: pieces.iter().map(|piece| piece.bytes(&folder).0).sum(),
        }),
        failed: None,
    };
    models.stop.store(false, Ordering::SeqCst);
    let (app, stop) = (app.clone(), models.stop.clone());
    std::thread::spawn(move || {
        let _awake = Awake::keep(&app);
        let models = app.state::<Models>();
        let tell = |step, done| {
            if let Some(going) = &mut models.now.lock().unwrap().going {
                (going.step, going.done) = (step, done);
            }
        };
        let got = get(&folder, &pieces, &stop, &tell);
        *models.now.lock().unwrap() = Now {
            going: None,
            failed: got.err().filter(|why| why != STOPPED),
        };
    });
    Ok(())
}

/// Stops the one going on; what is here stays, to go on from.
#[tauri::command]
pub fn voice_models_stop(models: State<Models>) {
    models.stop.store(true, Ordering::SeqCst);
}

/// Deletes the model `id` and what was got of it; what another uses too stays while that one is here.
#[tauri::command(async)]
pub fn voice_models_delete(
    app: AppHandle,
    models: State<Models>,
    tool: State<Tool>,
    id: String,
) -> Result<(), String> {
    let mut now = models.now.lock().unwrap();
    if now.going.is_some() {
        return Err("모델을 받는 동안에는 지울 수 없습니다".into());
    }
    now.failed = None;
    // which has them open
    tool.stop();
    delete(&folder(&app)?, id)
}

fn delete(folder: &Path, id: String) -> Result<(), String> {
    let others = |piece: &Piece| {
        let using = |(other, pieces): &&(&str, &[&Piece])| {
            *other != id && pieces.iter().any(|one| one.file == piece.file)
        };
        let mut others = MODELS.iter().filter(using);
        others.any(|(_, pieces)| pieces.iter().all(|piece| piece.there(folder)))
    };
    let mut gone = pieces(std::slice::from_ref(&id));
    gone.retain(|piece| !others(piece));
    for piece in gone {
        let file = folder.join(piece.file);
        remove(&file)?;
        // one being made as the app went away
        remove(&part(&file))?;
        remove(&piece.parts(folder))?;
    }
    Ok(())
}

pub fn remove(path: &Path) -> Result<(), String> {
    let removed = if path.is_dir() {
        fs::remove_dir_all(path)
    } else {
        fs::remove_file(path)
    };
    removed.or_else(|e| match e.kind() {
        std::io::ErrorKind::NotFound => Ok(()),
        _ => Err(format!("지우지 못했습니다: {e}")),
    })
}

// ---------- getting them ----------

fn get(
    folder: &Path,
    pieces: &[&Piece],
    stop: &AtomicBool,
    tell: &dyn Fn(&'static str, u64),
) -> Result<(), String> {
    let mut before = 0;
    for piece in pieces.iter().filter(|piece| !piece.there(folder)) {
        let parts = piece.parts(folder);
        fs::create_dir_all(&parts).map_err(|e| e.to_string())?;
        for source in piece.sources {
            let url = format!("https://huggingface.co/{}/{}", piece.from, source.path);
            let tell = |step, done| tell(step, before + done);
            fetch(&url, source, &parts.join(name(source)), stop, &tell)?;
            before += source.size;
        }
        tell("make", before);
        let whole = folder.join(piece.file);
        match piece.make {
            None => fs::rename(parts.join(name(&piece.sources[0])), &whole),
            Some(make) => {
                let making = part(&whole);
                let made = make(&parts, &making, &mut |_| !stop.load(Ordering::SeqCst));
                if let Err(why) = made {
                    let _ = fs::remove_file(&making);
                    let stopped = stop.load(Ordering::SeqCst);
                    return Err(if stopped {
                        STOPPED.into()
                    } else {
                        format!("받은 모델을 바꾸지 못했습니다: {why}")
                    });
                }
                fs::rename(&making, &whole)
            }
        }
        .map_err(|e| e.to_string())?;
        // only the room it takes
        let _ = fs::remove_dir_all(&parts);
    }
    let _ = fs::remove_dir(folder.join("parts"));
    Ok(())
}

/// Gets `url` as `to`, from where the part that is here ends, and lets it have
/// its name only once it is what `source` says.
fn fetch(
    url: &str,
    source: &Source,
    to: &Path,
    stop: &AtomicBool,
    tell: &dyn Fn(&'static str, u64),
) -> Result<(), String> {
    if to.is_file() {
        return Ok(());
    }
    let part = part(to);
    let size = || fs::metadata(&part).map_or(0, |of| of.len());
    let mut tries = 0;
    while size() < source.size {
        let had = size();
        let got = tauri::async_runtime::block_on(async {
            let stopped = async {
                while !stop.load(Ordering::SeqCst) {
                    tokio::time::sleep(Duration::from_millis(200)).await;
                }
            };
            tokio::select! {
                got = more(url, &part, had, source.size, tell) => got,
                () = stopped => Err(Broken::For(STOPPED.into())),
            }
        });
        match got {
            Ok(()) => {}
            Err(Broken::For(why)) => return Err(why),
            Err(Broken::Now(why)) => {
                tries = if size() > had { 0 } else { tries + 1 };
                if tries == TRIES {
                    return Err(format!("모델을 받다가 연결이 끊겼습니다: {why}"));
                }
                std::thread::sleep(Duration::from_secs(1));
            }
        }
    }
    tell("check", source.size);
    let hash = crate::files::hash_of(&part).map_err(|e| e.to_string())?;
    if size() != source.size || hash != source.sha256 {
        let _ = fs::remove_file(&part);
        return Err(format!(
            "받은 파일({})이 원본과 달라 지웠습니다. 다시 받으세요",
            name(source)
        ));
    }
    fs::rename(&part, to).map_err(|e| e.to_string())
}

enum Broken {
    /// The connection, which may be back.
    Now(String),
    For(String),
}

/// Adds to `part`, of `had` bytes, what `url` has after them.
async fn more(
    url: &str,
    part: &Path,
    had: u64,
    size: u64,
    tell: &dyn Fn(&'static str, u64),
) -> Result<(), Broken> {
    let now = |e: reqwest::Error| Broken::Now(e.without_url().to_string());
    let disk = |e: std::io::Error| Broken::For(format!("받은 모델을 쓰지 못했습니다: {e}"));
    // as for GitHub (feedback/github.rs)
    #[allow(deprecated)]
    let _ = rustls::crypto::ring::default_provider().install_default();
    let mut response = reqwest::Client::builder()
        .user_agent("hossam-lecture-studio")
        .https_only(!cfg!(test))
        .connect_timeout(Duration::from_secs(20))
        .read_timeout(Duration::from_secs(30))
        .build()
        .map_err(now)?
        .get(url)
        .header("Range", format!("bytes={had}-"))
        .send()
        .await
        .map_err(now)?;
    let (mut file, mut at) = match response.status().as_u16() {
        206 => (OpenOptions::new().append(true).create(true).open(part), had),
        // the whole of it, whatever was asked for
        200 => (File::create(part), 0),
        status @ (408 | 429 | 500..) => return Err(Broken::Now(status.to_string())),
        status => {
            return Err(Broken::For(format!(
                "모델을 받지 못했습니다. huggingface.co의 답: {status}"
            )))
        }
    };
    let file = file
        .as_mut()
        .map_err(|e| disk(std::io::Error::new(e.kind(), e.to_string())))?;
    while let Some(bytes) = response.chunk().await.map_err(now)? {
        file.write_all(&bytes).map_err(disk)?;
        at += bytes.len() as u64;
        tell("get", at);
        if at > size {
            break;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{BufRead, BufReader};
    use std::net::TcpListener;

    /// The SHA-256 of `BYTES`.
    const HASH: &str = "df1329c8b6c7cf3740bbe2f8bab34d253a8d9534a79dceea18177081fdf9f0e9";
    const BYTES: [u8; 1000] = [7; 1000];

    fn fresh(name: &str) -> PathBuf {
        let folder = std::env::temp_dir().join(format!("hls-models-{name}-{}", std::process::id()));
        let _ = fs::remove_dir_all(&folder);
        fs::create_dir_all(&folder).unwrap();
        folder
    }

    /// A server of `BYTES` that breaks off after `each` of them, and what it was asked for.
    fn serve(each: usize) -> (String, Arc<Mutex<Vec<usize>>>) {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let url = format!("http://{}/model", listener.local_addr().unwrap());
        let asked = Arc::new(Mutex::new(Vec::new()));
        let kept = asked.clone();
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                let mut stream = stream.unwrap();
                let lines = BufReader::new(stream.try_clone().unwrap()).lines();
                let head: Vec<String> = lines
                    .map_while(Result::ok)
                    .take_while(|line| !line.is_empty())
                    .collect();
                let range = head.iter().find_map(|line| {
                    let line = line.to_lowercase();
                    let from = line.strip_prefix("range: bytes=")?;
                    from.strip_suffix('-')?.parse::<usize>().ok()
                });
                let from = range.unwrap();
                kept.lock().unwrap().push(from);
                let left = BYTES.len() - from;
                let head =
                    format!("HTTP/1.1 206 Partial Content\r\nContent-Length: {left}\r\n\r\n");
                let _ = stream.write_all(head.as_bytes());
                let _ = stream.write_all(&BYTES[from..][..left.min(each)]);
            }
        });
        (url, asked)
    }

    #[test]
    fn a_broken_connection_is_gone_on_with() {
        let folder = fresh("broken");
        let (url, asked) = serve(400);
        let file = folder.join("model");
        fs::write(part(&file), &BYTES[..100]).unwrap();
        let source = source("a/model", 1000, HASH);
        fetch(&url, &source, &file, &AtomicBool::new(false), &|_, _| {}).unwrap();
        assert_eq!(fs::read(&file).unwrap(), BYTES);
        assert_eq!(*asked.lock().unwrap(), [100, 500, 900]);
        fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_file_that_is_another_is_not_kept() {
        let folder = fresh("another");
        let (url, _) = serve(1000);
        let file = folder.join("model");
        let mut other = BYTES;
        other[3] = 0;
        fs::write(part(&file), &other[..500]).unwrap();
        let source = source("a/model", 1000, HASH);
        let got = fetch(&url, &source, &file, &AtomicBool::new(false), &|_, _| {});
        assert!(got.is_err_and(|why| why.contains("원본과 달라")));
        assert!(!file.exists() && !part(&file).exists());
        fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn a_stop_keeps_what_is_here() {
        let folder = fresh("stop");
        let (url, _) = serve(1000);
        let file = folder.join("model");
        fs::write(part(&file), &BYTES[..500]).unwrap();
        // more than the server has, so that it would go on asking
        let source = source("a/model", 2000, HASH);
        let got = fetch(&url, &source, &file, &AtomicBool::new(true), &|_, _| {});
        assert_eq!(got, Err(STOPPED.into()));
        assert!(fs::metadata(part(&file)).unwrap().len() >= 500);
        fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn the_room_is_that_of_the_fullest_moment() {
        let folder = fresh("room");
        let size = |piece: &Piece| piece.sources.iter().map(|source| source.size).sum::<u64>();
        // the codec made and its sources gone, then the talker's sources beside it
        let both = CODEC.size + size(&OWN) + OWN.size + SPARE;
        let ids = |ids: &[&str]| pieces(&ids.iter().map(|id| id.to_string()).collect::<Vec<_>>());
        assert_eq!(room(&folder, &ids(&["own"])), both);
        assert_eq!(room(&folder, &ids(&["hear"])), size(&HEAR) + SPARE);
        assert_eq!(ids(&["own", "preset"]).len(), 3);
        fs::write(folder.join(CODEC.file), "").unwrap();
        assert_eq!(room(&folder, &ids(&["own"])), both - CODEC.size);
        fs::write(folder.join(OWN.file), "").unwrap();
        assert_eq!(room(&folder, &ids(&["own"])), 0);
        fs::remove_dir_all(folder).unwrap();
    }

    #[test]
    fn what_was_being_made_is_deleted_too() {
        let folder = fresh("deleted");
        let own = folder.join(OWN.file);
        fs::write(part(&own), "half").unwrap();
        fs::create_dir_all(OWN.parts(&folder)).unwrap();
        // what the other voice, which is here whole, uses too
        for file in [PRESET.file, CODEC.file, HEAR.file] {
            fs::write(folder.join(file), "").unwrap();
        }
        delete(&folder, "own".into()).unwrap();
        assert!(!part(&own).exists() && !OWN.parts(&folder).exists());
        assert!(folder.join(PRESET.file).exists() && folder.join(CODEC.file).exists());
        fs::remove_dir_all(folder).unwrap();
    }
}
