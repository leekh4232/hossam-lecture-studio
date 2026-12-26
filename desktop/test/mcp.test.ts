import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { plainPaths } from '../src/md/paths.ts';
import { single } from '../src/platform/single.ts';
import { OPENING, pagesOf, whyNoPages } from '../src/shell/pages.ts';
import { waitWhile } from '../src/shell/wait.ts';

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

test('an AI is told why a PDF has no pages to read', () => {
  assert.match(whyNoPages('암호가 걸린 문서'), /암호를 넣어야/);
  assert.match(whyNoPages('임시 보관된 변경 있음'), /되살릴지/);
  assert.match(whyNoPages('열 수 없음'), /열지 못했습니다/);
  assert.equal(whyNoPages('불러오는 중'), OPENING);
  // the words are the viewer's own
  const viewer = readFileSync(new URL('../upstream/pdf-viewer/src/viewer/main.ts', import.meta.url), 'utf8');
  for (const sub of ['암호가 걸린 문서', '임시 보관된 변경 있음', '열 수 없음', '불러오는 중']) assert.ok(viewer.includes(`showEmpty(name, '${sub}'`), sub);
});

test('a wait ends by the clock, also where timers run late', async (t) => {
  let now = 0;
  t.mock.method(performance, 'now', () => now);
  // as in a window behind others: each timer takes half a second
  t.mock.method(globalThis, 'setTimeout', (run: () => void) => ((now += 500), queueMicrotask(run)));
  await waitWhile(() => true, 10_000);
  assert.equal(now, 10_000);
});
