// 문서 전체가 아니라 안쪽 상자가 스크롤되는 html
import assert from 'node:assert/strict';
import { test } from 'node:test';
import vm from 'node:vm';
import { read } from './assets.mjs';

/** 폭 1000, 높이 800인 화면에 문서 하나. [box]가 있으면 가운데에 있는 안쪽 상자 */
function open({ height, box, held = false }) {
  const said = [];
  const heard = {};
  const scrolls = (el) => Object.assign(el, {
    scrollBy({ top }) {
      el.scrollTop = Math.min(el.scrollHeight - el.clientHeight, Math.max(0, el.scrollTop + top));
    },
    scrollTo: ({ top }) => (el.scrollTop = top),
  });
  const root = scrolls({ scrollTop: 0, scrollLeft: 0, scrollWidth: 1000, scrollHeight: height, clientHeight: 800, style: { overflowY: held ? 'hidden' : 'visible' } });
  const body = { style: { overflowY: 'visible' }, scrollHeight: height, clientHeight: height, parentElement: root };
  const inner = box && scrolls({ scrollTop: 0, scrollLeft: 0, scrollWidth: 800, clientWidth: 800, isConnected: true, parentElement: body, style: { overflowY: 'auto' }, getBoundingClientRect: () => ({ left: 200, top: 100 }), ...box });
  const parent = { postMessage: (message) => said.push(message) };
  const window = {
    parent, top: parent, innerWidth: 1000, innerHeight: 800, scrollX: 0, scrollY: 0,
    location: { pathname: '/', hash: '', origin: 'https://a.invalid' }, history: { pushState() {}, replaceState() {} },
    addEventListener: (name, listener) => (heard[name] ??= []).push(listener), setTimeout() {}, clearInterval() {},
    getComputedStyle: (el) => el.style,
    document: { scrollingElement: root, documentElement: root, body, querySelector: () => null, getElementById: () => null, addEventListener() {}, elementFromPoint: () => ({ parentElement: inner ?? body, style: {} }) },
  };
  window.window = window;
  vm.runInNewContext(read('html-bridge.js'), window);
  const page = () => {
    heard.scroll.forEach((listener) => listener());
    const { box, part } = said.filter(({ hv }) => hv === 'page').at(-1);
    return { box: [...box], part };
  };
  const ask = (data) => heard.message.forEach((listener) => listener({ source: parent, data }));
  return { root, inner, page, ask };
}

test('안쪽 상자를 따라감', () => {
  const { root, inner, page, ask } = open({ height: 800, box: { scrollHeight: 3000, clientHeight: 700 } });
  assert.deepEqual(page(), { box: [200, 100, 800, 3000], part: 0 });
  ask({ hv: 'scrollBy', x: 0, y: 500 });
  assert.equal(inner.scrollTop, 500);
  assert.equal(root.scrollTop, 0);
  assert.deepEqual(page().box, [200, -400, 800, 3000]);
  // 한 화면씩 옮겨도 상자보다 많이 가지 않음
  ask({ hv: 'scrollBy', x: 0, y: 720 });
  assert.equal(inner.scrollTop, 1130);
  // 읽던 자리로 돌아가도 밀리지 않음
  const { part } = page();
  inner.scrollTop = 0;
  ask({ hv: 'scrollTo', part });
  assert.equal(Math.round(inner.scrollTop), 1130);
});

test('문서 전체가 움직이면 안쪽 상자를 보지 않음', () => {
  const { root, page, ask } = open({ height: 4000, box: { scrollHeight: 3000, clientHeight: 700 } });
  ask({ hv: 'scrollBy', x: 0, y: 500 });
  assert.equal(root.scrollTop, 500);
  assert.deepEqual(page(), { box: [0, -500, 1000, 4000], part: 0.125 });
});

test('멈춘 문서와 작은 상자', () => {
  assert.equal(open({ height: 4000, held: true, box: { scrollHeight: 3000, clientHeight: 700 } }).page().box[3], 3000);
  assert.equal(open({ height: 800, box: { scrollHeight: 3000, clientHeight: 300 } }).page().box[3], 800);
  assert.equal(open({ height: 800 }).page().box[3], 800);
});
