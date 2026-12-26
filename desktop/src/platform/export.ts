// 「PDF로 내보내기」 of an md, a notebook or a Slidev deck with its lines
// (DESIGN 「판서 포함 PDF 내보내기」): the tab hands the app what to lay out,
// the app lays it out in a hidden window of its own and prints it with the
// system's PDF (src-tauri/src/export.rs), and writes it where 다른 이름으로
// 저장 of a PDF would: the downloads folder, or a place picked, as 환경 설정
// 「저장 위치」 says.
import { invoke } from '@tauri-apps/api/core';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { shell } from './shell.ts';
import type { Settings } from '../../upstream/pdf-viewer/src/shared/settings.ts';

/** What the hidden window lays out: the page to open, its size, and what that page is given. */
export type Job = { page: string; width: number; height: number; job: unknown };

let busy = false;

/**
 * The toolbar's 저장 and 다른 이름으로 저장 on a page they can be done on. The
 * lines cannot go into the md, the notebook or the deck, so 저장 says so and
 * offers the copy with them, 「PDF로 내보내기」 (as 환경 설정 「저장 위치」
 * says); 다른 이름으로 저장 writes that copy where a place is picked.
 */
export function exportButton(root: HTMLElement, run: (pick: boolean) => void): void {
  const on = (selector: string, label: string, act: () => void) => {
    const button = root.querySelector<HTMLButtonElement>(selector)!;
    button.disabled = false;
    button.removeAttribute('aria-disabled');
    button.title = label;
    button.setAttribute('aria-label', label);
    button.addEventListener('click', act);
  };
  on('#save-btn', '저장', async () => {
    const copy = await ask('판서는 이 문서의 원본 파일에 넣을 수 없어 원본에 저장하지 않습니다. 원본은 그대로 둡니다.\n\n판서를 넣은 PDF 사본으로 저장할까요?', {
      title: '저장',
      kind: 'info',
      okLabel: 'PDF로 저장',
      cancelLabel: '취소',
    });
    if (copy) run(false);
  });
  on('#save-as-btn', '다른 이름으로 저장(판서를 넣은 PDF)', () => run(true));
}

/** Lays `what` out as a PDF named after the document `name` and writes it, where a place is picked with `pick`; tells how it went. */
export async function exportPdf(what: Job, name: string, settings: Settings, pick: boolean): Promise<void> {
  if (busy) return;
  const file = `${name.replace(/\.[^.]+$/, '') || 'document'}.pdf`.replace(/[\\/:*?"<>|]/g, '_');
  let to: { downloads: string } | { path: string } = { downloads: file };
  if (pick || settings.saveTo === 'pick') {
    const path = await invoke<string | null>('pick_save', { name: file, folder: null, filters: [{ name: 'PDF', extensions: ['pdf'] }] });
    // the file of another tab is not written over (files.ts showSaveFilePicker)
    if (!path || (await shell.inOtherTab(window, path))) return;
    to = { path };
  }
  busy = true;
  const note = notice('PDF로 내보내는 중입니다…');
  try {
    const saved = await invoke<string>('export_pdf', { ...what, to });
    notice(`판서를 넣어 「${saved}」에 저장했습니다`, note);
  } catch (error) {
    note.remove();
    await message(`PDF로 내보내지 못했습니다.\n\n${error}`, { title: 'PDF로 내보내기', kind: 'error' });
  } finally {
    busy = false;
  }
}

/** A short notice at the bottom of the page, in place of `was`; it goes by itself a while after. */
function notice(text: string, was?: HTMLElement): HTMLElement {
  const el = was ?? document.body.appendChild(Object.assign(document.createElement('div'), { className: 'hv-notice' }));
  el.textContent = text;
  el.style.cssText =
    'position:fixed;left:50%;bottom:var(--notice-bottom,24px);transform:translateX(-50%);z-index:60;padding:8px 14px;border-radius:8px;background:rgba(30,30,32,.92);color:#fff;font:13px/1.4 system-ui,sans-serif;max-width:80vw';
  if (was) setTimeout(() => el.remove(), 4000);
  return el;
}
