// What takes the user's approval of a draft back (docs/DRAFT.md 「승인」), and
// where the scenes changed are told.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { changesSince } from '../src/draft/approval.ts';
import { OpenedDraft } from '../src/draft/load.ts';

const scene = (id: string, more: object = {}) => ({ id, page: 1, say: ['말', { say: '숫자는 삼', text: '숫자는 3', sources: ['a'] }], steps: [{ do: 'box', target: { text: '말' }, on: '말' }], ...more });
const draft = (more: object = {}) => ({ format: 'hossam-lecture-draft', version: 1, title: '강의', document: 'a.pdf', about: { topic: '주제' }, sources: [{ id: 'a', title: '자료' }, { id: 'b', title: '안 쓴 자료' }], scenes: ['s1', 's2', 's3', 's4'].map((id) => scene(id)), ...more });
const approved = JSON.stringify(draft());
const since = (now: unknown, sameFiles = true) => {
  const { whole, scenes } = changesSince(approved, now, sameFiles);
  return [whole.length, [...scenes].sort().join()];
};
const withScene = (more: object) => draft({ scenes: [scene('s1'), scene('s2', more), scene('s3'), scene('s4')] });

test('what does not change the lecture leaves its approval', () => {
  assert.deepEqual(since(draft()), [0, '']);
  // the order of the fields, and a sentence written as a field of its own
  const turned = Object.fromEntries(Object.entries(scene('s2')).reverse());
  assert.deepEqual(since(draft({ scenes: [scene('s1'), { ...turned, say: [{ say: '말' }, { sources: ['a'], text: '숫자는 3', say: '숫자는 삼' }] }, scene('s3'), scene('s4')] })), [0, '']);
  assert.deepEqual(since(draft({ about: { topic: '다른 주제' }, mood: 1 })), [0, '']);
  assert.deepEqual(since(withScene({ note: '더 짧게', mood: 1 })), [0, '']);
  assert.deepEqual(since(withScene({ steps: [{ do: 'box', mood: 1, target: { text: '말', mood: 1 }, on: '말' }] })), [0, '']);
  assert.deepEqual(since(draft({ sources: [{ id: 'a', title: '자료' }, { id: 'b', title: '바뀐 자료' }] })), [0, '']);
});

test('what changes it is told of by its scene, or of the whole', () => {
  for (const more of [{ page: 2 }, { say: ['다른 말'] }, { lead_ms: 1 }, { keep_marks: true }, { chapter: '장' }, { quiz: {} }, { steps: [] }, { steps: [{ do: 'box', target: { text: '말', nth: 2 }, on: '말' }] }, { steps: [{ do: 'box', target: { text: '말' }, on: '숫자' }] }, { say: ['말', { say: '숫자는 삼', text: '숫자는 3', sources: ['a'], unsure: '모름' }] }]) {
    assert.deepEqual(since(withScene(more)), [0, 's2'], JSON.stringify(more));
  }
  assert.deepEqual(since(draft({ title: '다른 강의' })), [1, '']);
  assert.deepEqual(since(draft({ video: { width: 1280 } })), [1, '']);
  assert.deepEqual(since(draft({ document: 'b.pdf' })), [1, 's1,s2,s3,s4']);
  assert.deepEqual(since(draft(), false), [1, 's1,s2,s3,s4']);
  assert.deepEqual(since(draft({ sources: [{ id: 'a', title: '바뀐 자료' }] })), [0, 's1,s2,s3,s4']);
});

test('scenes that came, went and moved', () => {
  const inOrder = (...ids: string[]) => since(draft({ scenes: ids.map((id) => scene(id)) }));
  assert.deepEqual(inOrder('s1', 's2', 'new', 's3', 's4'), [0, 'new']);
  assert.deepEqual(inOrder('s1', 's3', 's4'), [1, '']);
  assert.deepEqual(inOrder('s4', 's1', 's2', 's3'), [0, 's4']);
  assert.deepEqual(inOrder('s2', 's3', 's4', 's1'), [0, 's1']);
  assert.deepEqual(since(draft({ scenes: [] })), [4, '']);
  assert.deepEqual(since(3), [6, '']);
});

test('a scene of no id, or of one that another has, is not what was approved', () => {
  const all = draft().scenes;
  const { id: _, ...unnamed } = scene('x', { say: ['승인하지 않은 말'] });
  assert.deepEqual(since(draft({ scenes: [...all, unnamed] })), [1, '']);
  assert.deepEqual(since(draft({ scenes: [scene('s1', { say: ['승인하지 않은 말'] }), ...all] })), [1, '']);
  assert.deepEqual(since(draft({ scenes: [...all, 1] })), [1, '']);
});

test('a draft with errors is not approved, but for its code that waits for a leave', () => {
  const approvedWith = (errors: number, asks = false) => {
    const opened = Object.assign(Object.create(OpenedDraft.prototype) as OpenedDraft, { asks, errors: Array.from({ length: errors }, () => ({ scene: null, message: '' })), changes: { whole: [], scenes: new Set<string>() } });
    return opened.approved;
  };
  assert.deepEqual([approvedWith(0), approvedWith(1), approvedWith(1, true), approvedWith(2, true)], [true, false, true, false]);
});
