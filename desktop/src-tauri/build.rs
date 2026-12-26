fn main() {
    // the recording and the broadcast of macOS (swift/Recorder.swift,
    // swift/Broadcast.swift), the video of a lecture file (swift/Lesson.swift)
    // and the text read in the pictures for the MCP (swift/Ocr.swift), built
    // with the system's swiftc
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("macos") {
        // Tauri passes its default 10.13; the Swift side needs 10.15 (the
        // microphones' list, the screen's permission), as does the voice
        // engine (std::filesystem), which the web view's WebKit already asks
        // for and more (ARCHITECTURE 「녹화」)
        let min = std::env::var("MACOSX_DEPLOYMENT_TARGET")
            .ok()
            .filter(|v| {
                let mut parts = v.split('.').map(|p| p.parse::<u32>().unwrap_or(0));
                (parts.next().unwrap_or(0), parts.next().unwrap_or(0)) >= (10, 15)
            })
            .unwrap_or_else(|| "10.15".into());
        // for the compiler that builds the engine, found by its crate
        std::env::set_var("MACOSX_DEPLOYMENT_TARGET", &min);
        swift(&min);
    }
    voice();
    // 「불편한 점 보내기」 (src/feedback/mod.rs): as a plugin's its commands need a
    // permission, which only its own window has (capabilities/feedback.json)
    let feedback = tauri_build::InlinedPlugin::new()
        .commands(&[
            "watch",
            "save",
            "send",
            "cancel",
            "clear",
            "sign_out",
            "open_link",
        ])
        .default_permission(tauri_build::DefaultPermissionRule::AllowAllCommands);
    // 「유튜브에 올리기」 (src/youtube/mod.rs), as the one above
    let youtube = tauri_build::InlinedPlugin::new()
        .commands(&[
            "watch",
            "pick_client",
            "connect",
            "check",
            "upload_go",
            "stop",
            "disconnect",
            "open_link",
        ])
        .default_permission(tauri_build::DefaultPermissionRule::AllowAllCommands);
    let attributes = tauri_build::Attributes::new()
        .plugin("feedback", feedback)
        .plugin("youtube", youtube);
    tauri_build::try_build(attributes).expect("cannot build the app's resources");
}

/// Builds the voice engine (src/speech/), the submodule upstream/qwentts.cpp
/// and the ggml in it, into static libraries: with Metal on macOS, and on
/// Windows for any CPU with AVX2, asking for no graphics card.
fn voice() {
    use std::path::Path;

    let source = Path::new("../upstream/qwentts.cpp");
    assert!(
        source.join("ggml/CMakeLists.txt").exists(),
        "upstream/qwentts.cpp is empty: git submodule update --init --recursive"
    );
    println!("cargo:rerun-if-changed=../upstream/qwentts.cpp/src");
    println!("cargo:rerun-if-changed=../upstream/qwentts.cpp/ggml/src");
    // beside debug/ and release/, which share it: under OUT_DIR the paths of
    // Visual Studio's own files are longer than Windows allows
    let out = std::env::var("OUT_DIR").unwrap();
    let profile = Path::new(&out)
        .ancestors()
        .find(|folder| folder.ends_with("build"))
        .and_then(Path::parent)
        .expect("OUT_DIR is in the profile's build folder");
    let mut config = cmake::Config::new(source);
    config.out_dir(profile.with_file_name("voice"));
    if std::env::var("CARGO_CFG_TARGET_ENV").as_deref() == Ok("msvc") {
        // Visual C++'s runtime inside the program, as Tauri links it: not every
        // Windows has the one of C++. And the flags of CMake's own that the
        // crate leaves out with this compiler, without which nothing is optimized
        config
            .static_crt(true)
            .define("CMAKE_MSVC_RUNTIME_LIBRARY", "MultiThreaded")
            .define("CMAKE_C_FLAGS_RELEASE", "/O2 /Ob2 /DNDEBUG /MP")
            .define("CMAKE_CXX_FLAGS_RELEASE", "/O2 /Ob2 /DNDEBUG /MP /EHsc")
            // hears a quarter faster on the processor, which a Mac does by its graphics
            .define("GGML_LLAMAFILE", "ON");
    }
    let built = config
        // slow without: a debug build of the app has the same engine
        .profile("Release")
        .define("BUILD_SHARED_LIBS", "OFF")
        // not for the CPU of the computer that builds it
        .define("GGML_NATIVE", "OFF")
        .define("GGML_OPENMP", "OFF")
        .define("GGML_CCACHE", "OFF")
        .build_target("qwen-core")
        .build()
        .join("build");
    let mac = std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("macos");
    let ggml = built.join("ggml/src");
    let mut libraries = vec![
        (built.clone(), "qwen-core"),
        (ggml.clone(), "ggml"),
        (ggml.clone(), "ggml-cpu"),
    ];
    if mac {
        libraries.push((ggml.join("ggml-metal"), "ggml-metal"));
        libraries.push((ggml.join("ggml-blas"), "ggml-blas"));
    }
    libraries.push((ggml, "ggml-base"));
    hear(source);
    for (folder, library) in libraries {
        println!("cargo:rustc-link-search=native={}", folder.display());
        // where Visual Studio's generator puts them
        println!(
            "cargo:rustc-link-search=native={}",
            folder.join("Release").display()
        );
        println!("cargo:rustc-link-lib=static={library}");
    }
    if mac {
        println!("cargo:rustc-link-lib=c++");
        for framework in ["Accelerate", "Foundation", "Metal", "MetalKit"] {
            println!("cargo:rustc-link-lib=framework={framework}");
        }
    } else {
        // the CPU's name is read from the registry
        println!("cargo:rustc-link-lib=advapi32");
    }
}

/// Builds whisper.cpp (src/speech/hear.cpp calls it), which hears what the
/// voice engine made, on the ggml of that engine at `engine`: two of them in
/// one program would clash. Linked before ggml, which it uses.
fn hear(engine: &std::path::Path) {
    let whisper = std::path::Path::new("../upstream/whisper.cpp");
    let source = whisper.join("src/whisper.cpp");
    assert!(
        source.exists(),
        "upstream/whisper.cpp is empty: git submodule update --init --recursive"
    );
    println!("cargo:rerun-if-changed=src/speech/hear.cpp");
    println!("cargo:rerun-if-changed={}", source.display());
    cc::Build::new()
        .cpp(true)
        .std("c++17")
        .opt_level(2)
        .static_crt(true)
        .warnings(false)
        .flag_if_supported("/utf-8")
        .flag_if_supported("/EHsc")
        .define("_USE_MATH_DEFINES", None)
        .define("_CRT_SECURE_NO_WARNINGS", None)
        .define("NOMINMAX", None)
        .define("NDEBUG", None)
        .define("WHISPER_VERSION", "\"1.9.6\"")
        .include(whisper.join("include"))
        .include(whisper.join("src"))
        .include(engine.join("ggml/include"))
        .files(["src/speech/hear.cpp".into(), source])
        .compile("hear");
}

/// Builds the files of swift/ into a static library and links it with the Swift runtime of the system
/// (/usr/lib/swift, macOS 10.14.4 and later) and the frameworks they use;
/// ScreenCaptureKit weakly, as macOS before 12.3 has none and the app then
/// only turns the recording off.
fn swift(min: &str) {
    use std::path::PathBuf;
    use std::process::Command;

    let sources = [
        "swift/Recorder.swift",
        "swift/Ocr.swift",
        "swift/Broadcast.swift",
        "swift/Mp4.swift",
        "swift/Lesson.swift",
    ];
    for source in sources {
        println!("cargo:rerun-if-changed={source}");
    }
    let out = PathBuf::from(std::env::var("OUT_DIR").unwrap());
    let arch = match std::env::var("CARGO_CFG_TARGET_ARCH").unwrap().as_str() {
        "aarch64" => "arm64",
        other => other,
    }
    .to_string();
    let xcrun = |args: &[&str]| -> String {
        let output = Command::new("xcrun").args(args).output().expect("xcrun");
        assert!(output.status.success(), "xcrun {args:?} failed");
        String::from_utf8(output.stdout).unwrap().trim().to_string()
    };
    let sdk = xcrun(&["--sdk", "macosx", "--show-sdk-path"]);
    let swiftc = xcrun(&["--find", "swiftc"]);
    let status = Command::new(&swiftc)
        .args([
            "-emit-library",
            "-static",
            "-parse-as-library",
            "-O",
            "-swift-version",
            "5",
        ])
        .args(["-module-name", "HvRecord", "-sdk", &sdk])
        .args(["-target", &format!("{arch}-apple-macos{min}")])
        .args(sources)
        .arg("-o")
        .arg(out.join("libhvrecord.a"))
        .status()
        .expect("swiftc");
    assert!(status.success(), "swiftc failed on {sources:?}");

    // the toolchain's compatibility libraries, beside its swiftc
    let toolchain = PathBuf::from(&swiftc)
        .parent()
        .unwrap()
        .parent()
        .unwrap()
        .join("lib/swift/macosx");
    println!("cargo:rustc-link-search=native={}", out.display());
    println!("cargo:rustc-link-search=native={}", toolchain.display());
    println!("cargo:rustc-link-search=native={sdk}/usr/lib/swift");
    println!("cargo:rustc-link-lib=static=hvrecord");
    println!("cargo:rustc-link-arg=-Wl,-rpath,/usr/lib/swift");
    for framework in [
        "AVFoundation",
        "CoreMedia",
        "CoreVideo",
        "CoreAudio",
        "AudioToolbox",
        "VideoToolbox",
        "CoreGraphics",
        "ImageIO",
        "Vision",
        // the broadcast's network adapters, by the names the system shows
        "SystemConfiguration",
    ] {
        println!("cargo:rustc-link-lib=framework={framework}");
    }
    println!("cargo:rustc-link-arg=-Wl,-weak_framework,ScreenCaptureKit");
}
