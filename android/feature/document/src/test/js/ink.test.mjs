import assert from 'node:assert/strict';
import { test } from 'node:test';
import { load } from './assets.mjs';

/** ink.js가 쓰는 만큼만 있는 요소 */
const element = (box = {}) => ({
  box: { left: 0, top: 0, width: 0, height: 0, ...box },
  children: [],
  classList: { add() {}, remove() {} },
  attributes: {},
  setAttribute(name, value) {
    this.attributes[name] = value;
  },
  append(...more) {
    this.children.push(...more);
  },
  replaceChildren(...next) {
    this.children = next;
  },
  getBoundingClientRect() {
    const { left, top, width, height } = this.box;
    return { left, top, width, height, right: left + width, bottom: top + height };
  },
});

test('글이 없는 문서의 판서도 남음', async () => {
  const doc = Object.assign(element({ left: 20, top: 10, width: 200 }), { querySelectorAll: () => [] });
  const named = { 'v-doc': doc, 'v-ink-marker': element(), 'v-ink-pen': element(), 'v-ink-fading': element() };
  globalThis.document = { documentElement: element(), getElementById: (id) => named[id], createElementNS: () => element() };
  const ink = await load('ink.js');
  const stroke = { points: [[30, 40], [60, 80]], color: '#000000', width: 2, opacity: 1, marker: false };
  ink.add(stroke);
  assert.equal(ink.strokesNow().length, 1);
  assert.equal(named['v-ink-pen'].children[0].attributes.d, 'M30.00 40.00L60.00 80.00');
  // 아직 화면에 붙지 않아 폭이 없으면 자리를 잴 수 없음
  doc.box.width = 0;
  ink.add(stroke);
  assert.equal(ink.strokesNow().length, 1);
});
