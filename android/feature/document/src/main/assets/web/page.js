// 문서 화면. 앱(WebPage.kt)이 window.page의 함수를 부르고, 화면은 window.native로 알림.
// 글자 크기, 표 맞춤, 제목 id, 지금 제목은 hossam-md-viewer 980d19e의 extension/viewer.js에서 옮김(MIT, Copyright (c) 2026 이광호)

import './katex/katex.min.js';
import { renderMarkdown } from './md-viewer/render.js';
import { idOf, indexOfId } from './anchor.js';
import { fragment } from './fragment.js';
import { notebookOf } from './notebook.js';
import { MathText, copyMath, fitMath, mathFonts, textOf } from './math.js';
import * as ink from './ink.js';

// Hossam MD Viewer의 처음 값(px)
const FONT = 18;
const CODE_FONT = 16;
const WIDTHS = { NORMAL: 860, WIDE: 1200 };

// 앱의 DocumentKind마다 글을 화면에 넣을 요소로 만드는 함수. 열 수 없으면 까닭(글)을 돌려줌
const RENDERERS = {
  MARKDOWN: (text, math) => fragment(renderMarkdown(math.hide(text))),
  NOTEBOOK: notebookOf,
};

const root = document.documentElement;
const doc = document.getElementById('v-doc');
let headings = [];
let blocks = []; // 읽던 자리를 재는 단위. 셀 안의 글은 문단마다, 노트북의 코드와 출력은 통째로 하나
let place = { block: 0, offset: 0 }; // 보이는 영역 맨 위에 걸친 블록과 그 안의 비율
let theme = 'LIGHT';
let size = ''; // 지금 본문 폭과 글자 크기
let shownWidth = 0;
let cover = 0; // 겹쳐 뜬 도구가 가리는 위와 아래의 높이
let under = null;
let reporting = 0;
let settling = false; // 문서에 든 그림을 기다리는 중

// ---------- 문서 ----------

// kept는 내려놓기 전에 pack이 준 것. 다 그렸으면 true, 열 수 없으면 까닭을 돌려줌. 그리다 실패하면 앱은 null을 받음
function show(kind, text, at, kept) {
  const math = new MathText();
  const content = RENDERERS[kind](text, math);
  if (typeof content === 'string') return content;
  math.draw(content, katex);
  // 안드로이드 웹뷰는 role="math"의 aria-label을 화면 낭독에 넘기지 않음(웹뷰 162에서 확인)
  content.querySelectorAll('.hv-math').forEach((el) => {
    el.setAttribute('role', 'img');
    el.setAttribute('aria-roledescription', '수식');
  });
  const images = [...content.querySelectorAll('img')].map(window.hvLost ? readImage : holdImage);
  doc.replaceChildren(content);
  blocks = doc.querySelectorAll(`.jp-MarkdownCell .markdown-body > *, ${ink.CELL_BLOCKS}`);
  if (kept) folds().forEach((el, i) => (el.open = kept.open[i]));
  ink.swap(kept && ink.unpack(kept.ink));
  const all = [...doc.querySelectorAll('h1, h2, h3, h4, h5, h6')];
  nameHeadings(all);
  headings = all.filter((h) => textOf(h).trim());
  const top = Math.min(...headings.map(level));
  native.headings(JSON.stringify(headings.map((h) => ({ title: textOf(h).trim(), depth: level(h) - top }))));
  place = at;
  relayout();
  Promise.all(images).then(settle);
  if (math.formulas.length) mathFonts().then(relayout);
  return true;
}

const folds = () => [...doc.querySelectorAll('details')];

// 그림이 와서 글이 밀리면 읽던 자리로 다시 감
async function settle() {
  const waiting = [...doc.querySelectorAll('img')].filter((img) => !img.complete);
  if (!waiting.length) return;
  settling = true;
  await Promise.all(waiting.map((img) => new Promise((done) => (img.onload = img.onerror = done))));
  settling = false;
  relayout();
}

const level = (heading) => Number(heading.tagName[1]);

// 문서에 든 그림만 보임. 나머지는 읽을 수 없으므로 대체 글로 바꿈
function holdImage(img) {
  // 보일 때까지 미루면 settle이 끝나지 않고 PDF에서 빠짐
  img.removeAttribute('loading');
  const src = img.getAttribute('src') ?? '';
  if (/^data:/i.test(src)) return;
  const text = document.createElement('span');
  text.className = 'v-no-image';
  text.textContent = `그림: ${img.alt || src || '이름 없음'}`;
  img.replaceWith(text);
}

// 강의의 그림(fragment.js의 data-src)은 문서 옆에서 읽고(WebStage.kt), 읽지 못한 주소를 hvLost에 넣음
async function readImage(img) {
  img.removeAttribute('loading');
  const { src } = img.dataset;
  if (!src) return;
  const file = new URLSearchParams(location.search).get('file');
  if (!URL.canParse(src, file)) return;
  const { href } = new URL(src, file);
  const address = href.replace('file:///lecture/', `${location.origin}/lecture/`);
  if (address !== href && (await fetch(address)).ok) img.src = address;
  else window.hvLost.add(href);
}

// GitHub 방식의 id. 문서 안 링크(#제목)가 이 id로 감
function nameHeadings(all) {
  const used = new Map();
  all.forEach((h) => {
    if (h.id) return;
    const base = idOf(textOf(h));
    const n = used.get(base) ?? 0;
    used.set(base, n + 1);
    h.id = n ? `${base}-${n}` : base;
  });
}

doc.addEventListener('click', (event) => {
  const a = event.target.closest('a[href]');
  if (!a) return;
  event.preventDefault();
  const href = a.getAttribute('href');
  if (!href.startsWith('#')) return native.link(href);
  let id = href.slice(1);
  try {
    id = decodeURIComponent(id);
  } catch {
    // %가 주소 규칙에 맞지 않으면 적힌 그대로 찾음
  }
  const named = [...doc.querySelectorAll('[id]')];
  const target = named[indexOfId(named.map((el) => el.id), id)];
  if (target) goTo(target);
});

// ---------- 모양 ----------

function look(next, width, scale) {
  setTheme((theme = next));
  if (size === `${width} ${scale}`) return;
  size = `${width} ${scale}`;
  root.style.fontSize = `${FONT * scale}px`;
  root.style.setProperty('--v-code-size', `${CODE_FONT * scale}px`);
  root.style.setProperty('--v-doc-w', WIDTHS[width] ? `${Math.round(WIDTHS[width] * Math.min(scale, 1.6))}px` : '100%');
  ink.setScale(scale);
  relayout();
}

function setTheme(name) {
  root.dataset.npTone = name === 'DARK' ? 'dark' : 'light';
  root.dataset.viewerBase = name.toLowerCase();
}

// 한 줄에 들어가는 표는 앞 칸들을 글에 맞추고 마지막 칸이 남는 폭을 씀. 표마다 다시 배치하지 않게 재기와 바꾸기를 모아서 함
function fitTables() {
  const tables = [...doc.querySelectorAll('table')];
  tables.forEach((table) => table.classList.remove('v-fit', 'v-wrap', 'v-break'));
  const rooms = new Map(tables.map((table) => [table, table.parentElement.clientWidth]));
  tables.forEach((table) => table.classList.add('v-measure'));
  const fits = tables.map((table) => table.offsetWidth > 0 && table.offsetWidth <= rooms.get(table));
  tables.forEach((table, i) => {
    table.classList.remove('v-measure');
    if (fits[i] && !table.hasAttribute('width')) table.classList.add('v-fit');
  });
  let wide = tables;
  for (const cls of ['v-wrap', 'v-break']) {
    wide = wide.filter((table) => table.offsetWidth > rooms.get(table));
    wide.forEach((table) => table.classList.add(cls));
  }
}

// 글이 다시 흐른 뒤. 읽던 글을 제자리에 두고 판서를 다시 그림
function relayout() {
  const block = blocks[place.block] ?? blocks[0];
  // 빈 문서이거나 아직 화면에 붙지 않음. 붙으면 resize가 옴
  if (!innerWidth || !block) return;
  shownWidth = innerWidth;
  fitTables();
  fitMath(doc);
  const box = block.getBoundingClientRect();
  // 맨 앞이면 첫 블록 위의 여백까지 보이게 함
  scrollTo(0, place.block || place.offset ? scrollY + box.top + place.offset * box.height - cover : 0);
  ink.draw();
  report();
}

addEventListener('resize', () => {
  if (innerWidth !== shownWidth) relayout();
});
// 접은 글을 펴거나 글꼴이 늦게 와서 글이 밀리면 판서도 따라감
new ResizeObserver(ink.draw).observe(doc);
// 접혀 있던 수식은 펴야 폭을 잴 수 있음
doc.addEventListener('toggle', () => fitMath(doc), true);
doc.addEventListener('copy', copyMath);

// ---------- 자리 ----------

addEventListener('scroll', () => {
  if (settling || innerWidth !== shownWidth || reporting) return;
  reporting = setTimeout(() => {
    reporting = 0;
    // 기다리는 사이에 폭이 바뀌었으면 밀린 자리라 버림
    if (innerWidth !== shownWidth) return;
    place = topPlace();
    report();
  }, 100);
});

function topPlace() {
  for (let i = 0; i < blocks.length; i++) {
    const box = blocks[i].getBoundingClientRect();
    if (box.bottom > cover) return { block: i, offset: box.height ? Math.max(0, (cover - box.top) / box.height) : 0 };
  }
  return { block: 0, offset: 0 };
}

function report() {
  native.place(currentHeading(), place.block, place.offset);
}

// 위쪽 4분의 1을 지난 마지막 제목. 맨 아래에서는 보이는 마지막 제목. 없으면 -1
function currentHeading() {
  const atEnd = scrollY + innerHeight >= root.scrollHeight - 2;
  const line = atEnd ? innerHeight : cover + Math.min(140, innerHeight / 4);
  return headings.findLastIndex((h) => h.getBoundingClientRect().top <= line);
}

function goTo(el) {
  scrollTo(0, Math.max(0, scrollY + el.getBoundingClientRect().top - cover - 16));
  el.classList.remove('v-flash-target');
  void el.offsetWidth; // 같은 곳을 다시 눌러도 깜박이게 함
  el.classList.add('v-flash-target');
}

// ---------- 앱이 부르는 것 ----------

window.page = {
  show,
  // 웹뷰를 내려놓기 전에 옮겨 둘 것
  pack: () => ({ ink: ink.pack(), open: folds().map((el) => el.open) }),
  look,
  // 겹쳐 뜬 도구가 가리는 높이(px). 읽던 글은 도구 바로 아래에 그대로 둠
  makeRoom(top, bottom) {
    if (cover === top && under === bottom) return;
    const moves = cover !== top;
    cover = top;
    under = bottom;
    root.style.setProperty('--v-top', `${top}px`);
    root.style.setProperty('--v-bottom', `${bottom}px`);
    // 아래 여백은 글을 밀지 않음
    if (moves) relayout();
    else report();
  },
  goHeading: (index) => goTo(headings[index]),
  // 인쇄할 폭(px)을 돌려줌. PDF는 늘 밝은 종이로 만듦
  beforePrint() {
    const width = Math.ceil(document.getElementById('capture-root').getBoundingClientRect().width);
    root.style.setProperty('--v-print-w', `${width}px`);
    setTheme('LIGHT');
    fitMath(doc, true);
    ink.putInBlocks();
    return width;
  },
  afterPrint() {
    ink.takeOutOfBlocks();
    fitMath(doc);
    setTheme(theme);
  },
  ...ink.COMMANDS,
};

ink.watchHistory((canUndo, canRedo) => native.history(canUndo, canRedo));
native.ready();
