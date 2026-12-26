// The panel of a new version of the app (src-tauri/src/update.rs): how much of
// it is down, with 취소, and once it is, that it goes in as the app quits.
// Nothing restarts by itself, as a class may be going on.
import { invoke } from '@tauri-apps/api/core';
import type { WebviewWindow } from '@tauri-apps/api/webviewWindow';

/** Where the update is, as update.rs tells it; only the last two are shown. */
export type UpdateStage = { stage: 'idle' | 'looking' | 'offering' } | { stage: 'getting'; version: string; percent: number | null } | { stage: 'ready'; version: string };

/** What the panel says at `now`; none for no panel. */
export function updateText(now: UpdateStage): string | null {
  if (now.stage === 'getting') return `새 판 ${now.version}을 받는 중${now.percent === null ? '' : ` ${now.percent}%`}`;
  if (now.stage === 'ready') return `새 판 ${now.version}을 받았습니다. 앱을 끝낼 때 설치하고 다시 시작합니다.`;
  return null;
}

const button = (label: string, press: () => void) => {
  const made = Object.assign(document.createElement('button'), { type: 'button', className: 'btn plain', textContent: label });
  made.addEventListener('click', press);
  return made;
};

/** Shows the panel as the app tells of an update. */
export function followUpdate(win: WebviewWindow): Promise<unknown> {
  const panel = Object.assign(document.createElement('div'), { className: 'hv-making hv-update', hidden: true });
  const said = document.createElement('span');
  said.setAttribute('role', 'status');
  const bar = Object.assign(document.createElement('progress'), { max: 100 });
  bar.setAttribute('aria-label', '새 판 받기');
  const getting = Object.assign(document.createElement('div'), { className: 'acts' });
  getting.append(button('취소', () => void invoke('update_cancel')));
  const ready = Object.assign(document.createElement('div'), { className: 'acts' });
  ready.append(button('닫기', () => (panel.hidden = true)), button('지금 다시 시작', () => void invoke('update_restart')));
  panel.append(said, bar, getting, ready);
  document.body.append(panel);
  return win.listen<UpdateStage>('update-state', ({ payload }) => {
    const text = updateText(payload);
    panel.hidden = text === null;
    said.textContent = text;
    bar.hidden = getting.hidden = payload.stage !== 'getting';
    ready.hidden = payload.stage !== 'ready';
    if (payload.stage !== 'getting') return;
    // without a value the bar only shows that it goes on
    if (payload.percent === null) bar.removeAttribute('value');
    else bar.value = payload.percent;
  });
}
