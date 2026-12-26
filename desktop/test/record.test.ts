// The order of a recording (src/shell/record-flow.ts): the presses that start,
// cancel, pause and end it, against one that ends by itself meanwhile.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { elapsed, recordable, recordName, type RecState } from '../src/platform/record-state.ts';
import { recordFlow, type Ended, type Source } from '../src/shell/record-flow.ts';

const FILE: Ended = { path: '/a.mp4', error: null };
const settle = () => new Promise((resolve) => setImmediate(resolve));
/** A promise answered from outside. */
function later<T>() {
  let answer!: (value: T) => void;
  const promise = new Promise<T>((resolve) => (answer = resolve));
  return { promise, answer };
}

/** An app whose every step waits to be answered, and what was done to it. */
function app() {
  let state: RecState = { phase: 'idle', since: 0, paused: 0, pausedAt: 0, supported: true, reason: '' };
  const did: string[] = [];
  const opened = later<Source[] | null>();
  const counted = later<boolean>();
  const paused = [later<void>(), later<void>()];
  const stopped = later<Ended | null>();
  const flow = recordFlow({
    state: () => state,
    set: (next) => (state = { ...state, ...next }),
    open: () => (did.push('open'), opened.promise),
    tellMissing: async (missing) => void did.push(`missing ${missing}`),
    count: () => (did.push('count'), { done: counted.promise, cancel: () => counted.answer(false) }),
    go: async () => void did.push('go'),
    pause: (on) => (did.push(on ? 'pause' : 'resume'), paused[on ? 0 : 1]!.promise),
    stop: () => (did.push('stop'), stopped.promise),
    closed: () => (did.push('closed'), stopped.promise),
    tellEnded: async ({ path, error }) => void did.push(`told ${path} ${error}`),
  });
  return { flow, did, opened, counted, paused, stopped, state: () => state };
}

/** One that records. */
async function recording() {
  const it = app();
  void it.flow.toggle();
  it.opened.answer([]);
  await settle();
  it.counted.answer(true);
  await settle();
  assert.equal(it.state().phase, 'recording');
  it.did.length = 0;
  return it;
}

test('a press while the range is asked for does not ask again (106)', async () => {
  const { flow, did, opened } = app();
  void flow.toggle();
  void flow.toggle();
  await settle();
  assert.deepEqual(did, ['open']);
  // called off: the next press asks anew
  opened.answer(null);
  await settle();
  void flow.toggle();
  assert.deepEqual(did, ['open', 'open']);
});

test('sources this computer has no device for are told of before the count (50)', async () => {
  const { flow, did, opened } = app();
  void flow.toggle();
  opened.answer(['mic']);
  await settle();
  assert.deepEqual(did, ['open', 'missing mic', 'count']);
});

test('no recording starts while the file of the one before is closed (48)', async () => {
  const { flow, did, stopped, state } = await recording();
  void flow.toggle();
  void flow.toggle();
  await settle();
  assert.deepEqual(did, ['stop']);
  assert.equal(state().phase, 'ending');
  assert.equal(recordName(state()), '녹화 저장 중');
  assert.equal(recordable(state()), false);
  stopped.answer(FILE);
  await settle();
  assert.deepEqual(did, ['stop', 'told /a.mp4 null']);
  assert.equal(state().phase, 'idle');
});

test('a press in the count cancels it, and the next one asks anew', async () => {
  const { flow, did, opened, stopped, state } = app();
  void flow.toggle();
  opened.answer([]);
  await settle();
  assert.equal(state().phase, 'counting');
  void flow.toggle();
  await settle();
  assert.deepEqual(did, ['open', 'count', 'stop']);
  stopped.answer({ path: null, error: null });
  await settle();
  // nothing was recorded, so nothing is told
  assert.deepEqual(did, ['open', 'count', 'stop']);
  assert.equal(state().phase, 'idle');
  void flow.toggle();
  assert.equal(did.at(-1), 'open');
});

test('a capture that ends in the count does not show as recording (49)', async () => {
  const { flow, did, opened, counted, state } = app();
  void flow.toggle();
  opened.answer([]);
  await settle();
  flow.ending();
  counted.answer(true);
  await settle();
  assert.deepEqual(did, ['open', 'count']);
  await flow.ended({ path: null, error: '끊김' });
  assert.equal(state().phase, 'idle');
  assert.deepEqual(did, ['open', 'count', 'told null 끊김']);
});

test('a press on 녹화 끝 while it ends by itself is told of once (111)', async () => {
  const { flow, did, stopped, state } = await recording();
  void flow.toggle();
  stopped.answer(null);
  await settle();
  assert.equal(state().phase, 'ending');
  await flow.ended({ path: '/a.mp4', error: '디스크' });
  assert.deepEqual(did, ['stop', 'told /a.mp4 디스크']);
  assert.equal(state().phase, 'idle');
});

test('two quick presses on 다시 시작 go on once, and the time goes on (112)', async () => {
  const { flow, did, paused, state } = await recording();
  void flow.pause();
  paused[0]!.answer();
  await settle();
  assert.equal(state().phase, 'paused');
  void flow.pause();
  void flow.pause();
  paused[1]!.answer();
  await settle();
  assert.deepEqual(did, ['pause', 'resume']);
  assert.equal(state().phase, 'recording');
  assert.ok(state().paused < 1000);
  assert.equal(elapsed(state(), state().since + state().paused + 5000), '00:05');
});

test('a page read anew while the file is closed waits for it, and goes on with one that records', async () => {
  const ending = app();
  void ending.flow.takeOver('ending', { ...ending.state(), phase: 'ending' });
  assert.equal(ending.state().phase, 'ending');
  ending.stopped.answer(FILE);
  await settle();
  assert.deepEqual(ending.did, ['closed', 'told /a.mp4 null']);
  assert.equal(ending.state().phase, 'idle');
  // one ending by itself is told by its event
  const itself = app();
  void itself.flow.takeOver('ending', null);
  itself.stopped.answer(null);
  await settle();
  assert.equal(itself.state().phase, 'ending');
  await itself.flow.ended(FILE);
  assert.equal(itself.state().phase, 'idle');

  const on = app();
  await on.flow.takeOver('recording', { ...on.state(), phase: 'recording', since: 5, paused: 2 });
  assert.deepEqual([on.state().phase, on.state().since, on.state().paused], ['recording', 5, 2]);
});
