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
import { drawLevels, METERS, MIC_METER, OFF, type Off } from './meters.ts';
import type { RecKey } from './api.ts';

const APP = 'Hossam Lecture Studio';

/** What a file's name may get around it: ` (99)` and `.mp4` (record/mod.rs), and `.` and `.hv-<pid>` while its index is moved (files.rs). */
const AFTER_NAME = 24;

type Ended = { path: string | null; error: string | null };

const channel = new BroadcastChannel(RECORD_CHANNEL);
let state: RecState = { phase: 'idle', since: 0, paused: 0, pausedAt: 0, supported: true, reason: '' };
let info: RecInfo | null = null;
/** The name of the document in the tab shown, without its extension; none without one (main.ts). */
let shownName: () => string | null = () => null;
/** Ends the count down early, as Esc does. */
let cancelCount: (() => void) | null = null;

function set(next: Partial<RecState>): void {
  state = { ...state, ...next };
  channel.postMessage(state);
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

/** Starts a recording, or ends the one going on. */
export async function toggleRecording(): Promise<void> {
  if (state.phase === 'counting') return cancelCount?.();
  if (state.phase !== 'idle') return void stop();
  const system = info ?? (await readInfo());
  if (!system.supported) return void message(system.reason, { title: APP, kind: 'info' });
  const settings = (await readApp()).record;
  const scope = await pickScope(settings);
  if (!scope) return;
  const name = fileName(settings.folder || system.defaultFolder);
  await keepApp('record', { ...settings, scope });

  const missing = await invoke<'screen' | 'mic' | null>('rec_permit', { mic: settings.micOn, synthetic: settings.synthetic === true });
  if (missing) return void tellPermission(missing);

  try {
    await invoke<string>('rec_start', {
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
    return void message(`녹화를 시작하지 못했습니다.\n\n${error}`, { title: APP, kind: 'error' });
  }
  set({ phase: 'counting' });
  if (!(await countDown())) {
    set({ phase: 'idle' });
    await invoke<Ended>('rec_stop');
    return;
  }
  // the file's time starts as rec_go is called, not as it returns
  const since = Date.now();
  await invoke('rec_go');
  set({ phase: 'recording', since, paused: 0, pausedAt: 0 });
}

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

/** As much of `title` as a file's name in `folder` holds after `start`, on both systems; a lecture's video has it too (lesson.ts). */
export function fitting(start: string, title: string, folder: string): string {
  const tidy = (name: string) => name.replace(/[. ]+$/, '');
  const whole = tidy(title.normalize('NFC').replace(/[<>:"/\\|?*\p{Cc}]/gu, '_'));

  // macOS takes 255 bytes of UTF-8 in a name, and AVAssetWriter's URL takes Hangul
  // apart into its letters (NFD), 6 or 9 bytes a syllable
  const bytes = (name: string) => new TextEncoder().encode(name.normalize('NFD')).length;
  // Windows takes 259 characters in a path
  const fits = (name: string) => bytes(name) <= 255 - AFTER_NAME && folder.length + 1 + name.length <= 259 - AFTER_NAME;
  let kept = '';
  for (const { segment } of new Intl.Segmenter('ko').segment(whole)) {
    if (!fits(start + kept + segment)) break;
    kept += segment;
  }
  return tidy(kept);
}

/** Pauses the recording, or goes on with it, without a count. */
export async function togglePause(): Promise<void> {
  if (state.phase === 'recording') {
    await invoke('rec_pause', { paused: true });
    set({ phase: 'paused', pausedAt: Date.now() });
  } else if (state.phase === 'paused') {
    await invoke('rec_pause', { paused: false });
    set({ phase: 'recording', paused: state.paused + Date.now() - state.pausedAt, pausedAt: 0 });
  }
}

async function stop(): Promise<void> {
  // the buttons leave the recording at once, while the file is closed
  set({ phase: 'idle' });
  await tellEnded(await invoke<Ended>('rec_stop'));
}

/** Says where the file is, and shows it in its folder when asked. */
async function tellEnded({ path, error }: Ended): Promise<void> {
  set({ phase: 'idle' });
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

/**
 * Asks for the microphone of a class to keep as a lecture (class.ts), the one
 * of 설정 「녹화」 first, saying what is kept, and shows how loud it comes in;
 * its id, kept in 설정, or null when cancelled.
 */
export async function pickMicrophone(settings: RecordSettings, beside: Beside | null): Promise<string | null> {
  const { mics } = await readInfo();
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-rec-pick' });
  dialog.innerHTML = `
    <h3>수업을 강의로 저장</h3>
    <p>수업하는 동안의 목소리, 쪽 넘김, 펜과 형광펜 판서를 강의 파일로 만듭니다. 도형, 메모, 글 상자는 담지 않습니다.</p>
    <p><b>마이크에 들어온 학생의 목소리도 함께 녹음됩니다.</b> 녹음은 이 컴퓨터의 문서 폴더에만 저장하고 앱이 밖으로 보내지 않습니다. 문서 폴더를 iCloud나 OneDrive로 동기화하면 그 서비스에는 올라갑니다.</p>
    <p class="beside"></p>
    <label class="hv-choice">마이크 <select></select></label>${MIC_METER}
    <div class="acts"><button type="button" class="btn main" value="start">수업 시작</button><button type="button" class="btn" value="cancel">취소</button></div>`;
  const copied = dialog.querySelector<HTMLElement>('.beside')!;
  copied.hidden = !beside;
  if (beside) copied.textContent = copies(beside);
  const select = dialog.querySelector('select')!;
  select.append(new Option('시스템 기본 마이크', ''), ...mics.map(({ id, name }) => new Option(name, id)));
  select.value = settings.micId;
  // one no longer there
  if (select.selectedIndex < 0) select.value = '';
  // one microphone after another, as one is let go of before the next opens
  let listening = Promise.resolve(async () => {});
  const hear = () => (listening = listening.then(async (stop) => (await stop(), listen(dialog, { ...settings, micOn: true, systemOn: false, micId: select.value }))));
  select.addEventListener('change', hear);
  const micId = await pick(dialog, () => select.value, hear, async () => (await listening)());
  if (micId !== null && micId !== settings.micId) await keepApp('record', { ...settings, micId });
  return micId;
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
function countDown(): Promise<boolean> {
  const count = Object.assign(document.createElement('div'), { className: 'hv-count' });
  count.setAttribute('aria-live', 'assertive');
  document.body.append(count);
  return new Promise((resolve) => {
    let n = 3;
    let timer = 0;
    const end = (went: boolean) => {
      clearTimeout(timer);
      removeEventListener('keydown', onKey, true);
      cancelCount = null;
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
    cancelCount = () => end(false);
    addEventListener('keydown', onKey, true);
    show();
  });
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
  if (state.phase === 'counting' && event.key === 'Escape') cancelCount?.();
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
  await win.listen<Ended>('rec-ended', ({ payload }) => void tellEnded(payload));
  // the small window's buttons do what the toolbar's do
  await win.listen<RecControl>('rec-control', ({ payload }) => {
    if (payload === 'ask') tellInfo();
    else if (payload === 'pause') void togglePause();
    else if (state.phase !== 'idle') void toggleRecording();
  });
  void readInfo();
}
