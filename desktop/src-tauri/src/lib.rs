//! Hossam Lecture Studio: the PDF viewer of the Hossam PDF Viewer extension in the
//! tabs of one window of one app (DESIGN 「열기」, 「창과 탭」). The Rust side
//! only does files, windows and the system; drawing and PDF work happen in
//! the web view (ARCHITECTURE 「모듈 경계」).

mod ai;
mod awake;
mod broadcast;
mod capture;
mod class;
mod credential;
mod died;
mod docs;
#[cfg(windows)]
mod drop_win;
mod ending;
mod export;
mod feedback;
mod files;
mod fonts;
#[cfg(windows)]
mod guard_win;
mod html;
mod lesson;
mod mcp;
mod menu;
mod ocr;
#[cfg(target_os = "macos")]
mod quit;
mod record;
mod slidev;
mod snapshot;
mod speech;
mod store;
#[cfg(feature = "test-driver")]
mod test_driver;
mod update;
mod youtube;

use tauri::{DragDropEvent, Manager, RunEvent, WebviewWindow, WindowEvent};

/// Prints the window's page with the system's print sheet (macOS, where the
/// web view does not print for `window.print()`).
#[tauri::command]
fn print_window(window: WebviewWindow) -> Result<(), String> {
    window.print().map_err(|e| e.to_string())
}

/// Files dropped on the window open as documents picked (macOS; ARCHITECTURE
/// 「크롬 의존 대체표」); the window asked to close keeps its place for the next
/// run (창 크기·자리 기억), and the window closed has no tabs any more. On
/// Windows the menu under the title goes in full screen, which the page has
/// to itself, as in the extension, and the broadcast's badge follows it. The
/// app's window is the only one of it: not the hidden window of 「PDF로
/// 내보내기」, the broadcast's windows nor the small one of a recording, which
/// closes with the app's window, so that the app still ends with it.
fn on_window_event(window: &tauri::Window, event: &WindowEvent) {
    if window.label() != docs::MAIN {
        return;
    }
    match event {
        WindowEvent::CloseRequested { .. } => {
            docs::keep_place(window);
            // the question about changes not saved shows in the window, which may be minimized
            if window.state::<docs::Tabs>().unsaved() {
                if let Some(window) = window.get_webview_window(docs::MAIN) {
                    docs::to_front(&window);
                }
            }
        }
        WindowEvent::DragDrop(DragDropEvent::Drop { paths, .. }) if !paths.is_empty() => {
            docs::open_dropped(window, paths.clone());
        }
        WindowEvent::Destroyed => {
            record::info::close(window.app_handle());
            broadcast::close_windows(window.app_handle());
            lesson::stage::close(window.app_handle());
            export::close(window.app_handle());
            feedback::close(window.app_handle());
            youtube::close(window.app_handle());
            *window.state::<docs::Tabs>().now.lock().unwrap() = Default::default();
            menu::forget(window.app_handle(), window.label());
            menu::refresh(window.app_handle());
        }
        WindowEvent::Resized(_) => {
            #[cfg(windows)]
            {
                let full = window.is_fullscreen().unwrap_or(false);
                if window.is_menu_visible().unwrap_or(!full) == full {
                    let _ = if full {
                        window.hide_menu()
                    } else {
                        window.show_menu()
                    };
                }
            }
            broadcast::follow_full_screen(window.app_handle());
        }
        _ => {}
    }
}

/// What goes on in the app that closing its window would cut off, and that the
/// window's page does not know of, for it to ask about.
#[derive(serde::Serialize)]
struct ClosingWork {
    uploading: bool,
    exporting: bool,
}

#[tauri::command]
fn closing_work(app: tauri::AppHandle) -> ClosingWork {
    ClosingWork {
        uploading: youtube::uploading(&app),
        exporting: export::busy(),
    }
}

/// Ends what goes on as the app does; what is ended already stays so. Those
/// that may take seconds (the file of a recording made whole) come last.
fn end_work(app: &tauri::AppHandle) {
    feedback::settle_on_exit(app);
    lesson::cancel_on_exit(app);
    class::end_on_exit(app);
    app.state::<lesson::voice::Readings>().end();
    slidev::stop_all(app);
    app.state::<speech::tool::Tool>().stop();
    broadcast::end_on_exit(app);
    record::end_on_exit(app);
}

/// The last window is gone. What goes on ends on a thread of its own, so that
/// a document opened meanwhile, which the system or a second run hands to this
/// one, still gets a window; the app ends only when none came. An update goes
/// in here and not as the app exits (`RunEvent::Exit`), which a log off or shut
/// down comes to as well, and where the documents opened are heard no more.
fn end_unless_opened(app: &tauri::AppHandle) {
    let app = app.clone();
    std::thread::spawn(move || {
        end_work(&app);
        let ended = app.clone();
        let _ = app.run_on_main_thread(move || {
            if docs::has_window(&ended) {
                return;
            }
            docs::hold(&ended);
            std::thread::spawn(move || {
                update::put_in(&ended);
                ended.exit(0);
            });
        });
    });
}

/// The handler of the app's commands, and of `$extra` too.
macro_rules! commands {
    ($($extra:path),*) => {
        tauri::generate_handler![
            files::read_file,
            files::read_near,
            html::html_open,
            html::open_beside,
            slidev::slidev_find,
            slidev::slidev_start,
            slidev::slidev_stop,
            slidev::slidev_install,
            mcp::mcp_state,
            mcp::mcp_set,
            mcp::mcp_answer,
            ai::ai_find,
            ai::ai_open,
            files::write_file,
            files::write_after,
            files::hash_file,
            files::pick_open,
            files::pick_save,
            files::save_download,
            export::export_pdf,
            store::store_all,
            store::store_get,
            store::store_put,
            store::store_delete,
            store::kept_put,
            store::kept_record,
            store::kept_info,
            store::kept_get,
            store::kept_list,
            store::kept_delete,
            store::file_gone,
            fonts::list_fonts,
            fonts::read_font,
            docs::open_document,
            docs::open_linked,
            menu::open_web,
            docs::take_openings,
            docs::remember_opening,
            docs::tabs_changed,
            feedback::feedback_show,
            youtube::youtube_show,
            menu::open_page,
            menu::menu_keys,
            record::rec_info,
            record::rec_permit,
            record::rec_open_settings,
            record::rec_start,
            record::rec_go,
            record::rec_pause,
            record::rec_stop,
            record::rec_closed,
            record::rec_reveal,
            record::rec_pick_folder,
            record::rec_meter,
            record::rec_meter_stop,
            record::rec_levels,
            lesson::lesson_read,
            lesson::save::lesson_stamp,
            lesson::save::lesson_save,
            lesson::stage::lesson_stage,
            lesson::begin::draft_begin,
            lesson::approve::draft_standing,
            lesson::approve::draft_approve,
            lesson::approve::draft_glance,
            lesson::approve::open_source,
            lesson::finish::finish_seal,
            lesson::finish::finish_standing,
            lesson::finish::finish_glance,
            lesson::finish::finish_write,
            lesson::finish::finish_cover,
            lesson::finish::finish_redo,
            lesson::finish::finish_approve,
            lesson::voice::voice_parts,
            lesson::voice::voice_open,
            lesson::voice::voice_go,
            lesson::voice::voice_mark,
            lesson::voice::voice_pause,
            lesson::voice::voice_cut,
            lesson::voice::voice_level,
            lesson::voice::voice_close,
            lesson::voice::voice_make,
            lesson::speak::voice_say,
            lesson::speak::voice_say_stop,
            lesson::speak::voice_accept,
            speech::own::voice_own,
            speech::own::voice_own_open,
            speech::own::voice_own_keep,
            speech::own::voice_own_sound,
            speech::own::voice_own_delete,
            speech::models::voice_models,
            speech::models::voice_models_get,
            speech::models::voice_models_stop,
            speech::models::voice_models_delete,
            lesson::lesson_folder,
            lesson::lesson_make_begin,
            lesson::lesson_make_sound,
            lesson::lesson_make_picture,
            lesson::lesson_make_again,
            lesson::lesson_make_cover,
            lesson::lesson_make_end,
            lesson::lesson_make_cancel,
            class::class_begin,
            class::class_deck,
            class::class_document,
            class::class_go,
            class::class_note,
            class::class_pause,
            class::class_stop,
            class::class_level,
            class::class_left,
            class::class_kept,
            class::class_finish,
            class::class_drop,
            broadcast::broadcast_status,
            broadcast::broadcast_choices,
            broadcast::broadcast_preview,
            broadcast::broadcast_toggle,
            broadcast::broadcast_toggle_pause,
            broadcast::broadcast_start,
            broadcast::broadcast_stop,
            broadcast::broadcast_pause,
            broadcast::broadcast_mic,
            broadcast::broadcast_kick,
            broadcast::broadcast_retarget,
            broadcast::broadcast_open_settings,
            broadcast::broadcast_dismiss,
            update::update_cancel,
            update::update_restart,
            closing_work,
            print_window
            $(, $extra)*
        ]
    };
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    // an AI's stdio carried to the app's MCP server: before the single run,
    // which would hand the arguments to the app as documents (mcp.rs)
    let mut args = std::env::args().skip(1);
    match args.next().as_deref() {
        Some("--mcp-stdio") => {
            return mcp::bridge(args.next().and_then(|port| port.parse().ok()));
        }
        // the voice engine, in a process of its own (speech/)
        Some("--voice") => return speech::serve(),
        _ => {}
    }
    let builder = tauri::Builder::default()
        // first, so that a second run hands its files over before starting anything
        .plugin(tauri_plugin_single_instance::init(|app, args, cwd| {
            let documents =
                docs::documents_in(args.into_iter().skip(1), std::path::Path::new(&cwd));
            // macOS calls this on another thread as soon as the app begins; the
            // main one comes to it once the app is set up
            let main = app.clone();
            let _ = app.run_on_main_thread(move || docs::open_all(&main, documents));
        }))
        .plugin(tauri_plugin_dialog::init())
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(feedback::plugin())
        .plugin(youtube::plugin())
        .manage(files::Picked::default())
        .manage(update::Updates::default())
        .manage(docs::Tabs::default())
        .manage(html::Opened::default())
        .manage(slidev::Servers::default())
        .manage(mcp::Mcp::default())
        .manage(record::Recorder::default())
        .manage(lesson::Maker::default())
        .manage(class::Classes::default())
        .manage(lesson::voice::Readings::default())
        .manage(speech::models::Models::default())
        .manage(speech::tool::Tool::default())
        .manage(broadcast::Broadcaster::default())
        .manage(youtube::Youtube::default())
        .register_asynchronous_uri_scheme_protocol(html::SCHEME, html::serve)
        .setup(|app| {
            #[cfg(all(feature = "test-driver", target_os = "macos"))]
            if test_driver::hidden() {
                app.set_activation_policy(tauri::ActivationPolicy::Prohibited);
            }
            let store = store::init(app)?;
            died::keep_in(store.root());
            app.manage(feedback::Feedback::new(
                store.root().into(),
                &app.package_info().version.to_string(),
                menu::browse,
            ));
            lesson::stage::tidy(store.root());
            #[cfg(unix)]
            slidev::end_left(store.root());
            app.manage(store);
            // the portable program where it cannot write its data: said, and the app ends
            // before the web view would put its data elsewhere (DESIGN 「배포」)
            if let Some(error) = store::portable().and_then(|dir| store::unwritable(dir)) {
                use tauri_plugin_dialog::{DialogExt, MessageDialogKind};
                let handle = app.handle().clone();
                app.dialog()
                    .message(format!(
                        "이 폴더에는 자료를 쓸 수 없어 포터블판을 실행할 수 없습니다. 바탕 화면, 문서, USB처럼 쓸 수 있는 곳에 풀어 실행하세요.\n\n{error}"
                    ))
                    .title(docs::APP)
                    .kind(MessageDialogKind::Error)
                    .show(move |_| handle.exit(1));
                return Ok(());
            }
            app.manage(menu::Bars::default());
            app.manage(menu::Keys::default());
            #[cfg(target_os = "macos")]
            {
                menu::for_app(app.handle())?;
                quit::install(app.handle());
            }
            // made here, as making it in a command or handler deadlocks on Windows (docs.rs)
            docs::new_window(app.handle())?;
            menu::refresh(app.handle());
            let cwd = std::env::current_dir().unwrap_or_default();
            let mut documents = docs::left(app.state::<store::Store>().root());
            documents.extend(docs::documents_in(std::env::args().skip(1), &cwd));
            docs::open_all(app.handle(), documents);
            update::tidy();
            mcp::start_if_on(app.handle());
            #[cfg(feature = "test-driver")]
            test_driver::record_alone(app.handle());
            #[cfg(feature = "test-driver")]
            test_driver::eval_folder(app.handle());
            // not in a development build, nor in the automatic run that checks the app
            if !cfg!(any(debug_assertions, feature = "test-driver")) {
                update::start(app.handle());
            }
            Ok(())
        })
        .on_menu_event(menu::clicked)
        .on_window_event(on_window_event);
    #[cfg(not(feature = "test-driver"))]
    let builder = builder.invoke_handler(commands![]);
    #[cfg(feature = "test-driver")]
    let builder = builder.invoke_handler(commands![
        test_driver::test_plan,
        test_driver::test_log,
        test_driver::test_windows,
        test_driver::test_second_run,
        test_driver::test_pick,
        test_driver::test_drop,
        test_driver::test_theme,
        test_driver::test_menu,
        test_driver::test_menu_click,
        test_driver::test_about,
        test_driver::test_size,
        test_driver::test_snap,
        test_driver::test_window,
        test_driver::test_exit
    ]);
    builder
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|app, event| {
            // no code: the last window closed, rather than the app told to end
            if let RunEvent::ExitRequested {
                code: None, api, ..
            } = &event
            {
                api.prevent_exit();
                end_unless_opened(app);
            }
            if let RunEvent::Exit = event {
                end_work(app);
                update::start_again(app);
            }
            // a document opened from Finder or with 「다음으로 열기」, as the app starts or while it runs
            #[cfg(target_os = "macos")]
            if let RunEvent::Opened { urls } = &event {
                docs::open_all(
                    app,
                    urls.iter()
                        .filter_map(|url| url.to_file_path().ok())
                        .collect(),
                );
            }
        });
}
