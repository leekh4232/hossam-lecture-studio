// A line of the pen in a lecture file, drawn as fast as it was written
// (docs/LESSON.md 「손으로 쓴 판서」): what it may say, and as much of it as is
// drawn at a time. Only a lecture has it; the AI's drawing (src/ink/steps.ts)
// does not.
import type { Point, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { isColor, isNumber } from '../ink/steps.ts';

/** `points` are [across, down, milliseconds since it began], a page being 1 by 1. */
export type Stroke = {
  do: 'ink';
  id?: string;
  page?: number;
  pen: 'pen' | 'highlighter';
  color: string;
  width: number;
  start_ms: number;
  duration_ms: number;
  end_ms?: number;
  points: [across: number, down: number, ms: number][];
};

/** The fields of a stroke alone, and those of the other steps it has none of. */
export const STROKE = ['pen', 'width', 'points', 'end_ms'];
export const NOT_STROKE = ['target', 'from'];
/** The thickest a line may be, in CSS pixels. */
export const THICKEST = 100;

/** Throws with what is wrong with a stroke's own fields. */
export function checkStroke({ id, pen, color, width, start_ms, duration_ms, end_ms, points }: Partial<Record<keyof Stroke, unknown>>): void {
  const isTime = (ms: unknown): ms is number => isNumber(ms) && ms >= 0;
  if (!isTime(start_ms)) throw new Error('start_ms는 0 이상의 수(밀리초)여야 합니다');
  if (!isTime(duration_ms)) throw new Error('duration_ms는 0 이상의 수(밀리초)여야 합니다');
  if (!isColor(color)) throw new Error('color는 "#ff3b30"처럼 적어야 합니다');
  if (id !== undefined && (typeof id !== 'string' || !id)) throw new Error('id는 글자여야 합니다');
  if (pen !== 'pen' && pen !== 'highlighter') throw new Error('pen은 pen이나 highlighter여야 합니다');
  if (!isNumber(width) || width <= 0 || width > THICKEST) throw new Error(`width는 0보다 크고 ${THICKEST} 이하인 수여야 합니다`);
  if (end_ms !== undefined && !(isNumber(end_ms) && end_ms > start_ms && end_ms >= start_ms + duration_ms)) {
    throw new Error('end_ms는 start_ms보다 크고 start_ms + duration_ms보다 작지 않아야 합니다');
  }
  if (!Array.isArray(points) || !points.length || !points.every((point) => Array.isArray(point) && point.length === 3 && point.every(isNumber))) {
    throw new Error('points는 [가로, 세로, 밀리초]를 하나 이상 적은 목록이어야 합니다');
  }
  const times = points.map(([, , ms]) => ms);
  if (times[0] < 0 || times.some((ms, i) => ms < times[i - 1]) || times.at(-1) > duration_ms) {
    throw new Error('points의 시각은 0 이상이고 줄지 않으며 duration_ms를 넘지 않아야 합니다');
  }
  if (!points.some(([x, y]) => x >= 0 && x <= 1 && y >= 0 && y <= 1)) throw new Error('points가 모두 쪽 밖에 있습니다');
}

/** The line as it is `ms` after it began, on a page of `width` by `height`: up to where the pen is between two points. */
export function strokeAt({ points }: Stroke, ms: number, [width, height]: [number, number]): Point[] {
  const next = points.findIndex(([, , at]) => at > ms);
  const drawn = (next < 0 ? points : points.slice(0, next)).map(([x, y]): Point => [x * width, y * height]);
  if (next > 0 && ms > points[next - 1][2]) {
    const [[ax, ay, from], [bx, by, to]] = [points[next - 1], points[next]];
    const part = (ms - from) / (to - from);
    drawn.push([(ax + (bx - ax) * part) * width, (ay + (by - ay) * part) * height]);
  }
  return drawn;
}

/** Where all of the line goes, on a page of `width` by `height`. */
export function strokeBox({ points }: Stroke, [width, height]: [number, number]): Rect {
  const [xs, ys] = [points.map(([x]) => x * width), points.map(([, y]) => y * height)];
  const least = (all: number[]) => all.reduce((a, b) => Math.min(a, b));
  const most = (all: number[]) => all.reduce((a, b) => Math.max(a, b));
  return [least(xs), least(ys), most(xs), most(ys)];
}
