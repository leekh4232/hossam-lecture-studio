// The md and notebook viewer of a tab (DESIGN 「md」): Hossam MD Viewer's
// viewer with its themes, given the document as ?file=<file URL>, its Chrome
// made of the app (chrome.ts), and pen markup over it that is not saved
// (DESIGN 「md·Slidev 판서」, owner 2026-12-20): it stays while the tab is
// open, following the text, and goes with the tab. Its toolbar is the PDF
// viewer's (ink/toolbar.ts); the md viewer's own controls are in its 보기 설정.
import './chrome.ts';
import { started } from './start.ts';
import '../../upstream/md-viewer/extension/viewer.js';
import '../../src-tauri/src/places.js';
import { invoke } from '@tauri-apps/api/core';
import { Drawing, type Place } from '../ink/drawing.ts';
import { Ink } from '../ink/ink.ts';
import { serveMenu } from '../ink/page.ts';
import { Bar, menuHead, menuItem, menuRule } from '../ink/toolbar.ts';
import { Zoom } from '../ink/zoom.ts';
import { takeDrops } from '../platform/drop.ts';
import { shell } from '../platform/shell.ts';
import { looksSlidev } from '../slidev/kind.ts';
import { mdSpace, type Block } from './blocks.ts';
import { linkOf, pathOf } from './paths.ts';
import { selectedText, shownOf } from './math.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { exportButton, exportPdf } from '../platform/export.ts';

const $ = (id: string) => document.getElementById(id)!;
const viewer = $('v-viewer');
const doc = $('v-doc');
const file = new URLSearchParams(location.search).get('file');

// The md viewer's own toolbar gives way to the app's, which holds its
// controls; its page starts below the app's (--v-top).
document.head.append(
  Object.assign(document.createElement('style'), {
    textContent: '#v-toolbar{display:none!important}:root{--v-top:var(--hv-bar-h,52px)}',
  }),
);

// ---------- where a line is: the block it was drawn on ----------

const { space, blocks, find } = mdSpace(viewer, doc, () => zoom.level);

// 확대·축소 of the document alone, apart from the viewer's 글자 크기 (DESIGN
// 「확대·축소」): pictures, tables and code grow with the text; the place read
// stays where it was.
const zoom = new Zoom((level, was) => {
  const top = viewer.scrollTop / was;
  doc.style.setProperty('zoom', String(level));
  viewer.scrollTop = top * level;
  redraw();
}, viewer);

const ink = new Ink(viewer, space);

// What the AI draws, on the text itself: it follows the text as it flows
// again. A page wide area is refused, as the text under it would move.
const { list, hold } = window.__hvPlaces!;
const drawn = new Drawing({
  anyPage: false,
  texts: async (text) => placesOf({ text }),
  pictures: async () => placesOf({}),
});
ink.drawing = window.hvDraw = drawn;
function placesOf(sought: { text?: string }): Place[] {
  const { left, top, right, bottom } = viewer.getBoundingClientRect();
  return list(doc, sought, zoom.level, [left, top, right, bottom]).map((place, i) => ({
    ...place,
    hold: () => {
      const held = hold(() => doc, { ...sought, nth: i + 1 }, () => zoom.level);
      return {
        layer: () => ink.under,
        // on the layer, which scrolls with the document
        rects() {
          const host = viewer.getBoundingClientRect();
          const [x, y] = [viewer.scrollLeft - host.left, viewer.scrollTop - host.top];
          return held.rects()?.map(([x0, y0, x1, y1]): Rect => [x0 + x, y0 + y, x1 + x, y1 + y]) ?? null;
        },
        unit: () => zoom.level,
        reveal([, y0, , y1]) {
          const { scrollTop, clientHeight } = viewer;
          if (y0 >= scrollTop && y1 <= scrollTop + clientHeight) return;
          viewer.scrollTop = (y0 + y1 - clientHeight) / 2;
          viewer.dispatchEvent(new Event('hv-moved')); // the viewer does not go back to where it was
        },
      };
    },
  }));
}

// ---------- the toolbar ----------

const click = (id: string) => () => $(id).click();
const pressed = (id: string) => $(id).getAttribute('aria-pressed') === 'true';

/** Items of 보기 설정 for the md viewer's own controls, as they are now: each does what the control does. */
function mdItems(): HTMLElement[] {
  const radios = (selector: string, label: (el: HTMLElement) => string, checked: (el: HTMLElement) => boolean) =>
    [...document.querySelectorAll<HTMLElement>(selector)].map((el) => menuItem(label(el), () => el.click(), checked(el)));
  const isChecked = (el: HTMLElement) => el.getAttribute('aria-checked') === 'true';
  return [
    menuRule(),
    menuHead('색상 테마'),
    ...radios('#v-theme-menu [data-theme-id]', (el) => el.textContent ?? '', isChecked),
    menuRule(),
    menuHead('스타일 테마'),
    ...radios('#v-style-menu [data-style-id]', (el) => el.querySelector('.v-style-text > span')?.textContent ?? '', isChecked),
    menuRule(),
    menuHead('본문 폭'),
    ...radios('#v-width [data-width]', (el) => el.title.replace(/^본문 폭: /, ''), (el) => el.getAttribute('aria-pressed') === 'true'),
    menuRule(),
    menuHead(`글자 크기 ${$('v-font-reset').textContent}`),
    menuItem('글자 크게', click('v-font-up')),
    menuItem('글자 작게', click('v-font-down')),
    menuItem('원본 크기', click('v-font-reset')),
    menuRule(),
    menuItem('미니맵 · 북마크', click('v-toggle-right'), pressed('v-toggle-right')),
  ];
}

const side = { toggle: click('v-toggle-left'), shown: () => pressed('v-toggle-left') };
/** 찾기: the md viewer's 제목 찾기, its 목차 opened first. */
function findHeading(): void {
  if (!side.shown()) side.toggle();
  ($('v-toc-filter') as HTMLInputElement).focus();
}
const bar = new Bar(ink, zoom, { side, find: findHeading, view: mdItems, more: [menuItem('md 보기 설정…', click('v-options'))] });
const KIND = file && /\.ipynb$/i.test(file) ? 'Jupyter 노트북' : 'Markdown';

// 「PDF로 내보내기」 (DESIGN 「판서 포함 PDF 내보내기」): the document as this tab
// lays it out, its lines with their blocks, laid out again in a hidden window
// (export.ts) as wide as this page, so that the text flows as it does here.
function exportDoc(pick: boolean): void {
  const name = named();
  if (!file || name === null) return;
  const job = {
    column: $('v-paper').offsetWidth,
    zoom: zoom.level,
    open: [...doc.querySelectorAll('details')].map((el) => el.open),
    // one hidden as its text is gone stays so
    strokes: ink.strokes.filter((s) => find(s.at as Block)).map(({ at, ...line }) => {
      const { index, text } = at as Block;
      return { ...line, at: { index, text } };
    }),
  };
  // the document's ?file= and ?path= (chrome.ts)
  void exportPdf({ page: `md/export.html${location.search}`, width: innerWidth, height: innerHeight, job }, name, ink.settings, pick);
}
exportButton(bar.root, exportDoc);

// 본문 폭 on the bar, as Hossam MD Viewer has it on its toolbar (기본 · 와이드 ·
// 가득 채움, 이슈 1): the viewer's own buttons, moved out of its hidden toolbar
// in the bar's look; the viewer still keeps the choice and presses them.
const widths = $('v-width');
widths.className = 'seg';
for (const button of widths.querySelectorAll('button')) {
  button.className = '';
  button.querySelector('svg')!.classList.add('ic', 'sm');
}
bar.root.querySelector('#view-btn')!.before(widths);

// lines drawn again where their blocks are now, as the text flows again
let drawing = 0;
let lost = 0;
function redraw(): void {
  cancelAnimationFrame(drawing);
  drawing = requestAnimationFrame(() => {
    ink.draw();
    // one whose text is only folded away comes back with it
    const now = ink.strokes.filter((s) => !find(s.at as Block)).length;
    if (now > lost) toast(`판서 ${now}개는 그린 자리의 글이 바뀌어 숨겼습니다`);
    lost = now;
  });
}
new ResizeObserver(redraw).observe(doc);
new MutationObserver(redraw).observe(doc, { childList: true });
// 「화면 모양」 moves the text without a change of its size (look-page.css)
new MutationObserver(redraw).observe(document.documentElement, { attributeFilter: ['data-look'] });
addEventListener('resize', redraw);
// a code block or a table scrolled in itself takes what the AI drew on it along
viewer.addEventListener('scroll', (event) => event.target !== viewer && redraw(), { capture: true, passive: true });

function toast(text: string): void {
  const el = $('v-toast');
  el.textContent = text;
  el.hidden = false;
  setTimeout(() => (el.hidden = true), 3200);
}

// A right click on the document shows the tools there, as on a PDF's pages
// (platform/panel.ts); with text chosen, on a link or a field it stays the
// web view's own menu, to copy.
viewer.addEventListener('contextmenu', (event) => {
  if (event.defaultPrevented || String(getSelection()).trim()) return;
  if ((event.target as Element).closest('a, input, textarea, select')) return;
  event.preventDefault();
  bar.panelAt(event.clientX, event.clientY, event.buttons !== 0);
});

// A link opens as the app opens documents, in a tab of its own, or in the
// browser: the page of the tab goes nowhere else (viewer.js gives the links).
const docPath = new URLSearchParams(location.search).get('path') ?? (file && pathOf(file));
doc.addEventListener('click', (event) => {
  const link = (event.target as Element).closest('a, area');
  // in a picture drawn in the text (SVG) too
  const href = link?.getAttribute('href') ?? link?.getAttribute('xlink:href');
  if (!href || href.startsWith('#')) return;
  event.preventDefault();
  const { web, path } = linkOf(href);
  const opened = web ? invoke('open_web', { url: web }) : path ? invoke('open_linked', { doc: docPath, path }) : Promise.reject('파일이나 웹의 주소가 아닙니다');
  opened.catch((why) => toast(`링크를 열지 못했습니다. ${why}`));
});

// ---------- Slidev ----------

// A Markdown that is a Slidev deck can be seen as its slides; the app
// remembers that for the document (DESIGN 「Slidev」 md 원본).
if (file && /\.md$/i.test(file)) {
  const text = await window.hvReadFileUrl!(file).then((blob) => blob.text(), () => '');
  if (looksSlidev(text)) {
    const button = Object.assign(document.createElement('button'), { type: 'button', className: 'btn', textContent: 'Slidev로 보기', title: '이 문서를 Slidev 슬라이드로 봅니다' });
    button.addEventListener('click', () => shell.switchView(window, 'slidev'));
    bar.root.querySelector('#tools')!.prepend(button);
  }
}

// ---------- what the app's MCP reads (src/shell/mcp.ts) ----------

// The text on screen: the innermost blocks the viewer shows, with one before
// and one after; the app reads the whole text from the file itself. The
// pictures on screen, cut to the viewer, of which it reads the text.
window.hvRead = {
  where: () => ({ page: null, pages: null, kind: KIND }),
  async shown() {
    const box = viewer.getBoundingClientRect();
    const all = blocks();
    const seen = all.flatMap((el, i) => {
      const r = el.getBoundingClientRect();
      return r.bottom > box.top && r.top < box.bottom ? [i] : [];
    });
    if (!seen.length) return '';
    return all.slice(Math.max(0, seen[0] - 1), seen.at(-1)! + 2).map((el) => shownOf(el as HTMLElement).trim()).filter(Boolean).join('\n\n');
  },
  selected: async () => selectedText(),
  async pictures() {
    const box = viewer.getBoundingClientRect();
    return [...viewer.querySelectorAll('img')].flatMap((img) => {
      const r = img.getBoundingClientRect();
      const [left, top] = [Math.max(r.left, box.left), Math.max(r.top, box.top)];
      const [right, bottom] = [Math.min(r.right, box.right), Math.min(r.bottom, box.bottom)];
      return right > left && bottom > top ? [{ rect: [left, top, right - left, bottom - top] as [number, number, number, number] }] : [];
    });
  },
};

// ---------- the window's page ----------

const named = () => (document.body.classList.contains('v-no-doc') ? null : $('v-filename').textContent);
const report = () => {
  bar.title(named() ?? 'Hossam Lecture Studio', named() === null ? '열린 문서 없음' : `${KIND} · 판서는 저장되지 않음`);
  shell.report(window, { name: named(), failed: !!file && named() === null, dirty: false });
};
new MutationObserver(report).observe(document.body, { attributes: true, attributeFilter: ['class'] });
new MutationObserver(report).observe($('v-filename'), { childList: true, characterData: true, subtree: true });

serveMenu(ink, zoom, bar, { find: findHeading, sidebar: side.toggle, export: () => exportDoc(false) });
takeDrops();

// ready first: a report before it is taken for the empty screen a viewer starts with
started();
shell.ready(window);
report();
