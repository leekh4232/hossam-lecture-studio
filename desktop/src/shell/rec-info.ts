// The small window of a recording (src-tauri/src/record/info.rs): the time
// recorded, how loud the microphone and the system's sound come in, and the
// buttons to pause, go on and end, which the window's page does as its own
// buttons do (shell/record.ts), so that both always show the same. Minimized,
// it comes back from the taskbar or the Dock.
import { emitTo, listen } from '@tauri-apps/api/event';
import { getCurrentWindow } from '@tauri-apps/api/window';
import { elapsed, pausable, recordable, type RecControl, type RecState } from '../platform/record-state.ts';
import { drawLevels, METERS } from './meters.ts';

const MAIN = 'main';
const byId = (id: string) => document.getElementById(id)!;
const pause = byId('pause') as HTMLButtonElement;
const stop = byId('stop') as HTMLButtonElement;
const PHASES = { idle: '녹화 준비', counting: '녹화 준비', recording: '녹화 중', paused: '일시 정지', ending: '저장 중' };
let state: RecState | null = null;

const ask = (control: RecControl) => void emitTo(MAIN, 'rec-control', control);

function showState(): void {
  if (!state) return;
  const { phase } = state;
  document.body.className = `hpv ${phase}`;
  byId('phase').textContent = PHASES[phase];
  byId('time').textContent = elapsed(state);
  pause.disabled = !pausable(state);
  stop.disabled = !recordable(state);
  pause.textContent = phase === 'paused' ? '다시 시작' : '일시 정지';
}

document.querySelector('header')!.insertAdjacentHTML('afterend', METERS);
pause.addEventListener('click', () => ask('pause'));
stop.addEventListener('click', () => ask('stop'));
byId('minimize').addEventListener('click', () => void getCurrentWindow().minimize());
await listen<RecState>('rec-state', ({ payload }) => {
  state = payload;
  showState();
});
ask('ask');
setInterval(showState, 250);
drawLevels(document);
