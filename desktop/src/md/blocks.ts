// Where a line of the pen is on an md or notebook page (DESIGN 「md·Slidev
// 판서」): the block it was drawn on (a paragraph, heading, list item, table
// row, code block or cell) and its place in that block, so that it follows the text as the
// text flows again. The tab's viewer (entry.ts) and the page that lays the
// document out for 「PDF로 내보내기」 (export.ts) keep lines alike.
import type { Point } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import type { Space } from '../ink/ink.ts';

/** A line's place: a block of the document by its order among those of `all`, and what it holds; `missed` is the document it was last not found in. */
export type Block = { index: number; text: string; el?: Element; all?: string[]; missed?: string[] };

/**
 * Where the block at `index` of `was` is in `now`, each a document's blocks by
 * what they hold; -1 where that cannot be told. The blocks before and after a
 * change stay in their order, by which one of many alike is known.
 */
export function follow(was: string[], index: number, now: string[]): number {
  const least = Math.min(was.length, now.length);
  let head = 0;
  while (head < least && was[head] === now[head]) head++;
  if (index < head) return index;
  let tail = 0;
  while (tail < least - head && was.at(-1 - tail) === now.at(-1 - tail)) tail++;
  if (index >= was.length - tail) return index + now.length - was.length;
  const alike = (all: string[]) => all.flatMap((text, i) => (text === was[index] && i >= head && i < all.length - tail ? [i] : []));
  const [before, after] = [alike(was), alike(now)];
  if (before.length === after.length) return after[before.indexOf(index)];
  const beside = after.filter((i) => now[i - 1] === was[index - 1] && now[i + 1] === was[index + 1]);
  return beside.length === 1 ? beside[0] : -1;
}

/** The class the renderer gives the written part of a cell. */
export const BODY = 'markdown-body';

/**
 * The blocks of the document `doc`, shown in the scrolling `viewer`, and the
 * `space` lines are kept in: down a block in the document's own pixels times
 * `zoom()`, so that a line grows with 확대.
 */
export function mdSpace(viewer: HTMLElement, doc: HTMLElement, zoom: () => number) {
  /** The elements of `selector`, and those of them with others inside. */
  const nested = (selector: string) => {
    const all = [...doc.querySelectorAll(selector)];
    const outer = new Set<Element>();
    for (const el of all) for (let up = el.parentElement; up && up !== doc && !outer.has(up); up = up.parentElement) outer.add(up);
    return { all, outer };
  };
  // the renderer puts all of an md in one cell: its blocks are the children of that cell's body
  const BLOCKS = `.${BODY} > *, .jp-Cell, :scope > *`;
  const blocks = () => {
    const { all, outer } = nested(BLOCKS);
    return all.filter((el) => !outer.has(el));
  };

  /**
   * What a line is kept with: the smallest parts a text flows in, as those
   * before it may take more lines. One with others inside counts by what it
   * has beside them (`own`), as a list item's text over the list in it.
   */
  const SPOTS = `${BLOCKS}, li, tr, p, pre:not(.jp-LineNumbers), h1, h2, h3, h4, h5, h6, dt, dd, summary, .jp-OutputArea`;
  type Spot = { el: Element; own: ChildNode[] | null };
  let seen: { root: Element | null; spots: Spot[]; texts: string[] } | undefined;
  /** The spots of the document as it is drawn now; the viewer draws all of it anew. */
  function look() {
    const root = doc.firstElementChild;
    if (seen?.root === root) return seen;
    const { all, outer } = nested(SPOTS);
    const within = new Set<Node>([...all, ...outer]);
    const spots = all.flatMap((el): Spot[] => {
      if (!outer.has(el)) return [{ el, own: null }];
      const own = [...el.childNodes].filter((node) => !within.has(node) && (node.nodeType === Node.ELEMENT_NODE || (node.nodeType === Node.TEXT_NODE && node.textContent!.trim())));
      return own.length ? [{ el, own }] : [];
    });
    return (seen = { root, spots, texts: spots.map(({ el }) => textOf(el)) });
  }
  /** What a block holds, to know it by: its first words, or its pictures where it has none. */
  const textOf = (el: Element) =>
    (el.textContent ?? '').trim().slice(0, 60) ||
    [...el.querySelectorAll('img')].map((img) => img.dataset.src ?? img.getAttribute('src') ?? '').map((src) => `${src.length}:${src.slice(-60)}`).join(' ');

  /** The element of the block now: the one it had, or the one in its place as the document was drawn anew. */
  function find(block: Block): Element | null {
    if (block.el?.isConnected) return block.el;
    const { spots, texts } = look();
    if (block.missed === texts) return null;
    // handed over with its order alone (export.ts), it is of this same document
    const index = block.all ? follow(block.all, block.index, texts) : texts[block.index] === block.text ? block.index : texts.indexOf(block.text);
    if (index < 0) {
      block.missed = texts;
      return null;
    }
    Object.assign(block, { index, all: texts, el: spots[index].el });
    return spots[index].el;
  }

  /** Whether the block's text shows: that of a closed <details> has its box all the same. */
  const shows = (el: Element) => el.checkVisibility?.() !== false && !el.matches('details:not([open])');

  /** An element's box on the layer, which scrolls with the document. */
  function boxOf(el: Element | Range) {
    const box = el.getBoundingClientRect();
    const host = viewer.getBoundingClientRect();
    return { left: box.left - host.left + viewer.scrollLeft, top: box.top - host.top + viewer.scrollTop, width: box.width, height: box.height };
  }

  function around(nodes: ChildNode[]): Range {
    const range = document.createRange();
    range.setStartBefore(nodes[0]);
    range.setEndAfter(nodes.at(-1)!);
    return range;
  }

  const space: Space = {
    anchor([, y]: Point) {
      const { spots, texts } = look();
      let best = -1;
      let bestScore = Infinity;
      spots.forEach(({ el, own }, i) => {
        const box = boxOf(own ? around(own) : el);
        if (!box.width || !box.height) return;
        // the smallest block the point is in, else the nearest one
        const away = y < box.top ? box.top - y : y > box.top + box.height ? y - box.top - box.height : 0;
        const score = away ? 1e6 + away : box.height;
        if (score < bestScore && shows(el)) {
          best = i;
          bestScore = score;
        }
      });
      return best < 0 ? null : ({ index: best, text: texts[best], el: spots[best].el, all: texts } satisfies Block);
    },
    place(at) {
      const el = find(at as Block);
      if (!el || !shows(el)) return null;
      const box = boxOf(el);
      return box.width ? { x: box.left, y: box.top, sx: box.width, sy: zoom(), w: zoom() } : null;
    },
  };

  return { space, blocks, find, boxOf };
}
