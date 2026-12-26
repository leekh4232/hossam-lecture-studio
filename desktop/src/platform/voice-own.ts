// 설정 「음성」의 「내 목소리」 (docs/VOICE.md 「본인 목소리」): what the computer
// speaks in the user's voice by, read by them here. No file of another is
// taken, and it is kept in the app alone (src-tauri/src/speech/own.rs).
import { invoke } from '@tauri-apps/api/core';
import { ask } from '@tauri-apps/plugin-dialog';
import { wrongSaid, type Part } from '../draft/voice.ts';
import { dbfs, meterWidth } from './record-state.ts';
import { shell } from './shell.ts';

export type OwnVoice = { says: string; lasts: number | null };

const ASKS = {
  title: '내 목소리 녹음',
  text: '<p>본인의 목소리만 녹음하세요. 다른 사람의 목소리로 음성을 만들려면 그 사람의 허락이 있어야 합니다.</p><p>녹음은 이 컴퓨터의 앱 자료에만 저장하고, 강의 파일에 넣거나 밖으로 보내지 않습니다. 설정에서 언제든 지울 수 있습니다.</p>',
  start: '본인이 읽습니다',
};
/** How often the bar of the loudness is drawn, in milliseconds. */
const LOOK = 100;

/** Fills `box`, and shows it anew. */
export function showOwnVoice(box: HTMLElement): () => Promise<void> {
  box.innerHTML = `<div class="group-h">내 목소리</div>
    <div class="group"><div class="lrow"><span class="l">참고 음성<small></small></span><span style="display:flex;gap:6px"></span></div>
    <div hidden style="padding:12px"><div style="font-size:18px;line-height:1.6;word-break:keep-all"></div><div style="height:8px;margin-top:12px;background:var(--fill)"><div style="width:0;height:100%;background:var(--accent)"></div></div></div></div>
    <p role="status"></p>`;
  const [state] = box.querySelectorAll('small');
  const buttons = box.querySelector<HTMLElement>('.lrow > span:last-child')!;
  const reading = box.querySelector<HTMLElement>('[hidden]')!;
  const [says, meter] = reading.children;
  const bar = meter.firstElementChild as HTMLElement;
  const told = box.querySelector('[role=status]')!;
  /** By which the app knows the microphone, while it is open. */
  let open: string | null = null;
  /** Where on the tape it began to be read. */
  let from: number | null = null;
  let timer = 0;
  let playing: HTMLAudioElement | null = null;

  const button = (label: string, press: () => Promise<unknown>) => {
    const one = Object.assign(document.createElement('button'), { type: 'button', className: 'btn plain', textContent: label });
    one.setAttribute('aria-label', `내 목소리 ${label}`);
    one.addEventListener('click', () => {
      for (const each of buttons.querySelectorAll('button')) each.disabled = true;
      void press().then(() => show(), (why) => show(String(why)));
    });
    return one;
  };
  const close = async () => {
    clearInterval(timer);
    const path = open;
    open = from = null;
    if (path) await invoke('voice_close', { path });
  };

  const ready = async () => {
    const microphone = await shell.askMicrophone(ASKS);
    if (!microphone) return;
    open = await invoke<string>('voice_own_open', { microphone });
    timer = window.setInterval(async () => {
      const level = open && (await invoke<number | null>('voice_level', { path: open }));
      bar.style.width = from === null ? '0' : meterWidth(dbfs(level || 0));
      if (level !== null || from === null) return;
      await close();
      await show('마이크 소리가 끊겼습니다. 마이크를 확인하고 다시 녹음하세요');
    }, LOOK);
  };
  const begin = async () => void (from = await invoke<number>('voice_go', { path: open }));
  const keep = async () => {
    const began = from;
    from = null;
    const to = await invoke<number>('voice_pause', { path: open });
    const wrong = await invoke<Part['wrong']>('voice_own_keep', { from: began, to });
    if (wrong) throw `${wrongSaid(wrong)}${wrong === 'empty' ? '' : '. 이 녹음은 남기지 않았습니다'}`;
    await close();
  };
  const listen = async () => {
    playing?.pause();
    playing = new Audio(URL.createObjectURL(new Blob([await invoke<ArrayBuffer>('voice_own_sound')], { type: 'audio/wav' })));
    await playing.play();
  };
  const drop = async () => {
    const said = '내 목소리의 참고 음성을 지울까요? 이미 만든 강의와 문장의 음성은 그대로 있고, 새로 만들려면 다시 녹음해야 합니다.';
    if (!(await ask(said, { title: 'Hossam Lecture Studio', kind: 'warning', okLabel: '지우기', cancelLabel: '취소' }))) return;
    playing?.pause();
    await invoke('voice_own_delete');
  };

  async function show(why = ''): Promise<void> {
    const own = await invoke<OwnVoice>('voice_own');
    const has = own.lasts !== null;
    state.textContent = open ? '아래 문장을 평소 강의하는 말투와 속도로 끝까지 읽으세요' : has ? `있음 · ${(own.lasts! / 1000).toFixed(1)}초. 다시 녹음하면 내 목소리로 만든 문장은 새 목소리로 다시 만들어야 합니다` : '없음. 보이는 문장을 10초쯤 읽으면 그 목소리로 음성을 만듭니다';
    says.textContent = own.says;
    reading.hidden = !open;
    buttons.replaceChildren(...(open ? [from === null ? button('읽기 시작', begin) : button('다 읽음', keep), button('취소', close)] : [button(has ? '다시 녹음…' : '녹음…', ready), ...(has ? [button('듣기', listen), button('지우기', drop)] : [])]));
    if (open) buttons.querySelector('button')!.focus();
    told.textContent = why;
  }
  // by the window's page, which stays
  addEventListener('pagehide', () => open && shell.closeMicrophone(open));
  return () => show();
}
