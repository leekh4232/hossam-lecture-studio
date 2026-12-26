// The changes a lecture's editor makes (docs/LESSON.md 「장면 편집」): nothing
// it does not know is lost, and a mark points at what it is put on.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import type { Rect } from '../upstream/pdf-viewer/src/shared/protocol.ts';
import { addStep, aimAt, areaIn, dropChoice, dropScene, dropStep, moveScene, moveStroke, Past, phraseAt, putScene, putStep, putText, scenesOf, timeStroke, written } from '../src/lesson/edit.ts';
import { faultLine, read, type Act, type Scene } from '../src/lesson/lesson.ts';
import type { Shown, Word } from '../src/lesson/load.ts';
import type { Stroke } from '../src/lesson/stroke.ts';

const box: Act = { do: 'box', target: { area: [0.1, 0.1, 0.2, 0.2] } };
const file = `{
  "made_by": { "tool": "x", "list": [1, 2.5, null] },
  "scenes": [
    {
      "note": "가",
      "id": "a",
      "audio": "a.wav",
      "text": "하나",
      "steps": [
        {
          "why": 1,
          "do": "box",
          "target": {
            "area": [
              0.1,
              0.1,
              0.2,
              0.2
            ]
          }
        }
      ]
    },
    {
      "id": "b",
      "text": "둘"
    }
  ],
  "title": "강의"
}
`.replace('{ "tool": "x", "list": [1, 2.5, null] }', '{\n    "tool": "x",\n    "list": [\n      1,\n      2.5,\n      null\n    ]\n  }');

test('a change leaves all else as it was, and one taken back is the file again', () => {
  const first = JSON.parse(file);
  assert.equal(written(first), file);
  const past = new Past(first);
  past.set(putStep(past.value, 0, 0, { color: '#000000', target: { text: '하나' } }));
  past.set(putScene(past.value, 0, { chapter: '첫 챕터' }));
  assert.deepEqual(Object.keys(scenesOf(past.value)[0]), ['note', 'id', 'audio', 'text', 'steps', 'chapter']);
  assert.deepEqual(scenesOf(past.value)[0].steps, [{ why: 1, do: 'box', target: { text: '하나' }, color: '#000000' }]);
  past.set(putScene(past.value, 0, { chapter: undefined }));
  past.set(putStep(past.value, 0, 0, { color: undefined, target: box.target }));
  assert.equal(written(past.value), file);
  assert.equal(past.dirty, true);
  // written while the file was changed once more
  const writing = past.value;
  past.set(putScene(past.value, 0, { chapter: '저장하는 동안' }));
  past.keep(writing);
  assert.equal(past.dirty, true);
  past.undo(false);
  assert.equal(past.dirty, false);
  while (past.undo(false));
  assert.equal(past.value, first);
  assert.deepEqual([past.dirty, past.can(false), past.undo(true), past.can(true)], [true, false, true, true]);
  past.set(first);
  assert.equal(past.can(true), false);
  assert.equal(written(first), file);
});

test('scenes and steps come, go and change places', () => {
  const first = JSON.parse(file);
  const ids = (value: unknown) => scenesOf(value).map(({ id }) => id);
  assert.deepEqual([ids(moveScene(first, 0, 1, false)), ids(dropScene(first, 0, false)), ids(first)], [['b', 'a'], ['b'], ['a', 'b']]);
  assert.deepEqual(scenesOf(addStep(first, 1, box))[1].steps, [box]);
  assert.deepEqual(scenesOf(dropStep(first, 0, 0))[0].steps, []);
});

test('the script a voice was made of is kept once', () => {
  const first = JSON.parse(file);
  const twice = putText(putText(first, 0, '새 대본'), 0, '더 새 대본');
  assert.deepEqual([scenesOf(twice)[0].text, scenesOf(twice)[0].audio_text], ['더 새 대본', '하나']);
  assert.equal('audio_text' in scenesOf(putText(first, 1, '새 대본'))[1], false);
});

/** A page of 100×100 with two lines of words, 'a b c' and 'a d', and a picture under them. */
const word = (text: string, left: number, top: number): Word => ({ text, rects: [[left, top, left + 8, top + 8]] });
const words = [word('a', 10, 10), word('b', 20, 10), word('c', 30, 10), word('a', 10, 20), word('d', 20, 20)];
const shown = {
  words: async () => words,
  size: () => [100, 100],
  places: () => ({
    texts: async (text: string) => {
      const all = words.map((each) => each.text).join(' ');
      const found = [];
      for (let at = all.indexOf(text); at >= 0; at = all.indexOf(text, at + 1)) found.push({ around: '', hold: () => words.slice(at / 2, at / 2 + text.split(' ').length).flatMap(({ rects }) => rects) });
      return found;
    },
    pictures: async () => [{ around: '', hold: (): Rect[] => [[50, 50, 90, 90]] }],
  }),
} as unknown as Shown;

test('a mark points at the words under it, else at that part of the page or the picture', async () => {
  const aim = (rect: Rect, was?: Act & { do: 'box' }, free = false, page = 1) => aimAt(shown, { page } as Scene, [rect], { was: was?.target, free });
  assert.equal(phraseAt(words, [[21, 9, 37, 19], [9, 19, 17, 29]]), 'b c a');
  assert.deepEqual(await aim([21, 11, 36, 16]), { text: 'b c' });
  // pressed on a word, with no size
  assert.deepEqual(await aim([13, 24, 13, 24]), { text: 'a', nth: 2 });
  assert.deepEqual(await aim([21, 11, 36, 16], undefined, true), { area: [0.21, 0.11, 0.15, 0.05] });
  assert.deepEqual(await aim([60, 5, 70, 9]), { area: [0.6, 0.05, 0.1, 0.04] });
  assert.deepEqual(await aim([21, 11, 36, 16], box as Act & { do: 'box' }), { area: [0.21, 0.11, 0.15, 0.05] });
  const on = (target: object) => ({ do: 'box', target }) as Act & { do: 'box' };
  assert.deepEqual(await aim([55, 55, 95, 95], on({ picture: 1 })), { picture: 1 });
  assert.deepEqual(await aim([60, 60, 70, 80], on({ picture: 1 }), true), { picture: 1, area: [0.25, 0.25, 0.25, 0.5] });
  assert.deepEqual(await aim([60, 60, 70, 80], undefined, false, 0), { picture: 1, area: [0.25, 0.25, 0.25, 0.5] });
  await assert.rejects(aim([60, 5, 70, 9], undefined, false, 0), /글이나 그림이 있는 곳/);
  await assert.rejects(aim([10, 10, 30, 18], on({ text: 'a b' }), true, 0), /그림 위에서만/);
});

test('what is put past a side is brought back within', () => {
  assert.deepEqual(areaIn([-10, 95, 10, 115], [0, 0, 100, 100]), [0, 0.8, 0.2, 0.2]);
  assert.deepEqual(areaIn([-10, 40, 130, 40], [0, 0, 100, 100]), [0, 0.4, 1, 0.001]);
  const points = (all: [number, number][]) => ({ points: all.map(([x, y]) => [x, y, 0]) }) as Stroke;
  assert.deepEqual(moveStroke(points([[0.1, 0.5], [0.3, 0.6]]), [-50, 10], [100, 100]), [[0, 0.6, 0], [0.2, 0.7, 0]]);
  // one written past the side stays past it
  assert.deepEqual(moveStroke(points([[0.5, 0.5], [1.2, 0.5]]), [10, 0], [100, 100]), [[0.5, 0.5, 0], [1.2, 0.5, 0]]);
});

test('a scene still shows the place it took from one before', () => {
  const [a, b] = [{ text: '가' }, { text: '나' }];
  const value = { scenes: [{ id: '1' }, { id: '2', show: a }, { id: '3' }, { id: '4', quiz: {}, show: b }, { id: '5' }, { id: '6', show: b }] };
  const shows = (all: unknown) => scenesOf(all).map(({ id, show }) => [id, show]);
  assert.deepEqual(shows(dropScene(value, 1, true)), [['1', undefined], ['3', a], ['4', b], ['5', undefined], ['6', b]]);
  assert.deepEqual(shows(moveScene(value, 5, 2, true)), [['1', undefined], ['2', a], ['6', b], ['3', a], ['4', b], ['5', undefined]]);
  assert.deepEqual(shows(dropScene(value, 1, false))[1], ['3', undefined]);
});

test('a mark taken out is no more among those erased', () => {
  const x = { ...box, id: 'x' };
  const erase = (...ids: string[]) => ({ do: 'erase', ids });
  const value = { scenes: [{ steps: [x, erase('x'), erase('x', 'y')] }, { keep_marks: true, steps: [erase('x')] }, { steps: [erase('x')] }] };
  assert.deepEqual(scenesOf(dropStep(value, 0, 0)).map(({ steps }) => steps), [[erase('y')], [], [erase('x')]]);
  const twice = { scenes: [{ steps: [x, x, erase('x')] }] };
  assert.deepEqual(scenesOf(dropStep(twice, 0, 0))[0].steps, [x, erase('x')]);
});

test('a stroke written faster has its points sooner, and never goes before it is written', () => {
  const stroke = { start_ms: 100, duration_ms: 200, end_ms: 350, points: [[0.12345, 0, 0], [0, 0, 55], [0, 0, 200]] } as unknown as Stroke;
  assert.deepEqual(timeStroke(stroke, { duration_ms: 100 }), { start_ms: 100, duration_ms: 100, points: [[0.12345, 0, 0], [0, 0, 28], [0, 0, 100]], end_ms: 350 });
  assert.deepEqual(timeStroke(stroke, { start_ms: 900 }), { start_ms: 900, end_ms: 1100 });
});

test('a choice taken away leaves the answer the one it was, or none', () => {
  const quiz = { question: '?', choices: ['a', 'b', 'c'], answer: 2, explain: 'b' };
  assert.deepEqual(dropChoice(quiz, 0), { ...quiz, choices: ['b', 'c'], answer: 1 });
  assert.deepEqual(dropChoice(quiz, 2), { ...quiz, choices: ['a', 'b'], answer: 2 });
  const unanswered = dropChoice(quiz, 1);
  assert.deepEqual(unanswered, { question: '?', choices: ['a', 'c'], explain: 'b' });
  assert.deepEqual(dropChoice({ ...unanswered, choices: ['a', 'c', 'd'] }, 0), { question: '?', choices: ['c', 'd'], explain: 'b' });
  // the lecture is not saved so (editor.ts `refuses`)
  const { errors } = read({ format: 'hossam-lecture', version: 1, title: '강의', document: 'a.pdf', scenes: [{ id: 's1', text: '가', quiz: unanswered }] });
  assert.match(errors.map(faultLine).join(), /answer/);
});
