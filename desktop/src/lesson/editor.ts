// The editor of a lecture in its player (docs/LESSON.md 「장면 편집」): a panel
// beside the picture for the scene it stands at, and a layer over the picture
// on which its marks are picked, dragged and put. Each change is a new value
// of lesson.json (edit.ts), checked at once as it would be from the file
// (Opened.revise), and written only by 「저장」.
import { invoke } from '@tauri-apps/api/core';
import type { Point, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { around, SHAPES, type Shape } from '../ink/marks.ts';
import { colorOf, type Step } from '../ink/steps.ts';
import { addStep, aimAt, dropScene, dropStep, moveScene, moveStroke, Past, put, putScene, putStep, putText, scenesOf, shifted, stepsOf, timeStroke, written, type Fields } from './edit.ts';
import { drawnAt, faultLine, type Act, type Mark, type Timed } from './lesson.ts';
import type { Opened } from './load.ts';
import type { Picture } from './picture.ts';
import { strokeBox, THICKEST } from './stroke.ts';

const NAMES: Record<Shape | 'ink' | 'erase', string> = { highlight: '형광펜', underline: '밑줄', circle: '동그라미', box: '네모', arrow: '화살표', ink: '손으로 쓴 판서', erase: '지우기' };
/** How far the pointer goes before it drags, in pixels. */
const SLACK = 4;
const MOST_CHOICES = 5;

/** What the player gives its editor. */
export type Host = {
  opened: Opened;
  picture: Picture;
  /** The lecture's time shown, in milliseconds. */
  now(): number;
  seek(t: number): void;
  pause(): void;
  /** The lecture was checked anew: shows it at `offset` of scene `at`. */
  renewed(at: number, offset: number): void;
  /** Whether there is anything not saved. */
  changed(dirty: boolean): void;
  /** Opens the lecture at `path` in place of this one. */
  goTo(path: string): void;
};

const make = <K extends keyof HTMLElementTagNameMap>(tag: K, props: Partial<HTMLElementTagNameMap[K]> = {}, ...children: (Node | string)[]): HTMLElementTagNameMap[K] => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...children);
  return el;
};
const button = (textContent: string, act: () => void, disabled = false) => {
  const el = make('button', { type: 'button', textContent, disabled });
  el.dataset.key = textContent;
  el.addEventListener('click', act);
  return el;
};

/** Asks the user in a box of the page, `answers` left to right, the last for leaving it; which was picked. */
export function choose(title: string, text: string, answers: string[]): Promise<number> {
  return new Promise((resolve) => {
    // .sheet: what the window looks for as it closes (src/shell/main.ts)
    const dialog = make('dialog', { className: 'sheet' }, make('h3', { textContent: title }), make('p', { textContent: text }));
    const done = (at: number) => {
      dialog.remove();
      resolve(at);
    };
    dialog.append(make('div', { className: 'acts' }, ...answers.map((answer, i) => button(answer, () => done(i)))));
    dialog.addEventListener('cancel', () => done(answers.length - 1));
    document.body.append(dialog);
    dialog.showModal();
  });
}

type Drag = { from: Point; to: Point; rects: Rect[]; corner: number | null; free: boolean; moved: boolean };

export class Editor {
  private readonly host: Host;
  private readonly panel: HTMLElement;
  private readonly layer: HTMLElement;
  private readonly past: Past;
  private open = false;
  /** The scene shown, which the panel is of. */
  private scene = 0;
  /** The step picked, by its place in the scene. */
  private picked: number | null = null;
  /** What a drag over the picture draws anew. */
  private tool: Shape | null = null;
  private drag: Drag | null = null;
  private notice = '';
  /** The check going on, of the last change. */
  private checking: Promise<void> | null = null;
  private showing = false;

  constructor(host: Host, panel: HTMLElement, layer: HTMLElement) {
    this.host = host;
    this.panel = panel;
    this.layer = layer;
    this.past = new Past(host.opened.value);
    layer.addEventListener('pointerdown', (event) => this.down(event));
    layer.addEventListener('pointermove', (event) => this.move(event));
    layer.addEventListener('pointerup', () => void this.up());
    layer.addEventListener('pointercancel', () => this.cancel());
    // typing not yet taken is lost with the page too
    panel.addEventListener('input', () => host.changed(true));
  }

  get dirty(): boolean {
    return this.past.dirty;
  }

  get on(): boolean {
    return this.open;
  }

  show(on: boolean): void {
    this.flush();
    Object.assign(this, { open: on, tool: null, picked: null, notice: '' });
    this.panel.hidden = this.layer.hidden = !on;
    if (on) this.host.pause();
    this.render();
  }

  /** The player shows scene `at` now. */
  follow(at: number): void {
    if (this.checking) return;
    if (at !== this.scene) {
      this.flush();
      Object.assign(this, { scene: at, picked: null, notice: '' });
      this.render();
    } else this.outline();
  }

  undo(redo: boolean): void {
    this.flush();
    if (!this.past.undo(redo)) return;
    this.picked = null;
    this.changed(this.scene);
  }

  /** Whether the key did something here. */
  key(name: string): boolean {
    if (!this.open) return false;
    if (name === 'Escape') {
      this.tool = this.picked = null;
      this.cancel();
      this.render();
    } else if ((name === 'Delete' || name === 'Backspace') && this.picked !== null) this.drop(this.picked);
    else return false;
    return true;
  }

  /** Saves what was changed; false when the file is not what the editor has. */
  async save(): Promise<boolean> {
    this.flush();
    await this.checking;
    if (!this.dirty) return true;
    const { opened } = this.host;
    if (opened.errors.length) {
      this.show(true);
      return this.tell('오류가 있어 저장하지 않았습니다. 고치거나 되돌린 뒤 저장하세요');
    }
    const { value } = this.past;
    const write = (force: boolean, to?: string) => invoke<{ state: 'saved' | 'changed' | 'denied'; stamp: string }>('lesson_save', { path: opened.path, to, stamp: opened.stamp, text: written(value), force });
    try {
      let { state, stamp } = await write(false);
      if (state === 'changed') {
        const answer = await choose('다른 프로그램이 이 강의 파일을 고쳤습니다', '덮어쓰면 그 프로그램이 고친 내용이 없어집니다. 파일을 다시 읽으면 여기서 저장하지 않은 편집이 없어집니다.', ['덮어쓰기', '파일 다시 읽기', '취소']);
        if (answer === 1) this.host.goTo(opened.path);
        if (answer) return false;
        ({ state, stamp } = await write(true));
      }
      if (state === 'denied') {
        if (!/\.lecture$/i.test(opened.path)) return this.tell('강의 폴더에 쓸 권한이 없어 저장하지 못했습니다. 권한을 바꾼 뒤 다시 저장하세요');
        const answer = await choose('이 파일에는 저장할 수 없습니다', '파일을 고칠 권한이 없습니다. 다른 이름으로 저장하면 원래 파일은 그대로 남습니다.', ['다른 이름으로 저장', '취소']);
        const to = answer ? null : await invoke<string | null>('pick_save', { name: opened.path.split(/[\\/]/).at(-1), filters: [{ name: '강의 파일', extensions: ['lecture'] }] });
        if (!to) return false;
        ({ state } = await write(false, to));
        if (state !== 'saved') return this.tell('그 자리에도 저장할 수 없습니다. 다른 폴더를 고르세요');
        this.kept();
        this.host.goTo(to);
        return true;
      }
      opened.stamp = stamp;
      this.kept();
      this.notice = '저장했습니다';
      this.render();
      return true;
    } catch (error) {
      return this.tell(String(error));
    }
  }

  /** Lets go of what is not saved once the user says so, `asking` before they are asked; false when they stay. */
  async leave(asking = () => {}): Promise<boolean> {
    this.flush();
    if (!this.dirty) return true;
    asking();
    const answer = await choose('저장하지 않은 편집이 있습니다', '저장하지 않으면 고친 내용이 없어집니다.', ['저장', '저장 안 함', '취소']);
    return answer === 0 ? this.save() : answer === 1;
  }

  private kept(): void {
    this.past.keep();
    this.host.changed(false);
  }

  private tell(notice: string): false {
    this.notice = notice;
    this.render();
    return false;
  }

  // ---------- changes ----------

  private get timed(): Timed {
    return this.host.opened.times[this.scene];
  }

  /** Whether the document scrolls. */
  private get flow(): boolean {
    return !this.timed.scene.page;
  }

  private get steps(): Act[] {
    return stepsOf(scenesOf(this.past.value)[this.scene]);
  }

  /** Takes in what is being typed. */
  private flush(): void {
    if (this.panel.contains(document.activeElement)) (document.activeElement as HTMLElement).blur();
  }

  private set(value: unknown, scene = this.scene): void {
    this.past.set(value);
    this.changed(scene);
  }

  /** Has the lecture checked as it is now, and shown at `scene`. */
  private changed(scene: number): void {
    const { host, past } = this;
    host.pause();
    const offset = scene === this.scene ? host.now() - this.timed.start : 0;
    this.scene = Math.min(scene, scenesOf(past.value).length - 1);
    this.notice = '';
    host.changed(this.dirty);
    this.checking ??= (async () => {
      let done: unknown;
      while (done !== past.value) {
        done = past.value;
        await host.opened.revise(done);
      }
    })()
      .catch((error) => void (this.notice = String(error)))
      .then(() => {
        this.checking = null;
        host.renewed(this.scene, offset);
        this.render();
      });
    this.render();
  }

  private change(fields: Fields): void {
    this.set(putScene(this.past.value, this.scene, fields));
  }

  private changeStep(n: number, fields: Fields): void {
    this.set(putStep(this.past.value, this.scene, n, fields));
  }

  private drop(n: number): void {
    this.picked = null;
    this.set(dropStep(this.past.value, this.scene, n));
  }

  /** Picks step `n`, going to where all of it is drawn when it does not show. */
  private pick(n: number | null): void {
    Object.assign(this, { picked: n, tool: null, notice: '' });
    const mark = this.markOf(n);
    if (mark && drawnAt(mark, this.host.now()) !== 1) this.host.seek(mark.begin + mark.duration);
    this.render();
  }

  private markOf(n: number | null): Mark | undefined {
    const step = n === null ? null : this.steps[n];
    return this.timed.marks.find((mark) => mark.step === step);
  }

  // ---------- the picture ----------

  private pointOf({ clientX, clientY }: PointerEvent): Point | null {
    const frame = this.host.picture.frame;
    if (!frame) return null;
    const { left, top, width, height } = this.layer.getBoundingClientRect();
    const { width: across, height: down } = this.host.opened.lesson!.video;
    return [(((clientX - left) / width) * across - frame.left) / frame.scale, (((clientY - top) / height) * down - frame.top) / frame.scale];
  }

  private rectsOf(mark: Mark): Rect[] {
    return mark.step.do === 'ink' ? [strokeBox(mark.step, this.host.picture.frame!.size)] : mark.rects;
  }

  /** The mark seen at `point`, the last drawn first. */
  private markAt([x, y]: Point): Mark | undefined {
    const frame = this.host.picture.frame!;
    const near = 8 * frame.unit;
    const over = (mark: Mark) => this.rectsOf(mark).some(([left, top, right, bottom]) => x >= left - near && x <= right + near && y >= top - near && y <= bottom + near);
    return this.timed.marks.findLast((mark) => drawnAt(mark, this.host.now()) !== null && over(mark));
  }

  private down(event: PointerEvent): void {
    this.flush();
    const point = this.pointOf(event);
    if (!point || event.button || this.checking) return;
    event.preventDefault();
    this.host.pause();
    this.layer.setPointerCapture(event.pointerId);
    const corner = (event.target as HTMLElement).dataset.corner;
    const held = this.markOf(this.picked);
    if (corner !== undefined && held) {
      this.drag = { from: point, to: point, rects: [around(this.rectsOf(held))], corner: Number(corner), free: true, moved: false };
    } else if (this.tool) {
      this.drag = { from: point, to: point, rects: [[...point, ...point]], corner: 3, free: event.altKey, moved: false };
    } else {
      const mark = this.markAt(point);
      const n = mark ? this.steps.indexOf(mark.step) : -1;
      this.pick(n < 0 ? null : n);
      if (mark && n < 0) this.tell('앞 장면에서 이어진 판서입니다. 그 장면에서 고치세요');
      else if (mark) this.drag = { from: point, to: point, rects: this.rectsOf(mark), corner: null, free: event.altKey, moved: false };
    }
  }

  private move(event: PointerEvent): void {
    const { drag } = this;
    const point = drag && this.pointOf(event);
    if (!point) return;
    drag.to = point;
    const slack = SLACK * this.host.picture.frame!.unit;
    drag.moved ||= Math.hypot(point[0] - drag.from[0], point[1] - drag.from[1]) > slack;
    this.outline();
  }

  /** The places of what is dragged, as far as it is. */
  private dragged({ from, to, rects, corner }: Drag): Rect[] {
    const by: Point = [to[0] - from[0], to[1] - from[1]];
    if (corner === null) return rects.map((rect) => shifted(rect, by));
    const [left, top, right, bottom] = rects[0];
    const [x0, y0, x1, y1] = [corner % 2 ? left : left + by[0], corner < 2 ? top + by[1] : top, corner % 2 ? right + by[0] : right, corner < 2 ? bottom : bottom + by[1]];
    return [[Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1)]];
  }

  private cancel(): void {
    this.drag = null;
    this.outline();
  }

  private async up(): Promise<void> {
    const { drag, tool, picked, scene } = this;
    this.drag = null;
    if (!drag || (!drag.moved && !tool)) return this.outline();
    const { opened } = this.host;
    const rects = this.dragged(drag);
    const step = tool ? null : this.steps[picked!];
    const { value } = this.past;
    try {
      if (step?.do === 'ink') {
        const by: Point = [drag.to[0] - drag.from[0], drag.to[1] - drag.from[1]];
        return this.changeStep(picked!, { points: moveStroke(step, by, this.host.picture.frame!.size) });
      }
      // a click with a tool is a word, and never a part of the page with no size
      const free = drag.free && drag.moved;
      const target = await aimAt(opened.shown!, this.timed.scene, rects, { was: step?.target, free });
      if (value !== this.past.value || scene !== this.scene) return;
      if (step) return this.changeStep(picked!, { target });
      if (target.area && !drag.moved) return void this.tell('글이 없는 자리입니다. 끌어서 크기를 정하세요');
      const start_ms = Math.max(0, Math.round(this.host.now() - this.timed.voice));
      this.tool = null;
      this.picked = this.steps.length;
      this.set(addStep(value, scene, { do: tool!, target, start_ms }));
    } catch (error) {
      this.tell(error instanceof Error ? error.message : String(error));
    }
  }

  /** Points step `n` at the text it lies on in place of a part of the page. */
  private async fit(n: number): Promise<void> {
    const mark = this.markOf(n);
    const { value } = this.past;
    const target = mark && (await aimAt(this.host.opened.shown!, this.timed.scene, mark.rects, { free: false }));
    if (value !== this.past.value) return;
    if (target?.text) this.changeStep(n, { target });
    else this.tell('그 자리에 글이 없습니다');
  }

  /** The frame of the mark picked and of what is dragged, over the picture. */
  private outline(): void {
    const { host, drag } = this;
    if (!this.open) return;
    const frame = host.picture.frame;
    // over a question its choices are there to press
    this.layer.hidden = this.timed.scene.quiz !== null;
    const mark = !this.checking ? this.markOf(this.picked) : undefined;
    this.layer.dataset.tool = this.tool ?? '';
    const boxes = !frame ? [] : drag ? this.dragged(drag) : mark && drawnAt(mark, host.now()) !== null ? this.rectsOf(mark) : [];
    if (!boxes.length) return this.layer.replaceChildren();
    const { width, height } = host.opened.lesson!.video;
    const framed = (rect: Rect, ...inside: Node[]) => {
      const [left, top, right, bottom] = rect.map((side, i) => ((side * frame!.scale + (i % 2 ? frame!.top : frame!.left)) / (i % 2 ? height : width)) * 100);
      const el = make('div', { className: 'frame' }, ...inside);
      Object.assign(el.style, { left: `${left}%`, top: `${top}%`, width: `${right - left}%`, height: `${bottom - top}%` });
      return el;
    };
    if (drag || mark!.step.do === 'ink') return this.layer.replaceChildren(...boxes.map((rect) => framed(rect)));
    const corners = [0, 1, 2, 3].map((corner) => {
      const el = make('i');
      el.dataset.corner = String(corner);
      return el;
    });
    this.layer.replaceChildren(framed(around(boxes), ...corners));
  }

  // ---------- the panel ----------

  /** A line of the panel: `label` over what is typed, taken once it is left. */
  private field(key: string, label: string, was: string, take: (now: string) => void, props: Partial<HTMLInputElement> & { rows?: number } = {}): HTMLElement {
    const { rows, ...rest } = props;
    const el = rows ? make('textarea', { rows, value: was }) : make('input', { value: was, ...rest });
    el.dataset.key = key;
    el.dataset.was = was;
    el.addEventListener(rest.type === 'color' ? 'change' : 'focusout', () => {
      if (this.showing) return;
      if (el.value !== was) take(el.value);
      else this.host.changed(this.dirty);
    });
    if (!rows) el.addEventListener('keydown', (event) => (event as KeyboardEvent).key === 'Enter' && el.blur());
    return make('label', {}, label, el);
  }

  /** A number of milliseconds, none for what the file does not say, unless it `must`. */
  private time(key: string, label: string, was: unknown, take: (now: number | undefined) => void, none = '', must = false): HTMLElement {
    const props = { type: 'number', min: '0', step: '10', placeholder: none };
    return this.field(key, `${label} (ms)`, was === undefined ? '' : String(was), (now) => (now === '' && must ? this.render() : take(now === '' ? undefined : Math.round(Number(now)))), props);
  }

  private pickOf<T extends string>(key: string, label: string, was: T, all: Record<T, string>, take: (now: T) => void): HTMLElement {
    const el = make('select', {}, ...Object.entries<string>(all).map(([value, name]) => new Option(name, value, false, value === was)));
    el.dataset.key = key;
    el.addEventListener('change', () => take(el.value as T));
    return make('label', {}, label, el);
  }

  private render(): void {
    if (!this.open) return;
    const { activeElement: held } = document;
    const keyed = () => [...this.panel.querySelectorAll<HTMLInputElement>('[data-key]')];
    const typing = keyed().find((el) => el === held);
    // which of those of its key
    const nth = keyed().filter((el) => el.dataset.key === typing?.dataset.key).indexOf(typing!);
    const { scrollTop } = this.panel;
    this.showing = true;
    this.panel.replaceChildren(...this.head(), ...this.marks(), ...this.fields(), ...this.quiz());
    // what is typed in the next field goes on over a check that ends
    const again = typing && keyed().filter((el) => el.dataset.key === typing.dataset.key)[nth];
    if (again) {
      again.focus();
      if (again.matches('input:not([type=checkbox]), textarea')) again.value = typing.value;
    }
    this.showing = false;
    this.panel.scrollTop = scrollTop;
    this.outline();
  }

  private head(): Node[] {
    const { past, checking, host } = this;
    const { errors } = host.opened;
    const said = this.notice || (checking ? '확인하는 중…' : this.dirty ? '저장하지 않은 편집 있음' : '');
    return [
      make('div', { className: 'row' }, button('되돌리기', () => this.undo(false), !past.can(false)), button('다시 하기', () => this.undo(true), !past.can(true)), button('저장', () => void this.save(), !this.dirty)),
      make('p', { role: 'status', textContent: said }),
      ...(errors.length && !checking ? [make('ul', { className: 'errors' }, ...errors.map((fault) => make('li', { textContent: faultLine(fault) })))] : []),
    ];
  }

  private nameOf(step: Act): string {
    const { target } = step as Step;
    const on = target?.text ? ` 「${target.text}」` : target?.picture ? ` 그림 ${target.picture}` : '';
    return `${NAMES[step.do]}${on}${step.start_ms === undefined ? '' : ` · ${(step.start_ms / 1000).toFixed(1)}초`}`;
  }

  private marks(): Node[] {
    const { steps, picked, tool } = this;
    // a scene that asks has none
    if (scenesOf(this.past.value)[this.scene].quiz !== undefined) return [];
    const tools = SHAPES.map((shape) => {
      const el = button(NAMES[shape], () => {
        Object.assign(this, { tool: tool === shape ? null : shape, picked: null, notice: '' });
        this.render();
      });
      el.ariaPressed = String(tool === shape);
      return el;
    });
    const list = steps.map((step, n) => {
      const el = button(`${n + 1}. ${this.nameOf(step)}`, () => this.pick(picked === n ? null : n));
      el.ariaPressed = String(picked === n);
      return make('li', {}, el);
    });
    const hint = tool ? '화면의 글 위를 끌면 그 글을, Alt(⌥)를 누르고 끌면 그 자리를 가리킵니다' : '화면의 판서를 누르면 고르고, 끌면 옮깁니다';
    return [make('h3', { textContent: '판서' }), make('div', { className: 'row' }, ...tools), make('p', { textContent: hint }), make('ol', {}, ...list), ...(picked === null || !steps[picked] ? [] : [this.step(steps[picked], picked)])];
  }

  /** What there is to change of the step picked. */
  private step(step: Act, n: number): HTMLElement {
    const change = (fields: Fields) => this.changeStep(n, fields);
    const ink = step.do === 'ink';
    const rest: Node[] = [];
    if (!ink && step.do !== 'erase') {
      const names = Object.fromEntries(SHAPES.map((shape) => [shape, NAMES[shape]])) as Record<Shape, string>;
      rest.push(this.pickOf('do', '종류', step.do, names, (shape) => change({ do: shape, ...(shape === 'arrow' ? {} : { from: undefined }) })));
      const { text, nth, area } = step.target!;
      if (area) rest.push(make('div', { className: 'row' }, button('글에 맞추기', () => void this.fit(n))));
      if (text !== undefined) {
        rest.push(this.field('target', '가리키는 글', text, (now) => change({ target: { text: now } })));
        const nthProps = { type: 'number', min: '1' };
        rest.push(this.field('nth', '같은 글 가운데 몇 번째', String(nth ?? ''), (now) => change({ target: put(step.target!, { nth: now ? Number(now) : undefined }) }), nthProps));
      }
    }
    if (step.do !== 'erase') rest.push(this.field('color', '색', ink ? step.color : colorOf(step), (color) => change({ color }), { type: 'color' }));
    if (ink) rest.push(this.field('width', '굵기', String(step.width), (now) => change({ width: Number(now) }), { type: 'number', min: '0.5', max: String(THICKEST), step: '0.5' }));
    const start = (start_ms: number | undefined) => change(ink ? timeStroke(step, { start_ms }) : { start_ms });
    rest.push(this.time('start_ms', '시작', step.start_ms, start, '앞 판서가 끝난 뒤', ink));
    // one there at once was not written at any pace
    if (ink && step.duration_ms) rest.push(this.time('duration_ms', '그리는 시간', step.duration_ms, (duration_ms) => change(timeStroke(step, { duration_ms })), '', true));
    else if (ink) rest.push(make('p', { textContent: '한 번에 나타나는 획이라 그리는 시간을 바꾸지 못합니다' }));
    else if (step.do !== 'erase') rest.push(this.time('duration_ms', '그리는 시간', step.duration_ms, (duration_ms) => change({ duration_ms }), '알맞게'));
    const now = Math.max(0, Math.round(this.host.now() - this.timed.voice));
    rest.push(make('div', { className: 'row' }, button(`지금 시각(${now}ms)에 시작`, () => start(now)), button('판서 지우기', () => this.drop(n))));
    return make('div', { className: 'picked' }, ...rest);
  }

  private fields(): Node[] {
    const { value } = this.past;
    const scenes = scenesOf(value);
    const at = this.scene;
    const fields = scenes[at];
    const text = (each: unknown) => (typeof each === 'string' ? each : '');
    const captions = fields.captions as Fields[] | undefined;
    const caption = (n: number, change: Fields) => this.change({ captions: captions!.with(n, put(captions![n], change)) });
    const lines = (captions ?? []).map((each, n) =>
      make(
        'div',
        { className: 'picked' },
        this.time(`caption-start-${n}`, '시작', each.start_ms, (start_ms) => caption(n, { start_ms }), '', true),
        this.time(`caption-end-${n}`, '끝', each.end_ms, (end_ms) => caption(n, { end_ms }), '', true),
        this.field(`caption-${n}`, `자막 ${n + 1}`, text(each.text), (now) => caption(n, { text: now }), { rows: 2 }),
        make('div', { className: 'row' }, button('자막 지우기', () => this.change({ captions: captions!.length > 1 ? captions!.toSpliced(n, 1) : undefined }))),
      ),
    );
    const from = Number(captions?.at(-1)?.end_ms ?? 0);
    const more = { start_ms: from, end_ms: from + 2000, text: '새 자막' };
    const stale = !this.checking && this.timed.scene.stale;
    return [
      make('h3', { textContent: `장면 ${at + 1} · ${text(fields.id)}` }),
      make('div', { className: 'row' }, button('앞으로', () => this.set(moveScene(value, at, at - 1, this.flow), at - 1), !at), button('뒤로', () => this.set(moveScene(value, at, at + 1, this.flow), at + 1), at === scenes.length - 1), button('장면 지우기', () => this.dropScene(), scenes.length === 1)),
      this.field('chapter', '여기서 시작하는 챕터', text(fields.chapter), (chapter) => this.change({ chapter: chapter.trim() ? chapter : undefined })),
      this.time('lead_ms', '음성 앞에 쉬는 시간', fields.lead_ms, (lead_ms) => this.change({ lead_ms }), '300'),
      this.time('tail_ms', '음성 뒤에 쉬는 시간', fields.tail_ms, (tail_ms) => this.change({ tail_ms }), '600'),
      this.field('text', '대본', text(fields.text), (now) => this.set(putText(value, at, now)), { rows: 5 }),
      ...(stale ? [make('p', { className: 'stale', textContent: '음성 다시 만들기 필요' })] : []),
      make('h3', { textContent: '자막' }),
      ...(captions ? [] : [make('p', { textContent: '자막을 따로 적지 않아 대본 전체를 음성이 나오는 동안 보입니다' })]),
      ...lines,
      make('div', { className: 'row' }, button('자막 더하기', () => this.change({ captions: [...(captions ?? []), more] }))),
    ];
  }

  private dropScene(): void {
    this.picked = null;
    // the one after it takes its place
    const at = this.scene;
    this.set(dropScene(this.past.value, at, this.flow), at === scenesOf(this.past.value).length - 1 ? at - 1 : at);
  }

  private quiz(): Node[] {
    const quiz = scenesOf(this.past.value)[this.scene].quiz as Fields | undefined;
    const on = make('input', { type: 'checkbox', checked: quiz !== undefined });
    on.dataset.key = 'quiz';
    on.addEventListener('change', () => this.change({ quiz: on.checked ? { question: '', choices: ['', ''], answer: 1 } : undefined }));
    const head = [make('h3', { textContent: '멈춤 문제' }), make('label', { className: 'check' }, on, '이 장면에서 문제를 냄')];
    if (!quiz) return head;
    const change = (fields: Fields) => this.change({ quiz: put(quiz, fields) });
    const text = (each: unknown) => (typeof each === 'string' ? each : '');
    const choices = Array.isArray(quiz.choices) ? (quiz.choices as string[]) : [];
    const answer = Number(quiz.answer);
    const drop = (n: number) => change({ choices: choices.toSpliced(n, 1), answer: answer > n + 1 || answer === choices.length ? Math.max(1, answer - 1) : answer });
    return [
      ...head,
      this.field('question', '문제', text(quiz.question), (question) => change({ question }), { rows: 2 }),
      ...choices.map((choice, n) => make('div', { className: 'choice' }, this.field(`choice-${n}`, `보기 ${n + 1}`, text(choice), (now) => change({ choices: choices.with(n, now) })), button('지우기', () => drop(n), choices.length <= 2))),
      make('div', { className: 'row' }, button('보기 더하기', () => change({ choices: [...choices, ''] }), choices.length >= MOST_CHOICES)),
      this.pickOf('answer', '정답', String(answer), Object.fromEntries(choices.map((_, n) => [n + 1, `${n + 1}번`])), (now) => change({ answer: Number(now) })),
      this.field('explain', '설명', text(quiz.explain), (explain) => change({ explain: explain.trim() ? explain : undefined }), { rows: 3 }),
      this.time('think_ms', '영상에서 생각할 시간', quiz.think_ms, (think_ms) => change({ think_ms }), '10000'),
      this.time('answer_ms', '영상에서 정답을 보이는 시간', quiz.answer_ms, (answer_ms) => change({ answer_ms }), '5000'),
    ];
  }
}
