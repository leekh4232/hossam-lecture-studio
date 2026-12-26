// Where a line of the pen is on an md or notebook page (DESIGN 「md·Slidev
// 판서」): the block it was drawn on (a paragraph, heading, list item, table
// row, code block or cell) and its place in that block, so that it follows the text as the
// text flows again. The tab's viewer (entry.ts) and the page that lays the
// document out for 「PDF로 내보내기」 (export.ts) keep lines alike.
import type { Point } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import type { Space } from '../ink/ink.ts';

/** A line's place: a block of the document by its order and first words. */
export type Block = { index: number; text: string; el?: Element };

/** The class the renderer gives the written part of a cell. */
export const BODY = 'markdown-body';

/**
 * The blocks of the document `doc`, shown in the scrolling `viewer`, and the
 * `space` lines are kept in: down a block in the document's own pixels times
 * `zoom()`, so that a line grows with 확대.
 */
export function mdSpace(viewer: HTMLElement, doc: HTMLElement, zoom: () => number) {
  /** The elements of `selector` with none of them inside. */
  const innermost = (selector: string) => {
    const all = [...doc.querySelectorAll(selector)];
    const outer = new Set<Element | null>();
    for (const el of all) for (let up = el.parentElement; up && up !== doc && !outer.has(up); up = up.parentElement) outer.add(up);
    return all.filter((el) => !outer.has(el));
  };
  // the renderer puts all of an md in one cell: its blocks are the children of that cell's body
  const BLOCKS = `.${BODY} > *, .jp-Cell, :scope > *`;
  const blocks = () => innermost(BLOCKS);
  /** What a line is kept with: in a list or a table its item or row, as those before it may take more lines. */
  const spots = () => innermost(`${BLOCKS}, li, tr`);
  const textOf = (el: Element) => (el.textContent ?? '').trim().slice(0, 60);

  /** The element of the block now: the one it had, or the one of the same words. */
  function find(block: Block): Element | null {
    if (block.el?.isConnected) return block.el;
    const all = spots();
    const match =
      (all[block.index] && textOf(all[block.index]) === block.text && all[block.index]) ||
      all.find((el) => textOf(el) === block.text);
    block.el = match || undefined;
    return match || null;
  }

  /** An element's box on the layer, which scrolls with the document. */
  function boxOf(el: Element) {
    const box = el.getBoundingClientRect();
    const host = viewer.getBoundingClientRect();
    return { left: box.left - host.left + viewer.scrollLeft, top: box.top - host.top + viewer.scrollTop, width: box.width, height: box.height };
  }

  const space: Space = {
    anchor([, y]: Point) {
      const all = spots();
      let best: Element | null = null;
      let bestScore = Infinity;
      for (const el of all) {
        const box = boxOf(el);
        if (!box.width) continue;
        // the smallest block the point is in, else the nearest one
        const away = y < box.top ? box.top - y : y > box.top + box.height ? y - box.top - box.height : 0;
        const score = away ? 1e6 + away : box.height;
        if (score < bestScore) {
          best = el;
          bestScore = score;
        }
      }
      if (!best) return null;
      return { index: all.indexOf(best), text: textOf(best), el: best } satisfies Block;
    },
    place(at) {
      const el = find(at as Block);
      if (!el) return null;
      const box = boxOf(el);
      return box.width ? { x: box.left, y: box.top, sx: box.width, sy: zoom(), w: zoom() } : null;
    },
  };

  return { space, blocks, find, boxOf };
}
