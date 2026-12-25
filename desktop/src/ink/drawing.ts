// What the AI draws over a document (docs/FEATURES.md 「AI 판서」), asked
// through the app's MCP (src/shell/mcp.ts): a script of steps, each drawn over
// a text, a picture or a part of the page at its time, growing as a hand
// writes. A script says all of it, so the same one plays the same again.
//
// It is on the screen only: apart from the user's lines (ink.ts, the PDF's
// annotations), in no file, no undo and no export. The user's 판서 지우기 takes
// it away; the AI takes away only what it drew. Each viewer says where things
// are (`Board`), and a mark is drawn again from there, so that it stays on its
// text as the text flows again.
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { pathData } from '../export/layout.ts';
import type { Draw } from '../shell/api.ts';
import { PENS } from './ink.ts';
import { around, linesOf, seedOf, SHAPES, upTo, type Shape } from './marks.ts';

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
export type Script = { page?: number; steps: Step[] };

/** Something on a page, followed as it moves. */
export interface Held {
  /** What its marks go in, or null once its page is gone. */
  layer(): SVGElement | null;
  /** Where it is in the layer, a box for each line of a text, or null while it does not show. */
  rects(): Rect[] | null;
  /** A pixel at 100% in the layer. */
  unit(): number;
  /** Scrolls so that `rect` of the layer shows, when it does not. */
  reveal(rect: Rect): void;
  /** Follows it no more. */
  drop?(): void;
}
/** One place of a text, or a picture: what is around it, whether it is on screen when that is known. */
export type Place = { around: string; shown?: boolean; hold(): Held | Promise<Held> };

/** Where things are on the page of a viewer; `page` is null where a document has none. */
export interface Board {
  /** A page other than the one shown can be drawn on. */
  anyPage: boolean;
  texts(text: string, page: number | null): Promise<Place[]>;
  pictures(page: number | null): Promise<Place[]>;
  /** The whole page, which an area is a part of, where that stays the same however it is shown. */
  whole?(page: number): Held | Promise<Held>;
}

type Found = { held: Held; nth?: number; area?: Area };
/** `begun` and `stopped` are times, null until then; `done` once it was shown as it stays. */
type Mark = { run: number; id: string; key: string; shape: Shape; color: string; seed: number; target: Found; from: Found | null; begun: number | null; duration: number; stopped: number | null; done: boolean; el: SVGGElement };
type Cue = { run: number; at: number; act(): void };

const NS = 'http://www.w3.org/2000/svg';
/** The pause between two steps with no time of their own, in milliseconds. */
const PAUSE = 300;
/** How long a shape takes when the step does not say; one along a text goes by its letters. */
const TAKES = { highlight: 800, underline: 800, circle: 900, box: 1000, arrow: 700 };
const LETTER = 45;
/** The marker's color and that of the other shapes, unless a step says one; mcp.rs tells the AI both. */
const YELLOW = '#fff200';
const RED = '#ff3b30';
/** The most steps of a script, and the most places listed of a text found more than once. */
const MOST_STEPS = 200;
const MOST_LISTED = 10;

const isNumber = (value: unknown): value is number => typeof value === 'number' && Number.isFinite(value);
const isCount = (value: unknown): value is number => Number.isInteger(value) && (value as number) >= 1;
/** Whether `value` is a part of a whole, but for what rounding adds. */
function isArea(value: unknown): value is Area {
  if (!Array.isArray(value) || value.length !== 4 || !value.every(isNumber)) return false;
  const [x, y, w, h] = value;
  return x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= 1.001 && y + h <= 1.001;
}

function durationOf({ do: act, target, duration_ms }: Step): number {
  if (act === 'erase') return 0;
  if (duration_ms !== undefined) return duration_ms;
  const along = (act === 'highlight' || act === 'underline') && target?.text;
  return along ? Math.min(2500, Math.max(400, along.length * LETTER)) : TAKES[act];
}

/** Throws with what is wrong with a step's own fields. */
function check({ do: act, id, target, start_ms, duration_ms, color, ids }: Step): void {
  if (act !== 'erase' && !SHAPES.includes(act)) throw new Error(`do는 ${SHAPES.join(', ')}, erase 중 하나여야 합니다`);
  for (const [name, value] of [['start_ms', start_ms], ['duration_ms', duration_ms]] as const) {
    if (value !== undefined && !(isNumber(value) && value >= 0)) throw new Error(`${name}는 0 이상의 수(밀리초)여야 합니다`);
  }
  if (color !== undefined && !/^#[0-9a-f]{6}$/i.test(color)) throw new Error('color는 "#ff3b30"처럼 적어야 합니다');
  if (id !== undefined && (typeof id !== 'string' || !id)) throw new Error('id는 글자여야 합니다');
  if (ids !== undefined && !Array.isArray(ids)) throw new Error('ids는 id의 목록이어야 합니다');
  if (act !== 'erase' && !target) throw new Error('target이 필요합니다');
}

/** Holds the place asked for of those found; which one is never guessed. */
async function pick(places: Place[], nth: number | undefined, what: string, field: string): Promise<Found> {
  if (!places.length) {
    throw new Error(`${what}: 찾지 못했습니다. 화면에 보이는 글 그대로인지(md 기호는 빼고), 쪽이 맞는지, 클릭해야 나타나는 부분인지 확인하세요`);
  }
  const at = nth ?? (places.length === 1 ? 1 : 0);
  if (isCount(at) && at <= places.length) return { held: await places[at - 1].hold(), nth: at };
  const listed = places.slice(0, MOST_LISTED).map(({ around, shown }, i) => `${i + 1}) ${around}${shown ? ' (화면에 보임)' : ''}`);
  if (places.length > MOST_LISTED) listed.push(`… 모두 ${places.length}곳`);
  throw new Error(`${what}: ${places.length}곳에 있습니다. ${field}에 몇 번째인지 1부터 적으세요\n${listed.join('\n')}`);
}

export class Drawing implements Draw {
  private readonly board: Board;
  private marks: Mark[] = [];
  private cues: Cue[] = [];
  private runs = 0;
  private named = 0;
  /** Calls off the next frame, or the wait for the next step. */
  private rest = () => {};

  constructor(board: Board) {
    this.board = board;
  }

  /** Plays `script` from now, once every step's target is found; draws nothing when one is not. */
  async play(script: Script): Promise<unknown> {
    const { steps, page } = script;
    if (!Array.isArray(steps) || !steps.length || steps.length > MOST_STEPS) throw new Error(`steps에 동작을 1개에서 ${MOST_STEPS}개까지 적으세요`);
    const looked = await Promise.allSettled(steps.map((step) => this.look(step, step.page ?? page)));
    const faults = looked.flatMap((result, i) => (result.status === 'rejected' ? [`${i + 1}번째 동작: ${(result.reason as Error).message}`] : []));
    const found = looked.map((result) => (result.status === 'fulfilled' ? result.value : null));
    if (faults.length) {
      for (const one of found) this.letGo(one);
      throw new Error(`아무것도 그리지 않았습니다.\n${faults.join('\n')}`);
    }

    const run = ++this.runs;
    const began = performance.now();
    let next = 0;
    let end = 0;
    const marks: Mark[] = [];
    const cues: Cue[] = [];
    const played = steps.map((step, i) => {
      const start = step.start_ms ?? next;
      const duration = durationOf(step);
      next = start + duration + PAUSE;
      end = Math.max(end, start + duration);
      const { do: act, target, from } = step;
      const at = began + start;
      if (act === 'erase') {
        cues.push({ run, at, act: () => this.take((mark) => mark.begun !== null && (!step.ids || step.ids.includes(mark.id))) });
        return { do: act, start_ms: start };
      }
      const on = step.page ?? page;
      const key = JSON.stringify([act, on, target, from]);
      const id = step.id ?? `ai${++this.named}`;
      const el = document.createElementNS(NS, 'g');
      const { target: aim, from: tail } = found[i]!;
      const mark: Mark = { run, id, key, shape: act, color: step.color ?? (act === 'highlight' ? YELLOW : RED), seed: seedOf(key), target: aim, from: tail, begun: null, duration, stopped: null, done: false, el };
      marks.push(mark);
      cues.push({ run, at, act: () => this.begin(mark, at) });
      return { do: act, id, page: on, nth: aim.nth, start_ms: start, duration_ms: duration };
    });

    this.replace(marks);
    this.marks.push(...marks);
    this.cues = [...this.cues, ...cues].sort((a, b) => a.at - b.at);
    this.go();
    return { playing: true, total_ms: end, steps: played };
  }

  /** Takes away the AI's marks of `ids`, those yet to come too, or all of them and what is playing. */
  erase(ids?: string[]): unknown {
    if (!ids) this.cues = [];
    const erased = this.take((mark) => !ids || ids.includes(mark.id));
    return { erased, ...(ids ? { not_found: ids.filter((id) => !erased.includes(id)) } : {}) };
  }

  /** Stops what is playing; what was drawn until now stays as it is. */
  stop(): { drawn: string[]; cancelled: string[] } {
    this.cues = [];
    const cancelled = this.take((mark) => mark.begun === null);
    const now = performance.now();
    for (const mark of this.marks) mark.stopped ??= now;
    return { drawn: this.marks.map(({ id }) => id), cancelled };
  }

  /** Everything gone, as for 판서 지우기 and a deck's next slide; whether there was anything. */
  clear(): boolean {
    this.cues = [];
    return this.take(() => true).length > 0;
  }

  /** Draws every mark where its target is now; the viewer calls it when that moved. */
  draw(): void {
    const now = performance.now();
    for (const mark of this.marks) if (mark.begun !== null) this.show(mark, now);
  }

  // ---------- finding ----------

  private async look(step: Step, page: number | undefined): Promise<{ target: Found; from: Found | null } | null> {
    check(step);
    if (step.do === 'erase') return null;
    const on = this.pageOf(page);
    const target = await this.find(step.target!, on);
    try {
      return { target, from: step.from && step.do === 'arrow' ? await this.find(step.from, on) : null };
    } catch (error) {
      target.held.drop?.();
      throw error;
    }
  }

  /** The page to draw on: always said where a document has pages, so that a script draws the same whatever is shown. */
  private pageOf(asked: number | undefined): number | null {
    const { page, pages } = window.hvRead!.where();
    if (page === null) return null;
    if (asked === undefined) throw new Error(`쪽이 있는 문서라 page가 필요합니다. 지금 ${page}쪽입니다`);
    if (!isCount(asked) || (pages !== null && asked > pages)) throw new Error(`${asked}쪽이 없습니다. 지금 ${page}쪽${pages === null ? '' : `, 모두 ${pages}쪽`}입니다`);
    if (asked !== page && !this.board.anyPage) throw new Error(`지금 ${page}쪽입니다. viewer_go로 ${asked}쪽으로 넘긴 뒤 부르세요`);
    return asked;
  }

  private async find({ text, nth, picture, area }: Target, page: number | null): Promise<Found> {
    if (area !== undefined && !isArea(area)) throw new Error('area는 [왼쪽, 위, 너비, 높이]를 0에서 1 사이 비율로 적어야 합니다');
    if (text !== undefined) {
      if (typeof text !== 'string' || !text.trim()) throw new Error('text가 비었습니다');
      if (picture !== undefined || area) throw new Error('text는 picture나 area와 함께 쓰지 않습니다');
      return pick(await this.board.texts(text, page), nth, `글 「${text}」`, 'nth');
    }
    if (picture !== undefined) {
      return { ...(await pick(await this.board.pictures(page), picture, '그림', 'picture')), area };
    }
    if (!area) throw new Error('target에 text, picture, area 가운데 하나가 필요합니다');
    if (page === null || !this.board.whole) throw new Error('이 형식은 창 폭에 따라 글이 다시 흘러 area만으로는 자리가 맞지 않습니다. text로 가리키거나, 그림이면 picture와 area를 함께 적으세요');
    return { held: await this.board.whole(page), area };
  }

  private letGo(found: { target: Found; from: Found | null } | null): void {
    found?.target.held.drop?.();
    found?.from?.held.drop?.();
  }

  // ---------- playing ----------

  /** A script sent again starts anew: what it drew before goes, and what was still to play of it. */
  private replace(marks: Mark[]): void {
    const again = this.marks.filter((old) => marks.some((mark) => mark.id === old.id || mark.key === old.key));
    const runs = new Set(again.map((mark) => mark.run));
    this.cues = this.cues.filter((cue) => !runs.has(cue.run));
    this.take((mark) => again.includes(mark) || (mark.begun === null && runs.has(mark.run)));
  }

  /** Takes away the marks `which` is true of; their ids. */
  private take(which: (mark: Mark) => boolean): string[] {
    const gone = this.marks.filter(which);
    this.marks = this.marks.filter((mark) => !gone.includes(mark));
    for (const mark of gone) {
      mark.el.remove();
      this.letGo(mark);
    }
    return gone.map(({ id }) => id);
  }

  private begin(mark: Mark, at: number): void {
    if (!this.marks.includes(mark)) return;
    mark.begun = at;
    const rects = this.rectsOf(mark.target);
    if (rects && mark.target.held.layer()) mark.target.held.reveal(around(rects));
  }

  private go(): void {
    this.rest();
    const now = performance.now();
    while (this.cues.length && this.cues[0].at <= now) this.cues.shift()!.act();
    // those done stay as they are until the viewer says they moved (draw)
    const growing = this.marks.filter((mark) => mark.begun !== null && !mark.done);
    for (const mark of growing) {
      this.show(mark, now);
      mark.done = mark.stopped !== null || now >= mark.begun! + mark.duration;
    }
    if (growing.some((mark) => !mark.done)) {
      const frame = requestAnimationFrame(() => this.go());
      this.rest = () => cancelAnimationFrame(frame);
    } else if (this.cues.length) {
      const wait = setTimeout(() => this.go(), this.cues[0].at - now);
      this.rest = () => clearTimeout(wait);
    }
  }

  /** Where a target is: its lines, or the part of it asked for. */
  private rectsOf({ held, area }: Found): Rect[] | null {
    const rects = held.rects();
    if (!rects || !area) return rects;
    const [x0, y0, x1, y1] = rects[0];
    const [x, y, w, h] = area;
    const [left, top] = [x0 + (x1 - x0) * x, y0 + (y1 - y0) * y];
    return [[left, top, left + (x1 - x0) * w, top + (y1 - y0) * h]];
  }

  private show(mark: Mark, now: number): void {
    const { target, from, el, shape, color, seed, begun, duration, stopped } = mark;
    const layer = target.held.layer();
    const rects = layer && this.rectsOf(target);
    const start = from && this.rectsOf(from);
    if (!rects || (from && !start)) return el.remove();
    const t = duration ? Math.min(1, ((stopped ?? now) - begun!) / duration) : 1;
    const lines = upTo(linesOf(shape, rects, start && around(start), target.held.unit(), seed), t * t * (3 - 2 * t));
    const marker = shape === 'highlight';
    el.replaceChildren(
      ...lines.map(({ points, width }) => {
        const path = document.createElementNS(NS, 'path');
        path.setAttribute('d', pathData(points));
        // a style, as the page's own rules for a line (ink.ts) win over attributes
        path.style.cssText = `fill:none;stroke:${color};stroke-width:${width};stroke-opacity:${marker ? PENS.marker.opacity : 1};stroke-linecap:${marker ? 'butt' : 'round'};stroke-linejoin:round`;
        return path;
      }),
    );
    if (el.parentNode !== layer) layer.append(el);
  }
}
