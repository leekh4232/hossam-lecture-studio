# Hossam Viewer for Desktop 구현 설계

- 상태: 2판(2026-12-19). [`DESIGN.md`](DESIGN.md)의 「무엇을」을 「어떻게」로 옮긴 문서임. 기술 검증 뼈대(`c61cf4b`)가 main에 들어갔고, 이 판은 그 코드와 검증 결과, 주인 결정에 맞춤. 1단계(검증 코드 빼기, 식별자, 자동 빌드, `099ffb1`·`17f51ca`)를 반영함
- 표기는 `DESIGN.md`와 같음: 「확인」은 소스·공식 자료를 읽은 사실, 「추정」은 간접 근거의 판단, 「확인 필요」는 근거가 없거나 실행해 봐야 아는 것
- 버전과 수치는 2026-12-19에 공식 레지스트리(crates.io, npm, nodejs.org, static.rust-lang.org)와 공식 문서 원문에서 읽음. 실측값은 기술 검증(이 Mac, 2026-12-19)에서 옮김. 이 판을 쓰는 동안 빌드·실행은 하지 않음

## 읽는 순서

- 「저장소 구조」와 「원본 코드 가져오기」로 무엇이 어디에 있는지 봄
- 「크롬 의존 대체표」와 「Tauri 명령」으로 원본 코드를 어떻게 바꾸는지 봄
- 「기술 검증」과 「구현 작업」으로 무엇을 어떤 차례로 하는지 봄

## 저장소 구조

### 바탕

- Tauri 2 기본 구조(`src-tauri/`와 프런트엔드)를 따름. 기술 검증 뼈대(`c61cf4b`)가 이 구조로 들어감
- 프런트엔드는 esbuild(`scripts/build.mjs`)로 `dist/`에 묶음. 원본 두 확장과 같은 도구임. `tauri build`가 `beforeBuildCommand`(`npm run build:web`)로 함께 부름(확인, `src-tauri/tauri.conf.json`)
- 기본 구조에 더하는 것은 원본 코드를 담는 `upstream/` 하나뿐임. 원본 코드와 새 코드의 경계, 라이선스 경계를 폴더로 보이게 하려는 까닭임

### 짜임

- 「있음」은 1단계(`17f51ca`)까지 들어 있는 것, 「나중」은 아직 없는 것

```text
hossam-viewer-desktop/
  src/                        프런트엔드(새 코드)
    shell/                    있음(탭 단계). 창 화면: index.html, shell.css, main.ts(탭 목록, 열 문서 받기, 창의 일), api.ts(탭 뷰어가 부르는 hvShell)
    pdf/entry.ts              있음. 탭 하나의 PDF 뷰어 진입점: platform/files.ts → upstream 뷰어
    platform/files.ts         있음. File System Access API를 대화상자와 read_file·write_file로 대신함
    platform/menu.ts          있음(메뉴바 단계). 메뉴 항목을 받아 뷰어의 window.viewerMenu로 부름, 단축키 겹침 막기
    platform/panel.ts         있음(우클릭 단계). 쪽 화면 우클릭 도구 판. 띠·모드 단추·viewerMenu를 그대로 부름
    platform/look.ts          있음(화면 모양 단계). 툴바와 도구 띠를 고른 모양의 자리로 옮김. look.css(생김새), look-page.css(md·html 문서 화면), pen-art.ts(필통의 펜 그림)
    platform/                 나중. 크롬·브라우저 API를 Tauri로 바꾸는 나머지 어댑터
    shell/(나중에 더함)       홈 화면, 환경 설정, 업데이트 알림, 정보와 라이선스
    md/                       있음(0.2.0 판). md·ipynb 탭 진입점(entry.ts), 크롬 대체물(chrome.ts), 설정 페이지(options-entry.ts). upstream/md-viewer를 불러 씀
    html/                     있음(0.2.0 판). html 탭 화면(html.html, entry.ts): 격리된 문서 틀과 판서 판
    slidev/                   있음(0.2.0 판). Slidev md 알아보기(kind.ts). 슬라이드는 html 탭 화면(html/)에서 띄움
    ink/                      있음(0.2.0 판). md·ipynb·html 위 펜 판(ink.ts, 획 매끄럽게·지우기는 upstream의 ink.ts), 확대·축소(zoom.ts), 두 화면이 같이 쓰는 메뉴(page.ts)
  upstream/
    UPSTREAM.json             있음. 가져온 저장소·커밋·복사한 날·경로·뺀 것·고친 파일
    pdf-viewer/src/           있음. viewer/, worker/, shared/와 .d.ts 4개(AGPL-3.0-or-later)
    pdf-viewer/static/        있음. viewer.html, app.css, fonts/
    md-viewer/                있음(0.2.0 판). hossam-md-viewer b37cf91 사본(MIT)
  scripts/
    build.mjs                 있음. upstream 정적 파일과 mupdf를 복사하고 진입점을 묶음
    sync-upstream.mjs         나중. 원본 확장 변경 따라가기
  src-tauri/
    src/lib.rs, src/main.rs   있음. 명령 read_file, write_file
    src/html.rs, html-bridge.js 있음(0.2.0 판). html 문서 출처 hvdoc의 처리기와 페이지에 넣는 작은 스크립트
    src/menu.rs               있음(메뉴바 단계). 메뉴바 만들기, 최근 문서·열린 문서 목록, 항목 처리
    capabilities/default.json 있음. main 창: core:default, dialog:default
    icons/icon.png, icon.ico  있음. icon.ico는 Windows 빌드에 필요해 `tauri icon`으로 icon.png에서 만듦
    tauri.conf.json           있음. 식별자 kr.hossam.viewer.desktop, 묶음 대상은 app만(dmg·NSIS는 Actions에서 고름)
    slidev-runtime/           있음(0.2.0 판). 앱이 설치할 Slidev의 package.json, package-lock.json(보관 가지 `leekh/walleye-slidev-wip` e00b68a)
  docs/                       개발 문서. 소개 페이지(hvd.hossam.kr)는 gh-pages 가지
  .github/workflows/build.yml 있음. 수동 실행과 v* 태그에서 두 운영체제 빌드
  THIRD_PARTY_NOTICES.md      나중
  LICENSE                     있음. AGPL-3.0 전문
  package.json, tsconfig.json 있음
```

### 모듈 경계

- 우클릭 도구 판(`src/platform/panel.ts`): 원본을 고치지 않고 뷰어 DOM의 단추(`#strip`의 도구·색 견본·굵기, `#modes`, `#undo-btn`, 「더 보기」의 영역 캡처)와 `window.viewerMenu`를 부름. 쪽 화면 `#main`의 `contextmenu`만 받고, 원본이 먼저 처리한 누름(`defaultPrevented`), 글 칸·링크·`.ui` 상자, 문서가 없을 때는 웹뷰 기본 메뉴를 둠. 복사는 `execCommand('copy')`로 원본 `select.ts`의 `copy` 이벤트를 거침(웹뷰에서 되는지 확인 필요). 판의 모양 CSS는 원본 클래스(`.pop`, `.ibtn`, `.sw`, `.seg.presets`, `.btn`)에 배치만 더함

- `upstream/`은 원본에서 복사한 그대로 둠. 지금 고친 곳은 없음(1단계에서 검증용 훅을 되돌려 `main.ts`가 원본 64ee14e와 같음, 확인 `diff`). 고칠 곳은 `platform/`의 어댑터로 바꾸고, 그래도 원본을 고쳐야 하면 `UPSTREAM.json`의 `patches`에 파일과 까닭을 적음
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
- 권장 까닭: 원본 PDF 확장은 다른 봇(도윤)의 워커가 아직 고치는 중이라 기준점을 고정해야 함(확인, 앞선 분석). 복사가 가장 단순함

### 기준 커밋

- 1판 기준(2026-12-19, 로컬 사본과 원격 main이 같음을 확인)
  - `leekh4232/hossam-pdf-viewer` 64ee14ec7f927ba8037256f4e42e345e0ca717cf
  - `leekh4232/hossam-md-viewer` b37cf91392736bf065922e4e9a3e881141237577
  - `open-with-slidev` e14f6469273045481be24eea40703f599387a848(코드는 가져오지 않고 찾기 규칙만 Rust로 다시 씀)
- PDF 확장은 64ee14e를 2026-12-19에 복사함(확인, `upstream/UPSTREAM.json`)
- md 확장은 아직 복사하지 않음. 3단계에서 복사할 때의 커밋을 적으며 위 커밋과 다를 수 있음

### UPSTREAM.json

- 지금 모양(확인, `upstream/UPSTREAM.json`). 원본 폴더를 통째로 복사하지 않고 일부만 복사함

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
- `patches`는 비어 있음. 검증용 훅 패치는 1단계에서 되돌림
- md 확장을 복사하면 같은 모양으로 `md-viewer` 항목을 더함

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
- 앱의 「정보와 라이선스」 화면이 이 파일과 저장소 주소를 보여 줌
- 0.9.12에서 앱이 직접 쓰기 시작한 크레이트: reqwest 0.13.5(MIT OR Apache-2.0), rustls 0.23.49(Apache-2.0 OR ISC OR MIT), security-framework 3.7.0(MIT OR Apache-2.0, macOS만). 모두 업데이터가 이미 가져오던 판이라 새로 들어온 크레이트는 없음. 셋 다 MIT로 쓸 수 있어 AGPL-3.0-or-later 앱에 넣을 수 있음

## 크롬 의존 대체표

### PDF 확장의 크롬 API

- `chrome.*`를 쓰는 파일은 5개임(확인, `hossam-pdf-viewer/src`)

| 파일 | 쓰는 API | PC판 |
| --- | --- | --- |
| `src/background.ts` | `webNavigation.onBeforeNavigate`, `tabs.update`, `runtime.getURL` | 없앰. 파일 연결·명령줄 인자·한 번만 실행 플러그인으로 받음 |
| `src/popup.ts` | `tabs.query/create`, `permissions.*`, `extension.isAllowedFileSchemeAccess` | 없앰. 홈 화면이 대신함 |
| `src/options.ts` | `runtime.getManifest`, `permissions.*` | `shell/` 환경 설정. 판은 `app.getVersion()` |
| `src/shared/source.ts` | `permissions.contains/request` | 웹 PDF를 열지 않으므로 「로컬 파일」만 남김 |
| `src/viewer/main.ts` | `runtime.getURL`, `runtime.openOptionsPage`, `tabs.create`, `extension.isAllowedFileSchemeAccess` | 2단계: 「환경 설정」 메뉴를 숨김(통합 설정은 7단계). 주소(`?file=`)로 여는 길은 쓰지 않음 |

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

### 2단계에 있는 명령

- 파일(`files.rs`): `read_file(path)`, `write_file`(본문=바이트, `path` 헤더), `write_after`(헤더 `path`·`keep`·`size`. 앞 `keep` 바이트를 두고 본문을 붙임. 파일 크기가 `size`와 다르면 쓰지 않음), `hash_file(path)`, `pick_open(filters)`, `pick_save(name, folder, filters)`, `save_download`(내려받기 폴더에 겹치지 않는 이름)
- 허락: 고른 파일 목록(`Picked`)에 있거나 최근 문서에 있는 경로만 읽고 씀. 경로는 링크를 따라간 실제 경로로 맞춤
- 쓰기: 같은 폴더 임시 파일 `.<이름>.hv-<pid>`에 쓰고 `sync_all`, 권한 복사, 이름 바꾸기
- 저장소(`store.rs`): `store_all`, `store_get`, `store_put`, `store_delete`(recent·signatures·bookmarks·settings, 앱 데이터 폴더 `store/<이름>.json`), `kept_put`, `kept_info`, `kept_get`, `kept_list`, `kept_delete`(`store/kept/<지문>.pdf`와 `.json`). 최근 문서는 20개
- 글꼴(`fonts.rs`): `list_fonts`, `read_font(name)`(fontdb)
- 창과 탭(`docs.rs`, 탭 단계): `open_document(path)`(고른 파일을 열 문서 줄에 넣음), `take_openings`(창 화면이 줄을 비움), `tabs_changed(tabs, shown)`(창 화면이 알리는 탭 목록. 제목과 「열린 문서」를 고침). 인쇄 `print_window`. 창 제목은 보이는 탭의 파일 이름(Windows `파일 이름 - Hossam Viewer for Desktop`, macOS 파일 이름만). 2단계의 `doc_closed`는 없앰(「탭」)
- 메뉴(`menu.rs`, 메뉴바 단계): 새 명령은 없음. 문서 항목은 창에 `menu` 이벤트(본문 = 항목 id)로 보내고 창 화면이 보이는 탭에 넘김(탭 단계), 최근 문서·열린 문서·끝내기·윈도우 닫기·도움말 주소는 Rust가 처리함. 최근 문서 목록이 바뀌는 `store_put`·`store_delete`(recent)와 창·문서가 바뀔 때 두 목록을 모든 메뉴(macOS 한 벌, Windows 창마다)에서 고침. 보이는 것이 같으면 다시 만들지 않음(읽던 자리 저장마다 recent가 쓰이기 때문)
- 설정 단계(2026-12-20): 저장소에 `app` 목록을 더함(`store/app.json`, 앱 설정과 창 자리). `store_put`·`store_delete`가 `recent`·`app`이면 메뉴를 고치고, `recentCount`가 바뀌면 `recent.json`을 그 개수로 다시 씀. `tabs_changed`에 `dirty`(저장하지 않은 변경이 있는 탭이 있음)를 더함. `open_page(page)`(설정의 정보, `site`·`github`만). `hash_file`은 큰 파일을 읽는 동안 이벤트 루프가 멈추지 않게 메인 스레드 밖에서 돎(`#[tauri::command(async)]`)
- 시험 전용(`test_driver.rs`, `--features test-driver`일 때만): `test_plan`, `test_log`, `test_windows`(창과 탭 목록), `test_second_run`, `test_pick`, `test_drop`(탭 단계, 끌어 놓은 것처럼 경로를 엶), `test_exit`, `test_menu`(부른 창의 메뉴 구조. macOS는 앱 메뉴), `test_menu_click`(항목을 누른 것처럼 처리), `test_about`(정보 창의 이름·판·저작권 칸 값, 우클릭 단계)
- 창마다 명령을 막는 `AppManifest::commands`는 아직 넣지 않음. 지금은 모든 창이 앱 자신의 문서 창이라 믿지 못할 창이 없음. Slidev 창을 만드는 4단계에서 넣음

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

- 「불편한 점 보내기」(0.9.12, `src-tauri/src/feedback/`): 명령을 앱 안 플러그인 `feedback`(`build.rs`의 `InlinedPlugin`)으로 묶음. 플러그인 명령은 권한이 있는 창만 부를 수 있고 `capabilities/feedback.json`이 `feedback` 창에만 줌. 문서를 보이는 `main` 창과 그 틀은 창을 여는 `feedback_show`만 부를 수 있음. 토큰과 `device_code`는 Rust 밖으로 나가지 않음
- 설정 단계: 권한 변화 없음. 설정 페이지도 창 화면의 iframe이라 창 화면의 Tauri로 부름. 열지 못한 문서 알림과 「다른 탭에 열려 있는 파일입니다」는 이미 있는 `dialog:allow-message`로 띄움
- 메뉴바 단계: 권한 변화 없음. 페이지가 `menu` 이벤트를 듣는 것은 `core:default`에 든 `core:event:default`로 됨. 도움말 주소는 Rust가 `open`(macOS)·`explorer`(Windows)로 열어 셸·열기 플러그인을 더하지 않음
- 탭 단계: 창 label이 `main` 하나라 `capabilities/default.json`의 창을 `doc-*`에서 `main`으로 바꿈. 권한은 같음. 탭의 iframe은 창 화면의 Tauri로 부르므로 같은 권한을 씀(「탭」)
- 2단계: `capabilities/default.json`이 문서 창(`doc-*`)에 `core:default`, `core:window:allow-set-fullscreen`, `core:window:allow-destroy`(닫기 확인 뒤 닫기), `dialog:allow-message`(닫기 확인 창)만 줌. 열기·저장 대화상자는 앱 명령(`pick_open`, `pick_save`)이 띄움
- 목표, 문서 창과 홈 창(`main`, `doc-*`): `core:default`, 대화상자 열기·저장·확인, 창 제목·전체 화면·닫기, 업데이터, 프로세스 다시 시작, 위 앱 명령
- Slidev 창(`slidev-*`): 아무 권한도 주지 않음
- 주의: Tauri는 등록한 앱 명령을 기본으로 모든 창이 부를 수 있게 함. 창별로 막으려면 `build.rs`에서 `AppManifest::commands`로 명령을 권한 대상으로 만들어야 함(확인, https://v2.tauri.app/security/capabilities/ 원문). 1차부터 이렇게 함
- 원격 주소(`http://localhost:<포트>`의 Slidev 개발 서버)는 `remote` 항목을 두지 않는 한 Tauri API를 쓰지 못함(확인, 같은 문서 「Remote API Access」)

### 앱 화면 CSP

- Tauri는 설정에 CSP가 있을 때만 적용하고, 묶은 스크립트의 해시와 nonce를 빌드할 때 붙임(확인, https://v2.tauri.app/security/csp/ 원문)
- 뼈대가 쓰는 값(확인, `src-tauri/tauri.conf.json`). 기술 검증에서 이 값으로 mupdf.js WASM과 모듈 워커가 돎

```text
default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; worker-src 'self';
style-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; font-src 'self' blob: data:;
connect-src 'self' ipc: http://ipc.localhost
```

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

- 0.2.0 판(주인 지시 2026-12-20)의 실제 방식. 아래 초안(`hvslide://` 스킴, `initialization_script`)은 쓰지 않음
- 빌드한 HTML: 일반 html과 같이 `hvdoc://localhost`(Windows `http://hvdoc.localhost`) 틀에서 엶(「0.2.0 판 결과」 「html 격리」). `html.rs`가 응답 앞에 넣는 다리 스크립트(`html-bridge.js`)가 `meta[property="slidev:version"]`을 보고 덱이면 쪽 번호를 알림
- md 원본: Slidev 개발 서버 주소 `http://localhost:<포트>`를 탭 화면(`html.html?slidev=<경로>`)의 틀에 엶. 출처가 달라 앱 IPC에 닿지 않음. 앱 CSP `frame-src`에 `http://localhost:*`를 더함
- 다리 스크립트 넣기: Slidev를 `node --require <앱 자료>/slidev-hook.cjs`로 띄움. 훅이 Node `http.ServerResponse.prototype.end`를 감싸 `text/html` 응답의 `<head>` 뒤에 `window.__hvSlides=true`와 다리 스크립트를 넣고 `content-length`·`etag`를 뺌. Slidev 소스는 고치지 않음
- 훅은 Open with Slidev(MIT)의 두 고침도 함께 함: 대괄호 든 경로를 피하는 `unplugin-vue-components` 정규식 고침, 포트마다 다른 Vite 캐시 폴더(`HV_SLIDEV_PORT`)
- 다리 스크립트는 postMessage로만 말함: 스크롤, 쪽 번호(`{kind:'slide', n}`), 글쇠, 우클릭 자리, 파일 끌기. 탭 화면은 휠과 쪽 넘김(`{hv:'go', next}`)만 보냄


- 한 파일 HTML은 인라인 스크립트가 가득해 앱 CSP 안에서 돌릴 수 없음(추정, 앞선 분석)
- 앱 전용 URI 스킴(예: `hvslide://`)을 Rust에 등록하고(`register_asynchronous_uri_scheme_protocol`, 확인 `tauri-apps/tauri` dev 가지 `app.rs`) 그 스킴은 연 파일 하나만 돌려줌. 다른 경로 요청은 404
- 그 응답에 따로 CSP를 붙임: 인라인 스크립트·스타일 허용, `connect-src`는 막고 글꼴만 `https://fonts.googleapis.com`, `https://fonts.gstatic.com` 허용(초안, 확인 필요)
- 앱 화면과 다른 출처(origin)라 앱의 저장소·IPC에 닿지 않음. 위 capabilities로 명령도 막음
- 판서 판과 슬라이드 번호 읽기는 창을 만들 때 `initialization_script`로 넣음(확인, `WebviewWindowBuilder::initialization_script`). 이 스크립트는 판서 자료를 창 이벤트로 앱 창에 넘김. 넘기는 길에는 판서 저장에 필요한 한 명령만 여는 별도 capability가 필요할 수 있음(설계 미정, 기술 검증 뒤 정함)
- 개발 서버 주소를 여는 Slidev 창도 같은 방식임

## Slidev 실행

- 0.2.0 판에 넣음. 코드는 `src-tauri/src/slidev.rs`(명령 `slidev_find`·`slidev_start`·`slidev_stop`·`slidev_install`), 화면 쪽은 `src/html/entry.ts`의 `slidesOf`
- 서버는 탭 화면이 만든 id(`crypto.randomUUID()`)마다 하나. 탭 화면이 닫힐 때(`pagehide`)와 앱이 끝날 때(`RunEvent::Exit`) 끔. 같은 id로 다시 띄우면 먼저 끔
- 기다림 180초. 서버 프로세스가 먼저 끝나면 출력 마지막 12줄을 오류로 보임

### 찾기

- `DESIGN.md` 「Slidev 실행 환경」의 차례를 Rust로 다시 씀. Open with Slidev `extension.js`의 `findSlidevRoot`, `localSlidevPkg`, `detectGlobalSlidev`, `slidevPkgFromPath`, `slidevPkgOk`와 같은 결과를 내게 함
- macOS는 로그인 셸(`$SHELL -l -c 'command -v node; command -v npm'`)로 PATH를 한 번 더 얻음. Windows는 `npm.cmd`로 부름(원본과 같음, PowerShell 실행 정책을 피함)
- 찾은 결과(경로, Node 판)는 설정에 기록해 다음에는 그 경로부터 봄

### 띄우기

- `node <@slidev/cli>/bin/slidev.mjs <md 상대 경로> --port <빈 포트>`를 프로젝트 루트에서 띄움. `--open`은 넘기지 않음
- 빈 포트는 3030부터 1씩 올려 찾음(Open with Slidev `openWithSlidev.port` 기본값 3030과 같음, 확인 `open-with-slidev/README.md`)
- 주소가 응답할 때까지 기다린 뒤 Slidev 창에 그 주소를 엶. 기다리는 동안 「준비 중」을 보여 줌
- 대괄호가 든 경로(`[01] 아이티윌` 같은 폴더)는 Open with Slidev가 `glob-fix.js`를 미리 불러 피함(확인, `launch.js`). PC판도 같은 처리가 필요함
- 창을 닫거나 앱을 끝내면 프로세스 묶음을 끝냄(Windows는 작업 개체, macOS는 프로세스 그룹)

### 설치

- 받는 곳: `https://nodejs.org/dist/v<판>/`의 배포 파일과 `SHASUMS256.txt`
- 순서: 임시 폴더에 받기 → SHA-256 맞추기 → 풀기 → 앱 전용 Node로 `npm ci --prefix <앱 데이터>/slidev`(앱에 넣은 `package-lock.json`) → 다 되면 제자리 이름으로 옮김
- 진행 이벤트: 단계 이름, 받은 바이트, 전체 바이트
- 실패하면 임시 폴더를 지우고 오류 원문과 수동 설치 명령을 돌려줌

## 버전 표

### 뼈대가 쓰는 판

- `c61cf4b`의 `package.json`, `package-lock.json`, `src-tauri/Cargo.toml`, `src-tauri/Cargo.lock`에서 읽은 값만 적음

| 항목 | 판 | 근거 |
| --- | --- | --- |
| `tauri` | 2.13.1 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `tauri-build` | 2.8.1 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `tauri-plugin-dialog` | 2.9.0 | `Cargo.lock`(`Cargo.toml`은 `"2"`) |
| `wry` | 0.58.2 | `Cargo.lock` |
| `percent-encoding` | 2.3.2 | `Cargo.lock`(`write_file`의 경로 헤더 풀기) |
| `tauri-plugin-single-instance` | 2.5.5 | `Cargo.lock`. 2단계에 더함. Apache-2.0 OR MIT |
| `sha2` | 0.11.3 | `Cargo.lock`. 파일 지문. 2단계에 더함. MIT OR Apache-2.0 |
| `fontdb` | 0.24.0 | `Cargo.lock`. 시스템 글꼴 목록(`std`, `fs` 기능만). 2단계에 더함. MIT |
| `ttf-parser` | 0.25.1 | `Cargo.lock`. `fontdb`가 씀. MIT OR Apache-2.0 |
| `serde` / `serde_json` | 1.0.230 / 1.0.157 | `Cargo.lock`. 2단계에 더함. MIT OR Apache-2.0 |
| `nnnoiseless` | 0.5.2 | `Cargo.lock`. 녹화 마이크 소음 억제(RNNoise). 0.3.0에 더함. BSD-3-Clause. 따라오는 크레이트: `easyfft`·`rustfft`·`realfft`(MIT)·`num-complex`·`transpose`·`primal-check`·`strength_reduce`·`generic_singleton`·`anymap3`·`array-init`, 모두 MIT 또는 Apache-2.0 |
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
| `tauri-apps/tauri-action` | 최신 릴리스 태그 `action-v1.0.1`(2026-12-17) | GitHub API, 같은 태그의 `action.yml`. 1단계 워크플로는 쓰지 않음(「워크플로」) |

- 플러그인 크레이트와 같은 이름의 npm 패키지(`@tauri-apps/plugin-*`) 판은 크레이트와 맞춰 고르고, 뼈대 때 `Cargo.lock`·`package-lock.json`으로 고정함
- 파일 시스템(2.8.0), 셸(2.6.0), store(2.5.1), opener(2.7.3) 플러그인은 1차에 쓰지 않음(판은 참고)

### 원본에서 가져오는 라이브러리

| 항목 | 판 | 근거 |
| --- | --- | --- |
| `mupdf`(mupdf.js) | 1.28.6 | `hossam-pdf-viewer/package.json`. npm `latest`도 1.28.6 |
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

### 이 Mac의 개발 도구

- 도구 설치 워커가 2026-12-19에 버전 조회로 확인함. 새로 설치한 것 없음
- macOS 27.2.1 arm64, Xcode 명령줄 도구 27.2.0(전체 Xcode 없음)
- Node v23.7.0(LTS가 아닌 홀수 판), npm 11.5.2
- rustup 1.29.3, rustc 1.100.1, cargo 1.100.1(`stable-aarch64-apple-darwin`, profile minimal)
- `~/.cargo/bin`이 PATH에 없어 명령 앞에 `. "$HOME/.cargo/env"`를 붙여 씀
- 빌드용 Node는 CI에서 v26 LTS로 맞춤. 로컬 v23.7.0은 원본 확장 개발에 쓴 판과 같음(확인, `hossam-pdf-viewer/README.md`)

## 빌드와 릴리스

### 흐름

- `v*` 태그를 올리면 GitHub Actions가 macOS와 Windows에서 빌드해 같은 릴리스에 붙임(hossam-repo-sync, SoriAmp 관례)
- 행렬: `macos-latest`(Apple 실리콘, `aarch64-apple-darwin`)와 `windows-latest`(`x86_64-pc-windows-msvc`)
- macOS는 Apple 실리콘만 만듦. Intel 맥과 유니버설 빌드는 만들지 않음(주인 결정 2026-12-19)
- Windows arm64를 만들지는 `DESIGN.md` 「정해지지 않은 것」
- 같은 태그 판이 `package.json`, `Cargo.toml`, `tauri.conf.json`과 맞는지 먼저 봄. 다르면 멈춤
- 빌드 전에 형식 검사와 단위 시험을 돌림. 지금 워크플로는 TypeScript 타입 검사, `cargo fmt --check`, `cargo clippy -- -D warnings`만 돌림. 이 저장소에 단위 시험이 아직 없음

### 워크플로

- 파일: `.github/workflows/build.yml`(1단계, `099ffb1`·`17f51ca`)
- 시작 조건: `workflow_dispatch`와 `v*` 태그 push 두 가지뿐. 일반 push와 PR에서는 돌지 않음
- `build` 작업(행렬, 권한 `contents: read`): 판 일치 확인(태그 실행이면 태그 판까지) → Node 26.15.1 → Rust 1.100.1(`rustup`, clippy·rustfmt, 대상 하나) → `npm ci` → 타입 검사 → `build:web` → `cargo fmt --check`·`clippy` → `tauri build --target <대상> --bundles dmg|nsis` → Actions 산출물 올리기
- 산출물 이름: `hossam-viewer-macos-aarch64`(`Hossam Viewer for Desktop_<판>_aarch64.dmg`), `hossam-viewer-windows-x64`(`Hossam Viewer for Desktop_<판>_x64-setup.exe`)
- `release` 작업(태그 실행에서만, 권한 `contents: write`): 두 산출물을 받아 파일마다 `.sha256`을 만들고, 그 태그의 릴리스가 없으면 만든 뒤 붙임(hossam-repo-sync 관례)
- 수동 실행은 릴리스를 만들지 않음. 받는 명령: `gh run download <실행 번호> -n <산출물 이름>`
- dmg는 Actions에서만 만듦. Tauri는 `CI` 환경 변수가 있으면 dmg 스크립트에 `--skip-jenkins`를 주어 Finder 꾸미기를 건너뜀(확인, `tauri-bundler` `bundle/macos/dmg/mod.rs`). 로컬 빌드는 `bundle.targets`가 `app`이라 `.app`까지만 만듦
- 업데이터 서명은 아직 넣지 않음(키 없음). 넣을 자리는 워크플로 맨 위 주석: `bundle.createUpdaterArtifacts`와 공개 키(`tauri.conf.json`), 빌드 단계에 비밀값 `TAURI_SIGNING_PRIVATE_KEY`·`TAURI_SIGNING_PRIVATE_KEY_PASSWORD`, 릴리스에 `.sig`와 `latest.json`
- `tauri-action`은 쓰지 않음. 이름은 `tauri-apps/tauri-action`, 최신 태그 `action-v1.0.1`(확인, GitHub API와 그 태그의 `action.yml`). `tauri build`와 `gh release`로 충분해 1단계에서는 넣지 않음. 릴리스 단계에서 `latest.json`을 만들 때 다시 고름

| 액션 | 판 | 고정한 커밋 |
| --- | --- | --- |
| `actions/checkout` | v7.0.1 | `3d3c42e5aac5ba805825da76410c181273ba90b1` |
| `actions/setup-node` | v7.2.0 | `8fccf151e3ba8038c300f83b40c8fd1e94f9c5ce` |
| `actions/upload-artifact` | v7.0.2 | `cf430e030ddbb5b0abf93d22962f4752f3646cd9` |
| `actions/download-artifact` | v8.0.2 | `9000827ccba6bdab643e8b6fd33ac0654aef8333` |

- 판과 커밋은 2026-12-19에 GitHub API(각 저장소의 릴리스와 태그)에서 읽음

### 수동 실행 결과

- 1회째 [50475417626](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50475417626)(`099ffb1`): macOS 성공, Windows 실패. `tauri-build`가 `src-tauri/icons/icon.ico`를 찾지 못함 → `17f51ca`에서 `icon.ico`를 넣음
- 2회째 [50475985657](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50475985657)(`17f51ca`): 두 운영체제 모두 성공. macOS 7분 2초, Windows 4분 38초
- `Hossam Viewer_0.1.0_aarch64.dmg` 6,257,396바이트(산출물 zip 6,218,172바이트)
- `Hossam Viewer_0.1.0_x64-setup.exe` 5,921,997바이트(산출물 zip 5,904,661바이트)
- 3회째 [50489679523](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50489679523)(작업 가지 `c340b1f`, 2단계): 두 운영체제 모두 성공
- 4회째 [50491588514](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50491588514)(main `8eec849`, 2단계): 두 운영체제 모두 성공. macOS 6분 42초, Windows 5분 20초
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,358,056바이트(산출물 zip 6,318,799바이트)
  - `Hossam Viewer_0.1.0_x64-setup.exe` 5,995,358바이트(산출물 zip 5,978,046바이트)
- 태그 실행(`release` 작업)은 태그를 올리지 않아 아직 돌려 보지 못함

### 산출물

- `bundle.targets`는 `app`으로만 둠(로컬에서 dmg 스크립트가 Finder 창을 띄울 수 있어 뺌). Actions는 `--bundles`로 dmg·NSIS를 고름. 아래 업데이터용 산출물은 릴리스 단계에서 더함
- macOS: `.dmg`(설치용), `.app.tar.gz`와 `.app.tar.gz.sig`(업데이터용, 확인 https://v2.tauri.app/plugin/updater/)
- Windows: NSIS 설치 프로그램 `-setup.exe`와 `.sig`. MSI는 1차에 만들지 않음(업데이터는 둘 중 하나면 됨, 같은 문서)
- `latest.json`: 업데이터가 읽는 판·주소·서명 목록. 릴리스에 함께 붙임
- 파일마다 `.sha256`을 함께 붙임(SoriAmp 관례)
- WebView2: 설치 프로그램 기본값 `downloadBootstrapper`를 씀. 설치 파일 크기 0MB 증가, 런타임이 없을 때만 받음. Windows 10(2018년 4월 판 이후)과 11은 운영체제에 들어 있음(확인, https://v2.tauri.app/distribute/windows-installer/ 원문). 오프라인 설치(약 127MB 증가)는 쓰지 않음

### 업데이터와 서명 키

- 업데이터는 서명된 산출물만 설치함. 키는 `tauri signer generate`로 만들고, 공개 키는 `tauri.conf.json`에, 개인 키는 빌드 환경 변수 `TAURI_SIGNING_PRIVATE_KEY`(암호는 `TAURI_SIGNING_PRIVATE_KEY_PASSWORD`)로 줌(확인, 업데이터 문서)
- 개인 키를 잃으면 이미 설치한 사용자에게 다시는 업데이트를 보낼 수 없음(확인, 같은 문서). 주인이 안전한 곳에 사본을 둠
- 개인 키와 암호는 저장소에 커밋하지 않고 GitHub 저장소 비밀값으로만 둠. 키를 만들고 비밀값을 넣는 일은 주인 승인이 필요함(바깥 서비스에 비밀을 올림)
- 확인 주소: `https://github.com/leekh4232/hossam-viewer-for-desktop/releases/download/updater/latest.json`(0.3.0부터). 0.2.0은 `releases/latest/download/latest.json`을 봄
- 릴리스 워크플로(`build.yml`의 release 작업): 버전 릴리스에 설치 파일 셋만 올리고, `latest.json`과 업데이트 파일 둘은 사전 릴리스 `updater`에 `--clobber`로 올린 뒤 지난 판의 파일을 뺌. `latest.json`의 macOS·포터블 주소는 `updater`, Windows 설치판 주소는 버전 릴리스의 `setup.exe`를 가리킴
- 앱 동작: 하루 한 번 확인하고, 새 판이면 묻고, 허락하면 받아 설치하고 다시 시작함(기존 앱 관례)
- 이 서명은 Apple 공증·Windows 코드 서명과 별개임. 공증 없이도 업데이트는 되지만 처음 설치 때 경고는 남음

### 지원 운영체제

- macOS: Tauri 기본 하한은 10.13(확인, https://v2.tauri.app/distribute/macos-application-bundle/ 원문). 실제 하한은 웹뷰 기능(`getCoalescedEvents` 등 Safari 18.2 이후 WebKit)에 따라 더 올라감. macOS 판별로 WKWebView가 어느 WebKit을 쓰는지는 확인 필요. 기술 검증은 macOS 27.2.1 한 대에서만 해 하한을 정할 근거가 아직 없음. `minimumSystemVersion` 값은 `DESIGN.md` 「정해지지 않은 것」
- macOS는 Apple 실리콘만 지원함. Intel 맥은 지원하지 않음(주인 결정 2026-12-19)
- Windows: Windows 11 x64 이상만 지원함(주인 결정 2026-12-20, 앞서는 Windows 10 1803 이후였음). WebView2가 들어 있음(위 문서)
  - 설치 파일: `src-tauri/windows/hooks.nsh`의 `NSIS_HOOK_PREINSTALL`이 `${AtLeastBuild} 22000`(NSIS `WinVer.nsh`)이 아니면 알림(조용한 설치 `/S`는 콘솔에 씀) 뒤 `Abort`. Tauri 설치 훅(https://v2.tauri.app/distribute/windows-installer/#extending-the-installer)의 이 훅은 「파일 복사, 레지스트리 값, 바로 가기 전」에 불림. 멈추는 방법은 Tauri 문서에 없어, `tauri-cli-v2.13.1`의 `installer.nsi`가 내려받기 거부 때 쓰는 방식(`${Silent}`이면 `WriteErrorToConsole`, 아니면 `MessageBox`, 그 뒤 `Abort`)을 따름
  - 자동 업데이트: 업데이터는 새 setup.exe를 `/P`(passive, 기본)나 `/S`와 `/UPDATE`로 부름(`tauri-plugin-updater` 2.14.1 `config.rs`·`updater.rs`). Windows 11에서는 검사를 그냥 지나감
  - 한계: 검사는 설치 섹션 맨 앞이라 설치 화면(라이선스, 폴더 등)을 다 지난 뒤에 멈춤. 그 앞의 WebView2 설치 섹션(`webview2.nsh`)과 재설치 화면의 「지우고 설치」가 먼저 돌 수 있음(코드 읽기). 첫 화면 전에 막는 방법(`.onGUIInit`)은 Tauri 문서에 없어 쓰지 않음. Windows 10 기기가 없어 막는 동작은 실행으로 확인하지 못함
  - 포터블판과 앱 시작은 버전을 막지 않음(주인 결정)
- Windows는 x64만 만듦. ARM64 Windows에서는 x64 에뮬레이션으로 씀(주인 결정 2026-12-19, `DESIGN.md` 「정해진 것」 13번)
- 1단계 Windows 확인(4팀 봇이 주인 승인 범위 안에서 확인해 보고한 값. Windows 11 ARM64 Parallels 위 x64 에뮬레이션 값임)
  - 설치 3초, 실행 3회 정상, SmartScreen 경고는 명령줄 설치라 나오지 않음
  - 「파일 열기」 단추 오른쪽에 ▲▼ 칸이 보임 → 2단계에서 CSS를 고침(`upstream/UPSTREAM.json` patches). 2단계 Windows 확인에서 칸이 사라진 것을 확인함(「2단계 결과」 「Windows 확인」 이하)
  - 실행 인자로 PDF가 열리지 않음 → 2단계에 실행 인자와 한 번만 실행을 넣음
  - 주인이 열기·판서·저장을 해 보고 「해 봤어. 잘 돼.」라고 함. 저장 뒤 다시 열어 판서가 남는지는 1단계에서 확인되지 않음 → 2단계 Windows 확인에서 주인이 확인함(선이 남음)
  - 메모리(앱 1개와 msedgewebview2 6개 합): 빈 창 작업 집합 431.1MB·개인 메모리 176.1MB, 46쪽 PDF 613.4MB·277.1MB
  - 제거 뒤 `%LOCALAPPDATA%\kr.hossam.viewer.desktop\EBWebView`(80.6MB)와 빈 레지스트리 키가 남음
- Linux: 1차에서 만들지 않음(지시에 없음)

## 기술 검증

- 기술 검증 워커가 2026-12-19에 이 Mac에서 함. 커밋 `c61cf4b`. 아래는 그 보고를 옮긴 것이고 이 판을 쓰면서 다시 실행하지 않음

### 결론

- 100MB대 PDF는 mupdf.js 그대로 열기·판서·저장이 모두 되고 빠름
- 400MB대 PDF는 열기·판서는 되지만 저장이 실패함
- 메모리는 문서를 닫거나 바꿔도 줄지 않고, 저장하면 두 배쯤 늘어남
- 주인 결정: 「mupdf.js 유지 + 저장 대책」. 바뀐 부분만 덧붙여 저장하기와 문서를 닫을 때 엔진 다시 띄우기를 2단계에 넣음. 풀리는지는 2단계에서 따로 검증하고(다시 승인받음), 풀리지 않으면 크기 상한 안내로 돌아감

### 승인 범위와 누적 횟수

- 대상: 이 Mac 한 대(macOS 27.2.1 arm64). Windows는 하지 않음
- 로컬 빌드: 2/3회. 2회 모두 릴리스 `tauri build` 성공
- 앱 실행과 화면 확인: 2/3회. 크기·메모리 실측은 이 2회 안에서 함께 함
- TypeScript 타입 검사: 3/3회. 모두 통과
- Rust 검사 묶음: 2/3회. 1회째 `fmt --check` 차이 2곳을 `cargo fmt`로 맞춤, `clippy` 경고 없음. 2회째 모두 통과
- 단위 시험: 0회. 이 저장소에 아직 시험이 없음
- 남은 횟수는 기술 검증 승인 범위 안의 것임. 2단계의 저장 대책 검증은 새로 승인받음

### 시험 PDF

- `hossam-pdf-viewer` 저장소에는 PDF 파일이 없어, 저장소 밖 임시 폴더에 만든 합성 PDF를 씀
- `squares.pdf`(1,186바이트, 2쪽), `booklet.pdf`(36,957바이트, 12쪽): 원본 `test/fixtures.ts`로 만듦
- `big-126mb.pdf`(126,423,170바이트, 200쪽), `big-410mb.pdf`(415,551,404바이트, 450쪽): 쪽마다 서로 다른 1240×1754 JPEG 한 장과 글 한 줄
- 저장 시험은 모두 사본으로 함. 실제 교안 PDF는 쓰지 않아 구성이 달라 값이 다를 수 있음

### 첫 쪽 시간

- 뷰어 `open()`을 부른 때부터 새 `canvas`가 생길 때까지
- squares 54ms, booklet 51ms, big-126mb 281ms(파일 읽기 77ms), big-410mb 541ms·609ms(읽기 226ms·202ms)

### 열기·판서·저장

- 합성 펜 입력(`PointerEvent`, `pointerType: "pen"`): squares 저장 7ms, big-126mb 200쪽 저장 239ms. 둘 다 다시 열어 Ink 주석 1개를 확인함
- 실제 입력(마우스 끌기 1회): booklet에 선이 그려지고 저장 뒤 다시 열어 Ink 1개를 확인함
- big-410mb: 선은 그려지나 저장이 2회 모두 실패함. 뷰어는 「저장하지 못했습니다」를 띄움. 작업자 오류는 `Error: realloc (551620174 bytes) failed`. mupdf-wasm 2GB 상한 때문이라는 것은 추정
- 지금 저장 방식(사본에 옮겨 심고 전체 저장)은 WASM 안에 파일이 여러 벌 올라감(검증 워커 판단)
- 저장 실패 뒤 다음 열기가 「저장하지 않은 변경」 창에서 멈춰 시간 초과로 넘어감

### 메모리

- 방법: 2초마다 `footprint -p`(phys_footprint)와 `ps` RSS. 앱 프로세스와 앱이 띄운 `com.apple.WebKit.WebContent`·`GPU`·`Networking` 4개의 합. 같은 때 다른 앱의 WebKit 프로세스가 섞였을 수 있음
- 빈 창 하나: 174MB, 167MB(앱 56, WebContent 94, GPU 18, Networking 7)
- 작은 문서: 279MB
- big-126mb 연 뒤: 689MB(WebContent 491, 앱 164). 쪽 이동 중 최대 785MB
- big-126mb 저장 뒤: 1,297MB. 다시 연 뒤: 1,424MB
- big-410mb를 처음부터 연 뒤: 1,623MB(WebContent 1,129, 앱 468)
- big-410mb 저장 시도 뒤: 3.3GB. 전체 최고 3.8GB
- 문서를 닫거나 바꿔도 WebContent가 줄지 않음. 작업자의 WASM 메모리가 한번 늘면 줄지 않기 때문으로 추정함
- 앱(Rust) 프로세스는 읽고 쓴 파일 크기만큼 늘었다가 한 실행에서는 168MB로 줄어듦

### 크기

- `.app` 7.70MiB(디스크 7,892KB), 실행 파일 8,041,008바이트, zip 6,161,562바이트
- 웹 자산이 실행 파일 안에 압축되어 들어가 mupdf wasm의 몫은 따로 재지 못함
- dmg는 만들지 않아 크기를 모름

### 웹뷰 차이

- 있음: 모듈 워커, WASM과 CSP `'wasm-unsafe-eval'`, `OffscreenCanvas`, `createImageBitmap`, `getCoalescedEvents`, popover
- 없음: File System Access API(어댑터로 대신함), `queryLocalFonts`, Translator, Keyboard Lock, `getAsFileSystemHandle`
- 합성 이벤트에서는 `setPointerCapture`가 `NotFoundError`를 냄. 실제 입력에서는 나지 않음. 시험 코드만 감쌈

### 확인하지 못한 것

- 실제 펜(태블릿·Apple Pencil) 입력. 실제 입력은 마우스 끌기 1회뿐
- Windows 빌드·실행 전부
- 410MB를 저장한 뒤 다시 열기, 126MB를 처음부터 연 메모리, 두 번째 창의 메모리
- dmg 크기, 실행 파일 안 wasm 몫, 인쇄, 글꼴, 끌어 놓기, 최근 문서, 개발 빌드
- 실제 교안 PDF

## 2단계 결과

### 상태

- 묶음 1~4의 코드를 넣음: 파일 명령 좁히기, 문서 창과 열기 경로, 큰 파일 대책, 설정·최근 문서·서명·임시 보관·글꼴·전체 화면·인쇄
- 「옮기지 못함」(번역)은 단추를 숨김. 「환경 설정」 메뉴도 숨김(7단계)
- 저장한 뒤에는 실행 취소 기록이 저장 때부터 다시 시작함. 바뀐 부분만 덧붙인 뒤 문서를 다시 열기 때문임. 원본과 다른 동작임
- 다른 이름으로 저장하거나 파일 전체로 저장한 뒤에는 다음 제자리 저장도 파일 전체로 씀(큰 파일에서는 실패할 수 있음)
- 임시 보관(변경 10초 뒤)은 원본처럼 문서 전체를 복사함. 400MB대에서 메모리를 얼마나 쓰는지는 재지 않음

### 승인 범위와 누적 횟수

- 대상: 이 Mac 한 대(macOS 27.2.1 arm64). 2단계 전체에서 합쳐 셈
- TypeScript 타입 검사: 2/3회. 1회째 시험 코드 타입 오류 4건을 고침, 2회째 통과
- Rust 검사 묶음: 4회(3회 + 예외 승인 1회). 1~3회째는 `cargo fmt --check`와 `clippy --all-targets --features test-driver`. 1회째 형식 차이와 `generate_context` 매크로 실패(`dist` 없음), 2·3회째 통과. 3회째 뒤 `docs.rs`·`store.rs`를 고침(`docs::moved`). 4회째(`cargo fmt --check`, `cargo clippy --locked -- -D warnings`)는 고친 코드에서 통과
- 단위 시험(`node --test`): 4회(3회 + 예외 승인 1회). 1·2회째는 1개 실패(같은 문서에서 덧붙임 저장을 거듭하면 문서 상태가 바뀜) → 저장 뒤 다시 열기로 고치고 시험을 다시 씀. 3회째는 출력을 걸러 보는 방식이 틀려 결과를 남기지 못함. 4회째 6개 모두 통과(출력 전체를 파일에 남겨 읽음)
- 예외 승인(주인, 2026-12-19 22시대 채팅 선택 창): 이 Mac에서 단위 시험 1회와 Rust 검사 1회만 더 돌리고, 둘 다 통과하면 main에 올림
- 로컬 빌드(`HV_TEST=1 tauri build --features test-driver --bundles app`): 2/3회. 모두 성공, `.app` 7.93MiB
- 앱 실행·화면 확인: 2/3회
  - 1회째: 문서를 닫은 창에서 최근 문서를 누르면 다시 열리지 않음 → 고침(닫은 뒤 읽던 자리를 저장할 때 그 창이 다시 문서 창으로 표시되던 결함)
  - 2회째: 계획한 단계가 모두 통과함(아래 「앱 실행 결과」)
  - 1회째에 `screencapture`로 찍은 화면에 바탕화면 전체가 찍혀 지웠고, 그 뒤로는 찍지 않음. 단추 모양은 화면으로 확인하지 못함
- 큰 파일 저장·메모리 검증: 1/3회
- GitHub Actions `workflow_dispatch`: 2/3회. 1회째는 작업 가지 `c340b1f`, 2회째는 main `8eec849`([50491588514](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50491588514), 두 운영체제 성공, setup.exe 5,995,358바이트)
  - [50489679523](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50489679523): macOS 5분 59초, Windows 7분 10초 모두 성공. Windows 빌드 로그에 경고 없음
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,358,059바이트(산출물 zip 6,318,805바이트)
  - `Hossam Viewer_0.1.0_x64-setup.exe` 5,994,984바이트(산출물 zip 5,977,675바이트)

### 앱 실행 결과

- 자동 실행(`src/test/driver.ts`)이 합성 클릭과 합성 펜 입력으로 함. 실제 마우스·펜 입력이 아님
- 실행 인자로 연 PDF가 창 `doc-1`에 열림(12쪽, 204ms)
- 펜 판서 뒤 「저장」: 「booklet.pdf」에 저장했습니다(51ms)
- 문서 닫기 → 빈 화면에 최근 문서가 나옴 → 누르면 같은 창에 다시 열림
- 한 번만 실행: 같은 PDF로 두 번째 실행 → 창이 늘지 않고 그 창이 앞으로 옴. 다른 PDF로 두 번째 실행 → 새 창 `doc-2`. 두 번째 실행은 종료 코드 0으로 끝남
- 이미 연 PDF를 다시 고르면 새 창 없이 그 창이 앞으로 옴
- 전체 화면 단추: 켜면 창 전체 화면·`fullscreenElement`·단추 상태가 모두 켜지고, 끄면 모두 꺼짐
- 글꼴: 1,021개, `AppleSDGothicNeo-Regular` 55,323,000바이트를 읽음
- 같은 파일에 두 번째 판서·저장도 성공함
- 저장된 파일을 mupdf로 따로 열어 봄: 원본 36,957바이트가 그대로 앞에 있고 40,601바이트가 됨. 1쪽과 2쪽에 Ink 주석이 하나씩 있음
- 하지 않음: 실제 끌어다 놓기(합성할 수 없음), 「다음으로 열기」, 인쇄(시트를 자동으로 닫을 수 없음), 닫기 확인 창, 서명, 내려받기 저장

### 큰 파일

- 방법: 기술 검증과 같은 `sample.sh`(2초마다 footprint와 RSS, 앱과 앱이 띄운 WebKit 프로세스 합), 각 구간 끝 값. 합성 펜으로 1쪽에 한 획
- 126MB(200쪽): 첫 쪽 368ms, 저장 204ms 성공. 다시 열어 Ink 1개, 원본 바이트가 앞에 그대로 있고 1,824바이트가 붙음
- 410MB(450쪽): 첫 쪽 509ms, 저장 629ms 성공. 문서 닫기 뒤 최근 문서로 다시 열어(568ms) Ink 1개, 1,830바이트가 붙음

| 구간 | 2단계 footprint 합 | 기술 검증 |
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

### Windows 확인

- 4팀 봇(알바생)이 주인 승인 범위 안에서 확인해 보고한 값과 주인이 직접 확인한 결과(2026-12-19 23시대)
- 대상: Windows 11 Pro 26H2 빌드 26300, ARM64, Parallels, 화면 배율 200%. x64 앱은 에뮬레이션으로 돎
- 설치 파일: Actions 50491588514의 `Hossam Viewer_0.1.0_x64-setup.exe` 5,995,358바이트, SHA256 `3B4A807A604C51E065604230E53BC28CADF6FC3703FA5831DD33F96878EE8A03`, 서명 없음
- 쓴 횟수: 설치 1/1, 앱 실행 1/3, 메모리 측정 1/1, 제거 1/1
  - 첫 설치 명령은 경로를 잘못 적어 설치 프로그램이 시작되지 않았고, 설치 프로그램이 실제로 돈 것은 1회

### Windows 설치와 파일 연결

- 조용한 설치(`/S`) 종료 코드 0, 4초, 경고나 창 없음. WebView2 런타임을 새로 받지 않음
- 설치 경로 `%LOCALAPPDATA%\Hossam Viewer`(사용자 단위), `hossam-viewer.exe` 8,219,648바이트, `uninstall.exe` 81,063바이트
- 시작 메뉴 바로가기 `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Hossam Viewer.lnk`, 바탕화면 바로가기 없음
- 제거 정보 `HKCU\Software\Microsoft\Windows\CurrentVersion\Uninstall\Hossam Viewer`(DisplayVersion 0.1.0)
- `.pdf` 기본 프로그램이 바뀌지 않음: 설치 전과 뒤 모두 `ChromePDF`(`UserChoiceLatest\ProgId`). `assoc .pdf`도 전후 모두 `Acrobat.Document.DC`
- `HKLM\Software\Classes\.pdf`와 그 `OpenWithProgids`, `HKCU\...\FileExts\.pdf\OpenWithProgids`는 전후 같음
- 새로 생긴 것
  - `HKCU\Software\Classes\.pdf\OpenWithProgids`의 `HossamViewer.pdf`(빈 문자열)
  - `HKCU\Software\Classes\HossamViewer.pdf`: 기본값 `PDF`, `DefaultIcon`, `shell\open\command` = `"...\hossam-viewer.exe" "%1"`
  - `HKCU\Software\hossam\Hossam Viewer`: 기본값은 설치 경로
- 생기지 않은 것: `HKCU\Software\Classes\Applications\hossam-viewer.exe`, `RegisteredApplications`
- `FileExts\.pdf\OpenWithList`의 `e=hossam-viewer.exe`는 설치 전부터 있었음(1단계 때 남은 것으로 보임, 전후 변화 없음)
- 「다음으로 열기」 메뉴는 화면에서 열어 보지 않음(레지스트리 조회만)

### Windows 실행과 열기

- 창 수는 제목이 있는 최상위 창으로 셈. 13×13 크기의 숨은 창 `kr.hossam.viewer.desktop-siw`(한 번만 실행용으로 보임)는 뺌
- 인자 없이 띄움: 창 1개, 제목 「Hossam Viewer」. 첫 화면에 「Hossam PDF Viewer / 열린 문서 없음」, 전체 화면 단추, 「PDF를 여기에 끌어다 놓으세요」, 「파일 열기」 단추
- 「파일 열기」 단추 오른쪽 ▲▼ 칸: 없음(1단계 때 보이던 칸이 사라짐)
- `hossam-viewer.exe "a.pdf"`: 종료 코드 0, 첫 화면 창(같은 창 핸들)에 열림, 창 1개. 「a.pdf / 1 / 3쪽」, 썸네일 3장, 첫 쪽이 그려짐
- 같은 `a.pdf`로 다시 부름: 종료 코드 0, 창 1개 그대로, 그 창이 앞쪽
- `b.pdf`로 부름: 종료 코드 0, 새 창이 떠서 2개. 「b.pdf / 1 / 2쪽」, 첫 쪽이 그려짐
- `hossam-viewer.exe` 프로세스는 끝까지 1개(같은 PID)
- 두 창에 `WM_CLOSE`를 보내 닫음. 판서가 없어 닫기 확인 창 없이 닫혔고 앱과 WebView2 프로세스가 모두 0개가 됨
- 창 캡처는 `PrintWindow`로 앱 창만 찍음(4장)

### Windows 메모리

- 1회, 프로세스 7개 합, 에뮬레이션 값

| 시점 | 작업 집합 | 개인 메모리 |
| --- | --- | --- |
| 빈 창 | 424.4MB | 128.8MB |
| a.pdf(3쪽, 86,894바이트) 연 상태 | 705.9MB | 386.4MB |
| 1단계 빈 창 | 431.1MB | 176.1MB |
| 1단계 46쪽 PDF 연 상태 | 613.4MB | 277.1MB |

- 늘어난 것은 주로 WebView2 렌더러 두 개(작업 집합 122 → 239MB, 74 → 219MB)
- 문서와 시점이 달라 1단계 값과 바로 견주기는 어려움. 3쪽 PDF에서 개인 메모리가 257.6MB 늘어난 원인은 확인하지 못함

### Windows 주인 직접 확인

- 펜 판서 → 저장 → 닫고 다시 열기: 선이 남아 있음(1단계에서 확인되지 않던 항목)
- 끌어 놓기: 끌어 놓은 파일이 열리고 「저장」이 같은 파일에 됨
- 인쇄: 인쇄 창이 뜸(실제 인쇄는 하지 않음)
- 닫기 확인 창: 저장하지 않고 닫으면 저장할지 묻는 창이 뜨고 고른 대로 동작함
- 파일로 본 흔적: `a.pdf` 86,894 → 89,392바이트, `b.pdf` 84,692 → 89,671바이트
- 앱 자료: `%APPDATA%\kr.hossam.viewer.desktop\store`에 `bookmarks.json` 2바이트, `recent.json` 500바이트, `settings.json` 392바이트. `%LOCALAPPDATA%\kr.hossam.viewer.desktop\EBWebView` 파일 206개 19.78MB

### Windows 제거

- `uninstall.exe /S` 종료 코드 0. 제거 전에 앱과 WebView2 프로세스는 떠 있지 않았음
- 제거 프로그램이 지운 것: 설치 폴더, 시작 메뉴 바로가기, 제거 정보 키, `HKCU\Software\Classes\HossamViewer.pdf` 키, `HKCU\Software\Classes\.pdf\OpenWithProgids`의 `HossamViewer.pdf` 값
- 제거 프로그램이 남긴 것
  - `HKCU\Software\Classes\.pdf` 키와 그 아래 빈 `OpenWithProgids` 키(설치 때 만든 키 두 개)
  - `HKCU\Software\hossam\Hossam Viewer` 키(기본값에 설치 경로)
  - 앱 자료 폴더 두 곳(`%APPDATA%`와 `%LOCALAPPDATA%`의 `kr.hossam.viewer.desktop`)
- 남은 것과 `%TEMP%\hvd-win2`는 주인 승인(「모두 지움」)으로 지웠고 9곳 모두 없음으로 확인함. `.pdf` 기본 프로그램은 정리 뒤에도 `ChromePDF` 그대로
- 지우지 않은 탐색기 기록: `FileExts\.pdf\OpenWithList`의 `e=hossam-viewer.exe`(1단계 때 생긴 것), `MuiCache`의 이 앱 값 두 개(`FriendlyAppName`, `ApplicationCompany`, 언제 생겼는지 모름)

### 확인하지 못한 것

- Windows: 「다음으로 열기」 메뉴를 화면에서 열어 보지 않음, 최근 문서 목록 화면은 확인하지 않음
- Windows: 창 왼쪽 가장자리에 폭 12픽셀쯤의 검은 띠가 캡처에 찍힘. 캡처 방식 탓인지 실제 화면에도 있는지는 확인하지 못함
- Windows: 3쪽 PDF를 연 상태의 개인 메모리가 386.4MB로 1단계 46쪽 PDF(277.1MB)보다 높음. 원인은 확인하지 못함(에뮬레이션 값)
- Windows: 문서 창의 OS 창 제목이 모두 「Hossam Viewer」라 작업 표시줄이나 Alt+Tab에서 구별하기 어려울 수 있음
- Windows: x64 실기기(에뮬레이션이 아닌 값)
- 실제 펜 입력, 서명, 임시 보관 되살리기, macOS의 인쇄와 닫기 확인 창, macOS의 단추 모양, 클립보드 그림 쓰기
- 실제 교안 PDF

## 메뉴바 결과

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

### 승인 범위와 누적 횟수

- 대상: 이 Mac 한 대(macOS 27.2.1 arm64). 이 단계 것만 셈(2단계 남은 횟수는 이어 쓰지 않음)
- TypeScript 타입 검사: 3/3회. 1회째는 이 작업공간에 `node_modules`가 없어 `tsc`를 찾지 못함(검사가 돌지 않음, `npm ci` 뒤 다시 함). 2·3회째 통과. 3회째는 마지막 코드
- Rust 검사(`cargo fmt --check`, `cargo clippy --all-targets --features test-driver -- -D warnings`): 2/3회. 1회째 `unused_mut` 경고 1건 → 고침, 2회째 마지막 코드에서 통과
- 단위 시험(`node --test`): 2/3회. 모두 6개 통과. 2회째는 마지막 코드
- 로컬 빌드(`HV_TEST=1 tauri build --features test-driver --bundles app`): 1/3회. 성공, 경고 없음, `.app` 7.96MiB
- 앱 실행: 2/3회. 자동 실행 기록으로만 봄. 화면 캡처·접근성 권한은 쓰지 않음
- GitHub Actions `workflow_dispatch`: 1/3회. main `2269a86`, [50500644947](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50500644947) 두 운영체제 성공(macOS 3분 50초, Windows 5분 10초). Windows 빌드 로그에 경고 없음
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,393,483바이트(산출물 zip 6,354,426바이트)
  - `Hossam Viewer_0.1.0_x64-setup.exe` 6,034,003바이트(산출물 zip 6,016,694바이트), SHA256 `2520CBF453EADA4CD773CFD15217BB343B453326E072B151FAFB918D85363F9C`

### 앱 실행 결과

- 메뉴 항목은 `test_menu_click`으로 앱이 누름을 처리하는 함수를 직접 부름. 메뉴 막대를 실제로 누른 것도, 실제 단축키를 누른 것도 아님
- 메뉴 구조(macOS): Hossam Viewer·파일·편집·보기·이동·도구·윈도우·도움말 8개. 항목 글은 `DESIGN.md` 「구성」과 같음
- 창 제목: 연 문서 `booklet.pdf`, 문서 닫기 뒤 `Hossam Viewer`, 최근 문서로 다시 연 뒤 `booklet.pdf`
- 최근 문서: 처음 `booklet.pdf` 하나 → 두 번째 문서를 연 뒤 `squares.pdf`, `booklet.pdf` 순서
- 열린 문서: `booklet.pdf`(doc-1), `squares.pdf`(doc-2). doc-1 문서를 닫은 뒤 `Hossam Viewer`(doc-1). `window:doc-1`을 누르면 doc-1에 초점
- 이동: 다음 쪽 2/12, 마지막 쪽 12/12, 첫 쪽 1/12, 첫 쪽에서 이전 쪽은 1/12 그대로
- 보기: 확대 쪽 폭 1,019 → 1,190px, 축소 992px, 쪽 맞춤 517px. 사이드바 껐다 켬. 찾기 칸 열림
- 도구: 형광펜·붙임 메모·펜을 고르면 메모·펜 모드가 켜지고 그 도구가 눌림
- 실행 취소·다시 실행: 펜 획 뒤 실행 취소로 「변경됨」이 꺼지고 다시 실행으로 켜짐. 글 칸에서는 그 칸 입력이 되돌아감(`execCommand('undo')`, `abc` → 빈 칸)
- 저장: 메뉴 저장으로 「변경됨」이 꺼짐
- 문서 닫기: 저장한 문서는 빈 화면으로 감. 저장하지 않은 문서는 원본처럼 물음 창이 떠 문서가 남음. 물음 창이 떠 있는 동안 메뉴 저장은 아무 일도 하지 않음(⌘S와 같음)
- 발표: 켜면 발표·전체 화면, 다시 누르면 둘 다 꺼짐. 전체 화면도 켜고 끔
- 종료: 두 창이 닫히고 앱이 종료 코드 0으로 끝남
- 하지 않음: 열기·다른 이름으로 저장·인쇄(운영체제 창을 자동으로 닫을 수 없음), 도움말 주소 열기(브라우저가 뜸), 정보 창, 문서가 없는 창에서 문서 항목이 아무 일도 하지 않는지, 실제 단축키와 겹침 막기, Windows 전체 화면 메뉴 줄 숨김

### 앱 자료

- 앱 실행이 남긴 앱 자료 폴더는 그대로 둠: `~/Library/Application Support/kr.hossam.viewer.desktop`, `~/Library/Caches/kr.hossam.viewer.desktop`, `~/Library/WebKit/kr.hossam.viewer.desktop`(그리고 `~/Library/Preferences/kr.hossam.viewer.desktop.plist`)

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

- 확인(코드): 2단계·메뉴바 판에서 새 창을 만드는 자리는 `docs::new_window`이고, 부르는 곳은 셋임
  - 메뉴 「최근 문서」 항목: `menu::clicked`(메뉴 이벤트 처리기) → `menu::act` → `docs::open` → `new_window`
  - 앱의 「파일 열기」 단추·메뉴 「열기」·첫 화면의 최근 문서: 페이지 → `open_document`(동기 명령, `async` 아님) → `docs::open` → `new_window`
  - 실행 중에 다시 실행: 한 번만 실행 플러그인 콜백 → `open_all` → `new_window`. Windows는 이 콜백을 숨은 창의 `WM_COPYDATA` 처리 안에서 부름(확인, `tauri-plugin-single-instance-2.5.5/src/platform_impl/windows.rs` 197~224줄)
  - macOS 끌어 놓기: 창 이벤트 처리기(`on_window_event`) → `open_all` → `new_window`. Windows는 Tauri 끌어 놓기를 꺼서 이 길이 없음(뷰어가 그 창에서 엶)
- 확인(문서): Tauri 소스의 `WebviewWindowBuilder::new` 「Known issues」에 「On Windows, this function deadlocks when used in a synchronous command and event handlers」, 「You should use `async` commands and separate threads when creating windows」가 있음(`tauri-2.13.1/src/webview/webview_window.rs` 56~59줄, wry 이슈 583). 공식 문서에 「Commands without the async keyword are executed on the main thread unless defined with #[tauri::command(async)]」가 있음(https://v2.tauri.app/develop/calling-rust/ 「Async Commands」)
- 확인(Windows 재현, 4팀 봇, 메뉴바 판 `382271d`): 메뉴 명령(`WM_COMMAND`)으로 「최근 문서」의 둘째 문서를 열면 자식 창이 없는 새 창이 생기고 앱의 모든 창이 응답 없음이 됨. 2분 넘게 풀리지 않았고 CPU 시간이 늘지 않음. 최근 문서 기록에는 남음. 위 「메뉴 이벤트 처리기 안에서 창 만들기」와 맞음
- 추정: 주인이 본 빈 창(앱은 멈추지 않음, `WRY_WEBVIEW`는 있으나 그리는 WebView2 창이 붙지 않음, 「열린 문서」에 없음, 최근 문서 기록에만 남음)은 동기 명령 `open_document` 안에서 창을 만든 경우로 봄. 최근 문서 기록(`remember`)은 창 만들기 전에 하고, 「열린 문서」와 메뉴 고치기는 창 만들기가 끝난 뒤에 하므로 창 만들기가 끝나지 않으면 그 모습이 됨. 앱 전체가 멈추지 않은 까닭은 확인하지 못함
- 추정: 공유 폴더(UNC) 경로는 원인이 아닌 것으로 봄. 창 주소에는 최근 문서 id만 들어가고(`viewer.html?recent=<id>`), 창 label은 `doc-<번호>`여서 경로가 창 만들기에 닿지 않음. 경로는 `files::real`(canonicalize)이 `\\?\UNC\…` 꼴로 맞춘 뒤 파일 읽기와 최근 문서에만 씀. 공유 폴더 문서를 실제로 여는 것은 이 Mac에서 확인하지 못함
- 탭 설계가 피하는 방법: 창은 `setup`에서 한 번만 만듦(`lib.rs`). 모든 열기 경로는 줄에 넣고 이벤트를 보낼 뿐 창을 만들지 않음. 창이 없을 때(앱이 끝나는 도중 등)만 따로 만든 스레드에서 만듦(`docs::show`). 두 경우 모두 창 만들기 자체가 없어짐. 공유 폴더 문서도 같은 길로 탭에 열림

### 메모리

- 문서마다 창일 때 문서 하나가 더한 것: 창, 웹뷰 하나(macOS WebContent 프로세스 하나로 추정, Windows는 WebView2 렌더러 하나로 추정), 뷰어 화면 한 벌, PDF 작업자 하나(mupdf WASM 인스턴스 하나)
- 탭일 때 문서 하나가 더하는 것: 같은 출처 iframe 하나(같은 WebContent·렌더러 프로세스 안의 화면 한 벌과 JS 영역 하나), PDF 작업자 하나. 웹뷰 프로세스는 늘지 않을 것으로 추정함(이 Mac에서는 탭 셋까지 WebContent 하나로 확인함, 「탭 결과」 「메모리」)
- 창 화면이 더하는 것: `shell.js` 하나(묶은 크기는 「탭 결과」), 탭 줄 DOM

### 원본 고친 곳

- `upstream/pdf-viewer/src/viewer/main.ts`: 끌어 놓은 파일을 `window.openApart`가 있으면 그쪽으로 보냄(앱이 탭으로 엶). 다른 탭에 떨어진 파일을 이 뷰어가 열 수 있게 `window.viewerOpen`(= `openHandle`)을 둠. `UPSTREAM.json` patches에 적음

### 메뉴 수정 `1606b4c`

- 보존함. 「Windows는 창마다 메뉴」는 창이 하나라 메뉴도 하나가 됨. 창을 만들 때 그 창에 메뉴를 붙이는 방식(`WebviewWindowBuilder::menu`)을 그대로 둠. 앱 메뉴로 되돌리면 Windows에서 확인하지 않은 다른 길이 되기 때문임
- 「최근 문서가 비면 꺼짐」과 「Windows 최소화의 Ctrl+M 뗌」은 그대로 둠
- 「열린 문서」 항목 id가 `window:<label>`에서 `tab:<번호>`로 바뀜. 고르면 창 화면에 `show-tab` 이벤트를 보냄

## 탭 결과

### 승인 범위와 누적 횟수

- 대상: 이 Mac 한 대(macOS 27.2.1 arm64). 이 단계 것만 셈(메뉴바 단계 남은 횟수는 이어 쓰지 않음)
- TypeScript 타입 검사: 2/3회. 모두 통과. 2회째는 마지막 코드
- Rust 검사(`cargo fmt --check`, `cargo clippy --all-targets --features test-driver -- -D warnings`): 3/3회. 1회째는 `cargo`가 PATH에 없어 돌지 않음. 2회째 clippy 통과·형식 차이(→ `cargo fmt`). 3회째 마지막 코드에서 둘 다 통과
- 단위 시험(`node --test`): 1/3회. 6개 통과. 마지막 코드
- 로컬 빌드(`HV_TEST=1 tauri build --features test-driver --bundles app`): 1/3회. 성공, 경고 없음, `.app` 8.0M. 묶은 `shell.js` 122.2kb, `viewer.js` 240.4kb
- 앱 실행: 1/3회. 자동 실행 기록으로만 봄. 화면 캡처·접근성 권한은 쓰지 않음
- GitHub Actions `workflow_dispatch`: 1/3회. 작업 가지 `a7eb098`, [50559787648](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50559787648) 두 운영체제 성공(macOS 5분 0초, Windows 5분 19초), release 건너뜀. Windows용 `cfg` 코드의 컴파일과 clippy(`-D warnings`)가 처음 여기서 통과함
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,393,414바이트(산출물 zip 6,354,151바이트)
  - `Hossam Viewer_0.1.0_x64-setup.exe` 6,034,936바이트(산출물 zip 6,017,637바이트), SHA256 `BB8384AAAF3FD6A870195D93D253C2BD89E7CA2241BDAEADF5FA824EB5B34B5D`

### 앱 실행 결과

- 시험 PDF는 mupdf로 만든 합성 PDF 셋(12쪽, 5쪽, 3쪽). 메뉴 항목은 `test_menu_click`, 열기 대화상자는 `test_pick`, 끌어 놓기는 `test_drop`(앱이 받는 경로를 그대로 넘김)으로 흉내 냄. 실제 마우스·대화상자·끌어 놓기가 아님
- 문서 하나: 탭 줄 없음, iframe 1개, 창 제목 `alpha.pdf`, 창 `main` 1개
- 열기 대화상자 길로 둘째 문서: 같은 창에 탭 줄과 탭 2개, 둘째 탭이 보임. 메뉴 「열린 문서」가 탭 둘(`tab:1`, `tab:2`)
- 탭 전환 뒤 상태: 메뉴 「열린 문서」로 첫 탭에 돌아가니 쪽 3/12, 확대(쪽 폭 1,190px), 저장하지 않은 판서가 그대로임
- 이미 열린 문서 다시 열기: 열기 대화상자 길·메뉴 「최근 문서」·실행 중에 다시 실행·끌어 놓기 모두 새 탭 없이 그 탭으로 감
- 실행 중에 다시 실행: 새 문서는 셋째 탭, 종료 코드 0, 창은 `main` 하나
- 저장: 보이는 탭의 `alpha.pdf`에 저장(52ms). 파일 해시로 보니 `alpha.pdf`만 바뀌고(36,957 → 38,762바이트) 다른 두 파일은 그대로
- 전체 화면: 켜면 탭 줄이 숨고 끄면 다시 보임
- 탭 닫기: 판서가 있는 탭에서 메뉴 「문서 닫기」 → 원본 물음 창(「저장하지 않은 변경이 있습니다」)이 떠 탭이 남음 → 「저장하지 않고 닫기」로 탭이 닫힘(파일은 그대로). 판서 없는 탭의 ✕는 바로 닫힘. 탭이 하나 남자 탭 줄이 사라짐
- 마지막 문서 닫기: 첫 화면, 창 제목 「Hossam Viewer」. 첫 화면의 최근 문서를 누르면 같은 탭에 열림
- 메뉴 구조(macOS): 8개 메뉴 그대로. 「윈도우」에 최소화·확대/축소·열린 문서·윈도우 닫기
- 하지 않음: 창 닫기·끝내기의 닫기 확인 창(운영체제 창을 자동으로 닫을 수 없음), 인쇄, 최근 문서가 빈 상태(앱 자료를 비우지 않음), Windows에서 끌어 놓은 파일(경로 없는 핸들)을 새 탭에 열기, 실제 단축키

### 메모리

- 방법: 2초마다 `ps` RSS. 앱 프로세스와 실행 뒤 새로 생긴 WebKit 프로세스의 합. 2단계까지 쓴 footprint와 다른 값이라 바로 견주지 않음
- 잰 것: 탭이 셋이 될 때까지 WebKit 프로세스는 WebContent 하나, GPU 하나, Networking 하나로 늘지 않음
- 잰 것(RSS 합, WebContent): 탭 1개 469MB(261MB), 탭 2개 658MB(373MB), 탭 3개 764MB(459MB). 작은 합성 PDF에서 탭 하나가 약 100MB를 더함
- 잰 것: 전체 화면에 들어간 뒤 WebContent가 799MB가 되었고, 탭을 하나로 줄인 뒤에도 806MB로 남음. 닫은 탭의 메모리를 웹뷰가 언제 돌려주는지(쓰레기 수거, 할당기)는 확인하지 못함
- 추정: 문서마다 창이었다면 둘째 문서부터 WebContent 프로세스가 하나씩 더 생김. 이번 판에서는 생기지 않음. 문서마다 창 판의 같은 값은 이번에 재지 않아 몇 MB 줄었는지는 확인하지 못함

### 앱 자료

- 앱 실행이 남긴 것은 그대로 둠: `~/Library/Application Support/kr.hossam.viewer.desktop`(최근 문서에 시험 PDF 셋이 더해짐), `~/Library/Caches/kr.hossam.viewer.desktop`, `~/Library/WebKit/kr.hossam.viewer.desktop`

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
- 바꿔 열기(탭 꺼짐): 보이는 탭의 `viewerClose()`(원본 `closeDocument`가 닫았는지 돌려줌)가 참이면 그 탭에 새 뷰어를 불러옴. 닫는 동안 뷰어가 「문서 없음」을 알려도 탭을 지우지 않게 `next` 표시를 둠
- 창 닫기: `onCloseRequested`가 탭 차례대로 뷰어의 `viewerLeave(asking)`를 부름(원본 `Saver.leave` 물음 창). 문서를 남기면 null이라 창 닫기를 막음. 아니면 임시 보관을 버리는 함수를 주고, 창 화면은 모든 문서가 답을 마친 뒤에만 부름. 물음 중에 다시 닫으면 떠 있는 물음을 보여 줌
- 사본의 내려받기 저장: `window.saveDownload`가 끝날 때까지 기다려, 쓰지 못하면 닫지 않음
- 뷰어가 창 화면에 알리는 것(`report`): 문서 이름, 「열 수 없음」 여부, 저장하지 않은 변경 여부. 마지막 값은 Rust로 가서 Dock 종료 때 쓰임

### Dock 종료와 로그아웃(macOS)

- 확인(코드): tao 0.38의 앱 대리자(`TaoAppDelegateParent`)에는 `applicationShouldTerminate:`가 없음. 그래서 Dock 「종료」와 로그아웃은 `applicationWillTerminate`로 바로 가고 Tauri의 `ExitRequested`가 오지 않음
- `src-tauri/src/quit.rs`: objc 런타임으로 그 클래스에 `applicationShouldTerminate:`를 더함(`class_addMethod`). 저장하지 않은 변경이 없으면 창 자리를 남기고 바로 끝냄(`NSTerminateNow`). 있으면 끝내기를 미루고(`NSTerminateCancel`) 창을 닫아 창 닫기와 같은 물음을 거침
- 더한 의존성: `objc2` 0.6.5(macOS만). tao가 이미 쓰는 판이라 새 크레이트가 늘지 않음
- 확인하지 못한 것: 로그아웃 때 운영체제가 「취소」를 앱이 끝내기를 막은 것으로 보는지, 물음에 답하는 동안 로그아웃이 기다리는지

### 창 자리

- `docs.rs`의 `keep_place`가 창을 닫을 때(`CloseRequested`)와 Dock 종료 때 `store/app.json`의 `window`에 남김. `new_window`가 그 값으로 창을 만듦
- 자리는 물리 픽셀(`outer_position`), 크기는 논리 픽셀(`inner_size`를 배율로 나눔). 제목 줄 왼쪽 끝이 들어 있는 모니터를 물리 좌표로 찾고, 그 모니터 배율로 논리 자리를 만들어 창을 만듦. Windows는 배율이 다른 모니터 사이에서 Tauri가 다른 배율로 바꿀 수 있어 만든 뒤 물리 자리로 한 번 더 옮김
- Windows 메뉴 줄: 4팀 확인에서 실행마다 창 높이가 물리 39px(배율 200%, 논리 19.5)씩 줄어듦. 남기는 값은 메뉴 줄 아래 안쪽 크기인데, `inner_size`로 만들 때는 메뉴 줄이 붙기 전의 안쪽 크기로 쓰여 메뉴 줄이 붙으며 그만큼 줆. 만든 뒤 최대화가 아니면 `set_size`(논리)로 한 번 더 맞춤. tao의 `set_inner_size`는 `GetMenu`로 메뉴 줄을 셈(`util::adjust_window_rect_with_styles`). 남기는 값과 macOS 동작은 그대로임. `outer_size`로 바꾸지 않은 까닭은 macOS가 남긴 값과 뜻이 달라지기 때문임
- 확인하지 못한 것: 위 수정으로 높이가 그대로인지(Windows), 배율이 다른 두 모니터에서 같은 자리에 열리는지

### 탭 검토 지적 처리

- 대상: 문서 탭 변경 검토(항목 398)의 1~10번, 기존 문제 2건, Windows 전체 화면 잘림
- 1번(뒤쪽 탭 ✕의 숨은 저장 물음): 닫기 전에 그 탭을 보임
- 2번(읽는 중·암호·열 수 없음 탭의 ✕): `viewerClose()`가 돌려준 값으로 지움. 뷰어가 아직 안 떴으면 바로 지움
- 3번(열지 못한 탭이 경로를 붙듦): 「열 수 없음」 탭은 같은 문서를 다시 열 때 다시 읽음. 시작한 뒤 빈 화면으로 끝난 탭은 경로를 비움
- 4번(macOS 인쇄 포커스): 창 화면과 뷰어 양쪽의 blur·focus를 들음. 모든 쪽을 미리 푸는 `decode()`를 빼고 아직 안 불러온 그림만 기다림
- 5번(Windows 끌어 놓기 중복·다른 이름으로 저장 겹침): 주인 결정대로 이름·크기·지문이 같으면 그 탭을 보임. 다른 탭의 파일로 다른 이름 저장은 막고 알림. `write_file`(전체 저장)은 디스크의 파일이 바뀐 것을 알아채지 않음(`files.rs` 126~135줄). `write_after`(덧붙임 저장)만 파일 크기가 다르면 쓰지 않음(212~214줄)
- 6번(탭 줄에 떨어뜨린 파일): 창 화면이 `dragover`·`drop`을 막고, Windows는 그 파일을 탭 차례로 엶. 미확인, Windows에서 주인이 볼 것
- 7번(창 만들기 스레드 여럿): `open_all`이 줄에 다 넣은 뒤 `show`를 한 번 부르고, `show`는 만드는 중이면 더 만들지 않음
- 8번(마지막 탭 지우기): 탭이 목록에 없으면 그냥 돌아오고, 하나뿐이면 지우지 않고 첫 화면 상태로 둠
- 9번(Windows에서 창 화면에 포커스가 남음): 탭 줄을 누른 뒤, 탭을 지운 뒤, 설정을 닫은 뒤, 창 화면에 키가 왔을 때 보이는 뷰어로 포커스를 돌림. 창 화면이 받은 Ctrl+O·W·,는 직접 처리함. 미확인, Windows에서 주인이 볼 것
- 10번(빠진 시험 단계): 자동 실행에 `fonts`(뷰어 프레임에서 로컬 글꼴)와 `text-undo`(뷰어 안 입력 칸과 메뉴 실행 취소)를 되살림
- 기존 문제 1(Dock 종료·로그아웃이 묻지 않음): 위 「Dock 종료와 로그아웃」
- 기존 문제 2(창이 없을 때 메뉴): 「열기」는 파일 고르기 창을 띄우고 고른 문서로 창을 만듦(창 만들기는 따로 만든 스레드). 최근 문서·주소·종료도 들음. macOS는 마지막 창을 닫으면 Tauri 기본 동작으로 앱이 끝나므로, 창이 없는 때는 끝나는 동안과 창을 다시 만드는 동안뿐임
- 전체 화면 잘림: 후보 1~3의 대책을 모두 넣음. 창 화면은 `html{overflow:hidden}`, 크기가 바뀌면 `scrollTo(0,0)`, 탭 단추를 보일 때 `scrollIntoView` 대신 탭 줄의 `scrollLeft`만 바꿈. 자동 실행의 `full` 단계가 셸 `scrollY`, 프레임 `innerHeight`, 뷰어 `.main`의 `scrollTop`을 기록함. 잘림이 사라졌는지는 Windows에서 확인해야 함

### Windows 확인 지적 처리(3단계)

- 대상: 4팀 Windows 확인 결과(Parallels Windows 11 ARM64, 배율 200%)의 고칠 것 4가지
- 1번(창 높이 줄어듦): 위 「창 자리」
- 2번(전체 화면에 들면 1/3쪽 맨 위가 2/3쪽으로 넘어감): 원본 `pages.ts`의 크기 맞춤 결함. `ResizeObserver`가 불릴 때 스크롤 상자는 이미 새 높이인데 쪽 자리(`tops`)는 옛 확대의 값임. 다시 맞출 때 화면 가운데 지점을 이 둘로 재니, 높이가 크게 늘면 가운데가 다음 쪽에 떨어지고 그 쪽으로 감. 크기 변화로 다시 맞출 때는 화면 맨 위 지점을 지키게 바꿈(`spotAt`, `setFit`·`applyZoom`의 `at`. 쪽 맞춤이 고르는 줄도 맨 위 쪽으로 정함). 맨 위 지점은 스크롤 상자 높이를 쓰지 않으므로 옛 값과 새 값이 섞이지 않음. 사용자가 바꾸는 확대는 원본처럼 가운데를 지킴. `UPSTREAM.json` patches에 적음
- 2번과 무관한 지난번 대책: 셋 다 무관함. `html{overflow:hidden}`, 크기가 바뀔 때 `scrollTo(0,0)`, 탭 줄 `scrollLeft`는 창 화면 페이지의 스크롤을 다루고, 쪽이 넘어가는 일은 뷰어 iframe 안 `.main` 스크롤 상자에서 생김. 셋은 툴바 잘림 대책으로 남김
- 3번(열지 않은 문서가 최근 문서에 들어감): Rust `queue`가 창 화면이 열 곳을 정하기 전에 최근 문서에 넣었음(`Store::remember`). 열 문서 줄에는 경로만 두고, 창 화면이 탭에 뷰어를 불러올 때(`load`) 새 명령 `remember_opening`으로 넣고 받은 id로 뷰어를 엶. 탭 최대로 남은 문서, 탭 꺼짐 「취소」한 문서와 묶음의 나머지는 `load`에 오지 않으므로 들어가지 않음. 허락은 `queue`의 `Picked::allow` 뒤 `Picked::check`로 봄
- 4번(탭을 다시 볼 때 쪽이 바뀜): 원인을 코드로 확정하지 못해 고치지 않음
  - 본 것: 3-2에서 a.pdf가 2번 결함으로 2/3쪽으로 넘어감. 뷰어는 자리가 바뀌고 0.5초 뒤와 숨을 때 읽던 자리를 최근 문서에 남김(원본 `keepPlace`). 그래서 4-1에서 a.pdf를 열 때 원본 `goToPlace`가 2/3쪽 자리를 되살렸을 수 있음
  - 본 것: 둘째 탭이 생기면 탭 줄(34px)이 나타나 a.pdf 뷰어 높이가 줆. 폭 맞춤에서는 확대가 그대로라 `applyZoom`이 같은 `scrollTop`을 둠. 숨은 탭은 `visibility:hidden`이라 크기가 바뀌지 않음. 코드로는 이 길로 쪽이 바뀌지 않음
  - b.pdf가 2/2쪽 아래로 열린 것은 최근 문서의 읽던 자리를 되살린 원본 동작임(코드 확인, 실제 `recent.json` 값은 미확인)
  - 필요한 확인: 4-1 전 `recent.json`의 a.pdf `place`, 4-1 직후 쪽 표시. 2번 수정 뒤에는 전체 화면으로 자리가 넘어가지 않으므로 같은 차례로 다시 봄
- 고치지 않음: 「탭을 더 열 수 없습니다」가 따로 뜬 Windows 메시지 창(`#32770`)임, 창 폭 1000(물리)에서 탭 5개 중 4개만 보임, 「탭 설정은 다음에 여는 문서부터…」 줄이 탭 꺼짐에서도 늘 보임, 같은 파일이 로컬 경로와 `\\localhost` UNC 경로로 최근 문서에 두 줄로 남음

## 설정 결과

### 승인 범위와 누적 횟수

- 대상: 이 Mac 한 대(macOS 27.2.1 arm64). 이 단계 것만 셈
- 예외 승인(주인, 2026-12-20 채팅 선택 창): 「세 가지 1회씩 승인 (권장)」. 이 Mac, 고친 마지막 코드(`d984640`)에 타입 검사·Rust 검사·단위 시험을 1회씩 더함(각 4회째). 주인 말씀에 따른 탭 꺼짐 묶음 수정과 Windows clippy 오류 수정 뒤에 씀
- TypeScript 타입 검사: 4회(기본 3회 + 예외 1회)
  - 1회째: 작업공간에 `node_modules`가 없어 `tsc`가 돌지 않음(`npm ci`로 설치)
  - 2회째: 오류 1건(새 탭 객체의 타입 단언)
  - 3회째: 통과
  - 4회째(예외): 마지막 코드에서 통과
- Rust 검사(`cargo fmt --check`, `cargo clippy --all-targets --features test-driver -- -D warnings`): 3/3회
  - 1회째: 형식 차이에서 멈춤(→ `cargo fmt`)
  - 2회째: `dist`가 없어 `generate_context!`가 멈춤(→ `npm run build:web`)
  - 3회째: 둘 다 통과
  - 4회째(예외): 마지막 코드에서 둘 다 통과
- 단위 시험(`node --test`): 4회(기본 3회 + 예외 1회)
  - 1회째: `mupdf` 패키지가 없어 실패(위 `npm ci`)
  - 2회째·3회째·4회째: 6개 통과. 4회째(예외)가 마지막 코드
- 로컬 빌드(`HV_TEST=1 tauri build --features test-driver --bundles app`): 2/3회. 둘 다 성공, 경고 없음, `.app` 8.01MiB(탭 단계 8.0M). 묶은 `shell.js` 128.4kb, `viewer.js` 241.3kb, `options.js` 32.2kb. 2회째가 마지막 코드
- 앱 실행: 2/3회. 자동 실행 기록으로만 봄. 화면 캡처·접근성 권한은 쓰지 않음
- GitHub Actions `workflow_dispatch`: 2/3회. 2회째([50569369193](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50569369193), `d441e84`) 두 운영체제 성공(macOS 2분 48초, Windows 8분 36초), release 건너뜀
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,416,860바이트(산출물 zip 6,386,222바이트), SHA256 `107C15D1BCCB7C6E4C28483C90F17566406BF6BC64D74F7F6304BE74F8AB6061`. 탭 단계보다 23,446바이트 늚
  - `Hossam Viewer_0.1.0_x64-setup.exe` 6,072,687바이트(산출물 zip 6,055,393바이트), SHA256 `23540FE5DFB8A97723457A6E923118E05BB61808433D807889171CF17F9D751B`. 탭 단계보다 37,751바이트 늚
- Actions 1회째([50568467730](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50568467730), `d89060a`): macOS 성공, Windows는 「Rust format and lint」에서 실패(`method unsaved is never used`). `Tabs::unsaved`를 macOS 전용 `quit.rs`만 써서 Windows clippy `-D warnings`에 걸림. 이 Mac의 clippy로는 보이지 않는 갈래임. release 건너뜀

### 앱 실행 결과

- 시험 PDF는 탭 단계의 합성 PDF(12쪽, 5쪽, 3쪽)와 3쪽짜리 사본 셋. 메뉴는 `test_menu_click`, 열기는 `test_pick`(열기 대화상자 길), 실행 중 다시 실행은 `test_second_run`으로 흉내 냄. 설정 값은 `store_put`으로 넣고 설정 판을 열고 닫아 창 화면이 다시 읽게 함
- 설정 판: 묶음 차례 「창과 탭(선택됨) · 처음 열 때 · 펜과 메모 · 단축키 · 저장 · 북마크와 보관 자료 · 정보와 라이선스」. 창과 탭에 4줄, 처음 열 때에 「쪽 표시·사이드바·읽기 테마·확대」(브라우저 항목은 숨음). 판 번호 0.1.0. Esc로 닫힘
- 탭 꺼짐(기본값): 판서가 있는 문서에서 다른 문서를 열자 원본 물음 창이 떠 창이 그대로임. 「취소」를 누르자 원래 문서와 판서가 남음. 다시 열고 「저장하지 않고 닫기」를 누르자 같은 탭(iframe 1개)에 새 문서가 열림. 이미 보이는 문서를 다시 열면 아무것도 묻지 않음
- 탭 켬(최대 3): 새 문서 둘이 새 탭으로 열려 탭 줄과 탭 3개. 처음 확대를 「쪽 맞춤」으로 둔 뒤 연 문서의 쪽 폭이 493px(폭 맞춤일 때 1,019px)
- 설정 판이 열린 동안 메뉴 「문서 닫기」: 판만 닫히고 탭 3개가 그대로임
- 뷰어 프레임 안 입력 칸에 「abc」를 친 뒤 메뉴 「실행 취소」로 빈 칸이 됨. 로컬 글꼴 1,021개가 뷰어 프레임에 옴(Apple SD Gothic Neo 55,323,000바이트)
- 전체 화면 기록: 켰을 때 셸 `scrollY` 0, 프레임 `innerHeight` 1,440, 뷰어 `.main` `scrollTop` 606, 탭 줄 숨음. 껐을 때 `scrollY` 0, `innerHeight` 794, `scrollTop` 146, 탭 줄 보임
- 최근 문서 개수 2: 메뉴 「최근 문서」가 2개. 20으로 되돌리자 10개(앱 자료에 있던 기존 항목 포함)로 돌아옴
- 탭 꺼짐에서 실행 중 다시 실행으로 두 문서: 첫 문서는 보이는 탭에서 바꿔 열리고, 둘째 문서는 열리지 않음. 1회째 코드의 동작이고, 주인 말씀(「막지 말고 교체」)에 따라 2회째 코드에서 바꿈. 종료 코드 0

### 앱 실행 2회째(탭 꺼짐 바꿔 열기, `d984640`)

- 모두 탭 꺼짐(기본값). 매 단계 iframe 1개, 창 `main` 1개
- 처음 시작에 두 문서(`alpha`, `zeta`): 차례로 바꿔 열려 `zeta`가 보임
- 실행 중 다시 실행에 두 문서, 보던 문서에 판서 있음: 물음 창이 뜸 → 「저장하지 않고 닫기」 → 둘이 차례로 바꿔 열려 마지막 `gamma`가 보임. 둘째 교체에서는 묻지 않음
- 끌어 놓기에 두 문서, 판서 있음: 물음 창 → 「취소」 → 보던 `gamma`와 판서가 남고 둘 다 열리지 않음
- 메뉴 「최근 문서」, 판서 있음: 물음 창 → 「저장하지 않고 닫기」 → `alpha`로 바뀜
- 열기 대화상자 길, 고친 것 없음: 묻지 않고 바로 `beta`로 바뀜. 같은 `beta`를 다시 열면 아무 일 없이 그대로임
- 앱 안 「파일 열기」 단추와 홈 화면 최근 문서는 같은 `open_document` 명령으로 위와 같은 줄에 들어가 따로 돌리지 않음
- 파일: 시험 PDF의 SHA-256이 실행 앞뒤로 같음. 설정은 바꾸지 않음(`app.json` `[]`, `settings.json` 그대로)
- 파일: 시험 PDF 여섯 개의 SHA-256이 실행 앞뒤로 같음(저장하지 않음)
- 하지 않음: 실제 마우스·키·대화상자·알림 창, Dock 종료·로그아웃, 창 크기·자리 기억(시험 종료가 `app.exit`라 창 닫기를 거치지 않음), 읽기 테마가 화면에 든 것, 「다른 탭에 열려 있는 파일입니다」(저장 대화상자를 흉내 낼 길이 없음), 인쇄, Windows 끌어 놓기

### Windows 지적 수정 확인(4단계, `2429b45`)

- 예외 승인(주인, 2026-12-20 채팅 선택 창): 「검사 3종 각 2회 (권장)」. 이 Mac, 이 가지의 고친 코드에 타입 검사·Rust 형식·린트 검사·단위 시험을 각 2회까지(5·6회째). 첫 회가 통과하면 둘째는 쓰지 않음. 통과하면 로컬 빌드·앱 실행·Actions를 남은 1회씩 씀
- 누적: 타입 검사 5회(5회째 통과), Rust 검사 5회(5회째 `cargo fmt --check`·clippy 통과), 단위 시험 5회(5회째 6개 통과). 6회째는 쓰지 않음
- 로컬 빌드 3/3회: 성공, `.app` 8.01MiB
- 앱 실행 3/3회(종료 코드 0). 첫 문서는 최근 문서에 없던 새 사본(12쪽)이라 읽던 자리 없이 1쪽 맨 위에서 열림
  - 전체 화면(창 1개, 탭 1개): 켰을 때 뷰어 `.main` `scrollTop` 0, 쪽 표시 「1 / 12쪽」. 껐을 때 `scrollTop` 14, 「1 / 12쪽」. 2단계 1회째는 켰을 때 606, 껐을 때 146이었음
  - 껐을 때의 14px: 맨 위 지점이 첫 쪽 위 여백 안에 있어, 확대가 줄며 여백 몫만큼 내려간 것으로 봄(추정). 1쪽 윗부분은 보임
  - 탭 꺼짐, 판서 있음에서 실행 중 다시 실행으로 새 사본 두 개 → 물음 창 → 「취소」 → 보던 문서와 판서가 남고 둘 다 열리지 않음. 둘 다 `recent.json`에 없음
  - 탭 켬 최대 2: 둘째 문서가 새 탭으로 열림(탭 줄 보임). 메뉴 「열린 문서」로 첫 탭을 다시 보이자 「1 / 12쪽」. 그 탭에서 전체 화면을 켜고 끄자 `scrollTop` 0, 0
  - 셋째 새 사본을 열자 탭이 2개 그대로이고, 그 문서는 `recent.json`에 없음
  - `recent.json` 맨 위는 마지막에 연 문서, 다음이 첫 문서. 둘 다 이번 실행에서 연 문서임
  - 4번 단서: 첫 문서는 열기 전 읽던 자리가 없었고(새 사본), 연 직후·둘째 탭이 생긴 뒤·다시 보인 뒤 모두 「1 / 12쪽」. 다시 보인 직후의 `scrollTop`은 따로 재는 단계가 없어 전체 화면 기록으로만 봄
  - 하지 않음: 실제 마우스·키·알림 창 누르기(「탭을 더 열 수 없습니다」 알림은 떠 있는 채로 끝남), 창 크기 기억(Windows 수정), 4팀 지적 4번의 원래 차례(읽던 자리가 있는 문서)
- 앱 자료: 시험 PDF의 SHA-256이 실행 앞뒤로 같음. `app.json`·`settings.json`·`bookmarks.json`이 실행 전 사본과 같음. `recent.json`에 이번 시험 PDF 두 개가 더해짐
- GitHub Actions 3/3회([50583367416](https://github.com/leekh4232/hossam-viewer-desktop/actions/runs/50583367416), `2429b45`): 두 운영체제 성공(macOS 2분 44초, Windows 7분 48초), release 건너뜀
  - `Hossam Viewer_0.1.0_aarch64.dmg` 6,417,620바이트, SHA256 `C45934E83F282B88C77ED3FCBF0F4E8A20F63CFC346411CB7DE53A708CBADBA7`
  - `Hossam Viewer_0.1.0_x64-setup.exe` 6,073,496바이트, SHA256 `A6BFD2ABC4852CCB06801FA715243724E1B509633DB6EB2283B4A509DB701991`

### 앱 자료

- 설정은 시험 끝에 모두 기본값으로 되돌림: `store/settings.json`은 실행 전과 같은 내용, `store/app.json`은 빈 목록 `[]`
- 최근 문서(`store/recent.json`)에 시험 PDF가 더해짐. 앱 자료 폴더는 지우지 않고 그대로 둠

## 포터블판과 자동 업데이트

### 포터블판(Windows)

- 판정: `store::portable()`이 exe 옆 `data` 폴더가 있으면 그 경로를 돌려줌. Windows만(`cfg!(windows)`), macOS와 설치판은 늘 없음
- 자료: 앱 저장소(`data/store`, 설정·최근 문서·북마크·임시 보관 `kept/`)는 `store::init`, WebView2 자료(`data/webview`)는 `new_window`의 `data_directory`. 그 밖에 앱이 쓰는 자료 폴더는 없음(`app_data_dir`를 부르는 곳이 `store::init` 한 곳)
- 쓸 수 없는 곳: `setup`이 창을 만들기 전에 `data`에 빈 파일을 써 보고(`store::unwritable`) 실패하면 알림 창 뒤 끝냄. 창을 먼저 만들면 WebView2가 자료 폴더를 못 만들어 창 만들기가 실패하기 때문임(추정)
- 묶음: `build.yml`의 Windows 작업이 `hossam-viewer.exe`, `src-tauri/windows/portable/data`(안내 `README.txt`), `LICENSE.txt`, `mupdf-LICENSE.txt`를 7-Zip으로 묶음. 릴리스 작업은 내려받은 파일을 묶음 폴더에서 꺼내 한곳에 두고 `.sha256`을 붙임
- 한 번만 실행: `tauri-plugin-single-instance`는 앱 식별자로 하나만 띄우므로 설치판과 포터블판도 하나로 침. 나중에 켠 쪽은 인자를 먼저 켠 쪽에 넘기고 끝남. 자료는 먼저 켠 쪽 폴더에 쌓임

### 자동 업데이트

- `src-tauri/src/update.rs`, 의존성 `tauri-plugin-updater` 2.14.1. 공개 키와 받을 주소(최신 릴리스의 `latest.json`)는 `tauri.conf.json`의 `plugins.updater`
- 시작할 때(개발 빌드·시험 드라이버 빌드 제외)와 메뉴 「도움말 > 업데이트 확인…」에서 `check`. 새 판이면 물음 창, 「설치하고 다시 시작」이면 받아서 서명을 확인한 뒤(`Update::download`) 메모리에 두고 창을 닫음(끝내기와 같은 저장 물음)
- 넣기는 `RunEvent::Exit`의 `put_in`: 설치판은 `Update::install`(Windows는 NSIS 설치 파일이 앱을 끝내고 다시 띄움, macOS는 번들을 바꾼 뒤 `process::restart`). 포터블판은 대상 `windows-x86_64-portable`의 exe를 받아, 실행 중인 exe를 `.old`로 비키고 새 exe를 쓴 뒤 다시 띄움. `.old`는 다음 시작에서 지움(`tidy`)
- 서명: 작업 흐름이 `--config '{"bundle":{"createUpdaterArtifacts":true}}'`로 업데이트 파일과 `.sig`를 만들고, 포터블 exe는 `tauri signer sign`으로 서명함. 비밀 키는 저장소 비밀값으로만 넘김. 로컬 빌드는 업데이트 파일을 만들지 않으므로 키가 필요 없음
- 비밀값이 없는 곳(갈래 저장소의 Actions 등): 빌드 단계가 서명 키가 없어 실패할 것으로 봄(미확인)
- 릴리스 작업이 `latest.json`을 씀: `darwin-aarch64`(`.app.tar.gz`), `windows-x86_64`(`-setup.exe`), `windows-x86_64-portable`(`-portable.exe`), 각 `.sig` 본문. 파일 이름의 빈칸은 GitHub처럼 점으로 바꿔 올림
- 확인하지 못한 것: 실제 업데이트 전체(릴리스 두 번 필요), Windows에서 실행 중 exe 이름 바꾸기, NSIS 업데이트 뒤 다시 띄우기, 저장 물음 「취소」 뒤 다음 끝내기에서 넣기

## 구현 작업

- 확인 종류: 「없음」은 문서·코드만 봄. 「승인 필요」는 주인 승인을 받은 뒤에만 실행함. 같은 시험은 최대 3회
- 단위 시험과 형식 검사는 고치는 동안 관련된 것만 돌리고, 전체 시험은 push나 릴리스 직전에 돌림

| 단계 | 할 일 | 끝난 기준 | 확인 |
| --- | --- | --- | --- |
| 0. 기술 검증 | 끝남(`c61cf4b`). Tauri 뼈대에 원본 PDF 뷰어를 올리고 크기·메모리를 잼 | 결과를 보고했고 주인이 「mupdf.js 유지 + 저장 대책」을 정함 | 승인 범위 안에서 함(「기술 검증」 누적 횟수) |
| 1. 저장소 뼈대와 CI | 끝남(`099ffb1`, `17f51ca`). 식별자를 임시 `kr.hossam.viewer`에서 `kr.hossam.viewer.desktop`으로 바꿈. 검증용 코드(`src/platform/spike.ts`, `spike_plan`·`spike_exit` 명령, `main.ts` 훅 패치)를 뺌. `v*` 태그 워크플로(macOS Apple 실리콘, Windows x64), 업데이터 키 자리 | 검증 코드가 남지 않음. 태그 없이 수동 실행한 Actions가 두 운영체제 산출물을 만듦 | Actions 빌드(승인 필요), 서명 키 만들기·비밀값 등록(승인 필요) |
| 2. platform 층과 PDF | 진행 중(「2단계 결과」). 크롬 의존 대체표대로 바꿈. 경로 제한 없는 `read_file`·`write_file`을 「사용자가 고른 파일」 범위로 좁히고 쓰기를 임시 파일 뒤 이름 바꾸기로 바꿈. 큰 파일 저장 대책(바뀐 부분만 덧붙여 저장하기)과 메모리 대책(문서를 닫을 때 엔진 다시 띄우기). 끌어 놓아 열기·최근 문서를 경로로 다시 만듦. 파일 연결 `.pdf`(다음으로 열기), 한 번만 실행 | 원본 PDF 기능 목록이 PC판에서 동작함. 대책을 넣은 뒤 400MB대 저장이 되거나, 안 되면 크기 상한 안내가 나옴 | 형식 검사·단위 시험(승인 필요), 두 운영체제 실행·화면 확인(승인 필요), 큰 파일 저장·메모리 검증(따로 승인 필요) |
| 2-1. 메뉴바 | 끝남(「메뉴바 결과」). 일반 구성 7개 메뉴, 창 제목에 파일 이름, Windows 전체 화면에서 메뉴 줄 숨김(주인 결정 2026-12-19, DESIGN 「메뉴」) | 메뉴가 만들어지고 항목이 도구 막대·단축키와 같은 동작을 함 | 형식 검사·단위 시험, 로컬 빌드·앱 실행, Actions(모두 승인 받음). 실제 마우스·단축키 확인은 주인 |
| 3. md | md 확장 복사(`UPSTREAM.json`에 더함), 렌더러·테마 9+6종·목차·미니맵·북마크, 파일 감시, 텍스트 강조(원본 md를 고침, 주인 결정), 파일 연결 `.md`(다음으로 열기) | 원본 md 뷰어와 같은 모양으로 그림. 파일을 고치면 1초 안에 다시 그림 | 단위 시험(승인 필요), 테마별 화면 확인(승인 필요) |
| 4. Slidev HTML | 판별, 격리 창, 전용 스킴과 CSP | Open with Slidev가 만든 한 파일 HTML이 쪽 넘김·클릭·발표자 모드까지 됨. 앱 명령에 닿지 못함 | 실제 덱 화면 확인(승인 필요), 격리 확인(승인 필요) |
| 5. Slidev md 원본 | 찾기 규칙, 개발 서버 띄우기·끝내기, 설치(Slidev md를 처음 열 때, 앱 전용 폴더. 주인 결정) | Node·Slidev가 있는 PC와 없는 PC 모두에서 덱이 뜸. 오프라인·실패 화면이 나옴 | 화면 확인(승인 필요), 설치 시험은 받는 양이 커서 따로 승인 필요 |
| 6. md·Slidev 판서 | 펜 판, 옆 파일 `<이름>.md.hvink.json`, md는 블록 기준 + 판서 배치 고정, Slidev는 앱 펜과 자체 그리기를 함께 둠(모두 주인 결정) | 다시 열면 같은 자리에 획이 나옴. 배치가 바뀌면 알림이 나옴 | 단위 시험(승인 필요), 화면 확인(승인 필요) |
| 7. 홈·최근 문서·설정 | 세 형식 홈, 통합 환경 설정, 정보와 라이선스. PDF 설정·창과 탭·최근 문서 개수는 설정 단계에서 넣음(「설정」) | 시안대로 나옴 | 시안 확정(주인 결정), 화면 확인(승인 필요) |
| 8. 릴리스 | 첫 태그, 업데이트 흐름, README·소개 페이지(`docs/`, CNAME `hv.hossam.kr`) | 릴리스에 산출물·`latest.json`·`.sha256`이 붙고, 앞 판에서 업데이트됨 | 전체 시험(승인 필요), 업데이트 흐름 확인(승인 필요). README·소개 페이지는 지침대로 push |

- 화면 시안이 필요한 단계(3, 4, 5, 6, 7)는 시안을 주인이 확정한 뒤 구현함. 시안 목록은 `DESIGN.md` 「새로 필요한 화면」

## 위험과 확인되지 않은 전제

### 검증으로 확인된 것

- 이 Mac의 WKWebView에 `getCoalescedEvents`, `OffscreenCanvas`, `createImageBitmap`, 모듈 워커, WASM(`'wasm-unsafe-eval'`)이 있음
- 100MB대(126MB 200쪽) PDF의 열기·판서·저장·다시 열기가 됨. 첫 쪽 281ms, 저장 239ms
- File System Access API를 대화상자와 `read_file`·`write_file`로 대신해 원본 열기·저장 코드가 고치지 않고 돎
- 빈 창 하나의 메모리는 약 170MB(4개 프로세스 합), `.app`은 7.70MiB

### 새로 드러난 위험

- 400MB대 저장 실패: 기술 검증에서 410MB 450쪽 PDF는 저장이 2회 모두 실패함. 2단계 대책 뒤 이 Mac에서 저장·다시 열기가 됨(「2단계 결과」). 다른 이름으로 저장 뒤의 전체 저장과 임시 보관은 여전히 파일 전체를 다룸
- 메모리가 줄지 않음: 기술 검증에서 문서를 닫아도 그대로였음. 2단계 대책 뒤 126MB는 닫으면 줄었고, 410MB는 일부만 줄었음(「2단계 결과」)
- 저장하면 메모리가 두 배쯤 됨: 126MB 문서가 689MB에서 저장 뒤 1,297MB, 410MB 문서는 1,623MB에서 저장 시도 뒤 3.3GB
- 파일 명령은 2단계에서 고른 파일과 최근 문서로 좁힘

### 여전히 확인하지 못한 것

- 실제 펜 입력: Wacom·Sidecar·Apple Pencil이 WKWebView에서 `pointerType: "pen"`으로 오는지, Windows 서피스 펜이 크롬과 같은지. 필압을 쓰지 않으므로 마우스와 같은 길로는 동작할 것으로 추정함
- Windows 전부: 빌드, 실행, WebView2 메모리. WebView2는 Chromium이라 메모리 이점이 macOS보다 작을 수 있음(앞선 분석, https://github.com/tauri-apps/tauri/issues/5889)
- 두 번째 창의 메모리: 창마다 WebContent가 하나 더 생겨 약 90MB 이상 늘 것으로 추정함(검증 워커 판단). 「문서마다 창」에서 문서 수만큼 늘어남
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
- 릴리스 단계에서 주인에게 물을 것: 제거할 때 앱 자료를 지울지. 근거는 2단계 Windows 확인에서 제거 프로그램이 앱 자료 폴더 두 곳(`%APPDATA%`·`%LOCALAPPDATA%`의 `kr.hossam.viewer.desktop`), `HKCU\Software\hossam\Hossam Viewer` 키, 빈 `HKCU\Software\Classes\.pdf`·`OpenWithProgids` 키를 남긴 것(「2단계 결과」 「Windows 확인」 이하)
- 태그 실행(`release` 작업)은 아직 돌려 보지 못함. 첫 태그 때 판 일치 확인, 릴리스 만들기, `.sha256` 붙이기를 처음 확인하게 됨
- 묶음 식별자를 첫 릴리스 뒤에 바꾸면 앱 데이터 폴더와 업데이트가 이어지지 않음(추정). 1단계에서 `kr.hossam.viewer.desktop`으로 바꿈(`099ffb1`)

### 원본 따라가기

- 원본 PDF 확장이 계속 바뀌는 중이라 `upstream/` 패치가 충돌할 수 있음. 어댑터 층으로 원본 고침을 줄이는 것이 대책임
- md 확장의 화면 코드는 묶지 않은 JavaScript(`extension/viewer.js` 등)라 형식 검사를 받지 못함(확인, 파일 확장자). 어댑터 경계에서 실수가 숨을 수 있음

## 우클릭 단계 결과

### 이 Mac 자동 실행(2026-12-20)

- 시험 빌드(`HV_TEST=1 tauri build --features test-driver --bundles app`)를 시험 PDF 하나로 자동 실행함. 합성 우클릭·누름이라 실제 마우스와 실제 정보 창 그림은 보지 않음
- macOS 메뉴 글: 발표 (F), 이전 쪽 ([), 다음 쪽 (]), 펜 (P), 형광펜 (H), 지우개 (D), 글 상자 (T). 설정에 지우개 E를 넣으면 「지우개 (E)」, 지우면 다시 「지우개 (D)」
- 정보 창 값(`test_about`): 이름 Hossam Viewer, 판 0.1.0, 저작권 칸 「Hossam Viewer는 iCanNote를 오마주했습니다.」
- 우클릭 판: 쪽 가운데·오른쪽 아래 끝·왼쪽 위 끝에서 모두 열리고 창 안에 머묾(1280×828 창, 오른쪽 아래 끝에서 판 오른쪽 1276·아래 824)
- 형광펜 → 메모·펜 모드와 형광펜, 둘째 색 → 색 1, 굵기 16 → 16, 보기 → 보기 모드. 판을 다시 열면 고른 도구·색·굵기가 눌린 모양으로 보이고, 되돌릴 것이 없을 때 실행 취소·다시 실행이 꺼짐
- 글을 두 번 눌러 고르면 4줄에 「복사」가 더해짐. 복사 단추는 누르지 않음(이 Mac 클립보드를 바꾸지 않으려고)
- 글 상자 안 우클릭은 판이 열리지 않고 웹뷰 기본 메뉴로 넘어감(`defaultPrevented` 거짓). 빈 글 상자는 보기로 돌아가며 지워지고 문서는 바뀌지 않음

## 판서 포함 PDF 내보내기

- 무엇을: `DESIGN.md` 「판서 포함 PDF 내보내기」
- 흐름: 탭(`src/md/entry.ts`, `src/html/entry.ts`) → `src/platform/export.ts`가 저장 위치를 정하고 `export_pdf` 명령을 부름 → `src-tauri/src/export.rs`가 숨은 창(라벨 `export`)을 만들고 쪽을 받아 PDF로 찍어 씀 → 창을 없앰
- 작업 넘기기: 페이지가 열리면 Rust가 `eval`로 `window.__hvExport`(작업)를 넣음. Slidev 페이지에는 `export-slidev.js`도 넣음
- 답 받기: 페이지가 같은 출처의 `/__hv-export?d=<JSON>`으로 이동하면 `on_navigation`이 막고 읽음. Slidev 페이지(localhost)는 앱 명령을 부를 수 없어서 이 길을 씀. md 내보내기 창도 같은 길을 씀
- 답의 모양: macOS는 쪽마다 문서 좌표 사각형(`rects`), Windows는 용지 인치(`paper`)·배율(`scale`)·화면 CSS 여부(`screen`). 용지가 없으면 페이지의 `@page` 크기
- 숨은 창: `visible(false)`, 작업 표시줄 없음. 창 이벤트(창 자리 기억, 탭 비우기, 메뉴 지우기)는 이 창을 건너뜀(`lib.rs`). 권한은 기본 capability에 `export`를 더해 md 설정·파일 명령을 부름. Slidev 주소는 원격이라 권한이 없음
- 숨은 웹뷰는 프레임을 그리지 않을 수 있어 `requestAnimationFrame` 대신 타이머로 기다림
- md 쪽 계산: `src/export/layout.ts`(`sheet` 용지를 단 폭에 맞춤, `push` 블록을 다음 쪽으로 보낼 거리, `pages`, `svgOf`, `SlideLines` 쪽마다 판서 모으기). 단위 시험 `test/export-layout.test.ts`
- 블록 기준 판서 자리는 화면과 내보내기가 같은 코드(`src/md/blocks.ts`)를 씀. 빈칸을 넣기 전에 블록을 찾아 둠
- Slidev 쪽 자리: 다리 스크립트(`html-bridge.js`)가 쪽이 바뀔 때와 읽기 답에 `#slide-content`의 화면 자리와 슬라이드 크기를 실어 보냄
- 새 의존성: `objc2-pdf-kit` 0.3.2(macOS, Zlib OR Apache-2.0 OR MIT). objc2-web-kit에 `WKPDFConfiguration` 기능을 켬
- Slidev 53.0.0(이 Mac의 전역 설치) 코드로 확인한 것: `/export`는 dev 서버에서 기본으로 켜짐(`browserExporter: 'dev'`), 쪽마다 `.print-slide-container`(id `NNN-CC`, 쪽 크기 px, `break-after: page`), PDF 단추는 `window.print`이고 Playwright를 쓰지 않음. `/print`는 export·build 모드에서만 있음

## 녹화

0.3.0 판에 넣음(2026-12-21). 결정은 `DESIGN.md` 「녹화(0.3.0)」

### 흐름

- 창 화면(`src/shell/record.ts`)이 범위를 묻고(그동안 `rec_meter`로 소리 크기를 듣고 `rec_meter_stop`으로 놓음), 권한을 묻고(`rec_permit`), 캡처를 시작한 뒤(`rec_start`, 아직 쓰지 않음) 3·2·1을 세고 `rec_go`로 쓰기 시작함. 일시 정지는 `rec_pause`, 끝은 `rec_stop`
- 탭의 화면들은 `BroadcastChannel('hv-rec')`로 상태를 받아 툴바 단추(`src/platform/record-buttons.ts`)와 우클릭 판을 그림
- Rust(`src-tauri/src/record/`): `mod.rs` 명령과 디스크 감시, `quality.rs` 품질·권장값, `mixer.rs` 섞기와 RNNoise, `convert.rs` 채널·48kHz 변환, `mp4.rs` moov 앞으로 옮기기, `mac.rs`·`win.rs` 운영체제별 캡처

### macOS

- `src-tauri/swift/Recorder.swift`: ScreenCaptureKit으로 화면·운영체제 소리, AVCaptureSession으로 마이크, AVAssetWriter(VideoToolbox)로 H.264·AAC. `build.rs`가 시스템 `swiftc`로 정적 라이브러리를 만들어 묶음. 새 꾸러미는 받지 않음
- Swift는 10.15 이상으로 컴파일함(Tauri가 넘기는 기본 10.13에는 마이크 목록·화면 권한 API가 없음). 녹화 자체는 macOS 13 이상에서만 켬. 앱의 `minimumSystemVersion`은 바꾸지 않음
- Swift가 타이머로 최신 화면을 프레임 번호에 맞춰 쓰고, 소리는 Rust로 넘겨 섞은 뒤 다시 받아 씀

### Windows

- `win.rs`: Windows.Graphics.Capture로 화면, WASAPI로 마이크와 loopback, Media Foundation Sink Writer(하드웨어 MFT 우선)로 H.264 High·AAC, `MF_MPEG4SINK_MOOV_BEFORE_MDAT`
- 실제 Windows에서 실행해 보지 않음. 가지 Actions 빌드만 봄

### 시험 전용 기능

- `test-driver` 빌드의 `HV_TEST_RECORD`: 웹 화면 없이 Rust에서 시작·쓰기·일시 정지·다시 시작·끝을 돌림. 화면·마이크·운영체제 소리 대신 움직이는 막대 무늬와 440Hz(마이크)·880Hz(운영체제) 시험음을 넣고 권한을 묻지 않음
- 화면이 잠기면 웹 화면이 멈춰 화면 쪽 단계가 서므로 이 방식을 더함

### 합성 녹화 결과(2026-12-21, 이 Mac)

- 5회째에 통과: H.264 High, 1072×720(창 비율), 30fps, yuv420p, AAC-LC 48kHz 2채널, ftyp→moov→mdat, 영상 7.0초(4초+3초, 일시 정지 3초는 빠짐)
- 섞기: 440Hz -9.04dB(진폭 0.5×볼륨 100%), 880Hz -15.05dB(0.5×50%)로 볼륨대로 섞임
- 앞선 실패: 화면 잠김으로 웹 화면이 멈춤(1·2회째), AAC 384kbps를 AudioToolbox가 받지 않아 쓰기가 시작 직후 실패(3·4회째, AVFoundation -11861 / OSStatus -12651)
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
- 원본: `hossam-pdf-viewer` 64ee14e, `hossam-md-viewer` b37cf91, `open-with-slidev` e14f646의 README·DESIGN·소스
- 앞선 분석 보고(2026-12-19): 웹뷰 차이, 크기·메모리 비교, 기존 앱 관례
- 기술 검증 보고(2026-12-19, 커밋 `c61cf4b`): 실측값, 웹뷰 차이, 누적 횟수

## 0.2.0 판 결과

### 상태

- 작업 가지 `leekh/feat-viewer-md-ipynb`(main 1bceece에서 시작). main·태그·릴리스는 하지 않음
- 판 0.2.0: `tauri.conf.json`, `package.json`, `package-lock.json`, `Cargo.toml`, `Cargo.lock`
- 범위(주인 지시 2026-12-20): md·ipynb·html 보기와 판서(저장 안 함), 판서 지우기(C, PDF는 현재 쪽만), Alt+숫자 탭 이동, md·ipynb·html 확대·축소. 결정은 `DESIGN.md` 「0.2.0 판」
- 외부 URL은 다음 판. Slidev는 처음에 다음 판으로 미뤄 먼저 써 둔 코드를 가지 `leekh/walleye-slidev-wip`(e00b68a)에 커밋·push해 두었다가, 같은 0.2.0 판에 넣음(「Slidev 실행」)

### md 가져오기

- `upstream/md-viewer/`: hossam-md-viewer b37cf91의 extension(뷰어·설정 페이지·테마·media·빌드된 vendor)과 src 3개, LICENSE(MIT). 뺀 것과 고친 곳은 `UPSTREAM.json`
- 원본 `viewer.js`는 두 곳만 고침: 파일 읽기(`window.hvReadFileUrl`)와 텍스트 강조의 쓰기 핸들(`window.hvHandleOf`)
- `src/md/chrome.ts`가 `window.chrome`을 대신함: storage.local은 앱 저장소의 `md` 목록(`store_*`), 바뀐 설정은 모든 탭에 알림, 설정 페이지는 앱의 설정 패널에 `md/options.html`로 띄움
- 파일 읽기: 문서는 `read_file`, 문서가 링크한 그림은 새 명령 `read_near`(고른 문서의 폴더와 그 아래, 그림 확장자만)
- 파일 감시는 원본의 주기 확인을 그대로 씀
- 빌드: `scripts/build.mjs`가 media·CSS를 `dist/md/`에 복사하고 두 페이지의 스크립트를 앱 번들(`md.js`, `md-options.js`)로 바꿔 씀. PDF 내보내기 모듈(`encrypt.js`)은 묶지 않음

### html 격리

- 출처: Rust가 스킴 `hvdoc`을 등록함(`register_uri_scheme_protocol`). macOS `hvdoc://localhost/<id>/<파일>`, Windows `http://hvdoc.localhost/<id>/<파일>`. 앱 화면(`tauri://localhost`)과 다른 출처임
- `html_open(path)`: 고른 파일인지 확인한 뒤 문서 폴더에 맞을 수 없는 id(SHA-256 앞 12바이트)를 주고 URL을 돌려줌
- 처리기: `/<id>/` 아래 경로를 문서 폴더에 붙여 실제 경로로 바꾸고, 폴더 밖이거나 없는 파일은 404. HTML 응답에는 `<head>` 첫머리에 `html-bridge.js`를 넣음
- 응답 CSP: `default-src 'self'`, 스크립트 `'self' 'unsafe-inline' 'unsafe-eval' blob: https:`, 스타일·글꼴·그림·영상 `'self'`와 `https:`(data·blob 포함), `connect-src 'self'`, `frame-src 'self'`, `form-action 'self'`, `base-uri 'self'`. `nosniff`, `no-store`
- 틀: `sandbox="allow-scripts allow-same-origin allow-forms allow-modals"`. 팝업, top 이동, 내려받기는 막음. `allow-same-origin`은 페이지가 자기 출처(hvdoc)의 자원과 저장소를 쓰게 할 뿐 앱 출처에는 닿지 않음
- 앱 CSP에 `frame-src 'self' hvdoc: http://hvdoc.localhost`를 더함
- 한계: html 문서끼리는 같은 출처 `hvdoc://localhost`를 씀. 다른 html 탭의 폴더를 읽으려면 그 id를 알아야 하므로 맞힐 수 없는 id로 막음
- 다리(`html-bridge.js`): 페이지 스크롤과 크기를 탭 화면에 `postMessage`로 알리고, Alt+1~9·⌘/Ctrl + = - 0·Windows Ctrl+O/W/,를 먼저 받아 넘기고, 페이지가 쓰지 않은 글쇠를 판서 글쇠로 넘김. 펜이 켜진 동안 탭 화면이 보낸 휠만 받아 스크롤함

### 판서·지우기·확대

- `src/ink/ink.ts`: 도구 띠와 SVG 판. 획 매끄럽게·지우기는 upstream `shared/ink.ts`. 「단축키」 설정을 PDF와 같이 씀
- md·ipynb 자리: 블록(`data-line`·`data-cell`) 기준. 가로는 블록 폭 비율, 세로는 블록 위에서 확대를 뺀 픽셀
- html 자리: 페이지의 문서 좌표(스크롤 더함, 확대를 뺌)
- 판서 지우기: md·ipynb·html은 `Ink.clear()`가 모든 획을 한 단계로 지움. PDF는 `markup.clearPage(page)`가 쪽 전체를 덮는 지우개 한 번(`op: 'erase'`, 획 전체, `drawn: true`)을 보냄. `drawn`은 글자 강조(Highlight)를 남기므로 편집할 수 있고 숨기지 않은 Ink만 지우고 실행 취소 한 번으로 돌아옴
- PDF 지우개와 글자 강조: 작업자의 `op: 'erase'`가 Highlight의 QuadPoints도 다룸(`engine.ts` `eraseMark`). 「지나간 부분」은 쪽의 글자 상자로 줄을 나눠 닿은 글자를 빼고 남은 구간을 새 quad로 씀. 글자가 없으면 2pt 조각으로 나눔. 세로쓰기와 돌린 쪽은 글자가 놓인 방향으로 가름(실제 문서로는 확인하지 않음). 자동 시험 `test/erase.test.ts`
- 메뉴: 「도구」 끝에 `clear` 항목. Rust가 셸이 보낸 탭의 `view`로 이름을 고름(PDF 「이 쪽 판서 지우기」, 나머지 「판서 모두 지우기」). 「보기」에 `zoom-reset` 「원래 크기」(⌘/Ctrl+0)를 더함
- Alt+숫자: 셸이 모든 탭 틀의 window에 capture 단계 keydown을 걸어 문서보다 먼저 받음. html 문서 틀 안은 다리가 넘긴 글쇠를 `hvShell.tabKey`로 받음
- 확대·축소(`src/ink/zoom.ts`): PDF의 단계(`geometry.ts` STEPS)와 글쇠·Ctrl+휠을 같이 씀. md·ipynb는 `#v-doc`에 CSS `zoom`, html은 틀을 1/배율 크기로 두고 `transform: scale(배율)`. 메뉴 항목과 글쇠가 둘 다 오면 1초 안의 두 번째는 버림(PDF의 `platform/menu.ts`와 같은 방식)

### 승인 범위와 누적 횟수

- 승인: 워커가 만든 시험 md·ipynb·html·PDF(`/tmp/hvd-md/docs`, `/tmp/hvd-md/site`)만 씀. 주인 문서는 열지 않음
- 타입 검사 2회 중 2회: 1회차 TS1294 2건(고침), 2회차 TS2352 1건(`windowsKey`의 인자 형식을 좁혀 고침, 고친 뒤 다시 검사하지 않음). 그 전 `npx tsc`가 `node_modules` 없이 실행되지 않은 시도 1번은 세지 않음
- Rust 형식 2회 중 2회: 1회차 형식 차이(`cargo fmt`로 맞춤), 2회차 통과
- Rust 린트 2회 중 2회: 1회차 컴파일 오류 2건(`dist` 폴더 없음, `clear_name`의 인자 형식), 2회차 `needless_borrow` 1건(잘못 바꾼 한 줄을 되돌림, 고친 뒤 다시 검사하지 않음)
- 단위 시험 2회 중 1회: 6개 모두 통과
- 로컬 빌드 1회 중 1회: test-driver 기능을 켜고 성공(9.85 MiB)
- 이 Mac 앱 실행 2회 중 2회. 실행마다 앱 저장소 폴더를 백업했다가 되돌림. 시험 파일의 해시는 실행 전후 같음
- Actions 2회 중 0회

### 앱 실행 결과

- 1회차: PDF 판서 지우기 확인. 펜 선 1개 → C → 0개 → 실행 취소 → 1개, 메뉴 「판서 지우기」도 같음. PDF 탭의 메뉴 이름 「이 쪽 판서 지우기 (C)」, 「보기」의 「원래 크기」로 100%(쪽 폭 816px)
- 1회차: md 확대 1.1 → 1.25 → 1.1 → 1(PDF 단계와 같음). md 펜 시험은 시험 코드의 블록 고르기 잘못으로 실패함
- 1회차: ipynb를 셋째 탭으로 여는 중 앱이 끝남(`tokio-rt-worker`에서 「panic in a function that cannot unwind」, 종료 코드 134). 2회차에서 같은 순서를 다시 했을 때는 나지 않음. 원인은 「앱 종료 원인」
- 2회차: html 열기. 문서 틀 주소 `hvdoc://localhost/<id>/test%2Ehtml`, 탭 화면에서 틀 문서에 닿지 못함. 페이지 안에서 잰 값: 스크립트 실행, 폴더 안 CSS·JS·그림 읽음, `data.json` 200, `../outside.txt`와 `%2e%2e/outside.txt` 404, `parent.document` SecurityError, `__TAURI_INTERNALS__` 없음, WebKit 메시지 처리기 0개
- 2회차: html 판서. 펜 획이 휠 300px 스크롤에 맞춰 300px 올라감. 확대 1.1에서 1.1배 자리로 감. C로 지우고 실행 취소로 돌아옴, 메뉴 「판서 모두 지우기 (C)」도 같음. Esc로 보기 도구
- 2회차: md 판서. 획이 확대 1.1·1.25에서 따라 내려가고 원래 크기에서 제자리(412 → 413px). C로 지우고 실행 취소로 돌아옴. ipynb를 넷째 탭으로 열고 판서함
- 2회차: Alt+숫자. 1·2·3은 그 탭으로 감, 없는 9는 아무 일 없음. 탭을 끄면 Alt+1을 받지 않음
- 시험의 펜 획은 합성 이벤트라 `getCoalescedEvents()`가 빈 목록을 주어 점 하나로 그려짐. PDF 뷰어처럼 빈 목록이면 그 이벤트를 쓰도록 고쳤으나 고친 뒤 빌드·실행하지 않음

### 앱 종료 원인

- 실행 없이 macOS 충돌 보고서(같은 빌드, UUID 같음)와 바이너리 디스어셈블, 의존 크레이트 소스를 읽어 찾음
- 꺼진 스레드는 tokio 작업 스레드이고 앱 코드 프레임만 남음. 차례: Tauri의 `tauri://` 화면 파일 처리기(`protocol/tauri.rs`, 응답을 `async_runtime::spawn`에서 보냄) → wry의 응답기(`wkwebview/class/url_scheme_handler.rs`) → `objc2::exception::catch` → `objc_msgSend`(WKURLSchemeTask의 `didReceive…`·`didFinish`) → 풀 수 없는 함수의 중단
- wry는 웹뷰가 이미 멈춘 요청에 늦게 응답할 때 나는 Objective-C 예외를 `objc2::exception::catch`로 잡게 짜여 있음. objc2 0.6.5 문서는 「Rust 코드를 `panic=abort`로 빌드하면 이 예외를 잡을 수 없음」이라고 적음
- 앱의 릴리스 설정이 뼈대(`c61cf4b`)부터 `panic = "abort"`였음. 그래서 탭을 열며 화면 파일 요청이 취소되는 때와 응답이 겹치면 앱이 끝남. 때가 맞아야 나서 2회차에는 나지 않음
- 고침: `src-tauri/Cargo.toml` 릴리스 설정에서 `panic = "abort"`를 뺌. 앱 크기는 9.85 MiB에서 11.50 MiB로 늘어남(test-driver 빌드 기준)
- 0.1.0도 같은 설정이라 같은 종료가 날 수 있음(추정)

### 3회차 확인(2026-12-20, 추가 승인분)

- 타입 검사 3/3, Rust 형식 3/3, Rust 린트 3/3, 단위 시험 2/2(6개 통과) 모두 통과. 로컬 빌드는 누적 2회(추가 승인 1회)로 성공
- 앱 실행 3/3: 1회차와 같은 순서(PDF → md → ipynb 셋째 탭)를 지나 html 넷째 탭까지 열고 끝까지 돎. 앱이 꺼지지 않았고 새 충돌 보고서도 없음
- PDF: C로 펜 선 1개 → 0개, 실행 취소로 1개. md·html: C로 지우고 실행 취소로 돌아옴. md 획이 확대 1.1에서 따라감
- 메뉴 이름이 탭을 따라 바뀜: PDF 「이 쪽 판서 지우기 (C)」, md 「판서 모두 지우기 (C)」, Alt+1로 PDF에 돌아가면 다시 「이 쪽 판서 지우기 (C)」(`menu.rs` 고침이 닿는 길)
- 펜 획이 점이 아니라 선으로 그려짐(md 452×12px, html 512×12px). `getCoalescedEvents` 고침이 닿음
- Alt+1·3·4는 그 탭으로 가고 9는 아무 일 없음
- html 격리 측정은 2회차와 같음
- 확인 필요: html에서 C 뒤 실행 취소로 돌아온 획의 화면 높이가 232px에서 17px로 바뀜. 획 수는 맞음. 그 사이 페이지 스크롤이 바뀐 것으로 보이나 까닭은 확인하지 못함

### 확인하지 못한 것

- `windowsKey` 형식 고침은 타입 검사만 통과함. 이 함수가 일하는 Windows에서는 확인하지 않음
- html 문서 틀 안에 초점이 있을 때의 글쇠 넘김: 합성 글쇠는 다른 출처의 틀 안으로 보낼 수 없어 자동 시험이 하지 못함
- 실제 마우스·펜, 트랙패드 오므리기, 화면 모양(눈으로 보는 확인)
- Windows 전부(WebView2의 `http://hvdoc.localhost`, 파일 연결, 끌어 놓기). Windows에서 경로 없이 md·html을 끌어 놓으면 PDF 뷰어로 가서 열리지 않을 수 있음
- https CDN을 쓰는 html(시험 html은 바깥 자원 없이 만듦)


## 0.2.0 판 넓힌 범위 결과

### 상태

- 2026-12-20 작업 가지 `leekh/feat-viewer-md-ipynb`. Slidev md, 쪽 넘김 판서 지우기, PDF와 같은 툴바·우클릭 판, 끌어 놓기로 열기를 넣음
- 이 Mac 앱 실행(2026-12-20 마지막 회차)에서 툴바 차례·비활성·눌린 색(밝은·어두운 창 모두 PDF와 같은 값), 우클릭 판, 끌어 놓기, Slidev 쪽 넘김, MCP와 툴바 MCP 단추를 확인함
- Windows 끌어 놓기 경로와 Windows 웹뷰 그림은 실행해 보지 않음. Windows 대상 린트는 `ring`의 C 빌드가 이 Mac에 없는 Windows SDK 헤더를 찾아 우리 코드까지 가지 못함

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
- stdio 다리 `mcp::bridge`: `lib.rs run()` 맨 앞에서 `--mcp-stdio`를 보고 갈라짐(한 번만 실행 플러그인보다 먼저). 표준 입력 줄마다 `tools/call`만 앱 서버에 넘기고 나머지는 스스로 답함. 서버가 없으면 도구 결과에 「켜져 있지 않습니다」 오류
- 설정: `store/app.json`의 `mcp`(켜짐), `mcpKey`(접속 키, `getrandom`), `mcpPort`(없으면 47615). 저장소에는 키가 없음
- 더한 크레이트(모두 이미 의존 트리에 있던 판을 직접 씀)
  - `getrandom 0.3.4`: 접속 키
  - macOS: `block2 0.6.2`, `objc2-foundation`·`objc2-core-foundation`·`objc2-app-kit`·`objc2-web-kit 0.3.2`(필요한 기능만): 웹뷰 그림
  - Windows: `webview2-com 0.39.1`, `windows-core`·`windows 0.62.2`: 끌어 놓은 파일 경로(`drop_win.rs`)와 웹뷰 그림
- 평가: `test/mcp-eval.xml`(mcp-builder 4단계 형식, 질문·답 10개). 시험 문서를 연 상태를 전제로 함. API 키가 드는 평가 실행은 하지 않음
- 쪽 넘기기(0.8.0) `viewer_go`: 창 화면 `src/shell/mcp.ts` `turn`이 보이는 탭의 `window.hvMenu`로 `next`·`prev`나 `page:N`을 부르고, 쪽이 바뀌기를 50ms마다 2초까지 봄. `page`는 PDF(upstream `viewerMenu.page`)와 Slidev md(`html/entry.ts` → 다리 `{hv:'go', to}` → `__slidev__.nav.go`)만 있음
- 그림 속 글자(0.8.0) `src-tauri/src/ocr.rs`: 뷰어의 `hvRead.pictures`(PDF는 워커 요청 `pageImages`, mupdf `toStructuredText('preserve-images')`의 그림 블록)가 준 그림 자리를 창 좌표로 바꿔 `viewer_now`의 답에 실어 오면 Rust가 읽음
  - macOS: 그림마다 `snapshot::png`를 배율 2로 찍고 `swift/Ocr.swift`의 `hv_ocr`(Vision)에 PNG를 넘김. 녹화의 `Recorder.swift`와 한 정적 라이브러리로 묶고(`build.rs`) `json`·`hv_rec_free`를 함께 씀. 프레임워크 `Vision`·`ImageIO`를 더 링크함
  - Windows: 웹뷰 전체 PNG를 `SHCreateMemStream` → `CreateRandomAccessStreamOverStream` → `BitmapDecoder`로 풀고, 그림마다 `BitmapTransform`의 `Bounds`로 잘라 `OcrEngine.RecognizeAsync`. `windows` 크레이트 기능 `Globalization`·`Graphics_Imaging`·`Media_Ocr`·`Storage_Streams`를 더함(새 크레이트 없음)
  - 글자 조각(Vision은 줄 조각, Windows는 낱말)을 `lay_out`이 줄로 묶고 들여쓰기·간격을 공백으로 되살림
