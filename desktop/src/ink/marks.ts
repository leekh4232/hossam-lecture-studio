// The shapes the AI draws (docs/FEATURES.md 「AI 판서」) as a hand would: lines
// that sway a little, the same way every time for the same `seed`, so that a
// script sent again draws the same. Arithmetic only, apart from any page.
import { bounds } from '../../upstream/pdf-viewer/src/shared/ink.ts';
import type { Point, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';

export const SHAPES = ['highlight', 'underline', 'circle', 'box', 'arrow'] as const;
export type Shape = (typeof SHAPES)[number];
/** One line of the pen and how thick it is. */
export type PenLine = { points: Point[]; width: number };

/** The steps a curve is drawn in. */
const STEPS = 72;
/** How far a line of the pen sways from straight, in pixels at 100%. */
const SWAY = 1.2;

const clamp = (v: number, least: number, most: number) => Math.min(most, Math.max(least, v));
const middle = ([x0, y0, x1, y1]: Rect): Point => [(x0 + x1) / 2, (y0 + y1) / 2];
const grown = ([x0, y0, x1, y1]: Rect, by: number): Rect => [x0 - by, y0 - by, x1 + by, y1 + by];
const steps = (n = STEPS) => Array.from({ length: n + 1 }, (_, i) => i / n);

/** The rectangle around `rects`. */
export const around = (rects: Rect[]): Rect => bounds(rects.flatMap(([x0, y0, x1, y1]): Point[] => [[x0, y0], [x1, y1]]));

/** A number from 0 to 1 that `text` always gives (FNV-1a). */
export function seedOf(text: string): number {
  let hash = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) hash = Math.imul(hash ^ text.charCodeAt(i), 0x01000193) >>> 0;
  return hash / 2 ** 32;
}

/** A line from `a` to `b` that sways by up to `sway`. */
function straight([ax, ay]: Point, [bx, by]: Point, sway: number, seed: number): Point[] {
  const length = Math.hypot(bx - ax, by - ay) || 1;
  const [nx, ny] = [-(by - ay) / length, (bx - ax) / length];
  return steps(24).map((t) => {
    const off = sway * Math.sin(Math.PI * t) * Math.sin(2 * Math.PI * (t + seed));
    return [ax + (bx - ax) * t + nx * off, ay + (by - ay) * t + ny * off];
  });
}

/** Where the line from the middle of `box` to `to` leaves the box. */
function edge(box: Rect, [x, y]: Point): Point {
  const [cx, cy] = middle(box);
  const [dx, dy] = [x - cx, y - cy];
  const out = Math.min(dx ? (box[2] - box[0]) / 2 / Math.abs(dx) : Infinity, dy ? (box[3] - box[1]) / 2 / Math.abs(dy) : Infinity, 1);
  return [cx + dx * out, cy + dy * out];
}

/** Once around `box` and a little more, from its upper left, nearer its corners than an ellipse goes. */
function loop(box: Rect, seed: number): Point[] {
  const [cx, cy] = middle(box);
  const [rx, ry] = [(box[2] - box[0]) / 2, (box[3] - box[1]) / 2];
  const bent = (v: number) => Math.sign(v) * Math.abs(v) ** 0.72;
  return steps().map((t) => {
    const angle = -2.3 + 2 * Math.PI * 1.07 * t;
    const reach = 1 + 0.02 * Math.sin(2 * angle + 2 * Math.PI * seed) + 0.03 * t;
    return [cx + rx * reach * bent(Math.cos(angle)), cy + ry * reach * bent(Math.sin(angle))];
  });
}

function arrow(target: Rect, from: Rect | null, unit: number, seed: number): Point[][] {
  const to = grown(target, 4 * unit);
  // with nothing to start from, from below on the left, or on the right where the left has no room
  const side = to[0] > 110 * unit ? to[0] - 90 * unit : to[2] + 90 * unit;
  const start: Point = from ? edge(grown(from, 4 * unit), middle(to)) : [side, to[3] + 50 * unit];
  const tip = edge(to, start);
  const [dx, dy] = [tip[0] - start[0], tip[1] - start[1]];
  const length = Math.hypot(dx, dy) || 1;
  const bend = 0.12 * (seed < 0.5 ? -1 : 1);
  const turn: Point = [(start[0] + tip[0]) / 2 - dy * bend, (start[1] + tip[1]) / 2 + dx * bend];
  const shaft = steps().map((t): Point => {
    const [a, b, c] = [(1 - t) ** 2, 2 * t * (1 - t), t ** 2];
    return [a * start[0] + b * turn[0] + c * tip[0], a * start[1] + b * turn[1] + c * tip[1]];
  });
  const back = Math.atan2(turn[1] - tip[1], turn[0] - tip[0]);
  const head = clamp(length * 0.25, 8 * unit, 18 * unit);
  const barb = (angle: number): Point => [tip[0] + head * Math.cos(back + angle), tip[1] + head * Math.sin(back + angle)];
  return [shaft, [barb(0.5), tip, barb(-0.5)]];
}

/**
 * The lines of `shape` over what is at `rects` (a box for each line of a
 * text), an arrow's from what is at `from`, where a pixel at 100% is `unit`.
 */
export function linesOf(shape: Shape, rects: Rect[], from: Rect | null, unit: number, seed: number): PenLine[] {
  const box = around(rects);
  const low = Math.min(...rects.map((r) => r[3] - r[1]));
  const width = clamp(low * 0.1, 2 * unit, 4 * unit);
  const sway = SWAY * unit;
  switch (shape) {
    case 'highlight':
      return rects.map(([x0, y0, x1, y1]) => ({ points: [[x0, (y0 + y1) / 2], [x1, (y0 + y1) / 2]], width: y1 - y0 }));
    case 'underline':
      return rects.map(([x0, , x1, y1], i) => ({ points: straight([x0, y1 + unit], [x1, y1 + unit], sway, seed + i * 0.37), width }));
    case 'circle':
      return [{ points: loop(grown(box, clamp(low * 0.35, 5 * unit, 14 * unit)), seed), width }];
    case 'box': {
      const [x0, y0, x1, y1] = grown(box, clamp(low * 0.2, 4 * unit, 10 * unit));
      const corners: Point[] = [[x0, y0], [x1, y0], [x1, y1], [x0, y1], [x0, y0 - width / 2]];
      return [{ points: corners.slice(1).flatMap((to, i) => straight(corners[i], to, sway, seed + i * 0.37)), width }];
    }
    case 'arrow':
      return arrow(box, from, unit, seed).map((points) => ({ points, width }));
  }
}

const lengthOf = (points: Point[]) => points.slice(1).reduce((sum, [x, y], i) => sum + Math.hypot(x - points[i][0], y - points[i][1]), 0);

/** The first `part` (0 to 1) of `lines` by length, as they are while the pen draws them. */
export function upTo(lines: PenLine[], part: number): PenLine[] {
  if (part >= 1) return lines;
  let left = part * lines.reduce((sum, { points }) => sum + lengthOf(points), 0);
  const drawn: PenLine[] = [];
  for (const { points, width } of lines) {
    if (left <= 0) break;
    const kept = [points[0]];
    for (let i = 1; i < points.length && left > 0; i++) {
      const [[ax, ay], [bx, by]] = [points[i - 1], points[i]];
      const step = Math.hypot(bx - ax, by - ay);
      const t = step > left ? left / step : 1;
      kept.push([ax + (bx - ax) * t, ay + (by - ay) * t]);
      left -= step;
    }
    drawn.push({ points: kept, width });
  }
  return drawn;
}
