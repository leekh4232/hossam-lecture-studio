// The toolbar's button 「AI와 대화」, before 전체 화면, the same on every
// toolbar (DESIGN 「AI와 대화」); the window's page does the rest (src/shell/ai.ts).
import { shell } from './shell.ts';

// sparkles: an AI, of no one maker
const SPARKLES = '<svg class="ic" viewBox="0 0 24 24" aria-hidden="true"><path d="M10 4l1.6 5.4L17 11l-5.4 1.6L10 18l-1.6-5.4L3 11l5.4-1.6zM18 3v4M16 5h4M18 16v4M16 18h4"/></svg>';

export function aiButton(header: Element): void {
  const button = Object.assign(document.createElement('button'), { type: 'button', className: 'ibtn', id: 'ai-btn', innerHTML: SPARKLES, title: 'AI와 대화' });
  button.setAttribute('aria-label', button.title);
  button.addEventListener('click', () => shell.talkToAi());
  header.querySelector('#full-btn')!.before(button);
}
