// The page that lays an md or a notebook out for 「PDF로 내보내기」 (DESIGN
// 「판서 포함 PDF 내보내기」), in a hidden window of its own (export.rs): the md
// viewer draws the document with the settings its tab has; this page lays it
// out as the tab shows it (본문 폭, 글자 크기, 확대, 색), puts it on pages of
// paper scaled to the paper's width, moves a block that would cross onto the
// next page down to that page, and puts each block's lines in it as SVG, so
// that the lines go with their block whichever way the system cuts pages.
// The app gives the job (`window.__hvExport`); this page tells it where the
// pages are by moving to an address the app stops (`tell`).
import './chrome.ts';
import '../../upstream/md-viewer/extension/viewer.js';
import { DEFAULTS, PAPER_SIZES } from '../../upstream/md-viewer/extension/settings.js';
import { pages, push, sheet, svgOf, type Line } from '../export/layout.ts';
import { spellFonts } from '../export/spelled.ts';
import { mdSpace, type Block } from './blocks.ts';
import { wholeMath } from './math.ts';

/** What the tab hands over: its column's width, its 확대, and its lines with their blocks. */
type MdJob = { column: number; zoom: number; strokes: (Line & { at: Block })[] };

declare global {
  interface Window {
    __hvExport?: MdJob;
  }
}

const $ = (id: string) => document.getElementById(id)!;
const viewer = $('v-viewer');
const doc = $('v-doc');
const mac = navigator.userAgent.includes('Macintosh');
/** The size of paper in points, and in CSS pixels as WebView2 prints them. */
const PT_PER_MM = 72 / 25.4;
const PX_PER_MM = 96 / 25.4;

/** Tells the app how the layout went (export.rs), which stops the move and reads it. */
function tell(said: object): void {
  location.href = `/__hv-export?d=${encodeURIComponent(JSON.stringify(said))}`;
}

/** Waits for `got` to give something, by timers: a hidden web view may not draw frames. */
async function until<T>(got: () => T | null | undefined | false, ms: number, what: string): Promise<T> {
  const end = Date.now() + ms;
  for (;;) {
    const value = got();
    if (value) return value;
    if (Date.now() > end) throw new Error(what);
    await new Promise((r) => setTimeout(r, 50));
  }
}

/** The document drawn, its pictures loaded, and nothing changed for a while. */
async function drawn(): Promise<void> {
  await until(() => !document.body.classList.contains('v-no-doc') && doc.childElementCount > 0, 30_000, '문서를 그리지 못했습니다');
  let changed = Date.now();
  const watch = new MutationObserver(() => (changed = Date.now()));
  watch.observe(doc, { childList: true, subtree: true, attributes: true });
  await until(() => Date.now() - changed > 400, 15_000, '문서가 계속 바뀝니다').finally(() => watch.disconnect());
  const loaded = () => [...doc.querySelectorAll('img')].every((img) => img.complete && (img.getAttribute('src') || !img.dataset.src || 'lost' in img.dataset));
  await until(loaded, 15_000, '그림을 읽지 못했습니다').catch(() => {});
  await document.fonts.ready;
}

async function run(): Promise<void> {
  const job = await until(() => window.__hvExport, 30_000, '앱이 내보낼 판서를 주지 않았습니다');
  await drawn();
  if (mac) await spellFonts(doc);
  const settings = await (window as unknown as { chrome: { storage: { local: { get(d: object): Promise<typeof DEFAULTS> } } } }).chrome.storage.local.get(DEFAULTS);
  const [short, long] = PAPER_SIZES[settings.pdfPageSize as keyof typeof PAPER_SIZES] ?? PAPER_SIZES.A4;
  const [w, h] = settings.pdfPageOrientation === 'landscape' ? [long, short] : [short, long];
  const paper = { width: w, height: h, margin: (settings.pdfPageMargin * 25.4) / 96 };

  // the screen's layout, without the sidebars and toolbars, in the flow of the page
  const background = getComputedStyle(viewer).backgroundColor;
  const page = sheet(job.column, paper);
  const m = page.margin;
  document.head.append(
    Object.assign(document.createElement('style'), {
      textContent: `
body>:not(#v-viewer),.v-resizer,.hv-ink{display:none!important}
html,body{height:auto!important;overflow:visible!important;margin:0!important;background:${background}!important;scrollbar-width:none}
::-webkit-scrollbar{display:none}
#v-viewer{position:relative!important;inset:auto!important;overflow:hidden!important;transition:none!important;box-sizing:border-box!important;width:${page.width}px!important;padding:${m}px ${m}px 0!important;transform-origin:0 0}
#v-paper{width:${job.column}px!important;margin:0!important}
.hv-gap{margin:0!important;padding:0!important;border:0!important}`,
    }),
  );
  doc.style.setProperty('zoom', String(job.zoom));
  // nothing scrolls on paper
  await wholeMath(doc);

  // each line's block, found before the gaps go in among the blocks
  const { find, boxOf } = mdSpace(viewer, doc, () => job.zoom);
  const lines = new Map<Element, Line[]>();
  for (const { at, ...line } of job.strokes) {
    const el = find(at);
    if (el) lines.set(el, [...(lines.get(el) ?? []), line]);
  }

  /** How far each block's lines reach above its top and below it, worked out once: the lines move with their block. */
  const reach = new Map<Element, [number, number]>();
  for (const [block, drawn] of lines) {
    const ys = drawn.flatMap((line) => line.points.flatMap(([, y]) => [y * job.zoom - line.width, y * job.zoom + line.width]));
    reach.set(block, [Math.min(...ys), Math.max(...ys)]);
  }

  /** Down an element and its lines, from the top of the first page. */
  const extent = (el: Element): [number, number] => {
    const box = boxOf(el);
    let [top, bottom] = [box.top, box.top + box.height];
    for (const [block, [above, below]] of reach) {
      if (!el.contains(block)) continue;
      const at = block === el ? box.top : boxOf(block).top;
      top = Math.min(top, at + above);
      bottom = Math.max(bottom, at + below);
    }
    return [top, bottom];
  };

  /** Moves `el` down by `by`: a gap before it, its height fixed once more as margins no longer fold together. */
  const gap = (el: Element, by: number) => {
    const target = extent(el)[0] + by;
    const row = el.tagName === 'TR';
    const filler = document.createElement(row ? 'tr' : 'div');
    filler.className = 'hv-gap';
    const sized = row ? filler.appendChild(Object.assign(document.createElement('td'), { colSpan: 999, className: 'hv-gap' })) : filler;
    // inside the document, whose 확대 scales the gap too
    sized.style.height = `${by / job.zoom}px`;
    el.before(filler);
    const off = target - extent(el)[0];
    if (Math.abs(off) > 0.25) sized.style.height = `${Math.max(0, by + off) / job.zoom}px`;
  };

  const heading = (el: Element) => /^H[1-6]$/.test(el.tagName);
  const breakAt = { h1: /^H1$/, 'h1-h2': /^H[12]$/ }[settings.pageBreakBefore as string];
  const breaksBefore = (el: Element) => el.classList.contains('jp-PageBreakBefore') || !!breakAt?.test(el.tagName);
  /** What a block taller than a page is cut between: its rows, items or parts; none for text, code or a picture. */
  const parts = (el: Element): Element[] => {
    if (el.tagName === 'TABLE') return [...el.querySelectorAll(':scope > thead > tr, :scope > tbody > tr, :scope > tr')];
    if (/^(UL|OL|BLOCKQUOTE|DIV|SECTION|DETAILS|DL|FIGURE)$/.test(el.tagName)) return [...el.children];
    return [];
  };

  const lay = (list: Element[]) => {
    list.forEach((el, i) => {
      if (getComputedStyle(el).display === 'none') return;
      if (i > 0 && breaksBefore(el)) {
        const top = extent(el)[0];
        const start = Math.floor(top / page.height) * page.height + m;
        if (top > start + 0.5) gap(el, start + page.height - top);
      }
      const [top, bottom] = extent(el);
      const by = push(top, bottom, page.height, m);
      if (!by) {
        const inside = parts(el);
        if (bottom - top > page.height - 2 * m && inside.length > 1) lay(inside);
        return;
      }
      // a heading goes with what follows it, when both fit on a page
      let first = i;
      while (first > 0 && heading(list[first - 1])) first--;
      const lead = extent(list[first])[0];
      if (first < i && bottom - lead <= page.height - 2 * m) gap(list[first], by + top - lead);
      else gap(el, by);
    });
  };
  lay([...doc.children]);

  // each block's lines in it, in the block's own pixels, which 확대 scales as it scales the block
  for (const [el, drawn] of lines) {
    const box = boxOf(el);
    const width = box.width / job.zoom;
    // a row holds cells only: its lines go in its first one
    const self = ((el as HTMLTableRowElement).cells?.[0] ?? el) as HTMLElement;
    const own = boxOf(self);
    const [dx, dy] = [(box.left - own.left) / job.zoom - self.clientLeft, (box.top - own.top) / job.zoom - self.clientTop];
    const inner = (line: Line): Line => ({ ...line, points: line.points.map(([x, y]) => [x * width + dx, y + dy]) });
    const svg = new DOMParser().parseFromString(svgOf(drawn.map(inner), width, box.height / job.zoom), 'image/svg+xml').documentElement;
    const style = getComputedStyle(self);
    if (style.position === 'static') self.style.position = 'relative';
    // a box that clips what it does not need to (a code block that fits) lets the lines out
    if (style.overflow !== 'visible' && self.scrollWidth <= self.clientWidth + 1 && self.scrollHeight <= self.clientHeight + 1) self.style.overflow = 'visible';
    self.style.breakInside = 'avoid';
    self.append(document.importNode(svg, true));
  }

  const bottom = Math.max(...[...doc.children].map((el) => extent(el)[1]));
  const count = pages(bottom, page.height);
  viewer.style.setProperty('height', `${count * page.height}px`, 'important');

  if (mac) {
    // WKWebView draws a part of the page as a PDF page of its size in points (export.rs)
    const scale = (paper.width * PT_PER_MM) / page.width;
    const [pw, ph] = [paper.width * PT_PER_MM, paper.height * PT_PER_MM];
    viewer.style.transform = `scale(${scale})`;
    document.body.style.minHeight = `${count * page.height * Math.max(1, scale)}px`;
    tell({ rects: Array.from({ length: count }, (_, k) => [0, k * ph, pw, ph]) });
  } else {
    // WebView2 prints pages of the paper's size, the page scaled to fill them
    tell({ paper: [paper.width / 25.4, paper.height / 25.4], scale: (paper.width * PX_PER_MM) / page.width, screen: true });
  }
}

run().catch((error) => tell({ error: String(error instanceof Error ? error.message : error) }));
