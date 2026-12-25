//! The MP4 a recording ends as (DESIGN 「녹화」 파일): YouTube asks for the
//! movie's index (`moov`) before its samples (`mdat`), "Fast Start". The
//! system's writer is asked for it; should it write the index after the
//! samples, it is moved to the front here, the samples' offsets (`stco`,
//! `co64`) moved with it.

use std::fs::File;
use std::io::{self, BufReader, Read, Seek, SeekFrom, Write};
use std::path::Path;

/// A box at the top of the file: its type, where it starts, and its size.
#[derive(Debug, Clone, Copy)]
struct TopBox {
    kind: [u8; 4],
    start: u64,
    size: u64,
}

/// The boxes at the top of `file`.
fn top_boxes(file: &mut File) -> io::Result<Vec<TopBox>> {
    let len = file.metadata()?.len();
    let mut boxes = Vec::new();
    let mut start = 0;
    while start + 8 <= len {
        file.seek(SeekFrom::Start(start))?;
        let mut head = [0u8; 16];
        file.read_exact(&mut head[..8])?;
        let mut size = u32::from_be_bytes(head[..4].try_into().unwrap()) as u64;
        if size == 1 {
            file.read_exact(&mut head[8..])?;
            size = u64::from_be_bytes(head[8..].try_into().unwrap());
        } else if size == 0 {
            size = len - start;
        }
        if size < 8 || start + size > len {
            return Err(io::Error::new(
                io::ErrorKind::InvalidData,
                "a box goes past the end of the file",
            ));
        }
        boxes.push(TopBox {
            kind: head[4..8].try_into().unwrap(),
            start,
            size,
        });
        start += size;
    }
    Ok(boxes)
}

/// Moves the index of the MP4 at `path` before its samples, unless it is
/// there already; true when it moved it. The file is written anew beside it
/// and put in its place (files::replace), so that it is never half moved:
/// should that fail, the file stays as it was, and the copy goes.
pub fn fast_start(path: &Path) -> io::Result<bool> {
    let mut file = File::open(path)?;
    let boxes = top_boxes(&mut file)?;
    let find = |kind: &[u8; 4]| boxes.iter().position(|b| &b.kind == kind);
    let (Some(moov), Some(mdat)) = (find(b"moov"), find(b"mdat")) else {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "no moov or mdat",
        ));
    };
    if moov < mdat {
        return Ok(false);
    }
    let index = boxes[moov];
    let mut moov_bytes = vec![0; index.size as usize];
    file.seek(SeekFrom::Start(index.start))?;
    file.read_exact(&mut moov_bytes)?;
    // everything from the first mdat on moves later by the index's size
    let first_moved = boxes[mdat].start;
    shift_offsets(&mut moov_bytes[8..], first_moved, index.size)?;

    // the closure owns the file, so that it is closed before the copy takes its place
    crate::files::replace(path, move |out| {
        for (i, b) in boxes.iter().enumerate() {
            if i == mdat {
                out.write_all(&moov_bytes)?;
            }
            if i != moov {
                file.seek(SeekFrom::Start(b.start))?;
                io::copy(&mut BufReader::new((&mut file).take(b.size)), out)?;
            }
        }
        Ok(())
    })?;
    Ok(true)
}

/// The boxes inside the index that hold boxes.
const CONTAINERS: [&[u8; 4]; 5] = [b"trak", b"mdia", b"minf", b"stbl", b"edts"];

/// Adds `by` to every sample offset at or after `from` in the boxes of `data`.
fn shift_offsets(data: &mut [u8], from: u64, by: u64) -> io::Result<()> {
    let bad = || {
        io::Error::new(
            io::ErrorKind::InvalidData,
            "a box of the index goes past its end",
        )
    };
    let mut at = 0;
    while at + 8 <= data.len() {
        let size = u32::from_be_bytes(data[at..at + 4].try_into().unwrap()) as usize;
        if size < 8 || at + size > data.len() {
            return Err(bad());
        }
        let kind: [u8; 4] = data[at + 4..at + 8].try_into().unwrap();
        let body = &mut data[at + 8..at + size];
        if CONTAINERS.contains(&&kind) {
            shift_offsets(body, from, by)?;
        } else if &kind == b"stco" || &kind == b"co64" {
            let wide = &kind == b"co64";
            let count =
                u32::from_be_bytes(body.get(4..8).ok_or_else(bad)?.try_into().unwrap()) as usize;
            let width = if wide { 8 } else { 4 };
            if body.len() < 8 + count * width {
                return Err(bad());
            }
            for i in 0..count {
                let cell = &mut body[8 + i * width..8 + (i + 1) * width];
                let offset = if wide {
                    u64::from_be_bytes(cell.try_into().unwrap())
                } else {
                    u32::from_be_bytes(cell.try_into().unwrap()) as u64
                };
                if offset < from {
                    continue;
                }
                let shifted = offset + by;
                if wide {
                    cell.copy_from_slice(&shifted.to_be_bytes());
                } else {
                    let shifted = u32::try_from(shifted)
                        .map_err(|_| io::Error::other("an offset no longer fits in stco"))?;
                    cell.copy_from_slice(&shifted.to_be_bytes());
                }
            }
        }
        at += size;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    fn boxed(kind: &[u8; 4], body: &[u8]) -> Vec<u8> {
        let mut out = ((body.len() + 8) as u32).to_be_bytes().to_vec();
        out.extend_from_slice(kind);
        out.extend_from_slice(body);
        out
    }

    #[test]
    fn moves_the_index_before_the_samples() {
        let ftyp = boxed(b"ftyp", b"isom\0\0\0\0isomavc1");
        let mdat = boxed(b"mdat", b"SAMPLES!");
        let sample_at = (ftyp.len() + 8) as u32;
        let mut stco = vec![0, 0, 0, 0, 0, 0, 0, 1];
        stco.extend_from_slice(&sample_at.to_be_bytes());
        let stbl = boxed(b"stbl", &boxed(b"stco", &stco));
        let trak = boxed(b"trak", &boxed(b"mdia", &boxed(b"minf", &stbl)));
        let moov = boxed(b"moov", &trak);
        let dir = std::env::temp_dir().join(format!("hv-mp4-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("a.mp4");
        std::fs::write(&path, [ftyp.clone(), mdat.clone(), moov.clone()].concat()).unwrap();

        assert!(fast_start(&path).unwrap());
        let out = std::fs::read(&path).unwrap();
        assert_eq!(out.len(), ftyp.len() + mdat.len() + moov.len());
        assert_eq!(&out[ftyp.len() + 4..ftyp.len() + 8], b"moov");
        // the offset in stco points at the samples again
        let cell = out.len() - mdat.len() - 4;
        let offset = u32::from_be_bytes(out[cell..cell + 4].try_into().unwrap()) as usize;
        assert_eq!(&out[offset..offset + 8], b"SAMPLES!");
        // once in front, it stays
        assert!(!fast_start(&path).unwrap());
        std::fs::remove_dir_all(dir).unwrap();
    }
}
