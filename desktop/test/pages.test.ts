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
