// The page that lays an md or a notebook out for 「PDF로 내보내기」 (DESIGN
// 「판서 포함 PDF 내보내기」), in a hidden window of its own (export.rs): the md
// viewer draws the document with the settings its tab has; this page lays it
// out as the tab shows it (본문 폭, 글자 크기, 확대, 색), puts it on pages of
// paper scaled to the paper's width, moves a block that would cross onto the
// next page down to that page, or the lines of text past the cut of one longer
// than a page, and puts each block's lines in it as SVG, so
// that the lines go with their block whichever way the system cuts pages.
// The app gives the job (`window.__hvExport`); this page tells it where the
// pages are by moving to an address the app stops (`tell`).
import './chrome.ts';
import './printed.ts';
import '../../upstream/md-viewer/extension/viewer.js';
import { DEFAULTS, PAPER_SIZES } from '../../upstream/md-viewer/extension/settings.js';
import { pages, push, sheet, svgOf, type Line } from '../export/layout.ts';
import { spellFonts } from '../export/spelled.ts';
import { mdSpace, type Block } from './blocks.ts';
import { wholeMath } from './math.ts';

/** What the tab hands over: its column's width, its 확대, which <details> are open, and its lines with their blocks. */
type MdJob = { column: number; zoom: number; open: boolean[]; strokes: (Line & { at: Block })[] };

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

/** The document drawn, its <details> as `open` in the tab, its pictures loaded, and nothing changed for a while. */
async function drawn(open: boolean[]): Promise<void> {
  await until(() => !document.body.classList.contains('v-no-doc') && doc.childElementCount > 0, 30_000, '문서를 그리지 못했습니다');
  doc.querySelectorAll('details').forEach((el, i) => (el.open = open[i] ?? el.open));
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
  await drawn(job.open);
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
.hv-gap{display:block;margin:0!important;padding:0!important;border:0!important}
tr.hv-gap{display:table-row}td.hv-gap{display:table-cell}
#v-viewer *{break-before:auto!important;break-after:auto!important;break-inside:auto!important;orphans:1!important;widows:1!important}`,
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

  /** The gaps, each with the edge of the page it goes over, down the document. */
  const gaps = new Map<HTMLElement, number>();
  /** A gap of `by` to a place at `to`; inside the document, whose 확대 scales it too. */
  const filler = (tag: string, by: number, to: number) => {
    const made = Object.assign(document.createElement(tag), { className: 'hv-gap' });
    made.style.height = `${by / job.zoom}px`;
    gaps.set(made, Math.floor(to / page.height) * page.height);
    return made;
  };
  /** The cells of rows before `row` that go on over it. */
  const cellsOver = (row: Element) => {
    const cells: HTMLTableCellElement[] = [];
    for (let above = row.previousElementSibling, down = 1; above; above = above.previousElementSibling, down++) {
      cells.push(...[...(above as HTMLTableRowElement).cells].filter((cell) => cell.rowSpan > down));
    }
    return cells;
  };
  /** Moves `el` down by `by`: a gap before it, its height fixed once more as margins no longer fold together. */
  const gap = (el: Element, by: number) => {
    const target = extent(el)[0] + by;
    const row = el.tagName === 'TR';
    const sized = filler(row ? 'td' : 'div', by, target);
    if (row) {
      (sized as HTMLTableCellElement).colSpan = 999;
      for (const cell of cellsOver(el)) cell.rowSpan++;
      const line = Object.assign(document.createElement('tr'), { className: 'hv-gap' });
      line.append(sized);
      el.before(line);
    } else el.before(sized);
    const off = target - extent(el)[0];
    if (Math.abs(off) > 0.25) sized.style.height = `${Math.max(0, by + off) / job.zoom}px`;
  };

  const room = page.height - 2 * m;
  const heading = (el: Element) => /^H[1-6]$/.test(el.tagName);
  /** What starts a new page: a cell by its tag, a heading by 「새 쪽을 시작할 제목」. */
  const BREAK = ['.jp-PageBreakBefore', ...({ h1: ['h1'], 'h1-h2': ['h1', 'h2'] }[settings.pageBreakBefore as string] ?? [])].join();
  /** Whether `el` starts a new page, itself or by what it begins with. */
  const breaksBefore = (el: Element | null): boolean => !!el && (el.matches(BREAK) || breaksBefore(el.firstElementChild));
  /** What is never cut: the lines of text in it are not the document's. */
  const isWhole = (el: Element) => el.matches('img, svg, video, canvas, iframe, object, .hv-math') || /^inline-/.test(getComputedStyle(el).display);
  const isShown = (el: Element) => {
    const { position, display } = getComputedStyle(el);
    return !/^(absolute|fixed)$/.test(position) && display !== 'none';
  };

  type Row = { node: Node; at: number; top: number; bottom: number };
  /** The lines of text in `nodes`, down the document: where each starts, and its top and bottom. */
  const rowsOf = (nodes: Node[]): Row[] => {
    const rows: Row[] = [];
    const host = viewer.getBoundingClientRect().top;
    const range = document.createRange();
    const add = (box: DOMRect, node: Node, at: () => number) => {
      if (!box.height) return;
      const [top, bottom] = [box.top - host, box.bottom - host];
      const row = rows.at(-1);
      // beside the text before it, raised or lowered a little
      if (row && Math.min(bottom, row.bottom) - Math.max(top, row.top) > Math.min(bottom - top, row.bottom - row.top) / 2) {
        row.top = Math.min(row.top, top);
        row.bottom = Math.max(row.bottom, bottom);
      } else rows.push({ node, at: at(), top, bottom });
    };
    /** The first letter of `text` on the line whose top is at `top` of the window. */
    const letterAt = (text: Text, top: number) => {
      let [low, high] = [0, text.length - 1];
      while (low < high) {
        const middle = (low + high) >> 1;
        // a space at the end of a line may have no place
        let box: DOMRect | undefined;
        for (let i = middle; i <= high && !box?.height; i++) {
          range.setStart(text, i);
          range.setEnd(text, i + 1);
          box = range.getClientRects()[0];
        }
        if (box?.height && (box.top + box.bottom) / 2 < top) low = middle + 1;
        else high = middle;
      }
      return low;
    };
    const walk = (node: Node) => {
      if (node instanceof Text) {
        range.selectNodeContents(node);
        for (const [i, box] of [...range.getClientRects()].entries()) add(box, node, () => (i ? letterAt(node, box.top) : 0));
      } else if (node instanceof Element && isShown(node)) {
        // an empty one may show something by its style: the number of a line of code
        if (!node.firstChild || isWhole(node)) add(node.getBoundingClientRect(), node, () => 0);
        else node.childNodes.forEach(walk);
      }
    };
    nodes.forEach(walk);
    return rows;
  };

  /** Puts a gap before each line of text in `nodes` that a page's edge would cut. */
  const cutLines = (nodes: Node[]) => {
    let down = 0;
    const cuts = rowsOf(nodes).flatMap((row) => {
      const by = push(row.top + down, row.bottom + down, page.height, m);
      down += by;
      return by ? [{ ...row, by, to: row.top + down }] : [];
    });
    // the last first, as a gap in a text parts it
    for (const { node, at, by, to } of cuts.reverse()) {
      const range = document.createRange();
      let start = node;
      while (!at && !start.previousSibling && !nodes.includes(start)) start = start.parentNode!;
      if (at) range.setStart(start, at);
      else range.setStartBefore(start);
      range.insertNode(filler('div', by, to));
    }
  };

  /** Lays what is in a block longer than a page, or with a new page in it: its rows, blocks and lines of text. */
  const cut = (el: Element) => {
    if (isWhole(el)) return;
    const { display, flexDirection } = getComputedStyle(el);
    if (el instanceof HTMLTableElement) lay([...el.rows]);
    else if (el instanceof HTMLTableRowElement) {
      // what is cut in one cell does not move the text of another, nor make its column another width
      const cells = [...el.cells];
      const widths = cells.map((cell) => boxOf(cell).width / job.zoom);
      cells.forEach((cell, i) => Object.assign(cell.style, { verticalAlign: 'top', boxSizing: 'border-box', width: `${widths[i]}px` }));
      cells.forEach(cut);
    } else if (/grid/.test(display) || (/flex/.test(display) && !flexDirection.startsWith('column'))) [...el.children].forEach(cut);
    else {
      // one of the two has something at a time, so they are laid in order
      let blocks: Element[] = [];
      let words: Node[] = [];
      const layBoth = () => {
        lay(blocks);
        cutLines(words);
        [blocks, words] = [[], []];
      };
      for (const node of [...el.childNodes]) {
        const block = node instanceof Element && !/^inline/.test(getComputedStyle(node).display);
        if (!block && !(node instanceof Element) && !node.textContent!.trim()) continue;
        if (block ? words.length : blocks.length) layBoth();
        if (block) blocks.push(node);
        else words.push(node);
      }
      layBoth();
    }
  };

  const lay = (list: Element[]) => {
    list = list.filter(isShown);
    list.forEach((el, i) => {
      if (i > 0 && breaksBefore(el)) {
        const top = extent(el)[0];
        const start = Math.floor(top / page.height) * page.height + m;
        if (top > start + 0.5) gap(el, start + page.height - top);
      }
      const [top, bottom] = extent(el);
      const long = bottom - top > room;
      // one that is cut has its first line at least on the page it starts on
      const by = push(top, long ? (rowsOf([el])[0]?.bottom ?? bottom) : bottom, page.height, m);
      if (by) {
        // a heading goes with what follows it, when both fit on a page or that is cut anyway
        let first = i;
        while (first > 0 && heading(list[first - 1])) first--;
        const lead = extent(list[first])[0];
        if (first < i && (long || bottom - lead <= room)) gap(list[first], by + top - lead);
        else gap(el, by);
      }
      if (long || el.querySelector(BREAK)) cut(el);
    });
  };
  lay([...doc.children]);

  /** The gaps in `el` from the top; of those beside one another, in cells cut at the same edge, the one that moved more. */
  const gapsIn = (el: Element) => {
    const cuts = new Map<number, { made: HTMLElement; box: ReturnType<typeof boxOf> }>();
    for (const [made, edge] of gaps) {
      if (!el.contains(made)) continue;
      const box = boxOf(made);
      if (box.height > (cuts.get(edge)?.box.height ?? 0)) cuts.set(edge, { made, box });
    }
    return [...cuts.values()].sort((a, b) => a.box.top - b.box.top);
  };

  // each block's lines in it, in the block's own pixels, which 확대 scales as
  // it scales the block; those on text that a gap in the block moved go in the
  // gap, from its end, and move with that text
  for (const [el, drawn] of lines) {
    const box = boxOf(el);
    const width = box.width / job.zoom;
    // a row holds cells only: its lines go in its first one
    const self = ((el as HTMLTableRowElement).cells?.[0] ?? el) as HTMLElement;
    const cuts = gapsIn(el);
    const parts = new Map<HTMLElement, Line[]>();
    for (const line of drawn) {
      const ys = line.points.map(([, y]) => y * job.zoom);
      const middle = box.top + (Math.min(...ys) + Math.max(...ys)) / 2;
      let down = 0;
      let on = self;
      for (const cut of cuts) {
        // an underline of the last line above a gap is a little below it
        if (middle + down < cut.box.top + 6 * job.zoom) break;
        down += cut.box.height;
        on = cut.made;
      }
      const own = boxOf(on);
      const dx = (box.left - own.left) / job.zoom - on.clientLeft;
      const dy = (box.top + down - own.top - (on === self ? 0 : own.height)) / job.zoom - on.clientTop;
      parts.set(on, [...(parts.get(on) ?? []), { ...line, points: line.points.map(([x, y]) => [x * width + dx, y + dy]) }]);
    }
    for (const [on, inner] of parts) {
      const svg = document.importNode(new DOMParser().parseFromString(svgOf(inner, width, box.height / job.zoom), 'image/svg+xml').documentElement, true);
      if (on !== self) (svg as unknown as SVGElement).style.top = '100%';
      if (getComputedStyle(on).position === 'static') on.style.position = 'relative';
      // a box that clips what it does not need to (a code block that fits) lets the lines out
      for (let clip = on; el.contains(clip); clip = clip.parentElement!) {
        if (getComputedStyle(clip).overflow !== 'visible' && clip.scrollWidth <= clip.clientWidth + 1 && clip.scrollHeight <= clip.clientHeight + 1) clip.style.overflow = 'visible';
      }
      on.append(svg);
    }
    if (!cuts.length && box.height <= room) self.style.setProperty('break-inside', 'avoid', 'important');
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
    // WebView2 prints pages of the paper's size, the page scaled to fill them;
    // its pages are not to a part of a pixel as high as these, so each gap
    // starts the page it goes over to
    const rest = [...gaps].map(([made, edge]) => ({ made, box: boxOf(made), edge })).sort((a, b) => a.box.top - b.box.top);
    const started = new Set<number>();
    for (const { made, box, edge } of rest) {
      // one more, all of it on a page that a gap started
      if (box.top >= edge && started.has(edge)) continue;
      started.add(edge);
      const row = made.closest<HTMLElement>('tr.hv-gap');
      // Chromium leaves pages empty at a break beside a cell that goes on
      if (row && cellsOver(row).length) continue;
      made.style.height = `${Math.max(0, box.top + box.height - edge) / job.zoom}px`;
      (row ?? made).style.setProperty('break-before', 'page', 'important');
    }
    tell({ paper: [paper.width / 25.4, paper.height / 25.4], scale: (paper.width * PX_PER_MM) / page.width, screen: true });
  }
}

run().catch((error) => tell({ error: String(error instanceof Error ? error.message : error) }));
