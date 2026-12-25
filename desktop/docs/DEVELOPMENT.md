# 개발

- 설계 문서, 빌드 방식, 저장소 짜임

## 설계 문서와 빌드

- 설계 문서: [`DESIGN.md`](../DESIGN.md)(무엇을 만드는지), [`ARCHITECTURE.md`](../ARCHITECTURE.md)(어떻게 만드는지), 화면 방송은 [`docs/broadcast/`](broadcast/)
- 자동 빌드: GitHub Actions 워크플로(`build.yml`)는 2026-12-21부터 꺼 둠. 켜져 있을 때는 수동 실행으로 macOS(Apple 실리콘) `.dmg`와 Windows(x64) 설치 프로그램·포터블 zip을 만들고, `v*` 태그를 올리면 릴리스에 붙였음
- 0.9.0부터 배포 파일은 로컬에서 빌드함. Windows 설치판·포터블은 Windows PC, macOS `.dmg`는 Mac에서 만듦

## 저장소 짜임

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
- `scripts/build.mjs`: 프런트엔드를 esbuild로 묶음
- `.github/workflows/build.yml`: 두 운영체제 자동 빌드(지금은 꺼 둠)
- `DESIGN.md`, `ARCHITECTURE.md`: 설계 문서
- 자세한 짜임은 [`ARCHITECTURE.md`](../ARCHITECTURE.md) 「저장소 구조」
