// The toolbar's button of the screen broadcast (docs/broadcast/ARCHITECTURE.md
// 「툴바 단추」), before 발표 모드, the same on every toolbar: grey off, a
// red dot and the viewers while on, a yellow one paused or without its screen, turning while it
// starts or stops. It follows the window's page (src/shell/broadcast.ts) by
// a channel and does what the menu's 「화면 방송」 does.
import { CAST_CHANNEL, castLabel, type CastState } from './broadcast-state.ts';
import { shell } from './shell.ts';

// a screen sending waves: a broadcast, of no one maker
const CAST =
  '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><rect x="3" y="5" width="13" height="10" rx="1.5"/><path d="M7 19h5M18.5 8.5a5 5 0 0 1 0 6M20.5 6.5a8 8 0 0 1 0 10"/></svg>';
const CSS =
  '#cast-btn{display:inline-flex;align-items:center;justify-content:center;width:auto;min-width:30px;gap:4px;padding:0 6px;position:relative}' +
  '#cast-btn .lbl{font-size:12px;font-variant-numeric:tabular-nums}' +
  '#cast-btn .lbl:empty{display:none}' +
  '#cast-btn .dot{width:8px;height:8px;border-radius:50%;display:none}' +
  '#cast-btn[data-stage=on] .dot{display:inline-block;background:#ff3b30}' +
  '#cast-btn[data-stage=on] .lbl{color:#ff3b30}' +
  '#cast-btn[data-stage=on].paused .dot{background:#ffcc00}' +
  '#cast-btn[data-stage=on].paused .lbl{color:inherit}' +
  '#cast-btn[data-stage=starting] .ic,#cast-btn[data-stage=stopping] .ic{animation:hv-cast-turn 1s linear infinite}' +
  '#cast-btn.failed::after{content:"!";position:absolute;top:1px;right:2px;font:bold 10px/1 sans-serif;color:var(--red)}' +
  '@keyframes hv-cast-turn{to{transform:rotate(360deg)}}' +
  '@media (prefers-reduced-motion:reduce){#cast-btn .ic{animation:none!important}}';

/** Puts the button before 발표 모드 of `header`. */
export function castButton(header: Element): void {
  const button = Object.assign(document.createElement('button'), { type: 'button', className: 'ibtn', id: 'cast-btn' });
  button.innerHTML = `${CAST}<span class="dot"></span><span class="lbl"></span>`;
  const label = button.querySelector('.lbl')!;
  document.head.append(Object.assign(document.createElement('style'), { textContent: CSS }));
  header.querySelector('#present-btn')!.before(button);
  button.addEventListener('click', () => shell.castToggle());

  // the window's page sends the newer states only
  const show = (state: CastState) => {
    const text = castLabel(state);
    button.dataset.stage = state.stage;
    button.classList.toggle('paused', state.stage === 'on' && (state.paused || state.lost));
    button.classList.toggle('failed', state.stage === 'off' && !!state.error);
    button.disabled = state.stage === 'stopping';
    button.setAttribute('aria-pressed', String(state.stage === 'on'));
    label.textContent = state.stage === 'off' ? '' : text;
    button.title = state.stage === 'off' ? (state.error ? `화면 방송: ${state.error}` : '화면 방송') : text;
    button.setAttribute('aria-label', button.title);
  };
  new BroadcastChannel(CAST_CHANNEL).addEventListener('message', ({ data }) => typeof data === 'object' && show(data));
  show(shell.castState());
}
