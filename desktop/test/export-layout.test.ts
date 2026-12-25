// The arithmetic of 「PDF로 내보내기」 (src/export/layout.ts): pages of paper on
// a document laid out as on screen, blocks kept off a page's edge, lines as
// SVG, and a Slidev deck's lines kept by slide.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { pages, pathData, push, sheet, SlideLines, svgOf, type Line } from '../src/export/layout.ts';

const A4 = { width: 210, height: 297, margin: 12.7 };
const pen = (points: Line['points'], width = 2): Line => ({ tool: 'pen', color: '#c00', width, opacity: 1, points });

test('a page of A4 on a column scales the paper to the column between the margins', () => {
  const page = sheet(736, A4);
  const perMm = 736 / (210 - 2 * 12.7);
  assert.ok(Math.abs(page.width - 210 * perMm) < 1e-9);
  assert.ok(Math.abs(page.height - 297 * perMm) < 1e-9);
  assert.ok(Math.abs(page.width - 2 * page.margin - 736) < 1e-9);
  // the paper's shape stays
  assert.ok(Math.abs(page.height / page.width - 297 / 210) < 1e-9);
});

test('a block on one page stays, one crossing a page goes to the next page', () => {
  const [height, margin] = [1000, 50];
  assert.equal(push(100, 400, height, margin), 0);
  assert.equal(push(800, 950, height, margin), 0);
  // its bottom past the bottom margin (950): to the next page's text (1050)
  assert.equal(push(800, 980, height, margin), 250);
  // on page 3 too
  assert.equal(push(2900, 3100, height, margin), 3050 - 2900);
});

test('a block taller than a page stays to be cut, one in a margin goes below it', () => {
  const [height, margin] = [1000, 50];
  assert.equal(push(100, 1200, height, margin), 0);
  // in the top margin: to where the text begins
  assert.equal(push(1010, 1100, height, margin), 40);
  // in the bottom margin: to the next page's text
  assert.equal(push(960, 990, height, margin), 90);
  // taller than a page, in a bottom margin: still to the next page
  assert.equal(push(960, 3000, height, margin), 90);
});

test('pages hold the document to its end, one at least', () => {
  assert.equal(pages(0, 1000), 1);
  assert.equal(pages(999, 1000), 1);
  assert.equal(pages(1000, 1000), 1);
  assert.equal(pages(1000.5, 1000), 2);
});

test('a line becomes SVG path data, a dot a short stroke', () => {
  assert.equal(pathData([[1, 2], [3.456, 4]]), 'M1 2L3.46 4');
  assert.equal(pathData([[5, 5]]), 'M5 5L5.01 5');
});

test('lines as SVG keep their look, the marker blending as on screen', () => {
  const svg = svgOf([pen([[0, 0], [10, 10]], 3), { ...pen([[0, 5], [20, 5]], 12), tool: 'marker', color: '#ff0', opacity: 0.35 }], 200, 100);
  assert.match(svg, /^<svg [^>]*viewBox="0 0 200 100"/);
  assert.match(svg, /<path d="M0 0L10 10" stroke="#c00" stroke-width="3" stroke-opacity="1"\/>/);
  assert.match(svg, /stroke="#ff0" stroke-width="12" stroke-opacity="0.35" style="mix-blend-mode:multiply"/);
  // an attribute's quote in a color cannot end it
  assert.doesNotMatch(svgOf([{ ...pen([[0, 0]]), color: '"><script>' }], 1, 1), /"><script>/);
});

test('a slide left keeps its lines in the slide\u2019s pixels, by where it was shown', () => {
  const lines = new SlideLines();
  // a 980 × 552 slide shown at half size from (100, 50) of the page
  const at = { box: [100, 50, 490, 276] as [number, number, number, number], size: [980, 552] as [number, number] };
  lines.keep(1, [pen([[100, 50], [590, 326]], 2)], at);
  const kept = lines.all(2, [], at);
  assert.deepEqual([...kept.keys()], [1]);
  assert.deepEqual(kept.get(1)![0].points, [[0, 0], [980, 552]]);
  assert.equal(kept.get(1)![0].width, 4);
});

test('a slide drawn on again keeps both, and the slide on screen joins without being kept', () => {
  const lines = new SlideLines();
  const at = { box: [0, 0, 980, 552] as [number, number, number, number], size: [980, 552] as [number, number] };
  lines.keep(3, [pen([[1, 1]])], at);
  lines.keep(3, [pen([[2, 2]])], at);
  const now = lines.all(4, [pen([[3, 3]])], at);
  assert.equal(now.get(3)!.length, 2);
  assert.equal(now.get(4)!.length, 1);
  // what is on screen is not kept: the screen still has it, and may lose it to 판서 지우기
  assert.equal(lines.all(5, [], at).has(4), false);
});

test('nothing is kept without a slide number, a place or lines', () => {
  const lines = new SlideLines();
  const at = { box: [0, 0, 980, 552] as [number, number, number, number], size: [980, 552] as [number, number] };
  lines.keep(null, [pen([[1, 1]])], at);
  lines.keep(1, [pen([[1, 1]])], null);
  lines.keep(2, [], at);
  assert.equal(lines.all(undefined, [], null).size, 0);
});
