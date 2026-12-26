// The questions of the closing window (src/shell/closing.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { closes, type Question } from '../src/shell/closing.ts';

/** Questions with the answers given, and what was asked and ended, in order. */
function asked(answers: Record<string, 'end' | 'stay' | 'nothing'>): [Question[], string[]] {
  const log: string[] = [];
  const questions = Object.entries(answers).map(([name, answer]) => async () => {
    if (answer === 'nothing') return null;
    log.push(`ask ${name}`);
    return answer === 'end' && (() => log.push(`end ${name}`));
  });
  return [questions, log];
}

test('nothing ends until every question is answered', async () => {
  const [questions, log] = asked({ cast: 'end', class: 'nothing', video: 'end' });
  assert.equal(await closes(questions), true);
  assert.deepEqual(log, ['ask cast', 'ask video', 'end cast', 'end video']);
});

test('kept open at a later question, what was let go before goes on', async () => {
  const [questions, log] = asked({ cast: 'end', video: 'stay', upload: 'end' });
  assert.equal(await closes(questions), false);
  assert.deepEqual(log, ['ask cast', 'ask video']);
});

test('with nothing to ask, the window closes', async () => {
  assert.equal(await closes(asked({ cast: 'nothing' })[0]), true);
});
