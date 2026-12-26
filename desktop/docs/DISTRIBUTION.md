# 배포

- 배포 방식, 받을 파일, Windows 포터블판 규칙

## 배포 계획

- GitHub 릴리스로만 나눠 줌
- 저장소는 공개. 누구나 로그인 없이 무료로 받음. 라이선스는 AGPL-3.0-or-later
- 저장소의 릴리스를 Android판과 함께 씀. PC판의 태그는 `desktop-v<판>`(예: `desktop-v0.1.0`)이고 릴리스 제목에 PC판이라고 적음
- 아직 낸 판이 없음
- macOS(Apple 실리콘만, Intel 맥은 지원하지 않음)와 Windows(x64) 설치 파일, Windows 포터블판(zip), 앱 안 자동 업데이트
- 버전 릴리스에는 받을 파일 셋만 둠: macOS `.dmg`, Windows 설치 `setup.exe`, Windows 포터블 `.zip`
- 자동 업데이트용 파일은 「PC판 자동 업데이트용」 사전 릴리스(태그 `desktop-updater`)에 따로 둠. 받지 않아도 됨
- Windows는 Windows 11 이상만 지원함. 설치 파일은 Windows 11 미만에서 알림을 보이고 설치하지 않음
- Windows에서는 단추를 32px 높이로 보임. 한글 글꼴(Malgun Gothic)이 커서 macOS와 같은 28px로는 답답해 보였음. 첫 화면 「파일 열기」와 「녹화 범위」의 「녹화 시작」까지 모든 파란 단추가 32px. macOS도 「녹화 범위」의 「녹화 시작」이 다른 단추와 같은 28px
- 앱은 한 번만 실행됨. 이미 떠 있으면 문서를 그 창의 탭으로 엶
- `.pdf`·`.md`·`.ipynb`·`.html`·`.htm`은 「다음으로 열기」 목록에만 올리고 기본 프로그램은 바꾸지 않음
- 소개 페이지는 https://hossam.kr/apps/hossam-lecture-studio/ 이며 원본은 공개 저장소 [`leekh4232/hossam-main`](https://github.com/leekh4232/hossam-main)의 `apps/hossam-lecture-studio/`에 있음
- Apple 공증과 Windows 코드 서명은 하지 않음. 그래서 처음 열 때 운영체제 경고가 나옴(「처음 열 때 운영체제 경고」)

### 첫 판을 내기 전에 할 일

- 서명 키 백업: `~/.tauri/hossam-lecture-studio-desktop.key`와 `.key.password`. 저장소 비밀값(`TAURI_SIGNING_PRIVATE_KEY`, `TAURI_SIGNING_PRIVATE_KEY_PASSWORD`)은 2026-12-25에 등록했지만 다시 꺼내 볼 수 없으므로 백업이 되지 않음
- 공개 키 유지: `tauri.conf.json`의 `plugins.updater.pubkey`는 위 키와 짝임. 첫 판을 낸 뒤 바꾸면 이미 깔린 앱이 새 판을 받지 못함
- 「불편한 점 보내기」가 쓰는 GitHub App을 새 저장소에 설치했는지 확인. 설치하지 않으면 이슈를 등록하지 못함

### 처음 열 때 운영체제 경고

- 서명과 공증을 하지 않는 같은 제작자의 앱(hossam-repo-sync) 안내를 옮긴 것. 이 앱의 경고 화면은 따로 확인하지 않음
- 릴리스에서 받은 파일에만 아래 방법을 씀
- Windows: 「Windows의 PC 보호」 창에서 「추가 정보」를 누른 뒤 「실행」을 누름
- macOS: 앱을 응용 프로그램 폴더에 넣고 한 번 열어 경고를 닫은 뒤, 시스템 설정 › 개인정보 보호 및 보안 맨 아래의 「그래도 열기」를 누름
- macOS에서 「손상되었기 때문에 열 수 없습니다」가 나오면 「그래도 열기」가 보이지 않으므로 터미널에서 아래 명령을 한 번 실행함

```sh
xattr -dr com.apple.quarantine "/Applications/Hossam Lecture Studio.app"
```

### Windows 포터블판

- 설치 파일 옆에 `Hossam Lecture Studio_<판>_x64-portable.zip`을 함께 올림. 풀어서 `hossam-lecture-studio.exe`를 바로 실행함
- zip 안: `hossam-lecture-studio.exe`, `data` 폴더, `LICENSE.txt`, `mupdf-LICENSE.txt`, `voice-LICENSE.txt`
- 설정, 최근 문서, 임시 보관 자료, 웹뷰 자료를 모두 exe 옆 `data` 폴더에 둠. 폴더째 USB로 옮겨도 그대로 따라감
- 「불편한 점 보내기」의 GitHub 로그인만 Windows 자격 증명 관리자에 둠. `data`에 들지 않으므로 다른 PC에서는 다시 로그인함. 쓰던 글은 `data`에 둠
- 앱 안 자동 업데이트를 넣어 둠. 새 판의 exe를 받아 서명을 확인한 뒤 지금 exe를 바꿈
- Windows 11 이상에서 씀. 포터블판은 버전을 막지 않지만 Windows 11 미만은 지원하지 않음
- WebView2 런타임이 있어야 함. Windows 11에는 들어 있음
- 「다음으로 열기」에 오르지 않음. PDF·md·ipynb·html은 창에 끌어다 놓거나 앱의 「열기」로 엶
- 쓰기가 막힌 폴더(Program Files 등)나 읽기 전용 매체에서는 실행하지 않고 알림 창으로 알림
- 앱은 한 번만 실행되므로 설치판과 함께 켜면 먼저 켠 쪽 하나만 뜸. 나중 것은 문서를 넘기고 끝나며, 자료는 먼저 켠 쪽 폴더에 남음
