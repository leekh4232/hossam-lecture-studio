// The arithmetic of 「PDF로 내보내기」 (DESIGN 「판서 포함 PDF 내보내기」), apart
// from any page so that it can be checked alone: where a page of paper falls
// on a document laid out as on screen, how far a block moves down so that it
// does not cross onto the next page, and a page's lines as SVG.

/** A point, as the pen keeps it. */
export type Point = [number, number];

/** A line drawn: its look and its points, where `width` is in the units of its points. */
export type Line = { tool: 'pen' | 'marker'; color: string; width: number; opacity: number; points: Point[] };

/** Paper in millimetres: its width, its height, and the margin on all four sides. */
export type Paper = { width: number; height: number; margin: number };

/**
 * Where pages of `paper` fall on a document column `column` CSS pixels wide,
 * scaled down (or up) as a whole so that the column fills the paper between
 * its margins: the width and height of a page, and its margin, in the
 * document's own pixels.
 */
export function sheet(column: number, paper: Paper): { width: number; height: number; margin: number } {
  const perMm = column / (paper.width - 2 * paper.margin);
  return { width: paper.width * perMm, height: paper.height * perMm, margin: paper.margin * perMm };
}

/**
 * How far down a block from `top` to `bottom` (document pixels, pages of
 * `height` from 0, text between `margin` from each edge) moves to stay on one
 * page: none when it does, to the top of the next page's text when it would
 * cross the bottom margin, and none when it is taller than a page's text,
 * which has to be cut. A block starting in a margin goes to where the text
 * of that page or the next begins.
 */
export function push(top: number, bottom: number, height: number, margin: number): number {
  const page = Math.floor(top / height);
  const start = page * height + margin;
  const end = start + height - 2 * margin;
  if (top < start) return start - top + push(start, bottom + start - top, height, margin);
  const fits = bottom <= end + 0.5 || bottom - top > end - start;
  return fits && top < end ? 0 : end + 2 * margin - top;
}

/** How many pages of `height` hold a document whose last thing ends at `bottom`: one at least. */
export function pages(bottom: number, height: number): number {
  return Math.max(1, Math.ceil(bottom / height - 1e-6));
}

/** The path data of a line's points. */
export function pathData(points: Point[]): string {
  if (points.length === 1) points = [points[0], [points[0][0] + 0.01, points[0][1]]];
  const [[x, y], ...rest] = points;
  return `M${round(x)} ${round(y)}${lineTo(rest)}`;
}

/** The path data that carries a line on through `points`, an L for each. */
export function lineTo(points: Point[]): string {
  return points.map(([x, y]) => `L${round(x)} ${round(y)}`).join('');
}

const round = (n: number) => String(Math.round(n * 100) / 100);
const attr = (value: string) => value.replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;');

/**
 * Lines as an SVG over a box `width` × `height` of their units, which a page
 * puts over what they were drawn on; it draws past its box. The marker blends
 * as on screen (ink/ink.ts).
 */
export function svgOf(lines: Line[], width: number, height: number): string {
  const paths = lines
    .map((line) => {
      const marker = line.tool === 'marker' ? ' style="mix-blend-mode:multiply"' : '';
      return `<path d="${pathData(line.points)}" stroke="${attr(line.color)}" stroke-width="${round(line.width)}" stroke-opacity="${line.opacity}"${marker}/>`;
    })
    .join('');
  return (
    `<svg xmlns="http://www.w3.org/2000/svg" class="hv-ink-print" viewBox="0 0 ${round(width)} ${round(height)}" ` +
    `style="position:absolute;left:0;top:0;width:${round(width)}px;height:${round(height)}px;max-width:none;overflow:visible;pointer-events:none;z-index:5" ` +
    `fill="none" stroke-linecap="round" stroke-linejoin="round">${paths}</svg>`
  );
}

/**
 * A line moved by (`dx`, `dy`) and scaled by `scale`, its width with it: a
 * line of a page's pixels put in the pixels of a slide or a block.
 */
export function moved(line: Line, dx: number, dy: number, scale: number): Line {
  return { ...line, width: line.width * scale, points: line.points.map(([x, y]): Point => [(x + dx) * scale, (y + dy) * scale]) };
}

/** Where a slide was shown in its page: its box there (left, top, width, height) and its own size. */
export type SlideBox = { box: [number, number, number, number]; size: [number, number] };

/**
 * The lines of each slide of a deck, kept as the deck leaves a slide (DESIGN
 * 「Slidev 판서 모으기」): the screen loses them, 「PDF로 내보내기」 puts each
 * slide's on its page. Lines go in the slide's own pixels, by where the slide
 * was shown as they were kept. A slide drawn on again keeps both.
 */
export class SlideLines {
  private readonly kept = new Map<number, Line[]>();

  /** Keeps the `lines` of slide `slide` (page pixels), shown at `at`. */
  keep(slide: number | null | undefined, lines: Line[], at: SlideBox | null): void {
    if (slide == null || !at || !lines.length || !at.box[2]) return;
    const [left, top, width] = at.box;
    const scale = at.size[0] / width;
    this.kept.set(slide, [...(this.kept.get(slide) ?? []), ...lines.map((line) => moved(line, -left, -top, scale))]);
  }

  /** Every slide's lines kept, with those of slide `slide` now on screen (not kept: the screen still has them). */
  all(slide: number | null | undefined, lines: Line[], at: SlideBox | null): Map<number, Line[]> {
    const copy = new SlideLines();
    for (const [n, kept] of this.kept) copy.kept.set(n, kept);
    copy.keep(slide, lines, at);
    return copy.kept;
  }
}
