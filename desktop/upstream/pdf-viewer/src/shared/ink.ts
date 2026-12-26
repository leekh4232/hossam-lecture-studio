// Pen lines as points: smoothing a line drawn by hand, and taking away what
// an eraser passes over. mupdf joins a line's points with straight pieces
// (pdf-appearance.c), so a smooth line is one with many points where it bends
// and few where it runs straight. Places are in points.
import type { Point, Rect } from './protocol.ts';

/**
 * A line drawn by hand, made smooth: points closer than `gap` to the one kept
 * before are dropped as jitter, the corners between the rest are cut round
 * twice (Chaikin), and points that move the line less than `gap` / 8 are
 * dropped again. The ends stay where they were.
 */
export function smooth(points: Point[], gap: number): Point[] {
  let line = thin(points, gap);
  for (let i = 0; i < 2; i++) line = cutCorners(line);
  return simplify(line, gap / 8).map(([x, y]) => [round(x), round(y)]);
}

/**
 * The lines of a drawing after an eraser went along `path`, touching what
 * lies within `reach` of it, or `half` the line's width at a point more: with `part` it takes away only those parts,
 * splitting a line where it crossed it; otherwise every line it touched goes
 * whole. Null when it touched none.
 */
export function erase(strokes: Point[][], path: Point[], reach: number, part: boolean, half: (p: Point) => number = () => 0): Point[][] | null {
  const box = grow(bounds(path), reach);
  const touches = (p: Point) => distanceTo(p, path) <= reach + half(p);
  let touched = false;
  const left: Point[][] = [];
  for (const stroke of strokes) {
    // the points of a line lie no farther apart than reach / 2, so it cannot pass the eraser between two of them
    const near = stroke.length && overlaps(grow(bounds(stroke), Math.max(...stroke.map(half))), box);
    const dense = near ? densify(stroke, reach / 2) : [];
    if (!dense.some(touches)) {
      left.push(stroke);
      continue;
    }
    touched = true;
    if (!part) continue;
    let run: Point[] = [];
    for (const p of [...dense, null]) {
      if (p && !touches(p)) {
        run.push(p);
        continue;
      }
      // a piece of one point is a speck, which goes too; the points densify added on straight pieces go again
      if (run.length > 1) left.push(simplify(run, 0.01));
      run = [];
    }
  }
  return touched ? left : null;
}

/** Whether an eraser drawn along `path` comes within `reach` of the convex box with `corners`, in order around it. */
export function rubs(corners: Point[], path: Point[], reach: number): boolean {
  if (!overlaps(bounds(path), grow(bounds(corners), reach))) return false;
  const outline = [...corners, corners[0]];
  return densify(path, reach / 2).some((p) => within(p, corners) || distanceTo(p, outline) <= reach);
}

/** Whether `p` lies in the convex box with `corners`, in order around it. */
export function within([x, y]: Point, corners: Point[]): boolean {
  const sides = corners.map(([ax, ay], i) => {
    const [bx, by] = corners[(i + 1) % corners.length];
    return (bx - ax) * (y - ay) - (by - ay) * (x - ax);
  });
  return sides.every((side) => side >= 0) || sides.every((side) => side <= 0);
}

/** `points` without the ones closer than `gap` to the point kept before them; the last stays. */
function thin(points: Point[], gap: number): Point[] {
  if (points.length < 3) return points;
  const kept = [points[0]];
  for (const p of points.slice(1, -1)) if (distance(p, kept.at(-1)!) >= gap) kept.push(p);
  kept.push(points.at(-1)!);
  return kept;
}

/** Chaikin's corner cutting: each piece gives the points a quarter and three quarters along it. */
function cutCorners(line: Point[]): Point[] {
  if (line.length < 3) return line;
  const cut: Point[] = [line[0]];
  for (let i = 0; i < line.length - 1; i++) {
    const [[ax, ay], [bx, by]] = [line[i], line[i + 1]];
    cut.push([0.75 * ax + 0.25 * bx, 0.75 * ay + 0.25 * by], [0.25 * ax + 0.75 * bx, 0.25 * ay + 0.75 * by]);
  }
  cut.push(line.at(-1)!);
  return cut;
}

/** Ramer–Douglas–Peucker: the fewest points that keep the line within `tolerance` of where it was, and how the pen was held (worker/pens.ts) with it. */
function simplify(line: Point[], tolerance: number): Point[] {
  if (line.length < 3) return line;
  const keep = new Uint8Array(line.length);
  keep[0] = keep[line.length - 1] = 1;
  const spans: [number, number][] = [[0, line.length - 1]];
  while (spans.length) {
    const [first, last] = spans.pop()!;
    let far = 0;
    let at = -1;
    for (let i = first + 1; i < last; i++) {
      const d = offBy(line[i], line[first], line[last]);
      if (d > far) [far, at] = [d, i];
    }
    if (far > tolerance) {
      keep[at] = 1;
      spans.push([first, at], [at, last]);
    }
  }
  return line.filter((_, i) => keep[i]);
}

/** `line` with points added so that no two follow each other farther apart than `step`. */
function densify(line: Point[], step: number): Point[] {
  const dense: Point[] = line.slice(0, 1);
  for (let i = 1; i < line.length; i++) {
    const [a, b] = [line[i - 1], line[i]];
    const n = Math.ceil(distance(a, b) / step);
    for (let k = 1; k < n; k++) dense.push(between(a, b, k / n));
    dense.push(b);
  }
  return dense;
}

/** How far `p` lies from the line through `path`, or from its one point. */
function distanceTo(p: Point, path: Point[]): number {
  if (path.length === 1) return distance(p, path[0]);
  let near = Infinity;
  for (let i = 1; i < path.length; i++) near = Math.min(near, toSegment(p, path[i - 1], path[i]));
  return near;
}

const toSegment = (p: Point, a: Point, b: Point) => distance(p, nearest(p, a, b));

/** How far `p` is from the piece between `a` and `b`, and how hard and how far leaned the pen was from what it is there. */
function offBy(p: Point, a: Point, b: Point): number {
  const [x, y, pressure = 0, tilt = 0] = nearest(p, a, b).map((v, i) => Math.abs(v - p[i]));
  return Math.max(Math.hypot(x, y), pressure, tilt / 100);
}

/** The point nearest to `p` of the piece between `a` and `b`. */
function nearest([px, py]: Point, a: Point, b: Point): Point {
  const [dx, dy] = [b[0] - a[0], b[1] - a[1]];
  const length = dx * dx + dy * dy;
  return between(a, b, length ? Math.max(0, Math.min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / length)) : 0);
}

/** The point `t` of the way from `a` to `b`; what else a point has (worker/pens.ts) goes along as its place does. */
const between = (a: Point, b: Point, t: number) => a.map((v, i) => v + (b[i] - v) * t) as Point;

const distance = ([ax, ay]: Point, [bx, by]: Point) => Math.hypot(bx - ax, by - ay);

/** The upright rectangle around `points`. */
export function bounds(points: Point[]): Rect {
  const xs = points.map((p) => p[0]);
  const ys = points.map((p) => p[1]);
  return [Math.min(...xs), Math.min(...ys), Math.max(...xs), Math.max(...ys)];
}

const grow = ([x0, y0, x1, y1]: Rect, by: number): Rect => [x0 - by, y0 - by, x1 + by, y1 + by];
const overlaps = (a: Rect, b: Rect) => a[0] <= b[2] && b[0] <= a[2] && a[1] <= b[3] && b[1] <= a[3];

/** Hundredths of a point are finer than any screen or printer draws, and keep the file small. */
const round = (v: number) => Math.round(v * 100) / 100;

/** The grain of 연필: GRAIN_BITS by GRAIN_BITS specks, about 0.75 points each, on a square GRAIN_SIZE points a side that repeats along its lines. */
export const GRAIN_SIZE = 24;
export const GRAIN_BITS = 32;

/** Which specks of the grain of 연필 are lead, row by row: about 62 in 100, the same in every document. */
export function grainSpecks(): boolean[] {
  let seed = 0x2f6b3a91;
  return Array.from({ length: GRAIN_BITS * GRAIN_BITS }, () => {
    seed ^= seed << 13;
    seed ^= seed >>> 17;
    seed ^= seed << 5;
    return (seed >>> 0) % 100 < 62;
  });
}
