// The pages of another PDF put in come with their annotations (PC판): the
// notes, with their popup and replies, the drawings and the web links, but not
// the form fields and the links to other places.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import * as mupdf from 'mupdf';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { bookletPdf, saved } from './fixtures.ts';

after(() => engine.close());

/** A booklet of two pages whose first page, with a web link and two others, has a note, a drawing, a reply to the note and a form field. */
function markedPdf(): Uint8Array<ArrayBuffer> {
  engine.open(bookletPdf(2));
  engine.change({ op: 'note', page: 0, at: [400, 300], color: [1, 0.84, 0.04], contents: 'Water twice a week' });
  engine.change({ op: 'ink', page: 0, strokes: [[[100, 100], [150, 140], [200, 120]]], color: [1, 0, 0], width: 2, opacity: 1 });
  const doc = new mupdf.PDFDocument(engine.save(null, false) as Uint8Array<ArrayBuffer>);
  try {
    const page = doc.loadPage(0);
    const note = page.getAnnotations()[0].getObject();
    const reply = page.createAnnotation('Text');
    reply.setContents('Twice is enough');
    reply.getObject().put('IRT', note);
    reply.update();
    const field = doc.addObject({ Type: 'Annot', Subtype: 'Widget', FT: 'Tx', T: '(name)', Rect: [72, 700, 300, 722], P: doc.findPage(0) });
    doc.findPage(0).get('Annots').push(field);
    doc.getTrailer().get('Root').put('AcroForm', { Fields: [field] });
    page.destroy();
    return saved(doc);
  } finally {
    doc.destroy();
  }
}

test('pages put in keep their notes, drawings and web links, and leave out form fields and other links', () => {
  const source = markedPdf();
  engine.open(bookletPdf(1));
  const result = engine.insert(1, source, '');
  assert.ok(result.ok);
  assert.deepEqual(result.left, { fields: 1, links: 2 });

  const doc = new mupdf.PDFDocument(engine.save(null, false) as Uint8Array<ArrayBuffer>);
  try {
    const page = doc.loadPage(1);
    const annots = page.getAnnotations();
    assert.deepEqual(annots.map((annot) => annot.getType()), ['Text', 'Ink', 'Text']);
    assert.deepEqual(page.getLinks().map((link) => link.getURI()), ['https://www.example.org/']);
    assert.equal(page.getWidgets().length, 0);

    const [note, ink, reply] = annots.map((annot) => annot.getObject());
    assert.equal(note.get('Popup', 'Parent').asIndirect(), note.asIndirect(), 'the note and its popup');
    assert.equal(reply.get('IRT').asIndirect(), note.asIndirect(), 'the reply and its note');
    assert.ok(ink.get('AP', 'N').isStream(), 'the drawing as it looked');

    const pages = Array.from({ length: doc.countObjects() - 1 }, (_, i) => doc.newIndirect(i + 1)).filter((obj) => obj.get('Type').asName() === 'Page');
    assert.equal(pages.length, 3, 'no page of the other PDF came along unseen');
  } finally {
    doc.destroy();
  }

  assert.equal(engine.undo(false).sizes?.length, 1, 'one undo takes it all back');
});
