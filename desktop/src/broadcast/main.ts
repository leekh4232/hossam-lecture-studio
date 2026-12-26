// The broadcast window (docs/broadcast/ARCHITECTURE.md 「송출 화면 고르기와
// 이어짐」, 「노출 위험」): off, the start's choices (앱 화면만 first, the
// monitor, the network and the quality), asked anew each time; on, the
// address with its QR code, the 6-digit code, the viewers, the microphone,
// 일시 정지 and 방송 끄기, with the notes of what went wrong. As
// `broadcast.html?badge` it is the small badge of the full screen. It shows
// the app's state only (src-tauri/src/broadcast/mod.rs) and asks the app.
import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';
import { getCurrentWindow } from '@tauri-apps/api/window';
import { castLabel, type CastState } from '../platform/broadcast-state.ts';
import { windowsKey } from '../platform/os.ts';
import { fill, redraw } from './keep.ts';

type Monitor = { id: string; name: string; primary: boolean };
type Adapter = { name: string; address: string; prefix: number; public: boolean };
type Quality = { height: number; fps: number };
type Choices = { monitors: Monitor[]; currentMonitor: string; adapters: Adapter[]; qualities: Quality[]; quality: Quality };

const $ = <T extends HTMLElement = HTMLElement>(id: string) => document.getElementById(id) as T;
const win = getCurrentWindow();
let state: CastState | null = null;

function settingsButton(text: string, what: string): string {
  return `<br><button type="button" data-settings="${what}">${text}</button>`;
}

// ---------- the badge ----------

function badge(): void {
  document.body.classList.add('badge');
  $('badge').hidden = false;
  $('badge-stop').addEventListener('click', () => void invoke('broadcast_stop'));
  follow((now) => {
    $('badge').classList.toggle('paused', now.paused);
    $('badge-text').textContent = castLabel(now);
  });
}

// ---------- the start ----------

let choices: Choices | null = null;

/** Reads what there is to pick from again, what was picked staying so; whether another monitor is picked now, as that one is gone. */
async function readChoices(): Promise<boolean> {
  choices = await invoke<Choices>('broadcast_choices');
  const { monitors, currentMonitor, adapters, qualities, quality } = choices;
  const screens = monitors.map(({ id, name }) => ({ value: id, text: name }));
  fill($('retarget-monitor'), screens, currentMonitor);
  const moved = fill($('monitor'), screens, currentMonitor);
  fill($('adapter'), adapters.map(({ name, address }) => ({ value: address, text: `${name} (${address})` })));
  $('no-adapter').hidden = adapters.length > 0;
  const sizeOf = ({ height, fps }: Quality) => `${height}/${fps}`;
  fill($('quality'), qualities.map((q, i) => ({ value: sizeOf(q), text: `${q.height}p ${q.fps}fps${i === 0 ? ' (권장)' : ''}` })), sizeOf(quality));
  showPublic();
  return moved;
}

const scope = () => (document.querySelector<HTMLInputElement>('input[name=scope]:checked')?.value ?? 'window');

let previewsAsked = 0;

/** Shows a small picture of what is picked, taken anew each time the pick changes. */
async function preview(): Promise<void> {
  const asked = ++previewsAsked;
  const canvas = $<HTMLCanvasElement>('preview');
  const note = $('preview-note');
  const target = { scope: scope(), monitor: scope() === 'display' ? $<HTMLSelectElement>('monitor').value : '' };
  try {
    const rgba = await invoke<ArrayBuffer>('broadcast_preview', { target });
    // an answer to a pick changed since is left
    if (asked !== previewsAsked) return;
    canvas.getContext('2d')?.putImageData(new ImageData(new Uint8ClampedArray(rgba), canvas.width, canvas.height), 0, 0);
    canvas.hidden = false;
    note.hidden = true;
  } catch (error) {
    if (asked !== previewsAsked) return;
    canvas.hidden = true;
    note.textContent = `미리보기 없음: ${String(error)}`;
    note.hidden = false;
  }
}

function showPublic(): void {
  const picked = choices?.adapters.find((a) => a.address === $<HTMLSelectElement>('adapter').value);
  $('public-warn').hidden = !picked?.public;
}

async function begin(): Promise<void> {
  const go = $<HTMLButtonElement>('go');
  go.disabled = true;
  try {
    // the app asks for 화면 기록 itself, already starting (src-tauri/src/broadcast/mod.rs `permit_screen`)
    const [height, fps] = $<HTMLSelectElement>('quality').value.split('/').map(Number);
    await invoke('broadcast_start', {
      options: {
        scope: scope(),
        monitor: scope() === 'display' ? $<HTMLSelectElement>('monitor').value : '',
        adapter: $<HTMLSelectElement>('adapter').value,
        quality: { height, fps },
      },
    });
  } finally {
    go.disabled = false;
  }
}

function startError(html: string): void {
  const box = $('start-error');
  box.innerHTML = html;
  box.hidden = !html;
}

// ---------- on ----------

function escape(text: string): string {
  return text.replace(/[&<>"]/g, (c) => `&#${c.charCodeAt(0)};`);
}

function showLive(now: CastState): void {
  $('live-head').classList.toggle('paused', now.paused);
  $('live-title').textContent = now.paused ? '일시 정지 중' : '방송 중';
  $('address').textContent = now.address;
  $('url').textContent = now.url;
  $('code').textContent = now.code;
  // the app's own SVG
  if ($('qr').dataset.url !== now.url) {
    $('qr').innerHTML = now.qr;
    $('qr').dataset.url = now.url;
  }
  const notes: string[] = [];
  if (now.publicNetwork) notes.push(`<div class="note warn">이 네트워크는 공용으로 잡혀 있어 시청자가 들어오지 못할 수 있습니다.${settingsButton('네트워크 설정 열기', 'network')}</div>`);
  if (now.nobody) notes.push('<div class="note warn">1분 동안 아무도 들어오지 않았습니다. 방화벽이 막고 있을 수 있습니다. Windows가 물으면 「허용」을 누르고, 시청자와 같은 네트워크인지 확인하세요.</div>');
  if (now.minimized) notes.push('<div class="note warn">방송하는 창이 최소화되어 화면이 멈췄습니다. 창을 다시 띄우세요.</div>');
  if (now.mic === 'none') notes.push(`<div class="note warn">마이크를 찾지 못했거나 권한이 없어 소리 없이 방송합니다.${settingsButton('마이크 설정 열기', 'mic')}</div>`);
  if (now.notice) notes.push(`<div class="note">${escape(now.notice)}<br><button type="button" data-dismiss>닫기</button></div>`);
  redraw($('notes'), notes.join(''));
  $('lost').hidden = !now.lost;

  const list = $('viewers');
  $('viewers-title').textContent = `시청자 ${now.viewers.length}명 (최대 30명)`;
  const rows = now.viewers.map((v) => {
    const since = new Date(v.since).toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit' });
    return `<li><span>${escape(v.address)} <span class="muted">${since}${v.watching ? '' : ' · 연결 중'}</span></span><button type="button" class="small" data-kick="${v.id}">끊기</button></li>`;
  });
  redraw(list, rows.join('') || '<li class="empty">지금 들어온 시청자가 없습니다</li>');
  $('mic').textContent = now.mic === 'on' ? '마이크 끄기' : '마이크 켜기';
  $('pause').textContent = now.paused ? '다시 내보내기' : '일시 정지';
}

// ---------- the panel ----------

function show(now: CastState): void {
  const was = state?.stage;
  const gone = now.lost && !state?.lost;
  state = now;
  $('start').hidden = now.stage !== 'off';
  $('busy').hidden = now.stage !== 'starting' && now.stage !== 'stopping';
  $('live').hidden = now.stage !== 'on';
  $('busy-text').textContent = now.stage === 'stopping' ? '방송을 끄고 있습니다…' : '방송을 시작하고 있습니다…';
  if (now.stage === 'off') {
    startError(now.error ? escape(now.error) + (now.settings ? settingsButton('설정 열기', now.settings) : '') : '');
    // the picture as the start shows, after reading the choices again when a
    // broadcast ended or could not start: the network may have changed
    if (was !== 'off') void (was ? readChoices().then(preview) : preview());
  }
  if (now.stage === 'on') showLive(now);
  // the monitor there no longer goes from the list, and one come since is in it
  if (gone) {
    $('retarget-error').textContent = '';
    void readChoices();
  }
}

/** Shows the app's state as it changes, the newer only. */
function follow(shown: (now: CastState) => void): void {
  let serial = -1;
  const take = (now: CastState) => {
    if (now.serial < serial) return;
    serial = now.serial;
    shown(now);
  };
  void listen<CastState>('broadcast-state', ({ payload }) => take(payload));
  void invoke<CastState>('broadcast_status').then(take);
}

function panel(): void {
  $('panel').hidden = false;
  for (const radio of document.querySelectorAll<HTMLInputElement>('input[name=scope]')) {
    radio.addEventListener('change', () => {
      $('monitor-row').hidden = scope() !== 'display';
      void preview();
    });
  }
  $('adapter').addEventListener('change', showPublic);
  $('monitor').addEventListener('change', () => void preview());
  $('go').addEventListener('click', () => void begin());
  $('cancel').addEventListener('click', () => void win.close());
  $('stop').addEventListener('click', () => void invoke('broadcast_stop'));
  $('pause').addEventListener('click', () => void invoke('broadcast_pause', { paused: !state?.paused }));
  $('mic').addEventListener('click', async () => {
    // opening one takes a while
    const mic = $<HTMLButtonElement>('mic');
    mic.disabled = true;
    await invoke('broadcast_mic', { on: state?.mic !== 'on' }).finally(() => (mic.disabled = false));
    if (document.activeElement === document.body) mic.focus();
  });
  $('retarget-scope').addEventListener('change', () => {
    $('retarget-monitor').hidden = $<HTMLSelectElement>('retarget-scope').value !== 'display';
  });
  $('retarget').addEventListener('click', async () => {
    const picked = $<HTMLSelectElement>('retarget-scope').value;
    $('retarget-error').textContent = '';
    try {
      await invoke('broadcast_retarget', {
        target: { scope: picked, monitor: picked === 'display' ? $<HTMLSelectElement>('retarget-monitor').value : '' },
      });
    } catch (error) {
      $('retarget-error').textContent = String(error);
    }
  });
  // a monitor or a network come or gone while the window was behind
  addEventListener('focus', async () => {
    if ((state?.stage === 'off' || state?.lost) && (await readChoices()) && scope() === 'display') void preview();
  });
  // Ctrl+Shift+B and H, which Windows' web view keeps from the menu, as the document windows take them
  document.addEventListener('keydown', (event) => {
    const id = windowsKey(event);
    if (id === 'cast') void invoke('broadcast_toggle');
    else if (id === 'cast-pause') void invoke('broadcast_toggle_pause');
    else return;
    event.preventDefault();
  });
  // the buttons the notes and the list make
  document.addEventListener('click', (event) => {
    const button = (event.target as Element).closest('button');
    if (!button) return;
    if (button.dataset.settings) void invoke('broadcast_open_settings', { what: button.dataset.settings });
    else if (button.dataset.kick) void invoke('broadcast_kick', { id: Number(button.dataset.kick) });
    else if ('dismiss' in button.dataset) void invoke('broadcast_dismiss');
  });
  void readChoices().then(() => follow(show));
}

if (new URLSearchParams(location.search).has('badge')) badge();
else panel();
