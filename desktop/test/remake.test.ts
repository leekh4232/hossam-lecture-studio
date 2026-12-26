// A lecture made again of its draft (docs/VOICE.md): what the user changed in
// it stays, and what changed in the draft comes in.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { clashesOf, fieldsOf, makingOf, remade } from '../src/draft/remake.ts';
import type { Part } from '../src/draft/voice.ts';
import type { Fields } from '../src/lesson/lesson.ts';

const target = { area: [0.1, 0.1, 0.2, 0.2] };
const scene = (id: string, more: object = {}) => ({ id, page: 1, say: ['가나다라', '끝입니다'], steps: [{ do: 'box', target, on: '다라' }], ...more });
const draftOf = (scenes: object[], more: object = {}) => ({ format: 'hossam-lecture-draft', version: 1, title: '강의', document: 'a.pdf', about: { topic: '주제' }, scenes, ...more });
const part = (length: number): Part => ({ file: 'audio/.parts/x.wav', from: 0, to: length, wrong: null, heard: null, mic: true });
const voices = (n: number, first = 1000) => Array.from({ length: n }, () => [part(first), part(500)]);
const none = new Set<string>();
const tidy = (id: string) => id;
const idsOf = (lesson: Fields) => (lesson.scenes as Fields[]).map(({ id }) => id);
const at = (lesson: Fields, id: string) => (lesson.scenes as Fields[]).find((each) => each.id === id)!;
const put = (lesson: Fields, id: string, change: object): Fields => ({ ...lesson, scenes: (lesson.scenes as Fields[]).map((each) => (each.id === id ? { ...each, ...change } : each)) });

const value = draftOf([scene('a'), scene('b'), scene('c')]);
const files = ['.parts', 'a.wav', 'b.wav', 'c.wav'];
const first = remade({ value, parts: voices(3), lesson: null, made: null, files: ['.parts'] }, none, tidy);
/** Kept as a file is. */
const made = makingOf(JSON.stringify(first.made))!;
const moves = { steps: [{ do: 'wave', target: { area: [0.5, 0.5, 0.1, 0.1] }, start_ms: 750 }] };

test('made again of the same, it is the same', () => {
  assert.deepEqual(first.voices.map(({ file }) => file), ['audio/a.wav', 'audio/b.wav', 'audio/c.wav']);
  const again = remade({ value, parts: voices(3), lesson: first.lesson, made, files }, none, tidy);
  assert.deepEqual([again.lesson, again.made, again.voices], [first.lesson, first.made, first.voices]);
});

test('what was changed in the lecture stays, its times by the new voices', () => {
  // the title and a mark changed, a scene gone, two in another order, and a field of another program
  const edited = put({ ...first.lesson, title: '고친 제목', mine: 1 }, 'a', moves);
  const scenes = edited.scenes as Fields[];
  const lesson = { ...edited, scenes: [scenes[2], scenes[0]] };
  const again = remade({ value, parts: voices(3, 2000), lesson, made, files }, none, tidy);
  assert.deepEqual([idsOf(again.lesson), again.lesson.title, again.lesson.mine], [['c', 'a'], '고친 제목', 1]);
  const a = at(again.lesson, 'a');
  assert.deepEqual(a.steps, [{ ...moves.steps[0], start_ms: 1500 }]);
  assert.deepEqual((a.captions as Fields[]).map(({ start_ms, end_ms }) => [start_ms, end_ms]), [[0, 2350], [2350, 2850]]);
  // the next time too: still gone, still changed by the user alone
  const third = remade({ value, parts: voices(3, 2000), lesson: again.lesson, made: again.made, files }, none, tidy);
  assert.deepEqual(third.lesson, again.lesson);
  assert.deepEqual(clashesOf({ value, parts: [], lesson: again.lesson, made: again.made, files }), []);
});

test('a stroke goes as its words end in the new voice, but not before it is written', () => {
  const ink = { do: 'ink', pen: 'pen', width: 3, points: [[0.1, 0.1, 0], [0.2, 0.2, 400]], duration_ms: 400 };
  const lesson = put(first.lesson, 'a', { steps: [{ ...ink, start_ms: 200, end_ms: 900 }, { ...ink, start_ms: 200, end_ms: 700 }, { ...ink, start_ms: 200 }] });
  const strokes = (length: number) => (at(remade({ value, parts: voices(3, length), lesson, made, files }, none, tidy).lesson, 'a').steps as Fields[]).map(({ start_ms, end_ms }) => [start_ms, end_ms]);
  assert.deepEqual(strokes(2000), [[400, 1800], [400, 1400], [400, undefined]]);
  assert.deepEqual(strokes(500), [[100, 500], [100, 500], [100, undefined]]);
});

test('what was changed in the draft comes in, and is asked of where both were', () => {
  const now = draftOf([scene('a', { say: ['새 다라', '끝입니다'] }), scene('n'), scene('b', { say: ['새 다라', '끝입니다'] }), scene('c', { say: [{ say: '가나다라', unsure: '확인' }, '끝입니다'] })], { title: '새 제목' });
  const lesson = put(put(first.lesson, 'b', moves), 'c', moves);
  const what = { value: now, parts: voices(4), lesson, made, files };
  assert.deepEqual(clashesOf(what), [{ id: 'b', gone: false }]);
  const mine = remade(what, new Set(['b']), tidy);
  assert.deepEqual([idsOf(mine.lesson), mine.lesson.title], [['a', 'n', 'b', 'c'], '새 제목']);
  assert.deepEqual(at(mine.lesson, 'b'), at(lesson, 'b'));
  assert.deepEqual(mine.voices.map(({ file }) => file), ['audio/a.wav', 'audio/n.wav', 'audio/c.wav']);
  // what is only for the draft's screen is no change
  assert.deepEqual(at(mine.lesson, 'c').steps, moves.steps);
  assert.deepEqual([at(mine.lesson, 'a').text, at(mine.lesson, 'a').audio_text], ['새 다라 끝입니다', '새 다라 끝입니다']);
  // asked of again, as it is still not what the draft says
  assert.deepEqual(clashesOf({ ...what, lesson: mine.lesson, made: mine.made }), [{ id: 'b', gone: false }]);

  const theirs = remade(what, none, tidy);
  assert.equal(at(theirs.lesson, 'b').text, '새 다라 끝입니다');
  assert.deepEqual(clashesOf({ ...what, lesson: theirs.lesson, made: theirs.made }), []);
});

test('the order is the draft\'s once that changed, and one gone from it goes', () => {
  const lesson = { ...first.lesson, scenes: (first.lesson.scenes as Fields[]).toReversed() };
  const of = (ids: string[]) => idsOf(remade({ value: draftOf(ids.map((id) => scene(id))), parts: voices(ids.length), lesson, made, files }, none, tidy).lesson);
  assert.deepEqual(of(['a', 'b', 'c']), ['c', 'b', 'a']);
  assert.deepEqual(of(['b', 'a', 'c']), ['b', 'a', 'c']);
  assert.deepEqual(of(['a', 'c']), ['c', 'a']);
});

test('a scene edited in the lecture is asked of when it is gone from the draft', () => {
  const lesson = put(first.lesson, 'b', moves);
  const what = { value: draftOf([scene('a'), scene('b2'), scene('c')]), parts: voices(3), lesson, made, files };
  assert.deepEqual(clashesOf(what), [{ id: 'b', gone: true }]);
  const mine = remade(what, new Set(['b']), tidy);
  assert.deepEqual([idsOf(mine.lesson).toSorted(), at(mine.lesson, 'b')], [['a', 'b', 'b2', 'c'], at(lesson, 'b')]);
  assert.ok(!mine.voices.some(({ file }) => file === at(lesson, 'b').audio), 'its voice is not written over');
  // it is the user's from now on
  const next = { ...what, lesson: mine.lesson, made: mine.made };
  assert.deepEqual([clashesOf(next), idsOf(remade(next, none, tidy).lesson)], [[], idsOf(mine.lesson)]);
  assert.deepEqual(idsOf(remade(what, none, tidy).lesson).toSorted(), ['a', 'b2', 'c']);
});

test('a scene of the user\'s own stays, and its voice is not written over', () => {
  const mine = { id: 'mine', page: 1, audio: 'audio/b.wav' };
  const lesson = { ...first.lesson, scenes: [...(first.lesson.scenes as Fields[]).slice(0, 1), mine] };
  const again = remade({ value, parts: voices(3), lesson, made, files }, none, tidy);
  assert.deepEqual([idsOf(again.lesson), at(again.lesson, 'mine')], [['a', 'mine'], mine]);
  // scene b is made anew under another name
  const back = remade({ value, parts: voices(3), lesson: { ...first.lesson, scenes: [...(first.lesson.scenes as Fields[]), mine] }, made, files }, none, tidy);
  assert.deepEqual([at(back.lesson, 'b').audio, at(back.lesson, 'mine').audio], ['audio/b-2.wav', 'audio/b.wav']);
});

test('a making not whole is none', () => {
  for (const text of [null, '', '{', '[]', '{"draft":{}}', JSON.stringify({ ...first.made, scenes: { a: {} } }), JSON.stringify({ ...first.made, files: 1 })]) assert.equal(makingOf(text), null);
  assert.equal(fieldsOf('[1]'), null);
  // the lecture gone, all of it is made anew over the app's own voices
  const again = remade({ value, parts: voices(3), lesson: null, made, files }, none, tidy);
  assert.deepEqual(again.lesson, first.lesson);
});

test('one the app did not make is made anew, its voices left as they are', () => {
  const again = remade({ value, parts: voices(3), lesson: { ...first.lesson, title: '남의 강의' }, made: null, files }, none, tidy);
  assert.equal(again.lesson.title, '강의');
  assert.deepEqual(again.voices.map(({ file }) => file), ['audio/a-2.wav', 'audio/b-2.wav', 'audio/c-2.wav']);
});

test('a lecture behind the mark that some editors of Windows put first is read', () => {
  assert.deepEqual(fieldsOf('\ufeff{"scenes":[]}'), { scenes: [] });
  assert.equal(fieldsOf(null), null);
});
