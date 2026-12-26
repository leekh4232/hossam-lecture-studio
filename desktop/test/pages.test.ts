// What the engine does to pages and what is on them: letters kept apart,
// fields shown on several pages, what a deleted page leaves in the file, and
// notes and text boxes on a turned page or at a page's edge.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import * as mupdf from 'mupdf';
import type { Appended, Color } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { cannotWrite } from '../upstream/pdf-viewer/src/viewer/save.ts';
import { bookletPdf, saved, squaresPdf } from './fixtures.ts';

after(() => engine.close());

const BLACK: Color = [0, 0, 0];
const FIND = { matchCase: false, wholeWord: false };
const widget = (rect: number[], more: object) => ({ Type: 'Annot', Subtype: 'Widget', F: 4, Rect: rect, DA: '(/Helv 12 Tf 0 g)', ...more });
const near = (a: number[], b: number[], by = 0.6) => assert.ok(a.length === b.length && a.every((n, i) => Math.abs(n - b[i]) < by), `${a} is not ${b}`);

/** `bytes` with what `change` does to it. */
function remade(bytes: Uint8Array<ArrayBuffer>, change: (doc: mupdf.PDFDocument) => void): Uint8Array<ArrayBuffer> {
  const doc = new mupdf.PDFDocument(bytes);
  try {
    change(doc);
    return saved(doc);
  } finally {
    doc.destroy();
  }
}

test('Hangul kept apart in its letters is found as syllables', () => {
  // A to F stand for the letters of 한글, as a PDF made on a Mac has them
  const map = ['1112', '1161', '11AB', '1100', '1173', '11AF'].map((code, i) => `<${(0x41 + i).toString(16)}> <${code}>`).join('\n');
  const file = remade(squaresPdf(), (doc) => {
    const cmap = doc.addStream(`/CIDInit /ProcSet findresource begin 12 dict begin begincmap /CMapName /X def /CMapType 2 def\n1 begincodespacerange <00> <ff> endcodespacerange\n6 beginbfchar\n${map}\nendbfchar\nendcmap end end`, {});
    const font = doc.addObject({ Type: 'Font', Subtype: 'Type1', BaseFont: 'Helvetica', Encoding: 'WinAnsiEncoding', ToUnicode: cmap });
    const page = doc.findPage(0);
    page.put('Resources', { Font: { F1: font } });
    page.put('Contents', doc.addStream('BT /F1 24 Tf 72 700 Td (ABCDEF) Tj ET', {}));
  });
  assert.ok(engine.open(file).ok);
  assert.equal(engine.pageText(0).trim(), '한글');
  for (const needle of ['한글', '한글'.normalize('NFD')]) assert.equal(engine.find(0, needle, FIND).length, 1);
  assert.equal(engine.textPlaces(0, '한글').length, 1);
});

test('a field on several pages shows one value on all, in one step', () => {
  const file = remade(bookletPdf(3), (doc) => {
    const name = doc.addObject({ FT: 'Tx', T: '(name)', DA: '(/Helv 12 Tf 0 g)' });
    const boxes = [0, 2].map((i) => {
      const box = doc.addObject(widget([20, 20, 200, 50], { Parent: name, P: doc.findPage(i) }));
      doc.findPage(i).put('Annots', [box]);
      return box;
    });
    name.put('Kids', boxes);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [name], DA: '(/Helv 12 Tf 0 g)' });
  });
  assert.ok(engine.open(file).ok);
  const values = () => [0, 2].map((i) => engine.overlay(i).fields[0].value);
  const drawn = () => engine.find(2, 'Hong', FIND).length;
  assert.deepEqual(values(), ['', '']);
  const { pages } = engine.change({ op: 'field', page: 0, ref: engine.overlay(0).fields[0].ref, value: 'Hong' });
  assert.deepEqual([...pages].sort(), [0, 2]);
  assert.deepEqual(values(), ['Hong', 'Hong']);
  assert.deepEqual([...engine.undo(false).pages].sort(), [0, 2]);
  assert.deepEqual(values(), ['', '']);
  assert.equal(drawn(), 0);
});

test('a list keeps in the file what the option chosen stands for', () => {
  const file = remade(bookletPdf(1), (doc) => {
    const list = doc.addObject(widget([20, 20, 200, 50], { FT: 'Ch', Ff: mupdf.PDFWidget.CH_FIELD_IS_COMBO, T: '(land)', Opt: [['(KR)', '(Korea)'], ['(US)', '(America)']] }));
    doc.findPage(0).put('Annots', [list]);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [list], DA: '(/Helv 12 Tf 0 g)' });
  });
  assert.ok(engine.open(file).ok);
  const [field] = engine.overlay(0).fields;
  assert.deepEqual(field.options, ['Korea', 'America']);
  engine.change({ op: 'field', page: 0, ref: field.ref, value: 'America' });
  const bytes = engine.save(null, false) as Uint8Array<ArrayBuffer>;
  const doc = new mupdf.PDFDocument(bytes.slice());
  assert.equal(doc.getTrailer().get('Root', 'AcroForm', 'Fields', 0, 'V').asString(), 'US');
  doc.destroy();
  assert.ok(engine.open(bytes).ok);
  assert.equal(engine.overlay(0).fields[0].value, 'America');
});

test('what a deleted page or note had is not left in the file saved over', () => {
  const streams = (bytes: Uint8Array<ArrayBuffer>) => {
    const doc = new mupdf.PDFDocument(bytes.slice());
    const all = Array.from({ length: doc.countObjects() }, (_, i) => doc.newIndirect(i)).map((obj) => (obj.isStream() ? obj.readStream().asString() : obj.isDictionary() ? obj.toString() : ''));
    doc.destroy();
    return all.join('\n');
  };
  const file = remade(squaresPdf([{ width: 300, height: 300 }, { width: 300, height: 300 }]), () => {});
  assert.ok(streams(file).includes('Page 2'));
  assert.ok(engine.open(file.slice()).ok);
  engine.assemble({ op: 'delete', pages: [1] });
  const cut = engine.save(null, false, true);
  assert.ok(cut instanceof Uint8Array, 'the whole file anew');
  assert.ok(!streams(cut).includes('Page 2'));

  // taken back, it is only what changed again
  assert.ok(engine.open(file.slice()).ok);
  engine.assemble({ op: 'delete', pages: [1] });
  engine.undo(false);
  // a note the file never had leaves nothing either
  const { ref } = engine.change({ op: 'note', page: 0, at: [50, 50], color: BLACK, contents: 'secret' });
  engine.change({ op: 'delete', page: 0, ref: ref! });
  engine.change({ op: 'note', page: 0, at: [50, 50], color: BLACK, contents: 'kept' });
  const { keep, tail } = engine.save(null, false, true) as Appended;
  assert.equal(keep, file.byteLength);
  // one that is in the file does
  engine.commit(tail.buffer);
  engine.change({ op: 'delete', page: 0, ref: engine.overlay(0).annots[0].ref });
  const without = engine.save(null, false, true);
  assert.ok(without instanceof Uint8Array && !streams(without).includes('kept'));
});

test('a note on a turned page lies where it was put', () => {
  for (const rotate of [0, 90, 180, 270] as const) {
    assert.ok(engine.open(squaresPdf([{ width: 400, height: 600, rotate }])).ok);
    engine.change({ op: 'note', page: 0, at: [100, 120], color: BLACK, contents: 'x' });
    near(engine.overlay(0).annots[0].rect.slice(0, 2), [100, 120]);
  }
});

test('a text box turned with its page grows the way its text runs', () => {
  assert.ok(engine.open(squaresPdf([{ width: 400, height: 600 }])).ok);
  const { ref } = engine.change({ op: 'text', page: 0, rect: [50, 150, 200, 170], color: BLACK, size: 12, contents: 'one line' });
  engine.assemble({ op: 'rotate', pages: [0] });
  assert.deepEqual(engine.pageTurns(), [1]);
  const box = () => engine.overlay(0).annots[0].rect;
  const was = box();
  // the editor closed without a change is no step
  const { undo } = engine.history();
  engine.change({ op: 'contents', page: 0, ref: ref!, contents: 'one line', rect: [0, 0, 5, 5] });
  assert.deepEqual([box(), engine.history().undo], [was, undo]);
  engine.change({ op: 'contents', page: 0, ref: ref!, contents: 'one\ntwo\nthree\nfour', rect: [0, 0, 5, 5] });
  const now = box();
  // text that ran down the page before runs to the left now
  near([now[1], now[2]], [was[1], was[2]]);
  assert.ok(now[2] - now[0] > 40 && now[3] - now[1] <= was[3] - was[1] + 1, `${was} to ${now}`);
});

test('a text box breaks a line too long for the page at its edge', () => {
  assert.ok(engine.open(squaresPdf([{ width: 400, height: 600 }])).ok);
  engine.change({ op: 'text', page: 0, rect: [250, 100, 900, 116], color: BLACK, size: 12, contents: 'a line that goes on and on past the edge of the page it is on' });
  const [x0, y0, x1, y1] = engine.overlay(0).annots[0].rect;
  near([x0, y0], [250, 100], 1);
  assert.ok(x1 <= 401 && y1 - y0 > 28, `${[x0, y0, x1, y1]}`);
});

test('a write that failed says why', () => {
  assert.match(cannotWrite('a.pdf', 'No space left on device (os error 28)'), /남은 자리/);
  assert.match(cannotWrite('a.pdf', 'Access is denied. (os error 5)'), /권한/);
  assert.match(cannotWrite('a.pdf', 'the file is read-only'), /읽기 전용/);
  assert.match(cannotWrite('a.pdf', 'No such file or directory (os error 2)'), /폴더가 없습니다/);
  assert.doesNotMatch(cannotWrite('a.pdf', 'something else'), /권한|자리/);
});
