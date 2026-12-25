//! The broadcast's HTTP (docs/broadcast/ARCHITECTURE.md 「서버」, 「시청자 페이지」):
//! on one TCP port of the LAN adapter picked, the viewer page, the code that
//! gives a pass (`POST /code`), the signalling in the shape of WHEP (`POST
//! /whep` takes the browser's SDP offer and gives the answer) and the viewer
//! leaving (`DELETE /whep/<id>`). Only the adapter's subnet is answered.

use std::convert::Infallible;
use std::net::{IpAddr, SocketAddr, TcpListener};
use std::sync::Arc;
use std::thread::JoinHandle;

use http_body_util::{BodyExt, Full, Limited};
use hyper::body::{Bytes, Incoming};
use hyper::header::{CACHE_CONTROL, CONTENT_TYPE, LOCATION};
use hyper::server::conn::http1;
use hyper::service::service_fn;
use hyper::{Method, Request, Response, StatusCode};
use hyper_util::rt::TokioIo;
use tokio::sync::oneshot;

use super::access::Tried;
use super::{Hub, Refused};

/// The viewer page, one file with its script and style.
const PAGE: &str = include_str!("../../broadcast-viewer/index.html");
/// An SDP offer or a code is far smaller.
const BODY_AT_MOST: usize = 64 * 1024;

/// The server running: what stops it, and its thread.
pub struct Server {
    stop: oneshot::Sender<()>,
    thread: JoinHandle<()>,
}

impl Server {
    /// Stops taking connections and ends those open.
    pub fn stop(self) {
        let _ = self.stop.send(());
        let _ = self.thread.join();
    }
}

/// Serves on `listener`, bound already so that a port in use was told at once.
pub fn serve(listener: TcpListener, hub: Arc<Hub>) -> Result<Server, String> {
    listener
        .set_nonblocking(true)
        .map_err(|e| format!("방송 서버를 열지 못했습니다: {e}"))?;
    let runtime = tokio::runtime::Builder::new_current_thread()
        .enable_io()
        .build()
        .map_err(|e| format!("방송 서버를 열지 못했습니다: {e}"))?;
    let (stop, stopped) = oneshot::channel();
    let thread = std::thread::spawn(move || {
        runtime.block_on(async move {
            let Ok(listener) = tokio::net::TcpListener::from_std(listener) else {
                return;
            };
            let mut stopped = stopped;
            loop {
                let (stream, peer) = tokio::select! {
                    _ = &mut stopped => return,
                    accepted = listener.accept() => match accepted {
                        Ok(accepted) => accepted,
                        Err(_) => continue,
                    },
                };
                // nothing for an address outside the LAN's subnet
                if !hub.subnet().contains(peer.ip()) {
                    continue;
                }
                let hub = hub.clone();
                tokio::spawn(async move {
                    let service = service_fn(move |request| answer(request, peer, hub.clone()));
                    let _ = http1::Builder::new()
                        .serve_connection(TokioIo::new(stream), service)
                        .await;
                });
            }
        });
    });
    Ok(Server { stop, thread })
}

fn reply(status: StatusCode, kind: &str, body: impl Into<Bytes>) -> Response<Full<Bytes>> {
    Response::builder()
        .status(status)
        .header(CONTENT_TYPE, kind)
        .header(CACHE_CONTROL, "no-store")
        .body(Full::new(body.into()))
        .expect("a response of known parts")
}

fn text(status: StatusCode, body: &'static str) -> Response<Full<Bytes>> {
    reply(status, "text/plain; charset=utf-8", body)
}

/// The value of `name` in the query of `request`.
fn query<'a>(request: &'a Request<Incoming>, name: &str) -> &'a str {
    request
        .uri()
        .query()
        .unwrap_or("")
        .split('&')
        .find_map(|pair| pair.strip_prefix(name)?.strip_prefix('='))
        .unwrap_or("")
}

async fn body(request: Request<Incoming>) -> Option<String> {
    let bytes = Limited::new(request.into_body(), BODY_AT_MOST)
        .collect()
        .await
        .ok()?
        .to_bytes();
    String::from_utf8(bytes.to_vec()).ok()
}

async fn answer(
    request: Request<Incoming>,
    peer: SocketAddr,
    hub: Arc<Hub>,
) -> Result<Response<Full<Bytes>>, Infallible> {
    let from: IpAddr = peer.ip();
    let path = request.uri().path().to_string();
    Ok(match (request.method().clone(), path.as_str()) {
        (Method::GET, "/" | "/index.html") => {
            reply(StatusCode::OK, "text/html; charset=utf-8", PAGE)
        }
        (Method::POST, "/code") => {
            let code = body(request).await.unwrap_or_default();
            match hub.try_code(from, &code) {
                Tried::Pass(pass) => reply(
                    StatusCode::OK,
                    "application/json",
                    serde_json::json!({ "pass": pass }).to_string(),
                ),
                Tried::Shut => text(StatusCode::TOO_MANY_REQUESTS, "shut"),
                Tried::Wrong | Tried::Renewed => text(StatusCode::FORBIDDEN, "wrong"),
            }
        }
        (Method::POST, "/whep") => {
            let key = query(&request, "k").to_string();
            let Some(offer) = body(request).await else {
                return Ok(text(StatusCode::BAD_REQUEST, "offer"));
            };
            match hub.offer(from, &key, &offer) {
                Ok((id, sdp)) => {
                    let mut response = reply(StatusCode::CREATED, "application/sdp", sdp);
                    if let Ok(location) = format!("/whep/{id}").parse() {
                        response.headers_mut().insert(LOCATION, location);
                    }
                    response
                }
                Err(Refused::Key) => text(StatusCode::FORBIDDEN, "key"),
                Err(Refused::Full) => text(StatusCode::SERVICE_UNAVAILABLE, "full"),
                Err(Refused::Offer(e)) => {
                    eprintln!("a viewer's offer was refused: {e}");
                    text(StatusCode::BAD_REQUEST, "offer")
                }
            }
        }
        (Method::DELETE, viewer) if viewer.starts_with("/whep/") => {
            if let Ok(id) = viewer["/whep/".len()..].parse() {
                hub.leave(from, id);
            }
            text(StatusCode::OK, "")
        }
        _ => text(StatusCode::NOT_FOUND, ""),
    })
}
