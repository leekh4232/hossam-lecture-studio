// The md viewer in a browser (browser.ts): reading a file, writing a mark into
// it, and a document that must not touch the app's page.
import assert from 'node:assert/strict';
import { readFile, writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { after, before, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import { pathToFileURL } from 'node:url';
import { renderMarkdown, renderNotebook } from '../src/md/math.ts';
import { Browser, notebook, PICTURES, skip, SVG, until, type Page } from './browser.ts';

let chrome: Browser;
if (!skip) {
  before(async () => (chrome = await Browser.launch()));
  after(() => chrome?.close());
}

const text = `document.getElementById('v-doc').textContent`;
const LONG = `${'글 '.repeat(200)}\n\n`.repeat(20);
const code = (source: string, outputs: object[] = []) => ({ cell_type: 'code', metadata: {}, execution_count: 1, source, outputs });

// ---------- reading ----------

const cp949 = Buffer.concat([Buffer.from('target '), Buffer.from([0xc7, 0xd1, 0xb1, 0xdb, 0x8c, 0x63]), Buffer.from('\n')]); // 한글똠, the last not in EUC-KR

test('CP949 and UTF-16 are read', { skip }, async () => {
  for (const [bytes, shown] of [
    [cp949, 'target 한글똠'],
    [Buffer.from('\ufeff한글 abc\n', 'utf16le'), '한글 abc'],
    [Buffer.from('\ufeff한글 abc\n', 'utf16le').swap16(), '한글 abc'],
    [Buffer.concat([Buffer.from('한글 abc '), Buffer.from([0xe9]), Buffer.from(' 끝\n')]), '한글 abc \ufffd 끝'],
  ] as const) {
    assert.ok((await chrome.inView('a.md', bytes, text)).includes(shown), shown);
  }
});

test('a notebook that cannot be read says why', { skip }, async () => {
  for (const [content, message] of [
    ['', /빈 파일/],
    ['{"cells": [', /노트북 형식/],
    ['{"worksheets": [{"cells": []}], "metadata": {}, "nbformat": 3}', /nbformat 3.*Jupyter/],
    ['{"a": 1}', /셀이 없어/],
  ] as const) {
    assert.match(await chrome.inView('a.ipynb', content, text), message);
  }
});

test('pictures with #, ? and % in the name show, and one that will not come is marked', { skip }, async () => {
  const names = ['a.b#c.svg', 'C# 1.2#d.svg', '100%DB.svg', 'e.svg'];
  const path = await chrome.file(
    'a.md',
    '![](a.b#c.svg) ![](<C# 1.2#d.svg>) ![](100%DB.svg) ![](e.svg?v=1.2)\n\n![](없음.png) ![](attachment:a.png) ![](C:\\그림\\a.png) ![](//server/share/a.png) ![](http://[a.png)\n',
  );
  for (const name of names) await writeFile(join(dirname(path), name), SVG(10));
  const page = await chrome.view(path);
  const images = `[...document.querySelectorAll('#v-doc img')]`;
  await page.until(`${images}.slice(0, 4).every((img) => img.naturalWidth === 300)`);
  await page.until(`${images}.slice(4, 8).every((img) => 'lost' in img.dataset)`);
  await page.close();
});

// ---------- links ----------

test('a link to a place of the document goes there', { skip }, async () => {
  for (const [link, heading] of [
    ['#q--a', 'Q & A'],
    ['#q-a', 'Q & A'],
    ['#100%-달성', '100% 달성'],
    ['#%EB%91%98%EC%A7%B8', '둘째'],
    ['#named', '<a name="named"></a>이름'],
  ]) {
    const top = await chrome.inView('a.md', `[x](${link})\n\n${LONG}\n# ${heading}\n\n${LONG}`, () => {
      document.querySelector<HTMLElement>('#v-doc a[href]')!.click();
      return document.querySelector('#v-doc h1')!.getBoundingClientRect().top;
    });
    assert.ok(top >= 0 && top < 60, `${link}: ${top}px`);
  }
  const top = await chrome.inView('a.md', `${LONG}\n[x](#top)\n`, () => {
    const viewer = document.getElementById('v-viewer')!;
    viewer.scrollTop = 1e6;
    document.querySelector<HTMLElement>('#v-doc a[href]')!.click();
    return viewer.scrollTop;
  });
  assert.ok(top < 20, `#top: ${top}px`);
});

// ---------- the file changes ----------

test('a file emptied while it is saved keeps the place and the folded outline; one left empty is drawn', { skip }, async () => {
  chrome.settings.set('pollSeconds', 0.5);
  const was = `# 가\n\n## 나\n\n${LONG}\n# 라\n\n## 마\n`;
  const path = await chrome.file('a.md', was);
  const page = await chrome.view(path);
  await page.run(`document.querySelector('#v-toc .v-twist[aria-expanded]').click(); document.getElementById('v-viewer').scrollTop = 500`);
  await writeFile(path, '');
  await page.run(`document.dispatchEvent(new Event('visibilitychange'))`); // looks at once
  await sleep(150);
  await writeFile(path, `${was}\n새 글\n`);
  await page.until(`${text}.includes('새 글')`);
  assert.equal(await page.run(`document.getElementById('v-viewer').scrollTop`), 500);
  assert.equal(await page.run(`[...document.querySelectorAll('#v-toc .v-node')].filter((a) => !a.hidden).map((a) => a.title).join(' ')`), '가 라 마');
  await writeFile(path, '');
  await page.until(`!${text}.trim()`);
  await page.close();
  chrome.settings.clear();
});

test('the place read is kept as the document is enlarged, or the AI draws, before its pictures are in', { skip }, async () => {
  // four pictures: a browser asks a server for six things at a time, and these wait
  const sections = Array.from({ length: 12 }, (_, i) => `# 절${i}\n\n${i > 2 && i < 7 ? `![](${i}.svg)\n\n` : ''}${'글 '.repeat(300)}\n`).join('\n');
  const path = await chrome.file('a.md', sections);
  for (let i = 3; i < 7; i++) await writeFile(join(dirname(path), `${i}.svg`), SVG(400));
  for (const act of ['zoom', 'zoom key', 'pen key', 'pen button', 'draw'] as const) {
    let page = await chrome.tab(path);
    await page.until(PICTURES);
    await page.run(`document.getElementById('v-viewer').scrollTop += document.querySelectorAll('#v-doc h1')[8].getBoundingClientRect().top - 200`);
    const was = await page.run(`document.getElementById('v-viewer').scrollTop`);
    await page.close();
    // opened anew at that place, its pictures held back
    chrome.hold('read_near');
    page = await chrome.tab(path, `sessionStorage.setItem('scroll:' + new URLSearchParams(location.search).get('file'), '${was}')`);
    if (act === 'zoom') await page.run(`hvMenu('zoom-in'), hvMenu('zoom-in')`);
    else if (act === 'zoom key') await page.run(`document.body.dispatchEvent(new KeyboardEvent('keydown', { key: '=', code: 'Equal', ctrlKey: true, bubbles: true }))`);
    else if (act === 'pen key') await page.run(`document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'p', code: 'KeyP', bubbles: true }))`);
    else if (act === 'pen button') await page.run(`document.querySelector('#strip [data-tool=pen]').dispatchEvent(new PointerEvent('pointerdown', { bubbles: true }))`);
    else await page.run(`hvDraw.play({ steps: [{ do: 'box', target: { text: '절2' }, duration_ms: 50 }] }).then(() => new Promise((done) => setTimeout(done, 200)))`);
    chrome.release();
    await page.until(PICTURES);
    await sleep(300);
    if (act !== 'draw') {
      // as when it is enlarged once they are in
      const [now, level] = await page.run(`[document.getElementById('v-viewer').scrollTop, Number(document.getElementById('v-doc').style.zoom) || 1]`);
      assert.ok(level > 1 === act.startsWith('zoom') && Math.abs(now - was * level) < 2, `${act}: ${was} × ${level}: ${now}`);
    } else {
      const now = await page.run(`[...document.querySelectorAll('#v-doc h1')][2].getBoundingClientRect().top`);
      assert.ok(now > 0 && now < 800, `draw: ${now}px`);
    }
    await page.close();
  }
});

test('a picture made after the document was opened shows', { skip }, async () => {
  chrome.settings.set('pollSeconds', 0.5);
  const path = await chrome.file('a.md', '![](a.svg)\n');
  const page = await chrome.view(path);
  await page.until(`'lost' in document.querySelector('#v-doc img').dataset`);
  await writeFile(join(dirname(path), 'a.svg'), SVG(10));
  await page.until(`document.querySelector('#v-doc img').naturalWidth === 300`);
  await page.close();
  chrome.settings.clear();
});

// ---------- marks written into the file ----------

/** Selects from `from` to the end of the last `to` in the page and presses a button of the marks; gives what the page says when nothing is written. */
async function press(page: Page, from: string, button: string, to?: string): Promise<string> {
  return page.run(
    async (from: string, button: string, to?: string) => {
      const $ = (id: string) => document.getElementById(id)!;
      const wait = async (check: () => boolean) => {
        for (let i = 0; i < 200 && !check(); i++) await new Promise((r) => setTimeout(r, 25));
        if (!check()) throw new Error(`timed out: ${check}`);
      };
      const nodes: Text[] = [];
      const walker = document.createTreeWalker($('v-doc'), NodeFilter.SHOW_TEXT);
      while (walker.nextNode()) nodes.push(walker.currentNode as Text);
      const first = nodes.find((node) => node.data.includes(from))!;
      const start = first.data.indexOf(from);
      const last = to ? nodes.findLast((node) => node.data.includes(to))! : first;
      getSelection()!.setBaseAndExtent(first, start, last, to ? last.data.lastIndexOf(to) + to.length : start + from.length);
      $('v-doc').dispatchEvent(new MouseEvent('mouseup', { bubbles: true }));
      await wait(() => !$('v-marker').hidden);
      $('v-toast').hidden = true;
      $('v-marker').querySelector<HTMLElement>(button)!.click();
      await wait(() => !$('v-toast').hidden || !first.isConnected);
      return $('v-toast').hidden ? '' : $('v-toast').textContent!;
    },
    from,
    button,
    ...(to ? [to] : []),
  );
}

/** Marks `find` in a file of `bytes`; the file after, and what the page said. */
async function mark(bytes: string | Uint8Array, { name = 'a.md', find = 'target', button = '[data-tag=b]' } = {}) {
  const path = await chrome.file(name, bytes);
  const page = await chrome.view(path);
  try {
    const said = await press(page, find, button);
    return { after: await readFile(path), said };
  } finally {
    await page.close();
  }
}

test('a file that is not UTF-8 is not written, and the page says why', { skip }, async () => {
  for (const bytes of [
    cp949,
    Buffer.concat([Buffer.from('한글 target '), Buffer.from([0xff]), Buffer.from(' 끝\n')]),
    Buffer.from('\ufeff한글 target 끝\n', 'utf16le'),
    Buffer.concat([Buffer.from('target '), Buffer.from('plain\n', 'utf16le')]),
  ]) {
    const { after, said } = await mark(bytes);
    assert.deepEqual(after, Buffer.from(bytes));
    assert.match(said, /UTF-8/);
  }
});

test('a mark changes nothing else of the file', { skip }, async () => {
  const cells = (source: string) => `\ufeff{\r\n "cells": [{"cell_type": "markdown", "metadata": {"x": "\\ud55c 1.0"}, "source": ${source}}],\r\n "metadata": {}, "nbformat": 4, "nbformat_minor": 5}\r\n`;
  for (const [name, source] of [
    ['a.md', '\ufeff# 제목\r\n\r\n한글 target 끝  \r\n둘째\n\n\n'],
    ['a.md', `${'한글'.normalize('NFD')} target 👩‍💻 끝`],
    ['a.md', '값은 $a_i * b_i$이고 target 뒤도 $c_i$ 끝\n'],
    ['a.ipynb', cells('[\r\n   "한글 target 끝\\r\\n",\r\n   "둘째"\r\n  ]')],
    ['a.ipynb', cells('["\\ud55c\\uae00 \\u003e target \\/ \\"q\\" $a_i$\\n" ,"\\ub458\\uc9f8 \\ud83c"]')],
  ]) {
    const { after, said } = await mark(source, { name });
    assert.equal(after.toString(), source.replace('target', '<b>target</b>'));
    assert.equal(said, '');
    assert.equal((await mark(after, { name, button: '#v-marker-clear' })).after.toString(), source);
  }
});

test('a mark does not break the bold text or the link around it', { skip }, async () => {
  for (const [source, find, expected] of [
    ['이것은 **중요**한 말이다.', '중요', '이것은 <mark>**중요**</mark>한 말이다.'],
    ['**아주 중요**한 말', '중요', '<strong>아주 <mark>중요</mark></strong>한 말'],
    ['**중요** 하다', '중요', '**<mark>중요</mark>** 하다'],
    ['값 $a_i$은 **중요**한 $b_i$ 말', '중요', '값 $a_i$은 <mark>**중요**</mark>한 $b_i$ 말'],
    ['<https://example.com> 끝', 'https://example.com', '<mark><https://example.com></mark> 끝'],
    ['[링크] 끝\n\n[링크]: https://example.com', '링크', '<mark>[링크]</mark> 끝\n\n[링크]: https://example.com'],
    ['AT&amp;T 회사 &lt;가&gt;', '회사', 'AT&amp;T <mark>회사</mark> &lt;가&gt;'],
    ['| a \\| b | 값 |\n|---|---|\n| x \\| **y** \\| z | 값둘 |', '값둘', '| a \\| b | 값 |\n|---|---|\n| x \\| **y** \\| z | <mark>값둘</mark> |'],
  ]) {
    const { after, said } = await mark(source, { find, button: '[data-color=yellow]' });
    assert.equal(after.toString(), expected);
    assert.equal(said, '');
  }
  const link = await mark('https://example.com/abc 끝', { find: 'example', button: '[data-color=yellow]' });
  assert.equal(link.after.toString(), 'https://example.com/abc 끝');
  assert.match(link.said, /저장하지 않았습니다/);
});

/** Presses buttons of the marks one after another, each on what is from `from` to the end of `to`; the file after each. */
async function marks(source: string, from: string, to: string, buttons: string[], name = 'a.md'): Promise<string[]> {
  const path = await chrome.file(name, source);
  const page = await chrome.view(path);
  const saved: string[] = [];
  for (const button of buttons) {
    await press(page, from, button, to);
    saved.push(await readFile(path, 'utf8'));
  }
  await page.close();
  return saved;
}

test('a mark over many paragraphs comes off with no letter of the text', { skip }, async () => {
  const bold = '[data-tag=b]';
  for (const [source, from, to, button, expected] of [
    ['<b>첫 문단입니다\n\n둘째 문단입니다</b>\n', '첫', '둘째 문단입니다', bold, '첫 문단입니다\n\n둘째 문단입니다\n'],
    ['<b>첫 문단입니다\n\n둘째 문단입니다</b>\n', '첫', '둘째 문단입니다', '#v-marker-clear', '첫 문단입니다\n\n둘째 문단입니다\n'],
    ['<b>첫 문단입니다\n\n둘째 문단입니다</b>\n', '첫', '첫 문단', bold, '첫 문단입니다\n\n둘째 문단입니다\n'],
    ['<b>첫 문단입니다\n\n둘째 문단입니다\n', '첫', '둘째 문단입니다', bold, '첫 문단입니다\n\n둘째 문단입니다\n'],
    ['<u>앞 글\n\n- 하나\n- 둘</u>\n\n뒤 글\n', '앞', '둘', '[data-tag=u]', '앞 글\n\n- 하나\n- 둘\n\n뒤 글\n'],
    ['<i>첫 문단\n\n둘째 문단\n\n셋째</i> 끝\n', '첫', '셋째', '[data-tag=i]', '첫 문단\n\n둘째 문단\n\n셋째 끝\n'],
  ]) {
    assert.deepEqual(await marks(source, from, to, [button]), [expected], source);
  }
});

test('a mark put on the end of one that goes over paragraphs stays there', { skip }, async () => {
  assert.deepEqual(await marks('<u>앞 문단\n\n**뒤** 문단</u>\n', '뒤', '문단', ['[data-tag=b]']), ['<u>앞 문단\n\n**<b>뒤</b>** <b>문단</b></u>\n']);
});

test('a mark with spaces at the ends of its tags comes off', { skip }, async () => {
  for (const [source, from, to, button, expected] of [
    ['# <b>제목 </b>\n', '제목', '제목', 'b', '# 제목 \n'],
    ['| <b>이름 </b> | <b>값 </b> |\n|---|---|\n| 가 | 나 |\n', '이름', '이름', 'b', '| 이름  | <b>값 </b> |\n|---|---|\n| 가 | 나 |\n'],
    ['- <b> 항목</b>\n', '항목', '항목', 'b', '-  항목\n'],
    ['<u>첫 줄  </u>\n둘째 줄\n', '첫', '첫 줄  ', 'u', '첫 줄  \n둘째 줄\n'],
    ['<mark>**해설: **</mark> 내용입니다\n', '**해설', ': **', '', '**해설: ** 내용입니다\n'],
  ]) {
    assert.deepEqual(await marks(source, from, to, [button ? `[data-tag=${button}]` : '#v-marker-clear']), [expected], source);
  }
});

test('a mark on some paragraphs of one over many leaves the others marked', { skip }, async () => {
  const bold = ['[data-tag=b]'];
  assert.deepEqual(await marks('<b>첫 문단\n\n둘째 문단</b>\n\n셋째 문단\n', '둘째', '셋째 문단', bold), ['<b>첫 문단\n\n둘째 문단</b>\n\n<b>셋째 문단</b>\n']);
  assert.deepEqual(await marks('보통 글\n\n<b>첫 문단\n\n둘째 문단</b>\n', '보통', '둘째', bold), ['<b>보통 글</b>\n\n<b>첫 문단\n\n둘째 문단</b>\n']);
});

test('a mark goes on the very word selected, whatever stands before it', { skip }, async () => {
  for (const [source, find, expected] of [
    ['R&amp;D 비용 $x$ 는 target 이다', 'target', 'R&amp;D 비용 $x$ 는 <b>target</b> 이다'],
    ['R&amp;D $x$ 100 200 100 &lt; $y$ 300', '200', 'R&amp;D $x$ 100 <b>200</b> 100 &lt; $y$ 300'],
    ['R&amp;D $x$ 100 200 100 &lt; $y$ 300', '300', 'R&amp;D $x$ 100 200 100 &lt; $y$ <b>300</b>'],
    ['| 가 | 나 |\n|---|---|\n| P(A\\|B) = $p$ 는 target | 끝 |', 'target', '| 가 | 나 |\n|---|---|\n| P(A\\|B) = $p$ 는 <b>target</b> | 끝 |'],
    ['&amp; $x$ 가\n둘째 &amp; $y$ target 줄', 'target', '&amp; $x$ 가\n둘째 &amp; $y$ <b>target</b> 줄'],
    ['이것은 Q&A; 시간', 'A', '이것은 Q&<b>A</b>; 시간'],
    ['a &nosuch; target', 'target', 'a &nosuch; <b>target</b>'],
    ['R&amp;D $\\href{a}{b}$ 끝', '$\\href{a}{b}$', 'R&amp;D <b>$\\href{a}{b}$</b> 끝'],
    ['&copyleft; target', 'target', '&copyleft; <b>target</b>'],
  ]) {
    const { after, said } = await mark(source, { find });
    assert.equal(after.toString(), expected);
    assert.equal(said, '');
  }
});

test('an underline is not ended by a </u> that closes nothing', { skip }, async () => {
  assert.deepEqual(await marks('가 </u> 나 다 라', '가', '다', ['[data-tag=u]', '[data-tag=u]']), ['<u>가  나 다</u> 라', '가  나 다 라']);
  assert.deepEqual(await marks('가 <!-- 메모 </u> 메모 --> 나 </u> 다', '가', '다', ['[data-tag=u]']), ['<u>가 <!-- 메모 </u> 메모 --> 나  다</u>']);
  assert.deepEqual(await marks('가 `</u>` 나 다', '가', '나', ['[data-tag=u]']), ['<u>가 `</u>` 나</u> 다']);
});

test('a tag left open in a cell of a notebook ends with the cell', { skip }, async () => {
  const cells = (...sources: string[]) => notebook(...sources.map((source) => ({ cell_type: 'markdown', metadata: {}, source })));
  const source = cells('<b>안 닫은 글', '뒤의 target 글', '<u>셋째');
  const bold = '[data-tag=b]';
  assert.deepEqual(await marks(source, 'target', 'target', [bold, bold], 'a.ipynb'), [cells('<b>안 닫은 글', '뒤의 <b>target</b> 글', '<u>셋째'), source]);
  assert.deepEqual(await marks(source, '안', '닫은 글', [bold], 'a.ipynb').then(([after]) => JSON.parse(after).cells[0].source), '안 닫은 글');
});

// Stretches of a document marked one after another: without the marks the file reads as it did.
test('marks at random keep the document as it reads', { skip }, async () => {
  const mixed = `# 제목 **굵게**는 $x_1$

이것은 **중요**한 말이고 ***아주 중요***하며 *기울임*은 _밑줄_ 이다. ~~지움~~은 \\*별표\\* 와 \`코드\`를 **\`섞은\` 글**로.
둘째 줄은 **값 $a_i * b_i$: ** 뒤에 AT&amp;T &lt;가&gt; <u>원래 **밑줄**</u>과 <b>굵은</b>글.

$$
\\sum_i a_i * b_i
$$

- 목록 **하나**의 <https://example.com/a?b=c&d=e> 와 https://example.com/abc 끝
  - 안쪽 [링크 **글**](https://example.com "제목")의 [참조], [참조][], [다른 글][참조]

> 인용 **글**이
> 두 줄로 *이어*진다 $c_i$ 끝

| 이름 | a \\| b |
|---|:-:|
| **값**은 | x \\| **y** \\| &amp; z |
| \`p \\| q\` | $|x|$ [가](b.md)**나**다 |

[참조]: https://example.com/ref
`;
  const cells = (texts: string[]) => notebook(...texts.map((source) => ({ cell_type: 'markdown', metadata: {}, source })));
  const shape = (name: string, saved: string) =>
    (name.endsWith('.md') ? renderMarkdown(saved) : renderNotebook(JSON.parse(saved))).replace(/<\/?(?:b|i|u|mark)(?:\s[^>]*)?>/g, '');
  for (const [name, content, seed] of [['a.md', mixed, 1], ['a.md', mixed, 2], ['a.md', mixed, 3], ['a.ipynb', cells(mixed.split('\n\n')), 4]] as const) {
    const path = await chrome.file(name, content);
    const page = await chrome.view(path);
    let at: number = seed;
    let [saved, written] = [content as string, 0];
    for (let round = 0; round < 80; round++) {
      const done = await page.run(markSomewhere, (at = (at * 48271) % 2147483647));
      const now = await readFile(path, 'utf8');
      if (!done) assert.equal(now, saved);
      else {
        written++;
        assert.equal(shape(name, now), shape(name, content), `${name} ${seed} ${round}\n${saved}\n${now}`);
      }
      saved = now;
    }
    assert.ok(written > 25, `${written} written`);
    await page.close();
  }
});

/** In the page: marks a stretch of the text that `seed` picks; whether the file was written. */
async function markSomewhere(seed: number): Promise<boolean> {
  const random = (n: number) => (seed = (seed * 48271) % 2147483647) % n;
  const $ = (id: string) => document.getElementById(id)!;
  const nodes: Text[] = [];
  const walker = document.createTreeWalker($('v-doc'), NodeFilter.SHOW_TEXT);
  while (walker.nextNode()) if ((walker.currentNode as Text).data.trim()) nodes.push(walker.currentNode as Text);
  const first = random(nodes.length);
  const last = Math.min(nodes.length - 1, first + random(3));
  const from = random(2) ? 0 : random(nodes[first].length);
  const to = random(2) ? nodes[last].length : random(nodes[last].length + 1);
  if (first === last && from >= to) return false;
  getSelection()!.setBaseAndExtent(nodes[first], from, nodes[last], to);
  $('v-doc').dispatchEvent(new MouseEvent('mouseup', { bubbles: true }));
  for (let i = 0; i < 3; i++) await new Promise((r) => setTimeout(r));
  if ($('v-marker').hidden) return false;
  const buttons = [...$('v-marker').querySelectorAll<HTMLButtonElement>('button:not(:disabled)')];
  $('v-toast').hidden = true;
  const drawn = $('v-doc').firstElementChild!;
  buttons[random(buttons.length)].click();
  for (let i = 0; i < 1000 && drawn.isConnected && $('v-toast').hidden; i++) await new Promise((r) => setTimeout(r, 5));
  if (drawn.isConnected && $('v-toast').hidden) throw new Error('nothing came of the button');
  return !drawn.isConnected;
}

test('what another program wrote meanwhile is kept', { skip }, async () => {
  chrome.settings.set('liveReload', false);
  const path = await chrome.file('a.md', '한글 target 끝\n');
  const page = await chrome.view(path);
  await writeFile(path, '다른 프로그램이 쓴 target\n');
  assert.match(await press(page, 'target', '[data-tag=b]'), /바뀌었습니다/);
  assert.equal(await readFile(path, 'utf8'), '다른 프로그램이 쓴 target\n');
  await page.until(`${text}.includes('다른 프로그램')`); // drawn again even when nothing is watched
  await page.close();
  chrome.settings.clear();
});

// ---------- the document's HTML ----------

test('HTML of a document stays inside the document', { skip }, async () => {
  const html = [
    '<meta http-equiv="refresh" content="0;url=https://example.invalid/">',
    '<base href="https://example.invalid/">',
    '<link rel="stylesheet" href="https://example.invalid/a.css">',
    '<iframe src="https://example.invalid/"></iframe><object data="x"></object><embed src="x">',
    '<form action="https://example.invalid/"><b>양식 글</b><button>보내기</button><input name="childNodes"><input name="replaceWith"><input name="parentNode"></form>',
    '<style>#v-viewer { display: none !important } } #v-paper { display: none } p { color: rgb(1, 2, 3) }</style>',
    '<p>본문 글</p>',
  ].join('\n');
  const output = { output_type: 'display_data', metadata: {}, data: { 'text/html': html } };
  for (const [name, content] of [['a.md', html], ['a.ipynb', notebook(code('', [output]))]]) {
    const got = await chrome.inView(name, content, async () => {
      await new Promise((r) => setTimeout(r, 500));
      const doc = document.getElementById('v-doc')!;
      return {
        there: location.pathname,
        shown: ['v-viewer', 'v-paper'].every((id) => getComputedStyle(document.getElementById(id)!).display !== 'none'),
        color: getComputedStyle([...doc.querySelectorAll('p')].at(-1)!).color,
        left: doc.querySelectorAll('meta, base, link, iframe, object, embed, form').length,
        text: doc.textContent!.includes('양식 글'),
      };
    });
    assert.deepEqual(got, { there: '/md/lesson.html', shown: true, color: 'rgb(1, 2, 3)', left: 0, text: true });
  }
});

// ---------- tables and code ----------

test('columns keep their alignment and a wide table stays on the page', { skip }, async () => {
  const table = `| 가 | 나 | 다 |\n|:-:|--:|---|\n| 1 | 2 | 3 |\n\n| ${'a'.repeat(120)} | \`${'b'.repeat(120)}\` |\n|---|---|\n| \`${'c'.repeat(120)}\` | d |\n`;
  for (const docStyle of ['notepdf', 'academic']) {
    chrome.settings.set('docStyle', docStyle);
    const [aligned, over] = await chrome.inView('a.md', table, () => {
      const [, wide] = document.querySelectorAll<HTMLElement>('#v-doc table');
      return [[...document.querySelectorAll('#v-doc td')].slice(0, 3).map((td) => getComputedStyle(td).textAlign.replace('-webkit-', '')), wide.offsetWidth - wide.parentElement!.clientWidth];
    });
    assert.deepEqual(aligned, ['center', 'right', 'left'], docStyle);
    assert.ok(over <= 0, `${over}px`);
  }
  chrome.settings.clear();
});

test('line numbers stay beside their lines when a line wraps', { skip }, async () => {
  chrome.settings.set('showLineNumbers', 'on');
  const [number, line] = await chrome.inView('a.ipynb', notebook(code(`a = 1\nlong = "${'글자 '.repeat(200)}"\nb = 2`)), () => {
    const range = document.createRange();
    const walker = document.createTreeWalker(document.querySelector('#v-doc pre.hljs')!, NodeFilter.SHOW_TEXT);
    let last: Node;
    while (walker.nextNode()) last = walker.currentNode;
    range.selectNodeContents(last!);
    return [document.querySelector('.jp-LineNumber[data-line="3"]')!.getBoundingClientRect().top, range.getBoundingClientRect().top];
  });
  chrome.settings.clear();
  assert.ok(Math.abs(number - line) < 4, `${number} ${line}`);
});

// ---------- 「PDF로 내보내기」 ----------

test('lines go with their list item, table row and paragraph, and a lost picture is not waited for', { skip }, async () => {
  const path = await chrome.file('a.md', '# 제목\n\n![](없음.png) ![](attachment:a.png)\n\n둘째 문단\n\n- 하나\n- 둘\n  - 안쪽\n\n| 가 | 나 |\n|---|---|\n| 다 | 라 |\n');
  const page = await chrome.open(`md/export.html?file=${encodeURIComponent(pathToFileURL(path).href)}`);
  await page.until(`document.title === 'a.md'`);
  const began = Date.now();
  const stroke = (text: string) => ({ tool: 'pen', color: '#000', width: 2, opacity: 1, points: [[0, 0], [0.5, 4]], at: { index: -1, text } });
  await page.run((strokes: unknown[]) => void Object.assign(window, { __hvExport: { column: 700, zoom: 1, open: [], strokes } }), ['둘째 문단', '안쪽', '다\n라'].map(stroke));
  await page.until(`document.querySelectorAll('.hv-ink-print').length === 3`);
  assert.ok(Date.now() - began < 5000, `${Date.now() - began}ms`);
  const lines = await page.run(() =>
    [...document.querySelectorAll('.hv-ink-print')].map((svg) => {
      const [on, at] = [svg.closest('p, li, tr')!, svg.querySelector('path')!].map((el) => el.getBoundingClientRect());
      return [svg.parentElement!.tagName, svg.parentElement!.innerText.trim(), Math.abs(at.top - on.top) < 2 && Math.abs(at.left - on.left) < 2, Math.round((at.width / on.width) * 10)];
    }),
  );
  assert.deepEqual(lines, [['P', '둘째 문단', true, 5], ['LI', '안쪽', true, 5], ['TD', '다', true, 5]]);
  await page.close();
});

// ---------- the settings page ----------

test('the settings page puts an emptied number back, and all back once the user agrees', { skip }, async () => {
  chrome.settings.set('baseFontSize', 24);
  const page = await chrome.open('md/options.html');
  await page.until(`document.getElementById('f-baseFontSize')?.value === '24'`);
  await page.run(`{ const el = document.getElementById('f-baseFontSize'); el.value = ''; el.dispatchEvent(new Event('change')); }`);
  await until('the default kept', async () => chrome.settings.get('baseFontSize') !== 24);
  assert.equal(await page.run(`document.getElementById('f-baseFontSize').value`), String(chrome.settings.get('baseFontSize')));

  chrome.settings.set('theme', 'nord');
  const reset = `document.getElementById('reset').click()`;
  await page.run(reset);
  await until('the question', async () => chrome.asked.length === 1);
  await sleep(200);
  assert.equal(chrome.settings.get('theme'), 'nord');
  chrome.answer = '되돌리기';
  await page.run(reset);
  await until('all put back', async () => chrome.settings.size === 0);
  await page.close();
});

test('the side panels of an open document close as the settings are put back', { skip }, async () => {
  chrome.settings.set('leftOpen', true).set('rightOpen', true).set('fontScale', 1.5);
  chrome.answer = '되돌리기';
  const page = await chrome.tab(await chrome.file('a.md', '# 가\n'));
  const open = `['left', 'right'].map((side) => document.getElementById('v-toggle-' + side).getAttribute('aria-pressed')).join()`;
  await page.until(`${open} === 'true,true'`);
  // the settings page stands in the window beside the tab
  await page.run(`document.body.append(Object.assign(document.createElement('iframe'), { src: '/md/options.html', id: 'options' }))`);
  await page.until(`document.getElementById('options').contentDocument.getElementById('f-baseFontSize')?.value`);
  await page.run(`document.getElementById('options').contentDocument.getElementById('reset').click()`);
  await page.until(`${open} === 'false,false'`);
  await page.close();
  chrome.settings.clear();
});
