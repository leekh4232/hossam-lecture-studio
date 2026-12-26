// The formulas of the md viewer (docs/MATH.md): the viewer's own renderer is
// given the text with its formulas covered, and they are drawn in the page it
// makes. What finds, draws and fits them is docs/math/math.js, one file for
// both editions.
import katex from 'katex';
import { copyMath, fitMath, HIDDEN, MathText, mathFonts, textOf } from '../../../docs/math/math.js';
import * as render from '../../upstream/md-viewer/extension/vendor/render.js';

export { textOf };

/** The text `el` shows, its formulas as written. */
export const shownOf = (el: HTMLElement): string => (el.querySelector('.hv-math') ? textOf(el) : el.innerText);

/** The text selected, its formulas as written, as when it is copied. */
export function selectedText(): string {
  let text = String(getSelection());
  copyMath({ clipboardData: { setData: (type: string, data: string) => type === 'text/plain' && (text = data) }, preventDefault() {} } as unknown as ClipboardEvent);
  return text;
}

type Cell = { cell_type: string; source: string | string[] };

/** The formulas of the document drawn last. */
let math = new MathText();
/** Whether all of a formula has to show, as on paper. */
let whole = false;
/** The document watched for a new width. */
let watched: HTMLElement | null = null;

export function renderMarkdown(source: string, options?: object): string {
  math = new MathText();
  return render.renderMarkdown(math.hide(source), options);
}

/** What `draw` gives, the formulas of the document on screen left as they are. */
export function aside<T>(draw: () => T): T {
  const kept = math;
  try {
    return draw();
  } finally {
    math = kept;
  }
}

export function renderNotebook(notebook: { cells: Cell[] }, options?: object): string {
  math = new MathText();
  const covered = (cell: Cell) => (cell.cell_type === 'markdown' ? { ...cell, source: math.hide([cell.source].flat().join('')) } : cell);
  return render.renderNotebook({ ...notebook, cells: notebook.cells.map(covered) }, options);
}

/**
 * Cuts the texts of `doc` at their formulas, each piece after a comment of
 * its own that says where in the source its lines start (`t:`, parseMapped of
 * the renderer), by which the viewer marks a text: a formula drawn would leave
 * what is after it without one.
 */
function cutAtFormulas(doc: HTMLElement): void {
  const walker = document.createTreeWalker(doc, NodeFilter.SHOW_TEXT);
  const texts: Text[] = [];
  while (walker.nextNode()) texts.push(walker.currentNode as Text);
  for (const text of texts) {
    const note = text.previousSibling;
    // by the formula's own place in the source: counted on from the line's
    // start, an "&amp;" before it would be one letter there
    const cuts = [...text.data.matchAll(HIDDEN)].flatMap(({ 0: covered, 1: high, 2: low, index }) => {
      const { start, end } = math.of(high, low);
      return [{ cut: index, at: start }, { cut: index + covered.length, at: end }];
    });
    if (!cuts.length || note?.nodeType !== Node.COMMENT_NODE || !(note as Comment).data.startsWith('t:')) continue;
    const starts = (note as Comment).data.slice(2).split(',').map(Number);
    const { data } = text;
    // from the last, so that those before stay where they are
    for (const { cut, at } of cuts.reverse()) {
      if (!cut || cut === data.length) continue;
      const before = data.slice(0, cut).split('\n');
      const line = before.length - 1;
      text.splitText(cut).before(new Comment(`t:${[at, ...starts.slice(line + 1)].join(',')}`));
    }
  }
}

/** Draws the formulas of the text rendered last, now in `doc`. */
export function drawMath(doc: HTMLElement): void {
  if (!math.formulas.length) return;
  cutAtFormulas(doc);
  math.draw(doc, katex);
  if (watched) return;
  watched = doc;
  doc.addEventListener('copy', copyMath);
  // the width of the text, the size of its letters, and what a <details> opens
  new ResizeObserver(() => fitMath(doc, whole)).observe(doc);
}

/** The formulas of `doc` made to fit, once their fonts are read. */
export async function fittedMath(doc: HTMLElement): Promise<void> {
  if (!math.formulas.length) return;
  await mathFonts();
  fitMath(doc, whole);
}

/** Makes all of each formula of `doc` show, however small, from now on. */
export function wholeMath(doc: HTMLElement): Promise<void> {
  whole = true;
  return fittedMath(doc);
}
