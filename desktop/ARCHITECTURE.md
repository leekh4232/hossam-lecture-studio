# Hossam Lecture Studio 구현 설계

- [`DESIGN.md`](DESIGN.md)의 「무엇을」을 「어떻게」로 옮긴 문서
- 이 앱은 옛 앱 Hossam Viewer(PC판)의 코드로 2026-12-25에 새로 시작함. 본문에 남은 판 번호, 단계 이름, 커밋 해시는 옛 앱의 것이고, 설계의 까닭을 알리려고 둠
- 표기는 `DESIGN.md`와 같음: 「확인」은 소스·공식 자료를 읽은 사실, 「추정」은 간접 근거의 판단, 「확인 필요」는 근거가 없거나 실행해 봐야 아는 것
- 버전은 2026-12-19에 공식 레지스트리(crates.io, npm, nodejs.org, static.rust-lang.org)와 공식 문서 원문에서 읽음. 실측값은 옛 앱을 개발용 Mac 한 대에서 잰 것이고 새 앱으로 다시 재지 않음

## 읽는 순서

- 「저장소 구조」와 「원본 코드 가져오기」로 무엇이 어디에 있는지 봄
- 「크롬 의존 대체표」와 「Tauri 명령」으로 원본 코드를 어떻게 바꾸는지 봄
- 「기술 검증」과 「위험과 확인되지 않은 전제」로 왜 이렇게 만들었고 무엇을 아직 모르는지 봄

## 저장소 구조

### 바탕

- Tauri 2 기본 구조(`src-tauri/`와 프런트엔드)를 따름
- 프런트엔드는 esbuild(`scripts/build.mjs`)로 `dist/`에 묶음. 원본 두 확장과 같은 도구임. `tauri build`가 `beforeBuildCommand`(`npm run build:web`)로 함께 부름(확인, `src-tauri/tauri.conf.json`)
- 기본 구조에 더하는 것은 원본 코드를 담는 `upstream/` 하나뿐임. 원본 코드와 새 코드의 경계, 라이선스 경계를 폴더로 보이게 하려는 까닭임

### 짜임

- 「있음」은 지금 있는 것, 「나중」은 아직 없는 것

```text
desktop/                      저장소 hossam-lecture-studio의 PC판 폴더
  src/                        프런트엔드(새 코드)
    shell/                    있음(탭 단계). 창 화면: index.html, shell.css, main.ts(탭 목록, 열 문서 받기, 창의 일), api.ts(탭 뷰어가 부르는 hvShell)
    pdf/entry.ts              있음. 탭 하나의 PDF 뷰어 진입점: platform/files.ts → upstream 뷰어
    platform/files.ts         있음. File System Access API를 대화상자와 read_file·write_file로 대신함
    platform/menu.ts          있음(메뉴바 단계). 메뉴 항목을 받아 뷰어의 window.viewerMenu로 부름, 단축키 겹침 막기
    platform/panel.ts         있음(우클릭 단계). 쪽 화면 우클릭 도구 판. 띠·모드 단추·viewerMenu를 그대로 부름
    platform/look.ts          있음(화면 모양 단계). 툴바와 도구 띠를 고른 모양의 자리로 옮김. look.css(생김새), look-page.css(md·html 문서 화면), pen-art.ts(필통의 펜 그림)
    platform/                 나중. 크롬·브라우저 API를 Tauri로 바꾸는 나머지 어댑터
    shell/(나중에 더함)       홈 화면, 환경 설정, 업데이트 알림, 정보와 라이선스
    md/                       있음. md·ipynb 탭 진입점(entry.ts), 크롬 대체물(chrome.ts), 설정 페이지(options-entry.ts). upstream/md-viewer를 불러 씀
    html/                     있음. html 탭 화면(html.html, entry.ts): 격리된 문서 틀과 판서 판
    slidev/                   있음. Slidev md 알아보기(kind.ts). 슬라이드는 html 탭 화면(html/)에서 띄움
    ink/                      있음. md·ipynb·html 위 펜 판(ink.ts, 획 매끄럽게·지우기는 upstream의 ink.ts), 확대·축소(zoom.ts), 두 화면이 같이 쓰는 메뉴(page.ts)
  upstream/
    UPSTREAM.json             있음. 가져온 저장소·커밋·복사한 날·경로·뺀 것·고친 파일
    pdf-viewer/src/           있음. viewer/, worker/, shared/와 .d.ts 4개(AGPL-3.0-or-later)
    pdf-viewer/static/        있음. viewer.html, app.css, fonts/
    md-viewer/                있음. hossam-md-viewer v0.1.12(980d19e) 사본(MIT)
  scripts/
    build.mjs                 있음. upstream 정적 파일과 mupdf를 복사하고 진입점을 묶음
    sync-upstream.mjs         나중. 원본 확장 변경 따라가기
  src-tauri/
    src/lib.rs, src/main.rs   있음. 명령 read_file, write_file
    src/html.rs, html-bridge.js 있음. html 문서 출처 hvdoc의 처리기와 페이지에 넣는 작은 스크립트
    src/menu.rs               있음(메뉴바 단계). 메뉴바 만들기, 최근 문서·열린 문서 목록, 항목 처리
    capabilities/default.json 있음. main 창: core:default, dialog:default
    icons/icon.png, icon.ico  있음. icon.ico는 Windows 빌드에 필요해 `tauri icon`으로 icon.png에서 만듦
    tauri.conf.json           있음. 식별자 kr.hossam.lecturestudio.desktop, 묶음 대상은 app만(dmg·NSIS는 Actions에서 고름)
    slidev-runtime/           있음. 앱이 설치할 Slidev의 package.json, package-lock.json
  docs/                       개발 문서. 소개 페이지는 hossam-main 저장소의 apps/hossam-lecture-studio/
../.github/workflows/desktop.yml 있음. PR·수동 실행·desktop-v* 태그에서 두 운영체제 빌드
  THIRD_PARTY_NOTICES.md      나중
  LICENSE                     있음. AGPL-3.0 전문
  package.json, tsconfig.json 있음
```

### 모듈 경계

- 우클릭 도구 판(`src/platform/panel.ts`): 원본을 고치지 않고 뷰어 DOM의 단추(`#strip`의 도구·색 견본·굵기, `#modes`, `#undo-btn`, 「더 보기」의 영역 캡처)와 `window.viewerMenu`를 부름. 쪽 화면 `#main`의 `contextmenu`만 받고, 원본이 먼저 처리한 누름(`defaultPrevented`), 글 칸·링크·`.ui` 상자, 문서가 없을 때는 웹뷰 기본 메뉴를 둠. 복사는 `execCommand('copy')`로 원본 `select.ts`의 `copy` 이벤트를 거침(웹뷰에서 되는지 확인 필요). 판의 모양 CSS는 원본 클래스(`.pop`, `.ibtn`, `.sw`, `.seg.presets`, `.btn`)에 배치만 더함

- `upstream/`은 원본에서 복사한 그대로 둠. 고칠 곳은 `platform/`의 어댑터로 바꾸고, 그래도 원본을 고쳐야 하면 `UPSTREAM.json`의 `patches`에 파일과 까닭을 적음
- `platform/`만 Tauri API(`@tauri-apps/api`, 플러그인)를 부름. `upstream/` 코드는 Tauri를 모름
- 형식별 진입점(`pdf/`, `md/`, `slidev/`)은 서로 부르지 않음. 공통은 `shell/`과 `platform/`
- Rust 쪽은 파일·프로세스·운영체제 일만 함. 그리기와 PDF 처리는 모두 웹뷰(mupdf.js)에서 함
- 형식 늘리기: 새 형식은 `src/<형식>/` 진입점과 판별 함수 하나, 홈 화면의 형식 표시를 더함

## 원본 코드 가져오기

### 방식

- 복사(1차, 뼈대가 이 방식으로 들어감): 두 확장의 필요한 폴더를 `upstream/`에 복사하고 기준 커밋을 `UPSTREAM.json`에 적음. 빌드가 원본 저장소에 기대지 않음
- git subtree: 원본 이력까지 들어와 저장소가 커지고, 원본 저장소의 다른 파일(스토어 자료, 시안)도 따라옴
- git submodule: 공개 저장소를 받는 사람이 하위 모듈을 따로 받아야 하고, AGPL 소스 제공을 한 저장소로 끝내기 어려워짐
- npm 패키지로 빼기: 원본 저장소에 패키지 구조를 새로 만들어야 함. 다른 봇이 원본을 고치는 중이라 이번에는 하지 않음
- 권장 까닭: 원본 PDF 확장은 계속 바뀌므로 기준점을 고정해야 함(확인, 앞선 분석). 복사가 가장 단순함

### 기준 커밋

- 1판 기준(2026-12-19, 로컬 사본과 원격 main이 같음을 확인)
  - `leekh4232/hossam-pdf-viewer` 64ee14ec7f927ba8037256f4e42e345e0ca717cf
  - `leekh4232/hossam-md-viewer` 980d19efa21380890ca4fd8ce51fcd58b0f24173(v0.1.12)
  - `open-with-slidev` e14f6469273045481be24eea40703f599387a848(코드는 가져오지 않고 찾기 규칙만 Rust로 다시 씀)
- PDF 확장은 64ee14e를 2026-12-19에 복사함(확인, `upstream/UPSTREAM.json`)
- md 확장은 b37cf91을 2026-12-20에 복사하고, v0.1.12(980d19e)까지의 고침 가운데 앱에 맞는 것을 2026-12-26에 옮김(확인, `upstream/UPSTREAM.json`)

### UPSTREAM.json

- 모양(처음 복사했을 때의 `pdf-viewer` 항목. 지금 값은 `upstream/UPSTREAM.json`). 원본 폴더를 통째로 복사하지 않고 일부만 복사함

```json
{
  "pdf-viewer": {
    "repo": "https://github.com/leekh4232/hossam-pdf-viewer",
    "commit": "64ee14ec7f927ba8037256f4e42e345e0ca717cf",
    "copied": "2026-12-19",
    "paths": ["src/viewer", "src/worker", "src/shared", "src/fs-access.d.ts", "src/keyboard-lock.d.ts",
              "src/local-fonts.d.ts", "src/translator.d.ts", "static/viewer.html", "static/app.css", "static/fonts"],
    "left out": "src/background.ts, src/popup.ts, src/options.ts, static/manifest.json, static/popup.html, static/options.html, static/icons: ...",
    "license": "AGPL-3.0-or-later",
    "patches": []
  }
}
```

- 필드: `repo`, `commit`, `copied`(복사한 날), `paths`(복사한 경로), `left out`(뺀 것과 까닭), `license`, `patches`(고친 파일과 까닭)

### 원본이 바뀔 때 따라가기

1. `scripts/sync-upstream.mjs <이름> <새 커밋>`(아직 없음)이 원본 저장소의 기준 커밋과 새 커밋 사이 변경을 `paths`로 좁혀 패치로 만듦
2. 그 패치를 `upstream/<이름>/`에 3방향으로 적용함(`git apply -3`). 충돌하면 멈추고 충돌 파일을 알림. 자동으로 풀지 않음
3. 형식 검사와 단위 시험을 돌림(주인 승인 필요)
4. `UPSTREAM.json`의 `commit`을 새 커밋으로 바꾸고 한 커밋으로 올림. 커밋 메시지에 원본 커밋 범위를 적음
- 따라가는 때: 원본 확장의 릴리스마다, 또는 주인이 요청할 때
- 원본에 PC판에 필요한 고침이 생기면 원본 저장소에 먼저 넣고 따라오는 쪽을 권함. 원본 담당 봇과 정해야 함

### 출처와 라이선스 표기

- 앱 전체: AGPL-3.0-or-later. 저장소 `LICENSE`는 `hossam-pdf-viewer/LICENSE`와 같은 본문(SHA-256 57c8ff33c9c0cfc3ef00e650a1cc910d7ee479a8bc509f6c9209a7c2a11399d6, 661줄)
- `upstream/pdf-viewer/`: 원본 저작권 표시(© 2026 이광호)와 AGPL 그대로
- `upstream/md-viewer/`: 원본 `LICENSE`(MIT 전문)와 `THIRD_PARTY_NOTICES.md`를 폴더 안에 그대로 둠. MIT는 저작권 표시와 허락 문구를 함께 두면 AGPL 앱에 넣을 수 있음
- 저장소 맨 위 `THIRD_PARTY_NOTICES.md`: mupdf.js(AGPL-3.0-or-later), marked(MIT), highlight.js와 그 테마 CSS(BSD-3-Clause), DOMPurify 3.5.1(Apache-2.0 OR MPL-2.0, 원본처럼 Apache-2.0으로 씀. 확인 `hossam-md-viewer/extension/THIRD_PARTY_NOTICES.md`), Feather 아이콘·색 테마(MIT), md 렌더러 묶음에 든 culori·fflate·html-entities·node-html-better-parser(MIT), tslib(0BSD), 나눔고딕(SIL OFL 1.1, NHN), Geist(SIL OFL 1.1), Tauri와 Rust 크레이트(MIT·Apache-2.0 등, `cargo` 목록으로 만듦)
- `upstream/qwentts.cpp/`: 음성 도구. 복사하지 않고 Git 서브모듈로 커밋 f7e9ad5에 묶음. qwentts.cpp와 그 안의 ggml 모두 MIT. Windows판이 켜는 `GGML_LLAMAFILE`은 ggml 안의 `llamafile/sgemm.cpp`(Mozilla Foundation, MIT)를 넣음. 받아쓰기는 `upstream/whisper.cpp/`를 커밋 96ec4d9(v1.9.6, MIT)에 묶음. 네 허가문을 빌드 때 `VOICE-LICENSE.txt`로 묶어 「정보와 라이선스」의 「음성 도구」와 포터블 zip에 넣음
- 앱의 「정보와 라이선스」 화면이 이 파일과 저장소 주소를 보여 줌
- 「불편한 점 보내기」가 직접 쓰는 크레이트: reqwest 0.13.5(MIT OR Apache-2.0), rustls 0.23.49(Apache-2.0 OR ISC OR MIT), security-framework 3.7.0(MIT OR Apache-2.0, macOS만). 모두 업데이터가 이미 가져오던 판이라 새로 들어온 크레이트는 없음. 셋 다 MIT로 쓸 수 있어 AGPL-3.0-or-later 앱에 넣을 수 있음

## 크롬 의존 대체표

### PDF 확장의 크롬 API

- `chrome.*`를 쓰는 파일은 5개임(확인, `hossam-pdf-viewer/src`)

| 파일 | 쓰는 API | PC판 |
| --- | --- | --- |
| `src/background.ts` | `webNavigation.onBeforeNavigate`, `tabs.update`, `runtime.getURL` | 없앰. 파일 연결·명령줄 인자·한 번만 실행 플러그인으로 받음 |
| `src/popup.ts` | `tabs.query/create`, `permissions.*`, `extension.isAllowedFileSchemeAccess` | 없앰. 홈 화면이 대신함 |
| `src/options.ts` | `runtime.getManifest`, `permissions.*` | `shell/` 환경 설정. 판은 `app.getVersion()` |
| `src/shared/source.ts` | `permissions.contains/request` | 웹 PDF를 열지 않으므로 「로컬 파일」만 남김 |
| `src/viewer/main.ts` | `runtime.getURL`, `runtime.openOptionsPage`, `tabs.create`, `extension.isAllowedFileSchemeAccess` | 설정은 앱의 설정 판으로 엶(「설정」). 주소(`?file=`)로 여는 길은 쓰지 않음 |

### PDF 확장의 웹 API

- 기술 검증에서 이 Mac의 WKWebView에 무엇이 있고 없는지 확인함(「기술 검증」 「웹뷰 차이」)

| 파일 | 쓰는 API | 웹뷰 | PC판 |
| --- | --- | --- | --- |
| `main.ts`, `markup.ts`, `organizer.ts` | `showOpenFilePicker` | 없음(확인) | 바꿨음: `src/platform/files.ts`가 `pick_open`과 `read_file`로 대신함. 「파일 열기」는 `open_document`로 문서 창을 엶(`main.ts` 패치) |
| `save.ts`, `organizer.ts` | `showSaveFilePicker` | 없음(확인) | 바꿨음: `pick_save`(시작 폴더 `startIn`)와 `write_file` |
| `main.ts`, `save.ts`, `shared/recent.ts` | `FileSystemFileHandle` | 없음(확인) | 바꿨음: 경로를 든 핸들(`handleOf`). `createWritable({keepExistingData})`의 seek·write는 `write_after`로 감. 최근 문서는 핸들 대신 경로로 둠(`src/platform/db.ts`) |
| `main.ts` | `DataTransferItem.getAsFileSystemHandle` | 없음(확인) | macOS: Tauri가 넘기는 경로로 앱이 엶(`lib.rs` `on_window_event`). Windows: Tauri 끌어 놓기를 꺼서 원본 방식이 그대로 돎. WebView2(Chromium)에 이 API가 있는지, 제자리 저장이 되는지는 확인 필요 |
| `viewer/fonts.ts` | `queryLocalFonts` | 없음(확인) | 바꿨음: `list_fonts`, `read_font`(`src/platform/fonts.ts`) |
| `viewer/translate.ts` | `Translator` | 없음(확인) | 1차에서 뺌. 단추를 숨김 |
| `viewer/main.ts` | `navigator.keyboard.lock` | 없음(확인) | 필요 없음(추정). 전체 화면은 창 `setFullscreen()` |
| `viewer/main.ts` | `requestFullscreen` | 확인하지 않음 | 바꿨음: 창 `setFullscreen()`, 크기가 바뀌면 `fullscreenchange`(`src/platform/window.ts`) |
| `shared/db.ts` | `indexedDB` | 확인하지 않음 | 바꿨음: 빌드가 `db.ts`를 `src/platform/db.ts`로 바꿔 끼움. `store_*`·`kept_*` 명령으로 앱 데이터 폴더에 둠 |
| `viewer/print.ts` | `window.print` | 확인하지 않음 | 바꿨음(macOS): `print_window` 명령. 인쇄 시트가 닫힌 때를 창 초점으로 짐작함. 실제로 찍히는지는 확인 필요. Windows는 원래 `window.print()` |
| `viewer/capture.ts`, `translate.ts` | `navigator.clipboard` | 확인하지 않음 | 그림 쓰기가 안 되면 Rust 쪽 클립보드로 넘김 |
| `viewer/markup.ts` | `getCoalescedEvents` | 있음(확인) | 그대로 |
| `viewer/markup.ts`, `worker/pdf-worker.ts` | `OffscreenCanvas`, `createImageBitmap` | 있음(확인) | 그대로 |
| `worker/pdf-worker.ts` | 모듈 워커, WASM(`'wasm-unsafe-eval'`) | 있음(확인) | 그대로 |

- IndexedDB를 파일로 옮기는 까닭: 웹뷰 저장소가 어디에 남고 언제 지워지는지 두 운영체제에서 확인되지 않았고, 저장 전 변경 임시 보관은 잃으면 안 되는 자료임(추정 판단)
- 사용자 에이전트가 `Macintosh; Intel Mac OS X 10_15_7`로 나옴(WebKit 고정값, 기술 검증 확인). 사용자 에이전트로 운영체제를 가리는 코드가 있으면 틀림

### md 확장의 크롬 API

- `chrome.*`를 쓰는 파일: `background.js`, `options.js`, `popup.js`, `settings.js`, `viewer.js`, `web-source.js`(확인, `hossam-md-viewer/extension`)

| API | 쓰는 곳 | PC판 |
| --- | --- | --- |
| `storage.local`, `storage.onChanged` | 설정(`settings.js`), 뷰어 상태 | `store_get/set` 명령과 `settings-changed` 이벤트 |
| `webNavigation`, `tabs.*`, `scripting.*` | 파일·웹 주소 가로채기 | 없앰 |
| `permissions.*`, `extension.isAllowedFileSchemeAccess` | 웹 주소 권한, 파일 접근 | 없앰 |
| `debugger.*` | PDF 변환(`Page.printToPDF`) | 1차에서 뺌 |
| `downloads.download` | PDF 저장 | 1차에서 뺌 |
| `runtime.sendMessage/onMessage` | 뷰어와 배경 사이 | `platform/` 함수 호출 |
| `runtime.getURL`, `openOptionsPage` | 자원 주소, 설정 열기 | 묶은 자원 주소, 설정 창 |

- 파일 읽기와 감시: 원본은 크롬이 읽어 주는 파일을 주기적으로 다시 읽음. PC판은 `read_file`과 `watch_path`(Rust `notify` 크레이트) 이벤트로 바꿈
- 텍스트 강조 쓰기: 원본의 파일 핸들 쓰기를 `write_file`로 바꿈

## Tauri 명령

### 원칙

- 파일 시스템 플러그인을 넓은 범위로 열지 않고 앱 명령으로 좁힘. Rust가 「사용자가 고른 파일」 목록을 갖고, 그 파일과 그 옆 판서 파일(`*.hvink.json`), md 문서 폴더의 그림 읽기만 허락함
- 사용자가 고른 파일: 대화상자로 고른 것, 끌어다 놓은 것, 파일 연결·명령줄로 받은 것, 최근 문서에서 다시 연 것
- 모든 쓰기는 같은 폴더의 임시 파일에 쓴 뒤 이름을 바꿔 덮음(중간에 끊겨도 원본이 반쯤 쓰인 채 남지 않게)

### 있는 명령

- 파일(`files.rs`): `read_file(path)`, `write_file`(본문=바이트, `path` 헤더), `write_after`(헤더 `path`·`keep`·`size`. 앞 `keep` 바이트를 두고 본문을 붙임. 파일 크기가 `size`와 다르면 쓰지 않음), `hash_file(path)`, `pick_open(filters)`, `pick_save(name, folder, filters)`, `save_download`(내려받기 폴더에 겹치지 않는 이름. 이름에 쓸 수 없는 글자는 `_`로 바꾸고, 쓴 파일의 경로를 돌려줌). 읽고 쓰는 명령은 모두 메인 스레드 밖에서 돎(`#[tauri::command(async)]`)
- 허락: 고른 파일 목록(`Picked`)에 있거나 최근 문서에 있는 경로만 읽고 씀. 경로는 링크를 따라간 실제 경로로 맞춤
- 쓰기: 같은 폴더 임시 파일 `.hv-<pid>-<번호>`에 쓰고 `sync_all`, 권한 복사, 이름 바꾸기. 파일 이름을 넣지 않아 이름이 255바이트인 파일도 저장됨. 번호는 쓰기마다 달라, 같은 파일을 두 곳에서 함께 써도 서로의 임시 파일을 건드리지 않음
- 밖에서 바뀐 파일: `write_file`의 `was` 헤더는 뷰어가 알고 있는 파일의 SHA-256. 지금 파일과 다르면 쓰지 않고 `changed`를 돌려줌(비어 있으면 견주지 않음). 뷰어가 덮어쓸지 묻고, 덮어쓰기로 하면 `was` 없이 다시 부름
- 저장소(`store.rs`): `store_all`, `store_get`, `store_put`, `store_delete`(recent·signatures·bookmarks·settings, 앱 데이터 폴더 `store/<이름>.json`), `kept_put`, `kept_record`, `kept_info`, `kept_get`, `kept_list`, `kept_delete`(`store/kept/<지문> <자리>.pdf`와 `.json`). 최근 문서는 20개. 읽지 못한 목록은 비었다고 보지 않고 오류로 돌려주며, 깨진 파일은 `<이름>.broken-<때>.json`으로 옮겨 남김
- 글꼴(`fonts.rs`): `list_fonts`, `read_font(name)`(fontdb)
- 창과 탭(`docs.rs`, 탭 단계): `open_document(path)`(고른 파일을 열 문서 줄에 넣음), `take_openings`(창 화면이 줄을 비움), `tabs_changed(tabs, shown)`(창 화면이 알리는 탭 목록. 제목과 「열린 문서」를 고침). 인쇄 `print_window`. 창 제목은 보이는 탭의 파일 이름(Windows `파일 이름 - Hossam Lecture Studio`, macOS 파일 이름만).
- 메뉴(`menu.rs`, 메뉴바 단계): 새 명령은 없음. 문서 항목은 창에 `menu` 이벤트(본문 = 항목 id)로 보내고 창 화면이 보이는 탭에 넘김(탭 단계), 최근 문서·열린 문서·끝내기·윈도우 닫기·도움말 주소는 Rust가 처리함. 최근 문서 목록이 바뀌는 `store_put`·`store_delete`(recent)와 창·문서가 바뀔 때 두 목록을 모든 메뉴(macOS 한 벌, Windows 창마다)에서 고침. 보이는 것이 같으면 다시 만들지 않음(읽던 자리 저장마다 recent가 쓰이기 때문)
- 설정 단계(2026-12-20): 저장소에 `app` 목록을 더함(`store/app.json`, 앱 설정과 창 자리). `store_put`·`store_delete`가 `recent`·`app`이면 메뉴를 고치고, `recentCount`가 바뀌면 `recent.json`을 그 개수로 다시 씀. `tabs_changed`에 `dirty`(저장하지 않은 변경이 있는 탭이 있음)를 더함. `open_page(page)`(설정의 정보, `site`·`github`만). `hash_file`은 큰 파일을 읽는 동안 이벤트 루프가 멈추지 않게 메인 스레드 밖에서 돎(`#[tauri::command(async)]`)
- 시험 전용(`test_driver.rs`, `--features test-driver`일 때만): `test_plan`, `test_log`, `test_windows`(창과 탭 목록), `test_second_run`, `test_pick`, `test_drop`(탭 단계, 끌어 놓은 것처럼 경로를 엶), `test_exit`, `test_menu`(부른 창의 메뉴 구조. macOS는 앱 메뉴), `test_menu_click`(항목을 누른 것처럼 처리), `test_about`(정보 창의 이름·판·저작권 칸 값, 우클릭 단계)
- 창마다 명령을 막는 `AppManifest::commands`는 아직 넣지 않음. 지금은 모든 창이 앱 자신의 문서 창이라 믿지 못할 창이 없음.

### 목록(목표)

| 명령 | 하는 일 |
| --- | --- |
| `read_file(path)` | 고른 파일의 바이트를 돌려줌 |
| `write_file(path, bytes)` | 고른 파일에 안전하게 씀(제자리 저장, 텍스트 강조) |
| `stat_file(path)` | 크기, 고친 때. 최근 문서와 파일 지문에 씀 |
| `watch_path(path)` / `unwatch_path(id)` | 파일이 바뀌면 `file-changed` 이벤트 |
| `ink_load(doc)` / `ink_save(doc, json)` | 문서 옆 판서 파일을 읽고 씀 |
| `list_fonts()` / `read_font(name)` | 운영체제 글꼴 목록과 글꼴 한 벌의 바이트 |
| `store_get(key)` / `store_set(key, value)` | 설정·최근 문서·서명. 앱 데이터 폴더의 JSON |
| `kept_put` / `kept_get` / `kept_delete` | 저장 전 변경 임시 보관 |
| `file_gone` | 보관본의 원래 파일이 지금 없는지. 화면은 2초까지만 기다림 |
| `open_document(path)` | 형식을 판별하고 새 문서 창을 엶. 한 번만 실행 플러그인이 넘긴 경로도 이 명령으로 엶 |
| `print_window()` | 지금 창 인쇄 |
| `slidev_detect()` | 「Slidev 실행 환경」 찾기 규칙대로 Node·Slidev를 찾아 경로와 판을 돌려줌 |
| `slidev_install()` | 앱 전용 Node·Slidev 받기와 검증. 진행은 `slidev-install-progress` 이벤트 |
| `slidev_start(path)` / `slidev_stop(id)` | 개발 서버를 띄우고 주소를 돌려줌 / 프로세스 묶음을 끝냄 |
| `open_slidev_html(path)` | 격리된 창에 한 파일 HTML을 엶 |
| `reveal_in_folder(path)` | 파일 관리자에서 보여 줌 |

### 쓰는 플러그인

- 대화상자(`tauri-plugin-dialog`): 열기·저장 창, 확인 창. 뼈대에 있음
- 한 번만 실행(`tauri-plugin-single-instance` 2.5.5): 앱은 중복 실행되지 않음(주인 결정). 두 번째 실행의 인자를 떠 있는 앱으로 넘기고, 떠 있는 앱이 탭으로 엶. 이미 그 문서의 탭이 있으면 그 탭으로 감(주인 결정 2026-12-19, 탭은 2026-12-20)
- 업데이터(`tauri-plugin-updater`)와 프로세스(`tauri-plugin-process`, 다시 시작)
- 파일 시스템 플러그인은 1차에 쓰지 않음. 위 명령으로 범위를 좁힘
- 셸 플러그인은 쓰지 않음. Slidev 프로세스는 Rust `std::process`로 띄워 웹뷰가 임의 명령을 부를 길을 두지 않음

## 권한과 CSP

### capabilities

- 「불편한 점 보내기」(`src-tauri/src/feedback/`): 명령을 앱 안 플러그인 `feedback`(`build.rs`의 `InlinedPlugin`)으로 묶음. 플러그인 명령은 권한이 있는 창만 부를 수 있고 `capabilities/feedback.json`이 `feedback` 창에만 줌. 문서를 보이는 `main` 창과 그 틀은 창을 여는 `feedback_show`만 부를 수 있음. 토큰과 `device_code`는 Rust 밖으로 나가지 않음
- 「유튜브에 올리기」(`src-tauri/src/youtube/`): 위와 같은 방법으로 플러그인 `youtube`의 명령을 `youtube` 창에만 줌. `main` 창에서 부르면 거절됨(확인, 2026-12-26). `main` 창은 창을 여는 `youtube_show`만 부를 수 있고, AI 연결에는 도구가 없음. 클라이언트 비밀과 토큰은 Rust 밖으로 나가지 않으며, 파일도 Rust가 고르고 읽음. 규칙은 저장소 루트의 [`docs/YOUTUBE.md`](../docs/YOUTUBE.md)
  - 올리기(`upload.rs`): 화면은 보인 내용의 SHA-256, 채널, 고른 공개 상태만 넘김. Rust가 승인을 다시 확인하고, 영상을 8MiB 조각으로 나눠 보내기 직전마다 승인한 조각의 SHA-256과 견줌. 올린 기록은 앱 자료의 `uploads/`에, 이어 올릴 주소는 그것만으로 올릴 수 있으므로 보관소에 둠
- 운영체제의 보관소(`src-tauri/src/credential.rs`)는 위 두 창이 함께 씀. 시험용 빌드는 보관소 대신 `HV_TEST_KEPT` 폴더를, 구글 대신 `HV_TEST_GOOGLE` 주소를 씀. 둘이 없으면 저장하지도 구글에 닿지도 않음
  - `load`는 「없음」과 「읽지 못함」을 나눔. 유튜브는 읽지 못하면 단계 `unread`로 다시 시도를 보임
  - macOS의 `save`는 앞의 항목을 지우고 새로 만듦(지금 판의 앱을 믿게 하려고). 지우기 전에 시험 항목(`<이름>.trial`)을 넣어 보고, 들어가지 않으면 앞의 값을 두고 실패로 돌려줌
- 설정 단계: 권한 변화 없음. 설정 페이지도 창 화면의 iframe이라 창 화면의 Tauri로 부름. 열지 못한 문서 알림과 「다른 탭에 열려 있는 파일입니다」는 이미 있는 `dialog:allow-message`로 띄움
- 메뉴바 단계: 권한 변화 없음. 페이지가 `menu` 이벤트를 듣는 것은 `core:default`에 든 `core:event:default`로 됨. 도움말 주소는 Rust가 `open`(macOS)·`explorer`(Windows)로 열어 셸·열기 플러그인을 더하지 않음
- 탭 단계: 창 label이 `main` 하나라 `capabilities/default.json`의 창을 `doc-*`에서 `main`으로 바꿈. 권한은 같음. 탭의 iframe은 창 화면의 Tauri로 부르므로 같은 권한을 씀(「탭」)
- `capabilities/default.json`이 문서 창(`doc-*`)에 `core:default`, `core:window:allow-set-fullscreen`, `core:window:allow-destroy`(닫기 확인 뒤 닫기), `dialog:allow-message`(닫기 확인 창)만 줌. 열기·저장 대화상자는 앱 명령(`pick_open`, `pick_save`)이 띄움
- 목표, 문서 창과 홈 창(`main`, `doc-*`): `core:default`, 대화상자 열기·저장·확인, 창 제목·전체 화면·닫기, 업데이터, 프로세스 다시 시작, 위 앱 명령
- Slidev 창(`slidev-*`): 아무 권한도 주지 않음
- 주의: Tauri는 등록한 앱 명령을 기본으로 모든 창이 부를 수 있게 함. 창별로 막으려면 `build.rs`에서 `AppManifest::commands`로 명령을 권한 대상으로 만들어야 함(확인, https://v2.tauri.app/security/capabilities/ 원문). 1차부터 이렇게 함
- 원격 주소(`http://localhost:<포트>`의 Slidev 개발 서버)는 `remote` 항목을 두지 않는 한 Tauri API를 쓰지 못함(확인, 같은 문서 「Remote API Access」)

### 앱 화면 CSP

- Tauri는 설정에 CSP가 있을 때만 적용하고, 묶은 스크립트의 해시와 nonce를 빌드할 때 붙임(확인, https://v2.tauri.app/security/csp/ 원문)
- `style-src`에는 nonce를 붙이지 않게 함(`dangerousDisableAssetCspModification`). 화면 html에 `<style>`이 있으면 Tauri가 nonce를 붙이고, nonce가 있으면 웹뷰가 `'unsafe-inline'`을 무시해 앱이 나중에 넣는 CSS(판서, 녹화 단추, 우클릭 판)가 그 화면(html, 초안)에서만 막혔음(확인, 2026-12-26). 스크립트의 nonce와 해시는 그대로임
- 뼈대가 쓰는 값(확인, `src-tauri/tauri.conf.json`). 기술 검증에서 이 값으로 mupdf.js WASM과 모듈 워커가 돎

```text
default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; worker-src 'self';
style-src 'self' 'unsafe-inline'; img-src 'self' blob: data: asset: http://asset.localhost;
media-src 'self' asset: http://asset.localhost; font-src 'self' blob: data:;
connect-src 'self' ipc: http://ipc.localhost
```

- asset 프로토콜은 처음에 아무 파일도 주지 않음(`scope: []`). 완성본 확인 화면을 열 때 그 영상과 표지 파일만 더함(`finish_standing`)
- md·Slidev 단계의 목표 값(초안, 확인 필요). asset 프로토콜과 `object-src 'none'`을 더함

```text
default-src 'self';
script-src 'self' 'wasm-unsafe-eval';
worker-src 'self' blob:;
style-src 'self' 'unsafe-inline';
img-src 'self' asset: http://asset.localhost data: blob:;
font-src 'self' data:;
connect-src ipc: http://ipc.localhost;
object-src 'none';
```

- `wasm-unsafe-eval`: mupdf.js WASM을 불러오는 데 필요함. 원본 확장 CSP도 같은 값을 씀(확인, `static/manifest.json`)
- `style-src 'unsafe-inline'`: md 문서의 인라인 스타일과 원본 뷰어의 동적 스타일 때문에 둠. 원본 md 뷰어는 DOMPurify로 걸러냄
- md 문서 안 웹 그림(`https:`)을 보여 줄지는 확인 필요. 원본 md 뷰어 동작에 맞춤
- md 문서 폴더의 그림은 asset 프로토콜로 읽고, 그 범위는 연 문서의 폴더로만 엶

### Slidev HTML 격리

- 실제 방식(주인 지시 2026-12-20). 아래 초안(`hvslide://` 스킴, `initialization_script`)은 쓰지 않음
- 빌드한 HTML: 덱마다 자기 출처 `hvdoc://<id>/`(Windows `http://hvdoc.<id>.localhost/`)의 맨 위에서 엶(「html 격리」). Slidev의 라우터가 주소의 경로를 쪽 번호로 읽어, 일반 html처럼 `/<파일>`로 열면 해시 라우트가 아닌 덱이 404를 보임. `html.rs`가 응답 앞에 넣는 다리 스크립트(`html-bridge.js`)가 `meta[property="slidev:version"]`을 보고 덱이면 쪽 번호를 알림
- 덱의 코드 실행 허락: `slidev_start`가 덱의 실제 폴더를 앱 설정 `slidevFolders`와 견주어, 없으면 Node를 켜지 않고 `asks:run`을 돌려줌. 허락은 탭의 「허락하고 보기」만 `allowed`로 넘김. 폴더 문자열이 똑같을 때만 맞으므로 하위 폴더와 옮긴 폴더는 다시 물음
- md 원본: Slidev 개발 서버 주소 `http://localhost:<포트>`를 탭 화면(`html.html?slidev=<경로>`)의 틀에 엶. 출처가 달라 앱 IPC에 닿지 않음. 앱 CSP `frame-src`에 `http://localhost:*`를 더함
- 다리 스크립트 넣기: Slidev를 `node --require <앱 자료>/slidev-hook.cjs`로 띄움. 훅이 Node `http.ServerResponse.prototype.end`를 감싸 `text/html` 응답의 `<head>` 뒤에 `window.__hvSlides=true`와 다리 스크립트를 넣고 `content-length`·`etag`를 뺌. Slidev 소스는 고치지 않음
- 훅은 Open with Slidev(MIT)의 두 고침도 함께 함: 대괄호, 중괄호, `!(`, `+(`, `@(`가 든 경로를 피하는 `unplugin-vue-components` 정규식 고침, 포트마다 다른 Vite 캐시 폴더(`HV_SLIDEV_PORT`)
- 훅은 덱이 Slidev와 다른 드라이브에 있을 때(Windows)도 고침: Slidev 53은 그 경로가 `..`로 시작하지 않아 자기가 덱 폴더에 설치된 줄 알고, Vite가 Slidev의 꾸러미를 묶지 않아 슬라이드가 비어 보임. `v-click` 같은 Slidev의 부품도 덱의 드라이브에서만 찾아 나오지 않으므로 부품이 있는 드라이브에서 찾게 함. 한 드라이브의 것은 Slidev처럼 한 번에 찾음
- 훅은 덱의 `components` 폴더에서 찾은 부품을 맨 앞에 둠. 같은 이름은 먼저 찾은 것이 보이는데 Slidev의 차례는 폴더 이름순이라, 덱과 Slidev의 자리에 따라 덱의 부품이 밀림. 기본, 테마, 덧붙임끼리의 차례는 Slidev의 것 그대로임
- 다리 스크립트는 postMessage로만 말함: 스크롤, 쪽 번호(`{kind:'slide', n}`), 글쇠, 우클릭 자리, 파일 끌기. 탭 화면은 휠과 쪽 넘김(`{hv:'go', next}`)만 보냄

- 한 파일 HTML은 인라인 스크립트가 가득해 앱 CSP 안에서 돌릴 수 없음(추정, 앞선 분석)
- 앱 전용 URI 스킴(예: `hvslide://`)을 Rust에 등록하고(`register_asynchronous_uri_scheme_protocol`, 확인 `tauri-apps/tauri` dev 가지 `app.rs`) 그 스킴은 연 파일 하나만 돌려줌. 다른 경로 요청은 404
- 그 응답에 따로 CSP를 붙임: 인라인 스크립트·스타일 허용, `connect-src`는 막고 글꼴만 `https://fonts.googleapis.com`, `https://fonts.gstatic.com` 허용(초안, 확인 필요)
- 앱 화면과 다른 출처(origin)라 앱의 저장소·IPC에 닿지 않음. 위 capabilities로 명령도 막음
- 판서 판과 슬라이드 번호 읽기는 창을 만들 때 `initialization_script`로 넣음(확인, `WebviewWindowBuilder::initialization_script`). 이 스크립트는 판서 자료를 창 이벤트로 앱 창에 넘김. 넘기는 길에는 판서 저장에 필요한 한 명령만 여는 별도 capability가 필요할 수 있음(설계 미정, 기술 검증 뒤 정함)
- 개발 서버 주소를 여는 Slidev 창도 같은 방식임

## Slidev 실행

- 코드는 `src-tauri/src/slidev.rs`(명령 `slidev_find`·`slidev_start`·`slidev_stop`·`slidev_install`), 화면 쪽은 `src/html/entry.ts`의 `slidesOf`
- 서버는 탭 화면이 만든 id(`crypto.randomUUID()`)마다 하나. 탭 화면이 닫힐 때(`pagehide`)와 앱이 끝날 때(`RunEvent::Exit`) 끔. 같은 id로 다시 띄우면 먼저 끔
- `slidev_stop`한 id는 적어 두고(`Servers.closed`) 그 id로는 다시 띄우지 않음. 서버를 목록에 넣기 전에 탭이 닫혀도 서버가 남지 않게 함
- 탭의 서버는 답한 뒤에도 1초마다 살아 있는지 봄(`watch`). 스스로 끝나면 이벤트 `slidev-ended`로 id와 출력 끝을 알림. 탭 화면은 쪽을 그대로 두고 다시 띄우며, 그것도 실패하면 까닭과 「다시 띄우기」를 쪽 위에 보이고 덱의 지문이 바뀔 때마다(2초 간격) 다시 해 봄. 답한 지 10초 안에 끝난 서버는 곧바로 다시 띄우지 않음
- Node에 넘기는 경로(작업 폴더, `slidev.mjs`, npm)는 `files::plain`으로 윈도우의 `\\?\`를 뗌. 붙은 채로는 Node가 파일을 찾지 못함
- 기다림 180초. 서버 프로세스가 먼저 끝나면 출력 마지막 12줄을 오류로 보임

### 찾기

- `DESIGN.md` 「Slidev 실행 환경」의 차례를 Rust로 다시 씀. Open with Slidev `extension.js`의 `findSlidevRoot`, `localSlidevPkg`, `detectGlobalSlidev`, `slidevPkgFromPath`, `slidevPkgOk`와 같은 결과를 내게 함
- macOS는 로그인 셸(`$SHELL -l -c 'command -v node; command -v npm'`)로 PATH를 한 번 더 얻음. Windows는 `npm.cmd`로 부름(원본과 같음, PowerShell 실행 정책을 피함)
- 찾은 결과(경로, Node 판)는 설정에 기록해 다음에는 그 경로부터 봄

### 띄우기

- `node <@slidev/cli>/bin/slidev.mjs <md 상대 경로> --port <빈 포트>`를 프로젝트 루트에서 띄움. `--open`은 넘기지 않음
- 포트는 고르고 서버를 띄워 목록에 넣을 때까지 잠그고 고름. 띄운 덱의 포트는 건너뜀. 서버가 끝나도 탭이 닫힐 때까지는 그 탭의 포트로 두어, 남은 페이지에 다른 덱이 뜨지 않게 함. 그 사이 다른 프로그램이 가져가 Slidev가 `already in use`로 끝나면 다음 포트로 다시 띄움. 답한 서버가 이 덱의 것인지는 훅이 붙인 `HV-Server` 머리말로 확인해, 다른 프로그램의 페이지를 열지 않음
- 빈 포트는 3030부터 1씩 올려 찾음(Open with Slidev `openWithSlidev.port` 기본값 3030과 같음, 확인 `open-with-slidev/README.md`)
- 주소가 응답할 때까지 기다린 뒤 Slidev 창에 그 주소를 엶. 기다리는 동안 「준비 중」을 보여 줌
- 대괄호가 든 경로(`[01] 아이티윌` 같은 폴더)는 Open with Slidev가 `glob-fix.js`를 미리 불러 피함(확인, `launch.js`). PC판도 같은 처리가 필요함
- 창을 닫거나 앱을 끝내면 프로세스 묶음을 끝냄(Windows는 `taskkill /T`, macOS는 프로세스 그룹)
- 앱이 갑자기 죽었을 때: Windows는 작업 개체(`KILL_ON_JOB_CLOSE`)가 앱과 함께 끝냄. macOS는 다음에 켤 때 `slidev.rs`의 `end_left`가 `ps`에서 이 앱의 훅으로 띄웠고 부모가 launchd인 것만 끝냄

### 설치

- 받는 곳: `https://nodejs.org/dist/v<판>/`의 배포 파일과 `SHASUMS256.txt`
- 순서: 임시 폴더에 받기 → SHA-256 맞추기 → 풀기 → 앱 전용 Node로 `npm ci --prefix <앱 데이터>/slidev`(앱에 넣은 `package-lock.json`) → 다 되면 제자리 이름으로 옮김
- 진행 이벤트: 단계 이름, 받은 바이트, 전체 바이트
- 실패하면 임시 폴더를 지우고 오류 원문과 수동 설치 명령을 돌려줌
- 설치는 앱에서 하나씩만 함(`INSTALLING`). 다른 탭의 설치는 기다렸다가 먼저 끝난 것을 씀
- npm은 찾은 Node의 옆(링크를 따라간 자리와 링크가 있는 자리, `lib`와 Homebrew의 `libexec/lib`)에서 찾고, 없으면 PATH의 `npm`이 가리키는 `npm-cli.js`를 씀

## 버전 표

### 뼈대가 쓰는 판

- 처음 뼈대(2026-12-19)의 `package.json`, `package-lock.json`, `src-tauri/Cargo.toml`, `src-tauri/Cargo.lock`에서 읽은 값만 적음

| 항목 | 판 | 근거 |
| --- | --- | --- |
| `tauri` | 2.13.1 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `tauri-build` | 2.8.1 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `tauri-plugin-dialog` | 2.9.0 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `wry` | 0.58.2 | `Cargo.lock` |
| `percent-encoding` | 2.3.2 | `Cargo.lock`(`write_file`의 경로 헤더 풀기) |
| `tauri-plugin-single-instance` | 2.5.5 | `Cargo.lock`. Apache-2.0 OR MIT |
| `sha2` | 0.11.3 | `Cargo.lock`. 파일 지문. MIT OR Apache-2.0 |
| `fontdb` | 0.24.0 | `Cargo.lock`. 시스템 글꼴 목록(`std`, `fs` 기능만). MIT |
| `ttf-parser` | 0.25.1 | `Cargo.lock`. `fontdb`가 씀. MIT OR Apache-2.0 |
| `serde` / `serde_json` | 1.0.230 / 1.0.157 | `Cargo.lock`. MIT OR Apache-2.0 |
| `nnnoiseless` | 0.5.2 | `Cargo.lock`. 녹화 마이크 소음 억제(RNNoise). BSD-3-Clause. 따라오는 크레이트: `easyfft`·`rustfft`·`realfft`(MIT)·`num-complex`·`transpose`·`primal-check`·`strength_reduce`·`generic_singleton`·`anymap3`·`array-init`, 모두 MIT 또는 Apache-2.0 |
| `@tauri-apps/cli` | 2.13.1 | `package.json` 고정값, `package-lock.json` |
| `@tauri-apps/api` | 2.13.0 | `package.json` 고정값 |
| `@tauri-apps/plugin-dialog` | 2.9.0 | `package.json` 고정값 |
| `mupdf` | 1.28.6 | `package.json` 고정값. 원본 확장과 같음 |
| `esbuild` | 0.28.2 | `package-lock.json`(`package.json`은 `^0.28.2`) |
| `typescript` | 7.1.2 | `package-lock.json`(`package.json`은 `^7.1.2`) |

- 앱 판은 `package.json`, `Cargo.toml`, `tauri.conf.json` 모두 0.1.0
- 릴리스 빌드 설정: `codegen-units = 1`, `lto = true`, `opt-level = "s"`, `panic = "abort"`, `strip = true`(확인, `Cargo.toml`)
- 아래 「앱 빌드」 표는 2026-12-19 레지스트리의 최신 안정판이고, 뼈대에 아직 없는 플러그인의 참고 값임

### 앱 빌드

| 항목 | 판 | 출처 |
| --- | --- | --- |
| `tauri`(크레이트) | 2.13.1 | crates.io `max_stable_version`, 2026-12-13 |
| `http-range` | 0.1.7 | `Cargo.lock`. `tauri`의 `protocol-asset` 기능이 가져옴. 영상의 필요한 부분만 읽음. MIT |
| `tauri` 최소 Rust | 1.92 | crates.io `rust_version` |
| `tauri-build` | 2.8.1 | crates.io, 2026-12-13 |
| `@tauri-apps/cli` | 2.13.1 | npm 레지스트리 `latest` |
| `@tauri-apps/api` | 2.13.0 | npm 레지스트리 `latest` |
| `wry` | 0.58.2 | crates.io |
| `tauri-plugin-dialog` | 2.9.0 | crates.io |
| `tauri-plugin-updater` | 2.14.1 | crates.io |
| `tauri-plugin-single-instance` | 2.5.5 | crates.io |
| `tauri-plugin-process` | 2.4.0 | crates.io |
| Rust stable | 1.100.1(2026-11-25) | static.rust-lang.org `channel-rust-stable.toml` |
| 빌드용 Node | v26.15.1(LTS) | nodejs.org `dist/index.json`, LTS 시작 2026-10-28 |
| `tauri-apps/tauri-action` | 최신 릴리스 태그 `action-v1.0.1`(2026-12-17) | GitHub API, 같은 태그의 `action.yml`. 워크플로는 쓰지 않음(「워크플로」) |

- 플러그인 크레이트와 같은 이름의 npm 패키지(`@tauri-apps/plugin-*`) 판은 크레이트와 맞춰 고르고, 뼈대 때 `Cargo.lock`·`package-lock.json`으로 고정함
- 파일 시스템(2.8.0), 셸(2.6.0), store(2.5.1), opener(2.7.3) 플러그인은 1차에 쓰지 않음(판은 참고)

### 원본에서 가져오는 라이브러리

| 항목 | 판 | 근거 |
| --- | --- | --- |
| `mupdf`(mupdf.js) | 1.28.6 | `hossam-pdf-viewer/package.json`. npm `latest`도 1.28.6 |
| `katex` | 0.19.2 | 저장소 루트의 `docs/MATH.md`. Android판과 같은 판. 스타일과 `woff2` 글꼴은 `scripts/build.mjs`가 `dist/md/katex/`에 담음 |
| `marked` | 12.0.2 | `hossam-md-viewer/package.json`. npm `latest`는 18.4.2지만 원본과 같은 모양을 위해 올리지 않음 |
| `highlight.js` | 11.11.1 | 같은 파일. npm `latest`는 11.13.0 |
| `dompurify` | 3.5.1 | 같은 파일. npm `latest`도 3.5.1 |

- 원본의 판을 올리는 일은 원본 확장에서 먼저 하고 「따라가기」로 받음

### 앱이 설치하는 Slidev 실행 환경

| 항목 | 판 | 출처 |
| --- | --- | --- |
| Node | v26.15.1 | nodejs.org. v26 LTS(지원 끝 2029-04-30, `nodejs/Release` `schedule.json`) |
| `@slidev/cli` | 53.5.1 | npm 레지스트리 `latest`. `engines.node`는 `>=22.22.0` |
| `@slidev/theme-default` | 확인 필요 | 뼈대 때 lock으로 고정 |

## 빌드와 릴리스

### 흐름

- `desktop-v*` 태그를 올리면 GitHub Actions가 macOS와 Windows에서 빌드해 그 태그의 릴리스에 붙임. 저장소의 릴리스를 Android판과 함께 써서 태그를 `desktop-`으로 시작함
- 행렬: `macos-latest`(Apple 실리콘, `aarch64-apple-darwin`)와 `windows-latest`(`x86_64-pc-windows-msvc`)
- macOS는 Apple 실리콘만 만듦. Intel 맥과 유니버설 빌드는 만들지 않음(주인 결정 2026-12-19)
- Windows arm64를 만들지는 `DESIGN.md` 「정해지지 않은 것」
- 같은 태그 판이 `package.json`, `Cargo.toml`, `tauri.conf.json`과 맞는지 먼저 봄. 다르면 멈춤
- 빌드 전에 TypeScript 타입 검사, `cargo fmt --check`, `cargo clippy -- -D warnings`를 돌림. 단위 시험(`npm test`, `cargo test`)은 워크플로에 없음

### 워크플로

- 파일: 저장소 루트의 `.github/workflows/desktop.yml`. 명령은 `desktop/` 폴더에서 돎
- 시작 조건: `desktop/`이나 이 워크플로가 바뀌는 PR, `workflow_dispatch`, `desktop-v*` 태그 push
- `build` 작업(행렬, 권한 `contents: read`): 판 일치 확인(태그 실행이면 태그 판까지) → Node 26.15.1 → Rust 1.100.1(`rustup`, clippy·rustfmt, 대상 하나) → `npm ci` → 타입 검사 → `build:web` → `cargo fmt --check`·`clippy` → `tauri build --target <대상> --bundles app,dmg|nsis` → 포터블 zip(Windows) → Actions 산출물 올리기
- 산출물 이름: `hossam-lecture-studio-macos-aarch64`(`Hossam Lecture Studio_<판>_aarch64.dmg`), `hossam-lecture-studio-windows-x64`(`Hossam Lecture Studio_<판>_x64-setup.exe`)
- `release` 작업(태그 실행에서만, 권한 `contents: write`): 「업데이터와 서명 키」대로 두 릴리스에 붙임
- PR과 수동 실행은 릴리스를 만들지 않음. 받는 명령: `gh run download <실행 번호> -n <산출물 이름>`
- dmg는 Actions에서만 만듦. Tauri는 `CI` 환경 변수가 있으면 dmg 스크립트에 `--skip-jenkins`를 주어 Finder 꾸미기를 건너뜀(확인, `tauri-bundler` `bundle/macos/dmg/mod.rs`). 로컬 빌드는 `bundle.targets`가 `app`이라 `.app`까지만 만듦
- 서명 비밀값(`TAURI_SIGNING_PRIVATE_KEY`)은 태그 실행에만 넘김. PR과 수동 실행은 그 가지의 코드를 돌리고 산출물이 공개되므로, 키도 앱이 받아들일 서명도 주지 않음. 업데이트 파일(`.app.tar.gz`, 포터블 `.exe`)과 `.sig` 없이 설치 파일만 만들어 통과함. 태그 실행은 비밀값이 없으면 첫 단계에서 멈춤. 업데이트되지 않는 판이 릴리스에 올라가는 것을 막기 위함임
- `tauri-action`은 쓰지 않음. 이름은 `tauri-apps/tauri-action`, 최신 태그 `action-v1.0.1`(확인, GitHub API와 그 태그의 `action.yml`). `tauri build`와 `gh release`로 충분함

| 액션 | 판 | 고정한 커밋 |
| --- | --- | --- |
| `actions/checkout` | v7.0.1 | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-node` | v7.2.0 | `8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce` |
| `actions/upload-artifact` | v7.0.2 | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |
| `actions/download-artifact` | v8.0.2 | `9000827ccba6bdab643e8b6fd33ac0654aef8333` |

- 판과 커밋은 2026-12-19에 GitHub API(각 저장소의 릴리스와 태그)에서 읽음

### 산출물

- `bundle.targets`는 `app`으로만 둠(로컬에서 dmg 스크립트가 Finder 창을 띄울 수 있어 뺌). Actions는 `--bundles`로 dmg·NSIS를 고름.
- macOS: `.dmg`(설치용), `.app.tar.gz`와 `.app.tar.gz.sig`(업데이터용, 확인 https://v2.tauri.app/plugin/updater/)
- Windows: NSIS 설치 프로그램 `-setup.exe`와 `.sig`. MSI는 1차에 만들지 않음(업데이터는 둘 중 하나면 됨, 같은 문서)
- `latest.json`: 업데이터가 읽는 판·주소·서명 목록. 사전 릴리스 `desktop-updater`에 붙임
- WebView2: 설치 프로그램 기본값 `downloadBootstrapper`를 씀. 설치 파일 크기 0MB 증가, 런타임이 없을 때만 받음. Windows 10(2018년 4월 판 이후)과 11은 운영체제에 들어 있음(확인, https://v2.tauri.app/distribute/windows-installer/ 원문). 오프라인 설치(약 127MB 증가)는 쓰지 않음

### 업데이터와 서명 키

- 업데이터는 서명된 산출물만 설치함. 키는 `tauri signer generate`로 만들고, 공개 키는 `tauri.conf.json`에, 개인 키는 빌드 환경 변수 `TAURI_SIGNING_PRIVATE_KEY`(암호는 `TAURI_SIGNING_PRIVATE_KEY_PASSWORD`)로 줌(확인, 업데이터 문서)
- 개인 키를 잃으면 이미 설치한 사용자에게 다시는 업데이트를 보낼 수 없음(확인, 같은 문서). 주인이 안전한 곳에 사본을 둠
- 개인 키와 암호는 저장소에 커밋하지 않음. 원본은 키를 만든 맥의 `~/.tauri/hossam-lecture-studio-desktop.key`·`.key.password`(공개 키는 `.key.pub`), 빌드용은 GitHub 저장소 비밀값에 둠. 키를 만들고 비밀값을 넣는 일은 주인 승인이 필요함(바깥 서비스에 비밀을 올림)
- 확인 주소: `https://github.com/leekh4232/hossam-lecture-studio/releases/download/desktop-updater/latest.json`. 「최신 릴리스」는 Android판일 수 있어 쓰지 않음
- 릴리스 워크플로(`desktop.yml`의 release 작업): 버전 릴리스에 설치 파일 셋만 올리고, `latest.json`과 업데이트 파일 둘은 사전 릴리스 `desktop-updater`에 업데이트 파일, `latest.json`, 지난 판의 파일 빼기 순서로 바꿈. macOS 업데이트 파일도 이름에 판을 넣어 지난 판의 파일을 덮어쓰지 않음. 올리는 동안 앱이 확인해도 `latest.json`이 가리키는 파일이 있게 하기 위함임. `latest.json`의 macOS·포터블 주소는 `desktop-updater`, Windows 설치판 주소는 버전 릴리스의 `setup.exe`를 가리킴
- 앱 동작: 켤 때마다 확인하고, 새 판이면 묻고, 허락하면 받아 두었다가 앱을 끝낼 때 설치하고 다시 시작함(「자동 업데이트」)
- 이 서명은 Apple 공증·Windows 코드 서명과 별개임. 공증 없이도 업데이트는 되지만 처음 설치 때 경고는 남음

### 지원 운영체제

- macOS: Tauri 기본 하한은 10.13(확인, https://v2.tauri.app/distribute/macos-application-bundle/ 원문). 실제 하한은 웹뷰 기능(`getCoalescedEvents` 등 Safari 18.2 이후 WebKit)에 따라 더 올라감. macOS 판별로 WKWebView가 어느 WebKit을 쓰는지는 확인 필요. 기술 검증은 macOS 27.2.1 한 대에서만 해 하한을 정할 근거가 아직 없음. `minimumSystemVersion` 값은 `DESIGN.md` 「정해지지 않은 것」
- macOS는 Apple 실리콘만 지원함. Intel 맥은 지원하지 않음(주인 결정 2026-12-19)
- Windows: Windows 11 x64 이상만 지원함(주인 결정 2026-12-20, 앞서는 Windows 10 1803 이후였음). WebView2가 들어 있음(위 문서)
  - 설치 파일: `src-tauri/windows/hooks.nsh`의 `NSIS_HOOK_PREINSTALL`이 `${AtLeastBuild} 22000`(NSIS `WinVer.nsh`)이 아니면 알림(조용한 설치 `/S`는 콘솔에 씀) 뒤 `Abort`. Tauri 설치 훅(https://v2.tauri.app/distribute/windows-installer/#extending-the-installer)의 이 훅은 「파일 복사, 레지스트리 값, 바로 가기 전」에 불림. 멈추는 방법은 Tauri 문서에 없어, `tauri-cli-v2.13.1`의 `installer.nsi`가 내려받기 거부 때 쓰는 방식(`${Silent}`이면 `WriteErrorToConsole`, 아니면 `MessageBox`, 그 뒤 `Abort`)을 따름
  - 붙들린 실행 파일(2026-12-27): 설치기와 제거 프로그램은 실행 파일을 연 프로세스를 닫을 권한이 없으면 멈춤. ARM 윈도우의 XtaCache 서비스가 방금 끈 x64 앱을 40초 넘게 열어 두므로, 2초가 지나도 열려 있으면 `%TEMP%\hossam-lecture-studio-old`로 옮기고 이어서 함(`HV_FREE_PROGRAM`, 윈도우 11 검사 다음). 치운 파일은 다음 설치나 제거 때 지움. 업데이트 때는 앱 이름의 프로세스를 기다리지 않음. AI가 띄운 `--mcp-stdio`가 앱이 끝난 뒤에도 남기 때문이며, 옮겨진 채로 새 판과 계속 이어짐. 자동 빌드의 `check-held.ps1`이 다시 설치, 업데이트, 제거를 봄
  - 자동 업데이트: 업데이터는 새 setup.exe를 `/P`(passive, 기본)나 `/S`와 `/UPDATE`로 부름(`tauri-plugin-updater` 2.14.1 `config.rs`·`updater.rs`). Windows 11에서는 검사를 그냥 지나감
  - 한계: 검사는 설치 섹션 맨 앞이라 설치 화면(라이선스, 폴더 등)을 다 지난 뒤에 멈춤. 그 앞의 WebView2 설치 섹션(`webview2.nsh`)과 재설치 화면의 「지우고 설치」가 먼저 돌 수 있음(코드 읽기). 첫 화면 전에 막는 방법(`.onGUIInit`)은 Tauri 문서에 없어 쓰지 않음. Windows 10 기기가 없어 막는 동작은 실행으로 확인하지 못함
  - 포터블판과 앱 시작은 버전을 막지 않음(주인 결정)
- Windows는 x64만 만듦. ARM64 Windows에서는 x64 에뮬레이션으로 씀(주인 결정 2026-12-19, `DESIGN.md` 「정해진 것」 13번)
- Linux: 1차에서 만들지 않음(지시에 없음)

## 기술 검증

- 옛 앱의 뼈대로 2026-12-19에 Mac 한 대에서 한 검증의 결론. Windows에서는 하지 않음

### 결론

- 100MB대 PDF는 mupdf.js 그대로 열기·판서·저장이 모두 되고 빠름
- 400MB대 PDF는 열기·판서는 되지만 저장이 실패함
- 메모리는 문서를 닫거나 바꿔도 줄지 않고, 저장하면 두 배쯤 늘어남
- 주인 결정: 「mupdf.js 유지 + 저장 대책」. 바뀐 부분만 덧붙여 저장하기와 문서를 닫을 때 엔진 다시 띄우기를 넣음(「PDF 저장과 큰 파일」)

### 웹뷰 차이

- 있음: 모듈 워커, WASM과 CSP `'wasm-unsafe-eval'`, `OffscreenCanvas`, `createImageBitmap`, `getCoalescedEvents`, popover
- 없음: File System Access API(어댑터로 대신함), `queryLocalFonts`, Translator, Keyboard Lock, `getAsFileSystemHandle`
- 합성 이벤트에서는 `setPointerCapture`가 `NotFoundError`를 냄. 실제 입력에서는 나지 않음. 시험 코드만 감쌈

### 확인하지 못한 것

- 실제 펜(태블릿·Apple Pencil) 입력. 실제 입력은 마우스 끌기 1회뿐
- dmg 크기, 실행 파일 안 wasm 몫, 인쇄, 글꼴, 끌어 놓기, 최근 문서, 개발 빌드
- 실제 교안 PDF

## PDF 저장과 큰 파일

### 상태

- 「옮기지 못함」(번역)은 단추를 숨김.
- 저장한 뒤에는 실행 취소 기록이 저장 때부터 다시 시작함. 바뀐 부분만 덧붙인 뒤 문서를 다시 열기 때문임. 원본과 다른 동작임
- 다른 이름으로 저장하거나 파일 전체로 저장한 뒤에는 다음 제자리 저장도 파일 전체로 씀(큰 파일에서는 실패할 수 있음)
- 쪽이나 주석을 지우거나, 메모·글 상자의 글과 양식 값을 바꾸거나, 실행 취소했으면 덧붙이지 않고 파일 전체를 씀(`leaves`). 덧붙이면 앞 내용이 파일 안에 남기 때문임. 저장한 적이 없는 것도 같음. mupdf의 덧붙임 저장은 그사이 만든 객체를 모두 씀
- 전체를 쓰지 못하면(360MB보다 큰 파일, 메모리 부족) 덧붙이고, 지우거나 바꾸기 전 내용이 남았다고 저장 알림에 적음(`left`)
- 전체를 새로 쓰면 전자 서명이 깨지므로, 서명된 문서면 같은 파일에 쓰기 전에 물음(`breaksSignature`, 「다른 이름으로 저장」 「그대로 저장」 「취소」). 덧붙임 저장은 서명을 지키므로 묻지 않음
- 임시 보관(변경 10초 뒤, 계속 쓰면 60초마다)은 원본처럼 문서 전체를 복사함. 파일이 360MB(`COPIED`)보다 크면 복사하지 않고 보관하지 못했다고 알림. 엔진의 메모리가 모자라 실패하면 그 뒤의 제자리 저장까지 실패하기 때문임(500MB에서 재현, 2026-12-26)

### 저장이 판서를 잃지 않게

- 까닭: mupdf는 자리가 틀린 객체를 처음 읽을 때 문서를 수리하고, 그때까지 한 변경을 말없이 버림. 저장하려고 만든 사본에서도 같음
- 열 때 모든 객체를 읽어 수리를 먼저 끝냄(`repairNow`). 사본, 끼워 넣는 PDF, 강의의 원본도 같음
- 저장한 바이트를 다시 열어 쪽과 주석의 수를 견줌(`mustHold`). 다르면 저장하지 않은 것으로 봄. 덧붙임 저장이 이 견주기에서 떨어지면 파일 전체 저장으로 넘어감
- 360MB(`COPIED`)보다 큰 파일은 전체를 새로 쓰지 못함. 다른 이름으로 저장할 때와 밖에서 바뀐 파일을 덮어쓸 때는 연 바이트 뒤에 바뀐 것을 붙인 전체를 씀(`grown`, 380MB로 확인). 구조가 손상돼 이것도 안 되는 파일은 열 때 알림(`savable`)
- 파일을 쓰는 동안 뷰어가 `hvWriting`으로 알려 탭을 바뀐 것으로 다룸. 사본과 추출한 쪽을 쓰는 중에도 Dock 종료와 로그아웃이 창 닫기로 넘어오고, 창 닫기는 쓰기를 기다림
- 내려받기 폴더의 새 이름은 빈 파일을 먼저 만들어 차지함(`take_name`). 두 탭이 거의 동시에 저장해도 덮지 않음
- 닫기는 쓰던 것을 기다림: 저장소 쓰기는 읽고 답을 받아 쓰므로, 답을 받기 전에 프레임을 떼면 쓰기가 나가지 않음. `leave`가 `Keeper.idle`, `Bookmarks.idle`, 최근 문서 쓰기(`listed`)를 기다림
- 보관본 명령(`kept_*`)과 `file_gone`은 메인 스레드 밖에서 돎(`command(async)`). 큰 PDF의 `fsync`와 끊긴 네트워크 드라이브가 화면을 멈추지 않게 함
- 여는 시간(이 Mac, node, 고치기 전과 뒤): 5MB 1,500쪽 41ms와 67ms, 301MB 300쪽 81ms와 94ms, 501MB 118ms와 158ms, 14MB에 객체 10만 개 42ms와 215ms
- 임시 보관 사본을 만드는 시간(같은 조건): 5MB 1,500쪽 105ms와 261ms, 301MB 310ms와 385ms, 객체 10만 개 741ms와 1,171ms

### 큰 파일

- 방법: 2초마다 footprint와 RSS, 앱과 앱이 띄운 WebKit 프로세스 합, 각 구간 끝 값. 합성 펜으로 1쪽에 한 획
- 126MB(200쪽): 첫 쪽 368ms, 저장 204ms 성공. 다시 열어 Ink 1개, 원본 바이트가 앞에 그대로 있고 1,824바이트가 붙음
- 410MB(450쪽): 첫 쪽 509ms, 저장 629ms 성공. 문서 닫기 뒤 최근 문서로 다시 열어(568ms) Ink 1개, 1,830바이트가 붙음

| 구간 | 대책 뒤 footprint 합 | 대책 전(기술 검증) |
| --- | --- | --- |
| 126MB 연 뒤 | 710MB | 689MB |
| 126MB 저장 뒤 | 949MB | 1,297MB |
| 126MB 닫은 뒤 | 257MB | 줄지 않음 |
| 410MB 연 뒤 | 1,144MB | 1,623MB |
| 410MB 저장 뒤 | 2,666MB | 저장 실패(시도 뒤 3.3GB) |
| 410MB 닫은 뒤 | 2,145MB | 확인 안 함 |
| 410MB 다시 연 뒤 | 1,628MB | 확인 안 함 |
| 전체 최고 | 3,152MB | 3.8GB |

- 126MB는 닫으면 WebContent가 743MB에서 50MB로 줄어 작업자를 끝내는 대책이 들음
- 410MB는 닫은 뒤 10초 안에 WebContent가 2,155MB에서 1,634MB로만 줄었음. 남은 몫이 무엇인지(페이지 쪽 바이트 사본, 쓰레기 수거 시점)는 확인하지 못함
- 앱(Rust) 프로세스가 410MB를 읽은 뒤 약 480MB로 남음. 원인은 확인하지 못함
- 기술 검증은 다른 순서(410MB를 처음부터 열고 마지막 쪽에 판서)로 재서 바로 견줄 수 없는 값이 있음
- 저장 뒤 메모리가 늘어나는 것은 덧붙임 저장 결과(파일 전체)를 페이지와 엔진이 한 벌씩 더 들기 때문으로 추정함. mupdf `Buffer`를 바로 다시 여는 방식으로 줄일 수 있을지는 확인하지 않음

### 확인하지 못한 것

- Windows: 「다음으로 열기」 메뉴를 화면에서 열어 보지 않음, 최근 문서 목록 화면은 확인하지 않음
- Windows: 창 왼쪽 가장자리에 폭 12픽셀쯤의 검은 띠가 캡처에 찍힘. 캡처 방식 탓인지 실제 화면에도 있는지는 확인하지 못함
- Windows: 3쪽 PDF를 연 상태의 개인 메모리가 386.4MB로 앞서 잰 46쪽 PDF(277.1MB)보다 높음. 원인은 확인하지 못함(에뮬레이션 값)
- Windows: x64 실기기(에뮬레이션이 아닌 값)
- 실제 펜 입력, 서명, 임시 보관 되살리기, macOS의 인쇄와 닫기 확인 창, macOS의 단추 모양, 클립보드 그림 쓰기
- 실제 교안 PDF

## 메뉴바

### 상태

- 주인 결정과 메뉴 구성은 `DESIGN.md` 「메뉴」
- 원본 고친 곳: `upstream/pdf-viewer/src/viewer/main.ts`에 `window.viewerMenu`(메뉴 항목이 부르는 함수 묶음)와 `saveOrPrint`(⌘S·⌘P 처리를 메뉴와 함께 씀). `UPSTREAM.json` patches에 적음
- 쓸 수 없을 때 항목을 끄지 않고 아무 일도 하지 않게 함. 까닭은 `DESIGN.md` 「동작」
- Windows는 창마다 메뉴를 따로 만듦(`WebviewWindowBuilder::menu`). 처음에는 앱 메뉴 한 벌을 모든 창이 함께 썼는데, 창을 닫으면 Windows가 그 메뉴를 없애 남은 창의 메뉴가 사라졌음(Windows 확인에서 `GetMenuItemCount` -1). 창마다 만든 메뉴는 Tauri의 메뉴 보관함(stash)에 남아 창을 닫아도 Rust 쪽에서 다시 없애지 않음. 닫은 창 하나에 메뉴 하나가 남음(작음)
- 단축키 겹침: 화면이 처리한 단축키(`preventDefault`)를 1초 동안 기억해, 같은 글쇠의 메뉴 항목이 그 안에 오면 하지 않음. macOS 웹뷰는 단축키를 먼저 페이지에 주고 처리하지 않은 것만 메뉴로 넘김(추정, WebKit 동작)
- Windows는 웹뷰에 초점이 있을 때 메뉴 단축키가 메뉴에 닿는지 확인하지 못함. 그래서 원본에 없는 Ctrl+O·Ctrl+W를 페이지가 직접 받음
- 글쇠 하나짜리 단축키 표시(단축키 단계): 뷰어(`src/platform/menu.ts`)가 시작할 때와 다시 보일 때(설정을 닫으면 창 화면이 알림) 설정 「단축키」의 동작별 첫 글쇠를 `menu_keys`로 앱에 알림. 앱(`menu.rs`)은 같은 값이면 그냥 두고, 도구·이전 쪽·다음 쪽·발표 항목을 동작 이름(도구는 `tool:` 뒤)으로 기억해 글에 글쇠를 붙이고, 뒤에 만드는 메뉴에도 씀(`Keys`). Windows는 `\t글쇠`, macOS는 ` (글쇠)`(우클릭 단계, `with_key`)
- 정보 창 오마주 글(우클릭 단계): `AboutMetadata.copyright`에 둠. muda 0.22.3 소스에서 macOS는 `comments`·`license`·`website`를 쓰지 않고(`NSAboutPanelOptionCopyright`·`Credits`만), Windows는 `credits`를 쓰지 않음(`show_about_dialog`가 `comments`·`copyright`를 글 끝에 붙임). 두 쪽이 함께 쓰는 칸은 `copyright`뿐임
- 근거: muda 0.22.3 Windows `set_text`·메뉴 넣기는 가속키가 없으면 받은 글을 그대로 씀(`platform_impl/windows/mod.rs`). Win32 메뉴는 탭 뒤 글을 오른쪽에 맞춰 보임. 가속키 표에는 넣지 않으므로 글을 칠 때 가로채지 않고 두 번 하지도 않음
- macOS는 muda가 단축키를 `setKeyEquivalent`로만 걸고, wry 0.58.2 `WryWebViewParent`의 `keyDown:`이 웹뷰가 처리하지 않은 누름을 모두 `mainMenu.performKeyEquivalent`로 넘김. 표시만 하는 길이 없어 걸지 않음

## 탭

### 상태

- 주인 지시와 탭 동작은 `DESIGN.md` 「창과 탭」. 이 절은 어떻게 만들었는지와 그 근거임(2026-12-20)
- 바뀐 결정: 「문서마다 창 + 한 번만 실행」 → 「창 하나 + 문서마다 탭 + 한 번만 실행」. 「이미 열린 문서는 그 창을 앞으로」 → 그 탭으로 감(창도 앞으로)

### 고른 방식

- 창 하나에 웹뷰 하나. 웹뷰가 여는 창 화면(`src/shell/`, `dist/index.html`)이 탭 목록을 맡고(탭 줄은 2026-12-25부터 각 뷰어가 그림, 「화면 모양」), 탭마다 원본 뷰어 화면(`viewer.html`)을 iframe 하나에 띄움
- 탭을 오가면 iframe을 `visibility`로 숨기고 보임. 크기와 자리는 그대로 두어 뷰어의 확대·스크롤·판서·실행 취소 기록이 그대로 남음(`display:none`이면 뷰어가 크기 0으로 다시 배치될 수 있어 쓰지 않음)
- 원본 뷰어 코드는 탭을 모름. 탭 하나가 원본 확장의 브라우저 탭 하나와 같은 자리임. 원본 고친 곳은 두 줄(아래 「원본 고친 곳」)
- 창의 일은 창 화면이 함: 열 문서 받기, 메뉴 항목을 보이는 탭에 넘기기, 전체 화면, macOS 인쇄, 창 닫기 전 물음, 끌어 놓기 표시. 각 탭의 뷰어는 `top.hvShell`(`src/shell/api.ts`)로 창 화면을 부름
- 탭 목록의 주인은 창 화면임. Rust는 창 화면이 알려 준 탭 목록(`tabs_changed`)을 제목과 메뉴 「열린 문서」에만 씀. 이미 열린 문서인지는 창 화면이 탭의 경로로 가림
- 열 문서는 Rust가 줄(`Tabs::openings`)에 넣고 창에 `opening` 이벤트를 보냄. 창 화면은 처음 뜰 때와 이벤트를 들을 때마다 `take_openings`로 줄을 비움. 창 화면이 아직 듣지 못할 때 온 문서도 잃지 않음

### 버린 방식

- 문서마다 웹뷰를 한 창에 넣기(`Window::add_child`): Tauri 2.13.1에서 `unstable` 기능 뒤에 있음(확인, `tauri-2.13.1/src/window/mod.rs` 1235줄 `#[cfg(any(test, all(desktop, feature = "unstable")))]`, `Cargo.toml` 123줄 `unstable = ["tauri-runtime-wry?/unstable"]`). 까닭 없이 불안정 기능을 쓰지 않는다는 기준에 걸림. 탭마다 웹뷰가 생겨 macOS는 WebContent 프로세스가 탭마다 늘 것으로 추정함(문서마다 창과 같음)
- 웹뷰 하나에서 뷰어 코드를 여러 벌 돌리기: 원본 뷰어는 모듈 전역 상태와 고정 id(`#pages`, `#empty` 등)를 써서 한 페이지에 두 벌을 둘 수 없음. 원본을 크게 고쳐야 함(확인, `upstream/pdf-viewer/src/viewer/main.ts`)
- macOS 운영체제 탭(`tabbing_identifier`): 문서마다 창 그대로라 메모리가 줄지 않고 Windows에 같은 기능이 없어 두 운영체제 동작이 달라짐
- 탭을 바꿀 때 문서를 다시 열기: 판서 실행 취소 기록과 저장하지 않은 변경이 남지 않아 요구에 맞지 않음

### 탭 화면이 Tauri를 부르는 길

- Tauri가 넣는 `__TAURI_INTERNALS__` 등 초기화 스크립트는 「주 프레임에만」으로 등록됨(확인, `tauri-2.13.1/src/manager/webview.rs` 165~168줄 `main_frame_script`, `for_main_frame_only: true`). wry는 Windows에서는 이 설정과 상관없이 하위 프레임에도 넣는다고 적음(확인, `wry-0.58.2/src/lib.rs` 1030줄). 운영체제마다 iframe 안 사정이 다름
- 그래서 빌드가 모든 묶음의 `window.__TAURI_INTERNALS__`를 `top.__TAURI_INTERNALS__`로 바꿈(`scripts/build.mjs` `define`). 탭의 뷰어도 늘 창 화면의 Tauri로 명령을 부르고, 두 운영체제가 같은 길을 씀. 창 화면에서는 `top`이 자기 자신임
- 원시 바이트 본문: Tauri는 `ArrayBuffer.isView`로 가림(확인, `tauri-2.13.1/scripts/process-ipc-message-fn.js` 9~10줄). 다른 프레임에서 만든 `Uint8Array`도 바이트 본문으로 감. 앱은 바이트를 늘 `Uint8Array`로 보냄
- 탭의 뷰어는 Tauri 이벤트를 듣지 않음. 이벤트는 창 화면만 들어 닫은 탭의 함수가 창 화면에 남지 않게 함. 명령의 응답 콜백은 한 번 쓰고 지워짐

### 둘째 문서 빈 창

- 확인(코드): 창 하나로 바꾸기 전 새 창을 만드는 자리는 `docs::new_window`이고, 부르는 곳은 셋임
  - 메뉴 「최근 문서」 항목: `menu::clicked`(메뉴 이벤트 처리기) → `menu::act` → `docs::open` → `new_window`
  - 앱의 「파일 열기」 단추·메뉴 「열기」·첫 화면의 최근 문서: 페이지 → `open_document`(동기 명령, `async` 아님) → `docs::open` → `new_window`
  - 실행 중에 다시 실행: 한 번만 실행 플러그인 콜백 → `open_all` → `new_window`. Windows는 이 콜백을 숨은 창의 `WM_COPYDATA` 처리 안에서 부름(확인, `tauri-plugin-single-instance-2.5.5/src/platform_impl/windows.rs` 197~224줄). macOS는 다른 스레드에서, 앱이 준비를 마치기 전에도 부르므로 문서를 여는 일은 주 스레드에 맡김(`run_on_main_thread`)
  - macOS 끌어 놓기: 창 이벤트 처리기(`on_window_event`) → `open_all` → `new_window`. Windows는 Tauri 끌어 놓기를 꺼서 이 길이 없음(뷰어가 그 창에서 엶)
- 확인(문서): Tauri 소스의 `WebviewWindowBuilder::new` 「Known issues」에 「On Windows, this function deadlocks when used in a synchronous command and event handlers」, 「You should use `async` commands and separate threads when creating windows」가 있음(`tauri-2.13.1/src/webview/webview_window.rs` 56~59줄, wry 이슈 583). 공식 문서에 「Commands without the async keyword are executed on the main thread unless defined with #[tauri::command(async)]」가 있음(https://v2.tauri.app/develop/calling-rust/ 「Async Commands」)
- 확인(Windows 재현): 메뉴 명령(`WM_COMMAND`)으로 「최근 문서」의 둘째 문서를 열면 자식 창이 없는 새 창이 생기고 앱의 모든 창이 응답 없음이 됨. 2분 넘게 풀리지 않았고 CPU 시간이 늘지 않음. 최근 문서 기록에는 남음. 위 「메뉴 이벤트 처리기 안에서 창 만들기」와 맞음
- 추정: 주인이 본 빈 창(앱은 멈추지 않음, `WRY_WEBVIEW`는 있으나 그리는 WebView2 창이 붙지 않음, 「열린 문서」에 없음, 최근 문서 기록에만 남음)은 동기 명령 `open_document` 안에서 창을 만든 경우로 봄. 최근 문서 기록(`remember`)은 창 만들기 전에 하고, 「열린 문서」와 메뉴 고치기는 창 만들기가 끝난 뒤에 하므로 창 만들기가 끝나지 않으면 그 모습이 됨. 앱 전체가 멈추지 않은 까닭은 확인하지 못함
- 추정: 공유 폴더(UNC) 경로는 원인이 아닌 것으로 봄. 창 주소에는 최근 문서 id만 들어가고(`viewer.html?recent=<id>`), 창 label은 `doc-<번호>`여서 경로가 창 만들기에 닿지 않음. 경로는 `files::real`(canonicalize)이 `\\?\UNC\…` 꼴로 맞춘 뒤 파일 읽기와 최근 문서에만 씀. 공유 폴더 문서를 실제로 여는 것은 이 Mac에서 확인하지 못함
- 탭 설계가 피하는 방법: 창은 `setup`에서 한 번만 만듦(`lib.rs`). 모든 열기 경로는 줄에 넣고 이벤트를 보낼 뿐 창을 만들지 않음. 창이 없을 때(앱이 끝나는 도중 등)만 따로 만든 스레드에서 만듦(`docs::show`). 두 경우 모두 창 만들기 자체가 없어짐. 공유 폴더 문서도 같은 길로 탭에 열림

### 메모리

- 문서마다 창일 때 문서 하나가 더한 것: 창, 웹뷰 하나(macOS WebContent 프로세스 하나로 추정, Windows는 WebView2 렌더러 하나로 추정), 뷰어 화면 한 벌, PDF 작업자 하나(mupdf WASM 인스턴스 하나)
- 탭일 때 문서 하나가 더하는 것: 같은 출처 iframe 하나(같은 WebContent·렌더러 프로세스 안의 화면 한 벌과 JS 영역 하나), PDF 작업자 하나. 웹뷰 프로세스는 늘지 않을 것으로 추정함(이 Mac에서는 탭 셋까지 WebContent 하나로 확인함, 「메모리 측정」)
- 창 화면이 더하는 것: `shell.js` 하나, 탭 줄 DOM

### 원본 고친 곳

- `upstream/pdf-viewer/src/viewer/main.ts`: 끌어 놓은 파일을 `window.openApart`가 있으면 그쪽으로 보냄(앱이 탭으로 엶). 다른 탭에 떨어진 파일을 이 뷰어가 열 수 있게 `window.viewerOpen`(= `openHandle`)을 둠. `UPSTREAM.json` patches에 적음

### 메뉴 수정 `1606b4c`

- 보존함. 「Windows는 창마다 메뉴」는 창이 하나라 메뉴도 하나가 됨. 창을 만들 때 그 창에 메뉴를 붙이는 방식(`WebviewWindowBuilder::menu`)을 그대로 둠. 앱 메뉴로 되돌리면 Windows에서 확인하지 않은 다른 길이 되기 때문임
- 「최근 문서가 비면 꺼짐」과 「Windows 최소화의 Ctrl+M 뗌」은 그대로 둠
- 「열린 문서」 항목 id가 `window:<label>`에서 `tab:<번호>`로 바뀜. 고르면 창 화면에 `show-tab` 이벤트를 보냄

### 메모리 측정

- 방법: 2초마다 `ps` RSS. 앱 프로세스와 실행 뒤 새로 생긴 WebKit 프로세스의 합. 「큰 파일」의 footprint와 다른 값이라 바로 견주지 않음
- 잰 것: 탭이 셋이 될 때까지 WebKit 프로세스는 WebContent 하나, GPU 하나, Networking 하나로 늘지 않음
- 잰 것(RSS 합, WebContent): 탭 1개 469MB(261MB), 탭 2개 658MB(373MB), 탭 3개 764MB(459MB). 작은 합성 PDF에서 탭 하나가 약 100MB를 더함
- 잰 것: 전체 화면에 들어간 뒤 WebContent가 799MB가 되었고, 탭을 하나로 줄인 뒤에도 806MB로 남음. 닫은 탭의 메모리를 웹뷰가 언제 돌려주는지(쓰레기 수거, 할당기)는 확인하지 못함
- 잰 것(2026-12-26, macOS, WebContent의 footprint): 문서 하나 392MB, PDF·md·html 30개(작은 합성 문서)를 한꺼번에 놓은 뒤 376MB, 30개를 차례로 다 본 뒤 2,254MB. 앱은 꺼지지 않고 앞 탭의 판서와 자리가 그대로임. 한 번 읽은 탭은 닫을 때까지 메모리에 둠
- 추정: 문서마다 창이었다면 둘째 문서부터 WebContent 프로세스가 하나씩 더 생김. 이번 판에서는 생기지 않음. 문서마다 창 판의 같은 값은 이번에 재지 않아 몇 MB 줄었는지는 확인하지 못함

## 끊겨도 잃지 않게

- 화면이 다시 읽히거나 화면 프로세스가 죽으면 창 화면이 열려 있던 탭을 다시 엶. 경로와 보이는 탭을 `sessionStorage`에 둠(`src/shell/main.ts` `keepTabs`·`openAgain`). 저장하지 않은 변경은 임시 보관에서 되살릴지 물음. 「탭 사용」을 꺼 두었어도 열려 있던 문서는 모두 탭으로 엶
- 다시 연 뒤 60초 안에 또 죽으면 열지 않고 알림. 문서 때문에 되풀이해 죽는 것을 막기 위함
- 녹화 중이었으면 툴바가 녹화 상태를 이어받고(파일을 닫는 중이었으면 `rec_closed`로 끝을 기다려 알림), 수업 중이었으면 앱이 그때까지를 저장하는 길로 넘김(`class_left`)
- Windows `guard_win.rs`: 새로고침·찾기 같은 브라우저 단축키를 끔, 화면 프로세스가 죽으면 다시 읽음, 60초 안에 네 번 죽거나 브라우저 프로세스가 죽으면 알리고 끝냄, 로그아웃과 종료 때 물을 것이 있으면 멈추고 물음(`WM_QUERYENDSESSION`). 물을 것의 목록은 macOS와 함께 쓰는 `ending.rs`의 `asks`
- 오류 기록 `died.rs`: 패닉과 Windows의 화면 프로세스 죽음을 앱 자료 폴더의 `errors.log`에 남김. 256KB를 넘으면 앞의 것은 `errors.before.log`로 옮김. 밖으로 보내지 않음
- 메모, 글 상자, 양식에 쓰는 중이면 아직 변경이 아니어도 저장할 것이 있는 문서로 알림(`platform/window.ts` `typed`). 로그아웃과 맥의 종료에서도 물음
- 설정 파일을 읽지 못하면 알리고 기본값으로 문서를 엶. 읽지 못한 동안 기본값을 파일에 쓰지 않음
- 최근 문서 목록을 읽지 못하면 연 문서를 따로 기억해 그대로 엶(`store.rs`의 `unread`). 읽게 되면 있던 목록에 합치고, 그 전에는 파일에 쓰지 않음
- 포터블판 새 판 바꾸기의 이름 바꾸기 두 번 사이에 끊기면 exe가 없는 틈은 남음. Windows에 한 번에 바꾸는 방법이 없음(`ReplaceFileW`도 두 단계). 이때 `.old`와 `.new`가 온전히 옆에 있어 이름만 되돌리면 됨

## 설정

### 상태

- 설정 화면, 탭 켬·꺼짐, 창 자리 기억, 최근 문서 개수, 처음 테마·확대의 동작은 `DESIGN.md` 「창과 탭」·「설정」. 이 절은 짜임과 근거임(2026-12-20)

### 짜임

- 설정 판: 창 화면(`src/shell/`)의 `#settings` 판 안 iframe에 `options.html`을 엶. 열 때마다 새로 불러 지금 값으로 그림. 닫으면 `about:blank`로 비움
- 설정 페이지 묶음(`src/pdf/options-entry.ts`): `platform/files.ts` → `platform/options.ts`(크롬 대용품, 앱 묶음 더하기, 브라우저 전용 항목 숨김) → 원본 `options.ts`. 원본의 IndexedDB 모듈은 뷰어처럼 앱 저장소로 바꿔 끼움
- 크롬 대용품: `runtime.getManifest`는 빌드가 넣는 판 번호(`HV_VERSION`, `tauri.conf.json`), `extension.isAllowedFileSchemeAccess`는 참, `permissions`는 늘 없음. 숨긴 항목만 이 값들을 씀
- `platform/shell.ts`(창 화면 `top.hvShell`)와 `platform/os.ts`(운영체제, Windows 단축키)를 `window.ts`에서 떼어 냄. `window.ts`는 뷰어 화면의 `#empty`를 잡으므로 설정 페이지가 불러오면 깨지기 때문임
- 앱 설정 읽기는 `platform/app-settings.ts` 한곳(기본값 포함). 창 화면과 설정 페이지가 함께 씀
- 다시 읽기: 판을 닫으면 창 화면이 각 탭의 뷰어에 `visibilitychange`를 보내 원본 뷰어가 PDF 설정을 다시 읽게 하고, 자신은 앱 설정을 다시 읽음
- 탭 차례: 열기 요청은 줄(`queued`) 하나로 차례대로 처리함. 저장 물음에 답하기 전에 다음 문서가 끼어들지 않음
- 잠든 탭(2026-12-26): 개수 제한이 없어 한꺼번에 받은 문서는 이름과 경로만 둔 탭(`Tab.asleep`)으로 만들고, 마지막 문서만 뷰어를 불러옴. 나머지는 `show`가 처음 보일 때 읽음. 닫기는 물을 것이 없어 읽지 않고 지움. MCP가 잠든 탭을 읽으려 하면 보이지 않은 채 읽기를 기다려 답함(`mcp.ts`). 스크립트가 글을 그리는 html은 글이, 덱은 쪽의 글이(단추가 먼저 그려짐) 생길 때까지 2초까지, 아직 오는 중인 html은 1.5초까지 기다린 뒤 있는 글로 답함(`html-bridge.js`). 글이 하나도 없으면 여는 중이라고 답함. 쪽이 없는 PDF와 여는 중인 강의·초안은 빈 글 대신 까닭(암호, 되살리기 물음, 열 수 없음, 여는 중)을 답함(`pages.ts` `whyNoPages`)
- 바꿔 열기(탭 꺼짐): 보이는 탭의 `viewerClose()`(원본 `closeDocument`가 닫았는지 돌려줌)가 참이면 그 탭에 새 뷰어를 불러옴. 닫는 동안 뷰어가 「문서 없음」을 알려도 탭을 지우지 않게 `next` 표시를 둠
- 창 닫기: `onCloseRequested`가 탭 차례대로 뷰어의 `viewerLeave(asking)`를 부름(원본 `Saver.leave` 물음 창). 문서를 남기면 null이라 창 닫기를 막음. 아니면 임시 보관을 버리는 함수를 주고, 창 화면은 모든 문서가 답을 마친 뒤에만 부름. 물음 중에 다시 닫으면 떠 있는 물음을 보여 줌
  - 하고 있는 일의 물음도 같은 순서에 이어 붙임(`src/shell/closing.ts`의 `closes`). 끝내는 함수는 모든 물음에 답한 뒤에만 부름. 올리기와 내보내기는 화면이 모르므로 `closing_work`(lib.rs)로 물음
- 마지막 창이 닫힘(`ExitRequested`, 코드 없음): 끝내기를 막고 정리(`end_work`)를 따로 만든 스레드에서 함. 주 스레드가 살아 있어 그동안 두 번째 실행이나 Finder가 넘긴 문서가 새 창을 만들 수 있음. 정리를 마쳤을 때 창이 없으면 `exit(0)`, 있으면 그대로 이어 감. Dock 종료처럼 바로 끝나는 길은 `RunEvent::Exit`에서 같은 정리를 함
  - 창이 없으면 그때부터 여는 문서는 창을 만들지 않고 모아 두었다가(`docs::hold`) 앱 자료 폴더의 `open-next.json`에 남기고, 다시 시작한 앱이 읽어 엶(`docs::leave`, `docs::left`). 업데이트를 넣는 몇 초 사이에 연 문서를 잃지 않게 함
  - 확인(macOS, 2026-12-26): 넣기를 5초로 늘린 빌드에서 그 사이 두 번째 실행이 넘긴 md가 다시 시작한 앱에 열림
  - 확인(macOS, 2026-12-26): 정리를 5초로 늘린 빌드에서 그 사이 두 번째 실행이 넘긴 md가 새 창에 열리고, 다시 끝내면 앱이 끝남. Finder로 여는 길과 Windows는 확인하지 않음
- 사본의 내려받기 저장: `window.saveDownload`가 끝날 때까지 기다려, 쓰지 못하면 닫지 않음
- 뷰어가 창 화면에 알리는 것(`report`): 문서 이름, 「열 수 없음」 여부, 저장하지 않은 변경 여부. 마지막 값은 Rust로 가서 Dock 종료 때 쓰임

### Dock 종료와 로그아웃(macOS)

- 확인(코드): tao 0.38의 앱 대리자(`TaoAppDelegateParent`)에는 `applicationShouldTerminate:`가 없음. 그래서 Dock 「종료」와 로그아웃은 `applicationWillTerminate`로 바로 가고 Tauri의 `ExitRequested`가 오지 않음
- `src-tauri/src/quit.rs`: objc 런타임으로 그 클래스에 `applicationShouldTerminate:`를 더함(`class_addMethod`). 저장하지 않은 변경, 방송, 수업 저장, 강의 영상 만들기, 유튜브 올리기, PDF 내보내기(`ending.rs`의 `asks`)가 모두 없으면 창 자리를 남기고 바로 끝냄(`NSTerminateNow`). 하나라도 있으면 끝내기를 미루고(`NSTerminateCancel`) 창을 닫아 창 닫기와 같은 물음을 거침
- Dock 「종료」는 녹화 중이거나 넣을 새 판이 있을 때도 창을 닫는 길로 감. 바로 끝내면 주 스레드가 마무리에 묶여 그동안 Finder에서 연 문서를 받지 못하기 때문임
- 로그아웃·재시동·시스템 종료는 종료 Apple event의 까닭(`kAEQuitReason`)으로 가려냄. 까닭이 없거나 `kAEQuitAll`이면 앱만 끝내는 것으로 봄
- 더한 의존성: `objc2` 0.6.5(macOS만). tao가 이미 쓰는 판이라 새 크레이트가 늘지 않음
- 확인하지 못한 것: 로그아웃 때 운영체제가 「취소」를 앱이 끝내기를 막은 것으로 보는지, 물음에 답하는 동안 로그아웃이 기다리는지

### 창 자리

- `docs.rs`의 `keep_place`가 창을 닫을 때(`CloseRequested`)와 Dock 종료 때 `store/app.json`의 `window`에 남김. `new_window`가 그 값으로 창을 만듦
- 자리는 물리 픽셀(`outer_position`), 크기는 논리 픽셀(`inner_size`를 배율로 나눔). 제목 줄 왼쪽 끝이 들어 있는 모니터를 물리 좌표로 찾고, 그 모니터 배율로 논리 자리를 만들어 창을 만듦. Windows는 배율이 다른 모니터 사이에서 Tauri가 다른 배율로 바꿀 수 있어 만든 뒤 물리 자리로 한 번 더 옮김
- Windows 메뉴 줄: Windows 확인에서 실행마다 창 높이가 물리 39px(배율 200%, 논리 19.5)씩 줄어듦. 남기는 값은 메뉴 줄 아래 안쪽 크기인데, `inner_size`로 만들 때는 메뉴 줄이 붙기 전의 안쪽 크기로 쓰여 메뉴 줄이 붙으며 그만큼 줆. 만든 뒤 최대화가 아니면 `set_size`(논리)로 한 번 더 맞춤. tao의 `set_inner_size`는 `GetMenu`로 메뉴 줄을 셈(`util::adjust_window_rect_with_styles`). 남기는 값과 macOS 동작은 그대로임. `outer_size`로 바꾸지 않은 까닭은 macOS가 남긴 값과 뜻이 달라지기 때문임
- 확인하지 못한 것: 위 수정으로 높이가 그대로인지(Windows), 배율이 다른 두 모니터에서 같은 자리에 열리는지

### 탭에서 고친 결함과 까닭

- 번호는 옛 앱 검토의 지적 번호
- 1번(뒤쪽 탭 ✕의 숨은 저장 물음): 닫기 전에 그 탭을 보임
- 2번(읽는 중·암호·열 수 없음 탭의 ✕): `viewerClose()`가 돌려준 값으로 지움. 뷰어가 아직 안 떴으면 바로 지움
- 3번(열지 못한 탭이 경로를 붙듦): 「열 수 없음」 탭은 같은 문서를 다시 열 때 다시 읽음. 시작한 뒤 빈 화면으로 끝난 탭은 경로를 비움
- 4번(macOS 인쇄 포커스): 창 화면과 뷰어 양쪽의 blur·focus를 들음. 모든 쪽을 미리 푸는 `decode()`를 빼고 아직 안 불러온 그림만 기다림
- 5번(Windows 끌어 놓기 중복·다른 이름으로 저장 겹침): 주인 결정대로 이름·크기·지문이 같으면 그 탭을 보임. 다른 탭의 파일로 다른 이름 저장은 막고 알림. 밖에서 바뀐 파일은 저장할 때 알아채 물음(「있는 명령」의 `was`)
- 6번(탭 줄에 떨어뜨린 파일): 창 화면이 `dragover`·`drop`을 막고, Windows는 그 파일을 탭 차례로 엶. 미확인, Windows에서 주인이 볼 것
- 7번(창 만들기 스레드 여럿): `open_all`이 줄에 다 넣은 뒤 `show`를 한 번 부르고, `show`는 만드는 중이면 더 만들지 않음
- 8번(마지막 탭 지우기): 탭이 목록에 없으면 그냥 돌아오고, 하나뿐이면 지우지 않고 첫 화면 상태로 둠
- 9번(Windows에서 창 화면에 포커스가 남음): 탭 줄을 누른 뒤, 탭을 지운 뒤, 설정을 닫은 뒤, 창 화면에 키가 왔을 때 보이는 뷰어로 포커스를 돌림. 창 화면이 받은 Ctrl+O·W·,는 직접 처리함. 미확인, Windows에서 주인이 볼 것
- 10번(빠진 시험 단계): 자동 실행에 `fonts`(뷰어 프레임에서 로컬 글꼴)와 `text-undo`(뷰어 안 입력 칸과 메뉴 실행 취소)를 되살림
- 기존 문제 1(Dock 종료·로그아웃이 묻지 않음): 위 「Dock 종료와 로그아웃」
- 기존 문제 2(창이 없을 때 메뉴): 「열기」는 파일 고르기 창을 띄우고 고른 문서로 창을 만듦(창 만들기는 따로 만든 스레드). 최근 문서·주소·종료도 들음. macOS는 마지막 창을 닫으면 Tauri 기본 동작으로 앱이 끝나므로, 창이 없는 때는 끝나는 동안과 창을 다시 만드는 동안뿐임
- 전체 화면 잘림: 후보 1~3의 대책을 모두 넣음. 창 화면은 `html{overflow:hidden}`, 크기가 바뀌면 `scrollTo(0,0)`, 탭 단추를 보일 때 `scrollIntoView` 대신 탭 줄의 `scrollLeft`만 바꿈. 자동 실행의 `full` 단계가 셸 `scrollY`, 프레임 `innerHeight`, 뷰어 `.main`의 `scrollTop`을 기록함. 잘림이 사라졌는지는 Windows에서 확인해야 함

### Windows에서 고친 결함과 까닭

- 옛 앱을 Windows 11 ARM64 가상 기기(배율 200%)에서 써 보고 찾은 네 가지
- 1번(창 높이 줄어듦): 위 「창 자리」
- 2번(전체 화면에 들면 1/3쪽 맨 위가 2/3쪽으로 넘어감): 원본 `pages.ts`의 크기 맞춤 결함. `ResizeObserver`가 불릴 때 스크롤 상자는 이미 새 높이인데 쪽 자리(`tops`)는 옛 확대의 값임. 다시 맞출 때 화면 가운데 지점을 이 둘로 재니, 높이가 크게 늘면 가운데가 다음 쪽에 떨어지고 그 쪽으로 감. 크기 변화로 다시 맞출 때는 화면 맨 위 지점을 지키게 바꿈(`spotAt`, `setFit`·`applyZoom`의 `at`. 쪽 맞춤이 고르는 줄도 맨 위 쪽으로 정함). 맨 위 지점은 스크롤 상자 높이를 쓰지 않으므로 옛 값과 새 값이 섞이지 않음. 사용자가 바꾸는 확대는 원본처럼 가운데를 지킴. `UPSTREAM.json` patches에 적음
- 2번과 무관한 지난번 대책: 셋 다 무관함. `html{overflow:hidden}`, 크기가 바뀔 때 `scrollTo(0,0)`, 탭 줄 `scrollLeft`는 창 화면 페이지의 스크롤을 다루고, 쪽이 넘어가는 일은 뷰어 iframe 안 `.main` 스크롤 상자에서 생김. 셋은 툴바 잘림 대책으로 남김
- 3번(열지 않은 문서가 최근 문서에 들어감): Rust `queue`가 창 화면이 열 곳을 정하기 전에 최근 문서에 넣었음(`Store::remember`). 열 문서 줄에는 경로만 두고, 창 화면이 탭에 뷰어를 불러올 때(`load`) 새 명령 `remember_opening`으로 넣고 받은 id로 뷰어를 엶. 아직 보지 않은 탭의 문서, 탭 꺼짐 「취소」한 문서와 묶음의 나머지는 `load`에 오지 않으므로 들어가지 않음. 허락은 `queue`의 `Picked::allow` 뒤 `Picked::check`로 봄
- 4번(탭을 다시 볼 때 쪽이 바뀜): 원인을 코드로 확정하지 못해 고치지 않음
  - 본 것: 3-2에서 a.pdf가 2번 결함으로 2/3쪽으로 넘어감. 뷰어는 자리가 바뀌고 0.5초 뒤와 숨을 때 읽던 자리를 최근 문서에 남김(원본 `keepPlace`). 그래서 4-1에서 a.pdf를 열 때 원본 `goToPlace`가 2/3쪽 자리를 되살렸을 수 있음
  - 본 것: 둘째 탭이 생기면 탭 줄(34px)이 나타나 a.pdf 뷰어 높이가 줆. 폭 맞춤에서는 확대가 그대로라 `applyZoom`이 같은 `scrollTop`을 둠. 숨은 탭은 `visibility:hidden`이라 크기가 바뀌지 않음. 코드로는 이 길로 쪽이 바뀌지 않음
  - b.pdf가 2/2쪽 아래로 열린 것은 최근 문서의 읽던 자리를 되살린 원본 동작임(코드 확인, 실제 `recent.json` 값은 미확인)
  - 필요한 확인: 4-1 전 `recent.json`의 a.pdf `place`, 4-1 직후 쪽 표시. 2번 수정 뒤에는 전체 화면으로 자리가 넘어가지 않으므로 같은 차례로 다시 봄
- 고치지 않음: 창 폭 1000(물리)에서 탭 5개 중 4개만 보임, 「탭 설정은 다음에 여는 문서부터…」 줄이 탭 꺼짐에서도 늘 보임, 같은 파일이 로컬 경로와 `\\localhost` UNC 경로로 최근 문서에 두 줄로 남음

## 포터블판과 자동 업데이트

### 포터블판(Windows)

- 판정: `store::portable()`이 exe 옆 `data` 폴더가 있으면 그 경로를 돌려줌. Windows만(`cfg!(windows)`), macOS와 설치판은 늘 없음
- 자료: 앱 저장소(`data/store`, 설정·최근 문서·북마크·임시 보관 `kept/`)는 `store::init`, WebView2 자료(`data/webview`)는 `new_window`의 `data_directory`. 그 밖에 앱이 쓰는 자료 폴더는 없음(`app_data_dir`를 부르는 곳이 `store::init` 한 곳)
- 쓸 수 없는 곳: `setup`이 창을 만들기 전에 `data`에 빈 파일을 써 보고(`store::unwritable`) 실패하면 알림 창 뒤 끝냄. 창을 먼저 만들면 WebView2가 자료 폴더를 못 만들어 창 만들기가 실패하기 때문임(추정)
- 묶음: `desktop.yml`의 Windows 작업이 `hossam-lecture-studio.exe`, `src-tauri/windows/portable/data`(안내 `README.txt`), `LICENSE.txt`, `mupdf-LICENSE.txt`, `voice-LICENSE.txt`를 7-Zip으로 묶음. 릴리스 작업은 내려받은 파일을 묶음 폴더에서 꺼내 한곳에 둠
- 한 번만 실행: `tauri-plugin-single-instance`는 앱 식별자로 하나만 띄우므로 설치판과 포터블판도 하나로 침. 나중에 켠 쪽은 인자를 먼저 켠 쪽에 넘기고 끝남. 자료는 먼저 켠 쪽 폴더에 쌓임

### 자동 업데이트

- `src-tauri/src/update.rs`, 의존성 `tauri-plugin-updater` 2.14.1. 공개 키와 받을 주소(사전 릴리스 `desktop-updater`의 `latest.json`)는 `tauri.conf.json`의 `plugins.updater`
- 시작할 때(개발 빌드·시험 드라이버 빌드 제외)와 메뉴 「도움말 > 업데이트 확인…」에서 `check`. 새 판이면 물음 창, 「받기」면 받아서 서명을 확인한 뒤(`Update::download`) 메모리에 두고 앱이 끝나기를 기다림
- 단계(`Stage`): idle, looking, offering, getting, ready. 바뀔 때마다 `update-state` 이벤트로 창 화면에 알리고, 판(`src/shell/update.ts`)은 getting과 ready만 보임. 확인은 idle에서만 시작하고, 사용자가 고른 확인이 getting·ready에 오면 판을 다시 보임
- 설치 실패: 까닭을 앱 자료 폴더의 `update-failed.json`에 남기고 전에 쓰던 판을 다시 켬. 다음 시작이 읽고 지우며, 그 시작에서는 새 판을 확인하지 않음(같은 실패가 되풀이되지 않게 함)
  - Windows 설치판: 설치 파일이 뜨면 앱이 끝나야 exe를 바꿀 수 있어, 그 뒤의 실패는 앱이 알 수 없고 다시 켜지도 못함. 그래서 띄우기 전에 까닭을 남기고, 다음 시작의 판이 새 판이면 버림
- 넣는 때: 마지막 창이 닫히고 정리를 마친 뒤 따로 만든 스레드에서 `put_in`. 다시 시작은 `RunEvent::Exit`의 `start_again`이 하며, 넣는 중이면 끝날 때까지 기다림. macOS는 넣는 동안의 Dock 종료와 로그아웃을 미룸(관리자 권한을 묻는 설치가 주 스레드를 쓰므로 서로 기다리지 않게 함)
- 로그아웃·시스템 종료 중에는 넣지도 다시 시작하지도 않음(`ending::session`). 도중에 잘릴 수 있기 때문임. 받아 둔 판은 버리고 다음 시작에서 다시 물음
- 넣기(`put_in`): 설치판은 `Update::install`(Windows는 NSIS 설치 파일이 앱을 끝내고 다시 띄움, macOS는 번들을 바꾼 뒤 `process::restart`). 포터블판은 대상 `windows-x86_64-portable`의 exe를 받아, 실행 중인 exe를 `.old`로 비키고 새 exe를 쓴 뒤 다시 띄움. AI에 연결된 다리(`--mcp-stdio`)는 앱이 꺼져도 같은 exe로 돌아 그 `.old`를 지울 수 없으므로, 그때는 `.old1`부터 빈 이름으로 비킴(`aside`). 비켜 둔 것은 모두 다음 시작에서 지움(`tidy`)
- 사전 릴리스의 업데이트 파일은 바로 앞 판의 것까지 남김. 옛 `latest.json`을 읽은 앱이 릴리스 직후에도 받을 수 있게 함(`desktop.yml` 「Attach to the releases」)
- 서명: 비밀값이 있으면 작업 흐름이 `--config '{"bundle":{"createUpdaterArtifacts":true}}'`로 업데이트 파일과 `.sig`를 만들고, 포터블 exe는 `tauri signer sign`으로 서명함. 비밀 키는 저장소 비밀값으로만 넘김. 로컬 빌드는 업데이트 파일을 만들지 않으므로 키가 필요 없음
- 비밀값이 없는 곳(갈래 저장소의 Actions 등)에서는 업데이트 파일 없이 빌드함(「워크플로」)
- 릴리스 작업이 `latest.json`을 씀: `darwin-aarch64`(`.app.tar.gz`), `windows-x86_64`(`-setup.exe`), `windows-x86_64-portable`(`-portable.exe`), 각 `.sig` 본문. 파일 이름의 빈칸은 GitHub처럼 점으로 바꿔 올림
- 확인하지 못한 것: 실제 업데이트 전체(릴리스 두 번 필요), Windows에서 실행 중 exe 이름 바꾸기, NSIS 업데이트 뒤 다시 띄우기, 저장 물음 「취소」 뒤 다음 끝내기에서 넣기

## 위험과 확인되지 않은 전제

### 검증으로 확인된 것

- 이 Mac의 WKWebView에 `getCoalescedEvents`, `OffscreenCanvas`, `createImageBitmap`, 모듈 워커, WASM(`'wasm-unsafe-eval'`)이 있음
- 100MB대(126MB 200쪽) PDF의 열기·판서·저장·다시 열기가 됨. 첫 쪽 281ms, 저장 239ms
- File System Access API를 대화상자와 `read_file`·`write_file`로 대신해 원본 열기·저장 코드가 고치지 않고 돎
- 빈 창 하나의 메모리는 약 170MB(4개 프로세스 합), `.app`은 7.70MiB

### 새로 드러난 위험

- 400MB대 저장 실패: 기술 검증에서 410MB 450쪽 PDF는 저장이 2회 모두 실패함. 저장 대책 뒤 이 Mac에서 저장·다시 열기가 됨(「PDF 저장과 큰 파일」). 다른 이름으로 저장 뒤의 전체 저장은 여전히 파일 전체를 다루고, 임시 보관은 360MB까지만 함
- 메모리가 줄지 않음: 기술 검증에서 문서를 닫아도 그대로였음. 대책 뒤 126MB는 닫으면 줄었고, 410MB는 일부만 줄었음(「PDF 저장과 큰 파일」)
- 저장하면 메모리가 두 배쯤 됨: 126MB 문서가 689MB에서 저장 뒤 1,297MB, 410MB 문서는 1,623MB에서 저장 시도 뒤 3.3GB

### 여전히 확인하지 못한 것

- 실제 펜 입력: Wacom·Sidecar·Apple Pencil이 WKWebView에서 `pointerType: "pen"`으로 오는지, Windows 서피스 펜이 크롬과 같은지. 필압을 쓰지 않으므로 마우스와 같은 길로는 동작할 것으로 추정함
- WebView2의 메모리: Chromium이라 메모리 이점이 macOS보다 작을 수 있음(https://github.com/tauri-apps/tauri/issues/5889)
- 웹뷰의 인쇄, 클립보드 그림 쓰기, `requestFullscreen`, IndexedDB 위치와 지속성
- 실제 교안 PDF의 속도·메모리. 합성 PDF는 구성이 달라 값이 다를 수 있음
- 저장 대책과 메모리 대책이 Windows와 실제 교안 PDF에서도 풀리는지

### Slidev

- 한 파일 Slidev HTML이 전용 스킴 창에서 발표자 모드까지 도는지: 확인 필요
- 앱이 넣은 판서 스크립트가 Slidev의 키·포인터 처리와 부딪히지 않는지: 확인 필요
- Slidev 의존 전체 설치 크기와 시간: 확인 필요
- macOS GUI 앱에서 로그인 셸로 PATH를 얻는 방식이 nvm·fnm 등 모든 설치에서 통하는지: 확인 필요
- Slidev가 판을 올리며 `bin/slidev.mjs`·`dist/index.mjs` 구조를 바꾸면 찾기 규칙이 깨짐. Open with Slidev와 같은 위험임

### 배포

- 서명·공증이 없어 macOS Gatekeeper와 Windows SmartScreen 경고가 남음. 앱이 받은 Node 실행 파일에 격리 속성이 붙는지 확인 필요
- 업데이터 개인 키를 잃으면 업데이트가 끊김
- 제거할 때 앱 자료를 지울지는 정하지 않음. 옛 앱의 제거 프로그램은 앱 자료 폴더 두 곳(`%APPDATA%`·`%LOCALAPPDATA%`), 설치 경로를 적은 레지스트리 키, 빈 `HKCU\Software\Classes\.pdf`·`OpenWithProgids` 키를 남겼음
- 태그 실행(`release` 작업)은 새 저장소에서 아직 돌려 보지 못함. 첫 태그 때 서명 비밀값 확인, 판 일치 확인, 두 릴리스 만들기를 처음 확인하게 됨
- 묶음 식별자를 첫 릴리스 뒤에 바꾸면 앱 데이터 폴더와 업데이트가 이어지지 않음(추정).

### 원본 따라가기

- 원본 PDF 확장이 계속 바뀌는 중이라 `upstream/` 패치가 충돌할 수 있음. 어댑터 층으로 원본 고침을 줄이는 것이 대책임
- md 확장의 화면 코드는 묶지 않은 JavaScript(`extension/viewer.js` 등)라 형식 검사를 받지 못함(확인, 파일 확장자). 어댑터 경계에서 실수가 숨을 수 있음

## 판서 포함 PDF 내보내기

- 무엇을: `DESIGN.md` 「판서 포함 PDF 내보내기」
- 흐름: 탭(`src/md/entry.ts`, `src/html/entry.ts`) → `src/platform/export.ts`가 저장 위치를 정하고 `export_pdf` 명령을 부름 → `src-tauri/src/export.rs`가 숨은 창(라벨 `export`)을 만들고 쪽을 받아 PDF로 찍어 씀 → 창을 없앰
- 작업 넘기기: 페이지가 열리면 Rust가 `eval`로 `window.__hvExport`(작업)를 넣음. Slidev 페이지에는 `export-slidev.js`도 넣음
- 답 받기: 페이지가 같은 출처의 `/__hv-export?d=<JSON>`으로 이동하면 `on_navigation`이 막고 읽음. Slidev 페이지(localhost)는 앱 명령을 부를 수 없어서 이 길을 씀. md 내보내기 창도 같은 길을 씀
- 답의 모양: macOS는 쪽마다 문서 좌표 사각형(`rects`), Windows는 용지 인치(`paper`)·배율(`scale`)·화면 CSS 여부(`screen`). 용지가 없으면 페이지의 `@page` 크기
- 숨은 창: `visible(false)`, 작업 표시줄 없음. 창 이벤트(창 자리 기억, 탭 비우기, 메뉴 지우기)는 이 창을 건너뜀(`lib.rs`). 권한은 기본 capability에 `export`를 더해 md 설정·파일 명령을 부름. Slidev 주소는 원격이라 권한이 없음
- 숨은 웹뷰는 프레임을 그리지 않을 수 있어 `requestAnimationFrame` 대신 타이머로 기다림
- md 쪽 계산: `src/export/layout.ts`(`sheet` 용지를 단 폭에 맞춤, `push` 블록을 다음 쪽으로 보낼 거리, `pages`, `svgOf`, `SlideLines` 쪽마다 판서 모으기). 단위 시험 `test/export-layout.test.ts`
- 쪽 나누기: `src/md/export.ts`의 `lay`가 블록을 차례로 놓고, 한 쪽보다 긴 것은 `cut`이 안의 블록으로 내려가며 글만 남으면 `cutLines`가 글줄 앞에 빈칸(`.hv-gap`)을 넣음. Windows는 그 빈칸에서 새 쪽을 시작함(`break-before`). 시험 `test/md-export.test.ts`
- Windows의 `Page.printToPDF`는 `beforeprint`를 불러 원본 화면이 글자를 줄이므로 `src/md/printed.ts`가 막음. `window`의 이벤트는 등록한 차례대로 불려 `viewer.js`보다 먼저 가져와야 함
- 블록 기준 판서 자리는 화면과 내보내기가 같은 코드(`src/md/blocks.ts`)를 씀. 빈칸을 넣기 전에 블록을 찾아 둠
- Slidev 쪽 자리: 다리 스크립트(`html-bridge.js`)가 쪽이 바뀔 때와 읽기 답에 `#slide-content`의 화면 자리와 슬라이드 크기를 실어 보냄
- 새 의존성: `objc2-pdf-kit` 0.3.2(macOS, Zlib OR Apache-2.0 OR MIT). objc2-web-kit에 `WKPDFConfiguration` 기능을 켬
- Slidev 53.0.0(이 Mac의 전역 설치) 코드로 확인한 것: `/export`는 dev 서버에서 기본으로 켜짐(`browserExporter: 'dev'`), 쪽마다 `.print-slide-container`(id `NNN-CC`, 쪽 크기 px, `break-after: page`), PDF 단추는 `window.print`이고 Playwright를 쓰지 않음. `/print`는 export·build 모드에서만 있음

## 녹화

결정은 `DESIGN.md` 「녹화」

### 흐름

- 창 화면(`src/shell/record.ts`)이 범위를 묻고(그동안 `rec_meter`로 소리 크기를 듣고 `rec_meter_stop`으로 놓음), 권한을 묻고(`rec_permit`), 캡처를 시작한 뒤(`rec_start`, 아직 쓰지 않음) 3·2·1을 세고 `rec_go`로 쓰기 시작함. 일시 정지는 `rec_pause`, 끝은 `rec_stop`
- 누름의 차례는 `src/shell/record-flow.ts`에 모음(시험 `test/record.test.ts`). 파일을 닫는 동안(`ending`)과 범위를 묻는 동안의 누름은 무시함
- 스스로 끝나는 녹화는 Rust가 `rec-ending`(닫기 시작)과 `rec-ended`(결과)로 알림. 그동안의 `rec_stop`은 null을 돌려줌. 마이크가 끊기고 돌아온 것은 `rec-mic`
- 한 번에 녹화 하나(`one.rs`): 앞 녹화의 파일을 닫는 동안 새 녹화를 시작하지 않고, 앱을 끝낼 때는 닫기가 끝나기를 기다림
- 녹화와 방송 동안 화면 끄기와 잠자기를 막음(`awake.rs`의 `Lit`)
- 탭의 화면들은 `BroadcastChannel('hv-rec')`로 상태를 받아 툴바 단추(`src/platform/record-buttons.ts`)와 우클릭 판을 그림
- Rust(`src-tauri/src/record/`): `mod.rs` 명령과 디스크 감시, `quality.rs` 품질·권장값, `mixer.rs` 섞기와 RNNoise, `convert.rs` 채널·48kHz 변환, `mp4.rs` moov 앞으로 옮기기, `mac.rs`·`win.rs` 운영체제별 캡처

### macOS

- `src-tauri/swift/Recorder.swift`: ScreenCaptureKit으로 화면·운영체제 소리, AVCaptureSession으로 마이크, AVAssetWriter(VideoToolbox)로 H.264·AAC. 색인은 `mp4.rs`가 앞으로 옮김(`shouldOptimizeForNetworkUse`를 켜면 macOS 27이 파일 옆에 숨은 사본을 남김). `build.rs`가 시스템 `swiftc`로 정적 라이브러리를 만들어 묶음. 새 꾸러미는 받지 않음
- Swift는 10.15 이상으로 컴파일함(Tauri가 넘기는 기본 10.13에는 마이크 목록·화면 권한 API가 없음). 녹화 자체는 macOS 13 이상에서만 켬. 앱의 `minimumSystemVersion`은 바꾸지 않음
- 화면에 담지 않을 앱의 창(녹화 정보 창, 방송 제어 창, 방송 표시 창)은 `HiddenWindows` 한 목록에 두고 녹화와 방송이 함께 씀. 지금 화면에 없는 창도 찾아 넣음
- Swift가 타이머로 최신 화면을 프레임 번호에 맞춰 쓰고, 소리는 Rust로 넘겨 섞은 뒤 다시 받아 씀

### Windows

- `win.rs`: Windows.Graphics.Capture로 화면, WASAPI로 마이크와 loopback, Media Foundation Sink Writer(하드웨어 MFT 우선)로 H.264 High·AAC. 색인은 `mp4.rs`가 앞으로 옮김
- `clock.rs`: 프레임을 매기는 시계. 5초 넘게 묻지 않았으면 컴퓨터가 잔 것으로 보고 그 시간을 뺌. 늦어도 한 번에 1초까지만 채움
- 압축기에 밀린 자료가 256MB를 넘으면 그림을 건너뜀(`Writer::is_behind`)

### 시험 전용 기능

- `test-driver` 빌드의 `HV_TEST_RECORD`: 웹 화면 없이 Rust에서 시작·쓰기·일시 정지·다시 시작·끝을 돌림. 화면·마이크·운영체제 소리 대신 움직이는 막대 무늬와 440Hz(마이크)·880Hz(운영체제) 시험음을 넣고 권한을 묻지 않음
- 화면이 잠기면 웹 화면이 멈춰 화면 쪽 단계가 서므로 이 방식을 더함

### 합성 녹화에서 알게 된 것

- 파일 모양: H.264 High, 1072×720(창 비율), 30fps, yuv420p, AAC-LC 48kHz 2채널, ftyp→moov→mdat, 영상 7.0초(4초+3초, 일시 정지 3초는 빠짐)
- 섞기: 440Hz -9.04dB(진폭 0.5×볼륨 100%), 880Hz -15.05dB(0.5×50%)로 볼륨대로 섞임
- 실패한 까닭: 화면이 잠기면 웹 화면이 멈춤. AAC 384kbps는 AudioToolbox가 받지 않아 쓰기가 시작 직후 실패함(AVFoundation -11861 / OSStatus -12651)
- 남은 점: B 프레임이 처음과 끝에 3개 이어지는 곳이 있음(VideoToolbox가 정하고 연속 개수를 정하는 설정이 없음)

## 출처

- Tauri 2 문서(원문은 `tauri-apps/tauri-docs` v2 가지 `src/content/docs/`에서 읽음, 2026-12-19)
  - https://v2.tauri.app/start/prerequisites/
  - https://v2.tauri.app/security/capabilities/
  - https://v2.tauri.app/security/csp/
  - https://v2.tauri.app/plugin/updater/
  - https://v2.tauri.app/distribute/macos-application-bundle/
  - https://v2.tauri.app/distribute/windows-installer/
- Tauri 소스(`tauri-apps/tauri` dev 가지): `crates/tauri/src/app.rs`(URI 스킴), `crates/tauri/src/webview/webview_window.rs`(`initialization_script`, `print`), `crates/tauri-utils/src/config.rs`(`FileAssociation`)
- 판: https://crates.io, https://registry.npmjs.org, https://nodejs.org/dist/index.json, https://github.com/nodejs/Release, https://static.rust-lang.org/dist/channel-rust-stable.toml, https://api.github.com/repos/tauri-apps/tauri-action/releases/latest
- Slidev: https://sli.dev/guide/, https://sli.dev/features/drawing
- 원본: `hossam-pdf-viewer` 64ee14e, `hossam-md-viewer` 980d19e, `open-with-slidev` e14f646의 README·DESIGN·소스

## md·html 보기와 판서

### md 가져오기

- `upstream/md-viewer/`: hossam-md-viewer v0.1.12의 extension(뷰어·설정 페이지·테마·media·빌드된 vendor)과 src 3개, LICENSE(MIT). 뺀 것과 고친 곳은 `UPSTREAM.json`
- 원본 `viewer.js`에서 고친 곳: 파일 읽기(`window.hvReadFileUrl`), 텍스트 강조의 쓰기 핸들(`window.hvHandleOf`), 수식(`src/md/math.ts`를 거쳐 그리고, 제목과 목차의 글을 적은 글로 읽음)
- `src/md/chrome.ts`가 `window.chrome`을 대신함: storage.local은 앱 저장소의 `md` 목록(`store_*`), 바뀐 설정은 모든 탭에 알림, 설정 페이지는 앱의 설정 패널에 `md/options.html`로 띄움
- 파일 읽기: 문서는 `read_file`, 문서가 링크한 그림은 새 명령 `read_near`(고른 문서의 폴더와 그 아래, 그림 확장자만)
- 링크: `src/md/entry.ts`가 누름을 받아 웹 주소는 `open_web`(http·https·mailto만 기본 브라우저), 파일은 `open_linked(doc, path)`(고른 문서가 링크한, 앱이 여는 형식의 파일)로 새 탭에 엶. 새 창을 여는 링크(PDF의 웹 링크 포함)는 창의 `on_new_window`가 받아 같은 규칙으로 브라우저에 넘기고 창은 열지 않음
- 읽지 못했거나 파일이 아닌 그림에는 `data-lost`를 두어 PDF 내보내기와 강의가 기다리지 않음
- 글자: UTF-8, 아니면 CP949로 읽고 UTF-16은 첫 두 바이트로 알아봄(`viewer.js`의 `readText`). 텍스트 강조는 UTF-8 파일에만 씀
- 텍스트 강조를 쓰기 전에 바뀐 글을 다시 그려 견줌(`keepsShape`). 굵은 글씨나 링크가 깨지면 쓰지 않고 알림
- 파일 감시는 원본의 주기 확인을 그대로 씀
- 빌드: `scripts/build.mjs`가 media·CSS를 `dist/md/`에 복사하고 두 페이지의 스크립트를 앱 번들(`md.js`, `md-options.js`)로 바꿔 씀. PDF 내보내기 모듈(`encrypt.js`)은 묶지 않음

### html 격리

- 출처: Rust가 스킴 `hvdoc`을 등록함(`register_asynchronous_uri_scheme_protocol`, 답은 메인 스레드 밖에서 만듦). macOS `hvdoc://<id>/<파일>`, Windows `http://hvdoc.<id>.localhost/<파일>`. 문서마다 호스트가 달라 앱 화면(`tauri://localhost`)과도, 다른 문서와도 다른 출처임
- `html_open(path)`: 고른 파일인지 확인한 뒤 문서에 id를 주고 URL을 돌려줌. id는 이 컴퓨터에만 둔 난수(앱 설정 `htmlSecret`)와 경로로 만든 SHA-256의 앞 12바이트라 다른 문서가 맞힐 수 없고, 다시 열어도 같아 문서가 자기 출처에 남긴 값이 이어짐(macOS는 앱을 끝낼 때까지)
- 처리기: 호스트로 문서를 찾고 경로를 문서 폴더에 붙여 실제 경로로 바꾸고, 폴더 밖이거나 없는 파일은 404. HTML 응답에는 `<head>` 첫머리에 `html-bridge.js`를 넣음
- 파일의 일부를 달라는 요청(`Range`)에는 206으로 한 번에 1,000KB까지 줌. WebView2는 이것이 있어야 동영상의 자리를 옮김
- UTF-16 html은 첫 두 바이트로 알아보고 UTF-8로 바꿔 줌(다리 스크립트를 넣기 위함)
- 이름의 한글이 모아쓴 것과 자모로 나뉜 것(NFD) 가운데 어느 쪽으로 적혀도 찾음(`files::spelled`, md의 그림과 링크도 같음)
- 응답 CSP: `default-src 'self'`, 스크립트 `'self' 'unsafe-inline' 'unsafe-eval' blob: https:`, 스타일·글꼴·그림·영상 `'self'`와 `https:`(data·blob 포함), `connect-src 'self'`, `frame-src 'self'`, `form-action 'self'`, `base-uri 'self'`. `nosniff`, `no-store`
- 틀: `sandbox="allow-scripts allow-same-origin allow-forms allow-modals"`. 팝업, top 이동, 내려받기는 막음. `allow-same-origin`은 페이지가 자기 출처(hvdoc)의 자원과 저장소를 쓰게 할 뿐 앱 출처에는 닿지 않음
- 빌드한 Slidev 덱(`slidev:version` meta 태그)은 출처의 맨 위(`/`)에서 엶. 경로는 덱의 파일, 그다음 앞쪽 폴더 이름을 하나씩 뗀 파일(`--base /repo/`로 빌드한 덱), 확장자 없는 경로는 덱 자신으로 답함(`html.rs`의 `asked`. 강의 파일의 일회용 서버도 같이 씀)
- 앱 CSP에 `frame-src 'self' hvdoc: http://*.localhost`를 더함
- 한계: 한 폴더의 html은 문서가 달라도 그 폴더의 파일을 읽음(「읽는 범위」)
- 다리(`html-bridge.js`): 페이지 스크롤과 크기를 탭 화면에 `postMessage`로 알리고, Alt+1~9·⌘/Ctrl + = - 0·Windows Ctrl+O/W/,를 먼저 받아 넘기고, 페이지가 쓰지 않은 글쇠를 판서 글쇠로 넘김. 펜이 켜진 동안 탭 화면이 보낸 휠만 받아 스크롤함
- 틀(2026-12-27): 같은 문서의 틀(frameset, iframe)마다 다리가 들어가고, 탭 화면은 맨 바깥 다리의 말만 들으므로 안쪽 다리의 링크·글쇠·끌기·오른쪽 클릭을 바깥 다리가 넘김. 자리는 틀의 자리와 배율을 더함. 앱이 내주지 않는 `srcdoc` 틀에는 그것을 가진 페이지의 다리가 자기 스크립트를 넣음. AI의 글 읽기는 틀 안까지 모으고, AI의 그리기는 바깥 페이지의 글만 찾음
- 틀의 예외(2026-12-27): 주소가 빈 틀(`src=""`, `#`)과 앱이 못 보이는 파일(PDF 등)의 틀은 바깥 페이지가 다 오면 더 기다리지 않고, 날 바이트로 보인 틀은 AI가 읽지 않음. 다리끼리의 메시지(`hv`가 `true`이거나 다리의 명령 이름)는 문서 자신의 `message` 처리기에 가지 않게 멈춤. 글 편집기(`designMode`, shadow DOM의 입력 칸 포함)의 글쇠·오른쪽 클릭·링크는 앱이 받지 않음. `document.body`는 `name="body"`인 틀에 가려질 수 있어 `Document.prototype`의 것으로 읽음
- 링크(2026-12-27): `a`, `area`, SVG의 `a`(`xlink:href`)를 속성에서 읽어 `document.baseURI`로 풂. 창 이름이 없으면 `<base target>`을 따르고, `_top` 같은 예약어는 대소문자를 가리지 않음
- 옆 파일 링크(2026-12-27): 그 자리에 보이지 않는 파일(다리의 `SHOWN` 밖. `html.rs`의 `kind_of`와 같은 목록인지 Rust 시험이 봄)은 탭 화면이 `open_beside`로 넘김. Rust가 문서 출처의 주소로 폴더 안의 파일만 찾아, 앱이 여는 형식(PDF, md, ipynb)은 새 탭으로 열고 나머지는 md의 링크처럼 까닭을 알림. `download` 링크는 웹뷰에 맡김
- AI가 그릴 자리를 처음 물을 때는 화면 프레임을 기다리지 않고 바로 답함. 다른 창에 가려진 창에는 프레임이 오지 않아, 기다리면 두 번째 판서부터 「문서 페이지가 답하지 않았습니다」가 됨
- 문서 전체가 멈춰 있고 안쪽 상자가 스크롤되는 페이지는 화면 가운데의, 화면을 절반 넘게 채우는 상자를 따라감. 팝업이 뒤의 긴 문서를 멈춰 둔 동안은 뒤 문서의 자리를 그대로 둠(Android판 `html-bridge.js`와 같은 규칙)
- 두 가지 모두 페이지가 누름 없이 보낸 것은 받지 않고(`navigator.userActivation`), 1초에 하나만 엶. 웹 링크는 `open_web`으로 넘김

### 판서·지우기·확대

- `src/ink/ink.ts`: 도구 띠와 SVG 판. 획 매끄럽게·지우기는 upstream `shared/ink.ts`. 「단축키」 설정을 PDF와 같이 씀
- md·ipynb 자리: 블록(문단·제목·목록 항목·표 줄·코드·셀, `src/md/blocks.ts`) 기준. 가로는 블록 폭 비율, 세로는 블록 위에서 확대를 뺀 픽셀
- md·ipynb 자리 찾기: 안에 다른 블록이 든 요소(안쪽 목록이 있는 항목, 문단과 글이 섞인 `div` 따위)는 제 글이 있을 때만 후보이고 제 글로만 알아봄. 펜에서 위아래로 가장 가까운 것을, 같은 높이면(두 단) 가로로 가까운 것을 고름. 문서를 다시 그리면 바뀐 곳의 앞뒤 블록을 맞대어 몇째 블록이 되었는지 찾고, 글이 같은 블록이 늘거나 줄어 가릴 수 없으면 숨기고 알림. 글이 없는 블록은 그림의 주소로 앎. 접은 `<details>` 안의 판서는 알리지 않고 숨기며 펴면 다시 보임
- html 자리: 페이지의 문서 좌표(스크롤 더함, 확대를 뺌)
- 판서 지우기: md·ipynb·html은 `Ink.clear()`가 모든 획을 한 단계로 지움. PDF는 `markup.clearPage(page)`가 쪽 전체를 덮는 지우개 한 번(`op: 'erase'`, 획 전체, `drawn: true`)을 보냄. `drawn`은 글자 강조(Highlight)를 남기므로 편집할 수 있고 숨기지 않은 Ink만 지우고 실행 취소 한 번으로 돌아옴
- PDF 지우개와 글자 강조: 작업자의 `op: 'erase'`가 Highlight의 QuadPoints도 다룸(`engine.ts` `eraseMark`). 「지나간 부분」은 쪽의 글자 상자로 줄을 나눠 닿은 글자를 빼고 남은 구간을 새 quad로 씀. 글자가 없으면 2pt 조각으로 나눔. 세로쓰기와 돌린 쪽은 글자가 놓인 방향으로 가름(실제 문서로는 확인하지 않음). 자동 시험 `test/erase.test.ts`
- 메뉴: 「도구」 끝에 `clear` 항목. Rust가 셸이 보낸 탭의 `view`로 이름을 고름(PDF 「이 쪽 판서 지우기」, 나머지 「판서 모두 지우기」). 「보기」에 `zoom-reset` 「원래 크기」(⌘/Ctrl+0)를 더함
- Alt+숫자: 셸이 모든 탭 틀의 window에 capture 단계 keydown을 걸어 문서보다 먼저 받음. html 문서 틀 안은 다리가 넘긴 글쇠를 `hvShell.tabKey`로 받음
- 확대·축소(`src/ink/zoom.ts`): PDF의 단계(`geometry.ts` STEPS)와 글쇠·Ctrl+휠을 같이 씀. md·ipynb는 `#v-doc`에 CSS `zoom`, html은 틀을 1/배율 크기로 두고 `transform: scale(배율)`. 메뉴 항목과 글쇠가 둘 다 오면 1초 안의 두 번째는 버림(PDF의 `platform/menu.ts`와 같은 방식)

### 앱 종료 원인

- 실행 없이 macOS 충돌 보고서(같은 빌드, UUID 같음)와 바이너리 디스어셈블, 의존 크레이트 소스를 읽어 찾음
- 꺼진 스레드는 tokio 작업 스레드이고 앱 코드 프레임만 남음. 차례: Tauri의 `tauri://` 화면 파일 처리기(`protocol/tauri.rs`, 응답을 `async_runtime::spawn`에서 보냄) → wry의 응답기(`wkwebview/class/url_scheme_handler.rs`) → `objc2::exception::catch` → `objc_msgSend`(WKURLSchemeTask의 `didReceive…`·`didFinish`) → 풀 수 없는 함수의 중단
- wry는 웹뷰가 이미 멈춘 요청에 늦게 응답할 때 나는 Objective-C 예외를 `objc2::exception::catch`로 잡게 짜여 있음. objc2 0.6.5 문서는 「Rust 코드를 `panic=abort`로 빌드하면 이 예외를 잡을 수 없음」이라고 적음
- 앱의 릴리스 설정이 처음부터 `panic = "abort"`였음. 그래서 탭을 열며 화면 파일 요청이 취소되는 때와 응답이 겹치면 앱이 끝남. 때가 맞아야 나서 늘 나지는 않음
- 고침: `src-tauri/Cargo.toml` 릴리스 설정에서 `panic = "abort"`를 뺌. 앱 크기는 9.85 MiB에서 11.50 MiB로 늘어남(test-driver 빌드 기준)

### 확인하지 못한 것

- `windowsKey` 형식 고침은 타입 검사만 통과함. 이 함수가 일하는 Windows에서는 확인하지 않음
- html 문서 틀 안에 초점이 있을 때의 글쇠 넘김: 합성 글쇠는 다른 출처의 틀 안으로 보낼 수 없어 자동 시험이 하지 못함
- 실제 마우스·펜, 트랙패드 오므리기, 화면 모양(눈으로 보는 확인)
- Windows 전부(WebView2의 `http://hvdoc.<id>.localhost`, 파일 연결, 끌어 놓기). Windows에서 경로 없이 md·html을 끌어 놓으면 PDF 뷰어로 가서 열리지 않을 수 있음
- https CDN을 쓰는 html(시험 html은 바깥 자원 없이 만듦)

## 툴바·Slidev·AI 연결

### 화면 모양

- `src/platform/look.ts`의 `follow`가 PDF 뷰어(`src/pdf/entry.ts`)와 문서 화면의 바(`src/ink/toolbar.ts`)에서 같은 툴바 마크업을 받아, 단추를 새로 만들지 않고 자리만 옮김. 단추의 id·`data-tool`·이벤트는 그대로임
- 고른 모양은 뿌리(PDF는 `body`, 바는 `.hpv`)의 `data-look`에 두고 `look.css`가 그림. 원본 `app.css`는 고치지 않고 빌드(`scripts/build.mjs`)가 뒤에 이어 붙임. 문서 화면 쪽 규칙(`look-page.css`)은 `bar.css`의 `@scope` 밖에 붙임
- 원본 모양을 쓰는 발표 모드는 `:not([data-present])`로 빠짐
- 탭 목록과 모양·접힘의 주인은 창 화면임. 바뀌면 창 화면이 각 뷰어의 `window.hvLook()`을 부르고, 뷰어가 `hvShell`에서 읽어 다시 그림. 탭 줄이 뷰어 안에 있어야 한 줄 정리의 한 줄과 무대·필통의 자리를 만들 수 있음
- 메모·펜이 아닐 때 누른 도구는 원본 처리보다 먼저 듣고(capture) 모드를 켠 뒤 넘김

### 툴바 짜임

- `src/ink/toolbar.ts`가 PDF 뷰어 `viewer.html`(빌드 때 글로 가져옴)에서 `header.tb`, `#strip`, `#pen-pop`, 메뉴, 아이콘을 떼어 문서 화면 맨 위에 둠
- 스타일은 빌드가 만드는 `dist/bar.css`. PDF `app.css`를 `@scope (.hv-bar)`로 감싸 문서 화면 CSS와 서로 닿지 않게 함
- 범위 규칙은 범위 뿌리 안쪽 요소만 맞음. 처음에는 색 변수를 정하는 `.hpv`를 뿌리 자신에 두어 변수가 바에 닿지 않았고, 눌린 단추가 다크 모드 값(`#5a5a5f`)만 남아 거의 검게 보임(주인 지적). `.hpv`를 뿌리 안쪽 요소로 옮기고, `app.css`의 `body` 규칙을 `.hpv`로 바꿔 한 곳에서 고침
- 문서 화면 아래 위치는 바 높이 `--hv-bar-h`. md는 원본 툴바를 숨기고 `--v-top`을 그 값으로 둠

### Slidev 쪽 바뀜

- 다리 스크립트(`html-bridge.js`)가 `history.pushState`·`replaceState`를 감싸고 `popstate`·`hashchange`·`load`를 들어 주소의 쪽 번호를 읽음
- 쪽 넘기기는 개발 서버에서 `window.__slidev__.nav`(Slidev가 개발 모드에서만 둠)를 부르고, 빌드한 HTML에서는 Slidev의 「Go to next slide」·「Go to previous slide」 단추를 누름. 둘 다 없으면 화살표 글쇠를 누르고 뗌. 넘긴 뒤 300ms에 쪽 번호를 다시 읽고 어떤 길로 넘겼는지(`went`)를 탭 화면에 알림
- 탭 화면은 넘김 요청을 자기 작업(`setTimeout`)에서 보냄. 창 화면(메뉴바·시험)이 부른 그대로 보내면 `postMessage`의 보낸 쪽이 창 화면이 되어, 탭 화면이 보낸 것만 받는 다리 스크립트가 버림. 앞선 두 실행에서 쪽이 넘어가지 않던 까닭으로 보고 고친 뒤 통과함(추정, 다른 쪽에서 온 요청은 `went: refused`로 알리게 둠)

### AI 연결(MCP)

- Rust `src-tauri/src/mcp.rs`: `std::net::TcpListener`로 `127.0.0.1`에만 엶. 요청마다 스레드 하나, 한 요청 1MiB까지. 검사 차례는 `Origin` 있음 → 403, 키 틀림 → 401, `/mcp` 아님 → 404, POST 아님 → 405
- JSON-RPC는 손으로 처리함(`initialize`·`ping`·`tools/list`·`tools/call`, 알림에는 202). 판 `2025-06-18`·`2025-03-26`·`2024-11-05` 중 클라이언트가 고른 것
- 도구는 창 화면에 `mcp-ask` 이벤트로 묻고 `mcp_answer` 명령으로 답을 받음(15초). 창 화면 `src/shell/mcp.ts`가 탭마다 뷰어의 `window.hvRead`(`src/shell/api.ts`의 `Read`)를 부름
  - PDF: upstream `viewer/main.ts`의 `hvRead`가 보이는 쪽을 고르고, 워커 요청 `pageText`(찾기의 쪽 글 캐시를 함께 씀)로 쪽 글을 받음
  - md·ipynb: `md/entry.ts`가 화면 블록 글을 줌. 원문은 Rust가 그 탭의 파일을 읽음
  - html·Slidev: `html/entry.ts`가 격리 틀에 `{hv:'read'}`를 보내고 다리 스크립트(`html-bridge.js`)가 화면 줄·선택·본문 글을 postMessage로 돌려줌. 격리는 그대로임
- 화면 그림 `src-tauri/src/snapshot.rs`: macOS는 `WKWebView takeSnapshotWithConfiguration`(보이는 탭 틀의 영역, CSS 픽셀 폭), Windows는 `ICoreWebView2::CapturePreview`(PNG, 웹뷰 전체)
- stdio 다리 `mcp::bridge`: `lib.rs run()` 맨 앞에서 `--mcp-stdio`를 보고 갈라짐(한 번만 실행 플러그인보다 먼저). 표준 입력 줄마다 `tools/call`만 앱 서버에 넘기고 나머지는 스스로 답함. 서버가 없으면 도구 결과에 「켜져 있지 않습니다」 오류. 서버가 거절한 답(401 등)은 요청 번호가 없어 AI가 끝없이 기다리므로, 원래 번호로 까닭을 답함(`carried`)
- 시작하지 못한 까닭은 `Mcp`의 `error`에 두고 `mcp_state`로 설정 화면에 보임
- AI에게 주는 경로에서는 Windows의 `\\?\`를 뗌(`src/md/paths.ts` `plainPath`)
- 설정: `store/app.json`의 `mcp`(켜짐), `mcpKey`(접속 키, `getrandom`), `mcpPort`(없으면 47615). 저장소에는 키가 없음
- 더한 크레이트(모두 이미 의존 트리에 있던 판을 직접 씀)
  - `getrandom 0.3.4`: 접속 키
  - macOS: `block2 0.6.2`, `objc2-foundation`·`objc2-core-foundation`·`objc2-app-kit`·`objc2-web-kit 0.3.2`(필요한 기능만): 웹뷰 그림
  - Windows: `webview2-com 0.39.1`, `windows-core`·`windows 0.62.2`: 끌어 놓은 파일 경로(`drop_win.rs`)와 웹뷰 그림
- 평가: `test/mcp-eval.xml`(mcp-builder 4단계 형식, 질문·답 10개). 시험 문서를 연 상태를 전제로 함. API 키가 드는 평가 실행은 하지 않음
- 쪽 넘기기 `viewer_go`: 창 화면 `src/shell/mcp.ts` `turn`이 보이는 탭의 `window.hvMenu`로 `next`·`prev`나 `page:N`을 부르고, 쪽이 바뀌기를 50ms마다 2초까지 봄. `page`는 PDF(upstream `viewerMenu.page`)와 Slidev md(`html/entry.ts` → 다리 `{hv:'go', to}` → `__slidev__.nav.go`)만 있음
- 그림 속 글자 `src-tauri/src/ocr.rs`: 뷰어의 `hvRead.pictures`(PDF는 워커 요청 `pageImages`, mupdf `toStructuredText('preserve-images')`의 그림 블록)가 준 그림 자리를 창 좌표로 바꿔 `viewer_now`의 답에 실어 오면 Rust가 읽음
  - macOS: 그림마다 `snapshot::png`를 배율 2로 찍고 `swift/Ocr.swift`의 `hv_ocr`(Vision)에 PNG를 넘김. 녹화의 `Recorder.swift`와 한 정적 라이브러리로 묶고(`build.rs`) `json`·`hv_rec_free`를 함께 씀. 프레임워크 `Vision`·`ImageIO`를 더 링크함
  - Windows: 웹뷰 전체 PNG를 `SHCreateMemStream` → `CreateRandomAccessStreamOverStream` → `BitmapDecoder`로 풀고, 그림마다 `BitmapTransform`의 `Bounds`로 잘라 `OcrEngine.RecognizeAsync`. `windows` 크레이트 기능 `Globalization`·`Graphics_Imaging`·`Media_Ocr`·`Storage_Streams`를 더함(새 크레이트 없음)
  - 글자 조각(Vision은 줄 조각, Windows는 낱말)을 `lay_out`이 줄로 묶고 들여쓰기·간격을 공백으로 되살림

### 강의 파일

- 파일 찾기와 읽기(`src-tauri/src/lesson/mod.rs`): 적힌 이름의 한글이 어느 꼴이든 찾고(`file_beside`, `files::spelled`), 찾은 뒤에 강의 폴더 밖을 가리키는 링크를 막음. json은 맨 앞의 BOM을 빼고 읽음(`json_of`)
- 시각 계산은 `src/lesson/lesson.ts` 한 곳. 재생(`player.ts`)과 영상(`src/shell/lesson.ts`)이 같은 `Picture.draw(t)`로 그림
- 그리는 방법: PDF 쪽(mupdf 작업자의 `ImageBitmap`)과 판서를 캔버스에 바로 그리고 RGBA로 Rust에 넘김. 창 없는 WKWebView에서 잰 값은 그리기와 꺼내기 3.6ms, 넘기기 2.3ms, 웹뷰 스냅샷은 12ms 이상(1920×1080 한 장)
- 초안(`draft.json`)
  - `src/draft/draft.ts`의 `readDraft`가 초안을 「음성 길이를 글자로 어림한 `lesson.json`」으로 바꿔 `lesson.ts`의 `read`에 넘김. 검사, 시각 계산, 판서 찾기는 강의 파일의 것을 그대로 씀
  - `src/draft/load.ts`의 `OpenedDraft`는 `load.ts`의 `Opened`를 이어받아 읽는 파일과 읽는 방법만 바꿈
  - 대본 확인 화면은 `draft.html`과 `src/draft/entry.ts`, 문장 판은 `src/draft/review.ts`. 되돌리기·저장·입력 칸은 `src/lesson/edits.ts`(`Edits`), 펜·확대·툴바는 `src/lesson/board.ts`(`Board`), 모양은 `lesson.css`로 강의 재생 탭과 함께 씀
  - 편집 판을 다시 그릴 때 입력 중인 칸은 페이지에서 떼지 않고 둘레만 바꿈(`edits.ts`의 `putAround`). 잠깐이라도 떼면 조합 중인 한글과 커서 자리를 잃음
  - 누르는 동안 새로 만들어진 단추에는 브라우저가 `click`을 주지 않음. 입력 칸을 떠나게 한 바로 그 누름이 판을 다시 그리므로, 두 화면의 `src/lesson/presses.ts`(`keepPresses`)가 같은 `data-key`와 차례의 새 단추를 대신 누름. 그 수가 달라졌으면 다른 것일 수 있어 누르지 않고, 장면이 바뀌거나 초안을 다시 읽으면 누르던 것을 잊음(`forgetPress`). 글이나 시각이 이름에 든 단추에는 바뀌지 않는 `data-key`를 따로 줌
  - 판서를 고르면 다 그려진 때로 가되 그 장면을 넘지 않음(`src/lesson/editor.ts`의 `pick`). 장면의 끝은 다음 장면의 시작과 같은 때임
  - 화면은 2초마다 `draft.json`의 내용과 문서 파일의 크기·고친 때(`draft_glance`)를 보고, 두 번 이어 같은 상태일 때만 다시 읽음. 쓰는 중인 파일을 읽지 않기 위함. 다 읽은 뒤 바꾸기 직전에도 그동안 고친 것이나 연 음성 화면이 있는지 보고, 있으면 읽은 것을 버림(`entry.ts` `readFiles`). Slidev 문서는 읽는 데 몇 초가 걸림
  - 승인은 `src-tauri/src/lesson/approve.rs`가 앱 자료 폴더의 `approvals/<초안 경로의 SHA-256>.json`에 적음. 승인한 `draft.json`의 글, 문서 파일들의 SHA-256, 승인한 때가 듦. `draft_approve`는 화면이 보인 내용과 디스크의 내용이 다르면 적지 않음
  - 무엇이 바뀌었는지는 `src/draft/approval.ts`의 `changesSince`가 아는 필드만 견주어 계산함. 필드의 차례, 부탁, 모르는 필드로는 승인이 풀리지 않음. 오류가 있는 초안은 견준 결과와 관계없이 승인된 것으로 보지 않음(`OpenedDraft.approved`). 음성 만들기를 시작할 때 화면이 이것을 다시 봄
  - 초안의 글은 `textContent`와 입력 칸의 값으로만 넣고 html로 해석하지 않음
  - 「강의 만들기」의 창은 `src/shell/begin.ts`, 폴더와 빈 초안은 `src-tauri/src/lesson/begin.rs`. 폴더 만들기와 문서 복사는 수업 저장의 `class.rs` `make_folder`를 함께 씀
  - 문장마다 음성을 주는 화면의 공통 부분은 `src/draft/voicing.ts`(문장, 듣기, 목록, 강의 만들기), 읽어 녹음하는 것은 `reader.ts`, 컴퓨터가 만드는 것은 `speaker.ts`, 길 고르기는 `pick.ts`
    - 문장의 파일은 `<말의 해시>-<차례>.<종류>.wav`. 종류는 `mic`, `preset`, `own-<참고 음성의 해시>`. 녹음이 있으면 녹음을, 없으면 고른 목소리를, 고른 것이 없으면 마지막에 만든 것을 씀
    - 만들기의 순서는 화면이 정하고 Rust는 한 문장씩 만듦(`voice_say`, `src-tauri/src/lesson/speak.rs`). 세 번까지 만들고 받아쓴 글과 견주는 것도 여기서 함
  - 대본 녹음은 `src/draft/reader.ts`(화면)와 `src-tauri/src/lesson/voice.rs`(문장의 파일, 다듬기, 묶기). 소리는 수업 저장과 같은 `record/tape.rs`의 `Tape`로 받음
    - 묶는 쪽은 문장의 파일과 쓸 구간만 받고, 어디서 온 음성인지 모름. 파일 이름의 종류가 같은 것끼리 소리 크기를 먼저 맞출 뿐임. 시각은 `src/draft/voice.ts`의 `lectureOf`가 `readDraft`에 실제 길이를 넘겨 계산함
    - 장면의 음성은 `audio/.parts/making/`에 모두 만든 뒤 옮기고 `lesson.json`을 씀. 장면마다 만든 때의 초안, 강의의 장면, 문장의 음성은 `audio/.parts/made.json`에 남김
    - `made.json`은 음성과 함께 옮기고 `lesson.json`은 맨 마지막에 씀. 하나라도 실패하면 음성과 `made.json`을 모두 전의 것으로 되돌림. 강의와 기록이 어긋나면 다음에 만들 때 판서 시각을 두 번 옮기기 때문임. 옮기기 전에 전의 파일을 `.before`로, 옮길 것과 새 `lesson.json`의 SHA-256을 `making/puts.json`으로 남김. 실패했을 때와, 앱이 도중에 끝난 뒤 이 폴더의 음성을 읽거나 만들 때 `settle`이 이것을 보고 다 된 것이면 비우고 아니면 되돌림. 되돌리지 못하면 그대로 두고 다음에 다시 함
    - 한 초안의 강의는 한 번에 하나만 만듦(`One`). `making/`에서는 앱이 붙인 이름의 파일만 지움
    - `audio`, `.parts`, `making`, `takes`가 링크이면 음성을 읽지도 쓰지도 않음(`parts`). 받은 폴더의 링크를 따라 밖의 파일을 고치지 않기 위함
    - 녹음 테이프 `audio/.parts/reading.pcm`은 `Reading`이 버려질 때 지워짐(`TapeFile`). 화면을 닫을 때, 다른 녹음이 마이크를 가져갈 때, 앱이 끝날 때(`end_work`)가 모두 같은 길임
    - 다시 만들 때 무엇을 남길지는 `src/draft/remake.ts`의 `remade`가 `made.json`, 지금의 `lesson.json`, 초안을 견주어 정함. 근거와 확인 표시만 바뀐 것은 바뀐 것으로 치지 않음
    - 이미 있는 `lesson.json`은 읽은 때의 내용과 같을 때만 `save.rs`의 저장 규칙으로 바꿈
    - 이어서 녹음은 화면이 넘긴 때(`voice_mark`)만 적고, 자르기(`voice_cut`)는 다음 문장을 읽는 동안 차례로 함. 한 문장의 끝이 다음 문장의 시작이 됨
    - 소리 크기는 `record/loudness.rs`(BS.1770-4). 튀는 소리를 누르면 조금 작아지므로 0.2 LU 안에 들 때까지 최대 네 번 맞춤
    - 탭이 닫히면 창 화면이 `voice_close`로 마이크를 놓음. 사라지는 틀에서 부른 명령은 닿지 않을 수 있음
  - 도구의 답은 `src/shell/draft.ts`, 작성 방법은 `src-tauri/src/draft-guide.md`(빌드할 때 앱에 넣음). 앱의 초안 도구는 파일을 쓰지 않음
- PDF가 아닌 문서: `lesson_stage`(`src-tauri/src/lesson/stage.rs`)가 숨은 창 `lesson-stage`에 문서를 열고, 장면마다의 화면을 PNG와 판서 대상의 상자로 돌려줌. 그 뒤는 PDF와 같은 길
  - html과 빌드한 덱은 `http://localhost:<빈 포트>/`의 일회용 서버로 엶. 앱의 스킴으로 열면 Tauri가 앱의 페이지로 보아 명령이 열림. 서버는 강의 폴더 안의 파일만 줌
  - 인터넷 막기: 문서에 `https`를 뺀 CSP(`html::csp_offline`)를 붙임. CSP가 막지 못하는 WebRTC, 미리 연결, 서비스 워커는 엔진에서 끔
    - macOS: `stage.rs`의 `fence`가 WebKit의 공개되지 않은 설정을 끔. 끌 설정이 없으면 문서를 열지 않음. 빈 화면으로 창을 만들어 설정을 끈 뒤에 문서로 옮김
    - Windows: 없는 프록시로 보내는 실행 옵션(`ARGS`)과 `Connection-Allowlist` 머리말. 옵션이 앱 창과 달라 자료 폴더를 따로 둠. WebView2에서는 돌려 보지 않음
    - 화면 옮기기는 자기 출처만 받고, 새 창과 내려받기는 거부함. 저장 자료는 매번 새것(`incognito`)
  - Slidev md의 코드 실행 허락: `stage.rs`의 `may_run`이 Node를 켜기 직전에 판정하고, 허락이 없으면 `asks:run`을 돌려줌. 허락은 재생 탭의 단추와 「영상 만들기」의 확인 창만 넘기고 MCP 도구는 넘기지 않음. 일반 탭의 허락(`slidevFolders`)은 보지 않음
  - md·ipynb의 읽지 못한 그림: `viewer.js`가 `data-lost`로 적고, `stage.js`가 그 그림은 기다리지 않고 장면마다 보이는지와 함께 돌려줌. `load.ts`가 처음 보이는 장면의 오류로 적음
  - 스크롤 막대는 `bare.js`가 모든 틀에서 없앰. 페이지의 스크립트가 폭을 재기 전에 넣음
  - 숨은 창은 `requestAnimationFrame`이 멈추고 타이머가 느림. `stage.js`가 가로채, Rust가 16ms마다 부를 때 실행함
  - 다 그려졌는지는 글꼴, 그림, Mermaid, 보이는 슬라이드 하나, 300ms 동안 변화 없음으로 봄. 끊이지 않고 바뀌는 문서는 5초 뒤에 찍음
  - Slidev의 쪽과 클릭은 `#app`의 `$$slidev-context`의 `nav`로 옮김. 개발 서버와 빌드한 덱에 모두 있음
  - 그림: macOS는 `takeSnapshot`, Windows는 DevTools `Page.captureScreenshot`(화면 밖에 둔 창). Windows 쪽은 돌려 보지 않음
  - 뽑는 동안 1초마다 앱 창을 깨움(`src-tauri/src/awake.rs`). 가려진 창이 몇 초 조용하면 WebKit이 재워 명령의 답을 받지 못함. AI 연결의 물음에 답하는 동안과 수업을 저장하는 동안에도 깨움
- 영상 만들기는 타이머와 `requestAnimationFrame`을 쓰지 않음. 가려진 웹뷰에서 `setTimeout`이 0.5초 가까이로 느려지는 것을 잼. 앱 명령의 답을 기다리는 것만으로 이어짐
- 0.5초씩 소리를 먼저, 그림을 다음에 넘김. 화면이 앞 장과 같으면(`Picture.keyAt`) 그리지 않고 장 수만 넘김(`lesson_make_again`)
- Rust `src-tauri/src/lesson/mod.rs`: 스레드 하나가 RGBA를 NV12로 바꿔 압축기에 넣음. 줄은 4개까지라 압축기가 밀리면 창 화면이 기다림
  - macOS `swift/Lesson.swift`: AVAssetWriter. 소리와 그림의 대기열을 따로 두고 받을 준비가 된 쪽부터 넣음. 한 줄로 차례대로 넣으면 서로를 기다려 멈춤. 만드는 동안 App Nap을 막음
  - Windows `win.rs`: 녹화와 같은 Media Foundation Sink Writer. 실제로 돌려 보지 않음
  - 녹화와 함께 쓰는 압축 설정: `swift/Mp4.swift`, `record/quality.rs`, `record/convert.rs`
- 파일은 `.hv-lesson-<프로세스 번호>.mp4`로 쓰고 끝난 뒤에만 이름을 붙임
- 유튜브 자료와 완성본 확인
  - 제목과 설명을 만들고 검사하는 것은 `src/lesson/about.ts`(화면과 AI 도구가 함께 씀), 화면은 재생 탭 안의 `src/lesson/finish.ts`
  - 기록은 `src-tauri/src/lesson/finish.rs`가 앱 자료 폴더의 `finished/<강의 경로의 SHA-256>.json`에 적음. 만든 파일의 경로, 만들 때의 강의 봉인, 고칠 장면, 승인한 때와 파일들의 SHA-256이 듦
  - 강의의 봉인은 영상을 만들기 시작할 때와 끝날 때 재고, 다르면 비워 두어 승인할 수 없게 함. 초안의 문서 봉인(`approve.rs`)에 `lesson.json`과 장면의 음성을 더한 것이며, 영상과 함께 만든 파일은 뺌. 저장 폴더가 강의 폴더일 수 있기 때문임
  - 영상은 asset 프로토콜로 필요한 부분만 읽음. 몇 GB인 파일을 웹뷰의 메모리에 올리지 않기 위함
  - 화면은 1초마다 파일의 크기와 고친 때(`finish_glance`)를 보고, 두 번 이어 같을 때만 다시 읽음
  - 글은 파일에 있던 글(`was`)이 그대로일 때만 덮어씀
  - 숨긴 웹뷰는 영상의 그림을 그리지 않음(검은 화면). 작은 WebKit 창으로 같은 파일을 숨긴 채와 보인 채로 견주어 확인함
- 수업을 강의로 저장하기
  - 창 화면 `src/shell/class.ts`가 시작·멈춤·끝을 맡고, 보이는 뷰어의 `window.hvClass`(`src/pdf/class.ts`, `src/html/class.ts`)가 쪽과 획을 알림. 획의 시각은 뷰어의 시계로 오므로 창의 시계로 옮김
  - 바뀐 뒤의 획 목록을 앞의 것과 견주어(`src/class/lines.ts`) 새 획과 사라진 획을 찾음. 지우개, 되돌리기, 옮기기를 따로 다루지 않음
  - Rust `src-tauri/src/class.rs`가 강의 폴더의 `recording/`에 소리(`sound.pcm`)와 알림(`notes.jsonl`)을 오는 대로 씀. 끝낼 때와 꺼진 뒤 다시 켤 때 같은 계산(`src/class/score.ts`의 `lessonOf`)으로 장면과 자를 자리를 정함. `lesson.json`은 음성을 다 자른 뒤에 쓰고 `recording/`은 그 뒤에 지움
  - 끝내지 못한 수업의 폴더는 문서를 복사하기 전에 앱 자료 폴더의 `class.json`에 적어 두고(「강의 만들기」의 폴더도 다 만들 때까지 같음), 켤 때 소리와 기록(`notes.jsonl`)이 모두 없는 폴더만 지우고 나머지는 켤 때 하나씩 마무리함. 파일을 확인하지 못하면(없다는 답이 아닌 오류) 지우지 않음. 소리가 없는데 판서가 있으면 강의로 만들지 않고 폴더를 남긴 뒤 알림. 하나가 실패해도 나머지는 마무리하고, 실패한 것은 다음에 켤 때 다시 함
  - 소리는 벽시계에 맞춤(`record/tape.rs`의 `Tape`). 10초를 보아 40ms 넘게 밀리거나 앞서면 빈 소리를 넣거나 덜어 냄. 섞기와 소음 억제는 녹화의 `mixer.rs`를 씀
  - PDF의 바이트는 워커 요청 `lecture`가 줌. 저장하지 않은 획은 번호가 아니라 내용으로 가림. 저장하면 번호가 바뀔 수 있음
  - 덱의 쪽과 클릭은 `html-bridge.js`가 50ms마다, 그리고 Slidev가 주소를 바꾼 바로 뒤에 알림. 가려진 창에서는 타이머가 느려 앞의 것만으로는 스친 쪽이 장면이 됨
  - 덱이 한 파일인지는 html에 옆 파일을 가리키는 주소가 있는지로 봄(`calls_files`). `--base /repo/`로 빌드한 덱은 `asked`처럼 앞쪽 폴더 이름을 하나씩 떼고 찾음
- 재생 시계는 `AudioContext.currentTime`. 다음 장면의 음성은 앞 장면이 끝날 때 미리 예약해, 탭이 가려져도 끊기지 않음
- 강의 폴더 안인지는 Rust가 링크를 다 따라간 실제 경로로 판정함. 묶음은 풀지 않고 `zip` 크레이트(9.10.0, deflate만)로 바로 읽음

## 음성 도구

초안의 문장을 컴퓨터가 읽는 도구임. 규칙은 저장소 루트의 [`docs/VOICE.md`](../docs/VOICE.md)에 있음

### 도는 방식

- 같은 실행 파일을 `--voice`로 하나 더 켜서 그 프로세스에서만 모델을 엶. 모델이 쓰는 몇 GB가 끝나면 바로 돌아오고, 멈추기는 그 프로세스를 끝내는 것이며, 도구가 죽어도 앱의 저장하지 않은 작업은 남음
- 표준 입출력으로 한 줄에 JSON 하나씩 주고받음. 첫 줄은 모델 세 파일, 온도, 목소리이고 답은 `{"ready":true}`. 다음 줄부터 문장, 씨앗, 길이의 상한, 쓸 파일이고 답은 `{"endless":…,"heard":…}`. 안 되면 `{"error":…}`
- `endless`: 상한까지 가서 끊긴 것. 끝나지 않는 문장으로 보고 버리며, 받아쓰지 않음
- 앱은 `speech/tool.rs`에서 이 프로세스를 하나만 둠. 문장마다 켜지 않고 이어 쓰며, 1분 동안 쓰지 않거나 목소리가 바뀌거나 멈추거나 앱이 끝나면 끝냄. 모델을 열지 못했거나 밖에서 끝난 프로세스에는 다시 묻지 않고 새로 켬. Windows에서는 낮은 우선순위로 켬
- 도구의 기록(log)에는 읽는 문장이 들어 있어 어디에도 남기지 않음
- 도구는 24kHz, 앱의 음성 파일은 48kHz라 드나들 때 `src-tauri/src/speech/mod.rs`에서 바꿈

### 짜임

- `src-tauri/src/speech/engine.rs`: C API(`qwen.h`)를 부르는 곳. 구조체를 손으로 옮겨 적었으므로, 서브모듈의 커밋을 바꾸면 헤더와 다시 견줌. 시험이 도구의 기본값으로 자리가 맞는지 확인함
- `src-tauri/src/speech/mod.rs`: `--voice`의 한 줄씩 주고받기
- `src-tauri/src/speech/hear.rs`, `hear.cpp`: whisper.cpp로 받아쓰기. 구조체를 값으로 넘기는 API라 C++ 파일로 얇게 감쌈
- `src-tauri/src/speech/tool.rs`: 그 프로세스를 켜고 끄고 문장을 시키는 곳
- `src-tauri/src/speech/own.rs`: 참고 음성. 앱 자료 자리의 `voice-own/`(`own.wav`, 읽은 글 `own.json`)에만 두고, 녹음은 대본 녹음의 명령을 함께 씀
- `src-tauri/src/speech/models.rs`: 모델의 주소, 크기, SHA-256을 적어 두고 받고 지움. 받는 일은 앱의 스레드가 하므로 설정을 닫아도 이어짐. `voice-models/parts/`에 받고, 다 되면 `voice-models/`의 `own.gguf`, `preset.gguf`, `codec.gguf`, `hear.bin`이 됨. 자리는 `app_local_data_dir`(포터블판은 `data`)
- `src-tauri/src/speech/convert.rs`: 공식 가중치(safetensors)를 도구의 GGUF Q8_0으로 바꿈. 도구의 `convert.py`와 `quantize.cpp`를 옮긴 것이라, 서브모듈의 커밋을 바꾸면 그 둘과 다시 견줌. 무시해 둔 시험 `whole_models`가 실제 가중치를 바꿔 줌
- `src/platform/voice-models.ts`, `voice-own.ts`: 설정 「음성」의 모델과 내 목소리
- `src-tauri/build.rs`의 `voice`: CMake로 `qwen-core`와 ggml을 정적 라이브러리로 만들어 붙임
- `src-tauri/build.rs`의 `hear`: whisper.cpp의 `src/whisper.cpp` 하나만 qwentts.cpp의 ggml 헤더로 컴파일함. whisper.cpp에 든 ggml은 쓰지 않음. ggml이 둘이면 이름이 부딪힘. 어느 한쪽의 커밋을 바꾸면 둘이 맞는지 다시 빌드하고 받아쓰기를 견줌

### 빌드

- 처음 받을 때 `git submodule update --init --recursive`. 비어 있으면 빌드가 멈추고 이 명령을 알림
- macOS는 Metal, Windows는 CPU만 씀. Windows x64는 AVX2, FMA, F16C, BMI2가 있는 CPU(2013년 무렵 뒤)가 있어야 하고, 없으면 음성 만들기만 안 된다고 알림. 앱은 그대로 켜짐
- Windows에서 Visual C++ 실행 라이브러리를 프로그램 안에 넣음(`/MT`). 자동 빌드가 만든 프로그램에 `msvcp140`이 없는지, `--voice`가 답하는지 확인함
- `cmake` 크레이트는 Visual Studio로 빌드할 때 CMake의 최적화 깃발을 빼므로 `/O2`를 직접 넣음. 빼면 도구가 최적화 없이 만들어짐
- Windows는 `GGML_LLAMAFILE`을 켬. 받아쓰기를 CPU로 하므로 같은 소리가 38초에서 29초로 줄고 받아쓴 글은 같음(2026-12-26 측정). 맥은 그래픽으로 하므로 켜지 않음
