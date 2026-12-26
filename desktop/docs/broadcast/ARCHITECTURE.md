# 화면 방송 설계 초안

- 결론: Windows에서 「앱 화면이나 모니터 전체 화면과 마이크 소리를 같은 LAN의 브라우저에 보내기」는 OS 기본 기능(Windows.Graphics.Capture, Media Foundation H.264, WASAPI)과 Rust WebRTC 라이브러리로 만들 수 있다고 판단함(조사 근거). 30명 동시 시청은 계산으로는 유선 LAN에서 가능하나 Wi-Fi에서는 위험하고, 실제 Windows PC에서 재 본 값이 하나도 없어 미확인임
- 상태: 2026-12-20의 초안에 구현하며 바뀐 것을 더한 문서. 옛 앱 Hossam Viewer(PC판)에서 만든 기능이며, 본문의 판 번호(0.9.9, 0.9.11 등)는 옛 앱의 것임
- 시험 계획은 [`TEST-PLAN.md`](TEST-PLAN.md). 모든 시험은 주인 승인 뒤에만 함

## 표기

- 「조사 근거」: 공개 문서·사양·크레이트 소개 글에서 읽은 것. 번호는 맨 아래 「출처」
- 「계산」: 근거 있는 가정으로 셈한 값. 가정을 함께 적음
- 「Parallels 관찰」: 앞선 단계에서 Parallels 가상 Windows 11 ARM64(x64 앱 에뮬레이션, 배율 200%)에서 재 둔 값
- 「미확인」: 근거가 없거나 실행해 봐야 아는 것
- 이 저장소의 다른 문서(`../../ARCHITECTURE.md`)는 「확인·추정·확인 필요」를 쓰나, 이 문서는 맡은 일의 지시대로 위 네 가지를 씀

## 요구

- 방송을 시작하면 앱 안의 서버가 같은 LAN 안의 브라우저 최대 30명에게 판서를 포함한 화면과 마이크 소리를 보냄. 30명은 목표이며 확인된 값이 아님
- 보낼 화면은 방송을 시작할 때마다 「앱 화면만」과 「모니터 전체」 가운데 고름. 처음에 골라져 있는 값은 「앱 화면만」(주인 결정 2026-12-20, 「결정」 9번). 처음 요구의 「모니터 전체 화면」은 고를 수 있는 선택지로 남음
- OS 네이티브 캡처와 정상 권한 요청을 씀. 웹뷰의 `getDisplayMedia`는 쓰지 않고 시험하지도 않음
- 인터넷 공개는 범위 밖
- Windows가 먼저이고 macOS는 다음. macOS는 이 설계가 막지 않는지만 적음
- 저장소 안에 방송에 관한 기존 코드·문서·요구 기록은 없음(main과 `origin/leekh/docs-tab-pc`를 `방송`, `broadcast`, `WebRTC`, `getDisplayMedia`, `화면 공유`로 찾아봄)

## 권장 설계

- 화면: Windows.Graphics.Capture로 Hossam Lecture Studio 문서 창 하나(기본) 또는 모니터 하나를 GPU 텍스처로 받음. 캡처 모듈은 방송과 따로 두어 나중의 유튜브 라이브도 함께 씀
- 영상 부호화: Media Foundation H.264 부호기(하드웨어 우선, 없으면 Windows 내장 소프트웨어 부호기)로 1920×1080 이하, Constrained Baseline으로 한 번만 부호화함
- 소리: cpal(WASAPI)로 마이크를 받아 Opus로 부호화함
- 전송: 앱(Rust)이 WebRTC 송신자가 되어 같은 부호화 결과를 시청자마다 나눠 보냄(str0m, ICE-lite, UDP 포트 하나). 시청자 페이지와 신호 교환(WHEP 모양의 HTTP POST)은 같은 앱의 HTTP 포트 하나에서 줌
- 접속 제한: 방송마다 새로 만드는 토큰, 같은 서브넷만, 최대 30명, 방송자가 보는 시청자 목록과 끊기
- 모든 방송 코드는 Rust 쪽 별도 모듈에 둠. WebView2와 기존 문서 창은 건드리지 않아 문서 창 메모리가 늘지 않음

## 구성 요소

### 캡처

- Windows.Graphics.Capture(WGC)를 씀. 데스크톱 앱은 `IGraphicsCaptureItemInterop`의 `CreateForWindow`(HWND)와 `CreateForMonitor`(HMONITOR)로 선택 창 없이 캡처 대상을 만듦. Windows 11에서 쓸 수 있음(조사 근거 S21, 문서의 최소 판이 Windows 11보다 낮음). 앱 전체 최소 버전을 Windows 11로 올리는 일은 지후 담당(진행 중)
- 캡처 중에는 고른 창이나 모니터 둘레에 노란 테두리가 보임. `IsBorderRequired = false`는 사용자 동의(`RequestAccessAsync`)와 패키지 매니페스트 권한(`graphicsCaptureWithoutBorder`)이 있어야 함(조사 근거 S1). 이 앱은 패키지 앱이 아니므로 테두리를 끄지 않고 「방송 중」 표시로 씀
- DXGI Desktop Duplication(조사 근거 S3)은 버림. 바탕 화면 전환·해상도 변경 때 `DXGI_ERROR_ACCESS_LOST`를 받아 다시 만들어야 하고, 같은 GPU에 붙은 모니터만 됨. WGC가 그 일을 대신 처리함. WGC가 안 되는 기기가 나오면 그때 대안으로 다시 봄
- 마우스 포인터는 함께 찍음(`IsCursorCaptureEnabled`)

### 앱 화면만

- `CreateForWindow`로 방송을 시작한 문서 창 하나를 찍음. 문서 창이 여럿이면 시작 확인 화면에서 고름. 지금 main은 문서마다 창이 따로라 방송 중 다른 문서 창으로 옮기면 그 창은 나가지 않음
- 판서: 판서는 문서 창의 WebView2 안에서 그려지므로 창 캡처에 들어간다고 봄(미확인)
- 크기 바뀜: 창 크기가 바뀌면 프레임 크기가 바뀌고, 프레임 풀을 `Recreate`로 다시 만들어야 함. `Recreate`하면 쌓인 프레임은 버려짐(조사 근거 S22). OBS·WebRTC 코드는 `ContentSize` 대신 받은 텍스처 크기로 바뀜을 알아채고 다시 만듦(조사 근거 S23)
- 부호기 출력 크기는 화질 설정(1080p 또는 720p)으로 고정하고, 창 그림은 비율을 지켜 그 안에 맞추고 남는 곳은 검게 채움. 창 크기가 바뀌어도 부호기와 시청자 연결을 다시 만들지 않으려는 까닭임
- 최소화: 최소화된 창은 잠시 찍을 수 없는 상태가 됨(조사 근거 S23). 시청자에게는 마지막 그림이 남는다고 봄(미확인). 최소화되면 제어 창에 「창이 최소화되어 화면이 멈췄습니다」를 띄움
- 다른 창에 가려짐: 가린 창이 방송에 나가는지, 가려진 창 내용이 그대로 찍히는지 미확인
- 전체 화면: 앱의 전체 화면은 같은 창을 키우는 것이라 캡처가 이어지고 크기만 바뀐다고 봄(미확인)
- DPI: 창 캡처는 물리 픽셀로 온다고 봄(미확인). 배율 200%에서 논리 1600×1000 창이면 3200×2000을 받아 1920×1080 안에서 1728×1080으로 줄임(계산)
- 노란 테두리는 고른 창 둘레에 뜸(조사 근거 S1, 「창 또는 디스플레이 둘레」)
- 창 밖 것: 메뉴 펼침, 열기·저장·인쇄 대화상자, 방송 제어 창은 따로 된 창이라 찍히지 않는다고 봄(미확인)
- 버린 길: 앱 화면을 웹뷰 캔버스의 `captureStream()`으로 만드는 방법(`../../IDEAS.md` 「유튜브 라이브」). 캔버스만 잡혀 md·Slidev 화면이 빠지고, 요구가 OS 네이티브 캡처이므로 이 설계는 창 캡처를 씀

### 모니터 전체

- `CreateForMonitor`로 고른 모니터 하나를 찍음. 판서는 앱 창의 그림이라 그대로 들어감
- Rust 연결: `windows` 크레이트로 직접 부르거나 `windows-capture` 크레이트(WGC 래퍼, 자체 하드웨어 부호기 포함, 조사 근거 S4)를 씀. `scap`·`xcap`은 여러 운영체제를 덮지만 `xcap`의 영상 녹화는 아직 만드는 중이라고 적혀 있음(조사 근거 S5). 어느 것을 쓸지는 구현 1단계에서 소스를 읽고 고름

### 영상 부호화

- Media Foundation H.264 부호기 MFT. 하드웨어 MFT(GPU 제조사)를 먼저 찾고 없으면 Windows 내장 소프트웨어 부호기를 씀(조사 근거 S6)
- 저지연: `CODECAPI_AVLowLatencyMode`를 켬. 다만 제조사 하드웨어 MFT가 이 값을 따르지 않는다는 개발자 보고가 있음(조사 근거 S6, S7). 실제 지연은 미확인
- 프로필은 Constrained Baseline, `packetization-mode=1`. WebRTC 브라우저는 H.264 Constrained Baseline을 반드시 지원해야 함(조사 근거 S8)
- 해상도: 창이나 모니터가 4K여도 GPU에서 1920×1080 이하로 줄여 부호화함. 글씨가 읽히는 최소 해상도는 미확인
- 화질 설정: 방송자가 1080p 30fps(기본), 1080p 15fps, 720p 30fps, 720p 15fps 가운데 고름(「결정」 5번). 고른 값은 앱 설정 `castQuality`에 두고 다음 방송에서 처음 골라짐. 화면 내용이 바뀔 때만 프레임이 와 정지 화면에서는 비트가 거의 들지 않음(WGC 동작, 미확인)
- 새 시청자가 들어오면 키프레임이 필요함. 연결(DTLS까지)이 끝난 때와 시청자가 요청(PLI)한 때에 내고, 요청이 몰려도 1초에 한 번으로 묶음. 주기 키프레임은 30초(0.9.11, `KEY_EVERY`, `KEY_APART`). 0.9.9까지는 주기 3초였고 요청을 묶지 않아 요청마다 전체에 새 키프레임이 나갔음
- 비트레이트(0.9.11): 화면 변화에 맞춘 가변 방식. 최고값은 평균의 5/3
  - 1080p 30fps 평균 3Mbps, 최고 5Mbps
  - 1080p 15fps 평균 2.5Mbps, 최고 약 4.2Mbps
  - 720p 평균 2Mbps, 최고 약 3.3Mbps
  - 한꺼번에 쓸 수 있는 양은 최고값의 0.5초분(1080p 30fps 약 312KB). 글씨가 많은 쪽 한 장이 들어갈 크기로 어림한 값(미확인)
- Windows는 `PeakConstrainedVBR`과 최고값·버퍼 크기, 부호기가 받지 않으면 전처럼 CBR. macOS는 `AverageBitRate`와 `DataRateLimits`
- 0.9.9까지의 Windows CBR은 멈춘 화면에도 몫을 0으로 채울 수 있음. 녹화에서 확인한 동작(`src-tauri/src/record/win.rs`)이고 방송에서는 미확인
- 화면이 바뀐 뒤 0.5초 동안은 멈춘 그림도 fps대로 계속 부호화해 선명하게 다듬음(`SETTLE`). 0.9.9까지는 바뀐 한 장 뒤로 1초에 한 장뿐이었음
- 바쁜 하드웨어 부호기가 받지 않은 그림과 키프레임 요청은 다음 차례에 다시 넣음. 0.9.9까지는 버려져 마지막 획이 최대 1초 늦을 수 있었음
- 줄이기(Windows): 면적 평균. 출력 픽셀이 덮는 원본 픽셀을 모두 섞어 가는 획이 빠지지 않음. 색은 네 픽셀의 평균, 원본과 같은 크기면 밝기는 그대로 복사. 정수 계산, 스레드 최대 4개. 녹화도 같은 함수를 씀. 한 장에 드는 시간은 미확인. macOS는 ScreenCaptureKit이 줄임
- openh264는 쓰지 않음. 소스로 빌드하면 Cisco의 특허 비용 부담 대상이 아니고, Cisco 바이너리를 쓰면 설치 때 따로 받아야 함(조사 근거 S9). Windows에 부호기가 이미 있어 필요 없음

### 소리

- cpal로 기본 입력 장치를 WASAPI 공유 모드로 받음(조사 근거 S10)
- Opus 48kHz 모노 32kbps로 부호화함. Opus는 WebRTC 필수 오디오 코덱임(조사 근거 S11). 크레이트는 libopus 바인딩을 씀(어느 크레이트인지는 구현 때 고름)
- 시스템 소리(동영상 소리 등)는 요구에 없어 넣지 않음. cpal은 출력 장치를 입력으로 열면 루프백이 되므로 나중에 더할 수 있음(조사 근거 S10)

### 서버

- HTTP(TCP 포트 하나): 시청자 페이지(HTML·JS 몇 KB, 앱 안에 묶음), `POST /whep`(SDP offer를 받고 answer를 돌려줌), 시청자 끊김 알림
- WebRTC(UDP 포트 하나): str0m(sans-I/O, 스레드 없음)으로 모든 시청자를 한 UDP 소켓에서 나눠 받음. 서버는 ICE-lite이고 브라우저가 연결 확인을 먼저 보냄(조사 근거 S12)
- webrtc-rs는 0.17에서 0.20으로 구조를 다시 짠 지 얼마 안 됨(조사 근거 S13). str0m은 서버 SFU 쓰임새가 문서에 적혀 있어 먼저 고름. 바꿔 쓸 수 있게 전송 층을 한 모듈로 가둠
- 나눠 보내기(0.9.11): 그림 한 장의 패킷을 시청자별 줄에 두고 25ms에 걸쳐 1ms마다 조금씩 보냄. 30fps의 다음 장(33ms)보다 먼저 끝남. 소리와 연결 패킷은 바로 보냄
  - str0m의 pacing은 대역폭 추정(BWE)을 켤 때만 동작하고, 40ms 단위로 몰아 보내며 추정값이 내려가면 느려져 쓰지 않음(str0m 0.26 소스). 끈 상태에서는 한 장의 패킷이 한꺼번에 나감
  - 소켓은 기다리지 않게(nonblocking) 두고, 버퍼가 차면 패킷을 버리지 않고 다음 차례에 다시 보냄. 한 시청자의 줄이 1,000개를 넘으면 그 줄만 비움
  - 시청자가 많고 키프레임이 크면 25ms 안에 보낼 양이 회선보다 많을 수 있음. 30명 × 150KB는 1.4Gbps(계산). 이때는 회선이 받는 만큼 늦어짐
- 재전송(0.9.11): str0m은 재전송이 최근 1초 송신량의 15%를 넘으면 남은 재전송을 버림(str0m 0.26 소스). 멈춘 화면은 송신량이 적어 몇 개만 잃어도 걸리므로 이 상한을 끔. 보관은 1,000개, 3초
- 시청자마다 DTLS-SRTP 암호화를 따로 함. 부호화는 한 번이고 암호화와 패킷 보내기만 시청자 수만큼 늘어남
- 포트 제안: TCP 47800, UDP 47800. 이미 쓰이면 방송을 시작하지 않고 알림. 방화벽 규칙을 단순하게 하려고 포트를 고정함
- 바인드 주소는 `0.0.0.0`이 아니라 방송자가 고른 LAN 어댑터 주소 하나
- 녹화·저장은 하지 않음

### 시청자 페이지

- `http://<PC 주소>:47800/?k=<토큰>`을 열면 `<video>` 하나로 보여 줌. 토큰 없이 `http://<PC 주소>:47800/`을 열면 6자리 코드 입력 칸이 먼저 뜸. 브라우저 설치나 앱은 필요 없음
- 브라우저 자동 재생 정책 때문에 처음에는 소리를 끈 채 재생하고 「소리 켜기」 단추를 둠(미확인, 브라우저마다 다름)
- 받는 쪽 여유 시간 200ms(0.9.11): 그림과 소리 수신기에 같은 `jitterBufferTarget`을 넣어 잃은 패킷이 다시 올 시간을 둠. Chrome·Edge 124, Firefox 115부터(조사 근거 S27). Safari는 지원하지 않아 브라우저 기본값
- 평문 `http`라 보안 컨텍스트가 아님. WebCodecs `VideoDecoder`는 보안 컨텍스트에서만 됨(조사 근거 S14). `RTCPeerConnection`이 `http` LAN 주소에서 되는지는 미확인이며, 첫 시험(TEST-PLAN P1)에서 가장 먼저 확인함
- 브라우저는 자기 사설 주소를 mDNS 이름(`.local`)으로 가림(조사 근거 S15). 서버가 ICE-lite라 브라우저가 보낸 연결 확인 패킷의 실제 주소로 답하므로 mDNS를 풀 필요가 없다고 봄(미확인)

### 접속 제한

- 들어오는 길은 둘임(「결정」 2번). 둘 다 방송을 시작할 때마다 새로 만들고 방송을 멈추면 무효
- 토큰: 무작위 값. 주소에 넣어 QR 코드와 함께 방송 제어 창에 보여 줌
- 6자리 코드: 방송 제어 창에 크게 보여 주고 방송자가 불러 주거나 칠판에 적음. 시청자는 토큰 없는 주소에서 코드를 넣고, 맞으면 서버가 그 방송 동안만 쓰는 입장권을 주어 `POST /whep`에 씀
- 틀린 코드 제한: 같은 주소에서 5번 틀리면 그 주소는 그 방송 동안 코드 입력을 막음. 방송 전체에서 틀린 시도가 100번을 넘으면 코드를 새로 만들고 제어 창에 알림. 5번·100번은 제안값(계산 근거 없음, 미확인). 6자리는 100만 가지라 주소 하나가 5번 안에 맞힐 확률은 5/1,000,000(계산)
- 같은 서브넷만: HTTP와 UDP 모두 상대 주소가 바인드한 어댑터의 서브넷 안일 때만 받음
- 최대 30명: 31번째 접속은 「가득 참」 페이지를 줌
- 보내는 H.264를 받지 못하는 브라우저의 offer는 거절함(`rtc.rs`의 `takes_picture`). 받으면 검은 화면만 보임
- 방송자가 시청자 목록(주소, 접속 시각)을 보고 끊을 수 있음
- 남는 위험: `http` 평문이라 같은 Wi-Fi에서 엿볼 수 있으면 토큰과 SDP가 보임. 영상·소리 자체는 DTLS-SRTP로 암호화되지만, 경로 가운데서 SDP를 바꾸는 공격은 막지 못함. 교실 LAN에서 받아들이기로 함(「결정」 3번)

## Windows 권한과 방화벽

### 화면

- WGC로 모니터를 찍을 때 Windows 설정의 개인정보 권한이 걸리지 않는다고 봄(미확인). 대신 노란 테두리가 뜸(조사 근거 S1)
- UAC 확인 창 같은 보안 데스크톱은 찍히지 않음(미확인)

### 마이크

- 설정 「개인 정보 및 보안 › 마이크」의 「데스크톱 앱이 마이크에 액세스하도록 허용」이 꺼져 있으면 데스크톱 앱은 마이크를 쓰지 못함. 데스크톱 앱은 앱마다 켜고 끌 수 없음(조사 근거 S16)
- 이 값이 WASAPI 캡처를 막는 방식(오류인지 무음인지)은 미확인. 앱은 마이크가 무음이면 「마이크 권한을 확인하세요」를 띄우고 설정 화면(`ms-settings:privacy-microphone`)을 여는 단추만 둠. 설정을 앱이 바꾸지 않음

### 방화벽

- Windows Defender 방화벽은 들어오는 연결을 기본으로 막고, 앱이 처음 들어오는 연결을 받으려 할 때 허용할지 묻는 창을 띄움(조사 근거 S17)
- 규칙은 도메인·개인·공용 프로필별로 걸림. 개인 프로필에만 허용된 앱은 공용으로 잡힌 네트워크에서 연결을 받지 못함(조사 근거 S17)
- 허용 창에서 허용하려면 관리자 권한이 필요한지는 미확인. 이 앱은 사용자 단위로 설치(`%LOCALAPPDATA%`)되어 설치 프로그램이 규칙을 넣지 못함(옛 앱의 Parallels 관찰). 관리자 아닌 계정의 동작도 미확인
- 권장 흐름
  1. 방송 시작 전에 앱이 현재 네트워크 프로필을 읽음(`INetworkListManager`). 공용이면 「이 네트워크는 공용으로 잡혀 있어 시청자가 들어오지 못할 수 있습니다」와 Windows 설정 여는 단추를 보여 주고 방송은 그대로 시작함. 앱이 프로필을 바꾸지 않음(「결정」 6번)
  2. 처음 방송할 때 Windows가 허용 창을 띄우면 「개인 네트워크」만 고르라고 안내 문구를 미리 보여 줌
  3. 시청자 접속이 하나도 없이 1분이 지나면 방화벽을 의심하라는 안내를 띄움
- 버린 대안: 앱이 UAC 승인을 받아 좁은 규칙을 직접 넣음. 지울 때도 관리자 권한이 필요하고 사용자 단위 제거 프로그램이 지우지 못함. 주인이 위 흐름으로 정함(「결정」 1번)

## 예상 비용

- 아래 값은 모두 측정값이 아님. 시험(TEST-PLAN)으로 바꿔 적음

### 지연

- 캡처 16~33ms, 하드웨어 부호화 5~15ms, LAN 전송 1~5ms, 브라우저 지터 버퍼 50~150ms, 복호·표시 20~50ms. 합 약 0.1~0.3초(계산, 각 단계 값은 미확인)
- 0.9.11부터 지터 버퍼를 200ms로 잡고 나눠 보내기가 최대 25ms를 더함. 합 약 0.25~0.35초(계산, 미확인)
- 비교: MSE(fMP4 조각) 0.5~2초(미확인), LL-HLS는 Apple 목표가 인터넷에서 1~2초(조사 근거 S18)

### 대역폭

- 가정: 1080p 30fps H.264 평균 3Mbps, 최고 5Mbps, Opus 32kbps(부호기 설정값. 실제로 나가는 양은 미확인). 멈춘 슬라이드는 평균보다 훨씬 적다고 봄(미확인)
- 앱 화면만: 부호기 출력 크기는 화질 설정으로 같고, 창이 작으면 그림이 작아지고 검은 여백이 늘어 비트가 줄어든다고 봄(미확인). 아래 값은 그림이 화면을 꽉 채운 경우의 위쪽 값임
- 30명: 평균 30 × 3.03 ≈ 91Mbps, 최대 30 × 5.03 ≈ 151Mbps를 방송 PC가 내보냄(계산, 패킷 머리말 제외). 최고값의 뚜껑을 5Mbps로 둔 까닭
- 유선 1Gbps: 9~15% 사용으로 여유 있음(계산)
- Wi-Fi: 같은 AP의 실효 처리량을 100~200Mbps로 잡으면 평균일 때 공중 시간의 46~91%를 씀. 최고값이 이어지면 느린 AP는 넘침(계산, AP 처리량은 미확인). 방송 PC가 Wi-Fi이면 이 양이 모두 업로드라 더 나쁨. 방송 PC는 유선을 권함
- WebRTC는 시청자마다 따로 연결이라 송신량이 시청자 수에 비례함

### CPU

- 하드웨어 부호기면 부호화 CPU는 작음(미확인). 소프트웨어 부호기면 1080p 15fps에 코어 하나 가까이 쓸 수 있음(미확인)
- SRTP 암호화: 91Mbps ≈ 11.4MB/s AES-128. AES-NI가 있는 CPU에서 코어 하나의 몇 % 이하(계산, AES-NI 처리량을 GB/s급으로 가정)
- 패킷 수: 91Mbps ÷ (1,200바이트 × 8) ≈ 초당 9,500개(계산)
- Parallels는 x64 에뮬레이션이고 GPU가 가상이라 CPU·부호기 값은 실제 PC를 대신하지 못함

### 메모리

- 늘어나는 곳은 Rust 앱 프로세스뿐임. 시청자 페이지는 다른 기기의 브라우저에서 돌고, 앱 안 WebView2는 방송을 모름
- 재전송 버퍼: 시청자마다 3초분 × 3Mbps ≈ 1.1MB, 30명 ≈ 34MB(계산). 최대 1,000개
- 캡처·부호화 텍스처는 GPU 메모리. 1080p NV12 한 장 ≈ 3MB, 몇 장(계산)
- 합쳐 수십 MB 늘어날 것으로 봄(계산을 바탕으로 한 어림, 미확인). 비교 기준: 탭 판 앱+WebView2 작업 집합 탭 1개 680MB, 4개 1,111MB(Parallels 관찰)

### 앱 크기

- 지금 실행 파일 8,219,648바이트, 설치 파일 5,995,358바이트(Parallels 관찰, 상위 `ARCHITECTURE.md`)
- 더해지는 것: str0m과 DTLS용 암호 라이브러리, HTTP 서버, `windows` 크레이트의 WGC·Media Foundation 부분, libopus. 합쳐 2~5MB 늘 것으로 어림함(미확인). 크레이트를 고른 뒤의 어림은 [`CRATES.md`](CRATES.md) 「앱 크기」
- str0m의 DTLS가 OpenSSL을 정적으로 묶으면 커질 수 있음. Windows 암호 API를 쓰는 기능이 있는지는 미확인. 구현 1단계에서 확인

## 전송 방식 비교

| 방식 | 지연 | 30명 | 버린 까닭 |
| --- | --- | --- | --- |
| WebRTC, 앱이 송신(권장) | 0.1~0.3초(계산) | 부호화 1번, 보내기 30번 | 고름 |
| WebRTC 메시(브라우저끼리) | 낮음 | 시청자가 서로 보냄 | 송신자가 앱 하나라 메시가 필요 없음 |
| MSE + WebSocket fMP4 | 0.5~2초(미확인) | 같은 데이터를 30번 | 지연이 길고, 보안 컨텍스트 밖 동작과 iPhone Safari 지원이 미확인 |
| LL-HLS | 1~2초 이상(조사 근거 S18) | HTTP 캐시 가능 | 판서 따라가기에 지연이 김, 조각 만들기가 큼 |
| JPEG 조각(MJPEG) | 낮음 | 1080p 한 장 200KB × 5fps × 30명 ≈ 240Mbps(계산, 장 크기 가정) | Wi-Fi에 못 실음 |
| WebSocket + WebCodecs | 낮음 | 같은 데이터를 30번 | 평문 `http`에서 `VideoDecoder`를 못 씀(조사 근거 S14). 자체 서명 인증서는 기기마다 경고 |

- 「SFU」는 여러 송신자를 섞는 서버를 말하지만, 여기서는 송신자가 앱 하나라 앱이 곧 전달 서버임. 따로 SFU를 둘 일이 없음

## 30명 판단

- 앱 쪽(부호화 1번, 암호화·보내기 30번)은 계산상 부담이 작음
- 막힐 곳은 네트워크임. 유선은 여유, Wi-Fi는 AP와 교실 전파 상태에 달려 있어 미확인
- 시청자 수를 넘길 때 화질을 사람마다 낮출 수 없음(부호화가 하나). 대신 방송자가 해상도·fps를 낮추는 설정을 둠
- 결론: 「30명」은 실제 PC와 실제 교실 네트워크 시험(TEST-PLAN R2, R3) 전에는 약속하지 않음

## 노출 위험

- 기본값이 「앱 화면만」이라 줄어드는 위험: 알림 창, 메신저, 다른 프로그램, 작업 표시줄, 파일 탐색기가 나가지 않음(창 캡처가 그 창만 찍는다는 전제, 가림 동작은 미확인)
- 「앱 화면만」에도 남는 위험: 그 창 안에 보이는 것은 모두 나감. 홈 화면의 최근 문서 이름, 창 제목의 파일 이름, 메모 내용, 탭 판이 들어오면 다른 탭의 문서
- 「모니터 전체」를 고르면 모니터 전체가 그대로 나감: 알림 창, 메신저, 다른 창, 작업 표시줄, 비밀번호 입력 화면, 파일 탐색기의 파일 이름
- 막는 방법
  - 시작 확인: 방송을 시작할 때마다 「앱 화면만」(처음 골라짐)과 「모니터 전체」를 고르는 화면을 띄움. 지난번 고른 값을 기억해 바꾸지 않음. 앱 화면만이면 문서 창이 여럿일 때 어느 창인지, 모니터 전체면 어느 모니터인지도 고름. 고른 대상의 작은 미리보기 그림을 보여 줌. 모니터 전체를 고르면 「알림과 다른 창이 함께 나갑니다. 방해 금지를 켜세요」를 적음. 방해 금지를 앱이 대신 켜지는 않음
  - 표시: WGC 노란 테두리를 끄지 않음. 앱 제목 표시줄과 작업 표시줄 아이콘에도 「방송 중」을 띄움
  - 일시 정지: 단축키(「켜기·끄기와 상태」)로 화면을 멈추거나 검게 보내고 소리를 끔. 시청자 페이지에 「일시 정지」를 띄움
  - 방송 제어 창은 캡처에서 뺌: `SetWindowDisplayAffinity(WDA_EXCLUDEFROMCAPTURE)`(Windows 11에서 쓸 수 있음, 조사 근거 S19, 문서의 최소 판이 Windows 11보다 낮음). 토큰·QR·6자리 코드·시청자 목록이 모니터 전체 방송에 찍히지 않게 함. 앱 화면만에서는 따로 된 창이라 찍히지 않는다고 보지만(미확인) 같은 설정을 걸어 둠. 문서 창에는 걸지 않음(판서가 나가야 함)
  - 마이크: 켜짐·꺼짐을 제어 창과 시청자 페이지에 모두 보여 줌. 방송 시작 때 기본은 켜짐(「결정」 4번)
  - 끝: 앱을 닫거나 방송을 멈추면 서버 포트를 닫고 토큰을 버림. 녹화하지 않음
- 남는 위험: 모니터 전체에서 실수로 다른 창을 띄우면 막을 길이 없음. 시험 때도 같은 위험이 있어 TEST-PLAN의 시험마다 화면 정리 방법을 적음

## 켜기·끄기와 상태

- 방송은 메뉴와 툴바 단추 두 곳 모두에서 켜고 끔. 두 곳 모두 Rust의 방송 상태 하나만 따름
- 이 절의 문구·아이콘·시간 값은 설계 제안이며 아직 아무것도 재 보지 않음(미확인). 주인 결정은 「결정」 10~14번

### 메뉴

- 위치: 메뉴바 「도구」와 「창」 사이에 새 메뉴 「방송」(Windows `방송(&B)`). 지금 메뉴바 차례는 파일·편집·보기·이동·도구·창·도움말임(`src-tauri/src/menu.rs`)
- 항목
  - 「화면 방송」: 체크 항목, 단축키 `CmdOrCtrl+Shift+B`(Windows `Ctrl+Shift+B`). 체크는 켜짐일 때만 있음. 꺼짐에서 누르면 시작 확인 화면을 열고, 켜짐에서 누르면 바로 끔
  - 「방송 제어 창 보기」: 켜짐일 때만 누를 수 있음. 토큰·QR·6자리 코드·시청자 목록 창을 앞으로 가져옴
  - 「일시 정지」: 단축키 `CmdOrCtrl+Shift+H`(Windows `Ctrl+Shift+H`). 켜짐일 때만 누를 수 있음. 일시 정지 중이면 글자가 「다시 내보내기」로 바뀜
  - 「유튜브 라이브」: 유튜브 라이브가 구현될 때 「화면 방송」과 같은 모양의 체크 항목으로 더함. 지금은 아이디어뿐이라 메뉴에 두지 않음. 둘 중 하나가 꺼짐이 아니면 다른 항목은 흐리게(누를 수 없음) 둠(「결정」 14번)
- Tauri 메뉴의 체크와 글자는 실행 중 `set_checked`, `set_text`로 바꿀 수 있음(조사 근거 S24). 메뉴 항목을 누르면 운영체제가 체크를 먼저 뒤집을 수 있으므로, 누른 뒤에는 늘 방송 상태에서 체크를 다시 씀(뒤집힘 여부는 미확인)
- 메뉴 핸들은 `menu.rs`가 최근 문서 목록을 고치는 방식과 같게 Rust가 들고 있다가 상태가 바뀔 때 고침
- 이 키가 겹치지 않는 까닭: 지금 메뉴 단축키는 `CmdOrCtrl`+O·S·Shift+S·P·W·Z·F·=·-와 Windows `Ctrl+Y`, macOS `Cmd+Shift+Z`·`Ctrl+Cmd+F`·`Cmd+Shift+W`·`Cmd+Q`임(`src-tauri/src/menu.rs`). 뷰어의 키는 ⌘·Ctrl과 함께 누른 S·P(Shift를 함께 눌러도 P는 인쇄), Z·Y, F, =·-·0과 수정 키 없이 누르는 쪽·도구 키임(`upstream/pdf-viewer/src/viewer/main.ts`, `edits.ts`). B와 H는 어디에도 없음. WebView2 자체 단축키(`Ctrl+Shift+B` 등)와 겹치는지, 전체 화면에서 메뉴 단축키가 먹는지는 미확인이며 구현 때 승인받은 시험 P7에서 확인함

### 툴바 단추

- 위치: 문서 창 툴바 오른쪽, 「발표 모드」 단추 바로 왼쪽(`upstream/pdf-viewer/static/viewer.html`의 `#tools` 안, `#present-btn` 앞)
- `upstream/`은 고치지 않는 원칙이라 `src/platform/`이 문서를 연 뒤 단추를 끼워 넣음. 끼워 넣기가 안 되면 `UPSTREAM.json`의 `patches`에 까닭을 적고 고침
- 아이콘은 전파 모양 새 기호 하나(`i-cast`). 모양은 아래 「상태」 표를 따름
- 단추를 누르면 메뉴 「화면 방송」과 같은 일을 함
- 유튜브 라이브가 생기면 단추를 둘로 나눔(「결정」 14번): 「방송」 단추 오른쪽에 「라이브」 단추(유튜브 재생 모양 아이콘)를 두고, 모양은 같은 상태 표를 따름
- 두 방송은 한 번에 하나만 켬. 하나가 꺼짐이 아니면(시작 중·켜짐·일시 정지·끄는 중) 다른 단추는 흐린 회색으로 누를 수 없고, 풍선 도움말에 「화면 방송 중에는 유튜브 라이브를 켤 수 없습니다」(반대도 같음)를 보임. Rust도 다른 종류의 시작 요청을 받지 않음

### 송출 화면 고르기와 이어짐

- 꺼짐에서 메뉴나 단추를 누르면 늘 시작 확인 화면(`broadcast` 창)이 뜸. 바로 켜지지 않음
- 시작 확인 화면에서 송출 화면(「앱 화면만」이 처음 골라짐, 또는 「모니터 전체」)과 그 대상, 화질(기본 1080p 30fps, 다음부터는 지난번 고른 값)을 고르고 「방송 시작」을 누를 때 처음으로 시작 중이 됨. 「취소」는 꺼짐 그대로임
- 앱 화면만의 기본 대상은 메뉴나 단추를 누른 문서 창
- 시작 확인 화면이 떠 있는 동안 다시 누르면 새 창을 만들지 않고 떠 있는 창을 앞으로 가져옴
- 유튜브 라이브가 생기면 같은 시작 확인 화면 모양과 같은 캡처 모듈을 씀. 화면 방송과 동시에 켜지 않음(「결정」 14번)

### 상태

- 원본: Rust `broadcast` 모듈의 상태 하나. 유튜브 라이브가 생기면 같은 상태에 「무엇이 켜졌는지(화면 방송·유튜브 라이브)」를 더해 하나만 켜지게 함. 메뉴, 모든 창의 툴바 단추, 창 제목의 「방송 중」, 방송 제어 창은 이 상태만 그림. 프런트엔드가 상태를 따로 들고 짐작하지 않음
- 전달: 상태가 바뀔 때마다 Rust가 모든 창에 `broadcast-state` 이벤트로 전체 상태(단계, 시청자 수, 송출 화면, 마지막 오류, 일련번호)를 보냄. 창은 받은 일련번호가 가진 것보다 작으면 버림. 새로 뜬 창과 새 탭은 `broadcast_status` 명령으로 지금 상태를 먼저 받음
- 명령은 상태를 바꾸지 않고 요청만 함. `broadcast_start`는 꺼짐에서만, `broadcast_stop`은 시작 중·켜짐에서만 받고, 다른 단계에서 온 요청은 아무것도 하지 않고 지금 상태를 돌려줌. 두 번 누름과 두 창에서 동시에 누름은 여기서 막음

| 단계 | 메뉴 「화면 방송」 | 툴바 단추 | 막는 것 |
| --- | --- | --- | --- |
| 꺼짐 | 체크 없음, 누를 수 있음 | 회색 아이콘, 글자 「방송」 | 없음 |
| 꺼짐(마지막 오류 있음) | 체크 없음, 누를 수 있음 | 경고 표시 붙은 아이콘, 글자 「방송」, 풍선 도움말에 오류 한 줄 | 없음. 다시 누르면 시작 확인 화면 |
| 시작 중 | 체크 없음, 흐리게(누를 수 없음) | 도는 표시, 글자 「시작 중…」, 누르면 시작 취소 | 다시 시작 |
| 켜짐 | 체크 있음 | 빨간 점과 「방송 중 N」(N은 시청자 수) | 다시 시작 |
| 켜짐(일시 정지) | 체크 있음 | 노란 점과 「일시 정지」 | 다시 시작 |
| 켜짐(대상 화면이 사라짐) | 체크 있음 | 노란 점과 「화면 끊김」 | 다시 시작 |
| 끄는 중 | 체크 없음, 흐리게 | 도는 표시, 글자 「끄는 중…」, 누를 수 없음 | 시작·끄기 모두 |

- 「오류」를 따로 단계로 두지 않음. 오류가 나면 자원을 모두 정리한 뒤 꺼짐으로 가고 마지막 오류만 남김. 다음에 시작하거나 사용자가 알림을 닫으면 지움
- 끄기는 확인을 묻지 않고 바로 함. 노출을 막으려면 끄기가 빨라야 함
- 시작 중에 단추를 누르면 시작을 취소함(끄는 중을 거쳐 꺼짐)

### 스스로 바뀌는 경우

- 아래 경우는 Rust가 상태를 바꾸고 `broadcast-state`를 보냄. 메뉴와 단추는 사용자가 누를 때와 같은 길로 바뀜
- 시청자 0명: 방송을 끝내지 않음. 한 번도 접속 없이 1분이 지나면 방화벽 안내만 띄움(「방화벽」)
- 앱 화면만의 대상 창이 닫힘: WGC가 캡처 대상이 닫히면 `GraphicsCaptureItem.Closed`를 알림(조사 근거 S25). 화면을 검게 바꾼 일시 정지로 가고, 방송 제어 창에 「방송하던 창이 닫혔습니다. 다른 창을 고르거나 방송을 끄세요」를 띄움. 시청자 연결은 유지하고, 다른 대상을 고르면 다시 내보냄. 끝내지 않는 까닭은 수업 중 문서를 바꿔 여는 일이 흔해서임(「결정」 10번)
- 모니터 전체의 대상 모니터가 빠짐: 위와 같음. 메시지 루프가 없는 스레드에서 `Closed`가 오는지 확인하지 못해, Windows는 2초 동안 화면이 오지 않고 모니터 목록에도 그 이름이 없으면 빠진 것으로 봄(녹화도 같음)
- 방송을 시작하는 동안 대상 화면이 사라짐: 상태(`lost`)에 남겨 두었다가 시작이 끝나면 위와 같이 다룸
- 네트워크 끊김: 바인드한 어댑터 주소가 없어지면 서버를 닫고 꺼짐(오류 「네트워크 연결이 바뀌어 방송을 끝냈습니다」)으로 감. 시청자 한 명의 연결은 WebRTC 동의 확인이 30초 동안 응답이 없으면 끊긴 것으로 보고(조사 근거 S26) 그 시청자만 목록에서 뺌
- 마이크 끊김: 소리가 3초 동안 오지 않으면 마이크를 한 번 다시 열고, 안 되면 소리 없는 방송으로 바꿔 알림. 제어 창의 「마이크 켜기」로 다시 켬
- 스스로 끝나거나 대상 화면이 사라지면 방송 제어 창을 앞에 띄워 까닭을 보임
- 유튜브 쪽 종료: 유튜브 라이브가 구현될 때 같은 길(오류를 남기고 꺼짐)을 씀. 다시 연결을 몇 번 해 볼지는 그때 정함
- 앱을 끝내거나 마지막 창을 닫음: 방송 중이면 「방송 중입니다. 방송을 끄고 닫을까요?」를 물음. 지금의 저장 안 한 변경 확인 창과 같은 방식. 확인을 받은 뒤에만 방송을 끄고 닫음(「결정」 11번)

### 창·탭이 여럿일 때

- 방송은 앱 전체에 하나임. 모든 문서 창의 단추와 메뉴가 같은 상태를 보임
- 앱 화면만으로 방송 중인 창의 제목에만 「● 방송 중」을 붙여 어느 창이 나가는지 알림
- 탭 판(`leekh/docs-tab-pc`)이 들어오면 창 하나를 찍으므로 그 창에서 보이는 탭이 바뀌면 바뀐 탭이 나감. 「노출 위험」에 적은 남는 위험과 같음
- 홈 창처럼 툴바가 없는 창에서는 메뉴로만 켜고 끔

### 전체 화면·발표 모드

- 툴바가 안 보이므로 켜짐 동안 화면 구석에 작은 「방송 표시 창」을 띄움: 빨간 점, 「방송 중」, 끄기 단추
- 이 창은 따로 된 맨 위 창이고 방송 제어 창처럼 `WDA_EXCLUDEFROMCAPTURE`를 걸어 방송에 찍히지 않게 함(조사 근거 S19, 앱 화면만에서 따로 된 창이 안 찍히는지는 미확인)
- 끄기 `CmdOrCtrl+Shift+B`와 일시 정지 `CmdOrCtrl+Shift+H`(「결정」 13번)가 전체 화면에서도 먹어야 함. 메뉴 단축키가 전체 화면에서 동작하는지는 미확인이고 구현 때 승인받은 시험 P7에서 확인함. 안 되면 문서 창의 키 처리에서 같은 명령을 부름

### 실패 처리

| 경우 | 알림 방향 | 상태 | 다시 시도 |
| --- | --- | --- | --- |
| 캡처 시작 실패(대상 창 없음, WGC 오류) | 「화면을 잡지 못했습니다」와 원인 한 줄 | 꺼짐 + 오류 | 시작 확인 화면에서 다른 대상을 고름 |
| 마이크 없음·권한 꺼짐 | 「마이크를 찾지 못해 소리 없이 방송합니다」와 설정 여는 단추 | 켜짐(소리 없음) | 제어 창의 마이크 켜기 단추 |
| 부호기 없음 | 하드웨어 실패면 소프트웨어 부호기로 바꿔 알리지 않음. 둘 다 실패면 「영상 부호기를 쓸 수 없습니다」 | 꺼짐 + 오류 | 다시 시작. 반복되면 문의 안내 |
| 포트 47800 사용 중 | 「47800 포트를 다른 프로그램이 쓰고 있습니다」 | 꺼짐 + 오류 | 그 프로그램을 닫고 다시 시작 |
| LAN 연결 없음 | 「LAN에 연결되어 있지 않습니다」 | 꺼짐 + 오류 | 연결 뒤 다시 시작 |
| 공용 네트워크 프로필 | 안내하고 그대로 시작(「결정」 6번) | 켜짐 | 해당 없음 |
| 방화벽 | 시작 때는 알 수 없음. Windows 허용 창에 맡기고 1분 동안 접속이 없으면 안내(「결정」 1번) | 켜짐 | 해당 없음 |
| 유튜브 스트림 키 오류 | 「스트림 키를 확인하세요」. 키는 알림·기록에 적지 않음 | 꺼짐 + 오류 | 키를 고치고 다시 시작 |
| 진행 중 부호기·캡처 오류 | 한 번 다시 만들어 보고, 안 되면 「방송 중 오류가 나 방송을 끝냈습니다」 | 꺼짐 + 오류 | 다시 시작 |
| 끄기가 시간 안에 안 끝남 | 「방송을 완전히 정리하지 못했습니다. 문제가 계속되면 앱을 다시 켜세요」 | 꺼짐 + 오류 | 다시 시작. 포트가 남아 있으면 포트 사용 중 오류로 이어짐 |

- 마이크가 없거나 권한이 꺼져 있으면 소리 없이 방송하고 알림(「결정」 12번). 「마이크 기본 켜짐」(「결정」 4번)은 켤 수 있을 때의 기본값임
- 정리 차례: 캡처와 마이크를 먼저 멈춤(노출을 먼저 막음) → 시청자 페이지에 「방송이 끝났습니다」를 보냄 → 시청자 연결 닫기 → 부호기 → HTTP·UDP 소켓 → 토큰·6자리 코드 무효 → 방송 제어 창과 방송 표시 창 닫기 → 창 제목 되돌리기
- 시작 중에 실패하면 그때까지 만든 것만 같은 차례로 정리함
- 시작마다 제 표(`slot.rs`의 `Turn`)를 가짐. 10초를 넘겨 포기한 시작은 다음 시작이 있어도 되살아나지 않고 만든 것을 정리함
- 앱을 끝낼 때는 이미 끄는 중인 방송도 5초까지 기다려 시청자에게 끝났다는 말이 가게 함

### 시간 제한

- 모두 제안값이고 측정한 근거는 없음(미확인). 시험(TEST-PLAN P7, R1)에서 잰 값으로 고침

| 무엇 | 값 | 근거 |
| --- | --- | --- |
| 시작 전체 | 10초 | 캡처·부호기·포트 준비가 실제 PC에서는 1초 안쪽이라고 보고(미확인), Parallels 에뮬레이션의 느림을 넉넉히 둠. 그 이상 걸리면 사용자가 멈춘 줄 앎 |
| macOS 화면 캡처의 답 | 4초씩 | ScreenCaptureKit이 답하지 않으면 끝없이 기다리던 것을 막음(0.9.11, `CAST_ANSWER_WITHIN`). 시작에서 두 번(화면 목록, 캡처 시작) 기다려도 시작 전체 10초 안. 늦게 시작된 캡처는 바로 끔 |
| 첫 프레임 | 3초 | 15fps면 프레임 간격이 약 67ms(계산). 3초 동안 한 장도 안 오면 캡처 실패로 봄 |
| 끄기 | 5초 | 정리는 소켓·세션 닫기뿐이라 짧다고 봄(미확인). 넘으면 남은 것을 버리고 꺼짐으로 감 |
| 시청자 연결 끊김 | 30초 | WebRTC 동의 확인 만료 시간(조사 근거 S26) |
| 접속 없음 안내 | 1분 | 「방화벽」 권장 흐름의 값 |

## macOS

- ScreenCaptureKit으로 창이나 모니터를 찍음. 처음 쓸 때 「화면 기록」 권한을 묻고, 허용 뒤 앱을 다시 켜야 할 수 있음. `NSScreenCaptureUsageDescription`이 필요함(조사 근거 S20)
- 마이크는 cpal(CoreAudio)로 받고 `NSMicrophoneUsageDescription`이 필요함(조사 근거 S10)
- 부호화는 VideoToolbox H.264로 바꾸면 됨. 전송·서버·시청자 페이지·접속 제한은 그대로 씀
- 막히는 곳 없음: 캡처와 부호화를 운영체제별 모듈 뒤에 두면 나머지는 공통임. macOS 방화벽과 「로컬 네트워크」 권한이 서버에 어떻게 걸리는지는 미확인

## 코드 위치

- `src-tauri/src/capture/`: `mod.rs`(대상 = 창 또는 모니터, 프레임을 받는 쪽 여럿), `win.rs`. macOS는 `mac.rs`를 더함. 방송과 나중의 유튜브 라이브가 함께 씀. 유튜브 라이브는 아이디어로만 있음(`../../IDEAS.md` 「유튜브 라이브」)
- `src-tauri/src/broadcast/`: `mod.rs`(시작·멈춤·상태), `encode_win.rs`, `audio.rs`, `rtc.rs`, `http.rs`, `access.rs`. macOS는 `encode_mac.rs`를 더함
- 시청자 페이지는 앱 문서 창과 따로 `src-tauri/broadcast-viewer/`에 두고 Rust가 묶어서 줌. Tauri 프런트엔드 빌드와 CSP에 영향이 없음
- Tauri 명령 `broadcast_start`, `broadcast_stop`, `broadcast_pause`, `broadcast_status`, `broadcast_kick`과 이벤트 `broadcast-state`를 더하고, 상위 문서의 원칙대로 `build.rs`의 `AppManifest::commands`와 capability로 홈·문서 창만 부르게 함
- 방송 제어는 시작 확인 화면을 겸하는 작은 창 하나(`broadcast`)와 전체 화면용 방송 표시 창. 메뉴 「방송」은 `menu.rs`, 툴바 단추는 `src/platform/`

## 구현 단계

- 단계마다 승인받은 시험 범위 안에서만 확인함. 단계 하나가 커밋 하나에서 몇 개

1. 크레이트 고르기: 결과는 [`CRATES.md`](CRATES.md). 코드 없음
2. 방송 모듈 뼈대와 설정(어댑터·포트·화질 고르기, 방송마다 송출 화면 고르기), 상태와 `broadcast-state` 이벤트, 메뉴 「방송」과 툴바 단추. 실제 캡처 없이 단계만 바뀌는 가짜 방송으로 그림이 상태를 따르게 만듦. 네트워크·캡처 없음. 이때 Windows x64 빌드 점검 1회(`TEST-PLAN.md` B1, 승인 전)
3. 캡처 모듈: WGC 창 캡처(`CreateForWindow`)와 모니터 캡처(`CreateForMonitor`), 창 크기 바뀜·최소화 처리, 고정 크기 안에 맞춰 줄이기. 프레임 수만 기록
4. Media Foundation H.264 부호화. 하드웨어·소프트웨어 MFT 고르기
5. HTTP 서버, 시청자 페이지, WHEP 신호, str0m 영상 전송(시청자 1명)
6. 마이크와 Opus
7. 접속 제한: 토큰과 QR, 6자리 코드와 틀린 코드 제한, 서브넷, 최대 30명, 끊기
8. 방화벽·네트워크 프로필 안내와 마이크 권한 안내
9. 노출 방지: 시작 확인(송출 화면 고르기 포함), 일시 정지, 제어 창 캡처 제외, 표시, 전체 화면용 방송 표시 창
10. 실패 처리와 시간 제한, 스스로 바뀌는 경우(대상 창 닫힘, 네트워크 끊김)
11. 시청자 여러 명과 키프레임 요청 묶기
12. macOS 캡처·부호화

## 결정

- 번호는 처음 초안의 번호를 그대로 씀. 다른 절과 `TEST-PLAN.md`가 이 번호로 가리킴

### 정해진 것

- 주인 결정(2026-12-20). 10~14번은 「켜기·끄기와 상태」 절에서 나온 것
- 지원 Windows: 11 이상(주인 결정 2026-12-20). 앱 전체에 적용하며
- 1번 방화벽: Windows 허용 창에 맡기고 앱은 안내만 함. 앱이 UAC로 규칙을 넣는 대안은 쓰지 않음
- 3번 평문 `http` 신호의 위험(같은 Wi-Fi에서 토큰이 보임): 교실 LAN에서 받아들임. 자체 서명 HTTPS는 쓰지 않음
- 8번 문서 위치: `docs/broadcast/`에 그대로 둠
- 2번 접속 방식: 토큰 주소와 QR, 6자리 코드 입력을 모두 지원함
- 4번 마이크: 방송 시작 때 켜짐
- 5번 화질: 방송자가 설정에서 고름. 기본 1080p 30fps, 선택지 1080p 15fps, 720p 30fps, 720p 15fps, 고른 값을 기억함(주인 결정 2026-12-23, 0.9.11)
  - 까닭: 방송이 흐리고 끊긴다는 주인 말. 슬라이드와 판서만 보면 되지만 끊김이 없어야 함
  - 넣지 않은 것: GPU 변환, 새 코덱, 시청자마다 다른 화질
  - 앞선 기본값: 1080p 15fps, 2026-12-22부터 720p 15fps
- 6번 공용 네트워크 프로필: 안내하고 그대로 시작함. 앱이 프로필을 바꾸지 않음
- 9번 송출 화면(2026-12-20): 방송을 시작할 때마다 「앱 화면만 / 모니터 전체」를 고름. 처음 골라진 값은 「앱 화면만」. 처음 요구의 「모니터 전체 화면」을 바꿈. 캡처 모듈은 방송과 유튜브 라이브 아이디어가 함께 쓰게 짬
- 10번 대상 창이 닫히거나 모니터가 빠지면: 검은 화면으로 일시 정지함. 시청자 연결은 유지하고, 다른 대상을 고르면 다시 내보냄
- 11번 방송 중 앱 끝내기·마지막 창 닫기: 확인을 물은 뒤 닫음
- 12번 마이크가 없거나 권한이 꺼져 있으면: 소리 없이 방송하고 알림
- 13번 단축키: 화면 방송 켜기·끄기 `CmdOrCtrl+Shift+B`(Windows `Ctrl+Shift+B`), 일시 정지 `CmdOrCtrl+Shift+H`(Windows `Ctrl+Shift+H`)로 확정함(주인 결정 2026-12-20)
- 14번 유튜브 라이브가 생긴 뒤: 툴바 단추를 화면 방송과 유튜브 라이브로 나눔. 두 방송은 동시에 켜지 않고 한 번에 하나만 켬
- 빌드 점검: Windows x64 빌드는 GitHub Actions로 함

### 남은 것

- 7번 실제 Windows 11 x64 PC와 시청자 기기(몇 대, 어떤 브라우저) 마련

## 출처

- 모두 2026-12-20에 검색 결과와 소개 글로 읽음. 페이지 원문 전체를 연 것은 아님
- S1: GraphicsCaptureSession.IsBorderRequired, https://learn.microsoft.com/en-us/uwp/api/windows.graphics.capture.graphicscapturesession.isborderrequired
- S2: 화면 캡처(Windows 앱 개발), https://learn.microsoft.com/en-us/windows/apps/develop/media-authoring-processing/screen-capture
- S3: IDXGIOutputDuplication::AcquireNextFrame, https://learn.microsoft.com/en-us/windows/win32/api/dxgi1_2/nf-dxgi1_2-idxgioutputduplication-acquirenextframe
- S4: windows-capture 크레이트, https://docs.rs/crate/windows-capture/latest , https://github.com/NiiightmareXD/windows-capture
- S5: scap, https://docs.rs/crate/scap/0.0.8/source/README.md / xcap, https://docs.rs/crate/xcap/0.9.8/source/README.md
- S6: H.264 Video Encoder, https://learn.microsoft.com/en-us/windows/win32/medfound/h-264-video-encoder / CODECAPI_AVLowLatencyMode, https://learn.microsoft.com/windows/win32/medfound/codecapi-avlowlatencymode
- S7: NVIDIA 개발자 포럼, NVENC H.264 Encoder MFT latency, https://forums.developer.nvidia.com/t/nvenc-h-264-encoder-mft-latency-increases-when-framerate-is-limited/63930
- S8: RFC 7742 WebRTC Video Processing and Codec Requirements, https://www.rfc-editor.org/rfc/rfc7742
- S9: openh264 크레이트 README, https://docs.rs/crate/openh264/0.9.3/source/README.md
- S10: cpal README와 WASAPI 소스, https://docs.rs/crate/cpal/latest , https://github.com/rustaudio/cpal
- S11: RFC 7874 WebRTC Audio Codec and Processing Requirements, https://www.rfc-editor.org/rfc/rfc7874
- S12: str0m, https://docs.rs/crate/str0m/latest / ICE-lite 한 소켓 SFU 예(sfu 크레이트), https://docs.rs/crate/sfu/0.4.0
- S13: webrtc-rs v0.17 기능 동결 글, https://webrtc.rs/blog/2026/01/31/webrtc-v0.17.0-feature-freeze-sansio-shift.html
- S14: MDN VideoDecoder() 생성자, https://developer.mozilla.org/en-US/docs/Web/API/VideoDecoder/VideoDecoder
- S15: discuss-webrtc, 사설 IP를 mDNS 이름으로 바꿈, https://groups.google.com/g/discuss-webrtc/c/6stQXi72BEU
- S16: Windows 마이크 앱 권한, https://support.microsoft.com/en-us/windows/turn-on-app-permissions-for-your-microphone-94991183-f69d-b4cf-4679-c98ca45f577a
- S17: Windows 방화벽 규칙, https://learn.microsoft.com/windows/security/operating-system-security/network-security/windows-firewall/rules
- S18: Apple, Enabling Low-Latency HLS, https://developer.apple.com/documentation/http-live-streaming/enabling-low-latency-http-live-streaming-hls / WWDC19 502, https://developer.apple.com/videos/play/wwdc2019/502/
- S19: SetWindowDisplayAffinity, https://learn.microsoft.com/en-us/windows/win32/api/winuser/nf-winuser-setwindowdisplayaffinity
- S20: ScreenCaptureKit, Capturing screen content in macOS, https://developer.apple.com/documentation/screencapturekit/capturing-screen-content-in-macos
- S21: IGraphicsCaptureItemInterop::CreateForWindow, https://learn.microsoft.com/en-us/windows/win32/api/windows.graphics.capture.interop/nf-windows-graphics-capture-interop-igraphicscaptureiteminterop-createforwindow / 인터페이스, https://learn.microsoft.com/en-us/windows/win32/api/windows.graphics.capture.interop/nn-windows-graphics-capture-interop-igraphicscaptureiteminterop
- S22: Direct3D11CaptureFramePool(`Recreate`), https://learn.microsoft.com/en-us/uwp/api/windows.graphics.capture.direct3d11captureframepool
- S23: WebRTC `wgc_capture_session.cc`, https://webrtc.googlesource.com/src/+/main/modules/desktop_capture/win/wgc_capture_session.cc / OBS `winrt-capture.cpp`, https://sources.debian.org/src/obs-studio/32.0.4%2Bds1-1/libobs-winrt/winrt-capture.cpp
- S24: Tauri 2 창 메뉴 안내, https://v2.tauri.app/learn/window-menu/ / `CheckMenuItem` 소스, https://docs.rs/crate/tauri/2.9.1/source/src/menu/check.rs
- S25: GraphicsCaptureItem 클래스(`Closed` 이벤트), https://learn.microsoft.com/en-us/uwp/api/windows.graphics.capture.graphicscaptureitem
- S26: RFC 7675 STUN Usage for Consent Freshness, https://www.rfc-editor.org/rfc/rfc7675
- S27: MDN RTCRtpReceiver.jitterBufferTarget, https://developer.mozilla.org/en-US/docs/Web/API/RTCRtpReceiver/jitterBufferTarget (2026-12-23 검색 결과로 읽음)
