//! Why the app died, kept in a file of its data folder (`errors.log`): the
//! panics of its threads and, on Windows, the pages whose process ended. It
//! stays on this computer; the system's own reports have the crashes that are
//! no panics.

use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::OnceLock;

const FILE: &str = "errors.log";
/// The file starts anew once it is larger, in bytes; the one before stays beside it.
const MOST: u64 = 256 * 1024;

static FOLDER: OnceLock<PathBuf> = OnceLock::new();

/// Keeps every panic from now on in `folder`, besides what the program prints of it.
pub fn keep_in(folder: &Path) {
    let _ = FOLDER.set(folder.to_path_buf());
    let print = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |panic| {
        let thread = std::thread::current();
        log(&format!(
            "panic in thread {}: {panic}\n{}",
            thread.name().unwrap_or("?"),
            std::backtrace::Backtrace::force_capture()
        ));
        print(panic);
    }));
}

/// Adds `text` to the file, with the time (seconds since 1970, UTC) and the version of the app.
pub fn log(text: &str) {
    if let Some(folder) = FOLDER.get() {
        let _ = add(folder, text);
    }
}

fn add(folder: &Path, text: &str) -> std::io::Result<()> {
    std::fs::create_dir_all(folder)?;
    let path = folder.join(FILE);
    if std::fs::metadata(&path).is_ok_and(|info| info.len() > MOST) {
        std::fs::rename(&path, folder.join("errors.before.log"))?;
    }
    let mut file = std::fs::File::options()
        .create(true)
        .append(true)
        .open(path)?;
    let now = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |time| time.as_secs());
    writeln!(file, "[{now}] {} {text}\n", env!("CARGO_PKG_VERSION"))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_file_starts_anew_once_it_is_large() {
        let folder = std::env::temp_dir().join(format!("hv-died-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&folder);
        add(&folder, "one").unwrap();
        add(&folder, &"x".repeat(MOST as usize)).unwrap();
        let read = |name: &str| std::fs::read_to_string(folder.join(name)).unwrap();
        assert!(read(FILE).contains("one"));
        add(&folder, "three").unwrap();
        assert!(read(FILE).contains("three") && !read(FILE).contains("one"));
        assert!(read("errors.before.log").contains("one"));
        std::fs::remove_dir_all(folder).unwrap();
    }
}
