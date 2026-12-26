// The formulas of Markdown by the examples both editions share (docs/MATH.md).
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { formulasIn, MathText, texOf } from '../../docs/math/math.js';
import { renderMarkdown } from '../src/md/math.ts';

type Case = { name: string; md: string; math: { tex: string; display?: boolean }[] };
const cases: Case[] = JSON.parse(readFileSync(new URL('../../docs/math/cases.json', import.meta.url), 'utf8'));

test('the formulas of every example are found, and nothing else', () => {
  for (const { name, md, math } of cases) {
    const text = new MathText();
    const hidden = text.hide(md);
    assert.deepEqual(text.formulas.map((formula) => ({ tex: texOf(formula), display: formula.display })), math.map(({ tex, display = false }) => ({ tex, display })), name);
    assert.equal(formulasIn(md).length, math.length, name);
    // what counts places in the source goes on as before
    assert.deepEqual(hidden.split('\n').map((line) => line.length), md.split('\n').map((line) => line.length), name);
  }
});

test('the renderer leaves a formula as it is written', () => {
  const html = renderMarkdown('평균은 $a_i * b_i * c_i$이고\n\n| 값 |\n| --- |\n| $|x|$ |');
  assert.equal(html.match(/\ufdd0/g)?.length, 2);
  assert.doesNotMatch(html, /<em>/);
});
