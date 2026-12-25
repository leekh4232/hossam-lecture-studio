# 화면 방송 크레이트 고르기

- 결론: 캡처와 부호화는 `windows` 0.62 직접 호출, WebRTC는 str0m 0.26.0과 순수 Rust 암호(`rust-crypto`), 소리는 `opus` 0.4.0, HTTP는 이미 의존성에 있는 `hyper` 1, QR은 `qrcodegen` 1.8.0을 고름. 라이선스는 모두 허용형(MIT, Apache-2.0, BSD-3-Clause)이라 AGPL-3.0-or-later 저장소에 걸리는 것이 없다고 봄
- 상태: 구현 1단계 문서(2026-12-20). crates.io API, docs.rs 소스 화면, 공식 문서만 읽음. `cargo` 명령, 클론, 빌드는 하지 않아 실제로 묶이는지와 크기는 모두 미확인
- 설계는 [`ARCHITECTURE.md`](ARCHITECTURE.md), 시험은 [`TEST-PLAN.md`](TEST-PLAN.md). 표기(조사 근거, 계산, Parallels 관찰, 미확인)도 같음

## 고른 것

| 쓰임 | 고른 크레이트 | 판(발행일) | 라이선스 |
| --- | --- | --- | --- |
| 화면·H.264 | `windows` | 0.62(Tauri와 같은 줄) | MIT OR Apache-2.0 |
| WebRTC | `str0m` | 0.26.0(2026-11-22) | MIT OR Apache-2.0 |
| DTLS·SRTP 암호 | `str0m`의 `rust-crypto` 기능 | `str0m-rust-crypto` 0.7.0 | MIT OR Apache-2.0 |
| Opus | `opus` | 0.4.0(2026-08-23) | MIT/Apache-2.0, libopus는 BSD-3-Clause |
| HTTP | `hyper` + `hyper-util` | 1.13.1 / 0.1.22(저장소 `Cargo.lock`) | MIT |
| QR | `qrcodegen` | 1.8.0(2022-04-17) | MIT |

- 판·발행일·라이선스는 crates.io API에서 읽음(조사 근거 C1). `hyper`는 저장소 `src-tauri/Cargo.lock`의 값임
- 마이크 입력 `cpal` 0.18.2(2026-08-16, Apache-2.0)는 설계에서 이미 정함(조사 근거 C1)

## 라이선스

- 이 저장소는 `AGPL-3.0-or-later`임(조사 근거, `src-tauri/Cargo.toml`의 `license`, 저장소 `LICENSE`)
- 고른 크레이트의 라이선스는 MIT, Apache-2.0, BSD-3-Clause뿐임(조사 근거 C1, C12)
- Apache-2.0은 GPLv3과 함께 쓸 수 있음(조사 근거 C2). MIT(Expat)와 BSD-3-Clause는 FSF 목록에서 허용형으로 묶이나, GPL·AGPL과 함께 쓸 수 있다는 항목 원문은 이번에 읽지 못함(미확인)
- 걸리는 것: 찾지 못함. 다만 libopus(BSD-3-Clause)와 Apache-2.0 크레이트는 배포물에 저작권 표시와 라이선스 본문을 넣어야 함. 상위 `ARCHITECTURE.md`가 계획한 `THIRD_PARTY_NOTICES.md`에 더함
- H.264 특허: Media Foundation 부호기는 Windows에 들어 있는 것을 부르므로 앱이 부호기 코드를 배포하지 않음. openh264를 버린 까닭은 `ARCHITECTURE.md` 「영상 부호화」. 특허 판단 자체는 법률 검토가 아니라 미확인

## 캡처와 부호화

### 고름: `windows` 0.62 직접 호출

- Tauri가 이미 `windows` 0.62.2를 씀(조사 근거, 저장소 `Cargo.lock`). 같은 줄을 쓰면 크레이트가 두 벌 들어가지 않음. 최신은 0.101.0(2026-11-30)이지만 섞으면 두 벌이 됨(조사 근거 C1, C3)
- 필요한 기능 이름 `Graphics_Capture`, `Win32_Media_MediaFoundation`이 있음(조사 근거 C3, 0.101.0 기준. 0.62에서 `Graphics_Capture`는 `windows-capture`의 의존성 목록으로 확인, `Win32_Media_MediaFoundation`은 0.62에서 미확인)
- 부호기에서 H.264 NAL 단위를 바로 받아 RTP로 보내야 함. Media Foundation MFT를 직접 부르면 저지연 설정과 키프레임 요청을 직접 다룰 수 있음
- Windows x64 빌드에 더 필요한 것: 없음. 미리 만든 바인딩이라 C 컴파일러가 따로 필요 없음(미확인, 지금 앱도 같은 크레이트로 빌드됨)
- 크기: 쓰는 함수만 묶여 수백 KB 안쪽일 것으로 어림함(미확인)

### 버림: `windows-capture` 2.0.1

- 2.0.1(2026-08-08), MIT, 내려받기 약 410만(조사 근거 C1)
- 의존성 `windows` 0.62.2, `rayon`, `parking_lot`, `thiserror`, `windows-future`(조사 근거 C4). `rayon`이 새로 들어옴(저장소 `Cargo.lock`에 없음)
- 내장 부호기는 `VideoEncoder::new(...)`로 MP4 파일에 쓰거나 스트림으로 내보내는 녹화용이고, 기능 목록은 `Media_Transcoding`임(조사 근거 C4). 프레임마다 NAL을 받는 저지연 쓰임새에 맞는지 문서에 없음(미확인)
- 모니터 고르기는 `Monitor::primary()` 예시만 보임(조사 근거 C4). 모니터 여러 대 고르기는 미확인
- 최소 Windows 판이 적혀 있지 않음(조사 근거 C4)
- 캡처 쪽 코드는 직접 짤 때 참고로 읽음

## WebRTC

### 고름: `str0m` 0.26.0

- 2026-11-22 발행, 내려받기 약 420만, `rust-version = "1.89.0"`, 2024 판(조사 근거 C1, C5). 이 저장소 CI는 Rust 1.100.1을 씀(조사 근거, `.github/workflows/build.yml`)
- README가 「str0m as a server SFU」 쓰임새와 미디어 서버 부품 쓰임을 적음(조사 근거 C5). 앱이 송신자이고 한 UDP 소켓으로 30명을 받는 설계와 맞음
- sans-I/O라 내부 스레드가 없고 소켓을 앱이 쥠(조사 근거 C5). Tauri가 이미 쓰는 tokio에 붙이기 쉬움
- README는 h264·opus를 「Frame」으로 내보낸다고 적음(조사 근거 C5). ICE-lite는 시험 대상 이름 `ice-lite-connectivity`로만 보였고 README에 설명이 없음(미확인, 구현 5단계에서 소스로 확인)
- README가 Windows·Linux·macOS x86_64·aarch64를 「Compiled」, 「Tested」로 적음(조사 근거 C5)
- 위험: 예제 서버는 「not intended for production use or heavy load」라고 적혀 있음(조사 근거 C5). 라이브러리 자체가 아니라 예제에 대한 말임
- 크기: 이번에 고른 판의 크레이트 압축 크기는 6,211,777바이트지만 시험·예제 자료가 섞여 앱 크기와 상관이 약함(조사 근거 C1). 묶이는 코드는 수백 KB~1MB로 어림함(미확인)

### 버림: `webrtc`(webrtc-rs) 0.21.4

- 2026-12-14 발행, 내려받기 약 1,150만(조사 근거 C1)
- 0.17까지의 tokio 묶음 구조를 버리고 0.20부터 sans-I/O `rtc` 크레이트 위로 다시 짬. 0.17은 버그 수정만 함(조사 근거 S13, C6)
- 기본 기능은 `runtime-tokio`, `crypto-ring`. DTLS는 rustls 바탕, 암호는 ring 또는 aws-lc-rs(조사 근거 C6). OpenSSL은 없음
- 버린 까닭: 새 구조가 나온 지 1년이 안 되고 0.x라 판마다 API가 바뀔 수 있음(조사 근거 C6). 서버 SFU로 쓴 사례가 README에 적힌 쪽은 str0m임. 브라우저 API 모양(PeerConnection)이라 이 설계에 필요 없는 층이 더 있음

## 암호 백엔드

### str0m 선택지

- 기능 목록(조사 근거 C5): `aws-lc-rs`(기본), `rust-crypto`, `openssl`, `openssl-dimpl`, `apple-crypto`, `wincrypto`, `vendored`(`str0m-openssl`로 넘김)
- 여러 개를 켜면 aws-lc-rs, rust-crypto, openssl-dimpl, openssl, apple-crypto, wincrypto 차례로 고름. 기본 기능을 끄면 백엔드를 직접 정해야 함(조사 근거 C5)
- OpenSSL은 기본이 아님. 켜지 않으면 들어오지 않음(조사 근거 C5)
- README 각주의 「Windows where we also require openssl」은 같은 README의 백엔드 표(wincrypto = dimpl + Windows CNG)와 맞지 않아 예전 글로 봄(미확인)

| 백엔드 | 무엇 | Windows x64 빌드에 더 필요한 것 |
| --- | --- | --- |
| `rust-crypto`(고름) | 순수 Rust(`aes-gcm`, `p256`, `sha2` 등)와 DTLS 구현 `dimpl` | 없음(조사 근거 C7) |
| `wincrypto` | Windows CNG와 `dimpl`, DTLS 1.2·1.3 | 없음, `windows` 0.62 씀(조사 근거 C8) |
| `aws-lc-rs`(기본) | AWS-LC(C) | MSVC 같은 C 컴파일러. NASM은 미리 만든 오브젝트로 대신함(조사 근거 C9, C10) |
| `openssl` | OpenSSL, DTLS 1.2만 | `vendored`면 OpenSSL을 소스로 빌드. 필요한 도구는 미확인 |

### 고름: `rust-crypto`

- C 도구가 필요 없고 Windows·macOS에서 같은 코드가 돎. 운영체제마다 암호 백엔드를 바꾸면 시험 조합이 늘어남
- AES는 `aes` 크레이트가 CPU의 AES 명령을 쓰는지가 성능을 가름. `ARCHITECTURE.md`의 SRTP 계산(30명 약 9.5MB/s)은 이 전제를 씀(미확인)
- 위험: `str0m-rust-crypto`의 성숙도 설명은 읽지 못함(미확인). 문제가 나오면 Windows는 `wincrypto`, macOS는 `apple-crypto`로 바꿈. 기능 하나만 바꾸면 됨

### 버림

- `aws-lc-rs`(기본): C 컴파일러가 필요하고 AWS-LC가 통째로 들어와 가장 클 것으로 봄(크기 미확인). 순수 Rust로 되는 일에 C 빌드를 더할 까닭이 없음
- `openssl`: DTLS 1.2만이고 정적 빌드 도구가 미확인
- `wincrypto`: 버리지 않고 대체로 둠. 처음부터 고르지 않은 까닭은 macOS에서 다른 백엔드가 필요해서임

## Opus

### 고름: `opus` 0.4.0

- 2026-08-23 발행, MIT/Apache-2.0, 내려받기 약 550만(조사 근거 C1)
- 의존성은 `opusic-sys` 0.7.3 하나(조사 근거 C11). `opusic-sys` 최신 0.7.9는 libopus 1.6.1을 묶고 BSD-3-Clause임(조사 근거 C12)
- Windows x64 빌드에 더 필요한 것: CMake와 C 컴파일러. 기본 기능 `bundled`가 libopus를 CMake로 빌드함(조사 근거 C11, C12). Rust MSVC 빌드에 쓰는 Visual Studio Build Tools에 C 컴파일러가 함께 있다고 봄(미확인). GitHub Actions Windows 실행기에 CMake가 깔려 있는지는 미확인
- 크기: libopus 부호기·복호기 정적 묶음으로 수백 KB로 어림함(미확인). 부호기만 쓰지만 링커가 안 쓰는 복호기를 얼마나 빼는지 미확인

### 버림

- `audiopus` 0.2.0(2019-10-11)과 `audiopus_sys` 0.2.2(2021-04-22): 4년 넘게 새 판이 없고 Opus 1.3을 묶음. 빌드에 CMake가 필요한 것은 같음(조사 근거 C1, C13)
- `opus2` 0.4.0(2026-03-26): 기본이 `libopus_sys`(Opus 1.5, CMake 빌드)이고 순수 Rust 백엔드 `mousiki`를 고를 수 있음(조사 근거 C14). 내려받기 약 39만으로 `opus`보다 적고, `mousiki`의 부호기 품질은 미확인
- `unsafe-libopus` 0.2.0(2024-06-23, BSD-3-Clause): libopus 1.3.1을 c2rust로 옮겨 C 도구가 필요 없음. 대부분 `unsafe`이고 작성자 측정으로 약 20% 느리며, `opus`에 붙이려면 git 포크를 써야 함(조사 근거 C15). CMake를 쓸 수 없을 때의 대체로 둠
- `magnum-opus` 0.3.2(2020-06-06): 6년 넘게 새 판이 없음(조사 근거 C1)

## HTTP 서버

### 고름: `hyper` 1과 `hyper-util`

- 저장소 `Cargo.lock`에 `hyper` 1.13.1, `hyper-util` 0.1.22, `http-body-util` 0.1.5가 이미 있음. `tauri`가 의존하는 `reqwest`를 통해 들어옴(조사 근거, 저장소 `Cargo.lock`). 이 코드가 지금 실행 파일에 실제로 묶여 있는지는 미확인
- Tauri가 `tokio`를 선택 아닌 의존성으로 씀(조사 근거 C16). 저장소 `Cargo.lock`의 `tokio`는 1.54.2
- 필요한 길이 셋뿐임(시청자 페이지, `POST /whep`, 끊김 알림). 라우터 없이 `match`로 충분함
- Windows x64 빌드에 더 필요한 것: 없음(순수 Rust)
- 크기: 이미 묶여 있으면 서버 쪽 코드만 수십~수백 KB, 아니면 더 큼(미확인)

### 버림

- `axum` 0.8.9(2026-04-14, MIT): 기본이 tokio·hyper 위라 같은 바탕에 라우터 층을 더함(조사 근거 C1, C17). 길이 셋이면 필요 없음. 길이 늘면 다시 봄
- `tiny_http` 0.12.0(2022-10-06): tokio가 필요 없지만 연결마다 스레드 풀의 스레드 하나를 씀(조사 근거 C18). 4년 넘게 새 판이 없고 tokio가 이미 있어 얻는 것이 없음
- `astra` 0.4.0(2024-11-07): 내려받기 약 1.9만으로 적음(조사 근거 C1)

## QR

### 고름: `qrcodegen` 1.8.0

- 2022-04-17 발행, MIT, 의존성 없음(조사 근거 C1, C19). QR 규격이 바뀌지 않아 새 판이 없는 것이 문제 되지 않는다고 봄(미확인)
- 결과는 칸 배열이라 SVG 문자열은 직접 만들어 방송 제어 창(웹뷰)에 넘김. 수십 줄로 어림함(미확인)
- Windows x64 빌드에 더 필요한 것: 없음
- 크기: 수십 KB로 어림함(미확인)

### 버림

- `qrcode` 0.15.0(2026-11-19): 기본 기능이 `image` 크레이트를 끌고 옴. `default-features = false`로 끌 수 있으나 `passively-maintained` 표시가 있음(조사 근거 C20). 쓸 만한 대체임
- `fast_qr` 0.15.0(2026-12-15, MIT): `svg` 기능이 의존성 없이 SVG를 줌(조사 근거 C21). API를 읽지 못해 미확인. `qrcodegen`에 문제가 있으면 다음 후보

## Windows x64 빌드

- 새로 필요한 도구는 CMake 하나(libopus 빌드)뿐임. 나머지는 순수 Rust이거나 이미 쓰는 `windows` 크레이트임
- 미리 만든 바이너리나 NASM은 필요 없음. `aws-lc-rs`를 고르지 않아서임
- CMake가 없으면 `unsafe-libopus`로 바꿔 C 도구 없이 빌드할 수 있음
- 확인 방법: 구현 2단계 때 GitHub Actions 빌드 1회(`TEST-PLAN.md` B1, 승인 전)

## 앱 크기

- 지금 실행 파일 8,219,648바이트, 설치 파일 5,995,358바이트(Parallels 관찰, 상위 `ARCHITECTURE.md` 「Windows 설치와 파일 연결」)
- 어림(모두 미확인): `windows` 기능 수백 KB, str0m과 `rust-crypto` 1~1.5MB, libopus 수백 KB, HTTP 수십 KB~수백 KB, QR 수십 KB. 합쳐 약 1.5~3MB
- `ARCHITECTURE.md` 「앱 크기」의 2~5MB 어림 안쪽이며, 아래쪽으로 좁힌 까닭은 OpenSSL·AWS-LC를 묶지 않아서임
- 실제 값은 빌드 뒤 `cargo bloat` 같은 도구로만 알 수 있음. 빌드는 승인 대상임

## 확인하지 못한 것

- 고른 판이 실제로 함께 묶이는지(`cargo` 명령을 쓰지 않음)
- `windows` 0.62에 `Win32_Media_MediaFoundation` 기능 이름이 있는지(0.101.0에서만 봄)
- str0m의 ICE-lite 지원과 그 설정 방법
- `str0m-rust-crypto`의 성숙도와 AES 하드웨어 가속
- GitHub Actions Windows 실행기의 CMake
- `hyper`가 지금 실행 파일에 묶여 있는지
- 모든 크기 값

## 출처

- 모두 2026-12-20에 읽음. S 번호는 `ARCHITECTURE.md` 「출처」의 번호
- C1: crates.io API `https://crates.io/api/v1/crates/<이름>`(windows-capture, windows, str0m, webrtc, rtc, opus, audiopus, audiopus_sys, opus2, unsafe-libopus, magnum-opus, tiny_http, axum, hyper, astra, qrcode, fast_qr, qrcodegen, cpal)
- C2: FSF 라이선스 목록, https://www.gnu.org/licenses/license-list.html / Apache GPL 호환 안내, https://apache.org/licenses/GPL-compatibility.html
- C3: windows `Cargo.toml`, https://docs.rs/crate/windows/latest/source/Cargo.toml
- C4: windows-capture `Cargo.toml`과 README, https://docs.rs/crate/windows-capture/latest/source/Cargo.toml , https://docs.rs/crate/windows-capture/latest/source/README.md
- C5: str0m `Cargo.toml`과 README, https://docs.rs/crate/str0m/latest/source/Cargo.toml , https://docs.rs/crate/str0m/latest/source/README.md , https://github.com/algesten/str0m
- C6: webrtc·rtc `Cargo.toml`, https://docs.rs/crate/webrtc/latest/source/Cargo.toml , https://docs.rs/crate/rtc/latest/source/Cargo.toml
- C7: str0m-rust-crypto `Cargo.toml`, https://docs.rs/crate/str0m-rust-crypto/latest/source/Cargo.toml
- C8: str0m-wincrypto `Cargo.toml`과 README, https://docs.rs/crate/str0m-wincrypto/latest/source/Cargo.toml
- C9: aws-lc-rs Windows 요구 사항, https://aws.github.io/aws-lc-rs/requirements/windows.html
- C10: str0m-aws-lc-rs `Cargo.toml`, https://docs.rs/crate/str0m-aws-lc-rs/latest/source/Cargo.toml
- C11: opus `Cargo.toml`과 README, https://docs.rs/crate/opus/latest/source/Cargo.toml
- C12: opusic-sys `Cargo.toml`과 README, https://docs.rs/crate/opusic-sys/latest/source/Cargo.toml
- C13: audiopus_sys `Cargo.toml`과 README, https://docs.rs/crate/audiopus_sys/latest/source/README.md
- C14: opus2·libopus_sys `Cargo.toml`, https://docs.rs/crate/opus2/latest/source/Cargo.toml , https://docs.rs/crate/libopus_sys/latest/source/README.md
- C15: unsafe-libopus README, https://docs.rs/crate/unsafe-libopus/latest/source/README.md
- C16: tauri `Cargo.toml`, https://docs.rs/crate/tauri/latest/source/Cargo.toml
- C17: axum `Cargo.toml`, https://docs.rs/crate/axum/latest/source/Cargo.toml
- C18: tiny_http README, https://docs.rs/crate/tiny_http/latest/source/README.md
- C19: qrcodegen `Cargo.toml`, https://docs.rs/crate/qrcodegen/latest/source/Cargo.toml
- C20: qrcode `Cargo.toml`, https://docs.rs/crate/qrcode/latest/source/Cargo.toml
- C21: fast_qr `Cargo.toml`, https://docs.rs/crate/fast_qr/latest/source/Cargo.toml
