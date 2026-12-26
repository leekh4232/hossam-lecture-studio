// The toolbar's buttons of the recording (DESIGN 「녹화」), before 「AI와 대화」,
// the same on every toolbar: 녹화 시작·끝, which shows a red dot and the time
// recorded while it records, and 일시 정지·다시 시작. They follow the window's
// page (src/shell/record.ts) by a channel; a recording of 앱 화면 has them in it.
import { elapsed, pausable, pauseName, RECORD_CHANNEL, recordable, recordName, type RecState } from './record-state.ts';
import { shell } from './shell.ts';

const DOT = '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="6"/></svg>';
const PAUSE = '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M9 6v12M15 6v12"/></svg>';
const PLAY = '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M8 6l10 6-10 6z"/></svg>';
const CSS =
  '#rec-btn{display:inline-flex;align-items:center;justify-content:center;width:auto;min-width:30px;gap:4px;padding:0 6px}' +
  '#rec-btn.on .ic circle{fill:#ff3b30;stroke:#ff3b30}' +
  '#rec-btn .time{font-variant-numeric:tabular-nums;font-size:12px;color:#ff3b30}' +
  '#rec-btn .time:empty{display:none}';

/** A button of the toolbar, id `id`. */
function button(id: string): HTMLButtonElement {
  return Object.assign(document.createElement('button'), { type: 'button', className: 'ibtn', id });
}

/** Puts the two buttons before the button 「AI와 대화」 of `header`. */
export function recordButtons(header: Element): void {
  const rec = button('rec-btn');
  const pause = button('rec-pause-btn');
  rec.innerHTML = `${DOT}<span class="time"></span>`;
  const time = rec.querySelector('.time')!;
  document.head.append(Object.assign(document.createElement('style'), { textContent: CSS }));
  header.querySelector('#ai-btn')!.before(rec, pause);
  rec.addEventListener('click', () => shell.recordToggle());
  pause.addEventListener('click', () => shell.recordPause());

  let now = shell.recordState();
  let ticking = 0;
  const show = (state: RecState) => {
    now = state;
    const on = state.phase !== 'idle';
    rec.classList.toggle('on', on);
    rec.setAttribute('aria-pressed', String(on));
    rec.disabled = !recordable(state);
    rec.title = state.supported ? recordName(state) : `녹화할 수 없음: ${state.reason}`;
    rec.setAttribute('aria-label', rec.title);
    pause.disabled = !pausable(state);
    pause.innerHTML = state.phase === 'paused' ? PLAY : PAUSE;
    pause.title = pauseName(state);
    pause.setAttribute('aria-label', pause.title);
    pause.setAttribute('aria-pressed', String(state.phase === 'paused'));
    time.textContent = state.phase === 'ending' ? '저장 중' : elapsed(state);
    clearInterval(ticking);
    if (state.phase === 'recording') ticking = window.setInterval(() => (time.textContent = elapsed(now)), 500);
  };
  new BroadcastChannel(RECORD_CHANNEL).addEventListener('message', ({ data }) => typeof data === 'object' && show(data));
  show(now);
}
