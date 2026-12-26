# Hossam Lecture Studio PC판

![Hossam Lecture Studio: 판서·녹화·방송까지 하는 수업용 문서 뷰어](docs/readme/hero.svg)

- 목표는 AI를 이용한 강의 제작 자동화. AI가 만든 강의 파일을 재생하고 영상으로 만듦
- PDF, md, ipynb, html, Slidev md를 열어 펜으로 판서하고, 화면을 녹화하고, 같은 네트워크의 브라우저로 방송하는 Windows·macOS 프로그램
- 크롬 확장 [Hossam PDF Viewer](https://github.com/leekh4232/hossam-pdf-viewer)를 PC 프로그램으로 옮기고 [Hossam MD Viewer](https://github.com/leekh4232/hossam-md-viewer)의 md 화면과 테마를 더함
- 가벼운 실행 파일과 적은 메모리를 목표로 Tauri 2로 만듦

## 핵심 기능

![핵심 기능: 문서 보기, 펜 판서, 판서 포함 PDF, 영상 녹화, 화면 방송, AI 연결(MCP)](docs/readme/features.svg)

- 다섯 형식 모두 같은 자리의 상단 툴바와 우클릭 도구 판을 씀
- 여러 문서를 탭으로 열고, 파일을 창에 끌어 놓아도 열림
- 녹화는 운영체제 압축기만 쓰고, 방송은 인터넷 서버나 외부 서비스를 거치지 않음

## 열 수 있는 형식

![열 수 있는 형식과 형식별 판서·PDF 내보내기](docs/readme/formats.svg)

- PDF: 메모, 쪽 관리, 암호와 권한, 인쇄, 발표 모드. 바뀐 부분만 덧붙여 저장해 410MB PDF도 저장하고 다시 엶(옛 앱으로 macOS에서 확인)
- md·ipynb: 색상 테마 9종, 스타일 테마 6종, 목차, 미니맵, 북마크, 본문 폭 설정(툴바에서 기본·와이드·가득 채움, 고른 값 기억), 수식(인터넷 없이 됨)
- Slidev md: PC의 Node(22.22.0 이상)와 Slidev로 띄움. 없으면 물은 뒤 앱 자료 폴더에 설치함
- 외부 URL(http·https 주소) 열기는 아직 없음

## 영상 녹화

![영상 녹화 흐름: 시작, 범위, 카운트, 녹화, MP4 저장](docs/readme/recording.svg)

- macOS 13 이상과 Windows에서 됨
- 멈춘 시간은 영상에서 빠지고, 녹화 정보 창은 영상에 담기지 않음
- 녹화 범위 창의 마이크·운영체제 소리 크기 막대로 녹화 전 소리 점검
- 녹화 범위 창과 녹화 정보 창은 끌어서 위치 이동
- 녹화 정보 창은 최소화와 마지막 위치 기억 지원(다시 열기: Windows 작업 표시줄, macOS Dock)
- Windows는 녹화 중 앱이 갑자기 꺼지면 그 녹화를 잃음. macOS는 10초 단위로 그때까지의 녹화가 남음

## 강의 파일로 영상 만들기

- AI가 만든 강의 파일(문서, 장면마다의 음성, 판서 순서)을 열어 재생하고 MP4 영상과 SRT 자막으로 저장
- 유튜브 자료: 제목, 챕터와 근거 자료의 주소를 넣은 설명, 표지 그림을 영상과 함께 저장
- 완성본 확인: 만든 영상과 점검 결과를 함께 보고 승인하거나, 고칠 장면을 골라 음성이나 편집 화면으로 돌아감. 승인한 뒤 영상이나 자료, 강의가 바뀌면 다시 확인
- 유튜브에 올리기: 승인한 영상을 표지, 자막과 함께 자기 채널에 올림. 비공개, 일부 공개, 공개 가운데 고름. 처음 한 번 자기 구글 프로젝트를 만들어 연결해야 하며, 창에서 차례를 안내함. 실제 유튜브에 올려 보는 확인은 아직 하지 않음
- 멈춤 문제: 재생하면 음성 뒤에 멈춰 답을 기다리고, 영상에서는 남은 시간 뒤에 정답을 보임
- 장면 편집: 재생하다 멈춘 자리에서 판서, 대본, 자막, 챕터, 멈춤 문제, 장면 차례를 고쳐 저장. 원래 내용은 따로 남음
- 손으로 쓴 판서를 쓴 속도 그대로 재생하고 영상에 담음
- 화면을 녹화하지 않고 한 장씩 그려, 만드는 동안 다른 일을 해도 영상에 나타나지 않음
- 수업을 강의로 저장: 수업하는 동안의 목소리, 쪽 넘김, 펜 판서를 강의 파일로 만들어, 화면을 찍은 영상과 달리 장면마다 고칠 수 있음(PDF, Slidev)
- 강의 만들기: 주제와 대상을 적거나 이미 있는 교안을 골라 빈 초안을 만들고, 연결한 AI에게 보낼 글을 복사함. 슬라이드와 대본은 AI가 씀
- 대본 확인: AI가 음성을 만들기 전에 쓴 초안을 슬라이드와 함께 읽고, 문장을 고치거나 부탁을 남기고, 승인함. 승인한 뒤 바뀐 장면은 따로 표시
- 대본 녹음: 승인한 초안을 슬라이드와 함께 한 문장씩 읽어 녹음하면, 자막과 판서의 시각까지 맞춘 강의 파일로 묶음. 다시 만들어도 장면 편집에서 고친 것이 남음
- 컴퓨터로 음성 만들기: 승인한 초안을 내 목소리나 준비된 목소리로 읽게 하고, 만든 문장마다 받아써서 대본과 견줌. 모두 이 컴퓨터 안에서 만듦. 모델은 설정 「음성」에서 따로 받음(목소리 하나에 약 5GB, 받은 뒤 약 3GB). Windows에서는 프로세서로 만들어 맥보다 훨씬 느림(코어 4개 컴퓨터에서 10문장에 약 9분)
- 문서는 PDF, Slidev(md, 빌드한 html), html, md, ipynb. Slidev md에는 Node와 Slidev가 필요함
- Windows 11에서 만든 영상의 길이·장 수·자막이 macOS와 같음(ARM 가상 컴퓨터에서 x64판으로 확인). 글꼴이 달라 글자 모양은 조금 다름
- 여는 법과 AI 도구: [`docs/FEATURES.md`](docs/FEATURES.md) 「강의 파일」, 파일 형식: [`docs/LESSON.md`](../docs/LESSON.md)

## 화면 방송

![화면 방송 흐름: Hossam Lecture Studio에서 같은 네트워크를 거쳐 시청자 브라우저로](docs/readme/broadcast.svg)

- 화질은 1080p 30fps(권장, 기본값), 1080p 15fps, 720p 30fps, 720p 15fps 가운데 고름. 고른 화질은 다음 방송에서 처음 골라짐
- 같은 네트워크(서브넷)의 기기만 들어옴. 입장 코드와 주소는 방송할 때마다 새로 만듦
- 옛 앱의 측정: 1080p 15fps에서 시청자 쪽 평균 15.0fps, 지연 약 0.25초, 앱 CPU 0.4% 이하(Windows 11 PC 한 대, 같은 PC의 Edge가 시청자)
- 아직 확인하지 않음: 다른 기기·Edge가 아닌 브라우저에서 보기, 시청자 30명, 교실 Wi-Fi, macOS의 방송
- 자세한 설계: [`docs/broadcast/`](docs/broadcast/)

## AI 연결(MCP)

![AI 연결(MCP): 이 컴퓨터의 AI가 로컬 MCP 서버로 Hossam Lecture Studio의 문서를 읽음](docs/readme/mcp.svg)

- 환경 설정 「AI 연결(MCP)」 스위치나 툴바의 「AI와 대화」 단추로 켬. 기본은 꺼져 있음
- 「AI와 대화」는 이 컴퓨터의 Claude, Codex, Gemini CLI, GitHub Copilot CLI를 찾아 연결한 채로 엶. Windows에서는 아직 확인하지 않음
- 그림 속 글자는 운영체제 글자 인식(macOS Vision, Windows.Media.Ocr)으로 이 컴퓨터 안에서만 읽음
- 「AI 판서」를 따로 켜면 연결한 AI가 보이는 문서 위에 형광펜, 밑줄, 동그라미, 네모, 화살표를 차례로 그림. 화면에만 보이고 파일에 저장하지 않음. 기본은 꺼져 있음
- 「강의 파일」을 따로 켜면 연결한 AI가 강의 파일을 검사하고 재생하고 영상으로 만듦. 음성을 만들기 전의 초안([`docs/DRAFT.md`](../docs/DRAFT.md))을 쓰는 방법도 받고, 검사하고, 대본 확인 화면으로 엶. 승인된 초안은 사용자가 골라 둔 목소리로 음성과 강의를 만듦. 승인은 사람만 함. 기본은 꺼져 있음
- 쪽 넘기기, AI 판서, 강의 파일 말고는 화면을 바꾸지 않음. 문서·사람이 그린 판서·설정은 고치지 않음

## 불편한 점 보내기

- 메뉴 「도움말」이나 설정 「정보와 라이선스」에서 열어, 앱에서 쓴 글을 이 저장소에 공개 이슈로 등록(GitHub 로그인 필요)
- 함께 보내는 정보는 앱과 운영체제의 이름·버전 한 줄뿐. 열린 문서의 이름과 경로는 보내지 않음
- 「전송」을 누를 때만 `github.com`과 `api.github.com`에 연결함
- 로그인 정보는 macOS 키체인, Windows 자격 증명 관리자에 보관
- 실제 로그인과 이슈 등록은 이 앱에서 아직 확인하지 않음

## 지원 환경과 받기

![지원 환경과 받을 파일: Windows setup.exe와 포터블 zip, macOS dmg](docs/readme/platforms.svg)

- 아직 받을 수 있는 설치 파일이 없음. 첫 판을 내면 [릴리스](https://github.com/leekh4232/hossam-lecture-studio/releases?q=desktop-v)에 `desktop-v`로 시작하는 태그로 올림
- 받을 파일 셋: macOS `.dmg`, Windows 설치 `setup.exe`, Windows 포터블 `.zip`
- 누구나 로그인 없이 무료로 받음
- Apple 공증과 Windows 코드 서명을 하지 않아 처음 열 때 운영체제 경고가 나옴. 푸는 법은 [`docs/DISTRIBUTION.md`의 「처음 열 때 운영체제 경고」](docs/DISTRIBUTION.md#처음-열-때-운영체제-경고)
- 새 판은 앱 안 자동 업데이트로 받음. 받아 설치하는 과정은 아직 확인하지 않음

## 단축키

![주요 단축키](docs/readme/shortcuts.svg)

## 문서

- [`docs/FEATURES.md`](docs/FEATURES.md): 형식별·기능별 동작과 알려진 한계 전체
- [`docs/RELEASES.md`](docs/RELEASES.md): 판 기록과 판마다의 「확인」 기록
- [`docs/DISTRIBUTION.md`](docs/DISTRIBUTION.md): 배포 계획과 Windows 포터블판
- [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md): 설계 문서, 빌드 방식, 저장소 짜임
- [`DESIGN.md`](DESIGN.md)(무엇을 만드는지), [`ARCHITECTURE.md`](ARCHITECTURE.md)(어떻게 만드는지)

## 라이선스

- GNU Affero General Public License 3.0 이상(`AGPL-3.0-or-later`). 전문은 [`LICENSE`](LICENSE)
- PDF 엔진 MuPDF(mupdf.js)가 AGPL이고, 원본 PDF 확장도 AGPL-3.0-or-later임
- Hossam MD Viewer에서 가져오는 코드는 MIT이고 원래 저작권 표시와 함께 둠
- 음성 도구 [qwentts.cpp](https://github.com/ServeurpersoCom/qwentts.cpp)와 ggml, 받아쓰기 도구 [whisper.cpp](https://github.com/ggml-org/whisper.cpp)는 MIT이고 원래 저작권 표시와 함께 둠
- 저작권 표시: © 2026 이광호

## 관련 저장소와 폴더

- [`leekh4232/hossam-pdf-viewer`](https://github.com/leekh4232/hossam-pdf-viewer): 원본 크롬 확장(PDF)
- [`leekh4232/hossam-md-viewer`](https://github.com/leekh4232/hossam-md-viewer): 원본 크롬 확장(md·ipynb)
- [`leekh4232/open-with-slidev`](https://github.com/leekh4232/open-with-slidev): Slidev 찾기 규칙과 한 파일 HTML 빌드를 따르는 VS Code 확장
- [`android/`](../android/): 이 저장소에서 함께 관리하는 Android판
