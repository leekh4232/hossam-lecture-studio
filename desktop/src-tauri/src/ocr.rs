//! The text in the pictures of the page shown, for the app's MCP (DESIGN
//! 「AI 연결(MCP)」 그림 속 글자): a picture of code in a document gives its
//! code as text, its lines indented as the picture shows them. The system
//! reads it, on this computer only: Vision on macOS (swift/Ocr.swift),
//! Windows.Media.Ocr on Windows. Only as the MCP's 지금 화면 asks.

use serde::Deserialize;
use tauri::WebviewWindow;

/// A run of text on one line of a picture, in the picture's pixels from its top left.
#[derive(Deserialize)]
struct Piece {
    x: f64,
    y: f64,
    w: f64,
    h: f64,
    text: String,
}

/// The text of each picture at `rects` of the window (CSS pixels: left, top,
/// width, height), whose page is `view` wide and high; empty where none.
#[cfg(target_os = "macos")]
pub fn read(
    window: &WebviewWindow,
    rects: &[[f64; 4]],
    _view: [f64; 2],
) -> Result<Vec<String>, String> {
    extern "C" {
        fn hv_ocr(bytes: *const u8, count: isize) -> *mut std::ffi::c_char;
    }
    #[derive(Deserialize)]
    struct Said {
        #[serde(default)]
        pieces: Vec<Piece>,
        error: Option<String>,
    }

    rects
        .iter()
        .map(|&rect| {
            // a picture of the screen's own pixels on a Retina screen: small text stays readable
            let png = crate::snapshot::png(window, rect, 2.0)?;
            let said =
                crate::record::mac::take(unsafe { hv_ocr(png.as_ptr(), png.len() as isize) })
                    .unwrap_or_default();
            let said: Said = serde_json::from_str(&said).map_err(|e| e.to_string())?;
            match said.error {
                Some(error) => Err(format!("글자 인식이 멈췄습니다: {error}")),
                None => Ok(lay_out(said.pieces)),
            }
        })
        .collect()
}

/// As on macOS: WebView2 gives the whole web view, whose pictures are cut out of it.
#[cfg(windows)]
pub fn read(
    window: &WebviewWindow,
    rects: &[[f64; 4]],
    view: [f64; 2],
) -> Result<Vec<String>, String> {
    use windows::core::HSTRING;
    use windows::Globalization::Language;
    use windows::Graphics::Imaging::{
        BitmapAlphaMode, BitmapBounds, BitmapDecoder, BitmapPixelFormat, BitmapTransform,
        ColorManagementMode, ExifOrientationMode,
    };
    use windows::Media::Ocr::OcrEngine;
    use windows::Storage::Streams::IRandomAccessStream;
    use windows::Win32::System::Com::{CoInitializeEx, COINIT_MULTITHREADED};
    use windows::Win32::System::WinRT::{CreateRandomAccessStreamOverStream, BSOS_DEFAULT};
    use windows::Win32::UI::Shell::SHCreateMemStream;

    let _ = unsafe { CoInitializeEx(None, COINIT_MULTITHREADED) };
    // the languages of the user's profile, else English; a Windows with
    // neither has no recognizer, and the pictures are not read
    let engine = OcrEngine::TryCreateFromUserProfileLanguages()
        .or_else(|_| {
            let english = Language::CreateLanguage(&HSTRING::from("en-US"))?;
            OcrEngine::TryCreateFromLanguage(&english)
        })
        .map_err(|_| {
            "이 Windows에 사용자 언어와 영어의 글자 인식(OCR)이 없어 그림 속 글자를 읽지 않았습니다. 설정 > 시간 및 언어 > 언어에서 언어 팩의 「광학 문자 인식」을 설치하면 읽습니다".to_string()
        })?;
    let png = crate::snapshot::png(window, [0.0, 0.0, view[0], view[1]], 1.0)?;
    let run = || -> windows::core::Result<Vec<String>> {
        let memory = unsafe { SHCreateMemStream(Some(png.as_slice())) }
            .ok_or_else(windows::core::Error::empty)?;
        let stream: IRandomAccessStream =
            unsafe { CreateRandomAccessStreamOverStream(&memory, BSOS_DEFAULT)? };
        let decoder = BitmapDecoder::CreateAsync(&stream)?.join()?;
        let (width, height) = (decoder.PixelWidth()?, decoder.PixelHeight()?);
        // the screen's pixels to a CSS pixel of the page
        let k = width as f64 / view[0].max(1.0);
        let most = OcrEngine::MaxImageDimension()? as f64;
        rects
            .iter()
            .map(|&[x, y, w, h]| {
                let at = |v: f64, max: u32| ((v * k).max(0.0) as u32).min(max);
                let (x0, y0) = (at(x, width), at(y, height));
                let (x1, y1) = (at(x + w, width), at(y + h, height));
                if x1 <= x0 || y1 <= y0 {
                    return Ok(String::new());
                }
                // a picture larger than the recognizer takes is made smaller, the whole web view with it
                let small = (most / (x1 - x0).max(y1 - y0) as f64).min(1.0);
                let s = |v: u32| (v as f64 * small) as u32;
                let transform = BitmapTransform::new()?;
                if small < 1.0 {
                    transform.SetScaledWidth(s(width))?;
                    transform.SetScaledHeight(s(height))?;
                }
                transform.SetBounds(BitmapBounds {
                    X: s(x0),
                    Y: s(y0),
                    Width: s(x1 - x0).max(1),
                    Height: s(y1 - y0).max(1),
                })?;
                let bitmap = decoder
                    .GetSoftwareBitmapTransformedAsync(
                        BitmapPixelFormat::Bgra8,
                        BitmapAlphaMode::Premultiplied,
                        &transform,
                        ExifOrientationMode::IgnoreExifOrientation,
                        ColorManagementMode::DoNotColorManage,
                    )?
                    .join()?;
                let lines = engine.RecognizeAsync(&bitmap)?.join()?.Lines()?;
                let mut pieces = vec![];
                for i in 0..lines.Size()? {
                    let words = lines.GetAt(i)?.Words()?;
                    for j in 0..words.Size()? {
                        let word = words.GetAt(j)?;
                        let r = word.BoundingRect()?;
                        pieces.push(Piece {
                            x: r.X.into(),
                            y: r.Y.into(),
                            w: r.Width.into(),
                            h: r.Height.into(),
                            text: word.Text()?.to_string(),
                        });
                    }
                }
                Ok(lay_out(pieces))
            })
            .collect()
    };
    run().map_err(|e| format!("글자 인식이 멈췄습니다: {}", e.message()))
}

#[cfg(not(any(target_os = "macos", windows)))]
pub fn read(
    _window: &WebviewWindow,
    _rects: &[[f64; 4]],
    _view: [f64; 2],
) -> Result<Vec<String>, String> {
    Err("이 운영체제에서는 그림 속 글자를 읽지 않습니다".into())
}

/// How many characters wide `text` is in a font of code: two for Hangul and CJK.
fn cells(text: &str) -> usize {
    text.chars()
        .map(|c| if c as u32 >= 0x1100 { 2 } else { 1 })
        .sum::<usize>()
        .max(1)
}

fn median(mut values: Vec<f64>) -> f64 {
    values.sort_by(f64::total_cmp);
    values.get(values.len() / 2).copied().unwrap_or(0.0)
}

/// The text of a picture's pieces as its lines show it: from the top, each
/// line indented by how far it starts right of the line most to the left, in
/// spaces as wide as a character there, its pieces as far apart, and an empty
/// line where the lines leave room for one.
fn lay_out(mut pieces: Vec<Piece>) -> String {
    pieces.retain(|piece| !piece.text.trim().is_empty() && piece.h > 0.0);
    if pieces.is_empty() {
        return String::new();
    }
    let cell = median(pieces.iter().map(|p| p.w / cells(&p.text) as f64).collect()).max(1.0);
    let line = median(pieces.iter().map(|p| p.h).collect());
    let middle = |p: &Piece| p.y + p.h / 2.0;
    pieces.sort_by(|a, b| middle(a).total_cmp(&middle(b)));
    let mut rows: Vec<Vec<Piece>> = vec![];
    for piece in pieces {
        match rows.last_mut() {
            Some(row) if (middle(&piece) - middle(&row[0])).abs() < row[0].h.min(piece.h) / 2.0 => {
                row.push(piece)
            }
            _ => rows.push(vec![piece]),
        }
    }
    for row in &mut rows {
        row.sort_by(|a, b| a.x.total_cmp(&b.x));
    }
    let left = rows
        .iter()
        .map(|row| row[0].x)
        .fold(f64::INFINITY, f64::min);
    let spaces = |gap: f64| " ".repeat((gap / cell).round().max(0.0) as usize);
    let mut out: Vec<String> = vec![];
    let mut above: Option<f64> = None;
    for row in rows {
        if above.is_some_and(|y| middle(&row[0]) - y > line * 1.8) {
            out.push(String::new());
        }
        above = Some(middle(&row[0]));
        let mut text = spaces(row[0].x - left);
        let mut end = row[0].x;
        for (i, piece) in row.iter().enumerate() {
            if i > 0 {
                text += &spaces((piece.x - end).max(cell));
            }
            text += piece.text.trim();
            end = piece.x + piece.w;
        }
        out.push(text);
    }
    out.join("\n")
}

#[cfg(test)]
mod tests {
    use super::*;

    fn piece(x: f64, y: f64, text: &str) -> Piece {
        Piece {
            x,
            y,
            w: 10.0 * text.len() as f64,
            h: 16.0,
            text: text.into(),
        }
    }

    #[test]
    fn the_lines_keep_their_indent_and_order() {
        let pieces = vec![
            piece(60.0, 20.0, "return x"),
            piece(20.0, 0.0, "def f(x):"),
            piece(20.0, 80.0, "print(f(1))"),
        ];
        assert_eq!(lay_out(pieces), "def f(x):\n    return x\n\nprint(f(1))");
    }

    #[test]
    fn pieces_of_one_line_are_spaced_apart() {
        let pieces = vec![piece(70.0, 1.0, "= 1"), piece(0.0, 0.0, "x")];
        assert_eq!(lay_out(pieces), "x      = 1");
    }
}
