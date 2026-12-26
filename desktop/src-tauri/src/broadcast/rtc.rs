//! The WebRTC of a broadcast (docs/broadcast/ARCHITECTURE.md 「서버」): the app
//! sends, each viewer's browser receives. One UDP socket for every viewer,
//! str0m in ICE-lite answering the browser's checks; the picture is encoded
//! once and only encrypted and sent for each. A data channel tells each
//! viewer's page whether the broadcast is paused, the microphone on, or the
//! broadcast over.
//!
//! str0m paces only with its bandwidth estimation, whose bursts of 40 ms and
//! falling estimate suit no single encoding for all, so the picture's packets
//! wait in a queue of each viewer and the loop sends them a little at a time
//! (`Pace`); all else goes out at once.
//!
//! str0m's rule: every change of an `Rtc` is followed by draining its output
//! to a timeout before the next (`Client::drain`).

use std::collections::VecDeque;
use std::io::ErrorKind;
use std::net::{SocketAddr, UdpSocket};
use std::sync::mpsc::{Receiver, TryRecvError};
use std::sync::Arc;
use std::time::{Duration, Instant};

use str0m::change::SdpOffer;
use str0m::channel::ChannelId;
use str0m::crypto::CryptoProvider;
use str0m::format::Codec;
use str0m::media::{Frequency, MediaKind, MediaTime, Mid, Pt};
use str0m::net::{Protocol, Receive, Transmit};
use str0m::{Candidate, Event, IceConnectionState, Input, Output, Rtc};

use super::access::Subnet;

/// A viewer whose browser has not connected by then is let go.
const JOIN_WITHIN: Duration = Duration::from_secs(15);
/// The longest the loop sleeps, so media goes out on time, and how long
/// while the picture's packets wait to be sent.
const WAIT_AT_MOST: Duration = Duration::from_millis(5);
const SEND_EVERY: Duration = Duration::from_millis(1);
/// The packets of a picture go out spread over so long, less than the 33 ms
/// to the next one at 30 fps.
const SPREAD: Duration = Duration::from_millis(25);
/// A viewer's packets of the picture waiting (about 1.2 MB, several key frames) past which
/// the network is not taking them: they are dropped, and its browser asks again.
const WAITING_AT_MOST: usize = 1000;
/// Packets kept to be sent again when a browser misses them, and for how long.
const RESEND_PACKETS: usize = 1000;
const RESEND_WITHIN: Duration = Duration::from_secs(3);
/// The most datagrams read in a turn of the loop, so that sending goes on.
const READ_AT_MOST: usize = 256;

/// What the loop is told.
pub enum ToRtc {
    Viewer(u32, Box<Rtc>),
    /// H.264 in Annex B, and whether it starts a GOP.
    Video {
        data: Arc<[u8]>,
        key: bool,
        at: Instant,
    },
    /// An Opus packet, and the samples (48 kHz) before it.
    Audio {
        data: Arc<[u8]>,
        samples: u64,
        at: Instant,
    },
    /// What each viewer's page is told (JSON), now and as it connects.
    Say(String),
    Kick(u32),
    Stop,
}

/// What the loop tells.
pub enum FromRtc {
    Joined(u32),
    Left(u32),
    /// A viewer needs a key frame, to start or after a loss.
    WantsKey,
}

/// An `Rtc` for a browser's offer, on the UDP socket at `udp`, and its answer.
pub fn answer(
    offer: &str,
    udp: SocketAddr,
    provider: &Arc<CryptoProvider>,
) -> Result<(Rtc, String), String> {
    let offer = SdpOffer::from_sdp_string(offer).map_err(|e| e.to_string())?;
    let mut rtc = Rtc::builder()
        .set_crypto_provider(provider.clone())
        .set_ice_lite(true)
        .clear_codecs()
        .enable_h264(true)
        .enable_opus(true, false)
        .build(Instant::now());
    let candidate = Candidate::host(udp, "udp").map_err(|e| e.to_string())?;
    rtc.add_local_candidate(candidate);
    let answer = rtc
        .sdp_api()
        .accept_offer(offer)
        .map_err(|e| e.to_string())?
        .to_sdp_string();
    if !takes_picture(&answer) {
        return Err("the browser takes no H.264 of the broadcast's kind".into());
    }
    Ok((rtc, answer))
}

/// Whether `answer` (SDP) has a video format the picture is sent in; without
/// one the browser would connect and show black.
fn takes_picture(answer: &str) -> bool {
    let video = answer
        .split("\nm=")
        .find(|part| part.starts_with("video "))
        .unwrap_or("");
    let formats = |start: &'static str| {
        let lines = video
            .lines()
            .filter_map(move |line| line.strip_prefix(start));
        lines.filter_map(|line| line.split_once(' '))
    };
    formats("a=rtpmap:").any(|(pt, codec)| {
        codec.starts_with("H264/")
            && formats("a=fmtp:").any(|(of, how)| {
                of == pt
                    && how.contains("packetization-mode=1")
                    && how.contains("profile-level-id=42e0")
            })
    })
}

struct Client {
    id: u32,
    rtc: Rtc,
    made: Instant,
    joined: bool,
    video: Option<(Mid, Pt)>,
    audio: Option<(Mid, Pt)>,
    channel: Option<ChannelId>,
    /// Whether a key frame went out, before which the others are of no use.
    keyed: bool,
    next: Instant,
    /// The picture's packets, which `Pace` sends.
    waiting: VecDeque<Transmit>,
}

impl Client {
    fn new(id: u32, rtc: Rtc) -> Self {
        let now = Instant::now();
        Self {
            id,
            rtc,
            made: now,
            joined: false,
            video: None,
            audio: None,
            channel: None,
            keyed: false,
            next: now,
            waiting: VecDeque::new(),
        }
    }

    /// Drains the output: sends what goes out on `socket`, or without one
    /// keeps it waiting, takes the events, keeps the next timeout.
    fn drain(&mut self, socket: Option<&UdpSocket>, said: &str, tell: &dyn Fn(FromRtc)) {
        while self.rtc.is_alive() {
            match self.rtc.poll_output() {
                Ok(Output::Timeout(at)) => {
                    self.next = at;
                    return;
                }
                Ok(Output::Transmit(out)) => {
                    if !socket.is_some_and(|socket| sent(socket, &out)) {
                        self.waiting.push_back(out);
                    }
                }
                Ok(Output::Event(event)) => self.event(event, said, tell),
                Err(e) => {
                    eprintln!("a viewer's WebRTC failed: {e}");
                    self.rtc.disconnect();
                }
            }
        }
    }

    /// Gives the `Rtc` `input` and drains it.
    fn handle(
        &mut self,
        input: Input,
        socket: Option<&UdpSocket>,
        said: &str,
        tell: &dyn Fn(FromRtc),
    ) {
        if let Err(e) = self.rtc.handle_input(input) {
            eprintln!("a viewer's WebRTC failed: {e}");
            self.rtc.disconnect();
        }
        self.drain(socket, said, tell);
    }

    /// Drains the packets of media just written, all of them now: str0m makes
    /// them only at the timeout after the write.
    fn drain_media(&mut self, socket: Option<&UdpSocket>, said: &str, tell: &dyn Fn(FromRtc)) {
        self.drain(socket, said, tell);
        self.handle(Input::Timeout(Instant::now()), socket, said, tell);
    }

    fn event(&mut self, event: Event, said: &str, tell: &dyn Fn(FromRtc)) {
        match event {
            // ICE-lite goes from Checking straight to Completed, never Connected.
            Event::IceConnectionStateChange(
                IceConnectionState::Connected | IceConnectionState::Completed,
            ) if !self.joined => {
                self.joined = true;
                tell(FromRtc::Joined(self.id));
            }
            // media can go out only from now, after DTLS, so the key frame is asked for now
            Event::Connected => tell(FromRtc::WantsKey),
            Event::IceConnectionStateChange(IceConnectionState::Disconnected) => {
                self.rtc.disconnect();
            }
            Event::MediaAdded(added) => {
                let Some(writer) = self.rtc.writer(added.mid) else {
                    return;
                };
                let pt = writer
                    .payload_params()
                    .find(|p| match added.kind {
                        MediaKind::Video => constrained_baseline(p.spec()),
                        MediaKind::Audio => p.spec().codec == Codec::Opus,
                    })
                    .map(|p| p.pt());
                let slot = match added.kind {
                    MediaKind::Video => &mut self.video,
                    MediaKind::Audio => &mut self.audio,
                };
                *slot = pt.map(|pt| (added.mid, pt));
                // str0m drops every resend asked for once they pass 15% of the
                // last second's bytes; a still screen sends so little that a few
                // lost packets do, and the picture then waits for a key frame
                if let Some(stream) = self.rtc.direct_api().stream_tx_by_mid(added.mid, None) {
                    stream.set_rtx_cache(RESEND_PACKETS, RESEND_WITHIN, None);
                }
            }
            Event::KeyframeRequest(_) => tell(FromRtc::WantsKey),
            Event::ChannelOpen(id, _) => {
                self.channel = Some(id);
                self.say(said);
            }
            _ => {}
        }
    }

    fn say(&mut self, text: &str) {
        if let Some(mut channel) = self.channel.and_then(|id| self.rtc.channel(id)) {
            let _ = channel.write(false, text.as_bytes());
        }
    }

    fn video(&mut self, data: &Arc<[u8]>, key: bool, time: MediaTime, at: Instant) -> bool {
        let Some((mid, pt)) = self.video else {
            return false;
        };
        if !self.keyed && !(key && self.rtc.is_connected()) {
            return false;
        }
        if self.waiting.len() > WAITING_AT_MOST {
            self.waiting.clear();
        }
        let Some(writer) = self.rtc.writer(mid) else {
            return false;
        };
        self.keyed = true;
        if let Err(e) = writer.write(pt, at, time, data.clone()) {
            eprintln!("cannot send the picture to a viewer: {e}");
        }
        true
    }

    fn audio(&mut self, data: &Arc<[u8]>, time: MediaTime, at: Instant) -> bool {
        let Some((mid, pt)) = self.audio else {
            return false;
        };
        let Some(writer) = self.rtc.writer(mid) else {
            return false;
        };
        if let Err(e) = writer.write(pt, at, time, data.clone()) {
            eprintln!("cannot send the sound to a viewer: {e}");
        }
        true
    }
}

/// H.264 Constrained Baseline in non-interleaved packets, which every WebRTC browser takes (RFC 7742).
fn constrained_baseline(spec: str0m::format::CodecSpec) -> bool {
    spec.codec == Codec::H264
        && spec.format.packetization_mode == Some(1)
        && spec
            .format
            .profile_level_id
            .is_some_and(|id| id >> 8 == 0x42e0)
}

/// When the picture's packets waiting are to be gone, and when some last went.
struct Pace {
    due: Instant,
    last: Instant,
}

impl Pace {
    /// Sends the share of every viewer's packets that is due by now, all of
    /// them once `due` is past; whether any still wait.
    fn send(&mut self, clients: &mut [Client], socket: &UdpSocket) -> bool {
        let now = Instant::now();
        let share = if now >= self.due {
            1.0
        } else {
            (now - self.last).as_secs_f64() / (self.due - self.last).as_secs_f64()
        };
        self.last = now;
        for client in clients.iter_mut() {
            let count = (client.waiting.len() as f64 * share).ceil() as usize;
            for _ in 0..count {
                let Some(packet) = client.waiting.pop_front() else {
                    break;
                };
                if !sent(socket, &packet) {
                    client.waiting.push_front(packet);
                    return true;
                }
            }
        }
        clients.iter().any(|c| !c.waiting.is_empty())
    }
}

/// Sends `packet`, unless the socket has no room now: told as "would block",
/// or as ENOBUFS (55 on macOS, 10055 on Windows), which has no `ErrorKind`.
/// A packet that cannot go for another reason is lost, as on the network.
fn sent(socket: &UdpSocket, packet: &Transmit) -> bool {
    !socket
        .send_to(&packet.contents, packet.destination)
        .is_err_and(|e| {
            e.kind() == ErrorKind::WouldBlock || matches!(e.raw_os_error(), Some(55 | 10055))
        })
}

/// The loop, until `Stop`: the viewers on `socket`, which does not block, from `subnet` only.
pub fn run(socket: UdpSocket, subnet: Subnet, inbox: Receiver<ToRtc>, tell: impl Fn(FromRtc)) {
    let local = socket.local_addr().expect("the bound UDP socket's address");
    let start = Instant::now();
    let mut clients: Vec<Client> = Vec::new();
    let mut said = String::from("{}");
    let mut buf = vec![0u8; 2000];
    let mut pace = Pace {
        due: start,
        last: start,
    };
    loop {
        loop {
            let message = match inbox.try_recv() {
                Ok(message) => message,
                Err(TryRecvError::Empty) => break,
                Err(TryRecvError::Disconnected) => ToRtc::Stop,
            };
            match message {
                ToRtc::Viewer(id, rtc) => {
                    let mut client = Client::new(id, *rtc);
                    client.drain(Some(&socket), &said, &tell);
                    clients.push(client);
                }
                ToRtc::Video { data, key, at } => {
                    let time = MediaTime::new(
                        (at.saturating_duration_since(start).as_secs_f64() * 90_000.0) as u64,
                        Frequency::NINETY_KHZ,
                    );
                    for client in &mut clients {
                        if client.video(&data, key, time, at) {
                            client.drain_media(None, &said, &tell);
                        }
                    }
                    let now = Instant::now();
                    pace = Pace {
                        due: now + SPREAD,
                        last: now,
                    };
                }
                ToRtc::Audio { data, samples, at } => {
                    let time = MediaTime::new(samples, Frequency::FORTY_EIGHT_KHZ);
                    for client in &mut clients {
                        if client.audio(&data, time, at) {
                            client.drain_media(Some(&socket), &said, &tell);
                        }
                    }
                }
                ToRtc::Say(text) => {
                    said = text;
                    for client in &mut clients {
                        client.say(&said);
                        client.drain(Some(&socket), &said, &tell);
                    }
                }
                ToRtc::Kick(id) => {
                    if let Some(client) = clients.iter_mut().find(|c| c.id == id) {
                        client.say(r#"{"kicked":true}"#);
                        client.drain(Some(&socket), &said, &tell);
                        client.rtc.disconnect();
                    }
                }
                ToRtc::Stop => {
                    for client in &mut clients {
                        client.say(r#"{"ended":true}"#);
                        client.drain(Some(&socket), &said, &tell);
                        client.rtc.disconnect();
                    }
                    return;
                }
            }
        }

        for _ in 0..READ_AT_MOST {
            let (n, source) = match socket.recv_from(&mut buf) {
                Ok(got) => got,
                Err(e) if e.kind() == ErrorKind::WouldBlock => break,
                // Windows tells here of a viewer's port gone; the others' go on
                Err(_) => continue,
            };
            if !subnet.contains(source.ip()) {
                continue;
            }
            let Ok(contents) = buf[..n].try_into() else {
                continue;
            };
            let input = Input::Receive(
                Instant::now(),
                Receive {
                    proto: Protocol::Udp,
                    source,
                    destination: local,
                    contents,
                },
            );
            if let Some(client) = clients.iter_mut().find(|c| c.rtc.accepts(&input)) {
                client.handle(input, Some(&socket), &said, &tell);
            }
        }

        let now = Instant::now();
        for client in &mut clients {
            if client.next <= now && client.rtc.is_alive() {
                client.handle(Input::Timeout(now), Some(&socket), &said, &tell);
            }
        }

        let waiting = pace.send(&mut clients, &socket);

        clients.retain_mut(|client| {
            if client.rtc.is_alive() && (client.joined || now - client.made < JOIN_WITHIN) {
                return true;
            }
            client.rtc.disconnect();
            tell(FromRtc::Left(client.id));
            false
        });

        let next = clients.iter().map(|c| c.next).min();
        std::thread::sleep(if waiting {
            SEND_EVERY
        } else {
            next.map_or(WAIT_AT_MOST, |at| {
                at.saturating_duration_since(Instant::now())
                    .clamp(SEND_EVERY, WAIT_AT_MOST)
            })
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use str0m::media::Direction;

    /// The offer of a browser that takes what `codecs` turns on.
    fn offer(codecs: impl Fn(str0m::RtcConfig) -> str0m::RtcConfig) -> String {
        let provider = Arc::new(str0m::crypto::from_feature_flags());
        let builder = Rtc::builder().set_crypto_provider(provider).clear_codecs();
        let mut rtc = codecs(builder).build(Instant::now());
        let mut change = rtc.sdp_api();
        for kind in [MediaKind::Video, MediaKind::Audio] {
            change.add_media(kind, Direction::RecvOnly, None, None, None);
        }
        change.apply().unwrap().0.to_sdp_string()
    }

    #[test]
    fn a_browser_without_h264_is_refused() {
        let provider = Arc::new(str0m::crypto::from_feature_flags());
        let udp = "192.168.0.2:47800".parse().unwrap();
        let answered = |offer: String| answer(&offer, udp, &provider).map(|_| ());
        assert_eq!(
            answered(offer(|c| c.enable_h264(true).enable_opus(true, false))),
            Ok(())
        );
        assert!(answered(offer(|c| c.enable_vp8(true).enable_opus(true, false))).is_err());
    }
}
