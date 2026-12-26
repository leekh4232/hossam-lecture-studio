// A PDF of a class kept as a lecture whose pages change meanwhile
// (src/pdf/class.ts), with the viewer's engine and without its screen.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import type { Color, PageEdit, Point } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { squaresPdf } from './fixtures.ts';

after(() => engine.close());

const RED: Color = [1, 0, 0];
type Told = { page: number; points: [number, number, number][] };

const view = { doc: 1, page: 0, hasPages: true, sizeOf: () => ({ width: 400, height: 600 }) };
const asked: Record<string, (args: { page: number }) => unknown> = {
  locks: () => engine.locks(),
  pageRefs: () => engine.pageRefs(),
  pageTurns: () => engine.pageTurns(),
  lecture: () => engine.lecture(),
  list: () => engine.list(),
  overlay: ({ page }) => engine.overlay(page),
};
const worker = { request: async (kind: string, _doc: number, args: { page: number }) => asked[kind](args) };
const window = Object.assign(globalThis as object, { hvPages: { view, worker } }) as unknown as Window;
(globalThis as unknown as { window: Window }).window = window;

const places: number[] = [];
const lines: Told[] = [];
const tell = {
  line: (line: Told) => !!lines.push(line),
  gone: () => {},
  place: (page: number) => void places.push(page),
};

/** Begins a class of two pages of 400 by 600 points. */
async function begin(): Promise<void> {
  await import('../src/pdf/class.ts');
  places.length = lines.length = 0;
  view.page = 0;
  assert.ok(engine.open(squaresPdf([{ width: 400, height: 600 }, { width: 400, height: 600 }])).ok);
  await window.hvClass!.begin(tell as never);
}

/** Changes the pages and turns to page `to`, as the viewer does before the new pages are read. */
function edit(change: PageEdit, to: number): void {
  engine.assemble(change);
  window.hvWatch!.edited([], true);
  view.page = to;
  window.hvWatch!.turned();
}

/** Writes a line on page `page` as the viewer shows it. */
function write(page: number, points: Point[]): void {
  window.hvWatch!.wrote(page, { points, raw: points, at: points.map((_, i) => i), color: RED, width: 2, pen: 'pen' }, false);
  engine.change({ op: 'ink', page, strokes: [points], color: RED, width: 2, opacity: 1 });
  window.hvWatch!.edited([page], false);
}

test('a page put in during a class leaves the lecture where it was', async () => {
  await begin();
  edit({ op: 'blank', at: 1 } as PageEdit, 1);
  write(1, [[10, 10], [50, 50]]);
  await window.hvClass!.end();
  assert.deepEqual([places, lines], [[1], []]);
});

test('a line on a page turned during a class lies where it was written', async () => {
  // where the point 100, 60 of the page shows after each turn
  for (const [turns, at] of [[1, [540, 100]], [2, [300, 540]], [3, [60, 300]]] as [number, Point][]) {
    await begin();
    write(0, [[20, 20], [30, 40]]);
    for (let i = 0; i < turns; i++) edit({ op: 'rotate', pages: [0] }, 0);
    write(0, [at, [at[0] + 10, at[1]]]);
    await window.hvClass!.end();
    assert.equal(lines.length, 2, 'the line before the turn is told of once');
    const [x, y] = lines[1].points[0];
    assert.ok(Math.abs(x - 100 / 400) < 0.002 && Math.abs(y - 60 / 600) < 0.002, `${turns}: ${x * 400}, ${y * 600}`);
  }
});
