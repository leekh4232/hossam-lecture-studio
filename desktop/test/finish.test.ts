// What is typed on the screen of the video made (src/lesson/finish.ts) when it
// cannot be written, and a draft read anew while the user goes on
// (src/draft/review.ts, src/draft/voicing.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Reader } from '../src/draft/reader.ts';
import { Review } from '../src/draft/review.ts';

// the window's page, which the screens are in
Object.assign(globalThis, { top: {} });
const { Finish } = await import('../src/lesson/finish.ts');

const answers = (of: Record<string, unknown>) => Object.assign(globalThis, { window: { __TAURI_INTERNALS__: { invoke: async (what: string) => of[what] } } });

test('what could not be written stays as the files are read anew', async () => {
  const finish = Object.assign(Object.create(Finish.prototype), { glance: async () => '2', title: { value: '쓴 제목' }, description: { value: '' }, text: '전 제목\n', failed: true, saving: null, render() {} });
  answers({ finish_standing: { about: '' } });
  await finish.read();
  assert.equal(finish.title.value, '쓴 제목');
  // and is not what the next writing takes the file to have
  assert.equal(finish.text, '전 제목\n');
  finish.failed = false;
  assert.equal(await finish.leave(() => assert.fail()), true);
  answers({ finish_standing: { about: '새 제목\n' } });
  await finish.read();
  assert.equal(finish.title.value, '새 제목');
});

test('what was changed or typed while the draft was read is known', () => {
  const review = Object.assign(Object.create(Review.prototype), { past: { value: 1 }, panel: { contains: () => false } });
  Object.assign(globalThis, { document: { activeElement: null } });
  assert.equal(review.changedSince(1), false);
  assert.equal(review.changedSince(0), true);
  review.panel.contains = () => true;
  Object.assign(globalThis, { document: { activeElement: { dataset: { was: 'a' }, value: 'b' } } });
  assert.equal(review.changedSince(1), true);
});

test('no lecture is made of a draft that is not approved any more', async () => {
  const asked: string[] = [];
  const opened = { path: '/a/draft.json', approved: false };
  const reader = Object.assign(Object.create(Reader.prototype), { host: { opened }, parts: [[]], notice: '', busy: false, playing: null, render() {}, asked: async () => ({ lesson: { scenes: [] }, voices: [], made: {}, was: null }) });
  Object.assign(globalThis, { window: { __TAURI_INTERNALS__: { invoke: async (what: string) => asked.push(what) } } });
  await reader.make();
  assert.deepEqual(asked, []);
  assert.match(reader.notice, /다시 승인하세요/);
});
