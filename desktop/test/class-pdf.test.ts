// The document of a class kept as a lecture (PC판, docs/LESSON.md 「수업을
// 강의로 저장하기」): what its file has by hand stays in it, and what is not
// saved yet is left out and told of.
import assert from 'node:assert/strict';
import { after, test } from 'node:test';
import type { Change, Color } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import * as engine from '../upstream/pdf-viewer/src/worker/engine.ts';
import { bookletPdf } from './fixtures.ts';

after(() => engine.close());

const RED: Color = [1, 0, 0];
const line = (page: number, y: number, opacity = 1): Change => ({ op: 'ink', page, strokes: [[[100.123, y], [150.456, y + 7.7], [200, y]]], color: RED, width: 2, opacity });
const mark: Change = { op: 'mark', page: 1, kind: 'Highlight', rects: [[50, 50, 150, 70]], color: RED };
const kinds = () => engine.pageRefs().map((_, i) => engine.overlay(i).annots.map(({ kind }) => kind));

/** What a lecture's document has, opened in place of the one open. */
function reopened(bytes: Uint8Array<ArrayBuffer>) {
  assert.ok(engine.open(bytes).ok);
  return kinds();
}

test('only what is not saved is left out of the lecture document', () => {
  assert.ok(engine.open(bookletPdf(2)).ok);
  engine.change(line(0, 100));
  const saved = engine.save(null, false) as Uint8Array<ArrayBuffer>;
  engine.commit(saved);
  assert.deepEqual(engine.lecture().unsaved, [[], []], 'nothing is unsaved');

  engine.change(line(1, 200, 0.35));
  engine.change(mark);
  engine.change({ op: 'note', page: 0, at: [400, 300], color: RED, contents: 'x' });
  const { bytes, unsaved } = engine.lecture();
  assert.deepEqual(unsaved[0], []);
  assert.deepEqual(unsaved[1].map(({ ref }) => ref), engine.overlay(1).annots.map(({ ref }) => ref));
  assert.ok(unsaved[1][0].opacity < 1, 'the line is the marker’s');
  // the document open is as it was
  assert.deepEqual(kinds(), [['Ink', 'Text'], ['Ink', 'Highlight']]);
  assert.deepEqual(reopened(bytes), [['Ink', 'Text'], []]);

  // a file opened anew, changed again
  assert.ok(engine.open(saved.slice()).ok);
  assert.deepEqual(engine.lecture().unsaved, [[], []]);
  engine.change(line(0, 100));
  const twice = engine.lecture();
  assert.equal(twice.unsaved[0].length, 1, 'one of two that look the same is not saved');
  assert.deepEqual(reopened(twice.bytes), [['Ink'], []]);
});
