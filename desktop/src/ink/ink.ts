// Pen markup over a page that is not a PDF (DESIGN 「md·Slidev 판서」): md,
// notebooks, HTML and Slidev decks. The tools are those of the PDF viewer's
// strip, as far as a drawing of lines goes: pen, marker, eraser (whole
// lines or the part passed over), the colors of 환경 설정, widths and
// opacities, undo and redo, and the keys of 「단축키」. Lines are smoothed
// and erased by the PDF viewer's own code (shared/ink.ts).
//
// Where a line is kept is up to the page (`Space`): an md page keeps it by the
// block it was drawn on, so it follows the text when the text flows again.
import type { Point } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { erase, smooth } from '../../upstream/pdf-viewer/src/shared/ink.ts';
import { lineTo, pathData } from '../export/layout.ts';
import { DEFAULTS, loadSettings, type Settings } from '../../upstream/pdf-viewer/src/shared/settings.ts';

export type Tool = 'view' | 'pen' | 'marker' | 'eraser';
export type PenTool = Exclude<Tool, 'view'>;

/** A line: its look, where it is kept (`at`, the page's), and its points there. */
export type Stroke = { tool: 'pen' | 'marker'; color: string; width: number; opacity: number; at: unknown; points: Point[] };

/** Where the lines of a page are, as the page has it. */
export interface Space {
  /** Where a line begun at the layer's point `p` is kept, or null where none can be drawn. */
  anchor(p: Point): unknown;
  /** How a line kept at `at` is placed on the layer now: layer x = x + px·sx, y = y + py·sy, width × w; null to hide it. */
  place(at: unknown): { x: number; y: number; sx: number; sy: number; w: number } | null;
}

/** The pens as the PDF viewer has them (upstream markup.ts PENS): their names, widths, opacities and the values often picked. */
export const PENS: Record<PenTool, { name: string; width: number; opacity: number; range: [number, number, number]; widths: number[]; opacities: number[] }> = {
  pen: { name: '펜', width: 2, opacity: 1, range: [0.5, 8, 0.5], widths: [1, 2, 4, 6], opacities: [25, 50, 75, 100] },
  marker: { name: '형광펜', width: 12, opacity: 0.35, range: [4, 24, 1], widths: [8, 12, 16, 20], opacities: [20, 35, 50, 75] },
  eraser: { name: '지우개', width: 12, opacity: 1, range: [4, 40, 1], widths: [8, 12, 20, 32], opacities: [] },
};
const NS = 'http://www.w3.org/2000/svg';

/**
 * The markup of one page: an SVG layer in `host` (positioned, it scrolls with
 * what the lines are on). The lines live as long as the page: nothing keeps
 * them. The toolbar (toolbar.ts) shows the tools and is told of each change
 * (`onChange`).
 */
export class Ink {
  readonly layer: SVGSVGElement;
  tool: Tool = 'view';
  strokes: Stroke[] = [];
  /** The color picked in each pen's list, and each pen's width and opacity. */
  readonly colors = { pen: 0, marker: 0 };
  readonly pens = Object.fromEntries(Object.entries(PENS).map(([tool, { width, opacity }]) => [tool, { width, opacity }])) as Record<PenTool, { width: number; opacity: number }>;
  /** The eraser takes the part of a line it passes over, or the whole line. */
  part = false;
  settings: Settings = DEFAULTS;
  onChange = () => {};
  /** Hears of a line written, with its points as the pen went and their times, and then of every change of the lines, while a class is kept (html/class.ts). */
  watch: { wrote(stroke: Stroke, raw: Point[], at: number[]): void; changed(): void } | null = null;
  /** What the AI draws goes in here, under the lines, drawn again and cleared with them (drawing.ts). */
  readonly under = document.createElementNS(NS, 'g');
  drawing: { draw(): void; clear(): void } | null = null;
  private undone: Stroke[][] = [];
  private done: Stroke[][] = [];

  readonly host: HTMLElement;
  readonly space: Space;

  constructor(host: HTMLElement, space: Space) {
    this.host = host;
    this.space = space;
    this.layer = document.createElementNS(NS, 'svg');
    this.layer.classList.add('hv-ink');
    host.append(this.layer);
    document.head.append(Object.assign(document.createElement('style'), { textContent: CSS }));
    this.layer.addEventListener('pointerdown', (event) => this.down(event));
    document.addEventListener('keydown', (event) => this.key(event));
    const read = () =>
      void loadSettings().then((settings) => {
        this.settings = settings;
        this.onChange();
      });
    read();
    // as 환경 설정 closes, and as the PDF viewer does (upstream main.ts)
    document.addEventListener('visibilitychange', () => !document.hidden && read());
  }

  get canUndo(): boolean {
    return this.done.length > 0;
  }

  get canRedo(): boolean {
    return this.undone.length > 0;
  }

  use(tool: Tool): void {
    this.tool = tool;
    this.layer.classList.toggle('drawing', tool !== 'view');
    this.onChange();
  }

  /** The colors of a pen's list, those of 환경 설정. */
  list(tool: 'pen' | 'marker'): string[] {
    return tool === 'marker' ? this.settings.markerColors : this.settings.penColors;
  }

  setColor(index: number): void {
    if (this.tool === 'pen' || this.tool === 'marker') this.colors[this.tool] = index;
    this.onChange();
  }

  /** The width, or the opacity in percent, of the pen in use. */
  setPen(name: string, value: number): void {
    if (this.tool === 'view') return;
    if (name === 'width') this.pens[this.tool].width = value;
    else this.pens[this.tool].opacity = value / 100;
    this.onChange();
  }

  setPart(part: boolean): void {
    this.part = part;
    this.onChange();
  }

  undo(): void {
    const before = this.done.pop();
    if (!before) return;
    this.undone.push(this.strokes);
    this.set(before);
  }

  redo(): void {
    const after = this.undone.pop();
    if (!after) return;
    this.done.push(this.strokes);
    this.set(after);
  }

  /** 판서 모두 지우기(C): every line of the document, hidden ones too, one step to undo. */
  clear(): void {
    this.drawing?.clear();
    if (this.strokes.length) this.change([]);
  }

  /** Every line gone with nothing to undo, as a deck goes to another slide (DESIGN 「Slidev 쪽 넘김」). */
  reset(): void {
    this.drawing?.clear();
    this.done = [];
    this.undone = [];
    this.set([]);
  }

  /** Draws every line where it is now; the page calls it when what they are on moved. */
  draw(): void {
    // the layer itself is not to keep the page as large as it was
    for (const side of ['width', 'height']) this.layer.setAttribute(side, '0');
    const box = this.host.getBoundingClientRect();
    this.layer.setAttribute('width', String(this.host.scrollWidth || box.width));
    this.layer.setAttribute('height', String(this.host.scrollHeight || box.height));
    this.layer.replaceChildren(this.under, ...this.strokes.flatMap((stroke) => this.pathOf(stroke) ?? []));
    this.drawing?.draw();
  }

  // ---------- lines ----------

  private change(strokes: Stroke[]): void {
    this.done.push(this.strokes);
    this.undone = [];
    this.set(strokes);
  }

  private set(strokes: Stroke[]): void {
    this.strokes = strokes;
    this.draw();
    this.onChange();
    this.watch?.changed();
  }

  /** The line's points on the layer, or null when its place is not shown. */
  private onLayer(stroke: Stroke): { points: Point[]; w: number } | null {
    const at = this.space.place(stroke.at);
    if (!at) return null;
    return { points: stroke.points.map(([x, y]) => [at.x + x * at.sx, at.y + y * at.sy]), w: stroke.width * at.w };
  }

  private pathOf(stroke: Stroke): SVGPathElement | null {
    const shown = this.onLayer(stroke);
    return shown && line(shown.points, stroke, shown.w);
  }

  /** A pointer event's point on the layer; the moves of one event pass one `box`, so the layer is measured once for them. */
  private point(event: PointerEvent, box = this.layer.getBoundingClientRect()): Point {
    return [event.clientX - box.left, event.clientY - box.top];
  }

  private color(tool: 'pen' | 'marker'): string {
    const list = this.list(tool);
    return list[Math.min(this.colors[tool], list.length - 1)] ?? '#1d1d1f';
  }

  /** The pointer of the press being followed, none while there is no press. */
  private pressed: number | null = null;
  /** What that pointer is, as an event names it, and what drops the press. */
  private pressedBy = '';
  private letGo = () => {};

  private down(event: PointerEvent): void {
    if (this.tool === 'view' || event.button !== 0) return;
    event.preventDefault();
    if (this.pressed !== null) {
      // a palm that touches the page while the pen draws does nothing, and one there before the pen gives way to it
      if (event.pointerType !== 'pen' || this.pressedBy !== 'touch') return;
      this.letGo();
    }
    this.pressed = event.pointerId;
    this.pressedBy = event.pointerType;
    this.layer.setPointerCapture(event.pointerId);
    const points: Point[] = [this.point(event)];
    const times = [event.timeStamp];
    const eraser = this.tool === 'eraser';
    const tool = this.tool as 'pen' | 'marker';
    const look = eraser ? null : { tool, color: this.color(tool), ...this.pens[tool] };
    const live = look && line(points, { ...look, at: null }, look.width);
    if (live) this.layer.append(live);
    const move = (e: PointerEvent) => {
      if (e.pointerId !== this.pressed) return;
      // a list with no events, as a synthetic event gives, stands for the event itself
      const coalesced = e.getCoalescedEvents?.() ?? [];
      const box = this.layer.getBoundingClientRect();
      const moves = coalesced.length ? coalesced : [e];
      const added = moves.map((c) => this.point(c, box));
      points.push(...added);
      times.push(...moves.map((c) => c.timeStamp));
      // the line being drawn grows by its new moves, not written out again from the start at every move
      if (live) live.setAttribute('d', live.getAttribute('d') + lineTo(added));
      else this.rub(points.slice(-1 - added.length));
    };
    const up = (e: PointerEvent) => {
      if (e.pointerId !== this.pressed) return;
      this.letGo();
      if (look) this.add(look, points, times);
    };
    this.letGo = () => {
      this.pressed = this.rubbing = null;
      this.layer.removeEventListener('pointermove', move);
      this.layer.removeEventListener('pointerup', up);
      this.layer.removeEventListener('pointercancel', up);
      live?.remove();
    };
    this.layer.addEventListener('pointermove', move);
    this.layer.addEventListener('pointerup', up);
    this.layer.addEventListener('pointercancel', up);
    if (eraser) this.rub(points);
  }

  /** A new line from the points drawn on the layer, kept where it began. */
  private add(look: Omit<Stroke, 'at' | 'points'>, points: Point[], times: number[]): void {
    const at = this.space.anchor(points[0]);
    const place = at === null ? null : this.space.place(at);
    if (!place) return this.draw();
    const smoothed = points.length > 2 ? smooth(points, 1.5) : points;
    const kept: Point[] = smoothed.map(([x, y]) => [(x - place.x) / place.sx, (y - place.y) / place.sy]);
    const stroke = { ...look, width: look.width / place.w, at, points: kept };
    this.watch?.wrote(stroke, points, times);
    this.change([...this.strokes, stroke]);
  }

  /** The lines before the eraser went down, so one sweep is one undo step. */
  private rubbing: Stroke[] | null = null;

  private rub(path: Point[]): void {
    const reach = this.pens.eraser.width / 2;
    let touched = false;
    const left = this.strokes.flatMap((stroke) => {
      const shown = this.onLayer(stroke);
      const rest = shown && erase([shown.points], path, reach + shown.w / 2, this.part);
      if (!rest) return [stroke];
      touched = true;
      const at = this.space.place(stroke.at)!;
      return rest.map((points) => ({ ...stroke, points: points.map(([x, y]): Point => [(x - at.x) / at.sx, (y - at.y) / at.sy]) }));
    });
    if (!touched) return;
    if (!this.rubbing) {
      this.rubbing = this.strokes;
      this.done.push(this.strokes);
      this.undone = [];
    }
    this.set(left);
  }

  // ---------- keys ----------

  /** The keys of 「단축키」 for the tools and colors, as the PDF viewer takes them. */
  private key(event: KeyboardEvent): void {
    if (event.metaKey || event.ctrlKey || event.altKey || event.shiftKey || event.defaultPrevented || window.hvTakes?.(event)) return;
    if ((event.target as Element).closest?.('input, textarea, select, [contenteditable]')) return;
    if (this.press(event.code)) event.preventDefault();
  }

  /** Does what key `code` stands for in 「단축키」; false when it stands for nothing here. A page in a frame of its own passes its keys here (html/entry.ts). */
  press(code: string): boolean {
    const action = Object.entries(this.settings.shortcuts).find(([, keys]) => keys.includes(code))?.[0];
    if (!action) return false;
    if (action === 'pen' || action === 'marker' || action === 'eraser' || action === 'view') {
      // Esc in view mode stays the page's (menus, the text marks)
      if (action === 'view' && this.tool === 'view') return false;
      this.use(action);
    } else if (action === 'clear') {
      this.clear();
    } else if (action.startsWith('color') && (this.tool === 'pen' || this.tool === 'marker')) {
      const i = Number(action.slice(5)) - 1;
      if (i >= this.list(this.tool).length) return false;
      this.setColor(i);
    } else return false;
    return true;
  }
}

function line(points: Point[], stroke: Omit<Stroke, 'points'>, width: number): SVGPathElement {
  const path = document.createElementNS(NS, 'path');
  path.setAttribute('d', pathData(points));
  path.setAttribute('stroke', stroke.color);
  path.setAttribute('stroke-width', String(width));
  path.setAttribute('stroke-opacity', String(stroke.opacity));
  if (stroke.tool === 'marker') path.classList.add('marker');
  return path;
}

const CSS = `
.hv-ink{position:absolute;left:0;top:0;pointer-events:none;overflow:visible;z-index:5}
.hv-ink.drawing{pointer-events:auto;touch-action:none;cursor:crosshair}
.hv-ink path{fill:none;stroke-linecap:round;stroke-linejoin:round}
.hv-ink path.marker{mix-blend-mode:multiply}
`;
