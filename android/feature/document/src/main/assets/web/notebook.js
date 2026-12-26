// ipynb를 화면에 넣을 요소로 만듦. 셀은 md-viewer의 renderNotebook이 그리고, 여기서는 앞뒤로 다듬기만 함

import { renderNotebook } from './md-viewer/render.js';
import { fragment } from './fragment.js';

// renderNotebook이 터미널 색을 적는 꼴. 정리(sanitize.js)가 style을 지우므로 data-ansi로 바꿔 넘김
const ANSI = /<span style="(font-weight: bold)?(?:; )?(?:color: (#[\da-f]{6}))?">/gi;

// 열 수 없으면 까닭(앱의 AppError 이름)을 돌려줌
export function notebookOf(text, math) {
  let notebook;
  try {
    notebook = JSON.parse(text);
  } catch {
    return 'NotNotebook';
  }
  if (notebook?.nbformat < 4) return 'OldNotebook';
  if (!Array.isArray(notebook?.cells)) return 'NotNotebook';
  const sheet = document.createElement('div');
  sheet.className = 'jp-Notebook';
  notebook.cells.forEach((cell) => sheet.append(cellOf(cell, notebook.metadata, math)));
  return sheet;
}

// 셀마다 따로 그려, 짝이 맞지 않는 태그가 든 셀이 다음 셀까지 흩뜨리지 않게 함
function cellOf(cell, metadata, math) {
  const ready = { ...cell, outputs: (cell.outputs ?? []).map(readyOutput) };
  ready.source = [cell.source ?? ''].flat().join('');
  if (cell.cell_type === 'markdown') ready.source = math.hide(ready.source);
  const html = renderNotebook({ metadata, cells: [ready] });
  const content = fragment(
    html.replace(ANSI, (_, bold, color = '') => `<span data-ansi="${color}"${bold ? ' class="v-bold"' : ''}>`),
  );
  const shell = content.firstElementChild;
  shell.replaceWith(...shell.childNodes);
  if (cell.cell_type === 'code') content.querySelector('.jp-InputArea-editor').dataset.count = cell.execution_count ?? ' ';
  content.querySelectorAll('[data-ansi]').forEach((span) => span.style.setProperty('--ansi', span.dataset.ansi));
  return content;
}

function readyOutput(output) {
  const data = { ...output.data };
  const change = (mime, next = (value) => value) => {
    // 여러 줄 값은 배열로도 적힘
    if (data[mime]) data[mime] = next([data[mime]].flat().join(''));
  };
  change('image/png');
  change('image/jpeg');
  change('image/svg+xml', svgImage);
  change('text/html', withoutButtons);
  return { ...output, data };
}

// 정리가 SVG 안의 style까지 지우면 matplotlib 그림의 색이 사라짐. 그림 파일로 넣으면 그대로 보이고 스크립트도 돌지 않음
function svgImage(svg) {
  const named = svg.replace(/<svg(?![^>]*\sxmlns=)/, '<svg xmlns="http://www.w3.org/2000/svg"');
  return `<img src="data:image/svg+xml;charset=utf-8,${encodeURIComponent(named)}">`;
}

// 정리는 단추의 껍데기만 벗겨 안의 아이콘이 남음(Colab의 표). 먼저 통째로 뺌
function withoutButtons(html) {
  if (!/<button/i.test(html)) return html;
  const template = document.createElement('template');
  template.innerHTML = html;
  template.content.querySelectorAll('button').forEach((button) => button.remove());
  return template.innerHTML;
}
