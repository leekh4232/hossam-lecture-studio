// Video recording, as the window's page drives it (DESIGN 「녹화」): the
// toolbars' buttons, the right click panel, 「도구」 menu and the keys of
// 「단축키」 all come here (shell.record). Starting asks where to record
// (앱 화면 or 모니터 전체, the last pre-picked), asks the system for what it
// needs, starts the capture, counts 3·2·1 over the window and only then
// writes (rec_go), so the count is not in the video. While it asks, it shows
// how loud the sources to record come in. Pausing and going on again do not
// count. The pages follow where it is by a channel (platform/record-buttons.ts).
import { invoke } from '@tauri-apps/api/core';
import { emitTo } from '@tauri-apps/api/event';
import { getCurrentWebviewWindow } from '@tauri-apps/api/webviewWindow';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { keepApp, readApp, type RecordSettings } from '../platform/app-settings.ts';
import { loadSettings } from '../../upstream/pdf-viewer/src/shared/settings.ts';
import { REC_INFO, RECORD_CHANNEL, type Levels, type RecControl, type RecInfo, type RecState, type Unheard } from '../platform/record-state.ts';
import { fitting } from '../platform/fitting.ts';
import { cancelsCount } from './keys.ts';
import { drawLevels, METERS, MIC_METER, OFF, type Off } from './meters.ts';
import { recordFlow, type Ended, type Source } from './record-flow.ts';
import type { RecKey } from './api.ts';

const APP = 'Hossam Lecture Studio';

const channel = new BroadcastChannel(RECORD_CHANNEL);
/** Where the recording is, for this page read anew while it goes on in the app (main.ts OPEN_KEY). */
const STATE_KEY = 'hv-rec-state';
let state: RecState = { phase: 'idle', since: 0, paused: 0, pausedAt: 0, supported: true, reason: '' };
let info: RecInfo | null = null;
/** The name of the document in the tab shown, without its extension; none without one (main.ts). */
let shownName: () => string | null = () => null;

function set(next: Partial<RecState>): void {
  state = { ...state, ...next };
  channel.postMessage(state);
  sessionStorage.setItem(STATE_KEY, JSON.stringify(state));
  tellInfo();
}

/** Tells the small window of the recording where it is (src-tauri/src/record/info.rs), when it is open. */
function tellInfo(): void {
  void emitTo(REC_INFO, 'rec-state', state);
}

/** Where the recording is now. */
export const recState = (): RecState => state;

/** Reads what the system has, as the buttons show it. */
async function readInfo(): Promise<RecInfo> {
  info = await invoke<RecInfo>('rec_info');
  set({ supported: info.supported, reason: info.reason });
  return info;
}

/** The quality to record in: the one 설정 picked, else the one recommended. */
function qualityOf(settings: RecordSettings, recommended: RecInfo['recommended']): { height: number; fps: number } {
  return settings.height ? { height: settings.height, fps: settings.fps } : recommended;
}

/** Asks what to record and in what, and starts capturing it; null when it did not start. */
async function open(): Promise<Source[] | null> {
  const system = info ?? (await readInfo());
  if (!system.supported) {
    await message(system.reason, { title: APP, kind: 'info' });
    return null;
  }
  const settings = (await readApp()).record;
  const scope = await pickScope(settings);
  if (!scope) return null;
  const name = fileName(settings.folder || system.defaultFolder);
  await keepApp('record', { ...settings, scope });

  const missing = await invoke<'screen' | 'mic' | null>('rec_permit', { mic: settings.micOn, synthetic: settings.synthetic === true });
  if (missing) {
    await tellPermission(missing);
    return null;
  }

  try {
    return await invoke<Source[]>('rec_start', {
      options: {
        folder: settings.folder || null,
        scope,
        quality: qualityOf(settings, system.recommended),
        micId: settings.micId,
        micOn: settings.micOn,
        micVolume: settings.micVolume,
        denoise: settings.denoiseOn ? settings.denoise : 0,
        systemOn: settings.systemOn,
        systemVolume: settings.systemVolume,
        name,
        synthetic: settings.synthetic === true,
      },
    });
  } catch (error) {
    await message(`녹화를 시작하지 못했습니다.\n\n${error}`, { title: APP, kind: 'error' });
    return null;
  }
}

/** The recording, as the buttons, the menu and the keys drive it. */
const flow = recordFlow({
  state: recState,
  set,
  open,
  tellMissing,
  count: countDown,
  go: () => invoke('rec_go'),
  pause: (paused) => invoke('rec_pause', { paused }),
  stop: () => invoke<Ended | null>('rec_stop'),
  closed: () => invoke<Ended | null>('rec_closed'),
  tellEnded,
});
/** Starts a recording, cancels its count, or ends the one going on. */
export const toggleRecording = flow.toggle;
/** Pauses the recording, or goes on with it, without a count. */
export const togglePause = flow.pause;

/**
 * The name of a file recorded from now in `folder`, without its .mp4: the
 * local time and the document shown, `2026-12-23 16;30;05ㅣlecture`. The same
 * on both systems, so a character Windows refuses is `_` on macOS too.
 */
function fileName(folder: string): string {
  const now = new Date();
  const two = (n: number) => String(n).padStart(2, '0');
  const start = `${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())} ${two(now.getHours())};${two(now.getMinutes())};${two(now.getSeconds())}ㅣ`;
  return start + (fitting(start, shownName() ?? '', folder) || fitting(start, APP, folder));
}

/** Tells that the recording goes without a source this computer has no device for. */
async function tellMissing(missing: Source[]): Promise<void> {
  const [names, off] = missing.length === 2 ? ['마이크와 소리 출력 장치', '두 소리'] : missing[0] === 'mic' ? ['마이크', '마이크'] : ['소리 출력 장치', '운영체제 소리'];
  await message(`${names}를 찾지 못해 ${off} 없이 녹화합니다. 녹화하는 동안 장치를 꽂으면 그때부터 소리가 들어갑니다.\n\n설정 「녹화」에서 ${off}를 끄면 이 알림이 나오지 않습니다.`, { title: APP, kind: 'warning' });
}

/** Tells that the microphone went silent for good, or is heard again (src-tauri/src/record/mod.rs `rec-mic`). */
async function tellMic(gone: boolean): Promise<void> {
  if (gone) await message('마이크 소리가 끊겼습니다. 녹화는 계속하지만 지금부터 말소리가 들어가지 않습니다.\n\n마이크를 다시 연결하면 소리가 돌아옵니다.', { title: APP, kind: 'warning' });
}

/** Says where the file is, and shows it in its folder when asked. */
async function tellEnded({ path, error }: Ended): Promise<void> {
  if (!path) {
    await message(`녹화 파일을 만들지 못했습니다.${error ? `\n\n${error}` : ''}`, { title: APP, kind: 'error' });
    return;
  }
  const said = error ? `녹화를 끝냈습니다. ${error}\n\n${path}` : `녹화를 저장했습니다.\n\n${path}`;
  if (await ask(said, { title: APP, kind: error ? 'warning' : 'info', okLabel: '폴더에서 보기', cancelLabel: '닫기' })) {
    await invoke('rec_reveal', { path });
  }
}

/** Tells what the system has not given, and opens its settings when asked. */
export async function tellPermission(what: 'screen' | 'mic', without = '마이크 없이 녹화하려면 설정 「녹화」에서 마이크를 끄세요.'): Promise<void> {
  const mac = navigator.userAgent.includes('Macintosh');
  const said =
    what === 'screen'
      ? '화면을 녹화하려면 화면 기록 권한이 필요합니다. 시스템 설정 › 개인정보 보호 및 보안 › 화면 및 시스템 오디오 녹음에서 Hossam Lecture Studio를 켠 뒤 앱을 다시 켜 주세요.'
      : mac
        ? '마이크 권한이 없습니다. 시스템 설정 › 개인정보 보호 및 보안 › 마이크에서 Hossam Lecture Studio를 켜 주세요. ' + without
        : '마이크가 꺼져 있습니다. Windows 설정 › 개인 정보 및 보안 › 마이크에서 앱의 마이크 사용을 켜 주세요.';
  if (await ask(said, { title: APP, kind: 'warning', okLabel: '설정 열기', cancelLabel: '닫기' })) {
    await invoke('rec_open_settings', { what });
  }
}

// ---------- 녹화 범위 ----------

/**
 * Asks what to record, the last picked first, and shows how loud the sources
 * come in meanwhile; null when cancelled. It answers once the sources are let
 * go of, so that the recording does not open them a second time.
 */
function pickScope(settings: RecordSettings): Promise<'window' | 'display' | null> {
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-rec-pick' });
  dialog.innerHTML = `
    <h3>녹화 범위</h3>
    <p>녹화할 화면을 고르세요. 시작하면 3, 2, 1을 센 뒤 녹화합니다.</p>
    <label class="hv-choice"><input type="radio" name="scope" value="window"> 앱 화면<small>툴바와 탭을 포함한 이 창 전체</small></label>
    <label class="hv-choice"><input type="radio" name="scope" value="display"> 모니터 전체<small>이 창이 있는 모니터</small></label>${METERS}
    <div class="acts"><button type="button" class="btn main" value="start">녹화 시작</button><button type="button" class="btn" value="cancel">취소</button></div>`;
  dialog.querySelector<HTMLInputElement>(`input[value=${settings.scope}]`)!.checked = true;
  let stopListening = async () => {};
  return pick(dialog, () => dialog.querySelector<HTMLInputElement>('input:checked')!.value as 'window' | 'display', () => (stopListening = listen(dialog, settings)), () => stopListening());
}

/**
 * Shows `dialog` until it is started or cancelled: what `picked` is then, or
 * null. `opened` runs once it shows, and it answers once `closed` is done.
 */
function pick<T>(dialog: HTMLDialogElement, picked: () => T, opened: () => void, closed: () => Promise<void>): Promise<T | null> {
  document.body.append(dialog);
  moveByTitle(dialog);
  return new Promise((resolve) => {
    const done = (value: T | null) => {
      dialog.close();
      dialog.remove();
      void closed().finally(() => resolve(value));
    };
    dialog.addEventListener('cancel', () => done(null));
    dialog.querySelector('[value=cancel]')!.addEventListener('click', () => done(null));
    dialog.querySelector('[value=start]')!.addEventListener('click', () => done(picked()));
    dialog.showModal();
    dialog.querySelector<HTMLElement>('[value=start]')!.focus();
    opened();
  });
}

/** What a lecture copies of a deck's folder (src-tauri/src/class.rs). */
export type Beside = { folder: string; files: number; bytes: number };

const sizeOf = (bytes: number) => (bytes < 1 << 20 ? `${Math.ceil(bytes / 1024)}KB` : `${(bytes / (1 << 20)).toFixed(1)}MB`);

/** What the user is told of what is copied with a document. */
export const copies = ({ folder, files, bytes }: Beside) => `「${folder}」 폴더의 파일 ${files.toLocaleString()}개(${sizeOf(bytes)})를 강의 폴더에 복사합니다. 강의를 남에게 주면 이 파일들도 함께 갑니다.`;

/** A microphone as it is heard (src-tauri/src/record/tape.rs). */
export type Microphone = { id: string; volume: number; denoise: number; synthetic: boolean };
/** What the user is asked for a microphone with: `text` is the app's own HTML, `more` plain text of theirs. */
export type MicrophoneAsk = { title: string; text: string; more?: string; start: string };

/**
 * Asks for the microphone of a class to keep as a lecture (class.ts), or of
 * a draft to read (src/draft/reader.ts), the one of 설정 「녹화」 first, and
 * shows how loud it comes in; the one picked is kept in 설정. Null when
 * cancelled, or when the system gives none, which is told of.
 */
export async function askMicrophone({ title, text, more, start }: MicrophoneAsk): Promise<Microphone | null> {
  const settings = (await readApp()).record;
  const { mics } = await readInfo();
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-rec-pick' });
  dialog.innerHTML = `
    <h3>${title}</h3>
    ${text}
    <p class="more"></p>
    <label class="hv-choice">마이크 <select></select></label>${MIC_METER}
    <div class="acts"><button type="button" class="btn main" value="start">${start}</button><button type="button" class="btn" value="cancel">취소</button></div>`;
  const told = dialog.querySelector<HTMLElement>('.more')!;
  told.hidden = !more;
  told.textContent = more ?? '';
  const select = dialog.querySelector('select')!;
  select.append(new Option('시스템 기본 마이크', ''), ...mics.map(({ id, name }) => new Option(name, id)));
  select.value = settings.micId;
  // one no longer there
  if (select.selectedIndex < 0) select.value = '';
  // one microphone after another, as one is let go of before the next opens
  let listening = Promise.resolve(async () => {});
  const hear = () => (listening = listening.then(async (stop) => (await stop(), listen(dialog, { ...settings, micOn: true, systemOn: false, micId: select.value }))));
  select.addEventListener('change', hear);
  const id = await pick(dialog, () => select.value, hear, async () => (await listening)());
  if (id === null) return null;
  if (id !== settings.micId) await keepApp('record', { ...settings, micId: id });
  const synthetic = settings.synthetic === true;
  if (!synthetic && (await readInfo()).mic === 'denied') {
    await tellPermission('mic', '');
    return null;
  }
  return { id, volume: settings.micVolume, denoise: settings.denoiseOn ? settings.denoise : 0, synthetic };
}

/**
 * Hears the sources `settings` records and draws their bars in `dialog`,
 * until the function it gives is called, which ends once they are let go of.
 * A source that cannot be heard says why in its bar's place; the recording
 * starts all the same.
 */
function listen(dialog: HTMLDialogElement, settings: RecordSettings): () => Promise<void> {
  const off: Off = { mic: settings.micOn ? '' : OFF, system: settings.systemOn ? '' : OFF };
  const open = async (source: keyof Levels, volume: number) => {
    // the automatic run asks the system for nothing
    if (off[source] || settings.synthetic) return;
    await invoke('rec_meter', { source, id: settings.micId, volume }).catch((error: Unheard) => (off[source] = error.short));
  };
  const opened = Promise.all([open('mic', settings.micVolume), open('system', settings.systemVolume)]);
  const stopDrawing = drawLevels(dialog, off);
  return async () => {
    stopDrawing();
    // also a source still opening is let go of before this ends
    await opened;
    await invoke('rec_meter_stop');
  };
}

/** Lets `dialog` be dragged by its title, within the window. */
function moveByTitle(dialog: HTMLDialogElement): void {
  const title = dialog.querySelector('h3')!;
  // where in the dialog it is held
  let held = { x: 0, y: 0 };
  const within = (at: number, room: number) => Math.max(0, Math.min(at, room));
  title.addEventListener('pointerdown', (event) => {
    if (event.button !== 0) return;
    const box = dialog.getBoundingClientRect();
    held = { x: event.clientX - box.left, y: event.clientY - box.top };
    title.setPointerCapture(event.pointerId);
  });
  title.addEventListener('pointermove', (event) => {
    if (!title.hasPointerCapture(event.pointerId)) return;
    const left = within(event.clientX - held.x, innerWidth - dialog.offsetWidth);
    const top = within(event.clientY - held.y, innerHeight - dialog.offsetHeight);
    Object.assign(dialog.style, { margin: '0', inset: `${top}px auto auto ${left}px` });
  });
}

// ---------- 3·2·1 ----------

/** Counts 3, 2, 1 in the middle of the window, a second each; false when Esc ended it. */
function countDown(): { done: Promise<boolean>; cancel(): void } {
  const count = Object.assign(document.createElement('div'), { className: 'hv-count' });
  count.setAttribute('aria-live', 'assertive');
  document.body.append(count);
  let cancel = () => {};
  const done = new Promise<boolean>((resolve) => {
    let n = 3;
    let timer = 0;
    const end = (went: boolean) => {
      clearTimeout(timer);
      removeEventListener('keydown', onKey, true);
      count.remove();
      // two frames for the window to be drawn without it: the recording leaves out what the
      // screen shows until just after (rec_go). At most 500 ms, as a window out of sight
      // draws no frames (the second resolve does nothing)
      requestAnimationFrame(() => requestAnimationFrame(() => resolve(went)));
      setTimeout(() => resolve(went), 500);
    };
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== 'Escape') return;
      event.preventDefault();
      event.stopImmediatePropagation();
      end(false);
    };
    const show = () => {
      if (n === 0) return end(true);
      count.textContent = String(n--);
      // the number grows in each second anew
      count.classList.remove('tick');
      void count.offsetWidth;
      count.classList.add('tick');
      timer = window.setTimeout(show, 1000);
    };
    cancel = () => end(false);
    addEventListener('keydown', onKey, true);
    show();
  });
  return { done, cancel };
}

// ---------- 단축키 ----------

/** The keys of 「단축키」 for the two actions. */
let keys: { record: string[]; pause: string[] } = { record: [], pause: [] };

/** Takes the keys of 「단축키」 again, as the app starts and 설정 closes. */
export async function readRecordKeys(): Promise<void> {
  const { shortcuts } = await loadSettings();
  keys = { record: shortcuts.record ?? [], pause: shortcuts.pause ?? [] };
}

/** Does what a key of 「단축키」 for the recording stands for, and Esc in the count; true when it was one. */
export function recordKey(event: RecKey): boolean {
  if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey || event.repeat) return false;
  if (cancelsCount(event.key, state.phase)) void toggleRecording();
  else if (keys.record.includes(event.code)) void toggleRecording();
  else if (keys.pause.includes(event.code)) void togglePause();
  else return false;
  return true;
}

// ---------- the start ----------

/** Listens for the menu's items and the end of a recording by itself, and reads what the system has; `shown()` names the document shown, without its extension. */
export async function followRecording(shown: () => string | null): Promise<void> {
  shownName = shown;
  // the pages ask where it is as they start
  channel.addEventListener('message', ({ data }) => {
    if (data === 'ask') channel.postMessage(state);
  });
  const win = getCurrentWebviewWindow();
  await win.listen('rec-ending', flow.ending);
  await win.listen<Ended>('rec-ended', ({ payload }) => void flow.ended(payload));
  await win.listen<boolean>('rec-mic', ({ payload }) => void tellMic(payload));
  // the small window's buttons do what the toolbar's do
  await win.listen<RecControl>('rec-control', ({ payload }) => {
    if (payload === 'ask') tellInfo();
    else if (payload === 'pause') void togglePause();
    else if (state.phase !== 'idle') void toggleRecording();
  });
  const kept: RecState | null = JSON.parse(sessionStorage.getItem(STATE_KEY) ?? 'null');
  // not waited for, as a file being closed may take long
  void flow.takeOver((await readInfo()).phase, kept);
}
