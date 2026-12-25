// The md tab before its viewer has started, and when it does not: the viewer
// opens its document as it starts, and what entry.ts adds (the toolbar, the
// menu bar's items, telling the window's page) runs only after that. So
// 열기 and 닫기 of the menu bar work from the first, and an error as it
// starts shows in the page, the tab telling the window's page that its
// document did not open. Imported by entry.ts before the viewer.
import { closeDoc, open } from '../ink/page.ts';
import { shell } from '../platform/shell.ts';

window.viewerClose = closeDoc;
window.hvMenu = (id) => {
  if (id === 'open') void open();
  else if (id === 'close') void closeDoc();
};

function failed(event: ErrorEvent): void {
  // a notice, not an error: the bar's height changed as it took its look (platform/look.ts)
  if (event.message.startsWith('ResizeObserver loop')) return;
  started();
  document.body.classList.add('v-no-doc');
  document.getElementById('v-empty')!.hidden = false;
  document.getElementById('v-hint')!.textContent = `문서를 열지 못했습니다. 「열기」로 다시 열거나 「닫기」로 닫을 수 있습니다. (${event.error?.message ?? event.message})`;
  shell.ready(window);
  shell.report(window, { name: null, failed: true, dirty: false });
}
addEventListener('error', failed);

/** The viewer has started: an error from now on is not its start's. */
export function started(): void {
  removeEventListener('error', failed);
}
