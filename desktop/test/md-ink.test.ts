// The lines of the pen on an md or a notebook in a browser (browser.ts): each
// stays with the text it was drawn at as that flows again or is written anew.
import assert from 'node:assert/strict';
import { writeFile } from 'node:fs/promises';
import { dirname, join } from 'node:path';
import { after, before, test } from 'node:test';
import { setTimeout as sleep } from 'node:timers/promises';
import { follow } from '../src/md/blocks.ts';
import { Browser, notebook, PICTURES, skip, SVG, type Page } from './browser.ts';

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
  /** The box of the `nth` place of the document with `find`, a text or a picture (`#1` the first). */
  const box = (find: string, nth = 0): DOMRect => {
    if (find[0] === '#') return document.querySelectorAll('#v-doc img')[Number(find.slice(1)) - 1].getBoundingClientRect();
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
