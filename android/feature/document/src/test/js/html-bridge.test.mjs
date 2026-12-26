// 문서 전체가 아니라 안쪽 상자가 스크롤되는 html
import assert from 'node:assert/strict';
import { test } from 'node:test';
import vm from 'node:vm';
import { read } from './assets.mjs';

/** 폭 1000, 높이 800인 화면에 문서 하나. [box]가 있으면 가운데에 있는 안쪽 상자 */
function open({ height, box, held = false, bodyScrolls = false, deck = false }) {
  const said = [];
  const heard = {};
  const later = [];
  const changed = [];
  const scrolls = (el) => Object.assign(el, {
    scrollBy({ top }) {
      el.scrollTop = Math.min(el.scrollHeight - el.clientHeight, Math.max(0, el.scrollTop + top));
    },
    scrollTo: ({ top }) => (el.scrollTop = top),
  });
  const root = scrolls({ scrollTop: 0, scrollLeft: 0, scrollWidth: 1000, scrollHeight: height, clientHeight: 800, style: { overflowY: held ? 'hidden' : 'visible' } });
  const body = scrolls({ scrollTop: 0, scrollLeft: 0, scrollWidth: 1000, clientWidth: 1000, isConnected: true, style: { overflowY: bodyScrolls ? 'auto' : 'visible' }, scrollHeight: bodyScrolls ? 3000 : height, clientHeight: bodyScrolls ? 800 : height, parentElement: root, getBoundingClientRect: () => ({ left: 0, top: 0 }) });
  const inner = box && scrolls({ scrollTop: 0, scrollLeft: 0, scrollWidth: 800, clientWidth: 800, isConnected: true, parentElement: body, style: { overflowY: 'auto' }, getBoundingClientRect: () => ({ left: 200, top: 100 }), ...box });
  const parent = { postMessage: (message) => said.push(message) };
  const window = {
    parent, top: parent, innerWidth: 1000, innerHeight: 800, scrollX: 0, scrollY: 0,
    location: { pathname: '/', hash: '', origin: 'https://a.invalid' }, history: { pushState() {}, replaceState() {} },
    addEventListener: (name, listener) => (heard[name] ??= []).push(listener), setTimeout: (job) => later.push(job), clearInterval() {}, queueMicrotask() {},
    ResizeObserver: class { observe() {} },
    MutationObserver: class { constructor(job) { changed.push(job); } observe() {} },
    getComputedStyle: (el) => el.style,
    document: { scrollingElement: root, documentElement: root, body, querySelector: () => (deck ? {} : null), getElementById: () => null, addEventListener() {}, elementFromPoint: () => ({ parentElement: inner ?? body, style: {} }) },
  };
  window.window = window;
  vm.runInNewContext(read('html-bridge.js'), window);
  const last = () => {
    const { box, part } = said.filter(({ hv }) => hv === 'page').at(-1);
    return { box: [...box], part };
  };
  const page = () => {
    heard.scroll.forEach((listener) => listener());
    return last();
  };
  // 스크롤하지 않고 글만 바뀜
  const change = () => {
    changed.forEach((job) => job());
    later.splice(0).forEach((job) => job());
    return last();
  };
  heard.DOMContentLoaded.forEach((listener) => listener());
  const ask = (data) => heard.message.forEach((listener) => listener({ source: parent, data }));
  return { root, body, inner, page, change, ask, history: window.history };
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

test('팝업이 멈춰 둔 긴 문서', () => {
  const popup = { scrollHeight: 2000, clientHeight: 700, scrollTop: 300 };
  const { root, inner, page, ask } = open({ height: 4000, box: popup });
  ask({ hv: 'scrollBy', x: 0, y: 500 });
  const before = page();
  root.style.overflowY = 'hidden';
  assert.deepEqual(page(), before);
  // 한 화면씩 옮기면 팝업이 움직임
  ask({ hv: 'scrollBy', x: 0, y: 100 });
  assert.equal(inner.scrollTop, 400);
  assert.deepEqual(page(), before);
  // body를 창에 붙박아 두는 팝업
  root.scrollHeight = 800;
  root.scrollTop = 0;
  assert.deepEqual(page(), before);
  // 처음부터 떠 있는 팝업
  const first = open({ height: 4000, held: true, box: { ...popup, style: { overflowY: 'auto', position: 'fixed' } } });
  assert.deepEqual(first.page(), { box: [0, 0, 1000, 4000], part: 0 });
  first.ask({ hv: 'scrollTo', part: 0.5 });
  assert.equal(first.root.scrollTop, 2000);
});

test('body가 스스로 스크롤됨', () => {
  const { body, page, ask } = open({ height: 800, held: true, bodyScrolls: true });
  ask({ hv: 'scrollBy', x: 0, y: 300 });
  assert.equal(body.scrollTop, 300);
  assert.deepEqual(page(), { box: [0, -300, 1000, 3000], part: 0.1 });
  // html에 적은 것이 없으면 body에 적은 것은 창의 것임
  assert.equal(open({ height: 800, bodyScrolls: true }).page().box[3], 800);
});

test('안쪽 상자의 글이 나중에 참', () => {
  const { inner, page, change } = open({ height: 800, box: { scrollHeight: 700, clientHeight: 700 } });
  assert.equal(page().box[3], 800);
  inner.scrollHeight = 3000;
  assert.deepEqual(change().box, [200, 100, 800, 3000]);
});

// 여기서 예외가 나면 Slidev의 쪽 이동이 멈춰 빈 화면만 남음
test('덱이 슬라이드를 그리기 전에 주소를 바꿈', () => {
  const { history, page } = open({ height: 800, deck: true });
  history.replaceState({}, '', '/#/1');
  assert.deepEqual(page(), { box: [0, 0, 1000, 800], part: 0 });
});
