// The eraser takes highlights too (PC판, DESIGN 「지우개」): whole, or the
// characters it passes over, one sweep one step to undo, and gone from the
// saved file; other marks and the highlights 판서 지우기 (C) leaves stay.
import assert from 'node:assert/strict';
import { after, beforeEach, test } from 'node:test';
import * as mupdf from 'mupdf';
import type { Change, Color, MarkKind, Point, Rect } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { bookletPdf, saved, squaresPdf } from './fixtures.ts';

after(() => engine.close());

const YELLOW: Color = [1, 0.84, 0.04];
/** The box of `text` where it first stands on the page. */
const word = (text: string): Rect => engine.find(0, text, { matchCase: false, wholeWord: false })[0].rect;
const mark = (rects: Rect[], kind: MarkKind = 'Highlight') => engine.change({ op: 'mark', page: 0, kind, rects, color: YELLOW });
const middle = ([x0, y0, x1, y1]: Rect): Point => [(x0 + x1) / 2, (y0 + y1) / 2];
const rub = (path: Point[], more: Partial<Extract<Change, { op: 'erase' }>> = {}) => engine.change({ op: 'erase', page: 0, path, radius: 1, part: false, ...more });
const annots = () => engine.overlay(0).annots;
const kinds = () => annots().map(({ kind }) => kind);
const steps = () => engine.unsaved().steps!.length;

beforeEach(() => void engine.open(bookletPdf(1)));

/** A line with several words, and three of them in order. */
const LINE = 'balcony is enough to start';

test('a whole highlight goes when touched, one undo brings it back, and it is gone from the saved file', () => {
  const line = word(LINE);
  mark([line]);
  mark([word('sunlight')]);
  rub([middle(line)]);
  assert.equal(annots().length, 1);
  engine.undo(false);
  assert.equal(annots().length, 2);
  engine.undo(true);
  engine.open((engine.save(null, false) as Uint8Array<ArrayBuffer>).slice());
  assert.deepEqual(kinds(), ['Highlight']);
});

test('one sweep over several highlights and a drawing is one step', () => {
  const [a, b] = [word('balcony'), word('sunlight')];
  mark([a]);
  mark([b]);
  engine.change({ op: 'ink', page: 0, strokes: [[middle(a), middle(b)]], color: YELLOW, width: 12, opacity: 0.35 });
  const before = steps();
  rub([middle(a), middle(b)]);
  assert.deepEqual(kinds(), []);
  assert.equal(steps(), before + 1);
  engine.undo(false);
  assert.equal(annots().length, 3);
});

test('the part passed over takes whole characters and leaves the rest marked, also after a save', () => {
  const [line, gone] = [word(LINE), word('enough')];
  mark([line]);
  rub([[gone[0] + 1, middle(gone)[1]], [gone[2] - 1, middle(gone)[1]]], { part: true, radius: 0.5 });
  const check = () => {
    const [left, right, ...others] = annots()[0].areas;
    assert.equal(others.length, 0);
    assert.ok(Math.abs(left[0] - line[0]) < 0.1 && Math.abs(right[2] - line[2]) < 0.1, 'the ends stay');
    assert.ok(left[2] <= gone[0] + 0.1 && right[0] >= gone[2] - 0.1, 'nothing of the word is left');
    assert.ok(gone[0] - left[2] < 5 && right[0] - gone[2] < 5, 'only the word is gone');
  };
  check();
  engine.open((engine.save(null, false) as Uint8Array<ArrayBuffer>).slice());
  check();
  rub([[line[0], middle(line)[1]], [line[2], middle(line)[1]]], { part: true, radius: 2 });
  assert.deepEqual(kinds(), []);
});

test('a mark over no text goes by the piece', () => {
  engine.open(squaresPdf());
  mark([[100, 400, 300, 412]]);
  rub([[200, 406]], { part: true, radius: 10 });
  const [left, right] = annots()[0].areas;
  assert.ok(left[2] > 185 && left[2] <= 191 && right[0] < 215 && right[0] >= 209, `${left} ${right}`);
});

test('other marks, a highlight not touched and one locked stay', () => {
  const line = word(LINE);
  mark([line], 'Underline');
  mark([line], 'StrikeOut');
  mark([word('sunlight')]);
  const before = steps();
  rub([middle(line)]);
  assert.equal(annots().length, 3);
  assert.equal(steps(), before);

  engine.open(bookletPdf(1));
  mark([line]);
  const doc = new mupdf.PDFDocument(engine.save(null, false) as Uint8Array<ArrayBuffer>);
  const page = doc.loadPage(0);
  page.getAnnotations()[0].setFlags(mupdf.PDFAnnotation.IS_LOCKED);
  engine.open(saved(doc));
  doc.destroy();
  rub([middle(line)]);
  assert.deepEqual(kinds(), ['Highlight']);
});

test('판서 지우기 leaves the highlights', () => {
  mark([word(LINE)]);
  engine.change({ op: 'ink', page: 0, strokes: [[[100, 100], [200, 120]]], color: YELLOW, width: 2, opacity: 1 });
  rub([[0, 0], [1, 1]], { radius: 1e9, drawn: true });
  assert.deepEqual(kinds(), ['Highlight']);
});
