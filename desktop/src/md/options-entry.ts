// 환경 설정 of an md tab: Hossam MD Viewer's options page with its Chrome made
// of the app (chrome.ts), with only what the app has: 보기 and 노트북. PDF
// export and its password are not in the app (DESIGN 「1차에서 뺌」), and 일반
// is about web pages the browser opens.
import './chrome.ts';
import { ask } from '@tauri-apps/plugin-dialog';
import { SCHEMA } from '../../upstream/md-viewer/extension/settings.js';
import { shell } from '../platform/shell.ts';

const KEPT = ['view', 'notebook'];
SCHEMA.splice(0, SCHEMA.length, ...SCHEMA.filter((section) => KEPT.includes(section.id)));
document.head.append(Object.assign(document.createElement('style'), { textContent: '.about{display:none!important}' }));
// Esc closes the panel, as on the app's own settings page
document.addEventListener('keydown', (event) => {
  if (event.key === 'Escape') shell.closeSettings();
});
// 「기본값으로 되돌리기」 asks by the browser's confirm(), which the web view of
// macOS answers 취소 unseen: the app asks, and the page goes on with its answer.
let agreed = false;
window.confirm = () => agreed;
document.addEventListener(
  'click',
  async (event) => {
    const button = (event.target as Element).closest<HTMLElement>('#reset');
    if (!button || agreed) return;
    event.stopPropagation();
    agreed = await ask('md 보기 설정을 모두 기본값으로 되돌릴까요?', { title: 'Hossam Lecture Studio', kind: 'warning', okLabel: '되돌리기', cancelLabel: '취소' });
    if (agreed) button.click();
    agreed = false;
  },
  { capture: true },
);

await import('../../upstream/md-viewer/extension/options.js');
