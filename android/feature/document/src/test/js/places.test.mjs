import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { load, read } from './assets.mjs';

const TEXT_NODE = 3;

/** 글자마다 너비 10인 글 [texts]가 한 문단에 이어진 문서. 글마다 다른 요소에 듦 */
function open(texts) {
  const paragraph = { localName: 'p', display: 'block', matches: () => false, checkVisibility: () => true };
  const nodes = texts.map((data) => {
    const parentElement = { ...paragraph, display: 'inline', parentElement: paragraph };
    return { nodeType: TEXT_NODE, data, parentElement, isConnected: true };
  });
  globalThis.Node = { TEXT_NODE };
  globalThis.NodeFilter = {};
  globalThis.getComputedStyle = ({ display }) => ({ display });
  globalThis.document = {
    createTreeWalker: () => {
      const left = [...nodes];
      return { nextNode: () => left.shift() };
    },
    createRange: () => ({
      setStart(node, at) {
        Object.assign(this, { startContainer: node, start: at });
      },
      setEnd(_, at) {
        this.end = at;
      },
      getClientRects() {
        const [left, right] = [this.start * 10, this.end * 10];
        return [{ left, right, top: 0, bottom: 20, width: right - left, height: 20 }];
      },
    }),
  };
  return (text) => globalThis.__hvPlaces.boxes(paragraph, { text }, 1).map(({ around, rects }) => [around, ...rects.map(([left, , right]) => [left, right])]);
}

test('자모나 부호로 풀린 글자도 한 글자로 찾음', async () => {
  await load('places.js');
  const apart = '가 한글é'.normalize('NFD');
  const find = open([`${apart} 한글`]);
  for (const text of ['한글', '한글'.normalize('NFD')]) {
    assert.deepEqual(find(text), [
      ['가 [한글]é 한글', [30, 90]],
      ['가 한글é [한글]', [120, 140]],
    ]);
  }
  assert.deepEqual(find('é'), [['가 한글[é] 한글', [90, 110]]]);
  assert.deepEqual(find('하'), [], '「한」의 앞부분은 「하」가 아님');
  assert.deepEqual(open(['가나', '다'])('나다'), [['가[나다]', [0, 20]]]);
});

test('두 판의 places.js가 같음', () => {
  const desktop = readFileSync(new URL('../../../../../../desktop/src-tauri/src/places.js', import.meta.url), 'utf8');
  assert.equal(read('places.js').replace(/^.*\n/, ''), desktop);
});
