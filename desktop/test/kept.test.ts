// What the PDF viewer keeps by itself: which kept changes go with a file, and
// the bookmarks two windows changed.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { draftFor, mergeMarks } from '../upstream/pdf-viewer/src/shared/kept.ts';

const FILE = 'a'.repeat(64);

test('copies of a file each have the changes made in their own place', () => {
  const here = { id: `${FILE} 1`, keptAt: 1, path: '/a/book.pdf' };
  const there = { id: `${FILE} 2`, keptAt: 2, path: '/b/book.pdf' };
  assert.equal(draftFor([here, there], FILE, '/a/book.pdf'), here);
  assert.equal(draftFor([here, there], FILE, '/b/book.pdf'), there);
  assert.equal(draftFor([here, there], FILE, '/c/book.pdf'), undefined, 'a copy nothing was changed in');
  assert.equal(draftFor([here], 'b'.repeat(64), '/a/book.pdf'), undefined, 'another file in its place');
});

test('changes kept by an earlier version, and those of a file moved since, are still found', () => {
  const old = { id: FILE, keptAt: 5 };
  const moved = { id: `${FILE} 1`, keptAt: 3, path: '/a/book.pdf', gone: true };
  const here = { id: `${FILE} 2`, keptAt: 1, path: '/b/book.pdf' };
  assert.equal(draftFor([old], FILE, '/b/book.pdf'), old);
  assert.equal(draftFor([moved], FILE, '/b/book.pdf'), moved);
  assert.equal(draftFor([old, moved, here], FILE, '/b/book.pdf'), here, 'the file’s own come first, though older');
  assert.equal(draftFor([old, moved], FILE), old, 'the last kept, for a file whose place is not known');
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
