// The lines a viewer shows, followed while a class is kept (score.ts): which
// were written and when, and which went. A viewer says what lines a page has
// after each change, whatever it was, the pen, the eraser, undo or a line
// moved; what differs from before is told.
import type { Point } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import type { Stroke } from '../lesson/stroke.ts';

/** A line as the viewer has it, in its own units. Which pen wrote it is not always known. */
export type Line = { points: Point[]; color: string; width: number; pen?: Stroke['pen'] };
/** A line just written: as the page has it, and its points as the pen went with the time of each, in the viewer's clock. */
export type Drawn = Line & { pen: Stroke['pen']; raw: Point[]; at: number[] };
/** A line told of, each point with its time. */
export type Timed = Line & { id: number; page: number; pen: Stroke['pen']; at: number[] };
/** Takes what is told; false for a line it does not keep, as one written while paused. */
export type Tell = { line(line: Timed): boolean; gone(ids: number[], at: number): void };

/** A line on a page; `id` null for one not told of: there before the class, or not kept. */
type Known = Line & { id: number | null };

/** How far a point may be off and be the same, which a file's numbers round. */
const SAME = 0.05;
/** How near a line one that is left of it lies. */
const NEAR = 1;

const apart = ([ax, ay]: Point, [bx, by]: Point) => Math.hypot(ax - bx, ay - by);
const alike = (a: Line, b: Line) => a.color === b.color && Math.abs(a.width - b.width) < SAME;
const same = (a: Line, b: Line) => alike(a, b) && a.points.length === b.points.length && a.points.every((point, i) => apart(point, b.points[i]) < SAME);

/** Whether `point` lies on `line`. */
function lies(point: Point, { points }: Line): boolean {
  return points.some(([bx, by], i) => {
    const [ax, ay] = points[Math.max(0, i - 1)];
    const [dx, dy] = [bx - ax, by - ay];
    const along = dx || dy ? Math.max(0, Math.min(1, ((point[0] - ax) * dx + (point[1] - ay) * dy) / (dx * dx + dy * dy))) : 0;
    return apart(point, [ax + along * dx, ay + along * dy]) < NEAR;
  });
}

/** How far along itself each point of `points` is, from 0 to 1. */
function alongOf(points: Point[]): number[] {
  let length = 0;
  const lengths = points.map((point, i) => (length += i ? apart(points[i - 1], point) : 0));
  return lengths.map((each) => (length ? each / length : 0));
}

/** When the pen was at each point of a line made smooth: at the same part of its way as in `raw`. */
export function timesOf(points: Point[], raw: Point[], at: number[]): number[] {
  const way = alongOf(raw);
  let i = 0;
  return alongOf(points).map((along, n) => {
    if (n === points.length - 1) return at.at(-1)!;
    while (i < way.length - 1 && way[i + 1] <= along) i++;
    if (i === way.length - 1) return at[i];
    return at[i] + ((at[i + 1] - at[i]) * (along - way[i])) / (way[i + 1] - way[i]);
  });
}

export class Lines {
  private readonly tell: Tell;
  private readonly pages = new Map<number, Known[]>();
  /** Every line a page had. */
  private readonly known = new Map<number, Known[]>();
  private drawn: Drawn[] = [];
  private last = 0;

  constructor(tell: Tell) {
    this.tell = tell;
  }

  /** What page `page` has before the class. */
  begin(page: number, lines: Line[]): void {
    this.pages.set(page, lines.map((line) => ({ ...line, id: null })));
    this.known.set(page, [...this.pages.get(page)!]);
  }

  /** Whether anything was ever on page `page`. */
  has(page: number): boolean {
    return this.pages.has(page);
  }

  /** A line was written, which the page has at one of its next changes. */
  wrote(line: Drawn): void {
    this.drawn.push(line);
  }

  /** Tells of a line no page keeps, and gives its number; null when it is not kept. */
  alone(page: number, { raw, ...line }: Drawn): number | null {
    const id = ++this.last;
    return this.tell.line({ ...line, points: raw, id, page }) ? id : null;
  }

  /** Page `page` has `lines` since `at`. */
  now(page: number, lines: Line[], at: number): void {
    const before = [...(this.pages.get(page) ?? [])];
    const known = this.known.get(page) ?? [];
    this.known.set(page, known);
    const kept = lines.map((line) => {
      const i = before.findIndex((each) => same(each, line));
      return i < 0 ? null : before.splice(i, 1)[0];
    });
    // what is left went
    const ids = before.flatMap(({ id }) => id ?? []);
    if (ids.length) this.tell.gone(ids, at);
    const shown = lines.map((line, i) => kept[i] ?? this.add(page, line, at, before, known));
    this.pages.set(page, shown);
  }

  private add(page: number, line: Line, at: number, went: Known[], known: Known[]): Known {
    const i = this.drawn.findIndex((each) => same(each, line));
    const drawn = i < 0 ? null : this.drawn.splice(i, 1)[0];
    const pen = drawn?.pen ?? line.pen ?? known.find((each) => alike(each, line))?.pen ?? 'pen';
    const id = !drawn && this.untold(line, went, known) ? null : ++this.last;
    const times = drawn ? timesOf(line.points, drawn.raw, drawn.at) : line.points.map(() => at);
    const told = id !== null && this.tell.line({ ...line, pen, id, page, at: times });
    const added = { ...line, pen, id: told ? id : null };
    known.push(added);
    return added;
  }

  /** Whether `line`, not written just now, is one not told of come back, or what is left of one. */
  private untold(line: Line, went: Known[], known: Known[]): boolean {
    const was = known.find((each) => same(each, line));
    if (was) return was.id === null;
    const from = went.find((each) => lies(line.points[0], each)) ?? went.find((each) => alike(each, line));
    return from?.id === null;
  }
}
