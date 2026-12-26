// The lines of the pen on an md or a notebook in a browser (browser.ts): each
// stays with the text it was drawn at as that flows again or is written anew.
import assert from 'node:assert/strict';
import { writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { after, before, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import { follow } from '../src/md/blocks.ts';
import { Browser, notebook, PICTURES, skip, SVG, until, type Page } from './browser.ts';

let chrome: Browser;
if (!skip) {
  before(async () => (chrome = await Browser.launch()));
  after(() => chrome?.close());
}

test('a block is followed through a change by its place among those alike', () => {
  for (const [was, index, now, at] of [
    ['a b c', 1, 'x a b c', 2],
    ['a b c', 1, 'a c', -1],
    ['a b c', 1, 'a x c', -1],
    ['= = =', 1, 'x = = =', 2],
    ['= = =', 2, '= = = x', 2],
    ['p = q =', 3, 'x p = q = y', 4], // changed at both ends
    ['p = q = r', 3, 'x p = = q = r y', 5], // one more alike: known by those beside it
    ['p = q = r', 1, 'x = y = = z', -1],
    ['a b', 1, 'b a', 0],
  ] as const) {
    assert.equal(follow(was.split(' '), index, now.split(' ')), at, `${was} ${index} → ${now}`);
  }
});

/** In the page: what the tests call as `ink`. */
function helpers() {
  const $ = (selector: string) => document.querySelector<HTMLElement>(selector)!;
  const frame = () => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done)));
  /** The box of the `nth` place of the document with `find`, a text, a picture (`#1` the first) or what a selector after `>` gives. */
  const box = (find: string, nth = 0): DOMRect => {
    if (find[0] === '#') return document.querySelectorAll('#v-doc img')[Number(find.slice(1)) - 1].getBoundingClientRect();
    if (find[0] === '>') return document.querySelectorAll(`#v-doc ${find.slice(1)}`)[nth].getBoundingClientRect();
    const walker = document.createTreeWalker($('#v-doc'), NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      const at = (walker.currentNode as Text).data.indexOf(find);
      if (at < 0 || nth--) continue;
      const range = document.createRange();
      range.setStart(walker.currentNode, at);
      range.setEnd(walker.currentNode, at + find.length);
      return range.getBoundingClientRect();
    }
    throw new Error(`no ${find}`);
  };
  Element.prototype.setPointerCapture = () => {};
  const ink = {
    box,
    /** Draws a line under each place, all with the pen. */
    async under(...places: [string, number?][]) {
      $('#strip [data-tool=pen]').click();
      for (const place of places) {
        ($('#v-viewer') as HTMLElement).scrollTop += box(...place).top - 300;
        await frame();
        const { left, bottom, width } = box(...place);
        const at = (type: string, x: number) =>
          $('.hv-ink').dispatchEvent(new PointerEvent(type, { bubbles: true, cancelable: true, pointerId: 9, pointerType: 'pen', button: 0, buttons: 1, clientX: x, clientY: bottom }));
        at('pointerdown', left);
        at('pointermove', left + width / 2);
        at('pointermove', left + width);
        at('pointerup', left + width);
      }
      $('#modes [data-mode=view]').click();
    },
    lines: () => [...document.querySelectorAll('.hv-ink > path')].map((path) => path.getBoundingClientRect()),
    /** How far each line is from under its place, down and to the right. */
    async off(...places: [string, number?][]) {
      await frame();
      const lines = ink.lines();
      return places.map((place, i) => {
        const [on, line] = [box(...place), lines[i]];
        return line ? [line.top + line.height / 2 - on.bottom, line.left - on.left].map(Math.round) : null;
      });
    },
  };
  Object.assign(window, { ink });
}

type Place = [string, number?];
/** Each line comes to be under its place, once what moves the text is over; across it keeps its share of the width. */
async function near(page: Page, places: Place[], what: string, slack = 5): Promise<void> {
  let got: ([number, number] | null)[] = [];
  for (let i = 0; i < 20; i++) {
    got = await page.run(`ink.off(...${JSON.stringify(places)})`);
    if (got.every((each) => each && Math.abs(each[0]) <= slack && Math.abs(each[1]) <= 40)) return;
    await sleep(100);
  }
  assert.fail(`${what}: ${JSON.stringify(got)}`);
}
const pressing = (selector: string) => `document.querySelector(${JSON.stringify(selector)}).click()`;

const filler = '긴 글이 줄을 바꾸며 이어집니다. '.repeat(14);
const list = `- 바깥 항목 ${filler}\n  - 안쪽 하나 ${filler}\n  - 안쪽 둘\n- 다음 항목\n`;
const quote = `> 인용의 처음 ${filler}\n>\n> - 인용 속 항목 ${filler}\n>\n> 인용의 마지막 문단\n`;
const table = '<table><thead><tr><th>이름</th><th>값</th></tr></thead><tbody>' + Array.from({ length: 6 }, (_, i) => `<tr><td>줄${i}</td><td>같은 값</td></tr>`).join('') + '</tbody></table>';
const cell = (cell_type: string, source: string, outputs?: object[]) => ({ cell_type, metadata: {}, source, ...(outputs && { execution_count: 1, outputs }) });
const data = (type: string, value: string) => ({ output_type: 'execute_result', execution_count: 1, metadata: {}, data: { [type]: value } });

test('a line stays with its text as the document flows again', { skip }, async () => {
  for (const [name, content, places] of [
    ['a.md', `# 제목\n\n${filler}\n\n${list}\n${quote}\n<div>묶음의 글 ${filler}<p>묶음 속 문단</p></div>\n\n끝 문단\n`, [['바깥 항목'], ['안쪽 하나'], ['안쪽 둘'], ['다음 항목'], ['인용의 처음'], ['인용 속 항목'], ['인용의 마지막'], ['묶음의 글'], ['묶음 속'], ['끝 문단']]],
    ['a.ipynb', notebook(cell('markdown', `설명 문단 ${filler}\n\n${list}`), cell('code', `import pandas\nlast_line\nframe = "${filler}"`, [data('text/html', table), data('text/plain', 'plain_out')]), cell('markdown', '뒤의 글')), [['설명 문단'], ['바깥 항목'], ['pandas'], ['last_line'], ['줄3'], ['plain_out'], ['뒤의 글']]],
  ] as [string, string, Place[]][]) {
    const page = await chrome.tab(await chrome.file(name, content));
    await page.run(helpers);
    await page.run(`ink.under(...${JSON.stringify(places)})`);
    await near(page, places, `${name} drawn`);
    for (const step of ['zoom-in', 'zoom-in', 'zoom-in', 'zoom-reset']) {
      await page.run(`hvMenu('${step}')`);
      await near(page, places, `${name} ${step}`);
    }
    for (const step of ['#v-width [data-width=full]', '#v-width [data-width=normal]', '#v-font-up']) {
      await page.run(pressing(step));
      // a line far down a block of many lines is off by what those grew
      await near(page, places, `${name} ${step}`, 12);
    }
    await page.close();
  }
});

test('a line stays with its picture, and with its own of texts all alike, as the file is changed', { skip }, async () => {
  chrome.settings.set('pollSeconds', 0.5);
  const same = '| 이름 | 값 |\n|---|---|\n' + '| 같은 | 줄 |\n'.repeat(4);
  const body = `![](a.svg)\n\n![](b.svg)\n\n![](a.svg)\n\n같은 문단\n\n사이 글\n\n같은 문단\n\n${same}\n끝\n`;
  const places: Place[] = [['#2'], ['#3'], ['같은 문단', 1], ['같은', 4]]; // the last: the third row of the table
  const path = await chrome.file('a.md', body);
  for (const [name, color] of [['a.svg', 'red'], ['b.svg', 'blue']]) await writeFile(join(dirname(path), name), SVG(60, color));
  const page = await chrome.tab(path);
  await page.until(PICTURES);
  await page.run(helpers);
  await page.run(`ink.under(...${JSON.stringify(places)})`);
  await near(page, places, 'drawn');
  for (const [i, now] of [`새 문단\n\n${body}`, `새 문단\n\n${body}\n새 끝\n`, body.replace('사이 글', '고친 글'), body].entries()) {
    await writeFile(path, now + `\n${i}번째\n`);
    await page.until(`document.getElementById('v-doc').textContent.includes('${i}번째') && ${PICTURES}`);
    await near(page, places, `change ${i}`);
  }
  await writeFile(path, '모두 다른 글\n');
  await page.until(`document.getElementById('v-doc').textContent.includes('모두 다른') && !document.getElementById('v-toast').hidden`);
  assert.match(await page.run(`document.getElementById('v-toast').textContent`), /판서 4개/);
  assert.equal(await page.run('ink.lines().length'), 0);
  await page.close();
  chrome.settings.clear();
});

test('the lines of a closed <details> are away with its text, and come back with it', { skip }, async () => {
  const page = await chrome.tab(await chrome.file('a.md', '<details open><summary>여닫기</summary>\n\n접히는 문단\n\n</details>\n\n<details open><summary>둘째</summary>접히는 글</details>\n\n아래 글\n'));
  await page.run(helpers);
  const places: Place[] = [['접히는 문단'], ['접히는 글'], ['아래 글']];
  await page.run(`ink.under(...${JSON.stringify(places)})`);
  await near(page, places, 'drawn');
  await page.run(`document.querySelectorAll('#v-doc summary').forEach((el) => el.click())`);
  await page.until('ink.lines().length === 1');
  await near(page, [['아래 글']], 'closed');
  assert.equal(await page.run(`document.getElementById('v-toast').hidden`), true);
  await page.run(`document.querySelectorAll('#v-doc summary').forEach((el) => el.click())`);
  await page.until('ink.lines().length === 3');
  await near(page, places, 'open again');
  await page.close();
});

/** A tab with a line under each place, whose file is then written anew as each of `changes`: the lines stay under them. */
async function stays(name: string, was: string, places: Place[], changes: [string, string][]): Promise<void> {
  const path = await chrome.file(name, was);
  const page = await chrome.tab(path);
  await page.run(helpers);
  await page.run(`ink.under(...${JSON.stringify(places)})`);
  await near(page, places, 'drawn');
  for (const [now, shown] of changes) {
    await writeFile(path, now);
    await page.until(`document.getElementById('v-doc').textContent.includes(${JSON.stringify(shown)})`);
    await near(page, places, shown);
  }
  await page.close();
}

test('a line stays as what is in its block, or beside it, is changed', { skip }, async () => {
  chrome.settings.set('pollSeconds', 0.5);
  const items = (...all: string[]) => `- 준비물\n${all.map((each) => `  - ${each}\n`).join('')}- 과제\n`;
  await stays('a.md', items('연필', '지우개'), [['준비물'], ['연필']], [
    [items('연필', '색종이'), '색종이'],
    [items('연필', '색종이', '가위'), '가위'],
    [items('붓', '연필', '색종이', '가위'), '붓'],
  ]);
  // the line of an empty cell, where the reader is to write
  const [first, empty, last] = [cell('code', 'a = 1', []), cell('code', '', []), cell('code', 'b = 2', [])];
  await stays('a.ipynb', notebook(first, empty, last), [['>pre.hljs', 1]], [
    [notebook(first, empty, cell('code', 'added = 3', []), last), 'added'],
    [notebook(cell('code', 'changed = 1', []), empty, cell('code', 'again = 3', []), last), 'again'],
  ]);
  // a text with no block of its own beside one that has
  const shown = cell('code', 'show()', [data('text/html', '<h4>제목</h4><div>여러 줄<br>끝 줄</div>')]);
  await stays('a.ipynb', notebook(shown, cell('markdown', '다음 셀')), [['끝 줄']], [
    [notebook(shown, cell('markdown', '고친 셀')), '고친 셀'],
    [notebook(cell('markdown', '앞의 셀'), shown), '앞의 셀'],
  ]);
  chrome.settings.clear();
});

test('a line stays in its own of two columns', { skip }, async () => {
  chrome.settings.set('pollSeconds', 0.5);
  const columns = (right: string) => `<table><tr valign="top"><td><p style="width:300px;white-space:normal">왼쪽 글 ${filler}왼쪽 끝</p></td><td><p>오른쪽 ${right}</p><p>둘째 ${filler}</p></td></tr></table>\n`;
  const places: Place[] = [['왼쪽 글'], ['둘째']];
  const path = await chrome.file('a.md', columns('원래 글'));
  const page = await chrome.tab(path);
  await page.run(helpers);
  await page.run(`ink.under(...${JSON.stringify([...places, ['왼쪽 끝']])})`);
  await page.run(pressing('#v-width [data-width=full]'));
  await near(page, places, 'full');
  await page.run(pressing('#v-width [data-width=normal]'));
  await near(page, [...places, ['왼쪽 끝']], 'normal');
  await writeFile(path, columns('고친 글'));
  await page.until(`document.getElementById('v-doc').textContent.includes('고친 글')`);
  await near(page, [...places, ['왼쪽 끝']], 'changed');
  await page.close();
  chrome.settings.clear();
});

test('a line on a text straight in a <div> or a <details> stays with that', { skip }, async () => {
  const page = await chrome.tab(await chrome.file('a.md', `<div><div>겉의 글 ${filler}<p>속 문단 ${filler}</p></div></div>\n\n- 항목\n  <details open><summary>여닫기</summary>접히는 글<p>접히는 문단</p></details>\n`));
  const places: Place[] = [['겉의 글'], ['속 문단'], ['접히는 글']];
  await page.run(helpers);
  await page.run(`ink.under(...${JSON.stringify(places)})`);
  for (const step of ['zoom-in', 'zoom-in', 'zoom-in']) await page.run(`hvMenu('${step}')`);
  await near(page, places, 'enlarged');
  await page.run(`document.querySelector('#v-doc summary').click()`);
  await page.until('ink.lines().length === 2');
  await page.close();
});

test('a line goes into the PDF with the text of an opened <details>, and whatever letter its text is cut at', { skip }, async () => {
  const inside = Array.from({ length: 40 }, (_, i) => `접힌 문단 ${i}번 ${filler}`).join('\n\n');
  const cut = `${'가'.repeat(59)}😀 이모지 문단`;
  const path = await chrome.file('a.md', `<details><summary>첫째</summary>\n\n닫힌 글\n\n</details>\n\n<details><summary>여닫기</summary>\n\n${inside}\n\n</details>\n\n${cut}\n`);
  const page = await chrome.tab(path);
  await page.run(helpers);
  await page.run(`document.querySelectorAll('#v-doc summary')[1].click()`);
  await page.run(`ink.under(['접힌 문단 39번'], ['이모지 문단'])`);
  chrome.exported = null;
  await page.run(pressing('#save-as-btn'));
  const { job } = (await until('what is handed over', async () => chrome.exported))!;
  await page.close();
  // half an emoji is no text the app can read
  for (const { at } of job.strokes) assert.doesNotMatch(at.text, /\p{Cs}/u);
  const { page: printed } = await chrome.laidOut(path, job);
  assert.deepEqual(await printed.run(`[...document.querySelectorAll('details')].map((el) => el.open)`), [false, true]);
  assert.deepEqual(await printed.run(`[...document.querySelectorAll('.hv-ink-print')].map((el) => [el.checkVisibility(), el.parentElement.textContent.trim().slice(0, 9)])`), [[true, '접힌 문단 39번'], [true, '가'.repeat(9)]]);
  await printed.close();
});
