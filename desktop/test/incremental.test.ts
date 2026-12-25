// A save over the document's own file writes only what changed after it
// (PC판, DESIGN 「큰 파일」): the file's bytes stay first, the saved file
// opens with the change, the history starts again from the save, and a later
// save goes after the file as it is on disk.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import * as mupdf from 'mupdf';
import type { Appended, Change, Color } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { bookletPdf } from './fixtures.ts';

after(() => engine.close());

const YELLOW: Color = [1, 0.84, 0.04];
const NOTE: Change = { op: 'note', page: 0, at: [400, 300], color: YELLOW, contents: 'Water twice a week' };
const INK: Change = { op: 'ink', page: 1, strokes: [[[100, 100], [150, 140], [200, 120]]], color: YELLOW, width: 2, opacity: 1 };

const join = (file: Uint8Array, { keep, tail }: Appended) => {
  const bytes = new Uint8Array(keep + tail.byteLength);
  bytes.set(file.subarray(0, keep));
  bytes.set(tail, keep);
  return bytes;
};

/** The kinds of the annotations on every page of `bytes`, opened with mupdf alone; `password` unlocks a locked one. */
function kinds(bytes: Uint8Array, password = ''): string[][] {
  const doc = mupdf.Document.openDocument(bytes, 'application/pdf').asPDF()!;
  try {
    if (password) assert.ok(doc.authenticatePassword(password));
    return Array.from({ length: doc.countPages() }, (_, i) => {
      const page = doc.loadPage(i) as mupdf.PDFPage;
      const annots = page.getAnnotations();
      const found = annots.map((annot) => annot.getType());
      for (const annot of annots) annot.destroy();
      page.destroy();
      return found;
    });
  } finally {
    doc.destroy();
  }
}

function appended(result: Uint8Array | Appended): Appended {
  assert.ok(!(result instanceof Uint8Array), 'only what changed');
  return result;
}

test('a save in place writes only what changed after the file, which opens with the change', () => {
  const file = bookletPdf(2);
  engine.open(file.slice());
  engine.change(NOTE);
  const saved = appended(engine.save(null, false, true));
  assert.equal(saved.keep, file.byteLength);
  assert.ok(saved.tail.byteLength < file.byteLength / 2, 'less than the file');
  const written = join(file, saved);
  assert.deepEqual(kinds(written)[0], ['Text']);
  engine.commit(saved.tail.buffer);
  assert.deepEqual(engine.unsaved(), { steps: [], passwords: false });
});

test('a later save goes after the file as the first save left it, with the changes made since', () => {
  const file = bookletPdf(2);
  engine.open(file.slice());
  engine.change(NOTE);
  const first = appended(engine.save(null, false, true));
  const written = join(file, first);
  engine.commit(first.tail.buffer);
  engine.change(INK);
  const second = appended(engine.save(null, false, true));
  assert.equal(second.keep, written.byteLength, 'the whole file as written');
  assert.deepEqual(kinds(join(written, second)), [['Text'], ['Ink']]);
});

test('the history starts again from a save, and changes made before it is written stay changes', () => {
  const file = bookletPdf(2);
  engine.open(file.slice());
  engine.change(NOTE);
  const saved = appended(engine.save(null, false, true));
  engine.change(INK);
  engine.commit(saved.tail.buffer);
  const { steps } = engine.unsaved();
  assert.equal(steps?.length, 1, 'the ink only');
  engine.undo(false);
  assert.deepEqual(engine.unsaved(), { steps: [], passwords: false });
  assert.deepEqual(kinds(join(file, saved))[0], ['Text']);
});

test('a save not written leaves the file as it was, which the next save goes after', () => {
  const file = bookletPdf(2);
  engine.open(file.slice());
  engine.change(NOTE);
  appended(engine.save(null, false, true)); // its writing failed: no commit
  assert.equal(engine.unsaved().steps, null, 'differs from its file');
  engine.change(INK);
  const next = appended(engine.save(null, false, true));
  assert.equal(next.keep, file.byteLength);
  assert.deepEqual(kinds(join(file, next)), [['Text'], ['Ink']]);
});

test('a save that is not in place, or puts on new passwords, writes the whole file', () => {
  engine.open(bookletPdf(2));
  engine.change(NOTE);
  assert.ok(engine.save(null, false) instanceof Uint8Array, 'save as');
  assert.ok(engine.save(null, true, true) instanceof Uint8Array, 'flattened');
  engine.secure({ user: '', owner: 'owner', allow: [] });
  assert.ok(engine.save(null, false, true) instanceof Uint8Array, 'new passwords');
});

test('a locked file keeps its passwords in what changed, save after save', () => {
  const file = bookletPdf(2, 'encrypt=aes-256,user-password=user,owner-password=owner,permissions=3900');
  engine.open(file.slice());
  assert.ok(engine.password('user').ok);
  engine.change(NOTE);
  const first = appended(engine.save(null, false, true));
  const written = join(file, first);
  engine.commit(first.tail.buffer);
  engine.change(INK);
  const twice = join(written, appended(engine.save(null, false, true)));
  const doc = mupdf.Document.openDocument(twice, 'application/pdf').asPDF()!;
  assert.ok(doc.needsPassword(), 'still locked');
  doc.destroy();
  assert.deepEqual(kinds(twice, 'user'), [['Text'], ['Ink']]);
});
