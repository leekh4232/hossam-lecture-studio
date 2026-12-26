# Hossam Lecture Studio Android판

- 안드로이드 태블릿에서 강의 자료(PDF, 마크다운, Jupyter 노트북, HTML)를 열어 S펜으로 판서하고 녹화하는 앱
- 목표는 AI를 이용한 강의 제작 자동화임. AI가 만든 강의 파일(PDF, 빌드한 Slidev html, html, md, ipynb)을 재생하고 영상으로 만듦. 수업하면서 말하고 판서한 것도 강의 파일로 저장함
- 상태: 0.1.0 개발 중(2026-12-26). 받을 수 있는 설치 파일은 아직 없음
- Hossam Viewer의 코드를 재사용해 새로 시작한 앱임. 옛 앱의 설정과 자료를 이어받지 않고, 옛 앱과 따로 설치됨

## 지금 되는 일

- PDF: 보기, 찾기, 메모, 판서, 양식, 쪽 정리, 암호, 인쇄, 발표. 메모와 판서는 PDF 표준 주석으로 같은 파일에 저장함
- md와 ipynb: PC판과 같은 모양으로 보고 판서함. 판서는 원본에 저장하지 않고 새 PDF로 내보냄
- html: 문서의 모양과 스크립트를 살려 보고 판서함. Slidev로 빌드한 html은 쪽을 넘기며 봄. 판서는 저장하지 않음
- 노트 5종(빈 노트, 줄, 모눈, 점, 리갈패드)과 월간·주간 플래너
- 화면 모양 세 가지: 한 줄 정리(처음 값), 무대, 필통
- 탭과 폴더 트리. 기기의 파일을 그 자리에서 열고 앱 안 보관소로 가져오지 않음
- 녹화: 보고 있는 문서를 마이크·기기 소리와 함께 MP4로 담음. 앱의 도구는 영상에 들어가지 않음
- 강의 파일(`.lecture`나 `lesson.json`이 든 폴더. 문서는 PDF, 빌드한 Slidev html, html, md, ipynb): 전체 검사, 음성에 맞춘 쪽 넘김과 판서의 재생, 멈춤 문제와 챕터, 손으로 쓴 판서, MP4와 SRT, 챕터 목록 만들기, 장면 편집. 형식은 [`docs/LESSON.md`](../docs/LESSON.md)
  - 영상은 화면을 찍지 않고 그려서 만들어, 만드는 동안 다른 앱을 쓰거나 화면을 꺼도 됨. `Movies/Hossam Lecture Studio`에 저장함
- 대본 확인(`draft.json`이 든 폴더): PC에서 AI가 쓴 강의 초안의 장면마다 판서까지 그린 슬라이드와 문장, 근거, 확인할 까닭을 보고, 문장을 고치고 부탁을 남기고 승인함. 형식은 [`docs/DRAFT.md`](../docs/DRAFT.md)
  - 승인은 그 기기에만 남음. PC판에서 음성을 만들려면 PC판에서 다시 승인해야 함
  - 고치기와 승인은 실제 파일로 연 초안에서만 됨(「모든 파일에 대한 접근」). 초안의 시작, AI 연결, 음성 만들기는 PC판에만 있음
- 수업을 강의로 저장(PDF, 빌드한 Slidev html): 문서의 「더 보기」에서 시작함. 수업하는 동안의 목소리, 쪽 넘김, 펜과 형광펜 판서를 장면으로 나눠 `Documents/Hossam Lecture Studio/<제목>` 폴더의 강의로 만듦
  - 화면을 찍지 않으므로 화면 기록 허락을 묻지 않고 마이크 권한만 씀. 마이크에 들어온 학생의 목소리도 함께 녹음됨
  - 다른 앱으로 나가거나 화면이 꺼져도 녹음이 이어지고, 알림에서 멈추거나 끝낼 수 있음. 전화처럼 시스템이 마이크를 막으면 멈추고 알림
  - 수업 중에 앱이 꺼지면 그때까지의 것을 다음에 켤 때 강의로 마무리함
  - 앱은 녹음을 밖으로 보내지 않음. 문서 폴더를 클라우드와 동기화하는 앱을 쓰면 그 서비스로 올라갈 수 있음
- PC판과 다른 점: 화면 방송, AI 연결(MCP)·AI와 대화, Slidev md 바로 띄우기 없음

## 설치

- Android 10 이상, 64비트(arm64-v8a) 태블릿용. 플레이 스토어에는 없음
- 첫 릴리스가 나오면 [GitHub 릴리스](https://github.com/leekh4232/hossam-lecture-studio/releases)에서 태그가 `android-v`로 시작하는 것의 apk를 받음. PC판도 같은 곳에 올라옴

1. 태블릿에서 apk 파일을 받아 누름
2. 「출처를 알 수 없는 앱」 안내가 나오면 설정에서 허락하고 돌아와 설치함
3. 플레이 프로텍트가 모르는 개발자라고 알리면 「자세히」에서 설치를 이어 감

- 새 판은 앱이 알려 주며, 지우지 않고 덮어 설치함. 앱을 지우면 북마크, 서명, 최근 목록도 지워짐
- html을 보려면 Android System WebView 152 이상이 필요함
- 확인하지 못한 기능이 있어, 중요한 PDF는 사본으로 먼저 써 보기를 권함

## 확인한 것과 확인하지 못한 것

- 자동 빌드로 확인한 것: 형식 검사, lint, 단위 시험, 디버그 빌드
- 에뮬레이터(안드로이드 17, 2560×1600)에서 확인한 것(2026-12-25, 디버그 빌드): 새 이름과 패키지로 설치와 실행, PDF 판서의 저장과 다시 열기, md·ipynb·html 열기, 화면 모양 세 가지, PDF·md·html 녹화가 `Movies/Hossam Lecture Studio`에 저장되는 것
  - html은 시스템 웹뷰 145에서 업데이트 안내가 나오고, 웹뷰 162에서 열리며 판서가 스크롤을 따라감
  - 강의 파일: 재생, 장면 옮기기, 자막, 멈춘 동안의 판서, 검사의 오류와 경고, 영상 만들기와 취소. 만든 영상 둘은 PC판의 영상과 견주어 음성이 시작하는 때가 원본과 0.1ms 안에서 맞고 자막 파일이 같음. 홈으로 나가고 화면을 꺼도 이어짐
  - Slidev html, html, md, ipynb 강의: 직접 만든 강의 일곱 개의 영상을 PC판과 견주어 길이, 장 수, 자막 파일이 같고 판서가 정한 글과 그림 위에 있음. 글꼴이 달라 줄바꿈은 다를 수 있음([`docs/LESSON.md`](../docs/LESSON.md) 「알려진 한계」)
  - 멈춤 문제와 챕터: PDF, 빌드한 Slidev html, html 강의에서 멈춤, 보기 고르기, 계속, 건너뛰기, 자리 옮기기와 영상. 검사의 오류와 경고는 PC판과 같은 강의로 견주어 문구와 차례가 같음. 문제의 수식(2026-12-26)은 재생, 영상, 장면 편집에서 보고 PC판의 영상 그림과 견줌
  - 손으로 쓴 판서와 장면 편집: PDF, 빌드한 Slidev html, html 강의에서 판서 고르기·옮기기·크기·더하기·지우기, 시각, 장면의 대본·챕터·차례·지우기, 되돌리기, 저장. 폴더 강의와 `.lecture`의 처음 원본 남기기, 다른 프로그램이 고친 파일의 알림, 권한이 없을 때 다른 이름으로 저장
  - 대본 확인(2026-12-26): 직접 만든 초안 여섯 개로 보기, 검사, 문장의 판서 다시 그리기, 고치기·더하기·지우기, 확인함, 부탁, 되돌리기, 저장과 처음 원본 남기기, 다른 프로그램이 고친 파일의 다시 읽기와 덮어쓰기 묻기, 승인과 바뀐 장면, 앱을 껐다 켠 뒤의 승인, 폴더만 고른 초안. 가로와 세로, 폰 크기, 화면 모양 세 가지. 검사의 문구와 차례, 단계, 어림한 길이는 무작위로 만든 초안과 강의 30,000개로 PC판의 코드와 견줌
  - 이미 있는 강의 파일을 골라 덮어쓰는 다른 이름으로 저장: 더 큰 옛 파일의 뒤가 남지 않고, 이름이 겹치면 `이름 (1).lecture`로 만들어 이어서 엶
  - 수업을 강의로 저장(2026-12-26, 릴리스 빌드): PDF와 빌드한 Slidev html에서 쪽과 클릭마다 나뉜 장면, 펜·형광펜·지우개·실행 취소의 시각, 멈춘 동안의 판서가 빠지는 것, 저장하지 않은 판서로 시작하기, 홈과 화면 끔, 알림의 단추, 마이크가 막힌 때의 멈춤과 알림, 앱을 강제로 끈 뒤의 마무리, 화면 모양 세 가지의 단추, 만든 강의의 재생과 영상
  - 남이 만든 html 강의: 인터넷, 기기의 다른 파일, 앱의 기능에 닿으려는 시험 문서가 모두 막힘
  - 정식 서명한 릴리스 빌드(R8): PDF, Slidev, html, md, ipynb 강의의 검사와 영상 만들기, Slidev 강의의 재생, PDF 판서의 저장과 다시 열기, 앱이 꺼진 뒤 판서 되살리기, PDF·md·html 녹화. 강의를 검사하는 동안에도 녹화가 이어짐
  - 읽지 못한 그림의 오류와 인터넷 주소의 경고: 같은 강의로 PC판과 견주어 종류와 문구가 같음. 다른 점과 까닭은 [`docs/LESSON.md`](../docs/LESSON.md) 「알려진 한계」
  - 수식(2026-12-26, 웹뷰 162): 공용 시험 문서 `docs/math/sample.md`와 `sample.ipynb`의 보기, 긴 수식 넘기기, 글 고르기와 복사, 판서 포함 PDF, 화면 낭독에 넘기는 글, 두 문서로 만든 강의의 영상에서 판서가 수식 위에 놓이는 것
- 확인하지 못한 것: 실제 태블릿과 S펜, TalkBack이 수식을 읽는 소리, 녹화와 강의와 수업 녹음의 실제 소리(에뮬레이터는 소리를 끄고 봄), 수업 중에 온 전화, 유선·USB 마이크, 안드로이드 10의 수업 저장과 대본 확인, 기기의 자동 백업에서 빠지는 것, 태블릿의 압축기로 만든 강의 영상, 새 판 받기와 설치
- 태블릿에서 볼 목록: [`docs/TABLET-CHECK.md`](docs/TABLET-CHECK.md)

## 문서

- [`DESIGN.md`](DESIGN.md): 목적, 화면 모양, 더할 기능·뺄 기능, 기술 선택, 데이터 형식, 보안, 알려진 한계
- [`ARCHITECTURE.md`](ARCHITECTURE.md): 코드 구조, 빌드, 기능별로 정한 것과 까닭
- [`mockup/index.html`](mockup/index.html): 처음 화면 시안(S1~S34). 배치는 `DESIGN.md` 「화면 모양」이 먼저임

## 기술

- Kotlin, Jetpack Compose와 Material 3
- PDF 엔진: MuPDF 안드로이드 라이브러리(`com.artifex.mupdf:fitz`)
- 펜 입력: Jetpack Ink API
- md와 ipynb 화면: 안드로이드 웹뷰와 [Hossam MD Viewer](https://github.com/leekh4232/hossam-md-viewer) 0.1.12(980d19e, MIT)의 화면. 그 안에 marked, highlight.js, DOMPurify가 들어 있음. 수식은 앱에 담은 [KaTeX](https://katex.org) 0.19.2(MIT)로 그리고, 쓰는 법은 [`docs/MATH.md`](../docs/MATH.md)에 있음
- html 화면: 안드로이드 웹뷰. 문서와 주고받는 스크립트(`html-bridge.js`)의 쪽 넘김 부분은 이 저장소의 PC판(`desktop/`)에서 옮김
- 최소 안드로이드 버전: Android 10(API 29)
- 영상 녹화: 안드로이드의 `MediaProjection`, `MediaCodec`, `MediaMuxer`만 씀. 마이크와 알림 권한은 녹화를 처음 누를 때만 묻고, 거절해도 소리와 알림 없이 녹화함. 수업 저장은 마이크 권한이 있어야 시작함
- 강의 영상: 안드로이드의 `MediaCodec`, `MediaMuxer`로 H.264와 AAC를 만듦. 새 라이브러리 없음
- 「모든 파일에 대한 접근」 권한은 폴더 트리로 파일을 열고 넘겨받은 파일의 원래 자리에 저장하는 데만 씀. 안드로이드 설정에서 직접 켜야 하고, 켜지 않아도 문서 고르기 창으로 열고 사본(`Documents/Hossam Lecture Studio`)으로 저장함. 안드로이드 10에는 이 권한이 없음
- 인터넷 권한은 새 판 확인과 받기, 불편한 점 보내기에만 씀
  - 새 판 확인과 받기: GitHub에 GET만 보내고 기기 정보, 계정, 문서 이름은 싣지 않음. 앱을 켤 때의 확인은 설정에서 끔
  - 불편한 점 보내기: 「전송」을 누를 때만 GitHub에 연결함. 쓴 제목과 내용, 앱 판과 안드로이드 판 한 줄이 PC판과 함께 쓰는 이 저장소의 공개 이슈로 등록되고 보낸 GitHub 계정이 보임. 기기 이름과 문서 이름은 싣지 않음. 로그인 정보는 기기 안에 암호화해 두고 로그아웃하면 지움
- 문서는 인터넷에 연결하지 못함. md와 ipynb 안의 스크립트와 바깥 주소 그림은 막음. html의 스크립트는 앱과 떼어 놓은 틀 안에서만 돌고, 바깥 주소의 글꼴·그림·스크립트는 불러오지 않음
- 앱은 문서 내용을 밖으로 보내지 않음. 안드로이드의 웹뷰 부품(Android System WebView)이 구글에서 제 실험 설정을 받는 연결(`clientservices.googleapis.com`)은 앱이 아니라 그 부품이 하는 것이라 앱에서 끄지 못함
- html(Slidev로 빌드한 것 포함)은 안드로이드 시스템 웹뷰 152 이상에서만 엶. 그보다 낡은 웹뷰는 문서의 외부 연결을 다 막지 못해, 열지 않고 웹뷰를 업데이트하라고 알림. md와 ipynb는 88 이상에서 엶

## 개발 환경

- Android Studio 없이 명령줄 SDK만 씀. 2026-12-19에 macOS(Apple Silicon)에 맞춤

### 빌드

- `android/` 폴더에서 Gradle 래퍼(9.9.4)로 빌드함. `ANDROID_HOME`이 잡혀 있어야 함
- 디버그 APK: `./gradlew assembleDebug`. 결과는 `app/build/outputs/apk/debug/app-debug.apk`
- 단위 시험(JVM): `./gradlew test`
- 웹 화면의 스크립트 시험(Node 22 이상): `node --test "feature/document/src/test/js/*.test.mjs"`
- 디버그 앱의 앱 ID는 `kr.hossam.lecturestudio.android.debug`. 릴리스 앱과 따로 설치되고, 새 판을 받아 설치하지 못함
- 릴리스 APK: `./gradlew assembleRelease`. `~/.hossam-lecture-studio-android/signing.properties`(`storeFile`, `storePassword`, `keyAlias`, `keyPassword`)가 있으면 정식 서명한 `app/build/outputs/apk/release/app-release.apk`, 없으면 서명 없는 `app-release-unsigned.apk`
- Windows는 `gradlew.bat assembleDebug`
- 자동 빌드: 저장소 루트의 `.github/workflows/android.yml`. `android/`나 그 파일이 바뀐 main push와 Pull Request에서만 돌고, 디버그 APK를 아티팩트 `hossam-lecture-studio-android-debug-apk`로 올림

### 릴리스

- PC판과 릴리스를 함께 쓰므로 태그를 판마다 나눔. Android판은 `android-v0.1.0` 꼴임
- 앱은 미리 보기 릴리스 `android-updater`(「Android판 자동 업데이트용」)의 `latest.json` 하나만 읽고, 거기 적힌 `android-v` 릴리스의 APK를 받음. `latest.json`을 올려야 새 판이 앱에 보임
- 서명 키는 이 앱만의 것이며 `~/.hossam-lecture-studio-android/`에 있음(2026-12-25에 만듦). 저장소와 GitHub에 올리지 않으므로 릴리스 APK는 키가 있는 컴퓨터에서 만듦. 키를 잃으면 설치된 앱을 업데이트할 수 없으므로 폴더를 따로 백업해 두어야 함

1. `app/build.gradle.kts`의 `versionName`과 `versionCode`를 함께 올림
2. 정식 서명한 릴리스 APK를 `hossam-lecture-studio-android-0.1.0.apk` 꼴의 이름으로 만듦
3. 바뀐 것을 글 파일(`notes.txt`)로 적고 `latest.json`을 만듦. 판 번호, `versionCode`, 크기, sha256은 스크립트가 APK에서 읽고, 앱이 받지 않을 것이면 만들지 않고 까닭을 알림

   ```sh
   python3 tools/make_latest_json.py hossam-lecture-studio-android-0.1.0.apk notes.txt latest.json
   ```

4. 스크립트가 보여 준 서명이 지난 판과 같은지, `versionCode`가 지금 올라가 있는 `latest.json`의 것보다 높은지 봄
5. 태그 `android-v0.1.0`의 정식 릴리스에 그 APK를 이름 그대로 올림
6. `latest.json`을 `android-updater` 릴리스의 것과 바꿔 올림. 앱이 없는 파일을 받으려 하지 않게 APK보다 나중에 올림. 이 릴리스는 처음 한 번 만들고, 「최신 릴리스」가 되지 않게 미리 보기로 둠

### 설치한 것

| 구성 | 패키지 | 버전 |
|---|---|---|
| JDK | Homebrew `openjdk@21` | 21.0.7 |
| 명령줄 도구 | `cmdline-tools;latest` | 24.0 |
| 플랫폼 도구 | `platform-tools` | 37.0.3 |
| 컴파일용 플랫폼 | `platforms;android-37.1` | r01 |
| 빌드 도구 | `build-tools;37.0.0` | 37.0.0 |
| 에뮬레이터 | `emulator` | 37.3.10 |
| 시스템 이미지 | `system-images;android-37.0;google_apis;arm64-v8a` | r08 |

- compileSdk는 37.1로 둠. Compose 1.13(BOM 2026.11.01)이 compileSdk 37.1과 Kotlin 2.2 이상을 요구함
- AGP는 9.5.x를 권장함. compileSdk 37에는 AGP 9.2.0 이상이 필요하고, 9.5는 API 37까지 지원함
- 시스템 이미지는 API 37.0 Google APIs(4KB 쪽 크기)로 고름. 37.1·37.2 이미지는 16KB 쪽 크기판만 있어 MuPDF 네이티브 라이브러리가 16KB에 맞는지 확인한 뒤 더함
- 최소 버전(API 29) 이미지는 아직 넣지 않음. 필요할 때 `system-images;android-29;google_apis;arm64-v8a`를 더함
- NDK와 CMake는 넣지 않음. MuPDF는 Maven에 올라간 미리 빌드된 AAR을 씀

### 위치

- SDK: `~/Library/Android/sdk` (`ANDROID_HOME`)
- 가상 기기: `~/.android/avd/lecture_studio_tablet.avd`(처음 맞춘 Mac에는 옛 이름 `hossam_viewer_tablet`으로 있음). 기기 프로필 `pixel_tablet`(2560×1600, 갤럭시 탭 S 11인치와 같은 해상도)
- Homebrew의 `android-commandlinetools`는 처음 SDK를 받을 때만 씀. 이후에는 SDK 안의 `cmdline-tools/latest`를 씀
- Homebrew의 `android-platform-tools`(adb)는 그대로 둠. PATH에서 SDK 쪽이 앞이라 SDK의 adb가 먼저 잡힘

### 환경 변수

- `~/.zshrc` 맨 아래에 아래 묶음을 넣음
- `JAVA_HOME`은 `~/.zshrc`에 이미 `openjdk@21`로 잡혀 있어 묶음에 넣지 않음

```sh
# >>> android sdk >>>
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"
# <<< android sdk <<<
```

### macOS에서 같은 환경 만들기

```sh
brew install openjdk@21
brew install --cask android-commandlinetools
export JAVA_HOME="$(brew --prefix openjdk@21)"
export ANDROID_HOME="$HOME/Library/Android/sdk"
yes | sdkmanager --sdk_root="$ANDROID_HOME" --licenses
sdkmanager --sdk_root="$ANDROID_HOME" --install "cmdline-tools;latest" "platform-tools" "platforms;android-37.1" "build-tools;37.0.0" "emulator" "system-images;android-37.0;google_apis;arm64-v8a"
echo no | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd -n lecture_studio_tablet -k "system-images;android-37.0;google_apis;arm64-v8a" -d pixel_tablet
```

- 끝나면 위 「환경 변수」 묶음을 `~/.zshrc`에 넣고 `JAVA_HOME`도 함께 넣음

### Windows에서 같은 환경 만들기

- PowerShell에서 실행함. 인텔·AMD PC는 시스템 이미지를 `x86_64`로 바꿈

```powershell
winget install Microsoft.OpenJDK.21
# 명령줄 도구 zip(https://developer.android.com/studio#command-line-tools-only)을 받아
# $env:LOCALAPPDATA\Android\Sdk\cmdline-tools\latest 에 풂
$sdk = "$env:LOCALAPPDATA\Android\Sdk"
[Environment]::SetEnvironmentVariable("ANDROID_HOME", $sdk, "User")
$env:ANDROID_HOME = $sdk
$env:Path = "$sdk\cmdline-tools\latest\bin;$sdk\platform-tools;$sdk\emulator;$env:Path"
"y`n" * 20 | sdkmanager --licenses
sdkmanager --install "platform-tools" "platforms;android-37.1" "build-tools;37.0.0" "emulator" "system-images;android-37.0;google_apis;x86_64"
"no" | avdmanager create avd -n lecture_studio_tablet -k "system-images;android-37.0;google_apis;x86_64" -d pixel_tablet
```

- 사용자 환경 변수 `Path`에 `%ANDROID_HOME%\cmdline-tools\latest\bin`, `%ANDROID_HOME%\platform-tools`, `%ANDROID_HOME%\emulator`를 더함

### 근거

- Compose 2026년 11월 출시 안내: https://developer.android.com/blog/posts/jetpack-compose-november-2026-release
- Compose UI 출시 기록(compileSdk 37.1, AGP 9.2.0 이상): https://developer.android.com/jetpack/androidx/releases/compose-ui
- AGP 9.5.0 출시 안내: https://developer.android.com/build/releases/agp-9-5-0-release-notes

## 라이선스

- 앱은 GNU Affero General Public License 3.0(`AGPL-3.0`)으로 무료 배포함. 전문은 [`LICENSE`](LICENSE)
- 저작권 표시: © 2026 이광호
- PDF 엔진 MuPDF도 GNU AGPL-3.0임
- 함께 넣은 나눔고딕은 SIL Open Font License 1.1임
- 앱에 든 다른 이의 것과 라이선스 전문은 앱의 설정 「정보와 라이선스」에 있음
