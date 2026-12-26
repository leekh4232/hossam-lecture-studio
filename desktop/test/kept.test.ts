// What the PDF viewer keeps by itself: which kept changes go with a file, and
// the bookmarks two windows changed.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { draftsFor, mergeMarks } from '../upstream/pdf-viewer/src/shared/kept.ts';

const FILE = 'a'.repeat(64);

const found = (drafts: Parameters<typeof draftsFor>[0], path?: string, file = FILE) => draftsFor(drafts, file, path).map(({ draft, as }) => [drafts.indexOf(draft), as]);

test('copies of a file each have the changes made in their own place', () => {
  const here = { id: `${FILE} 1`, keptAt: 1, path: '/a/book.pdf' };
  const there = { id: `${FILE} 2`, keptAt: 2, path: '/b/book.pdf' };
  assert.deepEqual(found([here, there], '/a/book.pdf'), [[0, 'own'], [1, 'copy']], 'its own first, though older');
  // a copy nothing was changed in: those of the others, the last kept first, which draftOf takes only while their file is away
  assert.deepEqual(found([here, there], '/c/book.pdf'), [[1, 'copy'], [0, 'copy']]);
  assert.deepEqual(found([{ ...here, passed: ['/c/book.pdf'] }], '/c/book.pdf'), [], 'opened without them before');
});

test('changes whose file changed since are told apart from those it takes', () => {
  const here = { id: `${FILE} 1`, keptAt: 9, path: '/a/book.pdf' };
  const now = 'b'.repeat(64);
  assert.deepEqual(found([here], '/a/book.pdf', now), [[0, 'changed']]);
  assert.deepEqual(found([here], '/b/book.pdf', now), [], 'another file in another place');
  assert.deepEqual(found([here, { id: `${now} 1`, keptAt: 1, path: '/a/book.pdf' }], '/a/book.pdf', now), [[1, 'own'], [0, 'changed']]);
});

test('changes kept by an earlier version, without a place, are the file’s own', () => {
  const old = { id: FILE, keptAt: 5 };
  assert.deepEqual(found([old], '/b/book.pdf'), [[0, 'own']]);
  assert.deepEqual(found([old, { id: `${FILE} 2`, keptAt: 1, path: '/b/book.pdf' }], '/b/book.pdf'), [[1, 'own'], [0, 'own']]);
  assert.deepEqual(found([old]), [[0, 'own']], 'a file whose place is not known');
});

test('bookmarks two windows changed are put together', () => {
  const mark = (page: number, title = `${page}`) => ({ page, title });
  const was = [mark(1), mark(2), mark(3)];
  // added here and there
  assert.deepEqual(mergeMarks(was, [...was, mark(4)], [...was, mark(5)]), [...was, mark(4), mark(5)]);
  // taken away here, and there
  assert.deepEqual(mergeMarks(was, [mark(2), mark(3)], [mark(1), mark(2)]), [mark(2)]);
  // renamed here, there and in both; the order is the one here
  assert.deepEqual(mergeMarks(was, [mark(3), mark(2, 'mine'), mark(1, 'mine')], [mark(1, 'theirs'), mark(2), mark(3, 'theirs')]), [mark(3, 'theirs'), mark(2, 'mine'), mark(1, 'mine')]);
  assert.deepEqual(mergeMarks([], [mark(1)], []), [mark(1)]);
});
