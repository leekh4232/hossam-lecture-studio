// 「AI와 대화」 (DESIGN 「AI와 대화」): the toolbar's button turns the app's MCP
// on, finds the AIs of this computer (src-tauri/src/ai.rs), asks which one
// when there are two or more, and has the app write the MCP into its
// settings and open it, its desktop app before its CLI.
import { invoke } from '@tauri-apps/api/core';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { plainPath } from '../md/paths.ts';
import { setMcp, type McpState } from '../platform/mcp-switch.ts';
import { single } from '../platform/single.ts';

const APP = 'Hossam Lecture Studio';
const BY_HAND = '직접 연결하는 방법은 환경 설정 「창과 탭」의 「AI 연결(MCP)」에 있습니다.';

/** An AI found: which, and how it opens (데스크톱 앱, CLI). */
type Found = { id: string; name: string; how: string };

/** Asks which of `found` to talk to; null when closed. */
function pick(found: Found[]): Promise<Found | null> {
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-pick' });
  dialog.innerHTML = `
    <h3>어떤 AI와 대화할까요?</h3>
    <p>고른 AI에 Hossam Lecture Studio를 연결해 엽니다.</p>
    <div class="list"></div>
    <div class="acts"><button type="button" class="btn main" value="start">대화 시작</button><button type="button" class="btn" value="cancel">취소</button></div>`;
  dialog.querySelector('.list')!.append(
    ...found.map((ai, i) => {
      const choice = Object.assign(document.createElement('label'), { className: 'hv-choice' });
      choice.append(Object.assign(document.createElement('input'), { type: 'radio', name: 'ai', value: String(i), checked: i === 0 }), ` ${ai.name}`, Object.assign(document.createElement('small'), { textContent: ai.how }));
      return choice;
    }),
  );
  document.body.append(dialog);
  return new Promise((resolve) => {
    const done = (ai: Found | null) => {
      dialog.close();
      dialog.remove();
      resolve(ai);
    };
    const start = () => done(found[Number(dialog.querySelector<HTMLInputElement>('input:checked')!.value)]);
    dialog.addEventListener('cancel', () => done(null));
    // the arrows move between the AIs, Enter starts
    dialog.addEventListener('keydown', (event) => {
      if (event.key === 'Enter' && (event.target as HTMLElement).matches('input')) start();
    });
    dialog.querySelector('[value=cancel]')!.addEventListener('click', () => done(null));
    dialog.querySelector('[value=start]')!.addEventListener('click', start);
    dialog.showModal();
    dialog.querySelector<HTMLElement>('input:checked')!.focus();
  });
}

/** What `work` gives, `text` shown over the window while it takes longer than a moment. */
async function waiting<Result>(text: string, work: Promise<Result>): Promise<Result> {
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-pick', tabIndex: -1, autofocus: true });
  dialog.append(Object.assign(document.createElement('p'), { textContent: text }));
  dialog.addEventListener('cancel', (event) => event.preventDefault());
  const show = setTimeout(() => {
    document.body.append(dialog);
    dialog.showModal();
  }, 200);
  try {
    return await work;
  } finally {
    clearTimeout(show);
    dialog.remove();
  }
}

/** The button 「AI와 대화」, the document shown being the file at `doc` (its folder is where a CLI starts). */
export const talkToAi = single(async (doc: string | null, openSettings: () => void): Promise<void> => {
  const mcp = await invoke<McpState>('mcp_state');
  if (!mcp.on) {
    const { error } = await setMcp(true);
    if (error) return void message(`AI 연결(MCP)을 켜지 못했습니다.\n\n${error}`, { title: APP, kind: 'error' });
  }
  const found = await waiting('이 컴퓨터에서 AI를 찾는 중입니다…', invoke<Found[]>('ai_find'));
  if (!found.length) {
    const said =
      '이 컴퓨터에서 Hossam Lecture Studio와 연결할 AI를 찾지 못했습니다.\n\n' +
      '지원하는 AI: Claude(데스크톱 앱, Claude Code), Codex(데스크톱 앱, CLI), Gemini CLI, GitHub Copilot CLI. 각 회사의 안내대로 설치한 뒤 다시 누르세요.\n\n' +
      BY_HAND;
    if (await ask(said, { title: APP, kind: 'info', okLabel: '설정 열기', cancelLabel: '닫기' })) openSettings();
    return;
  }
  const ai = found.length === 1 ? found[0] : await pick(found);
  if (!ai) return;
  try {
    const said = await waiting(`${ai.name}에 연결하는 중입니다…`, invoke<string | null>('ai_open', { id: ai.id, doc: doc && plainPath(doc) }));
    if (said) await message(said, { title: APP, kind: 'info' });
  } catch (error) {
    await message(`${ai.name}에 연결하지 못했습니다.\n\n${error}\n\n${BY_HAND}`, { title: APP, kind: 'error' });
  }
});
