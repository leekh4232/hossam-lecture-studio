# Hossam Lecture Studio

교안을 강의 영상으로 만드는 앱. AI가 교안을 읽고 대본, 음성, 판서 순서를 만들면, 앱이 그것을 재생하고 MP4 영상으로 만듦

- 소개 페이지: https://hossam.kr/apps/hossam-lecture-studio/
- 사용법: https://hossam.kr/apps/hossam-lecture-studio/manual.html (그림으로 따라 하는 매뉴얼과 예제 파일)
  - PC판에서 열기: 메뉴 「도움말 › 사용법」
  - Android판에서 열기: 첫 화면 오른쪽 위 물음표 단추, 문서 화면의 「더 보기 › 도움말」
- PC판(Windows·macOS)과 Android판을 이 저장소 하나에서 관리함
- 첫 배포(0.1.0) 준비 중이라 받을 수 있는 설치 파일은 아직 없음

## 역할 나누기

- AI(앱 밖): 교안 읽기, 대본 쓰기, 음성 합성, 판서 순서 정하기, 강의 파일로 묶기
- 앱: 강의 파일의 검사, 재생, MP4 영상과 SRT 자막 만들기
- 앱에 없는 것: AI, 음성 합성, 대본 쓰기
- 두 판이 함께 쓰는 강의 파일의 형식: [`docs/LESSON.md`](docs/LESSON.md)

## 지금 되는 일

| 기능 | PC판 | Android판 |
| --- | --- | --- |
| 강의 파일 재생과 영상 만들기 | 됨 | 됨(Slidev md 제외) |
| PDF, md, ipynb, html 보기와 판서 | 됨 | 됨 |
| Slidev 슬라이드 | md, 빌드한 html | 빌드한 html |
| 화면 녹화 | 됨 | 됨 |
| 노트와 플래너 | 없음 | 됨 |
| 화면 방송, AI 연결(MCP) | 됨 | 없음 |

- PC판의 강의 영상은 macOS에서만 확인함. Windows는 자동 빌드만 통과했고 실제로 돌려 보지 않음
- Android판은 강의(PDF, 빌드한 Slidev, html, md, ipynb)의 재생과 MP4 만들기까지 에뮬레이터에서만 확인함. 실제 태블릿과 S펜, 실제 소리는 확인하지 않음

## 폴더 구성

- [`desktop/`](desktop/): PC판(Tauri 2). Windows 11 이상, macOS 13 이상(Apple 실리콘)
- [`android/`](android/): Android판(Kotlin). Android 10 이상 태블릿
- [`docs/`](docs/): 두 판이 함께 쓰는 문서
- 소개 페이지와 사용법의 원본은 공개 저장소 [`leekh4232/hossam-main`](https://github.com/leekh4232/hossam-main)의 `apps/hossam-lecture-studio/`에 있음

## 라이선스

- GNU Affero General Public License 3.0 이상(`AGPL-3.0-or-later`). 전문은 [`LICENSE`](LICENSE)
- 저작권 표시: © 2026 이광호
- 2026-12-25에 옛 앱 Hossam Viewer의 코드로 새로 시작함
