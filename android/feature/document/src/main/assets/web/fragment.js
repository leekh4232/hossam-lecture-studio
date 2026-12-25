import { sanitizeHtml } from './md-viewer/sanitize.js';

// 정리한 HTML을 아직 화면에 붙지 않은 조각으로. 그림도 붙인 뒤에야 읽음
export function fragment(html) {
  const template = document.createElement('template');
  template.innerHTML = sanitizeHtml(html);
  return template.content;
}
