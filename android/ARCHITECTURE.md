# Hossam Lecture Studio Android판 구현 설계

- 코드를 고칠 때 볼 구조, 규칙, 정한 까닭을 적은 문서. 기능, 화면, 기술 선택은 [`DESIGN.md`](DESIGN.md)에 있고 여기서는 「어떻게 만드나」만 다룸
- 상태: 0.1.0(2026-12-25). Hossam Viewer의 코드를 재사용해 새 앱으로 시작함. 날짜가 2026-12-25보다 앞선 「확인함」과 주인 결정은 재사용한 코드를 만들 때의 것임
- 「확인함」은 공식 문서·공식 소스에서 읽은 사실, 「추정」은 읽은 것에서 미루어 본 것, 「확인 필요」는 기기나 빌드로 봐야 아는 것
- 문서 안 `원본`은 크롬 확장 `leekh4232/hossam-pdf-viewer`(main cb1e865)의 소스를 가리킴

## 읽는 순서

- 고칠 기능의 절과 「기능별로 정한 것」의 같은 기능을 먼저 읽음
- `DESIGN.md`에 있는 것(기능 목록, 뺄 기능, 주석 종류 대응표, 앱 안 저장 항목, 보안 원칙)은 여기서 다시 쓰지 않고 「DESIGN 〈절 이름〉」으로 가리킴

## 프로젝트 구조

### 모듈

| 모듈 | 종류 | 맡는 일 | 의존 |
| --- | --- | --- | --- |
| `:app` | 안드로이드 앱 | `HossamApp`(Application), `MainActivity`, 인텐트 받기, 의존성 묶기(`AppContainer`), 내비게이션 | 모든 `:feature:*`, `:engine:pdf`, `:core:*` |
| `:core:model` | 순수 Kotlin(JVM) | 좌표·사각형·색, 주석 변경(`Change`), 문서 키, 저장 방식 판단 같은 안드로이드 없는 모델과 계산. `lesson` 패키지는 강의 파일의 형식, 검사, 시각, 판서 모양, 웹뷰에 물을 일. `classroom` 패키지는 수업에서 있던 일을 강의로 바꾸는 셈 | 없음 |
| `:core:ui` | 안드로이드 라이브러리 | Material 3 테마(시안 색), 공통 부품(입력 창, 켜고 끄는 줄, 고르는 단추), 문자열과 아이콘 자원 | `:core:model` |
| `:core:data` | 안드로이드 라이브러리 | Room(최근·북마크·서명·임시 보관), DataStore(설정), SAF와 공유 저장소의 파일 접근(`MANAGE_EXTERNAL_STORAGE` 선언), 파일 지문 | `:core:model` |
| `:core:media` | 안드로이드 라이브러리 | 코덱에서 MP4로 쓰기(`Mp4Writer`), 영상과 자막의 저장 자리와 이름(`MovieFile`). 영상 녹화와 강의 영상이 함께 씀 | 없음 |
| `:engine:api` | 안드로이드 라이브러리 | 문서 엔진 인터페이스와 할 수 있는 일(능력) 목록. MuPDF를 모름 | `:core:model` |
| `:engine:pdf` | 안드로이드 라이브러리 | MuPDF fitz를 감싼 `PdfEngine`. 엔진 스레드, 쪽 그리기, 주석, 저장 | `:engine:api`, `com.artifex.mupdf:fitz` |
| `:engine:lesson` | 안드로이드 라이브러리 | 강의 파일: 열기와 검사, 한 시각의 그림, 음성, 재생 시계, 영상 만들기와 그 서비스 | `:engine:api`, `:core:data`, `:core:media`, `:core:ui` |
| `:feature:home` | 안드로이드 라이브러리 | 첫 화면 S1~S3, 북마크 모아 보기 | `:core:ui`, `:core:data` |
| `:feature:document` | 안드로이드 라이브러리 | 문서 화면 전부: 보기·메모·펜·쪽 모드, 옆 칸, 찾기, 저장 창, 발표 모드, 인쇄, 크기 줄이기(S4~S30, S33, S34), 강의 화면 | `:core:ui`, `:core:data`, `:core:media`, `:engine:api`, `:engine:lesson` |
| `:feature:settings` | 안드로이드 라이브러리 | 설정 S31~S32 | `:core:ui`, `:core:data` |
| `:feature:explorer` | 안드로이드 라이브러리 | 폴더 트리로 파일 열기 | `:core:ui`, `:core:data` |
| `:feature:record` | 안드로이드 라이브러리 | 영상 녹화: 시작 창과 카운트다운, 앞쪽 서비스와 알림, 문서 자리 자르기, 코덱. 수업 저장의 녹음, 서비스, 창 | `:core:ui`, `:core:data`, `:core:media` |
| `:feature:update` | 안드로이드 라이브러리 | 자동 업데이트: GitHub 릴리스의 `latest.json` 확인, 받기와 검사, 시스템 설치, 알림 창 | `:core:ui`, `:core:data` |
| `:feature:feedback` | 안드로이드 라이브러리 | 불편한 점 보내기: GitHub 기기 로그인, 토큰 보관, 이슈 등록, 화면 | `:core:ui` |

- 문서 화면을 기능별 모듈로 더 쪼개지 않음. 보기·메모·쪽·발표가 열린 문서 하나(`DocumentSession`)를 함께 쓰므로 나누면 모듈 사이 인터페이스만 늘어남
- 의존성 주입 라이브러리(Hilt 등)는 쓰지 않음. `:app`의 `AppContainer`가 저장소와 엔진을 한 번 만들고 `ViewModelProvider.Factory`로 넘김. 모듈 수가 적어 손으로 묶는 편이 단순함

### 계층과 의존 방향

```
화면(Composable)  →  상태(ViewModel, 상태 보유자)  →  문서 엔진(:engine:api)  ←  MuPDF 구현(:engine:pdf)
                                     ↓
                              파일·앱 자료(:core:data)
```

- 화면은 상태만 읽고 사용자 동작을 ViewModel 함수로 넘김. 화면이 엔진이나 파일을 직접 부르지 않음
- ViewModel은 `:engine:api` 인터페이스만 앎. MuPDF 클래스(`com.artifex.mupdf.fitz.*`)는 `:engine:pdf` 밖으로 나가지 않음
- `:engine:pdf`가 `:feature:*`를 모르게 함. 엔진 결과는 `:core:model` 타입으로만 돌려줌
- 문서 파일 읽기·쓰기는 `:core:data`의 `DocumentFiles`만 함. 실제 파일(`file://`)은 `SharedStorage`가 내준 자리만 엶. 엔진은 `DocumentFiles`가 연 파일 설명자를 받아 씀

### 패키지

- 앱 ID와 최상위 패키지: `kr.hossam.lecturestudio.android`(확정). 플레이에 올린 뒤에는 못 바꿈
- 모듈마다 `kr.hossam.lecturestudio.android.<모듈>` 아래에 둠. 예: `kr.hossam.lecturestudio.android.engine.pdf`, `kr.hossam.lecturestudio.android.feature.document.ink`
- `:feature:document` 안 패키지: `reader`(쪽 판·확대·스크롤), `side`(옆 칸), `search`, `select`(글 고르기), `ink`(판서), `annot`(메모 도구·고르기), `organize`(쪽 정리), `web`(웹뷰로 보는 md, ipynb, html), `lesson`(강의 파일), `classroom`(수업에서 있던 일을 말하기), `present`, `save`(저장 창·임시 보관), `print`, `compress`, `security`(암호와 권한)

### 문서 종류 확장점

- 문서 종류는 `:core:model`의 `DocumentKind` 하나로 나눔. 이름의 확장자를 먼저 보고, 모르면 MIME 형식을 봄. 둘 다 모르면 PDF로 보고 엔진이 열 수 없음을 알림
- `AppNavigation`이 종류를 보고 문서 화면을 고름. PDF는 `DocumentScreen`, md, ipynb, html은 `WebDocumentScreen`, 강의 파일은 `LessonScreen`
- `DocumentEngine`과 `OpenDocument`는 쪽이 있는 문서(PDF)만 맡음. 쪽·저장·임시 보관·암호가 없는 문서를 억지로 맞추지 않음. 앞서 적은 `EngineRegistry`와 능력 인터페이스는 만들지 않음
- 글이 흐르는 문서는 `:feature:document`의 `web` 패키지가 맡음. 틀과 판서, 찾기, PDF 내보내기는 종류와 상관없고, md와 ipynb가 다른 것은 `page.js`의 `RENDERERS`에 넣는 그리는 함수 하나임. html은 문서를 정리하지 않고 가두므로 화면(`html.html`)이 따로임
- 새 종류를 더할 때 바꾸는 곳: `DocumentKind`, `AndroidManifest.xml`의 인텐트 필터, `page.js`의 `RENDERERS`, 읽던 자리의 블록(`page.js`의 `blocks`)과 판서의 블록(`ink.js`의 `BLOCKS`), 화면 문구의 `when`(`HomeScreen`, `WebDocumentScreen`, `AppNavigation`)

### 웹뷰 문서(md, ipynb)

- 화면 자산: `feature/document/src/main/assets/web/`. `md-viewer/`는 공개 저장소 `leekh4232/hossam-md-viewer`(MIT) 980d19e의 `extension/`에서 고치지 않고 옮긴 파일. `page.css`는 같은 커밋의 `viewer.css`에서 문서 부분만 옮기고 세피아와 판서, 인쇄 규칙을 더한 것. `page.js`의 글자 크기·표 맞춤·제목 id는 같은 커밋의 `viewer.js`를 옮긴 것
- 웹뷰는 ViewModel이 들고 있음(`WebPage`). 화면을 돌리거나 설정에 다녀와도 같은 웹뷰를 다시 붙여 판서와 실행 취소, 읽던 자리를 지킴
- 보안
  - 웹뷰의 네트워크·파일·`content://` 접근을 모두 끔. 외부 연결은 「웹뷰의 외부 연결 막기」를 따름
  - 웹뷰의 요청은 앱이 가로채 `assets/web`의 파일만 돌려줌. 나머지는 404
  - CSP: 스크립트와 스타일, 글꼴은 앱 자산만, 그림은 `data:`만 받음. 문서 HTML은 DOMPurify로 정리한 뒤에 넣음
  - 링크는 http, https, mailto만 바깥 앱으로 넘김. 문서 안 `#` 링크는 그 자리로 감
  - 그림은 문서에 든 `data:` 그림만 보임. 바깥 주소와 같은 폴더의 그림은 대체 글로 보임(SAF로 파일 하나만 받으면 옆 파일을 읽을 수 없음). 강의의 md와 ipynb는 문서가 있는 폴더의 그림도 보임
- 읽던 자리: `recent` 표의 `page`에 맨 위 블록의 차례, `offsetInPage`에 그 블록 안 비율을 둠. 글자 크기나 폭이 달라져도 같은 글에서 이어짐. DB 판은 그대로임
- 판서
  - 입력과 긋는 동안의 선은 PDF와 같은 `InkLayer`(Ink 저지연 선, S펜·손가락 나누기). `InkTarget`으로 PDF의 `InkSession`과 웹의 `WebInk`를 나눔
  - 다 그은 선은 웹 화면이 SVG로 그림. 선 가운데가 든 가장 작은 블록(문단, 목록 항목, 표의 줄)에 붙이고, 가로는 블록 폭의 비율, 세로와 굵기는 글자 크기의 비율로 둠. 글이 다시 흐르면 블록 자리에서 다시 그림
  - 파일에 저장하지 않음. 제목 아래에 늘 알리고, 닫을 때 묻지 않음
- ipynb(`notebook.js`)
  - 셀은 `md-viewer/render.js`의 `renderNotebook`이 그림. md와 같은 사본에 들어 있어 새로 옮긴 파일은 없음
  - 셀마다 따로 그리고 정리함. 짝이 맞지 않는 태그가 든 셀이 다음 셀을 흩뜨리지 않음
  - 정리가 `style`을 지우므로 터미널 색은 `data-ansi`로 옮겨 두었다가 되살리고, SVG 출력은 `data:` 그림으로 넣음. 그림으로 넣은 SVG는 스크립트를 돌리거나 바깥을 읽지 못함
  - 읽던 자리의 블록: 마크다운 셀은 문단마다, 코드 셀과 출력은 통째로 하나. 문서에 든 그림이 다 온 뒤 읽던 자리로 한 번 더 감
  - 판서는 코드 셀, 출력, 출력 표의 줄에도 붙음
  - 열 수 없으면 까닭(`AppError`의 이름)을 앱에 돌려줌
- 수식: 규칙은 저장소의 `docs/MATH.md`가 먼저임
  - `math.js`와 `math.css`는 `docs/math/`의 파일을 그대로 옮긴 것. 그쪽을 고친 뒤 다시 옮김. `katex/`는 npm `katex` 0.19.2의 `dist`에서 고치지 않고 옮긴 파일
  - `page.js`가 원문의 수식을 가려 `md-viewer/render.js`에 넘기고, 정리한 뒤에 그림. 노트북은 마크다운 셀만
  - 폭 맞추기(`fitMath`)는 `relayout`에서 표 맞춤 다음에 함. 글꼴을 다 읽은 뒤 한 번 더 함
  - 화면 낭독: 안드로이드 웹뷰는 `role="math"`의 이름을 접근성 서비스에 넘기지 않아(웹뷰 162) `page.js`가 `role="img"`와 「수식」으로 바꿈
  - 작은 글자: 웹뷰는 처음에 8px보다 작은 글자를 키우므로 md와 ipynb에서 품(`allowSmallText`). 풀지 않으면 폭에 맞춰 줄인 수식이 넘쳐 PDF의 쪽 전체가 작아짐
- PDF로 내보내기
  - 웹뷰의 인쇄 어댑터(`createPrintDocumentAdapter`)로 앱 안 파일에 만든 뒤 SAF로 고른 자리에 씀. 글은 글로 남음
  - 종이는 A4 비율이고 폭은 화면의 본문 폭에 맞춤. 줄바꿈이 화면과 같아 판서가 글과 어긋나지 않음. 늘 밝은 색으로 만듦
  - 인쇄 해상도는 72dpi로 줌. 웹뷰가 여백의 점 수를 pt로 읽어, 300dpi에서는 여백이 36pt가 아닌 150pt가 되고 본문 오른쪽이 잘림(에뮬레이터 확인에서 발견, 웹뷰 145)
  - 판서는 내보내는 동안만 블록 안 SVG로 넣어 쪽이 나뉘어도 블록과 함께 움직임. 판서가 있는 블록은 쪽 경계에서 나누지 않음
  - 다 썼는지는 만든 파일의 크기로 봄. 웹뷰 162는 넘겨받은 파일을 스스로 닫아, 넘긴 쪽에서는 크기를 잴 수 없음
  - 결과를 받는 콜백의 생성자가 공개 API가 아니라 `android.print` 패키지에 도우미(`PrintToFile.kt`)를 둠

### 웹뷰 문서(html)

- 까닭: html은 문서가 적은 모양과 스크립트를 살려야 하므로 md처럼 정리(DOMPurify)해서 넣을 수 없음. 문서를 정리하는 대신 가둠
- 화면: `assets/web/`의 `html.html`·`html.js`·`html.css`. 판서 `ink.js`·`ink.css`는 md와 함께 씀. 앱 화면 `html.html`이 웹뷰의 맨 위 화면이고, 문서는 그 안의 틀(`iframe`)에 뜸. 판서 층은 틀 위의 앱 화면에 있어 문서가 읽거나 지울 수 없음
- 출처
  - 문서를 열 때마다 새로 지은 `https://<UUID>.invalid`(`HtmlSite`). 앱 화면(`https://appassets.androidplatform.net`)과 다르고 문서끼리도 다름
  - 틀의 `sandbox`는 `allow-scripts allow-same-origin allow-forms`. 팝업, 앱 화면 바꾸기, 내려받기, 알림 창은 막힘
  - 저장 자료: 출처가 달라 다른 문서의 것을 읽지 못함. `localStorage`는 문서가 멈추지 않게 켜 둠. 앱 전체의 것을 한꺼번에 비우므로 html이 하나도 열려 있지 않을 때, 곧 첫 html을 열 때와 마지막 html을 닫을 때 비움. 쿠키는 받지 않음
- 읽는 범위
  - 문서 출처의 요청은 `HtmlSite`가 답함. 문서 하나와 사용자가 고른 폴더 안의 파일만 돌려줌
  - 폴더는 이름을 한 단계씩 찾아 내려감(`DocumentFolder`). `..`이나 바깥 경로는 그런 이름이 없어 찾지 못함
  - 이름은 폴더마다 적힌 대로 찾고, 없으면 한글을 모으거나 풀어 적은 것을 찾음(`named`). 주소의 `%`는 풀 수 있는 것만 풂(`unescaped`)
  - 동영상과 소리는 `Range` 요청에 206으로 답해야 자리를 옮길 수 있음(`partOf`). 앞부분은 웹뷰가 스스로 건너뛰므로 파일을 처음부터 넘김(웹뷰 162에서 확인)
  - UTF-16으로 저장한 문서는 다리 스크립트를 넣기 전에 UTF-8로 바꿈(`inUtf8`)
  - 문서는 출처의 뿌리(`/`)에 둠. `/assets/…` 같은 절대 경로가 고른 폴더에서 풀리고, 쪽 주소가 `/3`인 Slidev도 첫 쪽부터 열림. `/3`처럼 숫자뿐인 주소는 문서를 돌려줌
  - 하위 경로로 빌드한 문서(`--base /이름/`): 문서 앞부분의 스크립트와 스타일 주소(`/이름/assets/…`)에서 그 경로를 읽어(`basePath`) 뿌리 대신 거기에 문서를 엶. 고른 폴더를 그 경로의 자리로 봄. 파일은 적힌 경로로 먼저 찾고, 없으면 그 경로를 떼고 같은 폴더 안에서 찾음. 폴더 밖을 읽는 길은 늘지 않음
- CSP: 문서 출처의 모든 답에 `default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:`. 바깥 주소와 앱 자산은 막힘. CSP가 막지 못하는 길은 아래 「웹뷰의 외부 연결 막기」에서 막음
- 메시지
  - 자바 다리(`addJavascriptInterface`)는 틀 안에도 보이므로 html에는 붙이지 않음. 앱은 맨 위 화면에만 메시지 통로(`WebMessagePort`) 하나를 넘김
  - 문서에는 작은 스크립트(`html-bridge.js`)를 `<head>` 첫머리에 넣음. 문서 → 앱 화면은 문서의 자리와 쪽 번호, 누른 링크, 막힌 바깥 주소가 있음, 입력 칸에 글을 쓰는 중임. 앱 화면 → 문서는 스크롤과 쪽 넘김
  - 문서가 이 메시지를 꾸며 보낼 수 있으므로 앱 화면이 보낸 틀과 값의 꼴을 검사함. 꾸며도 바뀌는 것은 그 문서의 판서 자리, 쪽 번호, 알림 띠, 단축키를 받는지뿐임
  - 링크는 사용자가 막 화면을 눌렀을 때만 받고 http, https, mailto만 바깥 앱으로 넘김
- 판서: 문서의 왼쪽 위와 크기를 따라 움직이는 빈 판(`#v-page`) 하나를 블록으로 삼아 `ink.js`를 그대로 씀. Slidev는 슬라이드 상자를 따라감. 문서 전체는 멈춰 있고 안쪽 상자가 스크롤되는 문서는 화면을 거의 채우는 그 상자를 따라감(`html-bridge.js`의 `scroller`). 팝업이 뒤의 긴 문서를 멈춰 둔 동안에는 뒤의 문서의 자리를 그대로 둠(`isCovered`). 쪽마다 판서와 되돌리기를 따로 둠
- 옆 파일이 있는 문서
  - 실제 파일로 연 문서는 든 폴더를 바로 씀(`RealFolder`). 저장소의 맨 위에 있는 문서는 뺌
  - 문서가 옆 파일을 청했는데 쓸 폴더가 없으면 위에 띠를 띄우고 폴더 고르기 창(`ACTION_OPEN_DOCUMENT_TREE`)을 엶. 같은 이름과 내용의 문서가 바로 든 폴더만 받음
  - 고른 폴더는 `recent` 표의 `folder` 칸과 영구 권한(읽기만)으로 기억함. 그래서 앱 DB를 4판으로 올림. 그 폴더를 쓰는 문서가 목록에 없으면 권한을 돌려줌
- 읽던 자리: 일반 html은 `offsetInPage`에 문서 높이의 비율(`page`는 0), Slidev는 `page`에 슬라이드 번호. Slidev는 `/3#/3`으로 열어 경로와 해시 가운데 어느 쪽으로 쪽을 읽는 덱도 그 쪽에서 시작함

### 웹뷰의 외부 연결 막기

- 까닭: 앱에 `INTERNET` 권한이 있어, 권한이 없어서 막히던 길을 하나하나 막음. 판서, PDF 내보내기, 탭이 모두 `WebPage`의 웹뷰 하나를 쓰므로 막는 곳도 여기 하나임. 새 창은 만들지 않음
- 막는 것
  1. 요청 가로채기: 모든 요청을 `shouldInterceptRequest`가 받아 앱 자산과 `HtmlSite`의 파일만 돌려줌. 나머지는 404, 화면을 옮기는 요청은 204
  2. `blockNetworkLoads`: 가로채기를 지나친 요청도 네트워크로 가지 않음
  3. CSP: 종류별로 문서의 출처(html)나 앱 자산(md, ipynb)만 받음
  4. `Connection-Allowlist`(`WebFence.kt`): 답을 보낸 출처 밖으로는 어떤 연결도 하지 않게 하는 머리글. 크롬과 웹뷰 152부터 지킴
  5. 닿을 수 없는 프록시(`fenceBrowser`): 앱의 웹뷰가 내는 모든 연결을 아무도 듣지 않는 `127.0.0.1:1`로 보냄(`androidx.webkit`의 `ProxyController`). 문서가 아니라 웹뷰가 스스로 하는 연결은 1~4를 거치지 않아 더함. 웹뷰에만 걸려 새 판 확인과 「불편한 점 보내기」에는 영향이 없음
- 머리글(CSP, `Connection-Allowlist`, `X-DNS-Prefetch-Control: off`)은 404와 204를 포함한 모든 답에 붙임. 머리글이 없는 답을 틀에 띄우면 문서가 그 틀의 스크립트 환경을 빌려 CSP를 벗어날 수 있음
- 길마다 막는 것(Chromium 소스와 공식 안내를 읽은 것). 에뮬레이터의 웹뷰 157에서 `fetch`, 그림, 틀, 화면 옮기기, form, WebSocket, WebRTC, `dns-prefetch`, `preconnect`가 밖에 닿지 않는 것을 봄(2026-12-23). 나머지 길은 확인 전

| 길 | 막는 것 |
| --- | --- |
| `fetch`, 그림, 글꼴, 영상, 스타일, `sendBeacon`, `ping` | 1, 2, 3, 4 |
| 틀, 화면 옮기기, `meta refresh` | 1, 2, 4. 앱 화면은 문서의 출처만 틀에 받음 |
| form 보내기 | 1, 2, 3(`form-action`), 4 |
| WebSocket, WebTransport | 3(`connect-src`가 `default-src`를 따름), 4. 1을 거치지 않음 |
| WebRTC(STUN, TURN) | 4(`webrtc=block`)뿐임. CSP에 막는 지시어가 없음 |
| `dns-prefetch`, `preconnect` | 4뿐임. md와 ipynb는 `link` 태그를 정리에서 뺌 |
| 서비스 워커 | 웹뷰마다가 아니라 앱 전체에 걸리는 `ServiceWorkerController`에서 네트워크를 끄고 모든 요청에 없다고 답함 |
| 웹뷰의 매체 무결성 API(`window.android`) | 강의와 보통 문서 모두 `setWebViewMediaIntegrityApiStatus`로 끔. 부르면 앱이 껐다는 오류가 남 |
| 새 창, 다른 앱 열기 | 틀의 `sandbox`에 팝업 없음, `shouldOverrideUrlLoading`이 모든 이동을 막음 |
| 카메라, 마이크, 위치 | `WebChromeClient`를 두지 않아 웹뷰가 거절함. 위치는 설정에서도 끔 |
| 웹뷰의 자동 완성 질의(`content-autofill.googleapis.com`) | 5. 폼이 있는 html을 열 때 나가는 것을 에뮬레이터에서 봄(2026-12-23). `importantForAutofill`은 기기의 자동 완성 서비스만 막고, 이 질의는 그 값을 보지 않음(Chromium 157 소스). 5를 넣은 뒤 이 이름의 DNS와 연결이 0이고 프록시에서 거절됨을 봄(같은 날) |
| 웹뷰 부품의 실험 설정 받기(`clientservices.googleapis.com`) | 막지 못함. 앱이 아니라 웹뷰 패키지의 서비스(`com.google.android.webview`)가 받음 |
| 웹뷰 자신의 세이프 브라우징과 통계 | 매니페스트의 `EnableSafeBrowsing`, `MetricsOptOut` |

- 낡은 웹뷰: 152보다 낡으면 WebRTC와 DNS 미리 읽기를 막을 수 없으므로 html을 열지 않고 웹뷰를 업데이트하라고 알림(`AppError.OldWebView`, 주인 결정 2026-12-23). md와 ipynb는 문서의 스크립트가 돌지 않아 웹뷰 88부터 엶
  - 88보다 낡으면 화면의 스크립트와 스타일(`:not(ul, ol, …)`, `:is()`)이 돌지 않으므로 기다리지 않고 업데이트하라고 알림(`canDraw`, `AppError.OldTextWebView`). 판은 웹뷰의 사용자 에이전트에서 읽음
  - 88보다 새로 나온 함수는 `old.js`가 채우고, `page.html`과 `quiz.html`이 가장 먼저 읽음. 화면의 스크립트에 새 함수를 쓰면 여기에 더함. 크로미움 88과 Android 10의 웹뷰 91에서 봄(2026-12-26)
- 막힌 화면 옮기기: 문서가 스스로 바깥 주소로 가려 하면 CSP가 막은 뒤 웹뷰의 오류 화면이 뜸. `html-bridge.js`가 `navigate` 이벤트를 먼저 취소해 보던 문서를 남김. 문서가 이것을 피해도 막는 것은 그대로임. 이름 주소와 IP 주소로 옮기기 뒤 문서가 남는 것을 에뮬레이터에서 봄(2026-12-23)
- 남는 위험: WebRTC와 DNS 미리 읽기는 한 겹뿐임. 사용자가 누른 링크는 바깥 앱으로 열림(DESIGN 「보안」)
- MuPDF 1.28.5: 자바 클래스에 `java.net`이 없고, `arm64-v8a` 라이브러리가 소켓과 주소 찾기 함수를 불러 쓰지 않음. PDF가 가리키는 바깥 주소를 스스로 읽는 길이 없음(가져다 쓰는 함수 이름만 읽어 확인함)

### 탭

- 켜는 곳: 설정의 「탭 사용」(처음 값 켬. 저장된 값이 있으면 그 값)과 「최대 탭 수」(처음 값 5, 2~10). 꺼져 있으면 문서 하나를 바꿔 엶
- 보관 구조
  - 뒤로 가기 묶음은 「첫 화면, 문서, 설정」 그대로임. 문서 목적지는 하나이고, 그 안에 무엇을 보일지는 `:app`의 `OpenTabs`(액티비티 수명의 ViewModel)가 정함
  - 탭 하나(`DocumentTab`)가 자기 `ViewModelStore`를 가짐. 문서 ViewModel은 탭을 닫을 때까지 살아 있어 보던 자리, 판서, 실행 취소가 그대로 남음
  - 두 문서 ViewModel(PDF, 웹뷰)은 `TabDocument`를 구현함. 앱은 그것만 보고 닫기 전에 물을지, 잃을 판서가 있는지 앎
  - 닫은 탭의 문서는 화면에서 사라진 뒤에 놓음. 사라지는 동안 닫힌 문서를 그리지 않게 함
- 메모리
  - 화면에 없는 PDF 탭: 문서와 변경 기록만 둠. 쪽 그림은 모두 버리고 엔진의 표시 목록도 비움. 돌아오면 다시 그림
  - 화면에 없는 웹뷰 탭: 웹뷰를 그대로 두고 `onPause`만 부름. md, ipynb, html의 판서는 웹뷰 안에만 있으므로 버리면 사라짐. 그래서 메모리의 상한은 최대 탭 수임
  - 웹뷰의 그리는 프로세스가 죽으면 지금처럼 다시 열고, 그 탭을 볼 때 판서가 사라졌음을 알림
- 앱이 죽은 뒤: 탭 목록(주소, 이름, 보던 탭)을 `SavedStateHandle`에 두고 되살림. 문서는 그 탭을 처음 볼 때 엶. 탭의 화면은 되살아나도 그대로인 이름(`DocumentTab.key`)으로 묶어, 떠 있던 고르기 창의 결과를 이어받음. PDF의 저장하지 않은 변경은 임시 보관(S22)으로 되살림. 되살릴 수 없는 판서나 강의 편집이 있던 탭이면 저장하지 않은 변경이 사라졌음을 알림
- 권한: 열린 문서의 영구 권한은 최근 목록에서 빠져도 탭을 닫을 때까지 돌려주지 않음(`RecentDocuments.hold`)

### 영상 녹화

- 모듈 `:feature:record`. 권한과 서비스 선언도 이 모듈의 매니페스트에 둠. 앱에 하나인 `ScreenRecorder`(`AppContainer`가 만듦)가 상태를 가지고, 화면과 알림은 그 상태를 보고 시키기만 함
- 차례
  1. 시작 창에서 소리를 고르고 권한을 물음
  2. 시스템 허락 창(`MediaProjectionManager`)
  3. `RecordService`를 앞쪽 서비스로 올린 뒤 `MediaProjection`을 받음. 안드로이드 14부터 이 차례가 아니면 막힘
  4. 화면에 3, 2, 1
  5. 숫자를 지운 화면이 실제로 그려진 뒤에 가상 화면(`VirtualDisplay`)을 만듦. 그 전에는 화면을 받는 곳이 없으므로 숫자가 영상에 들어갈 수 없음. 첫 장을 내보내기 전에 시스템 안내가 문서를 덮으면 영상과 소리 모두 기다림
- 문서만 담기
  - 화면 → `SurfaceTexture` → GLES2로 문서 자리만 잘라 그림 → `MediaCodec` 입력 `Surface`. GL을 만들지 못하면 도구가 든 영상을 찍지 않고 까닭을 알리며 끝냄(`RecordEnd.NO_CROP`)
  - 문서 자리와 비율은 문서 화면이 `RecordStage`(`:core:ui`)에 화면 좌표로 알려 줌. 녹화 쪽은 문서의 종류를 모름
  - 녹화 중 발표 화면은 도구 막대를 문서 바깥에 둠. 위와 오른쪽 가운데 문서가 커지는 쪽을 고르고 같으면 위(`stagePlan`). 남는 자리가 모자라면 문서를 줄임. 시스템 탐색 막대(홈 막대)와 상태 표시줄 자리는 숨겨져 있어도 문서와 겹치지 않게 비움(`navigationBarsIgnoringVisibility`, `statusBarsIgnoringVisibility`). 알림 창을 내리면 막대가 먼저 그려지고 앱에는 늦게 알려지기 때문임. 확대는 문서 자리 안에서만 됨
  - 메뉴나 창이 뜨면 마지막 문서 화면을 계속 내보냄. 창 수(`WindowInspector`)가 1이 아니거나 앱이 가림을 알린 동안(`CoversDocument`)과 닫힌 뒤 0.5초까지임. 장면을 150ms 늦춰 내보내므로 뜨기 직전의 장면도 버릴 수 있음(`StageWatch`, `FrameDelay`)
  - 창의 초점을 잃었을 때(알림 창), 시스템 막대나 자판이 나왔을 때, 화면 가장자리 24dp를 손가락으로 누르는 동안에도 같음. 소리는 계속 녹음함
- 만들기: 자른 화면 → `MediaCodec`(H.264, 입력 `Surface`), 마이크와 기기 소리 → 섞기 → `MediaCodec`(AAC) → `MediaMuxer`(MP4). 스레드 하나가 돌며 넣고 씀. 새 라이브러리는 없음
- 시각: 영상과 소리가 `RecordClock` 하나를 따름. 일시 정지한 동안을 빼고 셈. 다른 앱으로 나가 있는 동안의 자동 일시 정지도 같음
- 코드: `ScreenRecorder`(상태와 차례), `RecordSession`(녹화 한 번), `StageCamera`·`CropGl`(문서 자리 자르기), `StageWatch`(언제 담을지), `Mp4Writer`·`Encoder`(코덱에서 파일로), `SoundTrack`(소리), `RecordUi`(화면). 시각, 소리 줄, 영상 크기 계산은 안드로이드 없는 순수 함수임
- 끝나는 길: 사용자(화면, 알림), 시스템이 허락을 거둠, 저장 공간 모자람, 파일 크기 한도, 오류, 최근 앱에서 지움. 모두 같은 마무리를 거쳐 그때까지의 MP4를 남김
- 저장: `MediaStore`의 `Movies/Hossam Lecture Studio`. 다 쓸 때까지 `IS_PENDING`으로 두어 다른 앱에 반쪽 파일이 보이지 않음

### 강의 파일

- 형식과 규칙은 저장소의 `docs/LESSON.md`가 먼저임. 같은 입력에 PC판과 같은 결과가 나오게 `desktop/src/lesson/`, `desktop/src/ink/steps.ts`·`drawing.ts`를 옮김
- 나눈 자리
  - `:core:model`의 `lesson`: `Lesson`(읽기와 검사), `LessonKind`(확장자와 내용으로 가린 문서의 형식), `LessonTimes`(장면·판서·자막의 시각, 멈춤 문제에서 멈출 때, SRT), `Chapters`(챕터 목록 파일), `Marks`·`Steps`(판서의 줄), `TextPlaces`(글자 자리), `PackedLesson`(zip의 상한과 경로). 안드로이드가 없어 단위 시험으로 봄. 판서의 줄은 PC판 코드가 낸 값(`pc-marks.json`)과 견줌
  - `:engine:lesson`: `OpenedLesson`(연 강의), `LessonPicture`(한 시각의 그림), `QuizSheet`(멈춤 문제의 화면), `QuizSheets`(그 화면과 수식 그림의 준비), `LessonSound`(전체의 소리), `LessonPlayer`(재생), `VideoMaker`(영상). 재생과 영상이 같은 그림과 소리를 씀
  - `:feature:document`의 `lesson`: 화면, 재생 막대, 멈춤 문제의 누르는 자리(`QuizKeys`), 사람 판서, 영상 만들기의 창과 판, 웹뷰로 그리는 문서(`WebStage`)
- 장면 편집
  - 고치는 셈은 `:core:model`의 `LessonDraft`(필드 바꾸기, 장면과 판서의 더하기·지우기·옮기기)와 `Aim`(놓은 자리를 `text`나 `area`로 적기). `lesson.json`을 `JsonObject` 그대로 들고 고친 필드만 바꿔 모르는 필드와 차례, 손대지 않은 수를 지킴
  - 화면의 상태는 `LessonEditor`. 고칠 때마다 `OpenedLesson.revised`로 강의 전체를 다시 검사해 그림과 재생기를 새것으로 바꿈. 문서와 음성은 `LessonSource`가 들고 있어 다시 읽지 않음
  - 검사하는 동안 온 고침은 버리지 않고 차례로 줄 세움(`SceneEdits.work`). 그 사이 고칠 장면이나 판서가 없어졌으면 하지 않고 알림
  - 창에 적던 글은 `rememberSaveable`에 두어 화면을 돌려도 남김. 창을 열면 재생을 멈춰 장면이 넘어가지 않게 함
  - 웹 문서에서 놓은 자리의 낱말은 화면 밖 웹뷰에 물음(`words.js`). 보이는 곳마다 한 번 물은 답을 기억함
  - 저장은 `:core:data`의 `LessonSaving`. 같은 폴더에 새 파일을 다 쓰고 읽어 확인한 뒤 바꿔 넣음. 연 때의 내용과 다르면 쓰지 않고 물음. 실제 파일이 아니거나 쓸 수 없으면 강의 전체를 `.lecture`로 묶어 다른 이름으로 저장함
  - `.lecture`를 고칠 때는 `lesson.json`만 새로 쓰고 나머지 파일은 압축을 풀지 않고 옮김(`LessonPacker`)
- 대본 확인: 규칙은 저장소의 `docs/DRAFT.md`가 먼저이고, `desktop/src/draft/`와 `desktop/src-tauri/src/lesson/approve.rs`를 옮김
  - 초안은 음성 길이를 글자로 어림한 강의로 바꿔(`LectureDraft`의 `parseDraft`) 강의의 검사, 시각, 그림을 그대로 씀. 여는 것은 `OpenedLesson`의 하위 클래스 `OpenedDraft`
  - 고치는 셈은 `DraftSentences`. 되돌리기와 한 번에 하나씩 하는 일은 장면 편집과 함께 쓰는 `SceneEdits`, 저장도 같은 `LessonSaving`. 장면 편집과 달리 오류가 있어도 저장함
  - 승인은 `:core:data`의 `DraftApprovals`가 `noBackupFilesDir/approvals`에 적음. 승인한 초안의 글과 문서와 옆 파일의 SHA-256을 적고, 지금 것과 견줘(`DraftChanges`) 바뀐 장면을 가림. 강의 폴더의 파일이나 문서의 코드로는 승인되지 않음. 부르는 곳은 승인 창의 단추 하나
  - 화면이 보이는 동안 2초마다 초안의 글과 문서의 크기·고친 때를 봄. 두 번 이어 같을 때(다 썼을 때) 다시 읽고, 저장하지 않은 편집이 있으면 알리기만 함
  - 폴더 고르기로 연 초안은 바꿔 넣을 수도, 심볼릭 링크를 가려낼 수도 없어 보기와 검사만 함
- 파일: 풀지 않고 필요한 것만 읽음. 음성은 해독해 `noBackupFilesDir/lesson`에 두고 닫을 때 지움. 캐시에 두면 강의를 보는 중에 시스템이 비울 수 있음. 쪽 그림과 음성은 셋까지만 들고 있음. 저장 공간이 모자란 것(`NoSpace`)과 메모리에 담을 수 없을 만큼 큰 것은 강의의 오류로 한 번만 알림
- 문서의 화면
  - PDF와 나머지를 `Shown` 하나로 나눔. 검사는 여기에 쪽과 글의 자리를 묻고, 재생과 영상은 그 화면의 그림(`Sheet`)을 받음
  - `:engine:lesson`은 웹뷰를 모름. 인터페이스 `LessonStage`를 두고 `:feature:document`의 `WebStage`가 구현하며 `AppContainer`가 이음
  - 검사할 때 장면마다의 화면을 한 번씩 그림으로 뽑아 `noBackupFilesDir/lesson`에 두고, 재생과 영상이 그 그림을 씀. 웹뷰는 검사가 끝나면 바로 놓음
  - 웹뷰는 앱에만 보이는 가상 화면(`VirtualDisplay`와 `Presentation`)에 둠. 긴 변이 1280 CSS px이고 화소는 영상 크기라, 기기의 화면 크기, 방향, 꺼짐과 상관이 없음. 앱에 하나씩만 돌아 강의 여럿을 함께 열면 차례로 검사함
  - 문서에 묻고 옮기는 스크립트는 PC판의 `places.js`와 `stage.js`를 고치지 않고 옮긴 것. 고칠 때는 PC판을 먼저 고치고 다시 옮김
  - 읽지 못한 그림(md, ipynb): 화면의 주소에 문서의 자리를 `?file=file:///lecture/…`로 붙여 PC판과 같은 방법으로 풂. `fragment.js`가 그림의 이름을 정리하기 전에 `data-src`로 옮기고, `page.js`가 문서가 있는 폴더의 그림만 읽어 보이며 읽지 못한 주소를 `hvLost`에 넣음. `stage.js`가 이름과 보이는지를 답함
  - 막힌 인터넷 주소: CSP가 막을 때의 `securitypolicyviolation`을 `stage.js`가 모아 답함. 탭 아이콘의 것은 `icon.js`가 먼저 걸러 냄
  - 스크롤 막대: 웹뷰의 막대는 끔. html이 스스로 폭을 정한 막대(`::-webkit-scrollbar`)도 자리를 차지하지 않게, PC판의 `bare.js`를 모든 틀에서 문서보다 먼저 돌림(`addDocumentStartJavaScript`)
  - 그림을 뽑는 때: 스크립트가 화면이 멎었다고 답하고, 웹뷰가 그 모습을 실제로 내보낸 뒤(`postVisualStateCallback`, `registerFrameCommitCallback`)에 `PixelCopy`로 읽음
  - 화면 녹화는 이 가상 화면의 창을 문서를 덮은 창으로 세지 않음(`RecordStage`)
- 남이 만든 html 강의: 보통 html 문서와 같은 울타리(「웹뷰의 외부 연결 막기」)를 씀. 다른 점은 아래와 같음
  - 틀에 넣지 않고 웹뷰의 맨 위 화면에 엶. 앱 화면과 메시지 통로가 없음. 앱이 `evaluateJavascript`로 묻고 값의 꼴을 검사함. 문서가 답을 꾸며도 바뀌는 것은 그 강의의 그림과 판서 자리뿐임
  - 옆 파일은 강의 폴더나 `.lecture` 묶음 안의 것만 돌려줌. 묶음의 경로 검사(`PackedLesson`)를 거친 이름으로만 찾음
  - 웹뷰 152보다 낡으면 열지 않고 업데이트를 안내함. md와 ipynb 강의는 88부터 됨
- 재생의 시계: `AudioTrack`이 실제로 낸 샘플의 수(`getTimestamp`). 쪽, 판서, 자막이 이것을 따름
- 멈춤 문제
  - 문제 화면은 영상의 px로 그리는 그림 하나임. 재생에서는 그 그림의 보기 위에 누르는 자리만 겹쳐, 앱과 영상의 모양이 갈라지지 않음
  - 정답과 설명의 자리까지 재어 처음부터 비워 둠. 정답을 보일 때 문제와 보기가 움직이지 않음
  - 수식: 규칙은 `docs/MATH.md` 「멈춤 문제」가 먼저임. 글은 `QuizSheet`가 그리고, 수식만 `WebStage`의 앱 안 화면(`quiz.html`)에서 KaTeX로 그림
    - 검사할 때 수식의 폭과 높이를 재어 줄을 나누고, 정한 자리에 그려 투명한 그림으로 `noBackupFilesDir/lesson`에 둠. 재생, 영상, 장면 편집이 같은 그림을 겹침
    - 웹뷰의 그림에는 투명한 바탕이 없어, 흰 바탕과 검은 바탕에 그린 둘을 견주어 비치는 정도를 셈(`clearOf`)
    - 여는 표시가 하나도 없는 문제는 웹뷰를 열지 않고 전과 같은 길로 그림
    - 웹뷰가 그리지 못하면 강의를 막지 않고 적은 글 그대로 보이며, 까닭을 강의의 경고로 알림
  - `LessonPlayer`는 다음에 멈출 때(`LessonTimes.nextStop`)까지만 소리를 냄. 답을 기다리는 동안에는 재생을 받지 않음
  - 고른 답은 `LessonViewModel`에만 두고 그 장면을 떠나면 잊음
- 음성: `MediaCodec`으로 풀어 48kHz로 바꿈(`Resampler`). 앞뒤로 밀리지 않는 거르개라 소리가 나는 때가 그대로임
- 영상
  - 장마다 시각을 정해 그리고 YUV로 바꿔(`VideoFrames`, BT.709 제한 범위) `MediaCodec`에 넣음. 바뀐 것이 없는 장은 앞 장을 다시 넣음. 소리는 같은 시각만큼 이어 넣음
  - AAC 압축기가 앞에 덧붙이는 빈 소리(`KEY_ENCODER_DELAY`, 없으면 2048개)만큼 소리의 시각을 당김. 당기지 않으면 음성이 43ms 늦음
  - 앱에 하나인 `VideoMaker`가 화면과 상관없이 만들고, `MakeService`(안드로이드 15부터 `mediaProcessing`, 그 전은 `dataSync`)와 깨우기 잠금이 뒤에서도 이어지게 함
  - 다 쓸 때까지 `IS_PENDING`으로 두고, 실패하거나 취소하면 지움. 앱이 죽어 남은 것은 다음에 켤 때 지움(`MovieFile.tidy`)
  - 자막과 챕터 목록은 영상 옆에 둠. 시스템이 받지 않으면 문서(Documents) 폴더의 `Hossam Lecture Studio`에 두고 그 자리를 알림

### 수업 저장

- 규칙은 저장소의 `docs/LESSON.md` 「수업을 강의로 저장하기」가 먼저임. 장면으로 나누는 셈은 PC판의 것을 옮김
- 나눈 자리
  - `:core:model`의 `classroom`: `ClassTape`(소리와 시각), `ClassLines`(쪽에 있는 선의 변화를 획으로), `ClassNotes`(있던 일을 한 줄씩 적는 꼴), `ClassScore`(적은 것을 장면과 `lesson.json`으로), `DeckFiles`(덱에서 복사할 것). 안드로이드가 없어 단위 시험으로 봄
  - `:core:data`의 `ClassFolders`: 강의 폴더, 녹음 조각과 있던 일의 파일, 장면마다의 wav, 끝내지 못한 수업의 표식(`noBackupFilesDir/class`)
  - `:feature:document`의 `classroom`: `PdfClass`와 `DeckClass`. 보는 쪽과 클릭, 그은 선을 시각과 함께 말함. `:core:ui`의 `ClassStage`로 이어 `:feature:record`를 모르게 함
  - `:feature:record`: `ClassKeeper`(상태와 차례. 앱에 하나), `ClassService`(앞쪽 서비스와 알림), `ClassUi`(창과 단추)
- 시각: 소리와 판서가 모두 `SystemClock.uptimeMillis`를 씀. 멈춘 동안은 빼고, 소리는 받은 샘플의 수로 맞춤. 펜의 시각은 `MotionEvent`의 것이라 화면이 바빠도 밀리지 않음
- 굵기: 강의의 `width`는 쪽을 100%로 볼 때의 CSS px이므로 PDF의 pt에 4/3을 곱함. 쪽의 크기와 상관없음
- 저장하지 않은 판서: 파일을 새로 열어 거기 있는 판서와 견줌. 파일에 없는 것은 0ms에 이미 있는 획으로 적고, 강의에 복사하는 PDF에서는 지움. 그래야 같은 선이 두 번 보이지 않음
- 앱이 꺼져도 남게: 녹음과 있던 일을 나눠 쓰고, 끝낼 때 장면마다의 wav로 나눔. 나누는 동안 녹음이 두 벌이라 그만큼의 공간을 미리 봄. 다음에 켤 때 표식에 적힌 수업을 모두 마무리함. 한 번 막힌 것은 켤 때마다 같은 자리에서 꺼지지 않게 남아 있다고만 알리고, 「다시 마무리」를 누를 때 함. 강의 글은 통째로 만들지 않고 파일에 흘려 써, 긴 수업도 메모리를 채우지 않음
- 앱이 뒤에 있을 때: `microphone` 앞쪽 서비스가 녹음을 이어 감. 시스템이 소리를 막았는지 0.5초마다 보고(`activeRecordingConfiguration`) 멈춤으로 바꿈. 처음부터 막혀 있던 것도 앎
- 화면을 찍지 않으므로 `MediaProjection`을 쓰지 않음. 화면 녹화와 마이크를 다투지 않게 한쪽이 도는 동안 다른 쪽은 시작하지 못함
- 떠난 슬라이드의 판서: Android판은 슬라이드마다의 판서를 간직하므로 사라졌다고 적지 않음

### 자동 업데이트

- 모듈 `:feature:update`. 권한(`INTERNET`, `REQUEST_INSTALL_PACKAGES`)과 결과를 받는 `InstallReceiver`의 선언도 이 모듈의 매니페스트에 둠. 앱에 하나인 `Updater`(`AppContainer`가 만듦)가 상태를 가지고 `UpdateDialogs`가 그 상태를 창으로 보임
- 확인: PC판과 같은 방식으로, 미리 보기 릴리스 `android-updater`에 올린 `latest.json` 하나(`https://github.com/leekh4232/hossam-lecture-studio/releases/download/android-updater/latest.json`)를 읽어 그 판이 `versionName`보다 높으면 알림. PC판과 저장소를 함께 쓰므로 `releases/latest`는 쓰지 않음. GitHub API도 쓰지 않음. 로그인 없는 API는 인터넷 주소마다 시간당 60번뿐이라 여러 기기가 한 주소를 쓰는 교실에서 막힘. 앱을 켤 때는 하루 한 번까지(실패한 것도 한 번으로 셈), 새 판이 있을 때만 알림. 「새 판 확인」을 누르면 결과나 까닭을 늘 알림. 실패 창의 제목은 확인, 받기, 설치 가운데 멈춘 단계를 따름. 파일이 아직 없으면(404) 새 판이 없는 것으로 보고, 403, 429, 5xx는 「잠시 뒤에 다시」로 알림
- `latest.json`: `version`, `versionCode`, `notes`(바뀐 것), `url`(APK), `size`, `sha256`(소문자 16진수). `tools/make_latest_json.py`가 정식 서명한 APK에서 만들고 앱의 읽는 규칙에 맞는지 봄. `versionCode`는 다음 판을 낼 때 견주려고 적은 것이고, 앱은 받은 APK에서 직접 읽음
- 받기: `url`은 이 저장소의 `android-v<그 판>` 릴리스에 있는 `.apk`여야 함. 아니거나 `size`, `sha256`이 없으면 받지 않음. 앱 캐시의 `update` 폴더에 받고, 끝나거나 취소하면 지움. 앱이 꺼져 남은 파일은 다음에 켤 때 지움
- 검사(하나라도 다르면 지우고 알림): 크기, sha256, 앱 ID, 지금보다 높은 versionCode, 같은 서명
- 설치: `PackageInstaller` 세션에 담아 넘기고 시스템 설치 창을 띄움. 「알 수 없는 앱 설치」 허락이 없으면 그 설정 화면으로 보내고, 돌아오면 이어서 함. 앱이 뒤에 있는 동안에는 시스템이 설치 창을 막으므로, 앱의 창에 「설치 창 열기」를 두어 돌아와서 엶
- 막는 때: 저장하지 않은 변경이나 되살릴 수 없는 판서가 있는 문서, 녹화 중. 받기 전과 설치 창을 띄우기 직전에 봄. md, ipynb, html의 판서는 저장할 수 없으므로 내보내고 문서를 닫아야 함
- 연결: `HttpURLConnection`. 넘겨진 주소를 스스로 따라가지 않게 하고 하나씩 허락한 호스트인지 봄(`isAllowed`). `User-Agent`를 적지 않으면 안드로이드가 기기 이름을 실으므로 앱 이름과 판만 적음

### 불편한 점 보내기

- 규격: Hossam 앱이 함께 쓰는 [`feedback-spec.md`](https://github.com/leekh4232/hossam-repo-sync/blob/main/docs/feedback-spec.md)의 순서, 문구, 오류 처리를 따름. 등록할 저장소는 `leekh4232/hossam-lecture-studio`로 코드에 고정함
- 모듈 `:feature:feedback`
  - `Feedback`: 앱에 하나(`AppContainer`가 화면을 처음 열 때 만듦). 쓴 글과 진행을 들고 있어 화면을 돌리거나 브라우저에 다녀와도 로그인과 등록이 이어짐
  - `Account`: 기기 로그인, 토큰 갱신(잠금으로 한 번에 하나)과 보관. `Sending`: 취소와 등록 시작을 잠금 하나로 가름
  - `GitHub`: `HttpURLConnection`. POST만 보내고 넘겨진 주소를 따라가지 않음. 길이를 정해 흘려보내 같은 요청을 스스로 다시 보내지 않게 함. 연결하기 전의 실패와 보낸 뒤의 실패를 나눔
- 여는 곳: 설정의 「정보와 라이선스」, 문서의 「더 보기」. 문서 웹뷰에는 이 기능을 부르는 다리나 주소가 없음
- 로그인 쪽은 시스템 브라우저로 열고, 앱이 앞에 있을 때 한 번만 저절로 엶
- 보관: `noBackupFilesDir/feedback`(클라우드 백업과 기기 이전에서 빠짐)
  - `draft.json`: 제목, 내용, 「결과를 모름」 표시. 쓰는 대로 적고, 표시는 등록 요청을 보내기 전에 적음. 등록하면 지움
  - `sign-in`: Android Keystore의 AES-GCM 키로 암호화한 토큰. 풀 수 없으면 버리고 다시 로그인함. 키를 쓸 수 없으면 파일에 쓰지 않음
  - 토큰과 `device_code`는 화면 상태, 로그, 오류 글, Intent, 저장 상태(Bundle)에 넣지 않음. 앱이 죽으면 하던 로그인은 처음부터 다시 함
- 닫기: 로그인하는 동안 닫으면 취소함. 등록 요청을 보내는 동안은 뒤로 가기와 단추를 막음. 그 사이 다른 앱이 문서를 넘기면 결과를 받은 뒤에 그 문서를 보임

## 빌드 구성

### 버전 표

- 확인한 날: 2026-12-19. 값은 Google Maven(`dl.google.com/android/maven2`), Maven Central, Gradle 서비스의 메타데이터와 공식 출시 기록에서 읽음
- 최소 SDK 칸은 공개된 AAR 안 `AndroidManifest.xml`의 `minSdkVersion`을 읽은 값

| 항목 | 버전 | 나온 날 | 최소 SDK | 출처 |
| --- | --- | --- | --- | --- |
| Gradle(래퍼) | 9.9.4 | 2026-12-10 | - | https://services.gradle.org/versions/current |
| Android Gradle Plugin | 9.5.3 | 2026-11-25 | - | https://developer.android.com/build/releases/gradle-plugin |
| Kotlin, Compose 컴파일러 플러그인 | 2.5.0 | 2026-12-02 | - | https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/ |
| KSP(Room용) | 2.3.16 | 2026-12-16 | - | https://github.com/google/ksp/releases/tag/2.3.16 |
| JDK | 21(설치한 것 21.0.7, AGP 9.5 최소 17) | - | - | AGP 9.5 요구 사항(위 AGP 주소) |
| Compose BOM | 2026.12.00 | 2026-12-02 | - | https://dl.google.com/android/maven2/androidx/compose/compose-bom/2026.12.00/compose-bom-2026.12.00.pom |
| Compose UI·Foundation(BOM 안) | 1.13.1 | 2026-12-02 | 24 | https://developer.android.com/jetpack/androidx/releases/compose-ui |
| Material 3(BOM 안) | 1.5.0 | 2026-11-19 | 24 | https://developer.android.com/jetpack/androidx/releases/compose-material3 |
| Material 3 adaptive(BOM 안) | 1.3.0 | 2026-08-12 | 확인 필요 | Google Maven 메타데이터 |
| Ink(`androidx.ink:*` 8개) | 1.0.0 | 2025-12-17 | 23 | https://developer.android.com/jetpack/androidx/releases/ink |
| Activity Compose | 1.13.1 | 2026-12-18 | 23 | Google Maven 메타데이터 |
| Lifecycle ViewModel Compose | 2.11.1 | 2026-11-19 | 확인 필요 | Google Maven 메타데이터 |
| Navigation 3(`navigation3-runtime`·`-ui`) | 1.2.2 | 2026-11-19 | 24 | https://developer.android.com/jetpack/androidx/releases/navigation3 |
| Room | 2.8.5 | 2026-09-09 | 23 | Google Maven 메타데이터 |
| DataStore Preferences | 1.3.0 | 2026-10-21 | 확인 필요 | Google Maven 메타데이터 |
| kotlinx-coroutines | 1.11.0 | 2026-05-07 | - | Maven Central |
| MuPDF fitz | 1.28.5 | 2026-09-25 | 21 | https://maven.ghostscript.com/com/artifex/mupdf/fitz/maven-metadata.xml |
| JUnit 4 | 4.13.2 | 2021-02-13 | - | Maven Central |
| Robolectric | 4.18.1 | 2026-11-18 | - | Maven Central |
| AndroidX Test(ext-junit, runner, espresso) | 1.3.0, 1.7.0, 3.7.0 | 2025-07-30 | - | Google Maven 메타데이터 |
| Compose UI Test(BOM 안) | 1.13.1 | 2026-12-02 | - | Google Maven 메타데이터 |
| ktlint Gradle 플러그인(`org.jlleitschuh.gradle.ktlint`) | 15.0.1(ktlint 기본값 1.8.0) | 2026-12-10 | - | https://plugins.gradle.org/m2/org/jlleitschuh/gradle/ktlint/org.jlleitschuh.gradle.ktlint.gradle.plugin/maven-metadata.xml |

- Gradle: AGP 9.5의 최소·기본 Gradle은 9.6.0임(확인함). 9.9.4와 AGP 9.5.3으로 `assembleDebug`가 성공함(확인함)
- AGP 9는 Kotlin을 플러그인 안에 품으므로(KSP 2.3.16 출시 설명의 「AGP built-in Kotlin」) `org.jetbrains.kotlin.android` 플러그인은 따로 걸지 않고 Compose 컴파일러 플러그인(`org.jetbrains.kotlin.plugin.compose`)만 검. 이 구성으로 Kotlin과 Compose가 컴파일됨(확인함). 순수 JVM 모듈 `:core:model`만 `org.jetbrains.kotlin.jvm` 2.5.0을 걸고 JVM 17로 맞춤
- KSP 2.3.x는 Kotlin 버전과 따로 번호를 매기는 KSP2임. KSP README 「Compatibility and Minimum Requirements」는 KGP 2.2.10 이상, AGP 내장 Kotlin은 9.0.0-alpha14 이상, Gradle 8.13 이상만 요구하고 「KSP와 Kotlin은 따로 올려도 됨」이라고 적음(확인함, 2026-12-19). KSP 2.3.16 + Kotlin 2.5.0 + AGP 9.5.3 내장 Kotlin으로 Room 코드 생성, 단위 시험, `assembleDebug`가 성공함(확인함)
- 내비게이션은 Navigation 3을 씀. 목적지가 다섯뿐이고 뒤로 가기 묶음을 상태 목록으로 직접 들고 있는 편이 이 앱의 「저장하지 않은 변경 알림」(S18)을 끼우기 쉬움. Navigation Compose 2.10.2도 됨(대안)
- 의존성 버전은 `gradle/libs.versions.toml` 한 곳에 둠. Compose 계열은 BOM으로만 맞추고 따로 적지 않음
- Compose BOM과 Material 3는 `:core:ui`가 `api`로 내보냄. 화면 모듈은 `:core:ui`만 걸면 같은 버전을 받음
- MuPDF: 소스 저장소의 최신 태그는 1.28.7이지만 Maven에 올라온 최신은 1.28.5임(확인함). Maven `https://maven.ghostscript.com`를 `settings.gradle.kts`의 저장소 목록에 더하고 1.28.5를 씀. 이 문서의 MuPDF 소스 인용은 1.28.7 기준이고, 인용한 함수는 1.28.5 자바 소스에도 같은 줄에 있음(`PDFDocument.java` 205~209행 확인함)
- MuPDF 안드로이드 라이브러리 빌드 설정(확인함): `minSdkVersion 21`, `compileSdkVersion 33`, `targetSdkVersion 36`, NDK 28.2. 배포 AAR(21.6MB)에 ABI 4개(`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`)가 들어 있음(확인함)
- Ink는 저지연 그리기에 `androidx.graphics:graphics-core` 1.0.4를 끌고 옴(확인함). 따로 적지 않음
- ktlint: 이 문서에 정한 방식이 없어 Gradle 플러그인 하나(`org.jlleitschuh.gradle.ktlint` 15.0.1)를 고름. 루트 `build.gradle.kts`의 `subprojects`에서 모든 모듈에 걸고, `ktlintCheck`로 검사함. ktlint 본체는 플러그인 기본값 1.8.0을 씀(15.0.1 소스 `KtlintExtension.kt`에서 확인함. 2.0.0도 받지만 기본값을 그대로 둠). AGP 9 내장 Kotlin 모듈도 플러그인이 찾음(확인함)
- ktlint 규칙 조정은 `.editorconfig`의 한 줄뿐임: `@Composable` 함수는 대문자로 시작하는 Compose 관례를 따르도록 `function-naming` 규칙에서 뺌.
- 자동 빌드: 저장소 루트의 `.github/workflows/android.yml`. `android/`나 이 워크플로가 바뀐 main push와 Pull Request에서 `ktlintCheck`, `lint`, `test`, `assembleDebug`를 차례로 돌리고 디버그 APK를 아티팩트 `hossam-lecture-studio-android-debug-apk`로 올림. 릴리스는 만들지 않음
- 워크플로 설정: `ubuntu-latest`, Temurin JDK 21, 권한 `contents: read`, 비밀값 없음. 액션 주 버전은 `actions/checkout@v7`(7.0.1), `actions/setup-java@v6`(6.3.0), `gradle/actions/setup-gradle@v6`(6.5.0, Gradle 캐시 맡음), `actions/upload-artifact@v7`(7.0.2). 각 저장소의 최신 릴리스에서 확인함(2026-12-19)

### SDK 값

| 값 | 정함 | 까닭 |
| --- | --- | --- |
| `minSdk` | 29(Android 10) | DESIGN 결정. Compose 1.13.1·Material 3 1.5.0·Navigation 3 UI가 24, Ink 1.0.0·Room·Activity가 23으로 모두 29보다 낮으므로(확인함) 29를 그대로 둠 |
| `compileSdk` | 37.1(Android 17, 부 단계 1) | Compose 출시 기록: 「compileSdk for Compose libraries updated to 37.1. This will require transitively updating compileSdk for all apps」(확인함). AGP 9.5가 받는 최대 API가 37(확인함). AGP 9 문법 `compileSdk { version = release(37) { minorApiLevel = 1 } }`로 빌드됨(확인함) |
| `targetSdk` | 36(Android 16) | 구글 플레이 요구: 2026-08-31부터 새 앱과 업데이트는 API 36 이상(확인함). 37로 올리는 것은 Android 17 동작 변화를 본 뒤에 함 |
| build-tools | 37.0.0 | AGP 9.5 최소 36.0.0(확인함) |
| ABI | `arm64-v8a`만(`ndk.abiFilters`) | 갤럭시 탭은 64비트 ARM임(추정). MuPDF 네이티브 라이브러리 크기를 줄임. 에뮬레이터 시험이 필요하면 `x86_64`를 디버그 빌드에만 더함 |

- 깔아 둔 SDK 구성과 가상 기기는 [`README.md`](README.md) 「개발 환경」에 있음
- NDK는 필요 없음: MuPDF AAR 안에 미리 빌드한 `libmupdf_java.so`가 들어 있음(확인함, 아래 16KB 절)
- 최소 버전(API 29) 기기 시험용 이미지는 아직 없음. 손바닥 표시(`FLAG_CANCELED`)가 없는 API 29~32 동작을 보려면 `system-images;android-29;google_apis;arm64-v8a`를 더해야 함(시험 승인 때 함께 정함)

### 16KB 쪽 크기

- 37.1·37.2 시스템 이미지는 16KB 쪽 크기판만 있어 MuPDF가 16KB에 맞는지 봄
- 확인함(2026-12-19, `fitz-1.28.5.aar`을 임시 폴더에 받아 `.so`의 ELF 프로그램 머리 `PT_LOAD` 정렬값만 읽음. 실행·빌드는 안 함)

| ABI | 파일 크기 | `PT_LOAD` 정렬 | 16KB |
| --- | --- | --- | --- |
| `arm64-v8a` | 10.8MB | 16384 | 맞음 |
| `x86_64` | 11.3MB | 16384 | 맞음 |
| `armeabi-v7a` | 7.6MB | 4096 | 해당 없음(32비트) |
| `x86` | 11.2MB | 4096 | 해당 없음(32비트) |

- 16KB 쪽 크기는 64비트 기기에만 걸리므로 이 앱이 쓰는 `arm64-v8a`는 맞음. MuPDF 빌드 설정의 NDK 28.2가 16KB 정렬을 기본으로 한다는 사실과도 맞음(추정: NDK r28부터 기본값이라는 안드로이드 안내를 근거로 함)
- APK 안에서 `.so`를 압축하지 않고 16KB 경계에 두는 일은 AGP가 함(추정: AGP 8.5.1부터 기본). 실제 APK에서 맞는지는 뼈대 작업 뒤 `zipalign -c -P 16 -v 4`로 확인(승인 필요)
- 이대로면 37.1·37.2(16KB) 시스템 이미지를 더해도 MuPDF가 걸림돌이 되지 않음(추정). 실제로 띄워 보는 일은 시험 승인 뒤
- targetSdk 36이 걸리는 동작(「화면 방향과 크기」 절에 반영함)
  - 가장자리까지 그리기(edge-to-edge)가 강제됨: 모든 화면에서 시스템 막대 영역을 `WindowInsets`로 비켜 둠
  - 큰 화면(가장 짧은 폭 600dp 이상)에서 화면 방향 고정·크기 조절 막기 설정을 시스템이 무시함: 가로·세로 모두 그리도록 이미 설계함

### 빌드 종류

- `debug`: 디버그 서명, 앱 ID 뒤 `.debug`. 엔진 로그 켬
- `release`: R8 줄이기 켬. MuPDF 자바 클래스는 JNI가 이름으로 찾으므로 `-keep class com.artifex.mupdf.fitz.** { *; }`를 둠. fitz 1.28.5 AAR에는 자체 규칙(`proguard.txt`)이 없어서(확인함) `engine/pdf/consumer-rules.pro`에 넣음. 서명한 릴리스 빌드에서 PDF 보기, 판서 저장, 강의 영상이 되는 것을 봄(에뮬레이터, 2026-12-25)
  - 이름은 바꾸지 않음(`-dontobfuscate`). 소스가 공개이고, 화면 상태에 클래스 이름으로 저장한 enum이 다음 판에서도 읽힘
  - Room, kotlinx.serialization, Ink는 라이브러리의 자체 규칙을 씀. `@JavascriptInterface`는 AGP의 기본 규칙이 남김. 서비스와 리시버는 매니페스트에서 AGP가 규칙을 만듦
- 서명 키는 저장소에 넣지 않음. `~/.hossam-lecture-studio-android/`의 `release.p12`와 `signing.properties`를 읽어 서명하고, 없으면 서명 없이 빌드함(GitHub Actions). 이 앱만의 키이며 옛 앱의 키와 다름(2026-12-25에 만듦). 키를 잃으면 설치된 앱을 업데이트할 수 없음
- 판 번호: `versionName`은 숫자 셋(`0.2.0`)이고 릴리스 태그는 앞에 `android-v`를 붙임(`android-v0.2.0`). `versionCode`는 1에서 시작해 APK를 밖에 내줄 때마다 1씩 올리고, 줄이거나 다시 쓰지 않음. 둘 가운데 하나라도 올리지 않으면 앱이 새 판으로 받지 않음
- 릴리스에는 정식 서명한 APK를 하나만 올리고, 그 APK로 만든 `latest.json`을 `android-updater`에 올림(차례는 README 「릴리스」)

### 매니페스트

- 권한: 영상 녹화와 수업 저장에 쓰는 다섯(`:feature:record`), 강의 영상에 쓰는 것(`:engine:lesson`의 앞쪽 서비스와 깨우기 잠금), 자동 업데이트에 쓰는 둘(`:feature:update`. `INTERNET`은 `:feature:feedback`도 씀), 폴더 트리와 바로 저장에 쓰는 `MANAGE_EXTERNAL_STORAGE`(`:core:data`)뿐임(DESIGN 「보안」). 평문 통신은 `usesCleartextTraffic="false"`로 막음. 라이브러리가 끌고 오는 권한이 있으면 `tools:node="remove"`로 뺌
- 자동 백업: `fullBackupContent`(안드로이드 11까지)와 `dataExtractionRules`(12부터. 클라우드 백업과 기기 옮기기)에서 앱의 바깥 저장 자리(`external`)를 뺌. 안드로이드 10에서는 강의를 이 자리에 만들기 때문임. 그 밖의 버전에서 강의가 놓이는 `Documents`는 앱 백업의 대상이 아님. 서명은 백업에서 늘 빠지는 `noBackupFilesDir`의 `signatures.db`에 따로 둠. 나머지 앱 자료는 전과 같이 백업함
- `MainActivity`: `launchMode="singleTask"`, `android:resizeableActivity="true"`, `windowSoftInputMode="adjustResize"`
- 인텐트 필터
  - `ACTION_VIEW`, `CATEGORY_DEFAULT`·`BROWSABLE`, `mimeType="application/pdf"`, 스킴 `content`
  - `ACTION_VIEW`, `text/markdown`·`text/x-markdown`. md를 다른 형식으로 알리는 앱이 많아 이름이 `.md`·`.markdown`으로 끝나는 `content` 주소도 받음
  - `ACTION_VIEW`, `application/x-ipynb+json`. `application/json`을 비롯한 다른 형식은 이름이 `.ipynb`로 끝나는 `content` 주소만 받음
  - `ACTION_VIEW`, `text/html`. 다른 형식은 이름이 `.html`·`.htm`으로 끝나는 `content` 주소만 받음
  - 강의 파일과 초안: 이름이 `.lecture`로 끝나거나 `lesson.json`, `draft.json`인 `content` 주소. 뒤의 둘은 안드로이드 12부터 있는 `pathSuffix`로 가림
  - `ACTION_SEND`, `application/octet-stream`(다른 앱이 `.lecture`를 모르는 형식으로 보냄), `application/pdf`, md의 두 형식, `application/x-ipynb+json`, `text/html`
- 태블릿 전용: `<supports-screens android:smallScreens="false" android:normalScreens="false" android:largeScreens="true" android:xlargeScreens="true"/>`로 플레이에서 작은 화면 기기를 거름(플레이 필터 문서, 확인함). `requiresSmallestWidthDp`는 플레이가 거르는 데 쓰지 않음(확인함). 플레이 콘솔 기기 목록에서 더 빼는 방법은 확인 필요
- APK를 직접 설치하면 휴대폰에도 깔림. 앱 안에서 막지 않고 그대로 둠(휴대폰 화면은 설계하지 않음)
- 글꼴: `core/ui/src/main/assets/fonts/NanumGothic-Regular.ttf` 하나(라이선스 글 `OFL.txt`를 함께 둠). 글 상자 편집 칸은 assets에서 바로 읽고, 엔진에는 처음 한 번 `noBackupFilesDir/fonts`에 풀어 둔 파일을 넘김

## 화면 설계

- 문서 화면, 첫 화면, 도구 막대의 배치는 `DESIGN.md` 「화면 모양」이 이 절보다 먼저임. 기능과 동작 규칙은 그대로 따름

### 목적지

| 목적지 | 화면 | 상태 보유자 | 들어오는 길 |
| --- | --- | --- | --- |
| `Home(tab)` | S1~S3, 북마크 모아 보기 | `HomeViewModel` | 앱 실행, 문서 닫기 |
| `Document` | S4 이후 문서 쪽 전부(S5~S30, S33, S34), md, ipynb, html 화면 | `DocumentViewModel`, md, ipynb, html은 `WebDocumentViewModel` | 최근 카드, 파일 열기, 다른 앱 「열기」·「공유」, 북마크 |
| `Explorer` | 폴더 트리로 파일 열기 | `ExplorerViewModel` | 첫 화면의 「파일 열기」, 열 수 없음 화면의 「다시 찾기」, 사본 알림의 「폴더 보기」 |
| `Settings` | S31~S32 | `SettingsViewModel` | 첫 화면 탐색 막대와 위 막대, 「더 보기」 → 설정 |
| `Feedback` | 불편한 점 보내기 | `Feedback`(앱 수명) | 설정 「정보와 라이선스」, 「더 보기」 → 불편한 점 보내기 |

- 창(저장, 암호, 서명, 인쇄 등)은 목적지로 만들지 않고 `DocumentUiState.dialog` 값 하나로 띄움. 창이 목적지면 회전·뒤로 가기 때 문서 상태와 어긋나기 쉬움
- 뒤로 가기 묶음은 `mutableStateListOf<Destination>()` 하나(Navigation 3의 `NavDisplay`에 넘김). 프로세스가 죽어도 되살리려고 목적지를 글자(`home`, `document`, `explorer`, `settings`, `feedback`)로 바꿔 `rememberSaveable`에 둠
- `Document`는 하나이고 어느 문서를 보일지는 `OpenTabs`가 정함(「탭」). 문서의 키는 URI 문자열이고 다른 앱에서 받은 URI도 같음

### 상태 모델

- ViewModel마다 `StateFlow<…UiState>` 하나를 내보내고 화면은 `collectAsStateWithLifecycle()`로 읽음
- 사용자 동작은 ViewModel의 함수 호출로 받음(`onPenPicked(color)`처럼). 한 번만 할 일(파일 고르기 창 띄우기, 공유 시트)은 `Channel<Effect>`로 내보냄
- 문서 화면 상태 나무

```
DocumentUiState
├ load: Opening(progress, bytesRead, size, pageCount?) | NeedsPassword(wrong) | Failed(reason, repairable) | Ready
├ file: FileInfo(displayName, size, writable, readOnlyReason)
├ access: Access(encrypted, owner, denied: Set<Permission>)
├ mode: View | Organize | Markup            // 위 막대의 「보기」「쪽」「메모·펜」
├ presenting: PresentState?                 // null이 아니면 발표 모드
├ layout: Continuous | Single | Two, readTheme: Light | Sepia | Dark
├ position: PagePosition(page, offsetInPage, zoom)
├ side: SidePanel(open, tab: Thumbs | Outline | Bookmarks | Annots)
├ search: SearchState?(query, hits, current, scannedUpTo, done)
├ textSelection: TextSelection?(page, quads, copyAllowed)
├ tool: ToolState(current, colorIndex, widthIndex, opacity, markerMode, eraserMode, textSize)
├ picked: PickedAnnot?(page, ref, kind, bounds)
├ history: History(canUndo, canRedo, dirty, counts: ChangeCounts, structureChanged, passwordsPending)
├ organize: OrganizeState(picked: Set<Int>, cut: List<Int>)
├ dialog: null | Unsaved | SaveAs | Saving(stage, written, total) | RestoreDraft | Password | Signature
│         | Security | Compress | Print | GoToPage | Unlock
└ notice: 스낵바 한 개(Saved, PermissionBlocked(perm), Error(message))
```

- `DocumentViewModel`이 `DocumentSession`(열린 `OpenDocument`, 엔진 스레드, 저장 관리자)을 가짐. 회전해도 ViewModel이 살아 있어 다시 열지 않음
- 프로세스가 죽으면 세션도 사라짐. 다시 열 때 최근 목록의 읽던 자리와 임시 보관본(S22)으로 되살림. `SavedStateHandle`에는 URI, 모드만 둠

### 화면 방향과 크기

- 가로·세로는 창 크기로 가름: `currentWindowAdaptiveInfo().windowSizeClass`와 `LocalWindowInfo.current.containerSize`의 폭 > 높이
- 회전 처리: 액티비티를 다시 만들게 둠(`configChanges` 쓰지 않음). 쪽 판은 「지금 쪽 + 쪽 안 위치(쪽 높이 대비 비율) + 폭 맞춤 대비 확대 배율」을 들고 있다가 새 크기에서 같은 자리를 다시 셈
- 가로·세로 차이(시안 그대로)

| 부분 | 가로 | 세로 |
| --- | --- | --- |
| 위 막대 | 한 줄. 모드 단추가 제목 오른쪽 | 두 줄. 모드 단추가 아래 줄(S6) |
| 옆 칸 | 문서를 밀어냄(`Row`) | 문서 위에 겹침(가림막 + 왼쪽에서 밀려 나옴) |
| 설정 | 묶음 목록과 항목을 나란히(`Row`) | 목록 → 항목 차례로(S32) |
| 첫 화면 | 왼쪽 탐색 막대 + 카드 격자 | 같음, 카드 열 수만 줄임 |

- 밝은·어두운 모드: 앱 색은 시스템을 따름(`isSystemInDarkTheme()`). 색표는 시안의 CSS 변수(`--primary` 등)를 Material 3 `lightColorScheme`·`darkColorScheme`으로 옮김. 시안 색을 확정했으므로 기기 배경화면 색(dynamic color)은 쓰지 않음
- 문서 쪽은 앱 모드와 따로 읽기 테마를 따름(S2, S12). 밝게는 그대로, 세피아와 어둡게는 쪽 그림을 그릴 때 `ColorFilter.colorMatrix`로 바꿈. 다시 그리지 않으므로 테마를 바꿔도 바로 바뀜
  - 세피아: 흰색을 `#F4ECD8`, 검정을 `#4A3B28`로 옮기는 행렬(PC판과 같은 값)
  - 어둡게: 밝기를 뒤집고 색상은 지키는 행렬. PC판의 `invert(.88) hue-rotate(180deg)`를 곱한 값. 종이는 `#1F1F1F`이고 사진도 뒤집힘
  - 옆 칸 작은 쪽도 같은 테마를 따름. 첫 화면의 작은 그림은 그대로 둠
  - 앱이 만든 노트와 플래너 쪽은 늘 원래 색. 쪽마다 `ReadTheme.on(document, page)`로 정하고, 쪽·타일·작은 쪽·발표 모드가 함께 씀. 「빈 쪽 넣기」의 쪽은 테마를 따름
- 가장자리까지 그리기: `enableEdgeToEdge()`를 부르고 위 막대·아래 도구 막대·스낵바에 `WindowInsets.safeDrawing`을 적용

### Home(S1~S3)

```
HomeScreen
├ HomeTopBar: 메뉴, 제목 「Hossam Lecture Studio」(좁으면 줄임표), 찾기, 설정. 메뉴는 탐색 막대 펼치기, 찾기는 최근 목록에서 이름 찾기(확정)
└ Row
   ├ HomeRail: 파일 열기, 새 노트, 최근, 북마크, 설정(모두 같은 모양의 항목)
   └ when(tab)
      ├ Recent: 비었으면 EmptyState(S3) 아니면 LazyVerticalGrid(RecentCard)
      └ Bookmarks: 파일별로 묶은 LazyColumn(BookmarkRow)
```

- `HomeViewModel` 상태: `recent: List<RecentItem(uri, name, subtitle, thumbnail?, lost)>`, `bookmarks`, `tab`
- 동작과 결과

| 동작 | 결과 |
| --- | --- |
| 「파일 열기」 | `Explorer`로 감. 안드로이드 10에서는 `OpenDocument`(PDF, md, ipynb, json, 글, 형식을 모르는 파일) 고르기 창 → URI 받으면 영구 권한 받고 `Document(uri)`로 감 |
| 「새 노트」 | 노트를 고르는 창 → PDF를 만들어 「메모·펜」으로 엶(「노트와 플래너」 절). 만들지 못하면 알림 |
| 카드 누름 | `lost`가 아니면 `Document(uri)`. 읽던 자리는 문서 화면이 최근 목록에서 읽음 |
| 카드 길게 누름 | 체크 모드(아래). 그 카드를 체크함 |
| 카드의 ⋮ 누름(48dp), 마우스 오른쪽 누르기, S펜 옆 단추를 누른 채 댐 | 메뉴 「공유」(`ACTION_SEND`, 읽기 권한 붙여 보냄. `lost`면 없음), 「목록에서 빼기」 |
| `lost` 카드 누름 | 흐린 카드에 「파일을 찾을 수 없음」(S1). 누르면 S25 화면(「다시 찾기」·「목록에서 빼기」) |

- `lost` 판정: 첫 화면을 그릴 때마다 최근 항목 URI에 `DocumentsContract`로 이름·크기를 물어보고 `SecurityException`이나 `FileNotFoundException`이면 `lost`. 20개만 있으므로 화면에 들어올 때 한 번 IO 스레드에서 함
- 체크 모드: 체크한 카드가 하나라도 있는 동안임. 체크한 주소를 차례대로 `rememberSaveable`에 두어 회전해도 남고, 목록에서 사라진 문서는 빠짐
  - 카드를 누르면 체크를 켜고 끔. 마지막 하나를 끄거나 X, 뒤로 가기로 끝남. 탐색 막대와 「열린 문서」 줄은 자리를 지킨 채 막고, 카드의 ⋮는 숨김
  - 위 막대(`PickingBar`): X, 「N개 선택」, 「전체 선택」(이름 찾기로 걸러진 것만), 「열기」, 「공유」, 「목록에서 빼기」. 폭이 640dp(글자 크기 배율을 곱함)보다 좁으면 아이콘만 보임
  - 열기: 고른 차례로 탭에 엶(`OpenTabs.openAll`). 이미 열린 문서는 그 탭을 쓰고, 새 탭은 최대 탭 수의 남은 자리만큼만 엶. 맨 앞 문서만 읽고 나머지는 그 탭을 처음 볼 때 읽으므로 암호와 고치기도 그때 물음. 탭을 꺼 두었고 둘 이상이면 켜도 되는지 먼저 물음. 열지 못한 수와 찾을 수 없는 파일의 수는 창 하나로 알림
  - 공유: 둘 이상이면 `ACTION_SEND_MULTIPLE`. 읽기 권한은 `ClipData`로 모든 파일에 넘김. 형식이 섞이면 `text/*`처럼 공통 묶음, 없으면 `*/*`. 찾을 수 없는 파일은 빼고, 하나라도 보낼 수 없는 파일이면 아무것도 보내지 않고 알림. 공유한 뒤에도 체크는 남음
- 목록에서 빼기와 실행 취소: 파일은 지우지 않음. 줄은 바로 지우고 `HomeViewModel.removed`에 들고 있음. 그동안 영구 권한은 `RecentDocuments.hold`로 지키고 작은 그림도 남겨, 「실행 취소」하면 줄을 그대로 다시 넣음(차례는 `openedAt`이 정함)
  - 알림이 사라지거나, 다른 것을 또 빼거나, 앱을 끝내면 되돌릴 수 없게 되고 그때 권한과 작은 그림을 정리함. 알림이 떠 있을 때 문서를 열거나 화면을 돌리면 첫 화면에서 다시 알림
  - 한계: 알림이 떠 있는 동안 앱이 강제로 죽으면 뺀 문서의 권한과 작은 그림이 정리되지 않고 남음
- 작은 그림(카드 위): 문서를 닫을 때 첫 쪽(또는 읽던 쪽)을 폭 240px로 그려 앱 캐시 폴더에 PNG로 둠. 없으면 빈 종이 그림

### Document: 보기(S4~S12)

```
DocumentScreen
├ when(load)
│  ├ Opening → OpeningPane(S26): 이름·크기·쪽 수, 진행 막대, 취소
│  ├ NeedsPassword → PasswordDialog(S24)
│  ├ Failed → OpenFailedPane(S25): 「다시 찾기」「목록에서 빼기」, repairable이면 「고쳐서 열기」
│  └ Ready ↓
├ DocumentTopBar: 뒤로, 옆 칸, 제목(+저장 안 한 점, 「읽기 전용」 꼬리표), ModeSegmented, 찾기, 북마크, 실행 취소, 다시 실행, 저장, 더 보기
├ ReadOnlyBanner(S23) | 없음
├ Row(가로) / Box(세로)
│  ├ SidePanel(S7~S9): 탭 줄 + ThumbnailList | OutlineList | BookmarkList | AnnotationList
│  └ Box
│     ├ PageCanvas            ← 「쪽 판」 절
│     │  ├ 쪽 그림 층(타일)
│     │  ├ 찾은 곳 칠 층, 글 고르기 층(손잡이)
│     │  ├ 고른 주석 테두리 층(S16)
│     │  └ 판서 층(메모·펜 모드에서만)
│     ├ PageNumberChip(S5) → 누르면 GoToPageDialog
│     ├ SearchBar(S11)
│     ├ TextSelectionMenu(S10)
│     └ MoreMenu(S12)
├ 창: dialog 값에 따라 하나
└ SnackbarHost
```

- 위 막대 단추 상태

| 단추 | 켜짐 조건 | 누르면 |
| --- | --- | --- |
| 실행 취소·다시 실행 | `history.canUndo`·`canRedo` | 엔진 `undo()`·`redo()` |
| 저장 | 항상 보임. `dirty`면 채운 단추, 아니면 옅은 단추 | 「저장 길」 절 |
| 북마크 | 항상 | 지금 쪽 북마크를 넣거나 뺌(채운 아이콘이면 있음) |
| 찾기 | `Searchable` | 찾기 막대 열기 |

- 보기 모드 손가락·S펜 동작: 한 손가락 끌기 스크롤, 두 손가락 벌리기 확대, 두 번 누르기(2배 ↔ 폭 맞춤), 길게 누르기(글 위면 글 고르기, 주석 위면 주석 고르기), 링크 누르면 따라감. S펜도 손가락과 같음(S5 설명)
- 옆 칸: 탭을 바꾸면 그 목록만 읽음. 목차는 엔진 `outline()` 결과를 펼친 목록으로 두고 지금 쪽이 든 항목을 칠함(S8). 주석 탭은 `Annotator.annots(page)`를 한 쪽씩 읽은 쪽 순서 목록이고, 누르면 그 자리로 감
- 쪽 번호 칩: `12 / 248`. 누르면 숫자 자판 창(GoToPage)
- 찾기 막대(S11): 글을 칠 때마다 300ms 기다렸다가 찾기 시작. 「n / 전체 · m쪽까지 찾는 중」. 화살표로 앞뒤 이동, 닫으면 찾기 취소
- 글 고르기 메뉴(S10): 복사(권한 `copy` 없으면 흐림), 강조, 밑줄, 취소선, 메모, 공유(고른 글을 `ACTION_SEND` 글로). 강조·밑줄·취소선은 바로 주석을 만들고 메모는 고른 곳 끝에 붙임 메모를 만듦
- 「더 보기」(S12): 발표 모드, 인쇄…, 공유, 영역 캡처, 파일 크기 줄이기…, 암호와 권한…, 다른 이름으로 저장…, 문서 닫기, 설정, 도움말, 불편한 점 보내기, 쪽 보기 방식 3개, 읽기 테마 3개. 권한이 막은 항목은 흐리게 두고 누르면 까닭 스낵바(S27)

### Document: 메모·펜(S13~S17)

```
Markup 모드에서 더해지는 것
├ ToolOptionsStrip(S14, S15): 도구별 방식(형광펜 글자에 맞춰·자유롭게, 지우개 획 전체·지나간 부분, 투명도, 글자 크기)
├ PenToolbar(S13): 펜, 형광펜, 지우개, 글 고르기, 글 상자, 메모, 도형, 그림, 서명 | 색 5 | 굵기 4 | 실행 취소, 다시 실행
├ PickedToolbar(S16): 색, 굵기, 돌리기, 지우기 (+ 길게 누르면 잘라내기·복사·붙여넣기)
├ TextBoxEditor(S15): 쪽 위에 겹친 BasicTextField
└ SignatureDialog(S17)
```

- 도구 막대는 처음에 화면 아래 가운데에 뜸. 옮기기는 「한 페이지씩 보기와 도구 막대」. 세로에서는 82%로 줄임(시안 S14)
- 고른 도구를 한 번 더 누르면 `ToolOptionsStrip`에 투명도와 「색 목록 고치기」가 열림
- 글 상자와 도형은 색만, 글 고르기와 메모는 색·굵기 없이 보임. 시안 `penBar`는 글 상자의 색도 숨기지만 PC판처럼 색을 고르게 함
- 권한 `annotate`가 막혔으면 막대 전체를 45% 흐리게 하고 누르면 S27 스낵바
- 도구별 처음 값(원본 `markup.ts`의 `PENS`, `settings.ts`의 `SWATCHES`를 옮김)

| 도구 | 굵기 프리셋(pt) | 처음 굵기 | 투명도 프리셋(%) | 처음 투명도 | 색 목록 |
| --- | --- | --- | --- | --- | --- |
| 볼펜 | 1, 2, 4, 6 | 2 | 25, 50, 75, 100 | 100 | 검정 `#1d1d1f`, 파랑 `#0a84ff`, 빨강 `#ff6b6b`, 초록 `#34c759`, 노랑 `#ffd60a` |
| 연필 | 1, 1.5, 2.5, 4 | 1.5 | 25, 50, 75, 100 | 100 | 흑연 `#3e3f44`와 볼펜의 색 |
| 만년필 | 1.5, 2.5, 4, 6 | 2.5 | 25, 50, 75, 100 | 100 | 볼펜과 같음 |
| 사인펜 | 3, 5, 8, 12 | 5 | 100 고정 | 100 | 볼펜과 같음 |
| 크레용 | 5, 8, 12, 18 | 8 | 25, 50, 75, 100 | 100 | 볼펜과 같음(처음 빨강) |
| 형광펜 | 8, 12, 16, 20 | 12 | 20, 35, 50, 75 | 35 | 파랑 `#33ccff`, 빨강 `#ff5c8a`, 초록 `#66ee55`, 노랑 `#fff200` |
| 지우개 | 8, 12, 20, 32 | 12 | - | - | - |
| 지워지는 펜(발표) | 2, 3, 5, 8 | 3 | 25, 50, 75, 100 | 100 | 펜과 같음 |
| 도형 | 2 고정 | 2 | - | - | 펜과 같음 |
| 글 상자 | 글자 크기 8~72pt 15가지, 처음 12pt | - | - | - | 펜과 같음 |

- 색 목록은 도구마다 1~10개(원본 `MAX_COLORS`). 숫자 키 1~0이 목록 순서로 색을 고름

### Document: 저장 창(S18~S22)

- 저장하지 않은 변경 알림(S18): `history.dirty`일 때 뒤로 가기, 문서 닫기, 다른 문서 열기(새 인텐트 포함)를 가로챔. 「메모 n개와 펜 판서 m획」은 저널 단계 이름으로 셈(「실행 취소 모델」 절). 「저장하지 않고 닫기」는 파일에 아무것도 쓰지 않고 임시 보관본도 지움
- 다른 이름으로 저장(S19): 이름 칸, 「함께 저장」·「쪽에 굳혀 저장」, 「원래대로 유지」·「새 암호 걸기…」 → `CreateDocument("application/pdf")` 저장 창. 굳혀 저장하면 문서는 원래 파일을 계속 따름
- 저장함 스낵바(S20), 저장 중 창(S21), 되살리기 창(S22)은 「파일과 저장」 절의 흐름을 그대로 화면에 옮김

### Document: 오류와 진행(S23~S27)

- 상태와 화면이 하나씩 맞물림. 문구는 시안 그대로 `strings.xml`에 둠

| 상태 | 화면 |
| --- | --- |
| `file.writable == false` | S23 띠 「원래 자리에 저장할 수 없는 파일입니다. 저장하면 사본을 만들어 거기에 이어서 저장합니다.」 + 「왜 그런가요?」(까닭을 적은 창과 「설정 열기」) + 「다른 이름으로 저장」. 저장 단추는 사본을 만듦(「넘겨받은 파일과 사본」) |
| `NeedsPassword(wrong)` | S24 창. 틀리면 칸 아래 「암호가 맞지 않습니다. 다시 넣어 주세요.」 |
| `Failed(Lost)` | S25 「파일이 다른 곳으로 옮겨졌거나 지워졌습니다.」 |
| `Failed(Broken, repairable)` | S25 + 「고쳐서 열기」 |
| `Opening` | S26 |
| 권한이 막은 기능을 누름 | S27 스낵바 + 「소유자 암호로 풀기」 |

### Document: 쪽(S28~S29)

```
Organize 모드
├ OrganizeBanner: 「n쪽 고름」, 회전, 잘라내기, 삭제, 추출, 닫기
├ LazyVerticalGrid(PageCell): 작은 쪽 그림 + 번호, 고름 표시, 잘라낸 쪽 흐림, 회전 반영
│  ├ 누름: 그 쪽을 보기 모드로 엶. 고른 쪽이 있으면 고르기 켜고 끔
│  ├ 길게 누름: 고른 쪽이 없으면 그 쪽을 고름, 있으면 쪽 메뉴(회전, 잘라내기, 삭제)
│  ├ 길게 눌러 끌기: 순서 바꾸기(끌기 중 넣을 자리에 세로 선)
│  └ 쪽 사이 길게 누름(S29): 붙여넣기(잘라낸 쪽 있을 때만), 빈 쪽 넣기, 노트 쪽 추가…, 다른 PDF 넣기…
└ InsertPageFab: 빈 쪽, 노트 쪽, 다른 PDF
```

- 권한 `assemble`이 막혔으면 쪽 모드 위 띠에 까닭을 보이고, 쪽을 바꾸려 하면 스낵바로 다시 알림

### Document: 발표 모드(S30)

- `InkSession.presenting != null`이면 발표 모드. 같은 `PageCanvas`와 `InkSession`을 쓰고 위 막대·띠·옆 칸을 숨김. 끝내면 앞의 보기 방식과 확대로 돌아감
- 시스템 막대를 숨김: `WindowInsetsControllerCompat.hide(systemBars())`, `systemBarsBehavior = BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`. 끝내면 다시 보임
- 한 쪽씩 화면 가득. 고른 넘기는 방향과 상관없이 손가락을 좌우나 위아래로 밀어 넘김. S펜은 바로 판서(도구는 지워지는 펜이 처음 값)
- 화면 가장자리(24dp)에 손가락을 대거나 왼쪽 아래 도구 표시를 누르면 도구 막대가 3초 나옴. 발표를 시작할 때도 한 번 나옴. 시스템이 미는 손짓을 가로챌 수 있어 닿을 때 바로 봄. 왼쪽 아래 지금 도구와 색, 오른쪽 아래 쪽 번호
- 지워지는 펜: 획을 파일에 넣지 않고 판서 층에만 그림. 마지막 획 뒤 설정 시간(처음 3초)이 지나면 0.5초 동안 옅어지며 사라짐(원본 `FADE_OUT` 500ms)
- 빈 칠판 쪽(단축키 W, Insert는 어느 모드에서나 빈 쪽 추가): 원본처럼 지금 쪽 뒤에 빈 쪽을 넣는 쪽 정리 동작이므로(원본 `addBoard`) `assemble` 권한이 있어야 하고 저장 방식도 전체 저장으로 바뀜. 발표가 끝나도 빈 쪽은 남음(실행 취소로 뺌)
- 뒤로 가기와 발표 모드·보기 단축키(처음 키 F·F4·Esc)로 끝냄
- 메모·주석을 막은 문서에서도 지워지는 펜은 씀(문서를 바꾸지 않음). 펜·형광펜·지우개는 막음
- 녹화용 발표 모드: 녹화를 시작하면 저절로 들어감. 이미 발표 모드면 그대로 이어 씀
  - 쓰던 도구·굵기·색 그대로 시작하고 판서는 문서에 남음. 발표 모드에 없는 도구를 쥐고 있었으면 펜, 주석이 막힌 문서면 지워지는 펜
  - 도구 막대가 문서 바깥에 늘 보임. 쪽 번호와 왼쪽 아래 도구 표시는 두지 않음
  - 뒤로 가기와 발표 모드 끝 단축키는 듣지 않음. 녹화를 끝내면 시작 전의 보기로 돌아감
- 발표하는 동안 화면이 꺼지지 않음. 누르기는 링크만 따라가고, 글 상자·메모·길게 누르기 판은 쓰지 않음

### Settings(S31~S32)

- 묶음: 화면 모양, 여는 방식, 펜과 S펜, 색 목록, 저장과 임시 보관, 키보드 단축키, 북마크와 보관 자료, 정보와 라이선스
- 가로(폭이 높이보다 큼)는 `Row`로 목록과 항목을 나란히, 세로는 하나씩 차례로 보여 줌. 라이브러리를 더하지 않으려고 `ListDetailPaneScaffold`는 쓰지 않음
- 첫 화면이나 문서 화면 위에 열리고, 돌아가면 그 화면이 그대로임
- 항목과 저장 키는 「설정」 절

## 쪽 판

### 좌표

- 쪽 좌표: PDF 포인트(1/72인치), 쪽 왼쪽 위가 원점, 아래로 y 증가. MuPDF `Page.getBounds()`가 주는 좌표계와 같음(MuPDF는 쪽 회전과 `/CropBox`를 반영한 왼쪽 위 원점 좌표를 줌, 확인함)
- 화면 좌표: 쪽 판 왼쪽 위가 원점인 px
- 판 상태: `zoom`(폭 맞춤일 때 1.0), `scroll`(문서 전체 세로 위치 px), `panX`. 쪽 i의 화면 사각형은 「쪽 높이 누적 합 × 배율」로 셈. 쪽 크기는 열 때 한 번 다 읽음(`pageSize(i)` 캐시)
- 변환 함수는 `:core:model`의 `PageGeometry`(순수 Kotlin) 하나에만 둠. 판서, 고르기, 찾기 칠, 글 상자 위치가 모두 이것을 씀(원본 `geometry.ts`)

### 그리는 판

- `LazyColumn`을 쓰지 않음. 쪽 크기가 제각각이고 두 손가락 확대가 쪽 경계를 넘어 이어져야 해서 직접 만든 `PageCanvas`(하나의 `Layout` + `Canvas`)로 그림
- 제스처: `Modifier.pointerInput`에서 `detectTransformGestures`로 확대·이동, `detectTapGestures`로 누르기·두 번 누르기·길게 누르기. 손을 떼면 `Animatable`로 관성 스크롤(`splineBasedDecay`)
- 쪽 보기 방식
  - 연속: 세로로 이어 붙임, 쪽 사이 12dp
  - 가로(한 페이지씩), 세로(한 페이지씩): 지금 쪽 하나를 화면에 맞춤. 쪽 끝에서 정한 방향으로 48dp 넘게 더 밀면 넘김
  - 두 쪽: 두 쪽을 나란히 한 줄로, 줄 단위 세로 스크롤(시안 S12)
- 문서 위아래 여백: 쪽 사이와 같은 12dp. 폭 맞춤과 쪽 맞춤에서 쪽 아래에 위 여백만큼 남김
- 확대 범위: 폭 맞춤의 0.25배~8배. 세로로 긴 쪽도 가로 화면에서 쪽 맞춤이 되게 0.5배에서 내림. 두 번 누르기는 그 자리 2배, 2배 이상에서 두 번 누르면 폭 맞춤. 한 페이지씩 볼 때는 쪽 맞춤과 그 2배를 오감

### 타일과 확대 단계

- 쪽마다 두 층을 그림
  - 바탕 그림: 쪽 전체를 「폭 맞춤 배율」로 한 장. 화면에 보이는 쪽과, 캐시 상한 안에 들 때만 뒤와 앞 한 줄씩(두 쪽 보기는 두 쪽). 확대 중에는 이것을 늘려 먼저 보여 줌
    - 한 장이 64MB를 넘는 아주 긴 쪽은 그 크기가 되게 배율을 낮춰 그림. 안드로이드는 100MB가 넘는 그림을 화면에 그리지 못함
  - 타일: 확대가 폭 맞춤의 1.25배를 넘으면 512×512px 타일로 나눠 보이는 것만 그림
- 확대 단계: 타일 배율을 √2 단계로 끊음(1, 1.41, 2, 2.83, 4, 5.66, 8). 손가락을 떼면 가장 가까운 윗단계로 타일을 다시 그리고, 그 사이에는 지금 있는 타일을 늘리거나 줄여 보여 줌
- 그리기 우선순위: 보이는 타일 > 보이는 쪽 바탕 > 뒤 쪽 바탕 > 앞 쪽 바탕 > 작은 쪽 > 찾기용 글 읽기. 화면에서 벗어난 요청은 취소함
- 쪽 하나에 `DisplayList` 두 개를 만들어 둠: 쪽 내용(쪽 정리 전에는 안 바뀜)과 주석·양식(주석이 바뀌면 그 쪽 것만 다시 만듦). 타일은 두 목록을 차례로 돌려 그림(추정: 쪽 내용 분석을 한 번만 하므로 빨라짐. 효과는 기기 시험으로 확인)

### 캐시와 메모리 상한

- 비트맵 캐시는 바이트 수로 셈(`Bitmap.allocationByteCount`). 오래 안 쓴 것부터 버림(LRU)
- 지금 필요한 그림(보이는 쪽과 타일, 상한 안에 든 앞뒤 쪽)은 상한을 넘어도 버리지 않음(`RenderCache.protect`). 필요한 것끼리 밀어내면 끝없이 다시 그리게 됨. 필요한 것을 다 그리면 멈춤
- 예: 화면 폭 2560px에서 A4 한 쪽 바탕 그림은 2560×3623×4바이트로 약 35MB임. 상한이 96MB이면 두 쪽(71MB)까지, 128MB이면 세 쪽(106MB)까지 담음
- 상한 처음 값: `ActivityManager.memoryClass`(MB)의 1/2, 아래로 96MB·위로 384MB에서 자름. 작은 쪽 캐시는 따로 32MB. 기기 시험에서 바꿈
- 512×512 타일 하나가 1MB(ARGB_8888)이므로 처음 값 기준 타일 약 100~380장
- 버린 비트맵은 같은 크기 요청에 다시 씀(비트맵 풀, 최대 16장)
- `ComponentCallbacks2.onTrimMemory`가 오면: `TRIM_MEMORY_UI_HIDDEN`에 타일 전부, `TRIM_MEMORY_RUNNING_LOW` 이상에 바탕 그림 중 안 보이는 것을 버림. `DisplayList` 캐시도 지금 쪽 앞뒤 2쪽만 남김
- `DisplayList` 캐시: 최대 12쪽(개수 기준. MuPDF 메모리는 자바 힙 밖이라 바이트로 재기 어려움)

## PDF 엔진 계층

### 인터페이스

- `:engine:api`에 둔 능력 인터페이스의 주요 함수. 모두 `suspend`이고 엔진 스레드에서 돎

```kotlin
interface PageRenderer {
    // 취소는 코루틴 취소로 함. 그렸으면 null, 못 그렸으면 AppError.Engine
    suspend fun render(page: Int, scale: Float, clip: IntRect, target: Bitmap, annots: Boolean): AppError?
}
interface Searchable {
    fun search(query: String, options: FindOptions): Flow<SearchProgress>   // 쪽마다 찾은 곳과 「m쪽까지」
}
interface TextSelectable {
    suspend fun select(page: Int, from: PointF, to: PointF, mode: SelectMode): Selection   // quads와 글
    suspend fun hasText(page: Int): Boolean
}
interface Linkable { suspend fun links(page: Int): List<PageLink> }
interface Annotatable {
    suspend fun overlay(page: Int): Overlay                // 쪽의 주석·양식 칸(고르기·지우개 판정용)
    suspend fun listAnnotations(): List<List<ListedAnnot>> // 주석 탭
    suspend fun change(change: Change): Edited
}
interface Journaled {
    val history: StateFlow<History>
    suspend fun undo(): Edited
    suspend fun redo(): Edited
    suspend fun replay(log: Sequence<Command>): ReplayResult   // 임시 보관 되살리기(명령 기록)
}
interface PageEditable {
    suspend fun assemble(edit: PageEdit): Edited          // 회전, 삭제, 옮기기, 빈 쪽
    suspend fun insert(at: Int, other: OpenSource, password: String?): Edited
    suspend fun extract(pages: List<Int>, to: OutputTarget)
}
interface Savable {
    suspend fun save(target: SaveTarget, how: SaveHow, progress: (SaveProgress) -> Unit): SaveOutcome
}
interface Securable {
    val access: StateFlow<Access>
    suspend fun unlock(ownerPassword: String): Access
    suspend fun setPasswords(security: Security)          // 다음 저장에 걸 암호
}
interface Printable { suspend fun writePrintCopy(pages: IntRange?, withAnnots: Boolean, lowRes: Boolean, to: ParcelFileDescriptor) }
interface Compressible { suspend fun writeSmaller(to: OutputTarget, progress: (Long) -> Unit): CompressOutcome }
```

- `Change`는 원본 `protocol.ts`의 `Change`를 그대로 옮긴 봉인 클래스: `Mark`, `Note`, `Text`, `Shape`, `Ink`, `Erase`, `Image`, `Turn`, `Field`, `Toggle`, `Move`, `Color`, `Width`, `Contents`, `Delete`. 좌표는 모두 쪽 좌표
- 원본 함수와 Kotlin 자리 대응

| 원본 `engine.ts` | `:engine:pdf` |
| --- | --- |
| `open`, `password`, `unlocked`, `unlock`, `access` | `PdfOpener`, `PdfAccess` |
| `render`, `text`, `lines`, `find`, `select`, `links`, `outline` | `PdfRenderer`, `PdfText`, `PdfOutline` |
| `assemble`, `move`, `unlink`, `insert`, `extract`, `dropDeadDests` | `PdfPages` |
| `journaled`, `undo`, `history`, `unsaved`, `dropSaves` | `PdfJournal` |
| `change`, `apply`, `redraw`, `draw`, `shade`, `addKoreanWidths` | `PdfAnnots` |
| `restyle`, `fitText`, `laidOut`, `lineWidths`, `drawText` | `PdfTextBox` |
| `save`, `saveCopy`, `saveAs`, `compress`, `commit`, `secure`, `encryption` | `PdfSaver`, `PdfSecurity` |
| `shared/ink.ts`(`smooth`, `erase`) | `:core:model`의 `InkMath` |

### 스레드 모델

- 확인함(MuPDF 1.28.7 `docs/reference/c/overview.md` 203~212행): 한 문서를 두 스레드가 동시에 부르면 안 됨. 표시 목록(`DisplayList`)은 여러 스레드에서 동시에 돌려도 됨. 그리기 장치(`Device`)는 스레드마다 따로 써야 함
- 확인함(`platform/java/jni/context.c` 194~216행): 자바 묶음은 스레드마다 MuPDF 문맥을 복제해 스레드 저장소에 둠. 그래서 자바 쪽에서 문맥을 신경 쓰지 않아도 됨
- 설계
  - 엔진 스레드 하나(`mupdf-engine`, `Executors.newSingleThreadExecutor().asCoroutineDispatcher()`): `Document`·`PDFDocument`·`Page`·`PDFAnnotation`·`StructuredText`를 부르는 일은 모두 여기서만 함. 쪽 열기, `toDisplayList`, 주석 변경, 찾기, 저장, 저널
  - 그리기 스레드 둘(`mupdf-render-1`, `-2`): 엔진 스레드가 만든 `DisplayList`를 `AndroidDrawDevice`로 비트맵에 그림. 장치는 일마다 새로 만들고 닫음
  - 화면(메인) 스레드는 MuPDF 객체를 만지지 않음. 비트맵과 `:core:model` 값만 받음
- 엔진 스레드 일에는 순서가 있음: 사용자 동작(주석 변경, 실행 취소, 저장) > 보이는 쪽의 `DisplayList` 만들기 > 작은 쪽 > 찾기. 엔진 스레드 앞에 우선순위 큐를 두고 찾기는 한 쪽씩 끊어 넣어 사용자 동작이 오래 기다리지 않게 함
- 취소
  - 그리기: 일마다 `Cookie`를 만들어 `DisplayList.run(device, matrix, scissor, cookie)`에 넘김. 코루틴이 취소되면 `invokeOnCancellation`에서 `cookie.abort()`(확인함: `Cookie.abort()` 있음)
  - 찾기: 쪽 사이마다 `ensureActive()`로 끊음
  - 열기: `openDocument`에는 `Cookie`가 없음. 취소하면 파일 스트림 감싸개에 취소 표시를 하고 다음 `read`에서 `IOException`을 던져 MuPDF가 실패로 돌아오게 함(추정: MuPDF가 읽기 예외를 열기 실패로 바꿈. 확인 필요)
- 수명
  - MuPDF 자바 객체는 자바 힙 밖 메모리를 잡으므로 다 쓰면 바로 `destroy()`를 부름. `use {}`처럼 쓰는 작은 도우미(`fitzUse`)를 둠(원본 `withPage`와 같은 뜻)
  - `DisplayList`는 그리기 스레드가 쓰는 중일 수 있으므로 참조 수를 셈. 주석이 바뀌어 새 목록을 만들면 옛 목록은 진행 중인 그리기가 끝난 뒤 닫음
  - 쪽(`Page`)은 엔진 스레드에서 최근 8쪽만 열어 둠

### 큰 파일 빨리 열기

- 열기 차례(S26)
  1. `DocumentFiles.open(uri)`: `openFileDescriptor(uri, "rw")`를 먼저 해 보고 예외가 나면 `"r"`로 엶. 제공자는 어떤 실행 예외든 던질 수 있음. `rw`가 되면 쓸 수 있는 파일
  2. 파일 설명자를 `FdSeekableStream`(MuPDF `SeekableInputOutputStream` 구현)으로 감쌈. `FileChannel.position()`·`read(ByteBuffer)`로 필요한 곳만 읽음. 읽은 바이트 수를 세어 진행 값으로 씀
  3. `Document.openDocument(stream, "application/pdf")`(확인함: 스트림으로 여는 함수 있음). MuPDF는 파일 끝의 xref부터 읽고 객체는 필요할 때 읽음(추정: xref 스트림·표 모양에 따라 다름)
  4. `needsPassword()`면 S24. 아니면 `authenticatePassword("")`
  5. 모든 객체를 한 번씩 읽음(`repairNow`). MuPDF는 xref에 적힌 자리에 없는 객체를 만나면 그때 문서를 다시 만들면서 앞선 변경을 말없이 버리므로, 고치기 전에 끝내 둠
  6. `countPages()`와 첫 쪽 크기만 읽고 `Ready`로 넘어감. 나머지 쪽 크기는 처음에 첫 쪽과 같다고 놓고 엔진 스레드가 뒤에서 50쪽씩 읽어 고침. 고칠 때 지금 보는 쪽의 화면 자리가 움직이지 않게 맞춤
  7. 보이는 쪽부터 그림. 작은 쪽과 목차는 그 뒤에 읽음
- 진행 표시: 읽은 바이트 / 파일 크기. 첫 쪽을 그리면 S26을 걷어 냄. 50MB 미만 파일은 S26을 띄우지 않고 위 진행 줄만 씀(「진행 표시」 절)
- 깨진 파일: MuPDF는 xref가 깨졌으면 파일 전체를 훑어 고쳐 엶(이때 `wasRepaired()`가 참, 확인함). 이 경우 열기 전에 S25 「고쳐서 열기」로 사용자에게 묻고, 연 뒤에는 증분 저장을 할 수 없으므로(확인함: `pdf_can_be_saved_incrementally`가 `repair_attempted`면 거짓) 저장은 늘 전체 저장
- 다시 열기 가속: MuPDF에는 xref 위치를 적어 두는 가속 파일(`openDocument`의 accelerator 오버로드)이 있음(확인함: 오버로드 있음). 1차에는 쓰지 않고, 큰 파일 시험에서 두 번째 열기가 느리면 그때 넣음
- 모든 객체 읽기에 드는 시간과 메모리(에뮬레이터 시험판, 2026-12-26에 잼): 800쪽 글 PDF(객체 2만 7천 개) 0.3~0.4초와 9MB, 태그가 붙은 800쪽 PDF(객체 14만 9천 개) 0.9~1.9초와 107MB. 문서를 닫으면 돌려줌
- 확인 필요: 500MB·1GB급 파일의 첫 쪽까지 시간과 메모리. 기기 시험 승인 뒤에 잼

### 목차, 작은 쪽, 찾기, 글 고르기

- 목차: 열고 첫 쪽을 그린 뒤 `loadOutline()`을 한 번 읽어 펼친 목록으로 바꿔 둠. 항목의 쪽 번호는 `Document.resolveLink`로 셈. 링크 대상이 없는 항목은 흐리게 둠
- 작은 쪽: 폭 120dp(밀도 반영 px)로 그림. 옆 칸과 쪽 정리에서 같은 캐시를 씀. 화면에 보이는 칸만 요청하고 스크롤로 벗어나면 취소
- 찾기: 쪽마다 `Page.search(needle, style)`로 찾은 곳 quads를 얻음. `StructuredText.search`는 MuPDF 1.28.5에서 앱을 끄므로 쓰지 않음(에뮬레이터에서 확인, 1.28.7 소스에서 고쳐짐). 자모로 풀린 한글(맥에서 만든 PDF에 흔함)은 풀어 쓴 꼴로만 찾아지므로 NFC와 NFD 두 꼴로 찾아 합침. 이때 「하」가 자모로 풀린 「한」의 앞부분에도 맞음. 강의의 AI 판서가 쓰는 `textPlaces`는 글자를 모은 뒤 견주어 그렇지 않음. 쪽 글은 담아 두지 않고 쪽마다 새로 읽음. 지금 쪽부터 끝까지, 이어서 처음부터 지금 쪽 앞까지 찾음. 쪽마다 `SearchSession.scanning`을 고쳐 「m쪽까지 찾는 중」을 보임. 검색어가 바뀌면 이전 찾기를 취소
- 글 고르기: 길게 누른 점과 끄는 점을 쪽 좌표로 바꿔 `StructuredText.highlight(a, b)`로 quads, `copy(a, b)`로 글을 얻음. `StructuredText`는 최근 4쪽만 둠(원본 `KEEP_TEXTS`)
- 글이 없는 쪽(스캔 문서): `hasText`가 거짓이면 길게 눌러도 글 고르기를 하지 않고 주석 고르기만 함. 글자 인식(OCR)은 넣지 않음

## 판서와 주석

### 판서 길

- 판서 층은 Ink의 `InProgressStrokesView`(View)를 `AndroidView`로 쪽 판 위에 겹쳐 씀. 입력을 앱이 직접 골라 넘겨야(S펜만, 옆 단추, 취소 표시) 해서 MotionEvent를 그대로 받는 View 쪽을 고름
  - 확인함: Ink 1.0.0 안정판에 `ink-authoring-compose`도 있음. 이 Compose 부품이 입력 거르기를 앱에 맡기는지는 확인 필요. 맡긴다면 Compose 부품으로 바꿀 수 있음
  - 확인함: Ink는 저지연 앞 버퍼 그리기(`graphics-core`)를 씀. 손을 대지 않아도 펜 지연이 줄어듦
  - 크기 바꾸기: 판서 층의 크기가 바뀌면 Ink 1.0.0이 그리던 버퍼를 바로 닫음. 화면 녹화를 멈출 때처럼 화면이 한꺼번에 다시 짜이는 동안 닫으면 안드로이드의 그리기 스레드가 죽어 앱이 꺼짐(에뮬레이터, 안드로이드 17에서 md 녹화 4번 중 4번). 그래서 `InkLayer`가 층의 크기가 0.5초 동안 그대로일 때만 저지연 화면을 맞춤(고친 뒤 9번 모두 정상). Ink를 올릴 때 다시 확인할 것
- 획 하나의 길

```
MotionEvent(S펜) → InkInputRouter(거르기) → InProgressStrokesView.startStroke/addToStroke/finishStroke
→ onStrokesFinished(Stroke) → 화면 px 점 → PageGeometry로 쪽 좌표(pt) → InkMath.smooth(점, gap)
→ Change.Ink(page, strokes, color, width, opacity) → 엔진 스레드: Ink 주석 만들고 외형 그림, 그 쪽 DisplayList 새로 만듦
→ 그 쪽 타일 다시 그림 → 타일이 다 그려지면 InProgressStrokesView.removeFinishedStrokes(그 획)
```

- 젖은 획(아직 엔진에 안 들어간 획)은 타일이 새로 그려질 때까지 판서 층에 남겨 둠. 그래야 획이 잠깐 사라졌다 나타나는 깜빡임이 없음
- 붓: 볼펜, 사인펜, 형광펜은 Ink 기본 붓 묶음(`StockBrushes`)의 마커 계열이고 압력에 따른 굵기 변화 없음. 연필, 만년필, 크레용은 「펜 종류」. 화면 굵기 = 도구 굵기(pt) × 지금 배율
- 획이 쪽 경계를 넘으면 획을 시작한 쪽에 넣고 쪽 밖 점은 쪽 사각형에 붙임(원본과 같음, 추정)
- 긋는 도중 자판으로 도구나 색을 바꾸거나 발표를 끝내도, 획은 시작할 때의 도구 값(`LiveStroke`의 `tools`, `style`, `fades`)으로 마침. 발표가 끝난 뒤에 뗀 지워지는 획은 버림
- 긋는 동안에는 쪽 판을 다시 놓지 않음(`PageCanvasState.holdsLayout`). 글 칸을 연 채 그으면 자판이 닫혀 화면이 커지는데, 그때 쪽이 움직이면 선이 펜 끝에서 어긋남. 획을 마치면 맞춤
- 같은 쪽에 이어 그리는 획: 원본처럼 같은 도구·색·굵기로 잇따라 그린 획은 마지막 Ink 주석에 선을 더함(`Change.Ink(ref = 마지막 주석)`). 도구·색·굵기를 바꾸거나 쪽이 바뀌면 새 주석을 만듦. 실행 취소는 획 하나씩(저널 단계 하나)
- 점 다듬기는 원본 `shared/ink.ts`의 `smooth`(가까운 점 버리기, 모서리 두 번 깎기, 다시 줄이기)를 그대로 옮김. gap은 화면 1.5px에 해당하는 쪽 좌표 거리
- 외형: MuPDF가 `update()`로 그린 외형에 빈 `/Resources`를 넣는 원본 고침(`draw`)을 그대로 함(DESIGN 「파일 안 주석」)

### 펜 종류

- 종류: 볼펜, 연필, 만년필, 사인펜, 크레용. 표는 `:core:model`의 `PenKind` 하나. 종류를 더하려면 여기에 한 줄, 이름 문구와 `PenKinds.kt`의 `label`에 한 줄을 더함
- 그리는 방식(`PenLook`)

| 방식 | 종류 | 모양 |
| --- | --- | --- |
| `Line` | 볼펜, 사인펜 | 굵기가 일정한 선. 사인펜은 굵고 늘 불투명 |
| `Nib` | 만년필 | 45° 기운 납작한 촉의 윤곽(`NibOutline.kt`). 방향과 필압에 따라 굵기가 변함 |
| `Grain` | 연필, 크레용 | 쪽에 고정된 종이 결에 묻는 심(`GrainRaster.kt`) |

- 결
  - 쪽 왼쪽 위에서 세는 1pt에 4칸(288dpi)의 격자. 칸마다 종이의 높이(`GrainPaper`)가 있어 겹쳐 그으면 같은 결이 메워짐
  - 높이는 앱이 셈으로 만듦. 주기가 367칸과 512칸인 무늬를 더해 함께 되풀이되는 거리는 약 47,000pt
  - 필압이 깊이를 정하고, 깊이가 닿는 높은 곳부터 묻음. 가장자리로 갈수록 얕아 흑연처럼 흩어짐. 눕히면 넓고 옅어짐
  - 닿지 않은 골에도 깊이의 제곱에 비례해 조금 묻음. 보통 힘의 가는 글씨는 이어지고, 약하게 그은 선만 군데군데 끊김
  - 묻은 양 D는 더하기만 하고 진하기는 `1 - exp(-D)`. 그래서 획을 조각 그림으로 나눠도 이음매가 없음
  - 투명도는 그림에 곱하지 않고 묻는 양을 줄임
- 다듬는 값: `PenKind.kt`의 `PENCIL`과 `CRAYON`에 모임. 결 알갱이 `paper`, 거칠기 `softness`, 골에 묻는 정도 `seep`, 획의 모양이 남는 정도 `body`, 필압 `lightest`·`heaviest`·`curve`·`swell`, 겹침 `flow`, 기울기 `lean`·`leanWidth`·`leanFade`
  - 이미 저장한 획은 그림으로 남아 바뀌지 않음. 옮기거나 굵기를 바꿀 때만 새 값으로 다시 그림
- 긋는 길
  - Ink 1.0.0의 공개 붓으로는 결을 낼 수 없음. 저지연 화면은 그대로 쓰고 그리는 일만 앱이 맡음(`InProgressShapesView`, `PenShapes.kt`). 시험 표시가 붙은 API라 Ink를 올릴 때 확인할 것
  - `InkTrace`가 점을 이어 붙이기만 하고 낸 점은 바꾸지 않음. 긋는 동안의 그림(`PenDrawing`)을 손을 뗀 뒤에도 쓰고, 엔진이 같은 점을 같은 `GrainRaster`에 넣으므로 세 모양이 같은 셈에서 나옴
  - 필압과 기울기는 S펜에서만 읽음. 손가락은 필압 50%, 기울기 0°
- 고르기: 「펜」 단추를 한 번 더 누르면 나오는 띠, 길게 누른 자리의 판, 발표 모드에서 펜을 한 번 더 누르면 뜨는 목록. 견본은 문서에 긋는 것과 같은 셈으로 그림. 종류마다 색, 굵기, 투명도를 따로 기억함
- md, ipynb, html에서는 볼펜만 씀. `ink.js`가 굵기가 일정한 SVG 선으로 그려 결과 필압을 낼 수 없음

### 펜 종류의 저장 꼴

- `Ink` 주석 하나. `/InkList`, `/C`, `/BS`, `/CA`는 볼펜과 같아 다른 앱도 판서로 다룸. 외형(`/AP /N`)에 앱이 그린 모양을 넣어 인쇄와 다른 앱에서도 같은 모양임
- 앱 전용 키: `/HPVPen << /Kind /pencil /Strokes [ << /D (점마다 필압 %와 기울기 °) /P [그림 …] >> … ] >>`. 키가 없는 판서는 볼펜으로 봄
- 그림 사전에는 놓을 자리 `/HPVAt [왼쪽 위]`(보이는 쪽의 왼쪽 위에서 센 칸)와 그린 때의 쪽 변환 `/HPVPage [a b c d e f]`(쪽 좌표를 PDF 좌표로 바꾸는 행렬)가 있음. PC판도 같은 키를 씀
- 결은 획마다 자른 흑백 마스크(`/SMask`, 8비트, 32단계, Flate)를 한 칸짜리 색 그림에 씌운 것
  - 벡터로 적으면 알갱이마다 도형이 필요해 파일이 훨씬 커지고, 타일 무늬(Pattern)로는 필압에 따라 메워지는 결을 낼 수 없음
  - 한계: 288dpi라 아주 크게 확대하면 알갱이가 부드럽게 번짐
  - 잰 크기(에뮬레이터, 2026-12-23): 연필 26획(긴 선과 칠하기 포함)의 그림 156KB, 크레용 14획의 그림 76KB. 연필 글씨 한 획의 그림은 약 0.15~0.5KB. 다섯 종류 70획의 파일 전체는 394KB
  - 연필 글씨 100획의 그림이 28KB(에뮬레이터, 2026-12-24)
- 고칠 때: 이어 긋기와 지우기는 바뀌지 않은 획의 그림을 그대로 씀. 색은 한 칸짜리 그림만 바꿈. 옮기기, 크기, 돌리기, 굵기는 다시 그림
- 쪽을 돌리거나 보이는 범위(`/CropBox`)를 바꾼 뒤에 고칠 때: 그림의 `/HPVPage`가 없거나 지금 쪽의 변환과 0.05 넘게 다르면 그 획의 그림을 버리고 `/InkList`와 `/D`로 다시 그림. 키가 없는 옛 파일도 처음 고칠 때 한 번 다시 그림
- 다른 앱이 외형을 새로 그렸으면(첫 줄 `%HPVPen` 없음) 그림을 버리고 다시 그림. 다른 앱이 색이나 자리를 바꾼 직후에는 보통 선으로 보일 수 있음
- 만년필은 윤곽을 채운 벡터, 사인펜은 MuPDF의 보통 선에 종류만 적음
- 그림은 아주 조금 기울여 놓음. MuPDF는 똑바로 놓인 그림을 화면 칸에 맞춰 늘려 결이 어긋남
- 주석 하나에 100획까지만 잇고 넘으면 새 주석을 만듦

### S펜과 손가락 나누기

- `InkInputRouter`가 판서 층의 `onTouchEvent`를 받아 포인터마다 갈 곳을 정함

| 입력 | 「메모·펜」, 처음 설정 | 「손가락으로도 그리기」 켬 | 「보기」 |
| --- | --- | --- | --- |
| `TOOL_TYPE_STYLUS` | 지금 도구로 그림 | 같음 | 스크롤·확대(손가락과 같음) |
| `TOOL_TYPE_ERASER`(펜 뒤집기) | 지우개 | 같음 | 스크롤 |
| S펜 + `BUTTON_STYLUS_PRIMARY` 누름 | 누르고 있는 동안 지우개(설정이 켜졌을 때) | 같음 | 스크롤 |
| 손가락 하나 | 스크롤 | 그림 | 스크롤 |
| 손가락 둘 이상 | 스크롤·확대 | 그리던 손가락 획을 취소하고 스크롤·확대 | 스크롤·확대 |

- 그리지 않는 포인터는 쪽 판의 제스처 처리로 넘김(`dispatchTouchEvent`를 쪽 판 View로 돌려보냄). 쪽 판이 Compose이므로 판서 층 View가 `onTouchEvent`에서 `false`를 돌려 아래로 흘려보냄
  - 판서 층(`AndroidView`)은 쪽 판과 같은 `Box`의 바로 아래 자식이어야 함. 입력 처리가 없는 `Box`로 한 번 더 감싸면 Compose가 아래 형제를 찾지 않아 손가락 스크롤·누르기·길게 누르기가 모두 막힘(확인함: ui 1.13.1 `NodeCoordinator.shouldSharePointerInputWithSiblings`)
- 손바닥 무시(확인함: Android 공식 고급 스타일러스 안내)
  - `ACTION_POINTER_UP`·`ACTION_CANCEL`에 `FLAG_CANCELED`(API 33부터)가 붙어 오면 그 포인터의 마지막 `ACTION_DOWN` 뒤 획을 `cancelStroke`로 지움
  - API 29~32 기기에는 이 표시가 없음. 그때는 S펜만 그리는 처음 설정이 손바닥을 막아 줌. 「손가락으로도 그리기」를 켠 경우에만 손바닥 획이 남을 수 있음(알려진 한계)
- S펜 옆 단추: AOSP 입력 처리는 커널 `BTN_STYLUS`를 `MotionEvent.getButtonState()`의 `BUTTON_STYLUS_PRIMARY`로 바꿈(확인함). 갤럭시 탭에서 그대로 오는지는 확인 필요(일부 기종에서 오지 않는다는 글이 있음). 안 오면 이 기능은 꺼 둠
- 획 도중 단추를 누르거나 떼면: 지금 획을 끝내고 다음 획부터 도구를 바꿈
- 입력 지연: `ACTION_DOWN`에서 `requestUnbufferedDispatch(event)`를 부름(공식 안내 예시). `getHistoricalX/Y`로 묶여 온 중간 점을 모두 씀. Ink가 이 둘을 안에서 하는지 확인하고 겹치면 뺌
- 호버 포인터(DESIGN 「도구 모양 포인터」): `onResolvePointerIcon`을 덮어 S펜이면 도구별 `PointerIcon`(그림 아이콘)을 돌려줌. API 34부터 `TYPE_HANDWRITING`이 있음. 호버 이벤트는 `onGenericMotionEvent`로 옴(확인함)
- 시스템 제스처와 겹침: 발표 모드에서는 `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`로 가장자리 밀기가 바로 홈으로 가지 않게 함(공식 안내 권장, 확인함)

### 형광펜과 지우개

- 형광펜 「글자에 맞춰」: S펜으로 그은 선 아래 글 줄을 `StructuredText.highlight`로 찾아 `Highlight` 주석을 만듦(원본 `markup.ts`의 글자 맞춤과 같음). 글이 없는 쪽에서는 「자유롭게」처럼 `Ink`로 그림
- 형광펜 「자유롭게」: 투명도를 붙인 `Ink` 주석
- 지우개 「획 전체」·「지나간 부분」: 지우개 획을 마치면 `Change.Erase(page, path, radius, part)`. 엔진은 원본 `erase()`를 옮긴 `InkMath.erase`로 남은 선을 셈. 선이 다 지워진 주석은 지움. 한 획이 실행 취소 한 단계
- 지우개는 펜·형광펜 획(`Ink`)만 지움. 다른 주석은 고르기로 지움(원본과 같음)
- 지우는 동안에는 지우개 동그라미만 보여 주고, 획을 마치면 지운 결과가 그려짐

### 글 상자와 나눔고딕

- 쓰는 동안(S15): 누른 자리에 `BasicTextField`를 겹쳐 띄우고 화면 자판을 올림. 글꼴은 앱에 넣은 나눔고딕, 글자 크기는 「pt × 지금 배율」 px. 화면 자판이 쪽을 가리면 글 상자가 보이게 쪽 판을 올림(`imePadding` + `BringIntoViewRequester`)
- 마치면(「완료」, 바깥 누름, 뒤로, Esc, 앱이 뒤로 감): 새 글 상자는 `AnnotCommand.Write`, 있던 글 상자는 `AnnotCommand.Contents`. 비우면 지움
- 새 글 상자의 폭은 쪽 오른쪽 끝까지이고 넘으면 줄을 바꿈. PDF의 글자가 더 넓어 그래도 넘치면 엔진이 왼쪽으로 옮김
- 쓴 뒤에 쪽을 돌려 누운 글 상자: 글 방향(주석의 `/Rotate`)과 쪽 방향의 차이만큼 폭과 높이를 바꾸어 글에 맞추고, 글이 시작하는 모서리를 그대로 둠(`fitTurned`). 고치는 칸은 바로 선 채로 뜸
- 엔진 쪽(원본 `restyle`·`fitText`·`drawText`를 옮김)
  - `FreeText` 주석을 만들고 `/DA`에 글꼴(`Helv`)·크기·색을 씀. 한글은 MuPDF가 한국어 글꼴(`Batang`)로 적음
  - 글꼴 파일은 PDF에 넣지 않고 이름만 적음(주인 결정 2026-12-22, PC판과 같은 방식). 다른 PDF 앱은 한글 글 상자를 그 앱이 가진 한국어 글꼴로 그리므로 글자 모양이 나눔고딕과 다를 수 있음
  - 앱 화면에서는 `Font.installFontLoader`로 넘긴 나눔고딕으로 그림(`KoreanFont`). 고리를 바꾸면 MuPDF의 안드로이드 기본 고리가 사라지므로 다른 문자는 같은 순서로 기기 Noto 글꼴을 찾아 줌
  - MuPDF가 적지 않는 숫자·빈칸·기호의 너비를 외형의 글꼴에 적음(원본 `addKoreanWidths`). 적지 않으면 한글 사이 숫자가 한 글자 폭으로 벌어짐
  - 상자 크기는 원본 `fitText`·`lineWidths`로 셈(`TextBoxFit.kt`)
- 확인 필요: 저장한 한글 글 상자가 다른 PDF 앱(맥 미리보기, 아크로뱃)에서 읽히는지
- 이미 있는 글 상자를 고칠 때: 다른 글꼴로 만든 글 상자는 옮기기만 하면 외형을 그대로 두고(원본 `sameSize`), 글을 고치면 나눔고딕으로 다시 그림

### 다른 메모 도구

- 붙임 메모: 누른 자리 가운데에 16pt `Text` 주석. 쓰는 칸은 아래에서 올라오는 창(`ModalBottomSheet`). 메모를 누르면 어느 모드에서나 열리고 「메모·펜」에서만 고침. 빈 메모는 만들지 않음
- 강조·밑줄·취소선: 글 고르기 메뉴에서 만듦. 처음 색은 강조가 형광펜 노랑, 줄이 펜 빨강이고 만든 뒤 고른 것 막대에서 바꿈
- 도형: 사각·원·화살표. 끄는 동안 화면 층에 미리 그리고, 손을 떼면 `Square`·`Circle`·`Line`(끝 모양 `OpenArrow`), 굵기 2pt. 3pt보다 작게 끌면 버림
- 그림: `PickVisualMedia`(사진 고르기, 권한 필요 없음)로 받은 그림을 `Stamp` 주석에 넣음. 원본 `/HPVImage` 키와 `paint()` 방식 그대로라 PC판과 서로 고침. PNG와 똑바로 선 JPEG는 그대로, 나머지는 다시 만들어 넣음. 큰 사진은 긴 변 2048px로 줄여 넣음(확정. 원본은 줄이지 않음)
- 서명(S17): 창 안 칸에 쓴 점 배열을 Room `signatures`(백업하지 않는 `signatures.db`)에 저장. 앱 DB에 함께 두던 판의 서명은 DB를 여는 때 옮김. 고르면 지금 쪽의 보이는 곳 가운데에 검정 `Ink` 주석으로 넣음(150×50pt 안으로 줄임)
- 양식 채우기: 모드와 도구에 관계없이 양식 칸을 누르면 채움. 글 칸은 칸 위에 편집 칸을, 고르기 칸은 목록을 띄우고 `AnnotCommand.Fill`, 체크·라디오는 `AnnotCommand.Toggle`. 권한은 주석 달기나 양식 채우기 중 하나면 됨
  - 이름이 같은 칸이 여러 쪽에 있으면 그 쪽들의 외형을 함께 다시 그리고, 저널 단계 이름에 쪽을 적지 않아 실행 취소 때도 모든 쪽을 다시 그림
  - 고르기 칸은 화면과 명령에서 보이는 글을 주고받고, `/V`에는 `/Opt`의 내보내기 값을 적음. MuPDF는 `/V`를 그대로 그리므로 보이는 글로 외형을 만든 뒤에 바꿈
- 다른 프로그램이 만든 주석: 원본 `EDITABLE` 종류만 고침. 잠긴 것(`IS_READ_ONLY`·`IS_LOCKED`·`IS_LOCKED_CONTENTS`)은 고르지 않고, 잠긴 메모는 읽기만 함

### 고르기, 옮기기, 크기, 돌리기

- 누른 점에서 가장 위에 있는 주석을 고름(엔진 `overlay(page)`가 준 사각형으로 판정). 판정 여유는 손가락 12dp, S펜 6dp
- 고른 주석 둘레에 손잡이 네 모서리 + 위 돌리기 손잡이(S16). 끄는 동안은 화면 층에서 그림만 움직이고 손을 떼면 `Change.Move(rect)` 한 번
- 돌리기: 그림과 판서만(원본 `turn`). 15° 단위로 맞춤
- 고른 것 막대: 색(`Change.Color`), 굵기(`Change.Width`), 돌리기, 지우기(`Change.Delete`). 길게 누르면 잘라내기·복사·붙여넣기(앱 안 클립보드에 주석 객체를 담아 같은 쪽이나 다른 쪽에 다시 만듦)

### 실행 취소 모델

- 실행 취소의 원천은 MuPDF 저널 하나임(원본과 같음). 앱이 따로 되돌리기 목록을 두지 않음
- 열고 바로 `enableJournal()`. 모든 바꿈은 `beginOperation(이름)` … `endOperation()` 안에서 함. 실패하면 `abandonOperation()`(원본 `journaled`)
- 단계 이름: `"<동작> <쪽>"`(예: `ink 11`, `mark 3`), 쪽 정리는 `"pages <동작>"`. 실행 취소·다시 실행 때 이름의 쪽만 다시 그림. `pages`로 시작하면 쪽 크기와 쪽 글 캐시를 다시 읽음(원본 `repaged`)
- `History` 셈
  - `canUndo`·`canRedo`: 저널에서 바로 읽음
  - `dirty`: 저널 위치 ≠ 마지막 저장 위치(`savedAt`), 또는 다음 저장에 걸 암호가 있음
  - `structureChanged`: `savedAt` 뒤 단계 중 `pages`로 시작하는 것이 있음 → 저장 방식이 전체 저장
  - `counts`: `savedAt`부터 지금 위치까지 단계 이름을 셈. 「메모」(note·text·mark·shape·image), 「펜 판서」(ink 단계 수 = 획 수), 「쪽」으로 나눠 S18·S22 문구에 씀
- 실행 취소 뒤 새 바꿈을 하면 다시 실행할 단계가 버려짐. 그 안에 저장 위치가 있었으면 `savedAt = -1`(원본 `dropSaves`)
- 저장과 실행 취소
  - 확인함(MuPDF 1.28.7 `pdf-write.c` 2653·2886행): 증분 저장은 저장 자체를 한 연산으로 다루고 저널을 버리지 않음
  - 이 동작대로라면 증분 저장 뒤에도 저장 전 단계로 실행 취소가 됨(추정). 확인하지 못한 동작이라 기대지 않고, 저장하면 문서를 다시 열어 실행 취소 기록을 비움
  - 전체 저장 뒤에는 문서를 새 파일에서 다시 열므로(「저장 길」) 실행 취소 기록이 처음부터 시작함(확정)
- 발표 모드의 지워지는 펜은 저널에 들어가지 않음(파일을 바꾸지 않음)

## 파일과 저장

### 열기

- 길 셋(DESIGN 「태블릿에 맞춰 바꿈」의 여는 길)
  - 앱의 「파일 열기」: 폴더 트리에서 고른 파일은 `file://` 주소로 엶. 안드로이드 10과 「다른 위치에서 열기」는 `ActivityResultContracts.OpenDocument`에 `application/pdf`. 받은 URI에 `takePersistableUriPermission(uri, READ | WRITE)`. 쓰기 권한 받기가 실패하면 읽기만 받음
  - 다른 앱의 「열기」(`ACTION_VIEW`)·「공유」(`ACTION_SEND`의 `EXTRA_STREAM`): 받은 인텐트의 `flags`에 `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`이 있을 때만 영구 권한을 받을 수 있음(확인함: 없이 부르면 `SecurityException`). 없으면 이번 실행 동안만 쓰고, 최근 목록에는 「다시 열려면 파일 열기로 고르세요」 표시를 붙임
  - 최근 문서: 저장해 둔 URI로 바로 엶. 권한이 사라졌으면 S25
- 쓸 수 있는지: `openFileDescriptor(uri, "rw")`가 되고 `DocumentsContract.Document.COLUMN_FLAGS`에 `FLAG_SUPPORTS_WRITE`가 있으면 쓸 수 있는 파일. 둘 중 하나라도 아니면 읽기 전용(S23). `DocumentFile.canWrite()`는 지우기 권한만 있어도 참이 되므로 쓰지 않음(확인함)
- 다른 앱의 `file://`은 받지 않음(안드로이드 7부터 보내지 않음). 앱 안에서 만든 `file://`은 권한이 있고 `SharedStorage.resolve`를 지난 자리만 엶
- 영구 권한 수 한도: 앱 하나에 512개(Android 11부터, Android 10은 128개, 확인함: AOSP `MAX_PERSISTED_URI_GRANTS`). 최근 20개만 두고 목록에서 빠지면 돌려주므로 한도에 닿지 않음. 북마크만 있는 문서도 권한을 들고 있어야 하므로 「최근 + 북마크 문서」 합이 100을 넘으면 가장 오래된 것부터 돌려줌(Android 10의 한도 128보다 작게 둠)
- 새 인텐트가 왔을 때(`onNewIntent`): 탭을 쓰면 새 탭에 엶. 쓰지 않으면 지금 문서가 `dirty`일 때 S18을 먼저 띄우고, 고른 뒤에 새 문서로 감
- 열기 중복: 같은 URI가 이미 열려 있으면 다시 열지 않고 그 화면으로 감. 탭을 쓰면 주소가 달라도 지문이 같고 같은 파일(inode나 실제 경로)이면 같은 문서로 봄. 크기를 알 수 없는 파일(파이프)은 끝까지 읽어 지문을 셈
- 최대 탭 수에 닿으면 열지 않고 알림 창을 띄움. 최근 문서 여러 개를 함께 열 때는 「Home(S1~S3)」의 체크 모드를 따름
- 최근 목록 갱신: 열 때 `recent`에 넣고(최근 20개), 닫을 때 읽던 자리와 작은 그림을 씀

### 넘겨받은 파일과 사본

- 바꿔 여는 때: 문서를 열기 전에 `DocumentFiles.direct`가 `content://` 주소의 실제 파일을 찾음. 쓸 수 없는 주소와 html만 찾고, 찾으면 `file://` 주소로 엶. 권한을 켜고 앱으로 돌아왔을 때와 저장을 누를 때도 다시 찾음(`DocumentViewModel.useOriginal`). 문서를 다시 열지 않으므로 판서와 보던 자리가 남음
- 자리를 찾는 길: `/proc/self/fd/<n>` 링크, 시스템 문서 제공자의 문서 ID(`externalstorage`, `downloads`, `media`), MediaStore의 `_data`. 시스템 안쪽 경로(`/data/media/0` 등)는 앱이 보는 경로로 바꿈
- 같은 파일인지: 장치와 inode가 같으면 같음. 저장소를 거치는 길이 달라 다르게 나오면 크기와 내용 전체를 바이트로 견줌. 해시와 읽는 양이 같고 결과는 더 엄격함. 후보가 하나로 정해지지 않으면 쓰지 않음
- 탭: 문서가 실제 파일이나 새로 저장한 파일을 따르게 되면 `TabDocument.addresses`로 새 주소가 나가고 탭의 주소도 바뀜(`OpenTabs.move`)
- 저장: 넘겨받은 파일도 「저장 길」을 그대로 지남. 최근 목록에는 연 때의 지문으로 적어, 그 사이에 다른 앱이 바꾼 파일은 「다른 앱이 파일을 바꿨습니다」로 감. 다 쓰면 `MediaScannerConnection`으로 시스템 목록에 알림
- 사본: 실제 파일이 없으면 `Documents/Hossam Lecture Studio`에 만듦. 권한이 있으면 파일로, 없으면 MediaStore로 만들고 같은 이름에는 「이름 (1).pdf」처럼 번호를 붙임. 탭, 최근 목록, 북마크가 사본을 가리키고 최근 목록에서 원래 주소는 뺌
- 묻는 때: 권한 없이 쓸 수 없는 파일을 처음 저장할 때 한 번(`storage.asked`). 「사본으로 저장」을 고르면 다시 묻지 않음. 폴더 트리는 권한이 없으면 화면 안에서 까닭을 알림
- 공유: `file://`은 다른 앱에 줄 수 없어 `FileProvider` 주소로 바꿔 보냄

### 파일 지문과 문서 짝짓기

- DESIGN의 지문 「크기 + 앞 1MB와 뒤 1MB의 SHA-256」을 그대로 씀. 열 때 엔진과 따로 IO 스레드에서 셈(1GB 파일도 2MB만 읽음)
- 가운데만 바뀐 파일을 놓칠 위험(DESIGN 「앱 안에 두는 것」)을 조사한 결과
  - 확인함: 크기가 같고 가운데만 바뀌는 일은 바이트를 그 자리에서 고치는 도구에서만 생김. PDF 프로그램이 고쳐 저장하면 증분 저장은 끝에 덧붙이고(크기·뒤 1MB 바뀜) 전체 저장은 파일을 새로 씀
  - 확인함: MuPDF는 저장할 때마다 트레일러 `/ID`의 둘째 값을 새로 만듦(`pdf-write.c` 2674~2680행). 다른 PDF 프로그램도 대개 그렇게 함(추정)
  - 위험은 낮음(추정). 다만 임시 보관본을 다른 파일에 되살리면 문서가 망가질 수 있으므로 되살리기에만 보조 검사를 더함: 파일의 `COLUMN_LAST_MODIFIED`와 트레일러 `/ID`가 보관할 때와 같은지 봄(「임시 보관과 되살리기」)
- 이 앱이 저장하면 크기와 뒤 1MB가 바뀌어 지문도 바뀜. 저장이 끝날 때마다 새 지문을 셈해 `recent`에 적고 북마크를 새 지문으로 옮김. 옛 지문의 파일이 다른 자리에 또 있으면 그 북마크도 남김
- 문서 짝짓기 순서: URI가 같으면 같은 문서. URI가 다르고 지문이 같으면 적힌 자리를 열어 봄. 파일이 없거나 주소만 다른 같은 파일이면 옮긴 것으로 보고 URI를 바꾸고, 다른 파일이 그대로 있으면 내용이 같은 사본이므로 따로 둠(`DocumentFiles.isOther`)

### 저장 길

- 쓸 수 없는 파일이면 다른 이름으로 저장(S19). 쓸 수 있고 `canBeSavedIncrementally()`가 참이면 증분 저장, 거짓이면(고쳐서 연 파일, 가린 내용이 있는 파일) 전체 저장. 쪽 구조와 암호 바꾸기는 전체 저장에 더함
- 있던 글이나 판서를 지우거나 바꿨으면 전체 저장. 덧붙이면 옛 내용이 파일 앞부분에 남고, MuPDF는 쪽에서 뺀 주석의 객체도 덧붙이므로 저장한 적이 없는 것을 지웠어도 남음. 지우개, 삭제, 메모와 글 상자의 글 고치기, 이미 채운 양식 칸 바꾸기가 해당함. 저널 단계 이름이 `cut `으로 시작하고(`hasCutSteps`), 실행 취소하면 다시 증분 저장
- 확인함(`pdf-write.c` 2159~2166, 2976~2985행): `canBeSavedIncrementally()`는 고쳐서 연 파일과 가린(redact) 파일에서 거짓. 증분 저장은 암호를 바꾸면 거부함. 암호를 그대로 두면(`encrypt=keep`이 기본) 암호 걸린 파일도 증분 저장됨
- 두 길 모두 앱 안 임시 파일(`noBackupFilesDir/saving/`)에 다 쓴 뒤에만 원래 파일을 건드림. 임시 파일로 원래 파일을 바꾸는 일은 `PendingSaves.commit` 하나가 함
- 저장한 뒤에는 되든 안 되든 문서를 다시 엶
  - 확인함(1.28.5 `pdf-write.c`): 저장이 끝나면 `num_incremental_sections`를 0으로 하고 파일 크기 값은 고치지 않음. 같은 문서에서 두 번째 증분 저장이 맞게 되는지는 확인하지 못해 그 길을 쓰지 않음
  - 저장했으면 새 파일로 열고 실행 취소 기록이 비워짐. 저장하지 못했거나 굳힌 사본만 만들었으면 원래 파일을 열고 저장하지 않은 명령을 다시 실행해 되돌림(「임시 보관: 명령 기록」과 같은 방식)
  - 저장하지 않은 변경이 있는데 원래 자리의 파일이 없어졌거나 다른 앱이 바꿨으면, 변경이 맞는 연 때의 파일로 이어 감(열어 둔 설명자). 없어졌으면 다른 이름으로 저장을 권하고, 바뀌었으면 묻는 창을 띄움. 제자리에서 고친 파일이면 연 때의 내용이 없으므로 바뀐 것을 엶

### 증분 저장

- 확인함(`pdf-write.c` 2297~2365행, `jni/pdfdocument.c` 768~862행): 증분 저장은 출력의 앞부분을 원래 바이트와 비교해 같으면 원래 길이 L 뒤를 자르고 거기부터 바뀐 객체, xref, 트레일러만 씀. 앞부분은 다시 쓰지 않음
- 차례
  1. 바깥 변경 검사(「바깥에서 바뀐 파일」). 바뀌었으면 멈추고 묻기
  2. `SaveStream`에 `pdf.save(stream, "incremental")`. 앞 L바이트는 원래 파일에서 읽기만 하고 덧붙일 바이트만 임시 파일에 받음
  3. Room `pending_saves`에 「URI, L, 임시 파일 경로, 원래 파일의 지문」을 적음. 적지 못하면(공간 부족) 원래 파일을 건드리지 않고 멈춤
  4. 원래 파일을 L로 맞추고 임시 파일 내용을 덧붙인 뒤 디스크에 내림
  5. 다시 열어 고치지 않고 열리는지와 쪽 수, 주석과 양식 칸의 수(`countMarks`)를 봄. 맞으면 `pending_saves` 줄과 임시 파일을 지우고 S20 스낵바
- 4~5에서 실패하면: 파일을 L로 잘라 저장 전 바이트로 돌려놓음
- 앱이 도중에 죽으면: 저장을 시작한 뒤에 임시 보관한 변경이 있거나 그 변경을 사용자가 버렸으면 옛 내용으로 덮지 않고 기록을 지움(원래 파일이 그대로일 때). 아니면 그 문서를 다음에 열 때 L 뒤의 내용이 임시 파일의 앞부분과 같은지 보고, 같으면 이어서 끝까지 쓰고 「지난번에 끝나지 않은 저장을 마쳤습니다」를 알림. 원래 파일의 지문이 적어 둔 것과 같으면 첫 바이트를 쓰기 전이었으므로 처음부터 씀. 이번에도 쓰지 못하면 남겨 두고 다음에 다시 함. 되돌려 놓은 파일은 고친 때가 바뀌므로 임시 보관에도 새로 적어 되살릴 수 있게 함. 둘 다 아니면 다른 앱이 바꾼 것이므로 건드리지 않음
- S21 창은 띄우지 않음(시안: 증분은 S20 스낵바만). 300ms를 넘으면 위 진행 줄만 보임
- 알려진 위험: MuPDF가 앞부분을 원래 바이트와 비교하느라 파일 전체를 읽음. 큰 파일에서 얼마나 걸리는지 확인하지 못함

### 전체 저장(S21)

- 증분 저장을 할 수 없을 때. 원래 파일 내용을 통째로 새 내용으로 바꿈. 고쳐서 연 파일, 쪽을 바꾼 문서, 글이나 판서를 지우거나 바꾼 문서가 여기 해당함. 쪽 바꾸기와 지우기를 모두 실행 취소하면 다시 증분 저장
- 1단계 임시 파일 쓰기: `pdf.save(stream, "garbage")`. 지운 쪽의 객체를 버려 파일을 줄임. 쪽을 바꿨으면 원본 `dropDeadDests`(지운 쪽으로 가는 이름 붙은 목적지 지우기)를 먼저 함
- 2단계 확인: 임시 파일을 암호와 함께 열어 고치지 않고 열리는지와 쪽 수, 주석과 양식 칸의 수가 같은지 봄. 다르면 실패
- 3단계 원래 파일 바꾸기: 열린 문서를 먼저 닫고(옛 바이트를 읽으면 안 됨) `PendingSaves.commit`을 L = 0으로 부름
  - SAF에는 다른 파일과 자리를 바꾸는(원자적 이름 바꾸기) 방법이 없어서 도중에 실패하면 원래 파일이 망가진 채 남을 수 있음(알려진 위험). 이때 임시 파일을 지우지 않고 다른 이름으로 저장을 권하는 창을 띄우며, 다음에 그 문서를 열 때 이어서 끝냄
- 취소: 1·2단계에서만 됨(시안 S21). 3단계에 들어가면 취소 단추를 흐리게 둠
- 진행 막대: 1단계는 쓴 바이트 수를 원래 파일 크기로 나눠 채움. 새 파일 크기를 미리 알 수 없어 어림값임. 2·3단계는 움직이는 줄
- 전자 서명이 든 문서를 전체 저장하면 서명이 깨지므로, 같은 파일에 저장하기 전에 알리고 다른 이름으로 저장을 권함

### 다른 이름으로 저장(S19)

- `ActivityResultContracts.CreateDocument("application/pdf")`로 새 URI를 받음. 이름을 그대로 두거나 써넣어 겹치면 시스템이 번호를 붙임
- 이미 있는 파일도 고를 수 있음: 에뮬레이터(안드로이드 17)의 만들기 창에서 있는 파일을 누르고 저장하면 바꿀지 묻고 그 파일의 URI를 줌(강의 파일로 확인함). 다른 제조사와 클라우드 앱의 저장 창은 확인하지 못함. 그래서 PDF와 강의 모두 새 URI에 이미 내용이 있을 수 있다고 봄
  - 쓸 것을 앱 안에 다 만든 뒤에만 고른 파일을 건드림
  - 더 긴 옛 파일의 뒤가 남지 않게 쓴 길이로 자르고 크기를 확인함
  - 실패하면 쓰기 전에 비어 있던 파일만 지움
- 강의는 시스템이 모르는 형식을 주면 번호가 확장자 뒤에 붙어(`x.lecture (1)`) 다시 열 수 없음. 그래서 `application/octet-stream`으로 만듦
- 「함께 저장」: 임시 파일에 사본을 만들고(증분 저장할 수 있으면 원래 바이트 뒤에 덧붙임, 아니면 전체 저장) 확인한 뒤 새 URI에 복사. 문서는 새 파일을 따름: 최근 목록에 넣고 읽던 자리를 물려준 뒤 같은 화면에서 새 파일을 다시 엶. 새 암호를 이미 알므로 다시 묻지 않음
- 「쪽에 굳혀 저장」: 위 사본을 따로 열어 `bake(true, false)`로 주석을 쪽에 그려 넣고 새로 씀. 문서는 원래 파일을 계속 따르고 저장하지 않은 변경도 그대로임
- 실패하거나 취소하면 만들다 만 새 파일을 지움. 쓰기 전에 내용이 있던 파일은 지우지 않음

### 저장 버튼과 문서 닫기

- 위 막대 오른쪽 끝에 「저장」과 「다른 이름으로 저장」 단추를 따로 둠(PC판). 「저장」은 저장하지 않은 변경이 있을 때만 켜지고, 쓸 수 없는 파일이면 S19로 이어짐
- 편집을 만드는 쪽은 엔진이 명령을 실행한 뒤 `DocumentViewModel.onDocumentChanged(명령)`을 부름. 「변경 있음」과 임시 보관이 여기서 시작함
- 저장하지 않은 변경 수는 실행 취소하면 줄고 다시 실행하면 늘어남. 0이면 「저장」이 꺼지고 닫을 때 묻지 않으며, 남은 기록은 다음에 열 때 지움
- 단축키: Ctrl+S 저장, Ctrl+Shift+S 다른 이름으로 저장. 단추가 꺼져 있으면 아무 일도 하지 않음
- 다른 앱이 문서를 보내 오거나 문서 고르기로 다른 문서를 고르면 문서 화면이 S18을 먼저 물은 뒤 넘어감. 탭을 쓰면 새 탭에 열므로 묻지 않고, 탭의 ✕나 「문서 닫기」로 닫을 때 물음
- 저장 중에는 편집 도구를 막음(엔진 스레드가 저장으로 바쁨). 하던 바꾸기를 마친 뒤 저장을 시작하고, 그 뒤에 온 편집은 하지 않고 알림. 보기·스크롤은 바탕 그림으로 계속 됨
- 다른 이름으로 저장·크기 줄이기·인쇄·추출 같은 「사본 만들기」는 문서의 `dirty`를 바꾸지 않음

### 임시 보관: 저널 조사 결과

- DESIGN은 「MuPDF 저널(`saveJournal`)만 앱 파일로 보관하고 `loadJournal`로 되살림」으로 정했고 저널 되살리기 동작을 확인 필요로 남겼음
- 확인함(MuPDF 1.28.7 `source/pdf/pdf-object.c` 1520~1723행, `include/mupdf/pdf/document.h` 861~871행)
  - 저널 머리에 `/FileSize`와 `/Fingerprint`가 있음. 지문은 파일 내용 해시가 아니라 xref 구조(섹션 수, 섹션별 객체 수, 하위 구간 시작·길이)만 MD5로 묶은 것
  - 지문이 다르거나 열린 파일이 저널의 `/FileSize`보다 짧으면 `loadJournal`은 예외 없이 아무것도 하지 않음. 저널이 깨졌으면 예외를 던짐
  - 저널 안 객체는 암호를 푼 채로 씀(`pdf_print_encrypted_obj`에 암호 인자 `NULL`). 스트림은 압축만 남고 암호는 풀린 상태
  - 자바 묶음에는 저널과 짝이 되는 「스냅샷 저장」(`pdf_save_snapshot`)이 없음. 저장 옵션 문자열로도 켤 수 없음(`do_snapshot`은 옵션 파서에 없음)
- 추정: 저널 조각에는 바뀌기 전 값만 들고 지금 값은 문서의 증분 xref에 있음. 원래 파일과 저널만 있어서는 저장하지 않은 변경의 지금 값을 되살릴 수 없음. mupdf-gl도 저널을 「증분 저장한 파일」 옆에 두는 실행 취소 기록 보관용으로 씀
- DESIGN의 저널만 보관하는 방식은 되살리기에 쓸 수 없다고 판단함. 그래서 아래 「명령 기록」 방식으로 정함(확정, DESIGN `drafts` 설명도 이 방식으로 고침)

### 임시 보관: 명령 기록

- 문서에 가는 바꿈은 모두 `Change`·`PageEdit`·실행 취소·다시 실행 명령으로만 엔진에 감. 이 명령을 차례대로 앱 파일에 적어 두었다가, 같은 원래 파일을 다시 열고 같은 차례로 다시 실행해 되살림
- 파일: `noBackupFilesDir/drafts/<이름>/log.jsonl`(`DocumentCommand`를 JSON으로 한 줄씩), 그림 넣기의 그림과 다른 PDF 넣기의 파일 사본은 같은 폴더에 둠
- Room `drafts`: 이름, 파일 지문, URI, 보관한 때, 보조 검사용 `lastModified`. 이름은 지문 뒤에 무작위 값을 붙여 내용이 같은 사본끼리 섞이지 않음. URI를 적지 않던 때(DB 판 1)의 것은 이름이 지문이고 URI가 없음. 기록 폴더는 이름에서 정해지고 단계 수는 줄 수라 따로 적지 않음. 트레일러 `/ID`는 대개 지문이 읽는 뒤 1MB 안에 있어 따로 보지 않음(추정)
- 적는 때: 엔진이 명령을 받아 성공한 바로 뒤. 한 줄씩 덧붙이고 그때마다 `sync()`. 저장이 끝나면 기록을 지움
- 되살리기(S22)
  1. 문서를 열 때 지문이 같은 기록에서 URI가 같은 것을 먼저 찾음. 없으면 다른 자리에서 옮겨 온 것(URI를 모르거나 그 자리에 같은 파일이 더는 없고, 고친 때가 같음)을 찾음. 찾은 기록의 보조 검사(`lastModified`)가 같으면 S22를 띄움. 여는 길에 따라 초까지만 알려 주거나 아예 알려 주지 않으므로 초로 견주고, 모르면 지문만 봄. 적힌 자리를 지금 열 수 없으면(뽑아 둔 USB 등) 이 파일의 것인지 알 수 없으므로 그 자리를 함께 보이고, 되살리면 사본을 만들어 쓰고 버려도 그 기록은 지우지 않음(`Drafts.copy`, `refuse`). DB나 기록 파일을 읽지 못하면 아무것도 지우지 않고 알리며, 그 문서는 저장할 때까지 새로 적지 않음. 보조 검사가 다르면 「파일이 그 뒤에 바뀌어 되살릴 수 없습니다」로 알리고 「버리기」만 줌
  2. 「되살리기」: 기록의 명령을 엔진에 차례로 다시 실행. 실행 취소 기록도 함께 되살아남. 결과는 `dirty` 상태
  3. 다시 실행 중 오류가 나면 거기서 멈추고 그때까지 되살린 상태로 엶. 알림을 띄움
- 다시 실행이 같은 결과를 내는 까닭: 같은 원래 파일에 같은 명령을 같은 차례로 하므로 MuPDF가 새 객체 번호를 같은 차례로 줌(추정). 명령 안의 주석 번호(`ref`)도 그대로 맞음. 저장 실험 작업에서 함께 확인
- 암호 걸린 문서: 기록에 메모 글이 평문으로 들어가므로 DESIGN 「보안」대로 임시 보관하지 않음. 닫기 전 알림(S18)은 그대로 뜸
- 크기 한도: 그림·끼워 넣은 PDF 사본 때문에 기록 폴더가 200MB를 넘으면 그 문서의 임시 보관을 멈추고 알림(확정)

### 임시 보관: 다른 방식

- 원래 파일 + 증분 꼬리: 증분 저장을 앱 파일 쪽 스트림에 받아 꼬리만 보관. 지금 값은 되살아나지만 실행 취소 기록은 없음. 저장 때 MuPDF가 문서를 「저장함」으로 여기게 되어 실제 파일 저장과 엉킬 위험이 큼
- 문서 전체 사본(원본 방식): 가장 단순하지만 1GB 파일이면 보관 한 번에 1GB를 씀

### 바깥에서 바뀐 파일

- 확인함: SAF 문서 하나에 「바뀜」 알림을 보낼 의무가 문서 제공자에게 없음(`DocumentsProvider` 문서는 하위 목록·루트·찾기 결과의 알림만 설명). `FileObserver`는 경로가 있어야 해서 `content://`에 쓸 수 없음
- 그래서 알림을 기다리지 않고 「때마다 물어보기」로 함
  - 묻는 값: 연 때 셈한 파일 지문(크기, 앞뒤 1MB 해시)과 지금 지문이 같은지. `COLUMN_LAST_MODIFIED`는 없을 수 있어(확인함) 쓰지 않음
  - 묻는 때: 문서 화면이 다시 앞에 올 때(`ON_START`), 같은 파일에 저장하기 직전
- 바뀌었고 저장하지 않은 변경이 없으면: 스낵바 「다른 앱이 파일을 바꿨습니다」 + 「다시 열기」
- 바뀌었고 저장하지 않은 변경이 있으면: 저장 직전에 창을 띄움. 선택은 「다른 이름으로 저장」(권장), 「취소」 둘. 바뀐 파일 위에 증분 저장을 하면 파일이 망가지므로 「그래도 같은 파일에 저장」은 두지 않음
- 앱이 열어 둔 파일 설명자가 가리키는 내용을 다른 앱이 바꾸면 MuPDF가 엉뚱한 바이트를 읽을 수 있음. 바뀐 것을 알면 그 뒤로는 그리기 오류를 「파일이 바뀌어 다시 열어야 합니다」로 바꿔 알림
- 이 창은 시안에 없는 화면임. 시안의 창 모양(S18과 같은 틀)에 위 두 단추를 둠(확정)

### 암호와 권한

- 열기 암호(S24): `needsPassword()`면 창. `authenticatePassword(text)`의 결과로 들어감. 틀리면 칸 아래 오류. 시도 수는 막지 않음
- 1.28.5 자바의 `hasPermission`은 결과를 8비트로 잘라, 소유자가 아니면 `FORM`·`ASSEMBLE`·`PRINT_HQ`를 허용한 문서에서도 거짓을 줌(확인함: JNI 소스). 그래서 권한은 암호 사전의 `/P` 비트를 직접 읽음
- 원본처럼 `authenticatePassword`가 돌려주는 단계로 소유자인지 앎: 1 암호 없음, 2 사용자 암호, 4·6 소유자 암호(원본 `unlocked` 주석). 자바 묶음은 `boolean`을 돌려주므로(확인함: `Document.authenticatePassword(String): boolean`) 단계를 알 수 없음
  - `/P`가 막은 일을 `hasPermission`이 허용하면 소유자로 봄. 막은 일이 없는 문서는 위의 잘림 때문에 소유자에게만 참인 `PRINT_HQ`로 봄. MuPDF를 올려 잘림이 고쳐지면 다시 봐야 함
- 권한: `/P`에서 꺼진 비트로 `Access.limits`를 채움. 원본 `access.ts`의 대응(인쇄, 고품질 인쇄, 복사, 주석, 양식, 쪽 정리)을 그대로 씀
- 소유자 암호로 풀기(S27): 창에서 받은 글로 `authenticatePassword`. 소유자 암호가 맞으면 문서를 닫을 때까지 권한을 모두 풂. 푼 뒤의 변경은 암호 없이 되살릴 수 없어 임시 보관하지 않음. 틀리면 원래 암호로 다시 인증해 둠(원본 `unlock`)
- 암호 걸기(「더 보기」 → 암호와 권한…): 열기 암호, 소유자 암호, 허용할 권한 체크. 저장 옵션 `encrypt=aes-256,user-password=…,owner-password=…,permissions=<비트>`(원본 `encryption`). 암호를 큰따옴표로 감싸 쉼표도 받음(확인함: 1.28.5 옵션 해석). 이모지·제어 문자·전각·낱자와 127바이트를 넘는 암호는 받지 않음. 소유자 암호는 비울 수 없고 열기 암호와 달라야 함
- 암호 풀기: `encrypt=none`. 소유자만 바꿀 수 있음
- 암호 바꾸기는 다음 저장에 걸림(`DocumentUiState.security`) → 전체 저장
  - 원래 파일을 바꾸기 전에 임시 파일이 새 암호로 열리는지, 권한이 정한 대로인지, 암호를 풀었으면 암호 없이 열리는지 확인함. 아니면 저장하지 않음
  - 열기 암호를 걸면 원래 파일을 바꾸기 직전에 이미 있는 임시 보관 기록을 지움. 저장에 실패하면 다시 적음
- 암호 글은 문서를 닫을 때까지 ViewModel에만 둠. MuPDF가 문자열로 받으므로 `CharArray`로 지우는 방식은 쓰지 않음. 로그, Room, DataStore, 임시 보관에 남기지 않음(DESIGN 「보안」)

## 쪽 정리, 인쇄, 크기 줄이기, 영역 캡처

- 발표 모드는 화면 쪽 일이 대부분이라 「Document: 발표 모드(S30)」에 적음

### 쪽 정리

- 모든 쪽 동작은 `PageCommand`(`DocumentCommand`의 하나)로 `EditableDocument.execute`에 가고 저널 단계 `pages <동작>`이 됨 → 저장은 전체 저장
- 동작과 MuPDF 함수(확인함: 1.28.5 자바 API와 C 소스)

| 동작 | 함수 |
| --- | --- |
| 회전(90° 단위) | 쪽 객체 `/Rotate` 고침 |
| 삭제 | `deletePage(at)`, 큰 번호부터 |
| 옮기기(끌기, 잘라내기·붙여넣기) | `deletePage`로 뺀 뒤 `insertPage`로 다시 넣음. `rearrangePages`는 양식 목록과 쪽 라벨을 버려 쓰지 않음 |
| 빈 쪽 넣기 | `addPage(mediabox, 0, resources, contents)` + `insertPage(at, page)`. 크기는 앞 쪽과 같게, 흰색으로 채움 |
| 노트 쪽 추가 | 새 문서에 만든 쪽을 `PDFGraftMap.graftPage`로 옮김(「노트와 플래너」 절) |
| 다른 PDF 넣기 | 다른 파일을 `Document.openDocument`로 열고(암호면 S24) `PDFGraftMap.graftPage`를 쪽마다. 주석은 옮겨지지 않아 `graftObject`로 따로 옮김 |
| 추출 | 지금 상태의 사본을 따로 열어 `rearrangePages(int[])`로 고른 쪽만 남기고 `CreateDocument`로 받은 곳에 저장. 판서·메모, 암호, 권한이 그대로 남음 |

- 잘라내기: 잘라낸 쪽을 `PageOrganizer`에 두고 흐리게 그림(S28의 9쪽). 붙여넣기 때 옮기기 명령 하나로 옮김. 잘라내기만으로는 문서가 바뀌지 않음
- 원본 `unlink`(지운 쪽을 가리키는 링크·목차 정리)와 `dropDeadDests`를 그대로 옮김
- 쪽 모드 작은 그림은 옆 칸 작은 쪽 캐시를 함께 씀. 쪽 동작 뒤 보이는 쪽을 다시 그리고, 새 그림이 나올 때까지 옛 그림을 보임
- 다른 PDF 넣기는 파일 크기와 상관없이 위 진행 줄만 보임. 도중에 취소할 수 없음

### 노트와 플래너

- 일곱 가지: 빈 노트, 줄 노트, 모눈 노트, 점 노트, 리갈패드, 월간 플래너, 주간 플래너. 크기는 A4(595×842pt, 가로형은 842×595pt)와 16:9(540×960pt, 가로형은 960×540pt)
- 16:9는 녹화 영상과 같은 비율임. 창에서 「16:9」를 고르면 가로형으로 시작함. 처음 값은 A4이고 마지막에 고른 크기를 기억함. 쪽에는 정해진 해상도가 없어 4K(3840×2160)로 그려도 흐려지지 않음
- 만드는 자리는 둘이고 고르는 창은 같음(`:core:ui`의 `NoteDialog.kt`)
  - 첫 화면 「새 노트」: 한 쪽짜리 PDF를 사본과 같은 폴더(`Documents/Hossam Lecture Studio`)에 만들고 「메모·펜」으로 엶. 「모든 파일에 대한 접근」이 없어도 만들어짐
  - 열어 둔 PDF의 「노트 쪽 추가…」: 「더 보기」에서는 지금 쪽 뒤, 쪽 모드에서는 고른 자리. `PageCommand.Note`로 가므로 실행 취소, `assemble` 권한, 임시 보관이 다른 쪽 동작과 같음
- 모양은 `:core:model`의 `NotePage.draw()`가 `NoteSheet`(면, 선, 점, 글자의 목록)로 한 번만 정하고, 창의 작은 그림과 PDF 쪽이 함께 씀
- 맨 앞에 쪽 전체를 흰색(리갈패드는 노란색)으로 채움. 채우지 않은 쪽은 투명해, 흰 종이를 깔지 않는 앱에서 검게 보일 수 있음. 「빈 쪽 넣기」의 쪽도 같음
- 노트 쪽의 표시: 쪽 사전에 `/HLS_Note true`를 적음(`PdfNoteMark.kt`). 읽기 테마를 따르지 않을 쪽을 이것으로 알아봄(`OpenDocument.isNote`)
  - 저장, 줄여 저장, 추출, 판서 굳히기 뒤에도 남음. `graftPage`는 표시를 옮기지 않으므로 「노트 쪽 추가」와 「다른 PDF 넣기」에서 옮긴 뒤 다시 적음
  - 표시가 없는 쪽(다른 앱이 만든 노트 포함)은 읽기 테마를 따름

| 종류 | 값 |
| --- | --- |
| 줄 노트 | 간격 8mm, 위 여백 25mm, 옆 여백 12mm |
| 모눈, 점 | 간격 5mm, 남는 길이는 양쪽에 똑같이 나눔 |
| 리갈패드 | 제목 띠 20mm, 왼쪽에서 28mm에 붉은 두 줄, 줄 간격 8mm |
| 월간 | 그 달에 필요한 4~6주. 메모는 세로형이면 아래, 가로형이면 오른쪽 |
| 주간 | 이레와 메모의 똑같은 여덟 칸을 2열 4줄로. 왼쪽 열을 위에서 아래로 먼저 채움. 열 사이 8mm, 칸 사이 10pt, 날짜 자리 24pt. 쓰는 줄은 세로형 7개(간격 7.7mm), 가로형 4개(간격 8mm). 16:9는 세로형 8개(간격 8mm), 가로형 3개(간격 9mm). 마지막 줄이 칸의 바닥 |

- 토요일은 파랑, 일요일은 빨강, 앞뒤 달은 옅게. 공휴일은 표시하지 않음. 주 시작은 일요일이 처음 값이고 만들 때 월요일로 바꿀 수 있음
- PDF 쪽은 따로 만든 새 문서에서 완성한 뒤 `graftPage`로 옮김(`PdfNotes.kt`). `subsetFonts`는 문서의 모든 글꼴을 건드리므로 열어 둔 문서에서 부르지 않음
- MuPDF는 글꼴 파일의 경로를 글꼴 이름으로 적으므로 줄이기 전에 `NanumGothic`으로 바꿈. 글 상자는 글꼴을 넣지 않고 `Batang`이라는 이름만 적어 해당 없음
- 글자는 나눔고딕에서 쓴 것만 넣음. MuPDF가 남기는 모든 글자의 너비와 유니코드 표는 쓴 글자의 것으로 바꿔 적음
- MuPDF가 만든 새 PDF에는 `/ID`가 없음. 같은 노트 둘의 파일 지문이 같아져 최근 목록과 임시 보관이 섞이므로 무작위 값을 넣음

### 인쇄

- S34 창에서 범위(전체, 지금 쪽, 고른 쪽)와 「메모·판서 함께 인쇄」를 고른 뒤 `PrintManager.print(이름, adapter, attributes)`
- 인쇄할 PDF를 앱 캐시 `work/`에 먼저 다 만든 뒤 인쇄 화면을 띄움. 만드는 동안 진행 창과 취소 단추를 보임
- `PrintFile : PrintDocumentAdapter`
  - `onLayout`: `PrintDocumentInfo.Builder(이름).setContentType(CONTENT_TYPE_DOCUMENT).setPageCount(n)` 후 `onLayoutFinished`
  - `onWrite`: 만들어 둔 파일을 받은 `ParcelFileDescriptor`에 베낌. 끝나면 `onWriteFinished(arrayOf(PageRange.ALL_PAGES))`. 취소 신호가 오면 멈춤
  - `onFinish`: 만든 파일을 지움. 앱이 꺼져 남은 파일은 다음에 앱이 뜰 때 지움
- 엔진 `print`(`printPdf`)
  - 지금 상태의 사본을 따로 열어 `rearrangePages`로 범위의 쪽만 남김
  - 「메모·판서 함께」면 사본에 `bake(true, true)`로 주석과 양식을 쪽에 그려 넣음. 인쇄 서비스가 주석을 안 그리는 경우가 있어서임(추정)
  - 끄면 양식만 그려 넣고(`bake(false, true)`) 쪽의 `Annots`를 지움
  - 사본은 암호 없이 씀. 인쇄 권한이 있는 문서만 여기까지 오므로 괜찮다고 봄
- 저화질만 허용한 문서(`print`는 되고 `print-hq`는 막힘): 원본처럼 150dpi로 쪽을 그림(JPEG 품질 92, 쪽마다 2,500만 px까지)으로 만들어 그림만 든 PDF로 씀(원본 `print.ts`의 `LOW_DPI = 150`, 보통은 `DPI = 300`)
- `print`가 막혔으면 「더 보기」의 인쇄를 흐리게 둠(S34 설명)
- 공식 안내에 「이미 있는 PDF를 그대로 인쇄」 예시는 없음(확인함). 위 방식은 안내의 `onWrite` 규칙을 따른 것

### 파일 크기 줄이기

- S33: 진행 막대 → 결과 「248MB → 181MB (27% 줄어듦)」 → 새 이름 → `CreateDocument`
- 엔진 `writeCopy(smaller = true)`: 원본 `SMALLER` 옵션 그대로 `garbage=4,compress,compression-effort=100,objstms`(무손실). 앱 캐시에 먼저 쓴 뒤 크기를 비교
  - 확인함(1.28.5 `pdf-write.c` 2084·2113~2117행): `garbage`는 참·거짓, 숫자, 이름 모두 받고 `compression-effort`도 받음
- 줄지 않았거나 1%보다 적게 줄면 저장 창을 띄우지 않고 「더 줄일 수 없습니다」만 알림
- 전자 서명이 든 문서는 새 파일에서 서명이 깨진다고 결과 창에 알림
- 원본을 덮어쓰지 않음(S33). 다른 이름으로 저장, 추출, 크기 줄이기는 저장 창에서 지금 연 파일(같은 URI)을 고르면 쓰지 않고 알림. 실패한 뒤에는 쓰기 전에 비어 있던 파일만 지움. 문서는 원래 파일을 계속 따름
- 저장하지 않은 변경도 들어감. 열린 문서에서 바로 쓴 뒤 다른 저장처럼 문서를 다시 엶. 큰 파일 메모리는 「다른 이름으로 저장」의 확인 필요와 같음

### 영역 캡처

- 「더 보기」 → 영역 캡처를 고르면 쪽 위에 사각형을 끌게 함. 손을 떼면 그 영역을 메모·판서까지 문서의 원래 색으로 그려 PNG로 만듦. 200dpi와 화면에 보이는 배율 가운데 큰 쪽, 2,500만 px까지(원본 `capture.ts`)
- 「클립보드에 복사」(`ClipData.newUri`, 앱 `FileProvider` URI) 또는 「공유」(`ACTION_SEND`, `image/png`)
- 권한 `copy`가 막힌 문서에서는 메뉴를 흐리게 둠(DESIGN 「보안」)
- PNG는 앱 캐시 `captures/`에 두고 하루가 지나면 다음 캡처나 앱 시작 때 지움. 바로 지우면 클립보드에 넣은 그림을 붙여넣지 못함

## 설정

### 저장 방식

- Jetpack DataStore Preferences 파일 하나(`settings.preferences_pb`). 서명·북마크처럼 목록인 것은 Room
- 파일이 깨졌으면 새 파일로 바꿔 처음 값으로 시작하고, 바꾼 설정을 적지 못하면 화면 아래에 알림(`AppSettings.trouble`)
- `AppSettings.all: Flow<Settings>`를 설정 화면과 문서 화면이 함께 읽음. 고칠 때는 `update`로 달라진 값만 적어, 바꾸지 않은 값은 앱의 처음 값을 계속 따름
- 키 이름은 저장된 값과 이어지므로 릴리스를 낸 뒤에는 바꾸지 않음
- 도구 값 기억하기가 켜져 있으면 도구 색·굵기·투명도를 바꿀 때마다 저장함. 꺼져 있으면 앱을 켤 때 처음 값으로 돌림

### 항목

| 묶음 | 항목 | 키 | 처음 값 |
| --- | --- | --- | --- |
| 여는 방식 | PDF 넘기는 방향 | `layout` | 가로(한 페이지씩) |
| (도구 막대의 손잡이) | 도구 막대 자리 | `toolbar.edge`, `toolbar.x`, `toolbar.y` | 아래 |
| 여는 방식 | 읽기 테마 | `readTheme` | 밝게 |
| 펜과 S펜 | S펜으로만 그리기 | `fingerDraws`의 반대 | 켬 |
| 펜과 S펜 | 손가락으로도 그리기 | `fingerDraws` | 끔 |
| 펜과 S펜 | S펜 옆 단추 | `sideButton` | 누르는 동안 지우개(다른 값: 쓰지 않음) |
| 펜과 S펜 | 도구의 색과 굵기 기억하기 | `rememberTools` | 켬 |
| 펜과 S펜 | 지워지는 펜이 사라지는 시간 | `fadeSeconds` | 3초(1~10) |
| 펜과 S펜 | 굵기 프리셋 | `widths.<도구>` | 「메모·펜」 표 |
| 색 목록 | 펜 색 목록, 형광펜 색 목록 | `colors.pen`, `colors.marker` | 「메모·펜」 표 |
| 저장과 임시 보관 | 임시 보관 | `drafts` | 켬 |
| (md와 ipynb의 「더 보기」) | 본문 폭 | `web.width` | 기본(다른 값: 와이드, 가득 채움) |
| (md와 ipynb의 「더 보기」) | 글자 크기 | `web.textScale` | 100%(70~200% 열 단계) |
| 여는 방식 | 탭 사용 | `tabs` | 끔 |
| 여는 방식 | 최대 탭 수 | `maxTabs` | 5(2~10) |
| (녹화 시작 창) | 마이크, 기기 소리 | `record.mic`, `record.device` | 켬, 켬 |
| 키보드 단축키 | 동작별 키 | `shortcuts.<동작>` | 원본 `KEY_ACTIONS`와 같음 |
| 북마크와 보관 자료 | 북마크·서명·임시 보관본 지우기, 크기 보기 | - | - |
| 정보와 라이선스 | 앱을 켤 때 새 판 확인 | `update.check` | 켬 |
| 정보와 라이선스 | 앱 버전과 라이선스(AGPL-3.0), 「새 판 확인」, 「불편한 점 보내기」, MuPDF(AGPL-3.0), 나눔고딕(OFL 1.1), AndroidX(Apache 2.0) 고지 | - | - |

- 화면에 나오지 않고 저장만 하는 값: 도구별 색 번호·굵기·투명도(`tools.<도구>`), 형광펜·지우개 방식, 글 상자 글자 크기(DESIGN 「앱 안에 두는 것」 설정 줄), 녹화 권한을 물은 설치(`record.askedIn`), 켤 때 마지막으로 새 판을 확인한 때(`update.checkedAt`), 「모든 파일에 대한 접근」을 물은 설치(`storage.askedIn`. 둘 다 처음 설치한 때를 적어, 백업에서 되살린 새 설치에서는 다시 물음), 폴더 트리에서 마지막으로 본 폴더와 차례(`files.folder`, `files.byDate`), 마지막에 고른 노트의 종류·크기·방향·주 시작(`note.kind`, `note.size`, `note.wide`, `note.mondayFirst`)
- 도구별 색·굵기·투명도는 열린 모든 문서가 `AppSettings.tools` 하나를 함께 봄. 문서마다 따로 읽어 두면 먼저 연 문서의 옛 값이 새 값을 덮어씀
- 항목은 DESIGN 설정 줄과 시안 S31~S32에 있는 것만 둠. 탭과 녹화, 새 판 확인, 불편한 점 보내기만 시안 뒤에 더함
- 「S펜으로만 그리기」와 「손가락으로도 그리기」는 하나를 켜면 다른 하나가 꺼지는 짝임(시안 S31 두 줄을 그대로 둠)
- 단축키 처음 값: 펜 P, 형광펜 H, 지우개 D, 지금 쪽 판서 지우기 C, 글 상자 T, 보기 Esc, 다음 쪽 `]`·↓·→·Page Down, 이전 쪽 `[`·↑·←·Page Up, 발표 모드 F·F4, 지워지는 펜 L, 빈 칠판 쪽 W(발표 모드에서만), 빈 쪽 추가 Insert, 화면 녹화 시작과 끝 R, 녹화 일시 정지와 다시 시작 K, 색 1~10은 숫자 1~0
- 바꿀 수 없는 키: Ctrl과 함께 누르는 키, Delete, 글을 쓰는 동안과 캡처·쪽 모드의 Esc
- 블루투스 자판 키는 `Modifier.onPreviewKeyEvent`로 문서 화면에서만 받음. 글 상자·찾기 칸에 글을 쓰는 동안은 받지 않음. 녹화 키만 앱 전체를 감싼 `RecordHost`가 `onKeyEvent`로 받음

## 오류, 진행 표시, 접근성, 문자열

### 오류 처리

- 엔진과 파일 계층은 예외를 밖으로 던지지 않고 `AppError` 봉인 클래스로 돌려줌. ViewModel이 화면 상태로 바꿈

| `AppError` | 언제 | 화면 |
| --- | --- | --- |
| `Lost` | 권한 사라짐, 파일 없음 | S25 |
| `NotPdf`, `Broken` | 열기 실패 | S25 |
| `WrongPassword` | 암호 틀림 | S24 칸 아래 |
| `Denied(permission)` | 권한이 막은 동작 | S27 스낵바 |
| `ReadOnly` | 쓸 수 없는 파일에 저장 | S23 → 사본 저장 |
| `ChangedOutside` | 바깥 변경 | 「바깥에서 바뀐 파일」 |
| `NoSpace` | 캐시 자리 모자람 | 창 「저장할 자리가 모자랍니다. n MB가 더 필요합니다」 |
| `SaveFailed(stage)` | 저장 실패 | 1·2단계: 스낵바 + 원래 파일 그대로임을 알림. 3단계: S19로 이어짐 |
| `Engine(message)` | 그 밖의 MuPDF 예외 | 스낵바 「문서를 처리하지 못했습니다」 + 로그 |

- 쪽 하나를 그리다 실패하면 그 쪽 자리에 회색 종이와 「이 쪽을 그리지 못했습니다」를 그리고 나머지 쪽은 계속 그림
- 메모리 부족(`OutOfMemoryError`, MuPDF 메모리 오류): 지금 필요하지 않은 그림을 다 버리고 한 번 다시 그림. 또 실패하면 그 배율의 타일을 포기하고 바탕 그림만 보임
- 로그: 디버그 빌드만 `Log.d`. 파일 이름, 암호, 메모 글은 로그에 남기지 않음

### 진행 표시

- 300ms 안에 끝나는 일은 아무것도 보이지 않음
- 300ms를 넘으면 위 막대 아래 얇은 진행 줄(`LinearProgressIndicator`)
- 1초를 넘을 것이 미리 아는 일(파일 크기가 50MB를 넘는 열기, 전체 저장, 크기 줄이기)은 처음부터 창(S21, S26, S33)과 취소 단추
- 진행 값은 바이트(읽은·쓴 바이트 / 전체)로 셈. 셀 수 없으면 움직이는 줄로 둠
- 취소는 「되돌릴 수 있는 단계」에서만 받음. 전체 저장의 3단계(원래 파일 바꾸기)에 들어가면 취소 단추를 흐리게 둠

### 접근성

- 아이콘 단추마다 `contentDescription`(문구는 시안 아이콘 이름: 「옆 칸」, 「찾기」, 「실행 취소」…)
- 누르는 자리는 최소 48dp(Material 3 기본). 도구 막대 단추도 같음
- 쪽 판: 쪽마다 의미 노드 하나(「12쪽, 전체 248쪽」). 쪽 글을 TalkBack에 읽히는 것은 1차에 넣지 않음(나중에 `StructuredText`로 가능)
- 글자 크기 설정(폰트 배율)을 따름. 배율 1.3까지 위 막대가 넘치지 않게 제목을 줄여 보여 줌
- 색으로만 알리지 않음: 저장 안 한 점 옆에 의미 문구, 읽기 전용은 꼬리표 글자

### 문자열 자원

- 기본 `res/values/strings.xml`이 한국어. 다른 언어 자원은 두지 않음
- 화면 문구는 시안 문구를 그대로 씀. 문구 키 이름은 화면 번호를 앞에 둠: `s18_unsaved_title`, `s23_readonly_banner`. 여러 화면이 함께 쓰는 문구(아이콘 단추 이름 등)는 `action_search`, `home_tab_recent`처럼 화면 번호 없이 둠
- 아이콘은 시안의 SVG 경로를 벡터 그림(`core/ui/src/main/res/drawable/ic_*.xml`)으로 옮겨 씀. `z` 뒤의 하위 경로는 절대 좌표(`M`)로 시작함(안드로이드 10이 상대 이동을 잘못 셈함. `IconsTest`가 지킴). Material 아이콘 라이브러리는 넣지 않음
- 수를 넣는 문구는 `getString(R.string.x, n)`. 한국어는 단수·복수 구분이 없어 `plurals`를 쓰지 않음
- 코드 안에 한국어 문자열을 두지 않음(로그 제외)

## 시험 계획

- 자동 빌드에서는 JVM 단위 시험만 돌림. 기기 시험은 `:engine:pdf`의 `androidTest`(돌린 쪽, 양식, 찾기, 지운 글이 파일에 남지 않는지)만 있고 손으로 돌림(`:engine:pdf:connectedDebugAndroidTest`). 아래 표의 나머지는 계획임
- 시험 파일: 개인 정보 없는 작은 PDF만 저장소에 둠. 큰 파일(500MB급)은 저장소에 넣지 않고 기기에 따로 둠
- 쪽이 많은 시험 PDF는 `python3 tools/make_test_pdf.py <쪽 수> <출력 파일>`로 만듦(파이썬 표준 라이브러리만 씀). 쪽마다 글자만 든 합성 파일이라 개인 정보와 저작권 문제가 없음(주인 결정 2026-12-19). 1000쪽이 약 2.9MB. 만든 파일은 저장소에 올리지 않음

### 단위 시험(JVM, `:core:model`·`:core:data`)

- 좁은 창과 큰 글자의 화면 배치는 `:core:ui`, `:feature:home`, `:feature:explorer`에서 Robolectric과 Compose 시험으로 봄(`SplitRowTest`, `HomeFrameTest`, `EntriesTest`)

| 대상 | 확인할 것 |
| --- | --- |
| `BarBoard` | 도구 막대가 붙는 가장자리, 화면 안으로 맞추기, 딸린 띠의 자리 |
| `PageGeometry` | 화면 px ↔ 쪽 pt 바꾸기, 회전한 쪽, 두 쪽 보기, 확대 단계 끊기 |
| `InkMath.smooth`·`erase` | 원본 `test/`의 같은 함수 시험을 Kotlin으로 옮겨 같은 결과가 나오는지 |
| `PendingSaves` | 덧붙이기, 통째 바꾸기, 확인 실패 때 되돌리기, 도중에 멈춘 저장 이어서 끝내기, 다른 앱이 바꾼 파일 건드리지 않기 |
| `SaveStream` | 원래 바이트는 읽기만 되고 덧붙일 바이트만 따로 받는지 |
| `Drafts`·`DocumentCommand` | 적은 차례, 한도, 한 줄로 바꾸고 되돌리기 |
| `History` 셈 | 단계 이름에서 메모·판서·쪽 수 세기, 실행 취소 뒤 새 바꿈에서 `savedAt = -1` |
| 파일 지문 | 2MB보다 작은 파일, 앞뒤가 겹치는 파일, 같은 내용 다른 이름 |
| 타일 캐시 | 바이트 상한을 넘으면 오래된 것부터 버림, `onTrimMemory` 단계별 버림, 필요한 그림을 한 번씩만 그리고 멈춤 |
| 명령 기록 | `Change` 전부를 JSON으로 쓰고 다시 읽어 같은지 |
| 설정 | DataStore 값 ↔ `Settings` 바꾸기, 처음 값 |
| `NotePage`·`NoteSheet` | 해를 넘는 주, 4~6주 달, 윤년, 제목과 파일 날짜, 모든 종류가 쪽 안에 그려지는지 |
| 노트의 PDF 내용(`:engine:pdf`) | 높이 뒤집기, 가운데 맞춤, 유니코드 표 |

- Room DAO와 DataStore는 Robolectric으로 JVM에서 돌림

### 기기 시험(에뮬레이터 또는 갤럭시 탭, `androidTest`)

| 대상 | 확인할 것 | 파일 |
| --- | --- | --- |
| 엔진 열기·그리기 | 쪽 수, 첫 쪽 그림의 한 점 색, 암호 문서, 깨진 문서 `wasRepaired` | 작은 PDF 6개 |
| 저장 실험 | 증분 저장 두세 번, 저장 뒤 실행 취소 후 다시 저장, 다른 PDF 앱 호환(맥 미리보기는 사람이 봄), 실패 뒤 L로 자르기 | 같음 |
| 명령 기록 되살리기 | 같은 기록을 두 번 다시 실행해 같은 파일이 나오는지(주석 번호 포함) | 같음 |
| 전체 저장 | 3단계 차례, 2단계 실패 때 원래 파일 그대로 | 같음 |
| SAF | 앱이 만든 문서 제공자 흉내로 읽기 전용·쓰기 가능·권한 사라짐 | 같음 |
| 화면 | 가짜 엔진을 넣은 Compose UI 시험으로 S1~S34 상태가 그려지는지, 회전 뒤 자리 유지 | 가짜 엔진 |

### 손으로 하는 기기 확인(갤럭시 탭 + S펜)

- S펜 지연(눈으로), 손바닥 올리고 쓰기, 옆 단추 지우개, 호버 포인터
- 500MB·1GB 파일: 첫 쪽까지 시간, 쪽 넘김, 확대, 메모리(안드로이드 스튜디오 프로파일러)
- 가로·세로 돌리기, 분할 화면, 어두운 모드, 글자 크기 1.3배
- 다른 앱 「열기」·「공유」로 받기(내 파일, 지메일, 카카오톡), 구글 드라이브 문서의 `rw` 동작

### 실행 규칙

- 자동 빌드(GitHub Actions)의 형식 검사, lint, 단위 시험은 push와 Pull Request 때 돎
- 웹 화면의 스크립트(`assets/web`)는 `feature/document/src/test/js`의 시험을 Node로 돌림. 브라우저 없이 쓰는 만큼만 흉내 냄
- 로컬 시험, 에뮬레이터, 기기 확인은 무엇을 어디까지 볼지 적어 주인 승인을 받고 1번 돌림

## 기능별로 정한 것

- 코드만 보아서는 알기 어려운 결정과 그 까닭, 한계를 기능별로 모음. 화면 규칙은 `DESIGN.md`에 있음

### 엔진과 쪽 판

- 열기 실패 가르기: MuPDF가 못 연 파일은 앞 1024바이트에 `%PDF-`가 있으면 `Broken`, 없으면 `NotPdf`, 앞을 읽지 못하면 `Lost`
- MuPDF는 xref가 깨진 파일을 열면서 스스로 고침. 고쳐서 연 문서(`OpenDocument.repaired`)는 먼저 묻고, 증분 저장을 하지 않음. 뒤늦게 고치지 않도록 열 때 모든 객체를 읽어 둠. 그래도 뒤에 다시 만들었으면 저장하지 않음(`checkKept`)
- 엔진은 받은 설명자를 `dup()`해 쓰고 문서를 닫을 때 복제본만 닫음. 암호를 물은 뒤 같은 설명자로 다시 열 수 있음
- 그리기를 취소하면 `Cookie.abort()`가 취소를 건 스레드(대개 메인)에서 불림. 「화면 스레드는 MuPDF 객체를 만지지 않음」의 예외임
- 엔진 스레드 앞에 우선순위 큐를 두지 않음. 쪽 크기 읽기는 50쪽마다, 찾기와 작은 쪽은 한 쪽마다 끊어 보이는 쪽 그리기가 오래 기다리지 않게 함
- 끌기와 확대는 `detectTransformGestures` 대신 같은 계산 함수로 직접 짠 고리를 씀. 손을 뗀 때와 손가락 속도를 알아야 관성 스크롤과 타일 배율을 정할 수 있음
- `RenderCache`는 `android.util.LruCache` 대신 직접 만듦. JVM 단위 시험에서 쓸 수 있고, 방금 넣은 그림은 상한을 넘어도 버리지 않음
- 파일 메타데이터는 `query(uri, null, …)`로 모든 열을 받아 읽음. 문서 제공자가 아닌 곳은 모르는 열 이름을 받지 않을 수 있음. `COLUMN_FLAGS`가 없으면 읽기 전용으로 봄
- `SEND` 인텐트 필터에 `CATEGORY_DEFAULT`가 있어야 다른 앱의 암시적 인텐트를 받음
- 암호는 `CharArray`가 아니라 `String`으로 넘김. MuPDF 자바 묶음이 `String`을 받음. 입력 칸의 글은 회전 때 저장하지 않고 비움
- lint `UseKtx` 경고는 `core-ktx`를 더하지 않으려고 그대로 둠
- 단위 시험은 `robolectric.properties`의 `sdk=36`으로 돌림

### 앱 DB

- 파일 `lecture-studio.db`, 판 번호 2. 표는 `recent`, `pending_saves`, `drafts`, `bookmarks`. 서명은 백업하지 않는 `signatures.db`에 따로 둠
- Room 스키마 내보내기는 끔(`exportSchema = false`). 표를 바꾸면 판 번호를 올리고 `Migration`(판 2는 `SecondVersion`)을 넣고 `AppDatabaseTest`에서 옛 표를 만들어 옮겨 봄. 판 2는 서명을 `signatures.db`로 옮기고, `drafts`에 이름과 URI를, `pending_saves`에 원래 파일의 지문을 더함
- 읽거나 쓰지 못하면(공간 부족, 깨진 DB) 앱을 끄지 않고 못 한 것으로 봄(`Records.kt`). 임시 보관과 북마크는 적지 못했음을 알리고, 최근 목록은 건너뜀

### 같은 파일 저장

- 같은 문서에 두 번째 증분 저장과 저장 전으로 실행 취소는 확인하지 못한 동작임. 여기에 기대지 않게 저장 뒤 문서를 다시 엶
- `PdfJournal`·`Change`·`History`는 `PdfAnnotator`·`AnnotCommand`·`EditHistory`로 만듦. `AnnotCommand`는 `DocumentCommand`라 임시 보관에 그대로 적힘
- 저장하면 문서를 다시 열므로 실행 취소 기록은 저장할 때 비워짐. 「메모·펜」 모드와 고른 도구, 복사한 판서는 이어 씀

### 메모 도구

- 글 고르기(주인 결정): 도구 막대와 길게 누르기 도구 판에 「글 고르기」 단추를 둠. 도구로 고르면 S펜으로 끌거나 낱말을 누르고, 판에서 누르면 그 자리의 낱말을 바로 고름. 길게 누르면 도구 판이 뜨는 것은 그대로임
- 글 상자 글꼴(주인 결정): 글꼴 이름만 적음. 다른 PDF 앱에서 같은 모양이 아니라 읽히는 것까지만 바람
- 복사·잘라내기는 판서, 글 상자, 그림만 됨. 저장하면 문서를 다시 열어 그림 번호가 바뀌므로 복사한 그림은 이어 쓰지 않음
- 넣은 그림은 명령 기록에 함께 적음(Base64). 따로 사본 파일을 두지 않음

### 옆 칸, 찾기, 보기

- 100%의 크기: PC판처럼 72pt를 96 CSS px로 보고 1 CSS px를 1dp로 침. 1pt = 96/72dp
- 넓은 문서: 처음 여는 문서에서 쪽 크기를 읽는 동안만 판단. 사용자가 먼저 움직이면 그대로 둠. 연속과 두 쪽 보기에만 씀
- 화면 크기가 바뀔 때: 쪽 맞춤과 100%는 새 크기에 다시 맞춤. 화면 자판이 올라와 쪽에 글을 쓰는 동안은 예외
- 찾기: `SearchSession`이 엔진에 한 쪽씩 넘기므로 쪽 사이에 그리기와 판서가 끼어듦. 우선순위 큐는 넣지 않음. 저장하면 막대가 닫힘
- 찾기 단축키: 넣지 않음. 단축키 표에 없음
- 주석 목록: 탭이 보이는 동안 한 쪽씩 읽고, 바뀐 쪽만 다시 읽음. 점은 담아 두지 않고 획 수와 자리, 글 100자만 둠
- 북마크: 기본 키는 지문과 쪽. 이름은 그 쪽이 든 장의 제목이고 길게 눌러 바꿈. 쓰던 이름은 `DocumentViewModel`에 두어 화면을 돌려도 남음(서명 창에 쓰던 선은 `InkSession`). 저장해서 지문이 바뀌면 옮기고, 다른 이름으로 저장하면 새 파일에도 복사
- 첫 화면 북마크 탭: 최근에 연 문서 차례로 묶고, 누르면 그 쪽에서 엶
- 「더 보기」: 쪽 보기 방식 3개와 폭 맞춤·쪽 맞춤만 둠.
- 읽기 테마: 앱 설정 `readTheme`에 두고 모든 문서에 씀. 쪽 그림만 바꾸므로 긋는 중인 선과 쓰는 중인 글 상자는 원래 색으로 보임
- 링크: 「보기」에서만 따라감. 양식 칸과 주석이 먼저이고, 고른 주석을 놓으려고 누른 것은 따라가지 않음
- 링크 주소: PC판처럼 문서 안의 자리와 `http`·`https`·`mailto`만 따라감. 웹과 메일은 묻지 않고 다른 앱으로 엶

### 쪽 정리의 규칙

- 끼워 넣는 PDF의 주석: 판서·메모·강조·글 상자·도형·그림·웹 링크는 함께 옮김. 양식 칸과 그 PDF 안쪽 링크는 뺌(주인 결정 2026-12-23). 뺀 것이 있으면 알림
- 같은 문서 안 옮기기(끌기, 잘라내기·붙여넣기): 쪽 객체를 그대로 옮겨 양식 칸과 안쪽 링크까지 남음
- 저장할 자리나 넣을 PDF를 고르는 동안 앱이 다시 켜지면 고른 쪽과 넣을 자리를 잊으므로, 저장 창이 만든 빈 파일을 지우고 다시 하라고 알림
- 추출: 판서·메모는 남고, MuPDF가 양식 칸과 빠진 쪽으로 가는 링크를 지움. 그런 것이 있으면 알림
- 끼워 넣는 PDF의 권한: 글 복사를 막아 둔 문서는 소유자 암호를 물음(원본 주인 결정 2026-12-18)
- 끼워 넣는 PDF의 암호: 임시 보관 기록에 적지 않음. 열 때 암호가 필요한 PDF를 넣으면 그 뒤로 임시 보관을 멈추고 알림
- 끼워 넣는 PDF의 사본: `drafts/<이름>/`에 두고 저장하거나 변경을 버리면 지움
- 쪽의 번호표(`OpenDocument.pageId`): 연 파일에 있던 쪽은 그때 번호, 뒤에 넣은 쪽은 음수. 고른 쪽, 북마크, 보던 자리, 작은 쪽 그림이 이 번호로 쪽을 따라감
- 화면 맞추기: 쪽이 바뀔 때마다 `PageCanvasState`·`InkSession`·`SearchSession`을 새로 만듦. 도구, 보기 방식, 복사한 판서는 이어 씀
- 판서와 메모: 쪽 객체에 붙어 있어 쪽과 함께 옮겨지고 지워짐
- 목차와 문서 안 링크: 쪽 객체를 가리켜 옮긴 쪽을 따라감. 지운 쪽으로 가던 것은 갈 곳을 지우고, 목차는 다시 읽음
- 북마크: 화면에서는 쪽을 따라가고 앱 DB에는 저장할 때 새 번호로 적음. 저장하지 않으면 파일의 번호 그대로임. 새로 넣은 쪽의 북마크는 저장하기 전에 앱이 꺼지면 사라짐
- 읽던 자리: 보던 쪽을 따라감. 그 쪽을 지웠으면 같은 번호 자리의 쪽 위끝. 앱에 적을 때는 파일의 쪽 번호로 바꿔 적음
- 찾기: 찾은 곳이 옛 쪽 번호라 찾기를 닫음
- 모든 쪽 삭제: 거부하고 알림
- 되살리기가 도중에 막히면: 기록을 되살린 줄까지만 남기고 끼워 넣은 PDF의 사본은 지우지 않음
- 작은 쪽 캐시: 문서 화면 수명 그대로 두고 옆 칸과 쪽 모드가 함께 씀. ViewModel로 옮기지 않음
- 「쪽 넣기」 단추의 자리: 고른 쪽 바로 뒤, 고른 쪽이 없으면 맨 끝
- 단축키: 쪽 모드에서 Ctrl+Z·Y·X·V, Delete, Esc, Insert. 「보기」와 「메모·펜」에서 Insert는 지금 쪽 뒤에 빈 쪽을 넣고 그 쪽으로 감

### 암호, 인쇄, 발표

- 권한이 막은 도구: 「메모·펜」 단추와 메뉴에 자물쇠를 붙이고, 누르면 까닭과 「소유자 암호로 풀기」를 알림. 막힌 문서에서는 「메모·펜」 모드에 들어가지 않음
- 권한 제한 띠: 닫으면 문서를 다시 열 때까지 숨김
- 인쇄 범위의 「고른 쪽」: 「1-3, 5」처럼 적음
- 다른 이름으로 저장(S19): 암호를 그대로 두거나, 새로 걸거나, 없앰

### 설정과 마무리

- 암호 칸: Compose Foundation 1.13.1이 접근성 정보의 `editableText`에 가리기 전 글을 실음. `maskedPassword`가 점으로 덮어씀. 자동 완성에 넘기는 값은 라이브러리가 민감 정보로 표시하므로 그대로 둠
- 입력 창: 기본 창은 화면 자판이 떠도 높이가 줄지 않음. 글을 받는 창은 `InputDialog`로 자판 위 자리에 맞추고 내용을 스크롤함. 쓰던 글을 잃지 않게 바깥을 눌러도 닫히지 않음
- 처음 쪽 보기 방식: 문서를 새로 열 때마다 씀. 처음 여는 넓은 문서를 한 쪽씩 여는 규칙이 먼저임(연속과 두 쪽 보기에만)
- 굵기 프리셋: 도구마다 네 개. 앞뒤 굵기 사이의 정수에서 고름. 가장 굵은 값은 펜·지워지는 펜 20pt, 형광펜 40pt, 지우개 60pt
- 색 목록: 목록마다 1~10개, 같은 색은 한 번만. 글 상자·도형·지워지는 펜은 펜 색 목록을 씀
- 색이나 굵기를 바꾸면 도구에 골라 둔 값도 같은 색을 따라가거나 같은 자리의 값으로 바뀜
- 도구 값 기억하기를 끄면 앱을 켤 때 처음 값으로 돌림. 앱이 켜져 있는 동안은 고른 값을 지킴
- 임시 보관을 끄면 지금 열린 문서의 기록을 지움. 다시 켜면 그 문서는 다음에 저장한 뒤부터 보관함. 다른 문서의 보관본은 지울 때까지 남음
- 임시 보관본 모두 지우기는 지금 열린 문서의 것을 남김. 저장하지 않은 변경을 잃지 않게 하려는 것
- 단축키 하나는 한 동작에만 줌. 이미 쓰는 키를 누르면 어느 동작인지 알리고 다시 기다림
- 공유: 저장한 파일을 그대로 보냄. 저장하지 않은 변경이 있으면 빠진다고 알리고 「취소」와 「그대로 공유」에서 고름
- 문서 닫기: 뒤로 가기와 같이 저장하지 않은 변경 알림(S18)을 거침
- 아이콘: PC판과 같은 종이·형광펜·연필 그림
- 라이선스 고지: 이름·판·라이선스는 의존성 POM과 글꼴 파일에서 읽음. `libs.versions.toml`을 고치면 `AboutItems.kt`의 `PARTS`도 함께 고침. Ink 네이티브 라이브러리 안에 든 것은 확인하지 못함

### md

- 찾기: 웹뷰의 글 찾기(`findAllAsync`)를 씀. 찾은 곳의 색은 웹뷰가 정함
- 두 손가락: 스크롤만 함. 글자 크기는 「더 보기」에서 70~200%로 바꿈
- 본문 폭과 글자 크기: 문서마다가 아니라 앱 전체에 하나. 읽기 테마는 PDF와 함께 씀
- 지워지는 펜: 발표 모드가 없으므로 도구 막대에 바로 둠. 펜 색과 굵기, 투명도는 PDF의 도구 값을 함께 씀
- md에 두지 않은 것: 북마크, 발표 모드, 인쇄, 바깥에서 바뀐 파일 알림, 최근 카드의 작은 그림
- 글: UTF-8만 읽고 20MB까지 엶
- 자판: 쪽을 넘기는 키는 한 화면씩 움직임
- 다른 앱이 형식을 모르는 파일로 넘겨도 이름이 `.md`·`.markdown`이면 md로 엶
- 웹뷰의 그리는 프로세스가 죽으면 글을 다시 열고, 판서가 사라졌음을 알림

### ipynb

- 긴 출력: 접거나 줄이지 않고 다 보임. PC판과 Hossam MD Viewer가 그렇게 함
- 코드 셀의 번호: 코드 앞에 실행 번호 `[3]`. 실행하지 않은 셀은 `[ ]`. 줄 번호는 PC판의 처음 값처럼 보이지 않음
- nbformat 3 이하: 바꾸어 보이지 않고, Jupyter에서 다시 저장하라고 알림
- 이름에 `.ipynb`가 없고 형식이 `application/json`인 파일: 노트북으로 열어 보고, 아니면 까닭을 알림
- 어두운 테마의 터미널 색: 흰색을 섞어 밝게 함. 밝은 테마와 PDF는 PC판의 색 그대로임

### html

- Slidev 알아보기: PC판처럼 문서의 `<meta property="slidev:version">`을 봄
- 쪽 넘김: 오른쪽 아래 이전·다음 단추와 쪽 번호. PDF의 쪽 번호와 같은 자리. 빌드한 덱은 전체 쪽 수를 알려 주지 않으면 지금 쪽만 보임
- 쪽 넘기는 길: Slidev의 `nav`, 없으면 Slidev의 단추, 그것도 없으면 화살표 글쇠(PC판과 같음)
- Slidev의 판서: 쪽마다 따로 두고 쪽으로 돌아오면 다시 보임. 되돌리기도 쪽마다 따로임. PC판은 쪽을 넘기면 지움
- 판서 크기: 슬라이드의 폭을 따라 함께 커지고 작아짐. 일반 html은 px 그대로임
- 다른 앱의 공유는 html 파일 하나만 보냄. 옆 파일은 빠짐
- 웹뷰가 두 번째 죽으면 다시 열지 않고 열 수 없음을 알림. 같은 문서가 되풀이해 죽는 일을 막음
- 자판: 쪽을 넘기는 키는 Slidev의 쪽을 넘기고, 일반 html은 한 화면씩 움직임. 문서의 입력 칸에 쓰는 동안에는 단축키를 받지 않음

### 여러 문서와 녹화

- 탭에서 정한 것
  - 탭 줄: 열린 문서가 둘 이상일 때 위 막대 맨 위에 둠. 발표 모드에서는 막대째 숨김
  - 뒤로 가기: 탭을 쓰거나 탭이 여럿이면 문서를 닫지 않고 첫 화면으로 감. 첫 화면의 「열린 문서」 줄로 돌아옴
  - 첫 화면에서 뒤로 가기: 열린 문서가 있으면 앱을 끝내지 않고 뒤로 보냄
  - 설정을 꺼도 이미 열린 탭은 닫지 않음
- 영상 녹화에서 정한 것
  - 담는 것(주인 지시 2026-12-24): 문서 영역만. 도구 막대, 쪽 번호, 상태 막대, 메뉴와 창은 들어가지 않음. 펜 커서와 지우개 자국은 필기의 일부로 보고 남김
  - 화질: 녹화를 시작할 때의 문서 비율로 긴 변 1920(16:9면 1920×1080), 초당 30장, 8Mbps, H.264. 기기가 받지 못하면 긴 변 1280. 에뮬레이터는 A4 비율의 1920×1356을 받지 못해 1280×904로 저장됨
  - 문서 비율: PDF는 보던 쪽, md·ipynb·html은 막대를 뺀 화면, Slidev는 16:9. 0.4~2.5를 넘으면 그 값으로 맞춤
  - 다른 앱이나 홈으로 나가거나 화면이 꺼지면(주인 지시 2026-12-24): 영상과 소리를 함께 멈추고, 돌아와 문서가 다시 그려진 뒤 이어 감. 손으로 멈춘 것은 돌아와도 그대로 멈춰 있음
  - 소리: AAC 48kHz 스테레오 192kbps. 마이크 100%, 기기 소리 70%로 섞음(PC판의 권장 크기). 둘 다 처음 값 켬
  - 기기 소리도 안드로이드가 마이크 권한을 요구함. 거절하면 소리 없이 녹화함
  - 화면 고르기: 안드로이드 14부터 있는 「앱 하나만」은 막고 전체 화면만 고르게 함
  - 공간: 1GB가 남지 않으면 시작하지 않고, 녹화 중 500MB 아래로 내려가면 저장하고 끝냄
  - 길이: 파일 3.9GB에서 저장하고 끝냄. `MediaMuxer`의 MP4가 4GB를 넘지 못함
  - 돌리기와 비율이 다른 쪽: 영상의 크기는 시작할 때 그대로임. 그 안에 맞추고 남는 곳은 검은색
  - 최근 앱에서 지우면 그때까지 저장함
  - 파일 이름(주인 지시 2026-12-23): `2026-12-23 16;30;05ㅣlecture.mp4`. 카운트다운이 끝나 녹화가 시작된 때의 현지 시각과, 녹화 시작을 누를 때 보이던 문서의 확장자를 뺀 이름. 파일은 미리 만들어 두고 다 쓴 뒤 이 이름으로 바꿈. 받지 않는 글자는 `_`, 긴 이름은 문서 이름만 줄임, 겹치면 `(2)`
  - 단추: 문서 화면의 위 막대, 문서의 「더 보기」(글 항목), 전체 페이지 모드의 단추 줄, 발표 모드의 도구 막대. 문서가 없는 첫 화면과 설정 화면에는 없음. 녹화 중이면 첫 화면에도 보임
  - 한계: 앱이 강제로 죽으면 그 녹화는 남지 않음, 소음을 줄이지 않음, 다른 앱의 알림이 문서 위까지 내려오면 앱이 알 수 없어 찍힐 수 있음(막대를 위에 두어 줄임. 시작 창에서 방해 금지를 권함)

### 강의

- 판서: 재생하는 동안과 멈춘 동안 모두 됨(PC판과 같음). 그은 쪽에 남고 저장하지 않으며 영상에 들어가지 않음. 지워지는 펜, 확대, 화면 녹화는 두지 않음
- 재생을 멈추는 때: 홈이나 다른 앱, 다른 탭으로 감, 전화나 다른 앱의 소리. 화면을 돌리거나 창 크기를 바꿀 때는 이어 감
- 필통은 재생을 시작하면 내려감. 올라와 있으면 그림의 아래와 자막을 가리기 때문임
- 오류가 하나라도 있으면 재생하지도 만들지도 않고 문제를 모두 보임. 경고는 재생 막대에 수를 보이고 누르면 읽음
- 영상 만들기를 누르면 원본을 다시 읽어 검사함. 저장 공간 1GB가 남지 않으면 시작하지 않고, 만드는 중 500MB 아래로 내려가거나 파일이 3.9GB를 넘으면 그만두고 지움
- 이름은 강의의 제목. 영상이나 자막이 이미 있으면 `(2)`부터 붙이고 둘의 번호를 같게 함
- 다 만들면 앱 안의 판과 알림으로 알림. 화면 녹화 중에는 문서를 덮지 않게 판을 숨김
- mp3: PC판과 같이 파일의 정보 칸(LAME, ffmpeg)을 보고 덧댄 앞뒤의 빈 소리를 뺌. 시험 강의의 mp3에서 두 판의 장 수와 소리의 시각이 같음. PC판은 정보 칸이 없는 mp3와 ffmpeg이 정보를 짧게 적은 24kHz mp3에서 앞에 약 12~24ms가 남음(`desktop/docs/FEATURES.md`). 이런 mp3는 Android판에서 재지 않았으므로 시각을 꼭 맞출 때는 wav를 씀

### 한 페이지씩 보기와 도구 막대

- 쪽보기: 고른 쪽이 있는 동안이 선택 모드라 상태를 따로 두지 않음. 처음 고르는 길게 누르기로 바로 끌면 순서만 바꾸고 고르기는 놓음. 뒤로 가기는 고른 것을 먼저 놓음. 옆 칸의 작은 쪽은 누르면 이동, 길게 누르면 쪽 메뉴
- PDF 넘기는 방향
  - `PageLayout.SINGLE`이 가로, `SINGLE_VERTICAL`이 세로임
  - 「더 보기」에서 바꾼 것도 설정에 저장해 설정이 하나임. 열려 있는 다른 탭은 그대로 둠
  - 한 페이지씩 볼 때의 확대는 쪽 맞춤(`KeptZoom.PAGE`)이고 쪽마다 다시 맞춤. 두 손가락을 뗄 때 쪽 맞춤의 1.05배 안이면 쪽 맞춤으로 돌아감
  - 넓은 문서도 한 페이지씩 볼 때는 쪽 맞춤으로 엶. 넓은 문서의 100% 규칙은 설정이 연속이나 두 쪽일 때만 씀(`PageCanvasState.relayout`)
  - 기억하는 읽던 자리에는 쪽 맞춤 배율 대신 1을 적어, 연속 보기로 바꾼 뒤 작게 열리지 않게 함
  - 바탕 그림: 한 페이지씩 볼 때는 폭 맞춤의 0.5배를 넘으면 폭 맞춤 크기로 그림. 반 크기를 늘리면 흐림
  - 쪽이 넘어가면 앞 쪽에서 쓰던 글을 넣고 고른 것을 놓음. 긋는 도중에 자판으로 넘기면 획은 넘기기 전까지만 남음
  - 손가락으로 그리는 동안에는 두 손가락으로 밀어 쪽을 넘김
- 전체 페이지 모드: 문서 화면의 `rememberSaveable` 값. 단추는 가로 화면이면 오른쪽 옆에 세로로, 세로 화면이면 상태 표시줄 아래 한 줄로 두어 문서를 가리지 않음. 띠와 스낵바는 그대로 보이고, 웹뷰 문서는 「판서는 저장 안 됨」을 단추 옆에 둠
- 옮기는 도구 막대
  - 자리 셈은 `:core:model`의 `BarBoard`, 화면은 `ToolBoard`. PDF와 웹뷰 문서가 함께 씀. 발표 모드의 막대는 그대로임
  - 가장자리에서 40dp 안에 놓으면 붙음. 띄운 자리는 손잡이의 화면 대비 비율로 저장해 화면을 돌려도 안에 있음
  - 고른 것 막대, 고른 글 메뉴, 쪽 번호, 알림은 붙은 막대를 비킴. 띄운 막대는 비키지 않음
- 찾기 막대가 열려 있으면 PDF 판을 그 아래로 내림. 쪽을 화면에 맞추면 찾은 곳을 밀어 내릴 수 없기 때문임

### 쪽 넘기기와 폴더 트리

- 쪽 넘기는 움직임(한 페이지씩, 가로와 세로)
  - `PageCanvasState`가 지금 쪽의 제자리(`resting`)와 밀린 정도(`Slide`)를 따로 둠. 읽던 자리와 저장은 제자리만 봄
  - 겹치는 층은 `view`(밀린 것을 더한 자리)를 읽어 쪽과 함께 움직임. 판서와 찾은 곳은 `views`로 옆 쪽의 것도 그림
  - 손을 떼면 쪽 번호는 바로 바뀌고 그림만 이어서 움직임. 화면의 1/5을 넘게 밀었거나 초마다 400dp보다 빨리 튕기면 한 쪽 넘어가고, 아니면 되돌아옴
  - 처음과 마지막 쪽에서는 화면의 1/8 안에서만 밀림
  - 확대한 쪽은 가장자리에 닿은 채 밀기 시작할 때만 넘어감
  - 자판과 단추도 같은 움직임. 자판을 누르고 있으면 움직임 없이 넘어감. 목차, 쪽 번호, 찾기는 바로 감
  - 손가락으로 그리는 동안의 두 손가락 넘기기는 손을 뗀 뒤에만 움직임
  - 움직이는 중에 펜을 대면 바로 제자리로 감. 시스템의 「애니메이션 삭제」가 켜져 있으면 손가락을 따라오는 것까지 뺌
  - 한 페이지씩 볼 때는 앞뒤 두 쪽까지 바탕 그림을 미리 그림. 캐시 상한을 넘으면 먼 쪽부터 뺌
- 폴더 트리(`:feature:explorer`)
  - 뿌리: 다운로드, 문서, 내장 저장공간, SD 카드와 USB(꽂혀 있을 때). 같은 폴더가 두 뿌리에 있으면 고른 뿌리 아래에 표시함
  - 가로는 트리가 늘 보이고 세로는 위 막대의 단추로 열고 닫음. 지금 폴더의 위 폴더는 저절로 펼침
  - 오른쪽: 폴더 먼저, 이름순(숫자는 크기로 견줌)이나 날짜순(새것부터). 앱이 여는 확장자만 보임
  - 뒤로 가기는 위 폴더가 아니라 앞 화면으로 감. 위 폴더는 자리 줄과 「위 폴더로」 단추로 감. 세로에서 트리가 열려 있으면 트리부터 닫음
  - 볼륨 맨 위의 `Android` 폴더는 통째로 뺌. `Android/media`에 파일을 두는 앱의 것은 「다른 위치에서 열기」로 엶
  - 목록은 IO 스레드에서 읽고 다른 폴더로 가면 멈춤. 읽지 못하면 까닭을 보임. 마지막으로 본 폴더에서 다시 시작함

### 저장한 뒤의 도구

- 사본이나 다른 이름으로 저장해도 떠나는 저장이 아니면 `DocumentViewModel`이 주소만 새 파일로 바꾸고 문서를 다시 엶. 탭은 `OpenTabs.move`로 따라감. 모드, 도구, 보던 쪽, 확대, 보기 방식이 남음
- 다른 이름으로 저장하며 열기 암호를 걸어도 다시 묻지 않고 이어서 보임
- 도구 값은 열린 모든 문서가 하나를 함께 봄(`AppSettings.tools`). 문서마다 들고 있으면 먼저 연 문서가 다른 펜의 새 값을 옛 값으로 덮어씀

### 노트와 펜의 까닭

- 탭이 가득 찼으면 「새 노트」 창을 띄우지 않고 까닭을 알림. 만든 뒤에 열지 못하면 파일만 남기 때문임
- 앱이 만든 노트와 플래너 쪽은 읽기 테마를 따르지 않음. 테마가 앱 전체에 하나라 「어둡게」에서 새 노트가 검게 보였음. 쪽마다 정하므로 다른 PDF에 넣은 노트 쪽도 같음
- 쪽마다 폭이 다른 PDF의 가로 위치는 보는 쪽의 폭으로 맞춤(`PageGeometry.clamp`). 가장 넓은 쪽에 맞추면 좁은 쪽이 옆으로 밀림
- 볼펜과 사인펜으로 급하게 꺾으면 긋는 동안 꺾인 곳이 둥글다가 손을 떼면 끝까지 채워짐(약 6px). Ink가 긋는 동안 선을 따로 다듬기 때문임

### 화면 모양

- 값: `:core:model`의 `Look`(LINE, STAGE, CASE). `Settings.look`과 모양마다의 막대 자리 `Settings.bars`
- 색과 모서리: `HossamTheme(look)`이 모양마다의 색표를 넣고 `LocalLook`으로 지금 모양을 알림. 필통의 테이프·물방울·필통 그림은 `:core:ui`의 `Case.kt`
- 문서 화면
  - PDF와 웹뷰 문서가 저마다 `ToolKit`(도구, 색, 실행 취소)과 `DocumentBars`(이름, 저장, 찾기, 더 보기)를 만들고, `look/`의 `LineLook`·`StageLook`·`CaseLook`이 놓음. 문서의 상태는 ViewModel에 있어 모양을 바꿔도 남음
  - 겹쳐 뜬 것은 `Floats`에 자기 자리를 알리고, `Floats.room()`이 `PageRoom`으로 묶어 `PageGeometry`가 쪽의 여백과 더 밀 수 있는 폭을 셈함
  - md와 ipynb는 그만큼 글의 위아래를 비우고(`makeRoom`), html은 웹뷰를 줄임
  - 그리는 동안의 무대 도구는 흐려지고 누르는 자리를 화면 밖으로 옮겨 아래 문서가 받게 함(`Modifier.yields`)
- 첫 화면: 메뉴 자리는 `HomeFrame`, 최근 문서는 `RecentList`가 모양을 나눔. 누르기, 체크, ⋮ 메뉴는 `RecentTarget` 하나를 함께 씀
- 작은 그림: 문서를 닫을 때만이 아니라 화면이 뒤로 갈 때도 씀. 탭이 켜져 있으면 첫 화면으로 가도 문서가 닫히지 않기 때문임. 폭은 640px. 열 때 암호를 묻는 문서는 그림을 두지 않고 있던 것도 지움
- 형광펜 지우기
  - `AnnotCommand.Erase.marks`가 참이면 고칠 수 있고 보이는 `Highlight`도 지움
  - 「지나간 부분」은 쪽의 글자마다의 모서리로 닿은 글자를 가려 줄을 나눔(`MarkMath`). 글자를 모르는 줄은 통째로 지움

## 주인이 정한 값

| 항목 | 정한 값 |
| --- | --- |
| 임시 보관 방식 | 명령 기록 다시 실행. 넣은 그림과 끼워 넣은 PDF는 사본을 둠(「임시 보관: 명령 기록」) |
| 앱 ID | `kr.hossam.lecturestudio.android` |
| 그림 넣기 때 큰 사진 줄이기 | 긴 변 2048px |
| 임시 보관 폴더 한도 | 문서마다 200MB |
| 바깥에서 바뀐 파일 창(시안에 없음) | 「다른 이름으로 저장」·「취소」 두 단추 |
| 첫 화면 위 막대의 메뉴·찾기 단추 | 메뉴는 탐색 막대 펼치기, 찾기는 최근 목록에서 이름 찾기 |
| 서명과 배포 | 정식 키는 저장소 밖에 두고 로컬에서 서명함. 배포는 GitHub 릴리스 APK |
| S20 설명 문구 | 저장하면 실행 취소 기록이 비워지므로 「저장 전으로 실행 취소할 수 없음」 |

## 확인하지 못한 것

- 새 이름의 앱(0.1.0)은 에뮬레이터에서만 켜 봄(본 것은 `README.md` 「확인한 것과 확인하지 못한 것」). 실제 태블릿에서는 켜 보지 않음
- 엔진과 파일
  - 증분 저장 두 번째부터 맞게 덧붙는지, 명령 기록 다시 실행이 같은 객체 번호를 내는지
  - 파이프로 오는 설명자(클라우드 문서 제공자 일부)에서 자리를 정해 읽기(`pread`)가 되는지. 안 되면 `Lost`로 나옴
  - 500MB·1GB 파일의 첫 쪽까지 시간과 메모리, 1000쪽 문서의 메모리, 캐시 상한 처음 값이 맞는지
  - 「쪽에 굳혀 저장」과 크기 줄이기에서 사본으로 옮기는 일이 1GB 파일에서 쓰는 메모리
  - 저장소의 장치·inode가 다르게 나오는 큰 파일을 열기 전에 내용을 견주는 시간
- S펜: 실제 기기의 지연과 손바닥 무시, 옆 단추가 `BUTTON_STYLUS_PRIMARY`로 오는지, 호버 포인터, 결과 필압의 느낌, 저지연 화면 둘을 겹친 메모리
- 다른 PDF 앱: 한글 글 상자, 줄인 글꼴, 펜 종류의 외형, 암호를 걸고 푼 파일이 pypdf와 macOS Quartz 밖에서도 읽히는지
- 웹뷰 문서
  - 웹뷰가 메시지 통로를 맨 위 화면에만 넘기는지. 틀 안 문서에 `window.native`가 없고 부모 화면을 읽지 못하는 것까지만 앞서 확인함
  - 해시 방식 Slidev가 `/3#/3` 주소에서 그 쪽으로 시작하는지, 404 답이 문서가 된 틀
  - 판서가 있는 블록이 쪽 경계에 걸릴 때의 쪽 나눔, 내보낸 그림의 선명도
- 녹화: 실제 소리, 긴 변 1920 영상, 소리와 화면이 어긋나는 정도, 기기마다 코덱이 받는 크기, 오래 녹화할 때의 발열
- 강의 파일: 태블릿의 웹뷰로 그린 화면(그리는 시간, 메모리), 안드로이드 10~14의 가상 화면, 실제로 들리는 소리와 그림의 어긋남, 태블릿의 압축기가 그림을 받는 방식과 걸리는 시간, 안드로이드 14 이하의 서비스, 안드로이드 15부터 있는 하루 시간 제한에 닿았을 때, 안드로이드 10의 자막 저장 자리
- 수업 저장: 실제로 녹음한 소리와 판서의 어긋남, 수업 중에 온 전화, 유선·USB 마이크를 꽂고 뺄 때, 한 시간 넘는 수업의 발열과 마무리 시간, 제조사의 절전 기능이 녹음을 멈추는지, 안드로이드 10의 저장, 실제 백업에서 빠지는 것
- 탭: 앱이 죽은 뒤 되살리기, 탭 10개의 메모리
- 새 판 확인과 설치: 에뮬레이터에서 임시 키로 서명한 두 판과 로컬 서버로 확인, 받기, 설치를 봄(2026-12-26). 릴리스가 아직 없어 실제 GitHub와 태블릿에서는 보지 못함
- 불편한 점 보내기: 실제 GitHub 로그인과 새 저장소의 이슈 등록, Android Keystore, 브라우저에 오래 다녀올 때 시스템이 앱의 연결을 막는지
- Material 3 adaptive, Lifecycle, DataStore의 최소 SDK(29보다 높지는 않을 것임, 추정), 플레이 콘솔에서 휴대폰을 빼는 방법

### 다루지 않는 것

- 동영상 찾아가기(범위 요청)와 UTF-16 문서
- 내려받기 폴더 바로 아래 문서의 폴더 고르기. 안드로이드 11부터 시스템 창에서 내려받기 폴더와 저장소 맨 위를 고를 수 없음

## 출처

- 확인한 날은 모두 2026-12-19

### 버전

- Gradle 현재판: https://services.gradle.org/versions/current
- AGP 출시 기록: https://developer.android.com/build/releases/gradle-plugin
- Compose BOM 2026.12.00: https://dl.google.com/android/maven2/androidx/compose/compose-bom/2026.12.00/compose-bom-2026.12.00.pom
- Compose UI 출시 기록(compileSdk 37.1, AGP 9.2.0 이상): https://developer.android.com/jetpack/androidx/releases/compose-ui
- Material 3 출시 기록: https://developer.android.com/jetpack/androidx/releases/compose-material3
- Ink 출시 기록: https://developer.android.com/jetpack/androidx/releases/ink
- Navigation 3 출시 기록: https://developer.android.com/jetpack/androidx/releases/navigation3
- graphics-core 출시 기록: https://developer.android.com/jetpack/androidx/releases/graphics
- KSP 2.3.16: https://github.com/google/ksp/releases/tag/2.3.16
- Kotlin: https://repo1.maven.org/maven2/org/jetbrains/kotlin/kotlin-stdlib/
- 구글 플레이 대상 API 요구: https://developer.android.com/google/play/requirements/target-sdk
- MuPDF Maven: https://maven.ghostscript.com/com/artifex/mupdf/fitz/maven-metadata.xml
- MuPDF 안드로이드 라이브러리: https://github.com/ArtifexSoftware/mupdf-android-fitz

### MuPDF 소스(태그 1.28.7, 자바 API는 1.28.5와 대조)

- 저널 형식과 되살리기: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/source/pdf/pdf-object.c (1520~1723행)
- 저널 함수 설명: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/include/mupdf/pdf/document.h (861~871행)
- 저장, 증분 저장, 스냅샷, 옵션: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/source/pdf/pdf-write.c (1986~2004, 2007~2117, 2159~2166, 2297~2365, 2653, 2886, 2976~2985, 3060~3068행)
- 자바 스트림 저장: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/platform/java/jni/pdfdocument.c (750~862행)
- 스레드 문맥: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/platform/java/jni/context.c (194~216행)
- 여러 스레드 규칙: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/docs/reference/c/overview.md (203~212행)
- 자바 `PDFDocument`: https://github.com/ArtifexSoftware/mupdf/blob/1.28.5/platform/java/src/com/artifex/mupdf/fitz/PDFDocument.java
- mupdf-gl 저널 쓰임: https://github.com/ArtifexSoftware/mupdf/blob/1.28.7/platform/gl/gl-main.c (1768~1787행)

### 안드로이드

- 고급 스타일러스(손바닥 무시, `FLAG_CANCELED`): https://developer.android.com/develop/ui/views/touch-and-input/stylus-input/advanced-stylus-features
- `MotionEvent`: https://developer.android.com/reference/android/view/MotionEvent
- S펜 단추 입력 처리(AOSP): https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/services/inputflinger/reader/mapper/accumulator/TouchButtonAccumulator.cpp
- Ink API 소개: https://developer.android.com/develop/ui/compose/touch-input/stylus-input/about-ink-api
- 영구 권한 한도(AOSP): https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/services/core/java/com/android/server/uri/UriGrantsManagerService.java
- `DocumentsContract.Document`: https://developer.android.com/reference/android/provider/DocumentsContract.Document
- SAF 문서 열기: https://developer.android.com/training/data-storage/shared/documents-files
- `DocumentsProvider` 알림: https://developer.android.com/reference/android/provider/DocumentsProvider
- 인쇄: https://developer.android.com/training/printing/custom-docs
- 몰입 화면: https://developer.android.com/develop/ui/views/layout/immersive
- Android 16 동작 변화(큰 화면 방향 제한 무시, 가장자리까지 그리기): https://developer.android.com/about/versions/16/behavior-changes-16
- 플레이 필터: https://developer.android.com/google/play/filters
- `supports-screens`: https://developer.android.com/guide/topics/manifest/supports-screens-element

### 원본

- 크롬 확장 소스 `leekh4232/hossam-pdf-viewer` main cb1e865: `src/worker/engine.ts`, `src/shared/ink.ts`, `src/shared/settings.ts`, `src/viewer/markup.ts`, `src/viewer/access.ts`, `src/viewer/print.ts`, `src/viewer/main.ts`
