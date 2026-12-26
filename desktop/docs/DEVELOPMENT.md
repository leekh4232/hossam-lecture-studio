# 개발

- 설계 문서, 빌드 방식, 폴더 짜임

## 설계 문서와 빌드

- 설계 문서: [`DESIGN.md`](../DESIGN.md)(무엇을 만드는지), [`ARCHITECTURE.md`](../ARCHITECTURE.md)(어떻게 만드는지), 화면 방송은 [`docs/broadcast/`](broadcast/)
- 자동 빌드: GitHub Actions 워크플로(저장소 루트의 `.github/workflows/desktop.yml`)가 PR과 수동 실행에서 macOS(Apple 실리콘) `.dmg`와 Windows(x64) 설치 프로그램·포터블 zip을 만들고, `desktop-v*` 태그를 올리면 릴리스에 붙임
- PR은 `desktop/`이나 그 워크플로가 바뀔 때만 돎. 서명 비밀값이 없으면 업데이트 파일 없이 설치 파일만 만듦

## 폴더 짜임

- `src/`: 프런트엔드. PDF 창 진입점, md·ipynb 화면 `md/`, html·Slidev 화면 `html/`, Slidev md 알아보기 `slidev/`, 판서·확대·툴바 `ink/`, 크롬 API를 대신하는 `platform/`(파일, 저장소, 글꼴, 창. 「화면 모양」의 `look.ts`·`look.css`·`look-page.css`도 여기에 있음), 방송 제어 창 `broadcast/`, 「불편한 점 보내기」 창 `feedback/`, 자동 실행 시험 `test/`
- `src-tauri/`: Rust 쪽. 파일·저장소·글꼴·문서 창 명령, Slidev 찾기·띄우기·설치, 한 번만 실행, 파일 연결, 녹화 `src/record/`, 방송 `src/broadcast/`, 녹화·방송이 함께 쓰는 화면 받기 `src/capture/`, 시청자 페이지 `broadcast-viewer/`, 「불편한 점 보내기」의 로그인과 등록 `src/feedback/`
- `upstream/`: 원본 확장에서 가져온 코드와 기준 커밋(`UPSTREAM.json`). PDF 확장 일부와 md 확장의 화면
- AI 판서(`viewer_draw`)가 지나는 길
  - `src-tauri/src/mcp.rs`: 도구 정의, 「AI 판서」 스위치(앱 설정 `mcpDraw`) 확인, 자료를 그대로 창 화면에 넘김
  - `src/shell/mcp.ts`: 보이는 탭 뷰어의 `window.hvDraw`를 부름
  - `src/ink/drawing.ts`: 자료 검사, 대상 찾기, 재생, 지우기. 자료의 타입은 `Script`·`Step`·`Target`, 쓰는 법은 [`docs/FEATURES.md`](FEATURES.md) 「AI 판서」
  - `src/ink/marks.ts`: 모양과 자라나는 획의 계산. 흔들림은 자료에서 뽑은 씨앗으로 정해 같은 자료가 같은 모양이 됨
  - 자리 찾기(`Board`): PDF는 `src/pdf/board.ts`, md·ipynb는 `src/md/entry.ts`, html·Slidev는 `src/html/entry.ts`와 `html-bridge.js`
  - `src-tauri/src/places.js`: 화면의 글과 그림 찾기. md 화면과 html·Slidev 페이지가 함께 씀
- 수식: `src/md/math.ts`가 원본의 렌더러를 감싸 원문의 수식을 가린 뒤 화면에서 KaTeX로 그림. 찾기·그리기·줄이기는 저장소 루트의 `docs/math/math.js`와 `math.css`를 옮기지 않고 그대로 묶어 씀. 멈춤 문제는 캔버스에 그리므로 `src/lesson/formula.ts`가 KaTeX가 놓은 글자와 선의 자리를 읽어 다시 그림. 보기(`docs/math/cases.json`)는 `test/math.test.ts`로 시험함
- 강의 파일이 지나는 길. 형식은 저장소 루트의 [`docs/LESSON.md`](../../docs/LESSON.md)
  - `src/lesson/lesson.ts`: `lesson.json` 검사, 장면·판서·자막의 시각 계산, SRT. 화면과 떨어진 순수한 계산이라 `test/lesson.test.ts`로 시험함
  - `src/lesson/looks.ts`: 자동 점검(잘린 글, 작은 글, 어긋난 판서, 음성의 길이). 화면과 떨어진 계산이라 `test/looks.test.ts`로 시험함
  - `src/lesson/load.ts`: 문서와 음성을 읽고 강의 전체를 검사함. PDF의 쪽은 여기서, 나머지 문서의 화면은 `src/lesson/stage.ts`로 받음
  - `src-tauri/src/lesson/stage.rs`, `stage.js`: 숨은 창에 문서를 열어 장면마다의 화면을 PNG로 뽑고 판서 대상의 자리를 잼
  - `src/md/lesson.ts`: 그 창이 여는 md·ipynb 화면
  - `src/lesson/picture.ts`: 어느 시각의 화면 한 장을 그림. 재생과 영상이 함께 씀
  - `src/lesson/player.ts`, `entry.ts`, `lesson.html`: 재생 탭
  - `src/draft/`: 초안(`draft.json`)의 검사, 대본 확인 화면, 승인 뒤 바뀐 것 찾기, 대본 녹음. 자세한 것은 [`ARCHITECTURE.md`](../ARCHITECTURE.md)의 「초안」
  - `src/shell/lesson.ts`: 영상 만들기의 차례와 진행 판, MCP `lesson_*`의 답
  - `src-tauri/src/lesson/`: 강의 폴더·묶음 안의 파일만 읽기, 운영체제 압축기로 MP4 쓰기(macOS `swift/Lesson.swift`, Windows `win.rs`)
- md 화면의 시험(`test/md-page.test.ts`, `test/md-render.test.ts`): 빌드한 `dist/`를 창 없는 크롬에서 엶. 환경 변수 `CHROME`에 크롬 실행 파일의 자리를 적었을 때만 돌고, 없으면 건너뜀. 먼저 `npm run build:web`
- 창을 띄우지 않는 시험: `--features test-driver`로 만든 앱을 `HV_TEST_HIDDEN=1`로 켬. 창·Dock 아이콘 없이 돌고 앞으로 나오지 않음. 숨은 웹뷰는 화면 갱신(`requestAnimationFrame`)이 멈추고 타이머가 느려짐
- 음성 도구: `src-tauri/src/speech/`와 Git 서브모듈 `upstream/qwentts.cpp`, `upstream/whisper.cpp`. 저장소를 받은 뒤 `git submodule update --init --recursive`를 한 번 하고, CMake가 있어야 함. 자세한 것은 [`ARCHITECTURE.md`](../ARCHITECTURE.md) 「음성 도구」
- `scripts/build.mjs`: 프런트엔드를 esbuild로 묶음
- `../.github/workflows/desktop.yml`: 두 운영체제 자동 빌드
- `DESIGN.md`, `ARCHITECTURE.md`: 설계 문서
- 자세한 짜임은 [`ARCHITECTURE.md`](../ARCHITECTURE.md) 「저장소 구조」
