// The lines of a question with formulas in it (docs/MATH.md 「멈춤 문제」).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { wrap, wrapped, type Part } from '../src/lesson/quiz.ts';

/** Every letter is 1 wide. */
const context = { measureText: (text: string) => ({ width: text.length }) } as CanvasRenderingContext2D;
const formula = (name: string, width: number): Part => ({ formula: { name, width, up: 1, down: 0, draw() {} }, size: 1 });
const lines = (parts: Part[], width: number) => wrapped(context, parts, width, true).map((line) => line.map((part) => (typeof part === 'string' ? part : `[${part.formula.name}]`)).join(''));

test('text goes on lines at its spaces and where it says, a long word cut', () => {
  assert.deepEqual(wrap(context, '가나 다라 마바', 6), ['가나 다라', '마바']);
  assert.deepEqual(wrap(context, ' 하나\n\n둘 \n', 9), ['하나', '', '둘', '']);
  assert.deepEqual(wrap(context, '가 나다라마바사', 4), ['가', '나다라마바사']);
  assert.deepEqual(wrap(context, '가 나다라마바사', 4, true), ['가 나다', '라마바사']);
});

test('a formula stays whole, with the letters it touches', () => {
  assert.deepEqual(lines(['평균 ', formula('x', 3), '의 뜻'], 6), ['평균', '[x]의 뜻']);
  assert.deepEqual(lines(['평균 ', formula('x', 3), '의 뜻\n', formula('y', 2)], 20), ['평균 [x]의 뜻', '[y]']);
  // the word they make is too long for a line
  assert.deepEqual(lines(['가나', formula('x', 5), '다라'], 6), ['가나', '[x]다', '라']);
});
