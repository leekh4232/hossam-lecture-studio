// 「강의 만들기」 (docs/DRAFT.md 「시작하기」): asks what the lecture is about,
// and for a document to start from, and has the app make its folder with a
// draft without scenes (src-tauri/src/lesson/begin.rs). The draft's own tab
// says what to send the AI, which writes the rest (src/draft/entry.ts).
import { invoke } from '@tauri-apps/api/core';
import { looksSlidev } from '../slidev/kind.ts';
import { AROUND, fitting } from '../platform/fitting.ts';
import { APP } from './class.ts';
import { copies, type Beside } from './record.ts';

/** A document to start from: its file, and whether it is an md that is a deck. */
type From = { path: string; slides: boolean };

const FILTERS = [{ name: '교안', extensions: ['pdf', 'html', 'htm', 'md', 'markdown', 'ipynb'] }];

let asking = false;

/** Asks for a new lecture and makes it; `open` shows its draft in a tab. */
export function beginLecture(open: (path: string) => void): void {
  if (asking) return;
  asking = true;
  const dialog = Object.assign(document.createElement('dialog'), { className: 'sheet center hv-begin' });
  dialog.innerHTML = `
    <form>
      <h3>강의 만들기</h3>
      <p>빈 초안을 만듭니다. 슬라이드와 대본은 이 앱에 연결한 AI가 쓰고, 다 쓴 대본은 앱에서 확인합니다.</p>
      <label>주제<input name="topic" required maxlength="200" placeholder="예: 표준편차와 분산"></label>
      <label>대상<input name="audience" placeholder="예: 통계를 처음 배우는 사람"></label>
      <label>길이(분)<input name="minutes" type="number" min="1" max="180" placeholder="예: 10"></label>
      <label>부탁<textarea name="request" rows="3" placeholder="예: 쉬운 예시를 많이 넣기"></textarea></label>
      <div class="from"><span>이미 있는 교안으로 시작(고르지 않아도 됨)</span><button type="button" class="btn" value="pick">교안 고르기…</button><button type="button" class="btn" value="drop" hidden>빼기</button></div>
      <p class="copied" hidden></p>
      <p class="errtxt" role="alert" hidden></p>
      <div class="acts"><button class="btn main">만들기</button><button type="button" class="btn" value="cancel">취소</button></div>
    </form>`;
  const part = <T extends HTMLElement>(selector: string) => dialog.querySelector<T>(selector)!;
  const typed = (name: string) => part<HTMLInputElement>(`[name=${name}]`).value.trim();
  const tell = (error?: unknown) => {
    part('.errtxt').hidden = !error;
    part('.errtxt').textContent = String(error ?? '');
  };
  let from: From | null = null;
  const start = (picked: From | null, copied = '') => {
    from = picked;
    part('.from span').textContent = picked ? `교안: ${baseOf(picked.path)}` : '이미 있는 교안으로 시작(고르지 않아도 됨)';
    part('[value=drop]').hidden = !picked;
    part('.copied').hidden = !copied;
    part('.copied').textContent = copied;
  };
  const close = () => {
    asking = false;
    dialog.remove();
  };
  /** Does `act` with the buttons out of reach, and tells why it failed. */
  const doing = async (act: () => Promise<void>) => {
    const form = part('form');
    tell();
    form.inert = true;
    await act().catch(tell);
    form.inert = false;
  };

  part('[value=pick]').addEventListener('click', () => void doing(async () => {
    const path = await invoke<string | null>('pick_open', { filters: FILTERS });
    if (!path) return;
    const slides = /\.(md|markdown)$/i.test(path) && looksSlidev(new TextDecoder().decode(await invoke<ArrayBuffer>('read_file', { path })));
    // a PDF is all in its file
    const beside = /\.pdf$/i.test(path) ? null : await invoke<Beside | null>('class_deck', { path, slides });
    start({ path, slides }, beside ? copies(beside) : '교안의 복사본을 씁니다. 원본은 고치지 않습니다.');
  }));
  part('[value=drop]').addEventListener('click', () => start(null));
  part('[value=cancel]').addEventListener('click', close);
  dialog.addEventListener('cancel', close);
  part('form').addEventListener('submit', (event) => {
    event.preventDefault();
    void doing(async () => {
      const topic = typed('topic');
      if (!topic) throw '주제를 적으세요';
      const about = { topic, audience: typed('audience') || null, minutes: Number(typed('minutes')) || null, request: typed('request') || null };
      const path = await invoke<string>('draft_begin', { title: fitting('', topic, AROUND) || APP, about, document: from?.path ?? null, slides: from?.slides ?? false });
      close();
      open(path);
    });
  });
  document.body.append(dialog);
  dialog.showModal();
}

const baseOf = (path: string) => path.split(/[\\/]/).at(-1)!;
