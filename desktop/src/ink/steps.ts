// A step of the AI's drawing (docs/FEATURES.md 「AI 판서」), apart from any
// screen: what it may say, how long it takes and which place it points at.
// The drawing over a document (drawing.ts) and a lecture file's
// (src/lesson/) go by the same.
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { linesOf, seedOf, SHAPES, upTo, type PenLine, type Shape } from './marks.ts';

/** What a step points at: a text by which one of its places, a picture by its number, or a part of the picture or the page (left, top, width, height from 0 to 1). */
export type Target = { text?: string; nth?: number; picture?: number; area?: Area };
type Area = [left: number, top: number, width: number, height: number];
export type Step = {
  do: Shape | 'erase';
  id?: string;
  page?: number;
  target?: Target;
  from?: Target;
  start_ms?: number;
  duration_ms?: number;
  color?: string;
  ids?: string[];
};

/** One place of a text, or a picture: what is around it, whether it is on screen when that is known, and what follows it. */
export type Place<Held> = { around: string; shown?: boolean; hold(): Held | Promise<Held> };
/** Where things are on the page of a document; `page` is null where a document has none. */
export interface Places<Held> {
  texts(text: string, page: number | null): Promise<Place<Held>[]>;
  pictures(page: number | null): Promise<Place<Held>[]>;
  /** The whole page, which an area is a part of, where that stays the same however it is shown. */
  whole?(page: number): Held | Promise<Held>;
}
export type Found<Held> = { held: Held; nth?: number; area?: Area };

/** The pause between two steps with no time of their own, in milliseconds. */
export const PAUSE = 300;
/** How long a shape takes when the step does not say; one along a text goes by its letters. */
const TAKES = { highlight: 800, underline: 800, circle: 900, box: 1000, arrow: 700 };
const LETTER = 45;
/** The marker's color and that of the other shapes, unless a step says one; mcp.rs tells the AI both. */
const YELLOW = '#fff200';
const RED = '#ff3b30';
/** The most steps of a script, and the most places listed of a text found more than once. */
export const MOST_STEPS = 200;
const MOST_LISTED = 10;

export const isNumber = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value);
export const isCount = (value: unknown): value is number => Number.isInteger(value) && (value as number) >= 1;
export const isColor = (value: unknown): value is string => typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value);
/** Whether `value` is a part of a whole, but for what rounding adds. */
function isArea(value: unknown): value is Area {
  if (!Array.isArray(value) || value.length !== 4 || !value.every(isNumber)) return false;
  const [x, y, w, h] = value;
  return x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= 1.001 && y + h <= 1.001;
}

export function durationOf({ do: act, target, duration_ms }: Step): number {
  if (act === 'erase') return 0;
  if (duration_ms !== undefined) return duration_ms;
  const along = (act === 'highlight' || act === 'underline') && target?.text;
  return along ? Math.min(2500, Math.max(400, along.length * LETTER)) : TAKES[act];
}

export const colorOf = ({ do: act, color }: Step): string => color ?? (act === 'highlight' ? YELLOW : RED);

/** What a mark is of, the same for a step sent again, which its lines then sway the same by. */
export function keyOf({ do: act, target, from }: Step, page: number | null | undefined): { key: string; seed: number } {
  const key = JSON.stringify([act, page, target, from]);
  return { key, seed: seedOf(key) };
}

/** Throws with what is wrong with a step's own fields. */
export function check({ do: act, id, target, start_ms, duration_ms, color, ids }: Step): void {
  if (act !== 'erase' && !SHAPES.includes(act)) throw new Error(`do는 ${SHAPES.join(', ')}, erase 중 하나여야 합니다`);
  for (const [name, value] of [['start_ms', start_ms], ['duration_ms', duration_ms]] as const) {
    if (value !== undefined && !(isNumber(value) && value >= 0)) throw new Error(`${name}는 0 이상의 수(밀리초)여야 합니다`);
  }
  if (color !== undefined && !isColor(color)) throw new Error('color는 "#ff3b30"처럼 적어야 합니다');
  if (id !== undefined && (typeof id !== 'string' || !id)) throw new Error('id는 글자여야 합니다');
  if (ids !== undefined && !Array.isArray(ids)) throw new Error('ids는 id의 목록이어야 합니다');
  if (act !== 'erase' && !target) throw new Error('target이 필요합니다');
}

/** Holds the place asked for of those found; which one is never guessed. */
async function pick<Held>(places: Place<Held>[], nth: number | undefined, what: string, field: string): Promise<Found<Held>> {
  if (!places.length) {
    throw new Error(`${what}: 찾지 못했습니다. 화면에 보이는 글 그대로인지(md 기호는 빼고), 쪽이 맞는지, 클릭해야 나타나는 부분인지 확인하세요`);
  }
  const at = nth ?? (places.length === 1 ? 1 : 0);
  if (isCount(at) && at <= places.length) return { held: await places[at - 1].hold(), nth: at };
  const listed = places.slice(0, MOST_LISTED).map(({ around, shown }, i) => `${i + 1}) ${around}${shown ? ' (화면에 보임)' : ''}`);
  if (places.length > MOST_LISTED) listed.push(`… 모두 ${places.length}곳`);
  throw new Error(`${what}: ${places.length}곳에 있습니다. ${field}에 몇 번째인지 1부터 적으세요\n${listed.join('\n')}`);
}

/** What `target` points at on `page`; throws with why it is not found. */
export async function find<Held>(on: Places<Held>, { text, nth, picture, area }: Target, page: number | null): Promise<Found<Held>> {
  if (area !== undefined && !isArea(area)) throw new Error('area는 [왼쪽, 위, 너비, 높이]를 0에서 1 사이 비율로 적어야 합니다');
  if (text !== undefined) {
    if (typeof text !== 'string' || !text.trim()) throw new Error('text가 비었습니다');
    if (picture !== undefined || area) throw new Error('text는 picture나 area와 함께 쓰지 않습니다');
    return pick(await on.texts(text, page), nth, `글 「${text}」`, 'nth');
  }
  if (picture !== undefined) {
    return { ...(await pick(await on.pictures(page), picture, '그림', 'picture')), area };
  }
  if (!area) throw new Error('target에 text, picture, area 가운데 하나가 필요합니다');
  if (page === null || !on.whole) throw new Error('이 형식은 창 폭에 따라 글이 다시 흘러 area만으로는 자리가 맞지 않습니다. text로 가리키거나, 그림이면 picture와 area를 함께 적으세요');
  return { held: await on.whole(page), area };
}

/** The part `area` of what is at `rects`, or all of it. */
export function partOf(rects: Rect[], area: Area | undefined): Rect[] {
  if (!area) return rects;
  const [x0, y0, x1, y1] = rects[0];
  const [x, y, w, h] = area;
  const [left, top] = [x0 + (x1 - x0) * x, y0 + (y1 - y0) * y];
  return [[left, top, left + (x1 - x0) * w, top + (y1 - y0) * h]];
}

/** The lines of a mark, `t` (0 to 1) of its time gone: slow as the pen comes down and goes up. */
export const linesAt = (shape: Shape, rects: Rect[], from: Rect | null, unit: number, seed: number, t: number): PenLine[] =>
  upTo(linesOf(shape, rects, from, unit, seed), t * t * (3 - 2 * t));
