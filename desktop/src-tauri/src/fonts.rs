//! The fonts of this computer for the viewer's text boxes, in place of
//! Chrome's Local Font Access (`queryLocalFonts`), which the web views lack
//! (ARCHITECTURE 「크롬 의존 대체표」). The list is read once, when first asked for.

use std::sync::OnceLock;

use fontdb::{Database, Source, Style};
use serde::Serialize;
use tauri::ipc::Response;

/// A font as `queryLocalFonts` describes it.
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Font {
    postscript_name: String,
    full_name: String,
    family: String,
    style: String,
}

fn database() -> &'static Database {
    static FONTS: OnceLock<Database> = OnceLock::new();
    FONTS.get_or_init(|| {
        let mut fonts = Database::new();
        fonts.load_system_fonts();
        fonts
    })
}

/// The style of a face as font files name it: Regular, Bold, Light Italic.
fn style_name(face: &fontdb::FaceInfo) -> String {
    let weight = match face.weight.0 {
        0..=149 => "Thin",
        150..=249 => "ExtraLight",
        250..=349 => "Light",
        350..=449 => "Regular",
        450..=549 => "Medium",
        550..=649 => "SemiBold",
        650..=749 => "Bold",
        750..=849 => "ExtraBold",
        _ => "Black",
    };
    match (face.style, weight) {
        (Style::Normal, _) => weight.to_string(),
        (_, "Regular") => "Italic".to_string(),
        (_, weight) => format!("{weight} Italic"),
    }
}

#[tauri::command]
pub async fn list_fonts() -> Vec<Font> {
    database()
        .faces()
        .filter_map(|face| {
            let family = face.families.first()?.0.clone();
            let style = style_name(face);
            let full_name = if style == "Regular" {
                family.clone()
            } else {
                format!("{family} {style}")
            };
            Some(Font {
                postscript_name: face.post_script_name.clone(),
                full_name,
                family,
                style,
            })
        })
        .collect()
}

/// The file of the font of PostScript name `name`, raw: the whole file, which
/// holds the font with others when it is a collection.
#[tauri::command]
pub async fn read_font(name: String) -> Result<Response, String> {
    let face = database()
        .faces()
        .find(|face| face.post_script_name == name)
        .ok_or("no such font")?;
    match &face.source {
        Source::File(path) => std::fs::read(path)
            .map(Response::new)
            .map_err(|e| e.to_string()),
        Source::Binary(data) => Ok(Response::new((**data).as_ref().to_vec())),
    }
}
