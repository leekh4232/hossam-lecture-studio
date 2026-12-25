import { sanitizeHtml } from './md-viewer/sanitize.js';

// 정리한 HTML을 아직 화면에 붙지 않은 조각으로. 그림도 붙인 뒤에야 읽음
export function fragment(html) {
  const template = document.createElement('template');
  template.innerHTML = sanitizeHtml(window.hvLost ? heldImages(html) : html);
  return template.content;
}

// 강의에서는 읽을 그림의 이름을 PC판처럼 data-src로 옮김. 정리가 `file:`처럼 모르는 주소를 지우면 빠진 그림을 알리지 못함.
// 인터넷의 그림은 그대로 두어, CSP가 막으면서 stage.js에 알리게 함
function heldImages(html) {
  const template = document.createElement('template');
  template.innerHTML = html;
  template.content.querySelectorAll('img[src]').forEach((img) => {
    const src = img.getAttribute('src');
    if (/^(data:|blob:|https?:)/i.test(src)) return;
    img.dataset.src = src;
    img.removeAttribute('src');
  });
  return template.innerHTML;
}
