// The page that lays an md or a notebook out for 「PDF로 내보내기」 (src/md/export.ts),
// in a browser (browser.ts): where its pages cut the document, and the PDF the
// app has WebView2 print of it.
import assert from 'node:assert/strict';
import { basename } from 'node:path';
import { after, before, test } from 'node:test';
import { pathToFileURL } from 'node:url';
import * as mupdf from 'mupdf';
import { Browser, skip, until } from './browser.ts';

let chrome: Browser;
if (!skip) {
  before(async () => (chrome = await Browser.launch()));
  after(() => chrome?.close());
}

const code = (source: string) => ({ cell_type: 'code', metadata: {}, execution_count: 1, source, outputs: [] });
const markdown = (source: string) => ({ cell_type: 'markdown', metadata: {}, source });
const notebook = (...cells: object[]) => JSON.stringify({ cells, metadata: {}, nbformat: 4, nbformat_minor: 5 });

/** `path` laid out as 「PDF로 내보내기」 does, on a column 736 wide with `strokes`; tells where its pages are. */
async function laidOut(path: string, strokes: unknown[] = [], windows = false) {
  const page = await chrome.open(`md/export.html?file=${encodeURIComponent(pathToFileURL(path).href)}`, { windows });
  await page.until(`document.title === ${JSON.stringify(basename(path))}`);
  chrome.told = null;
  await page.run((job: unknown) => void Object.assign(window, { __hvExport: job }), { column: 736, zoom: 1, strokes });
  const told = await until('the layout', async () => chrome.told);
  assert.equal(told!.error, undefined);
  return { page, told: told! };
}

const WORDS = '표본 평균과 표준편차를 차례로 살펴봅니다. ';
const many = (count: number, line: (i: number) => string, between = '\n') => Array.from({ length: count }, (_, i) => line(i)).join(between);
const CODE = many(120, (i) => `value_x${i} = ${i}`);
const LONG: Record<string, string> = {
  'paragraphs.md': `# 제목\n\n${many(60, (i) => `${i}번 ${WORDS.repeat(4)}`, '\n\n')}`,
  'paragraph.md': `앞\n\n${many(200, (i) => `글${i} **굵은 글** \`code\` $x_{${i}}$ 이어지는 말`, ' ')}`,
  'code.md': `글\n\n\`\`\`python\n${CODE}\n\`\`\`\n\n끝`,
  'list.md': many(50, (i) => `- 항목${i} ${WORDS.repeat(2)}\n  - 안쪽${i}`),
  'table.md': `| 가 | 나 |\n|---|---|\n${many(80, (i) => `| 행${i} | ${WORDS} |`)}`,
  'row.md': `| 가 | 나 |\n|---|---|\n| ${WORDS.repeat(150)} | ${WORDS.repeat(90)} |`,
  'cells.ipynb': notebook(markdown(many(40, (i) => `${i}번 ${WORDS.repeat(3)}`, '\n\n')), code(CODE), markdown('끝')),
};

test('no line of text is cut at the edge of a page', { skip }, async () => {
  for (const [name, content] of Object.entries(LONG)) {
    const { page, told } = await laidOut(await chrome.file(name, content));
    const cut = await page.run((count: number) => {
      const viewer = document.getElementById('v-viewer')!;
      viewer.style.transform = 'none';
      const [top, perMm] = [viewer.getBoundingClientRect().top, 736 / (210 - 2 * 12.7)];
      const [height, margin] = [297 * perMm, 12.7 * perMm];
      const texts = document.createTreeWalker(document.getElementById('v-doc')!, NodeFilter.SHOW_TEXT);
      const out: string[] = [];
      const seen = new Set<number>();
      while (texts.nextNode()) {
        const text = texts.currentNode as Text;
        if (!text.data.trim() || text.parentElement!.closest('.katex')) continue;
        const range = document.createRange();
        range.selectNodeContents(text);
        for (const box of range.getClientRects()) {
          const page = Math.floor((box.top + box.bottom) / 2 / height - top / height);
          seen.add(page);
          if (box.top - top < page * height + margin - 3 || box.bottom - top > (page + 1) * height - margin + 3) out.push(`${page + 1}: ${text.data.slice(0, 20)}`);
        }
      }
      return seen.size === count ? out : [`${seen.size} pages of ${count} with text`];
    }, told.rects!.length);
    assert.deepEqual(cut, [], name);
    assert.ok(told.rects!.length > 1, name);
    await page.close();
  }
});

test('on Windows the lines drawn are printed on the text they were drawn on, page after page', { skip }, async () => {
  const path = await chrome.file('a.md', `${LONG['paragraphs.md']}\n\n\`\`\`python\n${CODE}\n\`\`\``);
  const words = ['3번', '50번', 'value_x5 ', 'value_x110 '];
  // an underline of each, as drawn on the page of this width
  const { page: before } = await laidOut(path);
  const strokes = await before.run((words: string[]) => {
    document.getElementById('v-viewer')!.style.transform = 'none';
    document.querySelectorAll('.hv-gap').forEach((gap) => gap.remove());
    return words.map((word) => {
      const block = [...document.querySelectorAll('.markdown-body > *')].find((el) => el.textContent!.includes(word))!;
      const texts = document.createTreeWalker(block, NodeFilter.SHOW_TEXT);
      while (texts.nextNode() && !(texts.currentNode as Text).data.includes(word));
      const range = document.createRange();
      range.setStart(texts.currentNode, (texts.currentNode as Text).data.indexOf(word));
      range.collapse(true);
      const y = range.getBoundingClientRect().bottom - block.getBoundingClientRect().top;
      return { tool: 'pen', color: '#f00', width: 2, opacity: 1, points: [[0.1, y], [0.2, y]], at: { index: -1, text: block.textContent!.trim().slice(0, 60) } };
    });
  }, words);
  await before.close();

  const { page, told } = await laidOut(path, strokes, true);
  const pdf = mupdf.Document.openDocument(await page.print(told as { paper: [number, number]; scale: number }), 'application/pdf');
  await page.close();
  const tops: number[] = [];
  const under: string[] = [];
  for (let i = 0; i < pdf.countPages(); i++) {
    const sheet = pdf.loadPage(i);
    const lines = JSON.parse(sheet.toStructuredText('').asJSON()).blocks.flatMap((block: any) => block.lines ?? []).filter((line: any) => line.text.trim());
    tops.push(Math.min(...lines.map((line: any) => line.bbox.y)));
    const red: number[] = [];
    const device = new mupdf.Device({
      strokePath: (path: mupdf.Path, _stroke: unknown, ctm: mupdf.Matrix, _space: unknown, color: number[]) => {
        if (color[0] > 0.9 && color[1] < 0.1) path.walk({ moveTo: (x: number, y: number) => void red.push(ctm[1] * x + ctm[3] * y + ctm[5]) });
      },
    });
    sheet.run(device, mupdf.Matrix.identity);
    for (const y of red) under.push(lines.reduce((a: any, b: any) => (Math.abs(b.bbox.y + b.bbox.h - y) < Math.abs(a.bbox.y + a.bbox.h - y) ? b : a)).text);
  }
  assert.deepEqual(under.map((text, i) => text.startsWith(words[i].trim())), words.map(() => true), under.join(' / '));
  // the text of each page begins at the margin of 36 points, on the last as on the first
  assert.ok(tops.length > 4 && tops.every((top) => top > 34 && top < 60), tops.join());
});

test('a heading starts a new page in an md and in a cell when it is set to', { skip }, async () => {
  chrome.settings.set('pageBreakBefore', 'h1-h2');
  const heads = '# 하나\n\n글\n\n## 둘\n\n글\n\n### 셋\n\n글\n\n# 넷';
  for (const path of [await chrome.file('a.md', heads), await chrome.file('a.ipynb', notebook(markdown(heads)))]) {
    const { page, told } = await laidOut(path);
    assert.equal(told.rects!.length, 3, path);
    await page.close();
  }
  chrome.settings.clear();
});
