// The HTML the md viewer's renderer makes, as the app calls it (src/md/math.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { renderMarkdown, renderNotebook } from '../src/md/math.ts';

test('a picture of an output given as a list of lines is drawn', () => {
  for (const mime of ['image/png', 'image/jpeg']) {
    const output = { output_type: 'display_data', metadata: {}, data: { [mime]: ['aGVs\n', 'bG8=\n'] } };
    const html = renderNotebook({ cells: [{ cell_type: 'code', source: '', outputs: [output] } as never] });
    assert.match(html, new RegExp(`src="data:${mime};base64,aGVs\\s?bG8="`));
  }
});

test('text between two rules is shown, and front matter is not', () => {
  for (const [source, ...words] of [
    ['---\n\n# 제목\n\n첫 문단\n\n---\n\n둘째\n', '제목', '첫 문단', '둘째'],
    ['---\n# 제목\n첫 문단\n---\n둘째\n', '제목', '첫 문단', '둘째'],
    ['# 글\n\n---\nNote: 꼭 읽을 것\n---\n\n끝\n', '꼭 읽을 것', '끝'],
  ]) {
    const html = renderMarkdown(source);
    for (const word of words) assert.ok(html.includes(word), `${word} of ${source}`);
  }
  for (const source of ['---\ntitle: HIDE\ntags:\n- HIDE\n---\n\n# 본문\n', '---\n제목: HIDE\n---\n\n# 본문\n', '# 본문\n\n---\nlayout: HIDE\n---\n\n가\n']) {
    const html = renderMarkdown(source);
    assert.doesNotMatch(html, /HIDE/, source);
    assert.match(html, /본문/, source);
  }
});

test('a document with a very large picture in it is drawn, its formulas too', () => {
  const html = renderMarkdown(`제목\n===\n\n![](data:image/png;base64,${'A'.repeat(15e6)})\n\n값은 $a_i$\n`, { sourceMap: true });
  assert.ok(html.includes('<img src="data:image/png'));
  assert.match(html.slice(0, 200), /<h1>.*제목/);
  assert.match(html.slice(-200), /\ufdd0/);
});
