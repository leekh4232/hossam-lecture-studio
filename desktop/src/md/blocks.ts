// Where a line of the pen is on an md or notebook page (DESIGN 「md·Slidev
// 판서」): the block it was drawn on (a paragraph, heading, table, code block
// or cell) and its place in that block, so that it follows the text as the
// text flows again. The tab's viewer (entry.ts) and the page that lays the
// document out for 「PDF로 내보내기」 (export.ts) keep lines alike.
import type { Point } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import type { Space } from '../ink/ink.ts';

/** A line's place: a block of the document by its order, source line and first words. */
export type Block = { index: number; line: string | null; text: string; el?: Element };

/**
 * The blocks of the document `doc`, shown in the scrolling `viewer`, and the
 * `space` lines are kept in: down a block in the document's own pixels times
 * `zoom()`, so that a line grows with 확대.
 */
export function mdSpace(viewer: HTMLElement, doc: HTMLElement, zoom: () => number) {
  const blocks = () => [...doc.querySelectorAll('[data-line], [data-cell], .jp-Cell, :scope > *')];
  const textOf = (el: Element) => (el.textContent ?? '').trim().slice(0, 60);

  /** The element of the block now: the one it had, or one of the same source line and words, or of the same words. */
  function find(block: Block): Element | null {
    if (block.el?.isConnected) return block.el;
    const all = blocks();
    const match =
      (all[block.index] && textOf(all[block.index]) === block.text && all[block.index]) ||
      all.find((el) => el.getAttribute('data-line') === block.line && textOf(el) === block.text) ||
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
      const all = blocks();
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
      return { index: all.indexOf(best), line: best.getAttribute('data-line'), text: textOf(best), el: best } satisfies Block;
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
