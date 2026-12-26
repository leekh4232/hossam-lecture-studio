import assert from 'node:assert/strict';
import { test } from 'node:test';
import { plainPaths } from '../src/md/paths.ts';
import { single } from '../src/platform/single.ts';
import { pagesOf } from '../src/shell/pages.ts';

test('the pages an AI asks for', () => {
  assert.deepEqual(pagesOf(undefined, 9), []);
  assert.deepEqual(pagesOf(' ', 9), []);
  assert.deepEqual(pagesOf('3', 9), [3, 3]);
  assert.deepEqual(pagesOf(3, 9), [3, 3]);
  assert.deepEqual(pagesOf(' 2 - 5 ', null), [2, 5]);
});

test('pages it cannot tell are refused, not the whole text given', () => {
  for (const wrong of ['1,3', '2~5', '0', '5-2', '-3', '9-10', 'all']) assert.throws(() => pagesOf(wrong, 9), Error, wrong);
});

test('an AI is told the paths of a video as the user knows them', () => {
  // the tests run as on Windows: Node's userAgent names no Macintosh
  assert.deepEqual(plainPaths({ video: '\\\\?\\C:\\강의\\a.mp4', cover: '\\\\?\\UNC\\server\\a.jpg', about: null }), { video: 'C:\\강의\\a.mp4', cover: '\\\\server\\a.jpg', about: null });
});

test('work begun again before it ends does nothing', async () => {
  let ran = 0;
  let end = () => {};
  const work = single(async () => {
    ran += 1;
    await new Promise<void>((done) => (end = done));
    if (ran === 2) throw new Error('failed');
  });
  const first = work();
  await work();
  assert.equal(ran, 1);
  end();
  await first;
  const second = work();
  end();
  await assert.rejects(second);
  void work();
  assert.equal(ran, 3);
});
