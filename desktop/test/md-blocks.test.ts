// What a line of the pen on an md is kept with (src/md/blocks.ts): the
// document's blocks are found by a class of the renderer.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { BODY } from '../src/md/blocks.ts';
import { renderMarkdown } from '../src/md/math.ts';

test('the blocks of an md are the children of the body the renderer makes', () => {
  const html = renderMarkdown('# 제목\n\n첫 문단\n\n둘째 문단');
  const body = html.slice(html.indexOf(`<div class="${BODY}">`));
  assert.match(body, new RegExp(`^<div class="${BODY}"><h1.*</h1>\\s*<p>첫 문단</p>\\s*<p>둘째 문단</p>`));
});
