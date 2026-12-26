// A drawing of the Android app's pens changed here (PC판, DESIGN 「Android의
// 펜」): what is left keeps its texture and how it was pressed, drawn as the
// app draws it. The numbers of the first two tests are of the app's own code
// (android/core/model), run with the same line.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import * as mupdf from 'mupdf';
import type { Color, Point } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import { erase } from '../upstream/pdf-viewer/src/shared/ink.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { draw, GRAINS, NIBS, outline, weave } from '../upstream/pdf-viewer/src/worker/pens.ts';
import { bookletPdf, saved } from './fixtures.ts';

after(() => engine.close());

const hash = (bytes: Uint8Array) => bytes.reduce((sum, v) => (sum * 31 + v) % 1000000007, 7);
const LINE = Array.from({ length: 41 }, (_, i): [number, number, number, number] => [20 + i * 7, 60 + 25 * Math.sin(i / 5), 0.2 + i / 60, i > 25 ? 58 : 10]);

test('연필 and 크레용 are drawn as Android draws them', () => {
  const papers = { pencil: [215467051, 407588215], crayon: [963582997, 14442525] };
  for (const [name, [small, large]] of Object.entries(papers)) {
    assert.equal(hash(weave(GRAINS[name].paper, 367)), small);
    assert.equal(hash(weave(GRAINS[name].paper, 512)), large);
  }
  const masks = draw(GRAINS.pencil, LINE, { color: [0, 0, 0], width: 2.5, opacity: 0.6 });
  assert.deepEqual(
    masks.map(({ left, top, width, height, alpha }) => [left, top, width, height, hash(alpha)]),
    [[74, 234, 138, 92, 962654476], [204, 270, 264, 76, 246325318], [460, 134, 264, 152, 50528734], [716, 133, 264, 137, 988038393], [972, 232, 246, 124, 429473567]],
  );
});

test('만년필 is thin along its slant and thick across it, and breaks at a sharp turn', () => {
  const across = (to: Point, by: (p: Point) => number) => {
    const at = outline(NIBS.fountain, [[0, to[1] < 0 ? 100 : 0, 0.5, 0], [100, to[1] < 0 ? 0 : 100, 0.5, 0]], 4).flat().map(by);
    return Math.max(...at) - Math.min(...at);
  };
  assert.ok(across([1, 1], ([x, y]) => x - y) > 2 * across([1, -1], ([x, y]) => x + y));
  assert.equal(outline(NIBS.fountain, [...LINE, [250, 20, 0.5, 0], [250, 90, 0.5, 0]], 3).length, 7);
});

const GRAY: Color = [0.24, 0.25, 0.27];
const RED: Color = [1, 0, 0];
/** Three lines across, one under another, each pressed harder than the one before it. */
const LINES = [100, 140, 180].map((y) => Array.from({ length: 9 }, (_, i): Point => [100 + i * 20, y]));

/** A page with one drawing as Android saves it, of the pen `kind`. */
function written(kind: string): void {
  const doc = new mupdf.PDFDocument(bookletPdf(1));
  const page = doc.loadPage(0);
  const annot = page.createAnnotation('Ink');
  annot.setInkList(LINES);
  annot.setColor(GRAY);
  annot.setBorderWidth(3);
  annot.update();
  const pen = doc.newDictionary();
  pen.put('Kind', doc.newName(kind));
  const strokes = pen.put('Strokes', doc.newArray());
  LINES.forEach((line, i) => strokes.push(doc.newDictionary()).put('D', doc.newByteString(new Uint8Array(line.flatMap(() => [30 + i * 20, 5])))));
  annot.getObject().put('HPVPen', pen);
  engine.open(saved(doc));
  doc.destroy();
  // drawn whole once: the color it has
  engine.change({ op: 'color', page: 0, ref: ref(), color: GRAY });
}
const ref = () => engine.overlay(0).annots[0].ref;

type Look = { lines: number[]; pressed: number[][]; pictures: number[][]; drawn: string; dark: number; red: number };
/** The drawing as the saved file has it. */
function look(): Look {
  const doc = new mupdf.PDFDocument(engine.save(null, false) as Uint8Array<ArrayBuffer>);
  try {
    const page = doc.loadPage(0);
    const annot = page.getAnnotations()[0];
    const obj = annot.getObject();
    const strokes: mupdf.PDFObject[] = [];
    obj.get('HPVPen', 'Strokes').forEach((stroke) => strokes.push(stroke));
    const pixmap = annot.toPixmap(mupdf.Matrix.identity, mupdf.ColorSpace.DeviceRGB, false);
    const pixels = pixmap.getPixels();
    let [dark, red] = [0, 0];
    for (let i = 0; i < pixels.length; i += 3) {
      if (pixels[i + 1] < 160) dark++;
      if (pixels[i] > 230 && pixels[i + 1] < 160) red++;
    }
    return {
      lines: annot.getInkList().map((line) => line.length),
      pressed: strokes.map((stroke) => [...stroke.get('D').asByteString()]),
      pictures: strokes.map((stroke) => Array.from({ length: stroke.get('P').length || 0 }, (_, i) => hash(stroke.get('P', i, 'SMask').readStream().asUint8Array()))),
      drawn: obj.get('AP', 'N').readStream().asString(),
      dark,
      red,
    };
  } finally {
    doc.destroy();
  }
}

for (const kind of ['pencil', 'crayon', 'fountain']) {
  test(`${kind}: a line erased leaves the others as they were`, () => {
    written(kind);
    const before = look();
    assert.ok(before.drawn.startsWith('%HPVPen\n') && before.dark > 100, `${before.dark}`);
    engine.change({ op: 'erase', page: 0, path: [[150, 140]], radius: 3, part: false });
    const now = look();
    assert.ok(now.drawn.startsWith('%HPVPen\n'));
    assert.deepEqual(now.lines, [9, 9]);
    assert.deepEqual(now.pressed, [before.pressed[0], before.pressed[2]]);
    assert.deepEqual(now.pictures, [before.pictures[0], before.pictures[2]]);
    engine.undo(false);
    assert.deepEqual(look(), before);
  });

  test(`${kind}: a line cut in two, moved, turned, wider and in another color is drawn with its pen`, () => {
    written(kind);
    engine.change({ op: 'erase', page: 0, path: [[170, 140]], radius: 5, part: true });
    const cut = look();
    assert.equal(cut.lines.length, 4);
    // both pieces pressed as the line was
    cut.pressed.forEach((feel, i) => assert.equal(feel.length, cut.lines[i] * 2));
    assert.deepEqual([...new Set(cut.pressed[1].concat(cut.pressed[2]))].sort(), [5, 50]);
    const [x0, y0, x1, y1] = engine.overlay(0).annots[0].rect;
    engine.change({ op: 'move', page: 0, ref: ref(), rect: [x0 + 50, y0 + 50, x1 + 50, y1 + 50] });
    assert.deepEqual(look().pressed, cut.pressed);
    engine.change({ op: 'turn', page: 0, ref: ref(), angle: 30 });
    const thin = look();
    engine.change({ op: 'width', page: 0, ref: ref(), width: 6 });
    const wide = look();
    assert.ok(thin.dark && wide.dark > thin.dark * 1.3, `${thin.dark} ${wide.dark}`);
    engine.change({ op: 'color', page: 0, ref: ref(), color: RED });
    const red = look();
    assert.ok(red.red > 100 && red.drawn.startsWith('%HPVPen\n'), `${red.red}`);
    assert.deepEqual(red.pictures, wide.pictures);
  });
}

test('a drawing of a pen that is a plain line, or of none, is drawn by mupdf', () => {
  written('sign');
  engine.change({ op: 'erase', page: 0, path: [[150, 140]], radius: 3, part: false });
  assert.ok(!look().drawn.includes('HPVPen'));
});

test('a straight line cut elsewhere keeps how it was pressed, and an eraser reaches it where the pen was wide', () => {
  const at = (x: number, pressure: number) => [x, 0, pressure, 0] as unknown as Point;
  const line = [at(0, 0.2), at(50, 1), at(100, 0.2), at(150, 0.2)];
  const [left] = erase([line], [[140, 0]], 3, true)!;
  assert.deepEqual(left.slice(0, 3), line.slice(0, 3));
  const half = (p: Point) => (p as unknown as number[])[2] * 4;
  assert.equal(erase([line], [[110, 5]], 3, false, half), null);
  assert.deepEqual(erase([line], [[50, 5]], 3, false, half), []);
});

for (const kind of ['pencil', 'crayon']) {
  test(`${kind}: on a page turned since, a line in another color stays where it was`, () => {
    written(kind);
    const box = () => {
      const doc = new mupdf.PDFDocument(engine.save(null, false) as Uint8Array<ArrayBuffer>);
      const rect = doc.loadPage(0).getAnnotations()[0].getObject().get('Rect');
      const [x0, y0, x1, y1] = [0, 1, 2, 3].map((i) => rect.get(i).asNumber());
      doc.destroy();
      return [Math.min(x0, x1), Math.min(y0, y1), Math.max(x0, x1), Math.max(y0, y1)];
    };
    const near = (a: number[], b: number[]) => assert.ok(a.every((v, i) => Math.abs(v - b[i]) < 3), `${a} ${b}`);
    const before = box();
    const first = look();
    engine.change({ op: 'color', page: 0, ref: ref(), color: RED });
    // not turned: the pictures stay
    assert.deepEqual(look().pictures, first.pictures);
    engine.assemble({ op: 'rotate', pages: [0] });
    engine.change({ op: 'color', page: 0, ref: ref(), color: GRAY });
    near(box(), before);
    assert.ok(look().dark > first.dark * 0.7);
  });
}
