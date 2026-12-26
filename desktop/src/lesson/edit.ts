// The changes a lecture's editor (editor.ts) makes to lesson.json (docs/LESSON.md
// 「장면 편집」), apart from any screen: each gives a new value with what it does
// not know of left as it is, so that one kept before is what it was; and what
// a mark put down at a place points at.
import type { Point, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { around } from '../ink/marks.ts';
import type { Place, Target } from '../ink/steps.ts';
import type { Act, Scene } from './lesson.ts';
import type { Shown, Word } from './load.ts';
import type { Stroke } from './stroke.ts';

export type Fields = Record<string, unknown>;

export const scenesOf = (value: unknown): Fields[] => (value as { scenes: Fields[] }).scenes;
export const stepsOf = (scene: Fields): Act[] => (scene.steps as Act[] | undefined) ?? [];

/** `fields` with those of `change` in their place, one that is undefined taken out. */
export function put<T extends object>(fields: T, change: Fields): T {
  return Object.fromEntries(Object.entries({ ...fields, ...change }).filter(([, value]) => value !== undefined)) as T;
}

const withScenes = (value: unknown, scenes: Fields[]): unknown => ({ ...(value as Fields), scenes });
export const putScene = (value: unknown, at: number, change: Fields): unknown => withScenes(value, scenesOf(value).with(at, put(scenesOf(value)[at], change)));

/** A question without its choice `n`, from 0; without an answer too when that was the one, for the user to pick anew. */
export function dropChoice(quiz: Fields, n: number): Fields {
  const answer = Number(quiz.answer) - 1;
  return put(quiz, { choices: (quiz.choices as string[]).toSpliced(n, 1), answer: answer === n ? undefined : answer > n ? answer : quiz.answer });
}

/** What each of `scenes` is scrolled to, by its own `show` or the last one before; a question takes none. */
function showsOf(scenes: Fields[]): Map<Fields, unknown> {
  let show: unknown;
  return new Map(scenes.map((scene) => [scene, (show = scene.quiz === undefined ? (scene.show ?? show) : show)]));
}
/** Puts `scenes` in place of those there were; in a document that scrolls (`flow`) each still shows what it did, unless that was its top. */
function reorder(value: unknown, scenes: Fields[], flow: boolean): unknown {
  if (!flow) return withScenes(value, scenes);
  const was = showsOf(scenesOf(value));
  let show: unknown;
  const kept = scenes.map((scene) => {
    if (scene.quiz !== undefined) return scene;
    const own = was.get(scene);
    const stays = scene.show !== undefined || own === undefined || JSON.stringify(own) === JSON.stringify(show);
    show = own ?? show;
    return stays ? scene : put(scene, { show: own });
  });
  return withScenes(value, kept);
}
export const dropScene = (value: unknown, at: number, flow: boolean): unknown => reorder(value, scenesOf(value).toSpliced(at, 1), flow);
/** Puts scene `at` where scene `to` is. */
export const moveScene = (value: unknown, at: number, to: number, flow: boolean): unknown => reorder(value, scenesOf(value).toSpliced(at, 1).toSpliced(to, 0, scenesOf(value)[at]), flow);

/** Puts `text` as the script of a scene, keeping the one its voice was made of. */
export function putText(value: unknown, at: number, text: string): unknown {
  const { audio, audio_text, text: was } = scenesOf(value)[at];
  return putScene(value, at, { text, ...(audio !== undefined && audio_text === undefined ? { audio_text: was ?? '' } : {}) });
}

const withSteps = (value: unknown, at: number, change: (steps: Act[]) => Act[]): unknown => putScene(value, at, { steps: change(stepsOf(scenesOf(value)[at])) });
export const addStep = (value: unknown, at: number, step: Act): unknown => withSteps(value, at, (steps) => [...steps, step]);
/** Takes out a step, and its id of those erased in its scene and in the ones its marks are kept in, where no other has it. */
export function dropStep(value: unknown, at: number, n: number): unknown {
  const { id } = stepsOf(scenesOf(value)[at])[n];
  let now = withSteps(value, at, (steps) => steps.toSpliced(n, 1));
  const scenes = scenesOf(now);
  const past = scenes.findIndex((scene, i) => i > at && scene.keep_marks !== true);
  const reach = scenes.slice(at, past < 0 ? undefined : past).flatMap((_, i) => (stepsOf(scenes[at + i]).length ? [at + i] : []));
  if (id === undefined || reach.some((i) => stepsOf(scenes[i]).some((step) => step.id === id))) return now;
  const without = (step: Act): Act[] => {
    if (step.do !== 'erase' || !step.ids?.includes(id)) return [step];
    const ids = step.ids.filter((each) => each !== id);
    return ids.length ? [{ ...step, ids }] : [];
  };
  for (const i of reach) now = withSteps(now, i, (steps) => steps.flatMap(without));
  return now;
}
export const putStep = (value: unknown, at: number, n: number, change: Fields): unknown => withSteps(value, at, (steps) => steps.with(n, put(steps[n], change)));

/** What lesson.json is written as. */
export const written = (value: unknown): string => `${JSON.stringify(value, null, 2)}\n`;

/** The values a lecture had, the one it has and those taken back. */
export class Past {
  private readonly past: unknown[] = [];
  private future: unknown[] = [];
  private saved: unknown;
  value: unknown;

  constructor(value: unknown) {
    this.value = this.saved = value;
  }

  get dirty(): boolean {
    return this.value !== this.saved;
  }

  /** Takes `value` as the one in the file, not what was changed while it was written. */
  keep(value: unknown): void {
    this.saved = value;
  }

  set(value: unknown): void {
    this.past.push(this.value);
    this.future = [];
    this.value = value;
  }

  can(redo: boolean): boolean {
    return (redo ? this.future : this.past).length > 0;
  }

  undo(redo: boolean): boolean {
    if (!this.can(redo)) return false;
    const [from, to] = redo ? [this.future, this.past] : [this.past, this.future];
    to.push(this.value);
    this.value = from.pop();
    return true;
  }
}

// ---------- where a mark is put ----------

const middleOf = ([left, top, right, bottom]: Rect): Point => [(left + right) / 2, (top + bottom) / 2];
const holds = ([left, top, right, bottom]: Rect, [x, y]: Point) => x >= left && x <= right && y >= top && y <= bottom;
const overlap = (a: Rect, b: Rect) => Math.max(0, Math.min(a[2], b[2]) - Math.max(a[0], b[0])) * Math.max(0, Math.min(a[3], b[3]) - Math.max(a[1], b[1]));
export const shifted = ([left, top, right, bottom]: Rect, [dx, dy]: Point): Rect => [left + dx, top + dy, right + dx, bottom + dy];

/** The words at `rects`, with all that is read between the first and the last of them; empty for none. */
export function phraseAt(words: Word[], rects: Rect[]): string {
  const is = (word: Rect) => rects.some((rect) => holds(rect, middleOf(word)) || holds(word, middleOf(rect)));
  const [first, last] = [words.findIndex((word) => word.rects.some(is)), words.findLastIndex((word) => word.rects.some(is))];
  return first < 0 ? '' : words.slice(first, last + 1).map(({ text }) => text).join(' ');
}

/** `rect` as a part of `whole`, moved into it as far as it is out, from 0 to 1. */
export function areaIn(rect: Rect, whole: Rect): [number, number, number, number] {
  const [wide, high] = [whole[2] - whole[0], whole[3] - whole[1]];
  const side = (from: number, to: number, size: number): [number, number] => {
    const length = Math.min(1, Math.max(0.001, (to - from) / size));
    return [Math.min(1 - length, Math.max(0, from / size)), length];
  };
  const [x, w] = side(rect[0] - whole[0], rect[2] - whole[0], wide);
  const [y, h] = side(rect[1] - whole[1], rect[3] - whole[1], high);
  return [x, y, w, h].map((part) => Math.round(part * 1e4) / 1e4) as [number, number, number, number];
}

/** Which of `places` lies the most over `rects`, from 1, or 0 for none. */
async function nearest(places: Place<Rect[]>[], rects: Rect[]): Promise<number> {
  let [best, most] = [0, 0];
  for (const [i, place] of places.entries()) {
    const over = (await place.hold()).reduce((sum, held) => sum + rects.reduce((all, rect) => all + overlap(held, rect), 0), 0);
    if (over > most) [best, most] = [i + 1, over];
  }
  return best;
}

/**
 * What a mark put at `rects` of what `scene` shows points at: the text there,
 * unless it is to be `free` of it or was on a picture; else that part of the
 * picture or the page. Throws where a document that scrolls has neither.
 */
export async function aimAt(shown: Shown, scene: Scene, rects: Rect[], { was, free }: { was?: Target; free: boolean }): Promise<Target> {
  const places = shown.places(scene);
  const page = scene.page || null;
  const box = around(rects);
  const pictured = was?.picture !== undefined;
  if (!free && !pictured && !was?.area) {
    const text = phraseAt(await shown.words(scene), rects);
    const found = text ? await places.texts(text, page) : [];
    // the place of a letter on its line, for a mark put on it with no size
    const nth = await nearest(found, rects.map(([left, top, right, bottom]) => [left - 0.5, top - 0.5, right + 0.5, bottom + 0.5]));
    if (nth) return found.length > 1 ? { text, nth } : { text };
  }
  if (pictured || page === null) {
    const pictures = await places.pictures(page);
    for (const [i, place] of pictures.entries()) {
      const [whole] = await place.hold();
      if (!whole || !holds(whole, middleOf(box))) continue;
      const all = pictured && !was.area && !free;
      return all ? { picture: i + 1 } : { picture: i + 1, area: areaIn(box, whole) };
    }
  }
  if (page === null) throw new Error(free ? '이 문서에서는 그림 위에서만 자리와 크기를 정할 수 있습니다' : '이 문서에서는 글이나 그림이 있는 곳에만 판서를 놓을 수 있습니다');
  return { area: areaIn(box, [0, 0, ...shown.size(scene)]) };
}

/** The points of `stroke` moved by `by` on a page of `size`, no further than its sides where it fits. */
export function moveStroke({ points }: Stroke, [dx, dy]: Point, [width, height]: [number, number]): Stroke['points'] {
  const side = (at: 0 | 1, by: number) => {
    const all = points.map((point) => point[at]);
    const [least, most] = [all.reduce((a, b) => Math.min(a, b)), all.reduce((a, b) => Math.max(a, b))];
    // one out of the page already may stay so
    return Math.max(Math.min(0, -least), Math.min(Math.max(0, 1 - most), by));
  };
  const [x, y] = [side(0, dx / width), side(1, dy / height)];
  const round = (n: number) => Math.round(n * 1e4) / 1e4;
  return points.map(([px, py, ms]) => [round(px + x), round(py + y), ms]);
}

/** What of `stroke` changes as it begins at `start_ms` or takes `duration_ms`: its points as much sooner or later, and no end before it is written. */
export function timeStroke(stroke: Stroke, { start_ms = stroke.start_ms, duration_ms = stroke.duration_ms }: { start_ms?: number; duration_ms?: number }): Fields {
  const { duration_ms: was, points, end_ms } = stroke;
  const pace = duration_ms / was;
  return {
    start_ms,
    ...(duration_ms === was ? {} : { duration_ms, points: points.map(([x, y, ms]) => [x, y, Math.min(duration_ms, Math.round(ms * pace))]) }),
    ...(end_ms === undefined ? {} : { end_ms: Math.max(end_ms, start_ms + Math.max(1, duration_ms)) }),
  };
}
