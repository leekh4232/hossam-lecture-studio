// What the engine does to pages and what is on them: letters kept apart,
// fields shown on several pages, what a deleted page leaves in the file, and
// notes and text boxes on a turned page or at a page's edge.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, test } from 'node:test';
import * as mupdf from 'mupdf';
import type { Appended, Color } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { cannotWrite } from '../upstream/pdf-viewer/src/viewer/save.ts';
import { bookletPdf, formPdf, saved, squaresPdf } from './fixtures.ts';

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

test('a drag in the space between two lines selects the line it is by', () => {
  assert.ok(engine.open(bookletPdf(1)).ok);
  const text = (y: number, to = y) => engine.select(0, [80, y], [320, to], 'chars');
  const [first, second] = [text(146).text, text(162).text];
  assert.match(first, /^ single planter box/);
  // the lines' middles are at 146 and 162
  for (let y = 138; y < 154; y++) assert.deepEqual([text(y).text, text(y).rects.length], [first, 1], String(y));
  for (let y = 155; y < 170; y++) assert.equal(text(y).text, second, String(y));
  // a hand that slips over the space stays on the line it started on
  assert.equal(text(153, 158).text, first);
  assert.equal(text(155, 152).text, second);
  assert.equal(engine.select(0, [80, 146], [200, 178], 'chars').rects.length, 3);
});

/** The booklet's page with only `content` on it, and `fonts` beside F1. */
const drawn = (content: string, fonts: (doc: mupdf.PDFDocument) => object = () => ({})) =>
  remade(bookletPdf(1), (doc) => {
    const page = doc.findPage(0);
    page.put('Resources', { Font: { F1: doc.addSimpleFont(new mupdf.Font('Helvetica')), ...fonts(doc) } });
    page.put('Contents', doc.addStream(content, {}));
  });
/** The text a drag from `from` to `to` selects on the first page, without its spaces. */
const dragged = (from: [number, number], to: [number, number]) => engine.select(0, from, to, 'chars').text.replace(/\s/g, '');

test('a drag along a line with a tall sign in it selects that line', () => {
  // a sign four lines tall, of a font of its own as LaTeX makes its bitmap fonts, that hangs below the line
  const tall = (doc: mupdf.PDFDocument) => ({
    T3: doc.addObject({
      Type: 'Font', Subtype: 'Type3', FontBBox: [0, -4, 1, 1], FontMatrix: [1, 0, 0, 1, 0, 0], FirstChar: 83, LastChar: 83, Widths: [1],
      Encoding: { Type: 'Encoding', Differences: [83, doc.newName('S')] }, Resources: {},
      CharProcs: { S: doc.addStream('1 0 0 -4 1 1 d1 0 -4 1 5 re f', {}) },
    }),
  });
  assert.ok(engine.open(drawn('BT /F1 10 Tf 72 742 Td (The sum ) Tj /T3 10 Tf (S) Tj /F1 10 Tf ( of the terms) Tj ET BT /F1 10 Tf 72 726 Td (The next line of words) Tj ET', tall)).ok);
  // the lines are at 742 and 726 from below, their middles some 3 higher
  for (let y = 93; y <= 104; y++) assert.equal(dragged([70, y], [230, y]), 'ThesumSoftheterms', String(y));
  for (let y = 109; y <= 120; y++) assert.equal(dragged([70, y], [230, y]), 'Thenextlineofwords', String(y));
});

test('a drag along a heading turned on its side selects that heading', () => {
  const heads = ['Recall of all', 'F1 score', 'Time taken'];
  const turned = heads.map((head, i) => `BT /F1 10 Tf 0 1 -1 0 ${110 + 30 * i} 700 Tm (${head}) Tj ET`);
  const content = [...turned, ...heads.map((_, i) => `BT /F1 10 Tf ${94 + 30 * i} 688 Td (9${i}.00) Tj ET`)].join(' ');
  assert.ok(engine.open(drawn(content)).ok);
  for (const [i, head] of heads.entries())
    for (const below of [0, 1, 2, 3]) for (const x of [103, 106, 109]) assert.equal(dragged([x + 30 * i, 142 + below], [x + 30 * i, 70]), head.replace(/\s/g, ''), `${head} ${x} ${below}`);
  // and the numbers under them are selected along their row
  for (const y of [146, 150, 154, 158]) assert.equal(dragged([90, y], [182, y]), '90.0091.0092.00', String(y));
});

test('lines set close together are selected as mupdf has them', () => {
  assert.ok(engine.open(drawn('BT /F1 12 Tf 9 TL 72 742 Td (first line of words) Tj (second line of words) \' (third line of words) \' ET')).ok);
  for (const [from, to] of [[96, 105], [98, 104], [94, 108]]) assert.equal(dragged([70, from], [200, to]), 'firstlineofwordssecondlineofwords', `${from} ${to}`);
});

test('a drag beside the words of a line with a small sign selects the line, not the sign', () => {
  const line = (y: number) => `BT /F1 10 Tf 72 ${y} Td (The value of all x) Tj ET BT /F1 6 Tf 154 ${y - 2} Td (i) Tj ET BT /F1 10 Tf 160 ${y} Td (is given) Tj ET`;
  assert.ok(engine.open(drawn(`${line(742)} ${line(726)}`)).ok);
  for (let y = 90; y <= 120; y++) assert.equal(dragged([70, y], [230, y]), 'Thevalueofallxiisgiven', String(y));
});

test('a slanting watermark leaves the lines over it to a drag between them', () => {
  const words = ['first line of words', 'second line of words', 'third line of words'];
  const lines = words.map((line, i) => `BT /F1 10 Tf 72 ${742 - 16 * i} Td (${line}) Tj ET`).join(' ');
  assert.ok(engine.open(drawn(`BT /F1 60 Tf .707 .707 -.707 .707 200 560 Tm (DRAFT) Tj ET ${lines}`)).ok);
  for (const [i, line] of words.entries())
    for (let y = 93; y <= 104; y++) assert.equal(dragged([70, y + 16 * i], [200, y + 16 * i]), line.replace(/\s/g, ''), `${line} ${y}`);
});

test('a drag along a line of a scanned page that leans a little selects that line', () => {
  const words = 'a page of a book has many lines and each of them is read in turn, from the first to the last';
  const lean = Math.tan((0.45 * Math.PI) / 180);
  const lines = [0, 1, 2].map((i) => `BT /F1 11 Tf 1 ${lean} ${-lean} 1 72 ${700 - 15 * i} Tm (${i} ${words}) Tj ET`).join(' ');
  assert.ok(engine.open(drawn(lines)).ok);
  // from within the first words, at every height over the lines and between them
  const piece = (y: number) => dragged([124, y], [428, y - 304 * lean]);
  const pieces = [0, 1, 2].map((i) => piece(138 + 15 * i));
  for (const each of pieces) assert.ok(each.length > 40 && words.replace(/\s/g, '').includes(each), each);
  for (let y = 132; y <= 174; y += 0.5) assert.ok(pieces.includes(piece(y)), `${y} ${piece(y)}`);
});

test('a hand that slips a little along lines close together stays on one', () => {
  const words = ['first line of words', 'second line of words', 'third line of words'];
  assert.ok(engine.open(drawn(`BT /F1 11 Tf 12 TL 72 742 Td (${words[0]}) Tj (${words[1]}) ' (${words[2]}) ' ET`)).ok);
  for (let y = 105; y <= 113; y++) for (const slip of [-3, 3]) assert.match(dragged([70, y], [200, y + slip]), /^(first|second|third)lineofwords$/, `${y} ${slip}`);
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

test('a form that leaves its fields to be drawn shows the option chosen, not what it stands for', () => {
  const file = remade(squaresPdf(), (doc) => {
    const list = doc.addObject(widget([20, 20, 200, 50], { FT: 'Ch', Ff: mupdf.PDFWidget.CH_FIELD_IS_COMBO, T: '(land)', V: '(KR)', Opt: [['(KR)', '(Korea)'], ['(US)', '(America)']] }));
    const text = doc.addObject(widget([20, 80, 200, 110], { FT: 'Tx', T: '(name)', V: '(Hong)' }));
    doc.findPage(0).put('Annots', [list, text]);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [list, text], NeedAppearances: true, DA: '(/Helv 12 Tf 0 g)' });
  });
  /** What a program that reads `bytes` draws of its fields, and the value of the list. */
  const drawn = (bytes: Uint8Array<ArrayBuffer>) => {
    const doc = new mupdf.PDFDocument(bytes.slice());
    const list = doc.loadPage(0).toDisplayList(true);
    const text = list.toStructuredText('').asText();
    const value = doc.getTrailer().get('Root', 'AcroForm', 'Fields', 0, 'V').asString();
    doc.destroy();
    return [['Korea', 'America', 'KR', 'US', 'Hong'].filter((word) => text.includes(word)), value];
  };
  assert.ok(engine.open(file).ok);
  assert.equal(engine.history().dirty, false);
  assert.deepEqual(drawn(engine.snapshot()), [['Korea', 'Hong'], 'KR']);
  engine.change({ op: 'field', page: 0, ref: engine.overlay(0).fields[0].ref, value: 'America' });
  assert.deepEqual(drawn(engine.snapshot()), [['America', 'Hong'], 'US']);
  engine.undo(false);
  assert.deepEqual(drawn(engine.snapshot()), [['Korea', 'Hong'], 'KR']);
});

/** Everything the objects of `bytes` say, those nothing leads to too. */
function said(bytes: Uint8Array<ArrayBuffer>): string {
  const doc = new mupdf.PDFDocument(bytes.slice());
  const all = Array.from({ length: doc.countObjects() }, (_, i) => doc.newIndirect(i)).map((obj) => obj.resolve().toString() + (obj.isStream() ? obj.readStream().asString() : ''));
  doc.destroy();
  return all.join('\n');
}

/** What a save over the file writes: the whole of it anew, or the file with what changed after it. */
function savedOver(file: Uint8Array): { whole: boolean; bytes: Uint8Array<ArrayBuffer>; left: boolean } {
  const made = engine.save(null, false, true);
  const whole = made instanceof Uint8Array;
  const bytes = whole ? made.slice() : new Uint8Array([...file.subarray(0, made.keep), ...made.tail]);
  const { left } = engine.commit((whole ? made : made.tail).buffer);
  return { whole, bytes, left };
}

test('what was taken out is not left in the file saved over', () => {
  const plain = remade(squaresPdf([{ width: 300, height: 300 }, { width: 300, height: 300 }]), () => {});
  const note = (contents: string) => engine.change({ op: 'note', page: 0, at: [50, 50], color: BLACK, contents }).ref!;
  const box = (contents: string) => engine.change({ op: 'text', page: 0, rect: [20, 20, 200, 40], color: BLACK, size: 12, contents }).ref!;

  assert.ok(said(plain).includes('Page 2'));
  assert.ok(engine.open(plain.slice()).ok);
  engine.assemble({ op: 'delete', pages: [1] });
  const cut = savedOver(plain);
  assert.ok(cut.whole && !cut.left && !said(cut.bytes).includes('Page 2'));

  // with nothing taken out, only what changed
  assert.ok(engine.open(plain.slice()).ok);
  note('kept');
  assert.ok(!savedOver(plain).whole);

  // what an undo took back goes too, whether or not something else took its place
  for (const then of [() => note('kept'), () => {}]) {
    assert.ok(engine.open(plain.slice()).ok);
    note('first');
    note('secret');
    engine.undo(false);
    then();
    const { bytes } = savedOver(plain);
    assert.ok(said(bytes).includes('first') && !said(bytes).includes('secret'), String(then));
  }

  // written and deleted, or written over, before the file ever had it
  for (const change of [() => engine.change({ op: 'delete', page: 0, ref: note('secret') }), () => engine.change({ op: 'contents', page: 0, ref: note('secret'), contents: 'other' }), () => engine.change({ op: 'contents', page: 0, ref: box('secret'), contents: 'other', rect: [20, 20, 200, 40] })]) {
    assert.ok(engine.open(plain.slice()).ok);
    change();
    const { bytes, left } = savedOver(plain);
    assert.ok(!left && !said(bytes).includes('secret'), String(change));
  }

  // in the file already, and changed there
  for (const make of [note, box]) {
    assert.ok(engine.open(plain.slice()).ok);
    make('secret');
    const with_ = savedOver(plain).bytes;
    for (const change of [
      (ref: number) => engine.change({ op: 'delete', page: 0, ref }),
      (ref: number) => engine.change({ op: 'contents', page: 0, ref, contents: 'other', rect: make === box ? [20, 20, 200, 40] : undefined }),
    ]) {
      assert.ok(engine.open(with_.slice()).ok);
      change(engine.overlay(0).annots[0].ref);
      const { bytes, left } = savedOver(with_);
      assert.ok(!left && !said(bytes).includes('secret'), `${make} ${change}`);
    }
  }
});

test('the value a field had is not left in the file saved over', () => {
  const file = remade(squaresPdf(), (doc) => {
    const text = doc.addObject(widget([20, 20, 200, 50], { FT: 'Tx', T: '(name)', V: '(secret)' }));
    doc.findPage(0).put('Annots', [text]);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [text], DA: '(/Helv 12 Tf 0 g)' });
  });
  for (const value of ['', 'other']) {
    assert.ok(engine.open(file.slice()).ok);
    engine.change({ op: 'field', page: 0, ref: engine.overlay(0).fields[0].ref, value });
    assert.ok(!said(savedOver(file).bytes).includes('secret'), value);
  }
});

test('a save that would break the signature of a signed file is told of before', (t) => {
  const file = remade(squaresPdf(), (doc) => {
    const field = doc.addObject(widget([20, 20, 200, 50], { FT: 'Sig', T: '(sign)', V: { Type: 'Sig', Filter: 'Adobe.PPKLite', ByteRange: [0, 1, 2, 3] } }));
    doc.findPage(0).put('Annots', [field]);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [field], SigFlags: 3 });
  });
  const note = () => engine.change({ op: 'note', page: 0, at: [50, 50], color: BLACK, contents: 'x' }).ref!;
  assert.ok(engine.open(file.slice()).ok);
  const ref = note();
  /** What a save over the file gives that asks before it breaks the signature. */
  const asked = (inPlace = true) => {
    const made = engine.save(null, false, inPlace, true);
    return made === 'signed' ? made : made instanceof Uint8Array ? 'whole' : 'appended';
  };
  // over another's change the whole is written; after the file, what is signed stays as it was
  assert.equal(asked(false), 'signed');
  assert.equal(asked(), 'appended');
  // the line of a triple click takes nothing out, though the mark of its word goes
  const mark = (instead?: number) => engine.change({ op: 'mark', page: 0, kind: 'Highlight', rects: [[20, 60, 90, 72]], color: BLACK, instead }).ref!;
  mark(mark());
  assert.equal(asked(), 'appended');
  engine.change({ op: 'delete', page: 0, ref });
  assert.equal(asked(), 'signed');
  // broken by a save once, it is not asked about again
  assert.ok(savedOver(file).whole);
  engine.change({ op: 'delete', page: 0, ref: note() });
  assert.equal(asked(), 'whole');

  assert.ok(engine.open(squaresPdf()).ok);
  engine.change({ op: 'delete', page: 0, ref: note() });
  assert.equal(asked(), 'whole');

  // what changed that cannot be opened again after the file is not written whole unasked either
  assert.ok(engine.open(file.slice()).ok);
  note();
  const mock = t.mock.method(mupdf.Document, 'openDocument', () => {
    throw new Error('out of memory');
  });
  assert.equal(asked(), 'signed');
  mock.mock.restore();
  assert.equal(engine.history().dirty, true);
});

test('a deleted page of a tagged PDF is not left in the file through its tags, form or first view', () => {
  const file = remade(squaresPdf([{ width: 300, height: 300 }, { width: 300, height: 300 }, { width: 300, height: 300 }]), (doc) => {
    const [first, second] = [doc.findPage(0), doc.findPage(1)];
    const root = doc.getTrailer().get('Root');
    const box = (T: string, P: mupdf.PDFObject) => doc.addObject(widget([20, 20, 200, 50], { FT: 'Tx', T: `(${T})`, V: `(${T} value)`, P }));
    const [gone, here] = [box('secret alone', first), box('kept alone', second)];
    // one field with a box on both pages, and one with its boxes on the deleted one only
    const both = doc.addObject({ FT: 'Tx', T: '(both)', V: '(both value)' });
    const boxes = [first, second].map((P) => doc.addObject(widget([20, 80, 200, 110], { P, Parent: both })));
    both.put('Kids', boxes);
    const lost = doc.addObject({ FT: 'Tx', T: '(secret parent)', V: '(secret inherited)' });
    const lone = doc.addObject(widget([20, 120, 200, 150], { P: first, Parent: lost }));
    lost.put('Kids', [lone]);
    first.put('Annots', [gone, boxes[0], lone]);
    second.put('Annots', [here, boxes[1]]);
    root.put('AcroForm', { Fields: [gone, here, both, lost], CO: [lost, both], DA: '(/Helv 12 Tf 0 g)' });
    root.put('OpenAction', [first, 'Fit']);

    const tags = doc.addObject({ Type: 'StructTreeRoot' });
    const tag = (S: string, more: object) => doc.addObject({ Type: 'StructElem', S, ...more });
    const ofFirst = tag('P', { Pg: first, K: 0, ActualText: '(secret paragraph)' });
    const ofSecond = tag('P', { Pg: second, K: 0, ActualText: '(kept paragraph)' });
    const across = tag('P', { Pg: first, K: [1, { Type: 'MCR', Pg: second, MCID: 1 }], ActualText: '(secret across)' });
    const form = tag('Form', { K: { Type: 'OBJR', Pg: first, Obj: gone }, Alt: '(secret form)' });
    const section = tag('Sect', { K: [ofFirst, form], T: '(secret section)' });
    tags.put('K', [section, ofSecond, across]);
    tags.put('ParentTree', { Nums: [0, [ofFirst, across], 1, [ofSecond, across]] });
    root.put('StructTreeRoot', tags);
    root.put('MarkInfo', { Marked: true });
  });
  assert.ok(said(file).includes('Page 1') && said(file).includes('secret inherited'));

  /** What the tags left lead to, by their texts and page. */
  const tagsOf = (bytes: Uint8Array<ArrayBuffer>) => {
    const doc = new mupdf.PDFDocument(bytes.slice());
    const second = doc.findPage(0).asIndirect();
    const kids = doc.getTrailer().get('Root', 'StructTreeRoot', 'K');
    const found = Array.from({ length: kids.length }, (_, i) => {
      const kid = kids.get(i);
      const at = kid.get('Pg').isNull() ? kid.get('K', 0, 'Pg') : kid.get('Pg');
      return [kid.get('ActualText').asString(), at.asIndirect() === second];
    });
    doc.destroy();
    return found;
  };
  const deleted = () => {
    assert.ok(engine.open(file.slice()).ok);
    engine.assemble({ op: 'delete', pages: [0] });
  };
  const ways: Record<string, () => Uint8Array<ArrayBuffer>> = {
    'over the file': () => savedOver(file).bytes,
    'as another': () => engine.save(null, false) as Uint8Array<ArrayBuffer>,
    smaller: () => engine.compress(),
    kept: () => engine.snapshot(),
    lecture: () => engine.lecture().bytes,
  };
  for (const [name, save] of Object.entries(ways)) {
    deleted();
    const bytes = save();
    const all = said(bytes);
    assert.ok(!all.includes('Page 1') && !all.includes('secret') && !all.includes('OpenAction'), name);
    for (const kept of ['Page 2', 'Page 3', 'kept alone value', 'both value', 'kept paragraph']) assert.ok(all.includes(kept), `${name}: ${kept}`);
    assert.deepEqual(tagsOf(bytes), [['kept paragraph', true], ['', true]], name);
    assert.ok(engine.open(bytes.slice()).ok);
    assert.deepEqual(engine.overlay(0).fields.map((field) => field.kind), ['text', 'text'], name);
  }
  // the page taken back has all it had
  deleted();
  engine.undo(false);
  assert.ok(said(engine.snapshot()).includes('secret paragraph'));
  assert.ok(engine.open(file.slice()).ok);
  const pages = said(engine.extract([1, 2]));
  assert.ok(!pages.includes('Page 1') && !pages.includes('secret') && pages.includes('Page 2'), 'pages taken out');
});

test('empty places in the lists of a PDF do not stop a page from being deleted or the file from being saved', () => {
  const file = remade(squaresPdf([{ width: 300, height: 300 }, { width: 300, height: 300 }]), (doc) => {
    const place = [null, doc.addObject({ Type: 'Annot', Subtype: 'Link', Rect: [0, 0, 9, 9], Dest: [doc.findPage(0), 'Fit'] })];
    doc.findPage(1).put('Annots', place);
    const root = doc.getTrailer().get('Root');
    root.put('Dests', { none: {}, empty: null });
    root.put('Names', { Dests: { Names: ['(a)', {}, '(b)', null, '(c)', { D: [doc.findPage(1), 'Fit'] }] } });
  });
  assert.ok(engine.open(file.slice()).ok);
  engine.overlay(1);
  engine.list();
  engine.assemble({ op: 'delete', pages: [0] });
  const { whole, bytes } = savedOver(file);
  assert.ok(whole && !said(bytes).includes('Page 1') && said(bytes).includes('Page 2'));
});

test('a page the PDF tells of wrongly is still in the file saved anew', async (t) => {
  /** The words of every page the file keeps, and how many notes. */
  const kept = (bytes: Uint8Array<ArrayBuffer>) => {
    const doc = new mupdf.PDFDocument(bytes);
    let [words, notes] = ['', 0];
    for (let n = 1; n < doc.countObjects(); n++) {
      const obj = doc.newIndirect(n);
      if (obj.isStream()) words += obj.readStream().asString();
      if (obj.get('Subtype').asName() === 'Text') notes++;
    }
    doc.destroy();
    return { words, notes };
  };
  const note = { Type: 'Annot', Subtype: 'Text', Rect: [20, 20, 40, 40], Contents: '(kept)' };
  const page = (doc: mupdf.PDFDocument, words: string, more = {}) => ({ Type: 'Page', MediaBox: [0, 0, 300, 300], Contents: doc.addStream(`% ${words}`, {}), Annots: [doc.addObject(note)], ...more });
  const files: Record<string, (doc: mupdf.PDFDocument) => void> = {
    'more pages than Count tells': (doc) => {
      const pages = doc.getTrailer().get('Root', 'Pages');
      const count = pages.get('Count').asNumber();
      pages.get('Kids').push(doc.addObject(page(doc, 'HIDDEN', { Parent: pages })));
      pages.put('Count', count);
    },
    'a page written into the page tree': (doc) => {
      const pages = doc.getTrailer().get('Root', 'Pages');
      pages.get('Kids').push(page(doc, 'HIDDEN', { Parent: pages }));
      pages.put('Count', pages.get('Count').asNumber() + 1);
    },
    'a page kept as a template': (doc) => {
      doc.getTrailer().get('Root').put('Names', { Templates: { Names: [doc.newString('one'), doc.addObject(page(doc, 'HIDDEN'))] } });
    },
  };
  for (const [name, change] of Object.entries(files)) {
    await t.test(name, () => {
      const file = remade(squaresPdf(), change);
      const { notes } = kept(file);
      assert.ok(engine.open(file).ok);
      const add = () => engine.change({ op: 'note', page: 0, at: [100, 100], contents: 'new', color: BLACK });
      add();
      engine.undo(false);
      add();
      const { words, notes: after } = kept(engine.save(null, false) as Uint8Array<ArrayBuffer>);
      assert.match(words, /HIDDEN/);
      assert.equal(after, notes + 1);
    });
  }
});

test('a deleted note is not left in the file through a reply to it', () => {
  const file = remade(squaresPdf(), (doc) => {
    const note = (Contents: string, more: object = {}) => doc.addObject({ Type: 'Annot', Subtype: 'Text', Rect: [20, 20, 40, 40], Contents, ...more });
    const first = note('(secret)');
    doc.findPage(0).put('Annots', [first, note('(the reply)', { IRT: first, RT: 'R' })]);
  });
  assert.ok(engine.open(file.slice()).ok);
  engine.change({ op: 'delete', page: 0, ref: engine.overlay(0).annots.find(({ contents }) => contents === 'secret')!.ref });
  const { bytes } = savedOver(file);
  assert.ok(!said(bytes).includes('secret') && said(bytes).includes('the reply'));
});

test('the answer a check box or radio button had is not left in the file saved over', () => {
  const file = remade(squaresPdf(), (doc) => {
    const shape = () => doc.addStream('', { Type: 'XObject', Subtype: 'Form', BBox: [0, 0, 20, 20] });
    const button = (y: number, on: string, AS: string, more: object) =>
      doc.addObject({ ...widget([20, y, 40, y + 20], more), AS, AP: { N: { [on]: shape(), Off: shape() } } });
    const check = button(20, 'Yes', 'Yes', { FT: 'Btn', T: '(check)', V: 'Yes' });
    const empty = button(50, 'Yes', 'Off', { FT: 'Btn', T: '(empty)', V: 'Off' });
    const radio = doc.addObject({ FT: 'Btn', Ff: 1 << 15, T: '(radio)', V: 'One' });
    const buttons = [button(80, 'One', 'One', { Parent: radio }), button(110, 'Two', 'Off', { Parent: radio })];
    radio.put('Kids', buttons);
    doc.findPage(0).put('Annots', [check, empty, ...buttons]);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [check, empty, radio] });
  });
  // the box or button pressed, and whether the file had an answer to take out
  for (const [nth, had] of [[0, true], [1, false], [3, true]] as const) {
    assert.ok(engine.open(file.slice()).ok);
    engine.change({ op: 'toggle', page: 0, ref: engine.overlay(0).fields[nth].ref });
    assert.equal(savedOver(file).whole, had, String(nth));
  }
});

test('what was taken out while a save was being written is remembered past an undo and another change', () => {
  const file = remade(squaresPdf(), () => {});
  const note = (contents: string) => engine.change({ op: 'note', page: 0, at: [50, 50], color: BLACK, contents }).ref!;
  assert.ok(engine.open(file.slice()).ok);
  note('secret');
  const made = engine.save(null, false, true) as Appended;
  // while it is written
  engine.change({ op: 'delete', page: 0, ref: engine.overlay(0).annots[0].ref });
  note('taken back');
  engine.undo(false);
  note('kept');
  engine.commit(made.tail.buffer);
  const { whole, bytes } = savedOver(new Uint8Array([...file, ...made.tail]));
  assert.ok(whole && said(bytes).includes('kept') && !said(bytes).includes('secret') && !said(bytes).includes('taken back'));
});

test('when the file cannot be written anew it is still saved, and what is left in it is told', (t) => {
  const file = remade(squaresPdf([{ width: 300, height: 300 }, { width: 300, height: 300 }]), () => {});
  assert.ok(engine.open(file.slice()).ok);
  engine.assemble({ op: 'delete', pages: [1] });
  // as for want of memory: only the save of what changed goes through
  const save = mupdf.PDFDocument.prototype.saveToBuffer;
  t.mock.method(mupdf.PDFDocument.prototype, 'saveToBuffer', function (this: mupdf.PDFDocument, options: string) {
    if (options !== 'incremental') throw new Error('no memory');
    return save.call(this, options);
  });
  const { whole, bytes, left } = savedOver(file);
  assert.ok(!whole && left);
  assert.ok(engine.open(bytes).ok);
  assert.equal(engine.pageTurns().length, 1);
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

test('a word longer than the page is wide breaks at its edge', () => {
  const address = 'https://example.org/' + 'abcdefghij'.repeat(12);
  for (const contents of [address, `see ${address}`, `주소 ${address}`, '가'.repeat(60)]) {
    assert.ok(engine.open(squaresPdf([{ width: 400, height: 600 }])).ok);
    const { ref } = engine.change({ op: 'text', page: 0, rect: [250, 100, 900, 116], color: BLACK, size: 12, contents });
    const inside = () => {
      const [annot] = engine.overlay(0).annots;
      const [x0, y0, x1, y1] = annot.rect;
      assert.ok(x0 >= 249 && x1 <= 401 && y1 - y0 > 28, `${annot.rect}`);
      // the text is as it was typed, and all of it is drawn within the box
      const doc = new mupdf.PDFDocument(engine.snapshot());
      const found = doc.loadPage(0).getAnnotations()[0];
      assert.equal(found.getContents(), contents);
      let letters = 0;
      let right = 0;
      let bottom = 0;
      found.toDisplayList().toStructuredText('').walk({
        onChar(c, _at, _font, _size, quad) {
          if (c.trim()) letters++;
          right = Math.max(right, quad[2]);
          bottom = Math.max(bottom, quad[1], quad[5]);
        },
      });
      doc.destroy();
      assert.equal(letters, contents.replaceAll(' ', '').length);
      assert.ok(right <= x1 + 1 && bottom <= y1 + 4, `${right} ${bottom} in ${annot.rect}`);
    };
    inside();
    engine.change({ op: 'color', page: 0, ref: ref!, color: [1, 0, 0] });
    inside();
  }
});

test('a write that failed says why', () => {
  const [mac, windows] = [true, false];
  assert.match(cannotWrite('a.pdf', 'No space left on device (os error 28)', mac), /남은 자리/);
  assert.match(cannotWrite('a.pdf', 'The disk is full. (os error 39)', windows), /남은 자리/);
  assert.match(cannotWrite('a.pdf', 'Access is denied. (os error 5)', windows), /권한/);
  assert.match(cannotWrite('a.pdf', 'used by another process (os error 32)', windows), /다른 프로그램/);
  assert.doesNotMatch(cannotWrite('a.pdf', 'Input/output error (os error 5)', mac), /권한/);
  assert.match(cannotWrite('a.pdf', 'the file is read-only'), /읽기 전용/);
  assert.match(cannotWrite('a.pdf', 'No such file or directory (os error 2)'), /폴더가 없습니다/);
  assert.doesNotMatch(cannotWrite('a.pdf', 'something else'), /권한|자리/);
});

const hangul = () => readFileSync(new URL('../upstream/pdf-viewer/static/fonts/NanumGothic-Regular.ttf', import.meta.url));
/** What the page looks like, form fields and annotations too. */
const look = () => Buffer.from(engine.render(0, 1).pixels).toString('base64');

test('a picture put in after another was taken back shows, in the file too', () => {
  const picture = (shade: number) => {
    const pixmap = new mupdf.Pixmap(mupdf.ColorSpace.DeviceRGB, [0, 0, 8, 8], false);
    pixmap.clear(shade);
    const png = pixmap.asPNG().slice();
    pixmap.destroy();
    return png.buffer as ArrayBuffer;
  };
  const put = (shade: number) => engine.change({ op: 'image', page: 0, rect: [100, 500, 200, 600], angle: 0, data: picture(shade) });
  assert.ok(engine.open(squaresPdf()).ok);
  const empty = look();
  put(40);
  const wanted = look();
  assert.notEqual(wanted, empty);
  assert.ok(engine.open(squaresPdf()).ok);
  put(90);
  engine.undo(false);
  put(40);
  assert.equal(look(), wanted);
  assert.ok(engine.open(engine.save(null, false) as Uint8Array<ArrayBuffer>).ok);
  assert.equal(look(), wanted);
});

test('a field filled in again after an undo keeps its Hangul and Hanja, in the file too', () => {
  engine.useKoreanFont(hangul());
  for (const value of ['이영희 abc', '漢字 한글 αβγ Ж é']) {
    assert.ok(engine.open(formPdf()).ok);
    const { ref } = engine.overlay(0).fields.find(({ kind }) => kind === 'text')!;
    const fill = () => engine.change({ op: 'field', page: 0, ref, value });
    fill();
    const wanted = look();
    engine.undo(false);
    fill();
    assert.equal(look(), wanted, value);
    engine.undo(false);
    engine.undo(true);
    assert.equal(look(), wanted, value);
    assert.ok(engine.open(engine.save(null, false) as Uint8Array<ArrayBuffer>).ok);
    assert.equal(look(), wanted, value);
  }
});

test('an empty place in the list of annotations stops neither a form from opening nor a text box in a font of the computer', () => {
  const holed = remade(formPdf(), (doc) => {
    doc.findPage(0).get('Annots').push(doc.newNull());
    doc.getTrailer().get('Root', 'AcroForm').put('NeedAppearances', true);
  });
  assert.ok(engine.open(holed).ok);
  const font = { name: 'NanumGothic', label: '나눔고딕' };
  assert.ok(engine.useFont(font.name, hangul()));
  assert.ok(engine.change({ op: 'text', page: 0, rect: [300, 600, 500, 640], contents: '글', color: BLACK, size: 12, font }).ref);
});

test('the line of a triple click takes the place of the word its double click marked', () => {
  assert.ok(engine.open(bookletPdf(1)).ok);
  const mark = (rect: [number, number, number, number], instead?: number) => engine.change({ op: 'mark', page: 0, kind: 'Highlight', rects: [rect], color: BLACK, instead }).ref!;
  const rects = () => engine.overlay(0).annots.filter(({ kind }) => kind === 'Highlight').length;
  mark([72, 400, 200, 412]);
  const word = mark([80, 140, 110, 152]);
  mark([72, 140, 400, 152], word);
  assert.equal(rects(), 2);
  engine.undo(false);
  assert.equal(rects(), 1);
  // of no other mark: neither once the word's was taken back, nor when another came after it
  const again = mark([80, 140, 110, 152]);
  engine.undo(false);
  mark([72, 140, 400, 152], again);
  assert.equal(rects(), 2);
  const third = mark([80, 160, 110, 172]);
  mark([72, 500, 200, 512]);
  mark([72, 160, 400, 172], third);
  assert.equal(rects(), 5);
});

/** The words of every stream `bytes` keeps, for telling the pages by what is on them. */
const streams = (bytes: Uint8Array<ArrayBuffer>) => {
  const doc = new mupdf.PDFDocument(bytes);
  let words = '';
  for (let n = 1; n < doc.countObjects(); n++) if (doc.newIndirect(n).isStream()) words += doc.newIndirect(n).readStream().asString();
  doc.destroy();
  return words;
};
const whole = () => engine.save('keep', false) as Uint8Array<ArrayBuffer>;
const noted = (contents: string) => engine.change({ op: 'note', page: 0, at: [100, 100], contents, color: BLACK });

test('a page with Kids of its own keeps what is on it in the file saved anew', () => {
  const odd: Record<string, (page: mupdf.PDFObject) => void> = {
    'no kids': (page) => page.put('Kids', []),
    'no Type': (page) => {
      page.put('Kids', []);
      page.delete('Type');
      page.put('MediaBox', [0, 0, 595, 842]);
    },
    'its annotations': (page) => page.put('Kids', page.get('Annots')),
    'an empty place': (page) => page.put('Kids', [null]),
  };
  for (const [name, change] of Object.entries(odd)) {
    const file = remade(bookletPdf(3), (doc) => {
      const page = doc.findPage(1);
      page.put('Contents', doc.addStream('% SECOND', {}));
      page.put('Annots', [doc.addObject({ Type: 'Annot', Subtype: 'Text', Rect: [20, 20, 40, 40], Contents: '(kept)' })]);
      change(page);
    });
    for (const make of [whole, () => engine.extract([0, 1, 2]), () => engine.compress(), () => engine.save('keep', true) as Uint8Array<ArrayBuffer>]) {
      assert.ok(engine.open(file).ok);
      noted('new');
      engine.undo(false);
      noted('new');
      const bytes = make();
      assert.match(streams(bytes), /SECOND/, name);
      assert.ok(engine.open(bytes).ok);
      assert.equal(engine.pageRefs().length, 3);
    }
  }
});

test('a box its field does not list keeps the value of the field when a page is deleted', () => {
  // the field is a box itself on the page deleted, or only holds the boxes
  for (const isBox of [false, true]) {
    const file = remade(bookletPdf(3), (doc) => {
      const field = doc.addObject({ FT: 'Tx', T: '(name)', V: '(kept value)', DA: '(/Helv 12 Tf 0 g)', ...(isBox ? widget([72, 100, 200, 120], { P: doc.findPage(1) }) : {}) });
      const boxes = [0, 1].map((i) => doc.addObject(widget([72, 200, 200, 220], { Parent: field, P: doc.findPage(i) })));
      field.put('Kids', [boxes[1]]);
      doc.findPage(0).put('Annots', [boxes[0]]);
      doc.findPage(1).put('Annots', isBox ? [boxes[1], field] : [boxes[1]]);
      doc.getTrailer().get('Root').put('AcroForm', { Fields: [field], DR: { Font: { Helv: doc.addSimpleFont(new mupdf.Font('Helvetica')) } } });
    });
    for (const make of [whole, () => engine.snapshot(), () => engine.extract([0, 1])]) {
      assert.ok(engine.open(file).ok);
      engine.assemble({ op: 'delete', pages: [1] });
      assert.ok(engine.open(make()).ok);
      assert.deepEqual(engine.overlay(0).fields.map(({ kind, value }) => [kind, value]), [['text', 'kept value']], String(isBox));
      assert.equal(engine.pageRefs().length, 2);
    }
  }
});

test('a list filled in again after an undo keeps the letters of all its options', () => {
  engine.useKoreanFont(hangul());
  const file = remade(formPdf(), (doc) => {
    const list = doc.addObject(widget([72, 400, 200, 480], { FT: 'Ch', T: '(list)', Opt: ['abc', '이영희', '漢字'].map((option) => doc.newString(option)) }));
    doc.findPage(0).get('Annots').push(list);
    doc.getTrailer().get('Root', 'AcroForm', 'Fields').push(list);
  });
  assert.ok(engine.open(file).ok);
  const { ref } = engine.overlay(0).fields.find(({ kind }) => kind === 'listbox')!;
  const fill = () => engine.change({ op: 'field', page: 0, ref, value: '이영희' });
  fill();
  const wanted = look();
  engine.undo(false);
  fill();
  assert.equal(look(), wanted);
  assert.ok(engine.open(whole()).ok);
  assert.equal(look(), wanted);
});

test('a picture put in many times is in the file once, and never in place of another', () => {
  const picture = (seed: number) => {
    const pixmap = new mupdf.Pixmap(mupdf.ColorSpace.DeviceRGB, [0, 0, 120, 120], false);
    const pixels = pixmap.getPixels();
    for (let i = 0, x = seed; i < pixels.length; i++) pixels[i] = (x = (x * 48271) % 2147483647) & 255;
    const png = pixmap.asPNG().slice();
    pixmap.destroy();
    return png.buffer as ArrayBuffer;
  };
  const [a, b] = [picture(7), picture(11)];
  const put = (data: ArrayBuffer, at = 100) => engine.change({ op: 'image', page: 0, rect: [at, 500, at + 100, 600], angle: 0, data });
  const looks = [a, b].map((data) => {
    assert.ok(engine.open(squaresPdf()).ok);
    put(data);
    return look();
  });
  assert.notEqual(looks[0], looks[1]);
  assert.ok(engine.open(squaresPdf()).ok);
  for (let i = 0; i < 6; i++) put(a, 100 + i);
  assert.ok(whole().length < a.byteLength * 2);
  // the number of one an undo took out may go to the other, also in the document opened again by a save
  for (const between of [() => {}, () => void engine.save(null, false, true)]) {
    assert.ok(engine.open(squaresPdf()).ok);
    put(a);
    engine.undo(false);
    between();
    put(b);
    assert.equal(look(), looks[1]);
    engine.undo(false);
    put(a);
    assert.equal(look(), looks[0]);
    engine.undo(false);
    engine.undo(true);
    assert.equal(look(), looks[0]);
  }
});

test('a note or a text box written straight into the page keeps its look when more is drawn', () => {
  /** The booklet with a note and a text box on each page, written into the page or as objects of their own. */
  const file = (straight: boolean) =>
    remade(bookletPdf(2), (doc) => {
      for (const i of [0, 1]) {
        const annots = [
          { Type: 'Annot', Subtype: 'Text', Rect: [300, 700, 320, 720], Contents: '(a note)', Name: 'Note', F: 4 },
          { Type: 'Annot', Subtype: 'FreeText', Rect: [300, 600, 450, 640], Contents: '(a text box)', DA: '(/Helv 14 Tf 1 0 0 rg)', F: 4 },
        ];
        doc.findPage(i).put('Annots', straight ? annots : annots.map((annot) => doc.addObject(annot)));
      }
    });
  const looks = (straight: boolean) => {
    const seen: string[] = [];
    const see = () => seen.push(...[0, 1].map((page) => Buffer.from(engine.render(page, 1).pixels).toString('base64')));
    for (const make of [whole, () => engine.save('keep', true) as Uint8Array<ArrayBuffer>, () => engine.extract([0, 1])]) {
      assert.ok(engine.open(file(straight)).ok);
      assert.equal(engine.history().dirty, false);
      see();
      for (const y of [40, 60]) engine.change({ op: 'ink', page: 0, strokes: [[[40, y], [90, y + 20], [120, y]]], color: BLACK, width: 3, opacity: 1 });
      see();
      assert.ok(engine.open(make()).ok);
      see();
    }
    return seen;
  };
  const wanted = looks(false);
  looks(true).forEach((seen, i) => assert.ok(seen === wanted[i], String(i)));
});

test('a field of rich text shows what is filled in', () => {
  const form = (more: object) =>
    remade(formPdf(), (doc) => {
      const field = doc.addObject(widget([72, 400, 300, 420], { FT: 'Tx', T: '(rich)', V: '(old words)', ...more }));
      doc.findPage(0).get('Annots').push(field);
      doc.getTrailer().get('Root', 'AcroForm', 'Fields').push(field);
    });
  const filled = (more: object) => {
    assert.ok(engine.open(form(more)).ok);
    const { ref } = engine.overlay(0).fields.find(({ value }) => value === 'old words')!;
    engine.change({ op: 'field', page: 0, ref, value: 'new words' });
    return look();
  };
  const plain = filled({});
  const rich = filled({ Ff: 1 << 25, RV: '(<?xml version="1.0"?><body xmlns="http://www.w3.org/1999/xhtml"><p>old words</p></body>)' });
  assert.equal(rich, plain);
  const bytes = whole();
  assert.ok(!new TextDecoder('latin1').decode(bytes).includes('<p>old words'));
  assert.ok(engine.open(bytes).ok);
  assert.equal(look(), plain);
});

test('a PDF that tells of more pages than it has opens with those it has', () => {
  const told = (count: number) => remade(bookletPdf(3), (doc) => doc.getTrailer().get('Root', 'Pages').put('Count', count));
  for (const count of [5, 4]) {
    const opened = engine.open(told(count));
    assert.ok(opened.ok && opened.pages.length === 3);
    assert.equal(engine.history().dirty, false);
    noted('new');
    assert.ok(engine.open(whole()).ok);
    assert.equal(engine.pageRefs().length, 3);
    assert.match(engine.pageText(2), /Watering/);
  }
  // with a page told of twice, an empty place and a tree that loops
  const tangled = remade(bookletPdf(3), (doc) => {
    const pages = doc.getTrailer().get('Root', 'Pages');
    for (const kid of [doc.findPage(0), doc.newNull(), pages]) pages.get('Kids').push(kid);
    pages.put('Count', 9);
  });
  const opened = engine.open(tangled);
  assert.ok(opened.ok && opened.pages.length === 4);
  noted('new');
  assert.ok(engine.open(whole()).ok);
  assert.equal(engine.pageRefs().length, 4);
  assert.ok(engine.open(squaresPdf()).ok);
  const put = engine.insert(1, told(5), '');
  assert.ok(put.ok && put.count === 3);
});

test('a page whose content is lost does not stop the file from being made smaller', () => {
  const file = remade(bookletPdf(3), (doc) => {
    const lost = doc.addObject({});
    doc.findPage(1).put('Contents', lost);
    doc.deleteObject(lost);
  });
  for (const make of [() => engine.compress(), whole]) {
    assert.ok(engine.open(file).ok);
    noted('new');
    assert.ok(engine.open(make()).ok);
    assert.equal(engine.pageRefs().length, 3);
  }
});

test('a PDF of many pages with a note written straight into each opens without delay', () => {
  const file = remade(squaresPdf(), (doc) => {
    const pages = doc.getTrailer().get('Root', 'Pages');
    const note = { Type: 'Annot', Subtype: 'Text', Rect: [20, 20, 40, 40], Contents: '(a note)' };
    const kids = Array.from({ length: 5000 }, () => doc.addObject({ Type: 'Page', Parent: pages, MediaBox: [0, 0, 300, 300], Annots: [note] }));
    pages.put('Kids', kids);
    pages.put('Count', kids.length);
  });
  const from = performance.now();
  assert.ok(engine.open(file).ok);
  const took = performance.now() - from;
  assert.ok(took < 1200, `${took}`); // over 2 s when the pages are gone through again for each note
});

test('filling in a field whose rich text is empty cuts nothing from the file', () => {
  const body = (words: string) => `<?xml version="1.0"?><body xmlns="http://www.w3.org/1999/xhtml"><p>${words}</p></body>`;
  for (const [words, cuts] of [['', false], ['old words', true]] as const) {
    for (const asStream of [false, true]) {
      const file = remade(formPdf(), (doc) => {
        const field = doc.addObject(widget([72, 400, 300, 420], { FT: 'Tx', T: '(rich)', Ff: 1 << 25, RV: asStream ? doc.addStream(body(words), {}) : `(${body(words)})` }));
        doc.findPage(0).get('Annots').push(field);
        doc.getTrailer().get('Root', 'AcroForm', 'Fields').push(field);
      });
      assert.ok(engine.open(file).ok);
      const { ref } = engine.overlay(0).fields.at(-1)!;
      engine.change({ op: 'field', page: 0, ref, value: 'new words' });
      assert.equal(savedOver(file).whole, cuts, `${words} ${asStream}`);
    }
  }
});

test('a box that has other boxes under it stays when the page of these is deleted', () => {
  const file = (straight: boolean) =>
    remade(bookletPdf(3), (doc) => {
      const field = doc.addObject({ FT: 'Tx', T: '(name)', V: '(kept value)', ...widget([72, 100, 200, 120], {}) });
      const form = { Type: 'XObject', Subtype: 'Form', BBox: [0, 0, 128, 20] };
      const other = widget([72, 200, 200, 220], { Parent: field, AP: { N: doc.addStream('', form) } });
      // the page kept has the field itself, or a box written straight into it whose field is on the page deleted
      const [gone, kept] = straight ? [field, other] : [doc.addObject(other), field];
      field.put('Kids', straight ? [doc.addObject(widget([72, 300, 200, 320], { Parent: field }))] : [gone]);
      doc.findPage(0).put('Annots', straight ? [gone, field.get('Kids', 0)] : [gone]);
      doc.findPage(1).put('Annots', [kept]);
      doc.getTrailer().get('Root').put('AcroForm', { Fields: [field], DR: { Font: { Helv: doc.addSimpleFont(new mupdf.Font('Helvetica')) } } });
    });
  for (const straight of [false, true]) {
    for (const make of [whole, () => engine.snapshot(), () => engine.extract([0, 1])]) {
      assert.ok(engine.open(file(straight)).ok);
      engine.assemble({ op: 'delete', pages: [0] });
      assert.ok(engine.open(make()).ok);
      assert.deepEqual(engine.overlay(0).fields.map(({ kind, value }) => [kind, value]), [['text', 'kept value']], String(straight));
      assert.equal(engine.pageRefs().length, 2);
    }
  }
});

test('a PDF whose tree of pages is damaged is made a lecture', () => {
  const root = (doc: mupdf.PDFDocument) => doc.getTrailer().get('Root', 'Pages');
  const odd: Record<string, (doc: mupdf.PDFDocument) => void> = {
    'an empty place': (doc) => root(doc).put('Kids', [doc.newNull(), ...[0, 1, 2].map((i) => doc.findPage(i))]),
    'a loop': (doc) => root(doc).put('Kids', [root(doc), ...[0, 1, 2].map((i) => doc.findPage(i))]),
    'a count below none': (doc) => root(doc).put('Count', -3),
  };
  for (const [name, change] of Object.entries(odd)) {
    assert.ok(engine.open(remade(bookletPdf(3), change)).ok, name);
    engine.change({ op: 'ink', page: 0, strokes: [[[40, 40], [90, 60], [120, 40]]], color: BLACK, width: 3, opacity: 1 });
    const { bytes, unsaved } = engine.lecture();
    assert.deepEqual(unsaved.map(({ length }) => length), engine.pageRefs().map((_, i) => (i ? 0 : 1)), name);
    assert.ok(engine.open(bytes as Uint8Array<ArrayBuffer>).ok);
  }
});

test('a note written straight into the page with an empty look keeps it when more is drawn', () => {
  const file = (straight: boolean, lost: boolean) =>
    remade(bookletPdf(2), (doc) => {
      const none = doc.addObject({});
      const annot = { Type: 'Annot', Subtype: 'FreeText', Rect: [300, 600, 450, 640], Contents: '(a text box)', DA: '(/Helv 14 Tf 1 0 0 rg)', F: 4, AP: lost ? { N: none } : {} };
      for (const i of [0, 1]) doc.findPage(i).put('Annots', [straight ? annot : doc.addObject(annot)]);
      doc.deleteObject(none);
    });
  for (const lost of [false, true]) {
    const [wanted, seen] = [false, true].map((straight) => {
      assert.ok(engine.open(file(straight, lost)).ok);
      assert.equal(engine.history().dirty, false);
      const looks = () => [0, 1].map((page) => Buffer.from(engine.render(page, 1).pixels).toString('base64'));
      const before = looks();
      for (const y of [40, 60]) engine.change({ op: 'ink', page: 0, strokes: [[[40, y], [90, y + 20], [120, y]]], color: BLACK, width: 3, opacity: 1 });
      return [...before, ...looks()];
    });
    seen.forEach((one, i) => assert.ok(one === wanted[i], `${lost} ${i}`));
  }
});

test('a field shows what is filled in on every page when each box has a rich text of its own', () => {
  const RV = '(<?xml version="1.0"?><body xmlns="http://www.w3.org/1999/xhtml"><p>old words</p></body>)';
  const filled = (more: object) => {
    const file = remade(bookletPdf(3), (doc) => {
      const field = doc.addObject({ FT: 'Tx', T: '(rich)', V: '(old words)', Ff: 1 << 25, DA: '(/Helv 12 Tf 0 g)' });
      const boxes = [0, 1, 2].map((i) => doc.addObject(widget([72, 400, 300, 420], { Parent: field, P: doc.findPage(i), ...more })));
      field.put('Kids', boxes);
      boxes.forEach((box, i) => doc.findPage(i).put('Annots', [box]));
      doc.getTrailer().get('Root').put('AcroForm', { Fields: [field], DR: { Font: { Helv: doc.addSimpleFont(new mupdf.Font('Helvetica')) } } });
    });
    assert.ok(engine.open(file).ok);
    engine.change({ op: 'field', page: 0, ref: engine.overlay(0).fields[0].ref, value: 'new words' });
    const looks = () => [0, 1, 2].map((page) => Buffer.from(engine.render(page, 1).pixels).toString('base64'));
    const seen = looks();
    const bytes = whole();
    assert.ok(!new TextDecoder('latin1').decode(bytes).includes('<p>old words'));
    assert.ok(engine.open(bytes).ok);
    return [...seen, ...looks()];
  };
  const plain = filled({});
  filled({ RV }).forEach((seen, i) => assert.ok(seen === plain[i], String(i)));
});

test('an empty drawing stays empty in a file saved with passwords', () => {
  /** A form with an empty drawing for each of two boxes, as a check box that is off has, and for its page; the second tells of a filter too. */
  const form = (options = '', empty = '') => {
    const doc = new mupdf.PDFDocument(squaresPdf([{ width: 300, height: 300 }]));
    const boxes = [{}, { Filter: 'FlateDecode' }].map((more, i) => {
      const look = doc.addRawStream(empty, { Type: 'XObject', Subtype: 'Form', BBox: [0, 0, 40, 40], ...more });
      doc.findPage(0).get('Resources').put('XObject', { Empty: look });
      return doc.addObject(widget([20, 20 + i * 60, 60, 60 + i * 60], { FT: 'Btn', T: `(box ${i})`, AS: 'Off', AP: { N: { Off: look, Yes: doc.addStream('0 0 40 40 re f % longer than one block', { Type: 'XObject', Subtype: 'Form', BBox: [0, 0, 40, 40] }) } } }));
    });
    doc.findPage(0).put('Annots', boxes);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: boxes });
    const bytes = saved(doc, options);
    doc.destroy();
    return bytes;
  };
  const LOCK = { user: 'u', owner: 'o', allow: [] };
  /** The form with passwords. mupdf writes no empty stream right, so each has a blank first, whose padding is then made that of nothing. */
  const locked = (method: string) => {
    const bytes = form(`encrypt=${method},user-password=u,owner-password=o,permissions=-4`, ' ');
    const found = [...Buffer.from(bytes).toString('latin1').matchAll(/BBox\[0 0 40 40\][^>]*\/Length 32[^>]*>>\s*stream\r?\n/g)];
    assert.equal(found.length, 2);
    for (const { index, 0: head } of found) for (let i = 0; i < 16; i++) bytes[index + head.length + i] ^= (i ? 15 : 32) ^ 16;
    return bytes;
  };
  /** How many bytes the empty drawings of each page have in `bytes`, those of a blank aside, which takes up to 9 deflated. */
  const drawn = (bytes: Uint8Array<ArrayBuffer>) => {
    const doc = new mupdf.PDFDocument(bytes);
    doc.authenticatePassword('u');
    const sizes: number[] = [];
    const read = (drawing: mupdf.PDFObject) => sizes.push(Math.max(0, drawing.readRawStream().getLength() - 9));
    for (let i = 0; i < doc.countPages(); i++) {
      read(doc.findPage(i).get('Resources', 'XObject', 'Empty'));
      doc.findPage(i).get('Annots').forEach((annot) => annot.get('Subtype').asName() === 'Widget' && read(annot.get('AP', 'N', 'Off')));
    }
    doc.destroy();
    return sizes;
  };
  const changed = (file: Uint8Array<ArrayBuffer>) => {
    if (!engine.open(file.slice()).ok) assert.ok(engine.password('o').ok);
    noted('new');
  };
  const inPlace = (file: Uint8Array<ArrayBuffer>) => {
    const { whole, bytes } = savedOver(file);
    assert.equal(whole, false);
    return bytes;
  };

  changed(form());
  assert.deepEqual(drawn(engine.save(LOCK, false) as Uint8Array<ArrayBuffer>), [0, 0, 0], 'new passwords');
  assert.equal(engine.history().dirty, true);
  engine.secure(LOCK);
  assert.deepEqual(drawn(engine.compress()), [0, 0, 0], 'new passwords, made smaller');

  for (const method of ['aes-128', 'aes-256']) {
    const file = locked(method);
    assert.deepEqual(drawn(file), [0, 0, 0]);
    const makes: Record<string, () => Uint8Array<ArrayBuffer>> = { whole, 'made smaller': () => engine.compress(), 'pages apart': () => engine.extract([0]), snapshot: () => engine.snapshot(), 'in place': () => inPlace(file) };
    for (const [name, make] of Object.entries(makes)) {
      changed(file);
      const before = JSON.stringify(engine.history());
      const bytes = make();
      if (name !== 'in place') assert.equal(JSON.stringify(engine.history()), before);
      assert.deepEqual(drawn(bytes), [0, 0, 0], `${method} ${name}`);
    }
    // the pages of another PDF, put in and written after the file
    changed(file);
    assert.ok(engine.insert(1, form(), '').ok);
    assert.deepEqual(drawn(inPlace(file)), [0, 0, 0, 0], `${method} put in`);
  }

  // nothing is put in the place of an empty one without passwords
  changed(form());
  const doc = new mupdf.PDFDocument(whole());
  assert.equal(doc.findPage(0).get('Annots', 0, 'AP', 'N', 'Off').readRawStream().getLength(), 0);
  doc.destroy();
});
