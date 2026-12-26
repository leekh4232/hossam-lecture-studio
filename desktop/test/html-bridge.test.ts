// What the bridge of an html document tells of its scrolling, its links and a
// deck loaded anew: the page's own box scrolled, a popup over it, the browser.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import vm from 'node:vm';
import { DeckClass } from '../src/html/class.ts';
import type { Ink } from '../src/ink/ink.ts';
import { slideUrl } from '../src/slidev/url.ts';

const source = readFileSync(new URL('../src-tauri/src/html-bridge.js', import.meta.url), 'utf8');

type El = Record<string, any>;
/** A page `height` high in a window of 1000 by 800, with a `box` at its middle that may scroll; `held` keeps the page still. */
function open({ height, box, held = false, frames = [], outer, files = [] }: { height: number; box?: El; held?: boolean; frames?: string[]; outer?: El; files?: string[] }) {
  const said: El[] = [];
  const heard: Record<string, ((event: El) => void)[]> = {};
  const el = (own: El): El => {
    const made: El = { scrollTop: 0, scrollLeft: 0, isConnected: true, clientWidth: 1000, scrollWidth: 1000, style: { overflowY: 'visible' }, ...own };
    made.scrollBy = ({ top }: { top: number }) => (made.scrollTop = Math.min(made.scrollHeight - made.clientHeight, Math.max(0, made.scrollTop + top)));
    return made;
  };
  const root = el({ scrollHeight: height, clientHeight: 800, style: { overflowY: held ? 'hidden' : 'visible' } });
  const body = el({ scrollHeight: height, clientHeight: height, parentElement: root });
  const inner = box && el({ parentElement: body, clientWidth: 800, style: { overflowY: 'auto' }, ...box });
  const parent = outer ?? { postMessage: (message: El) => said.push(message) };
  const went: string[] = [];
  const clock = { now: 0, waits: [] as (() => void)[] };
  const page: El = {
    parent, top: parent, innerWidth: 1000, innerHeight: 800, scrollX: 0, scrollY: 0,
    location: { pathname: '/a/b.html', hash: '', protocol: 'hvdoc:', host: 'localhost', assign: (url: string) => went.push(url) },
    history: { pushState() {}, replaceState() {} }, navigator: { userAgent: '' }, clearInterval() {},
    performance: { now: () => clock.now }, setTimeout: (run: (...args: number[]) => void, _: number, ...args: number[]) => clock.waits.push(() => run(...args)),
    NodeFilter: {}, getSelection: () => '',
    // what the page's own names (`<iframe name="body">`) take the place of
    Document: class { get body() { return (this as El).ownBody ?? body; } },
    __hvPlaces: { hold: (_: unknown, { nth }: El) => ({ rects: () => [[0, nth, 1, 2]] }) },
    // a window behind others: no frame ever comes
    requestAnimationFrame: () => 1, cancelAnimationFrame() {},
    addEventListener: (name: string, listener: (event: El) => void) => (heard[name] ??= []).push(listener),
    ResizeObserver: class { observe() {} },
    getComputedStyle: (one: El) => one.style,
    document: { baseURI: 'hvdoc://localhost/a/b.html', readyState: 'complete', addEventListener() {}, querySelectorAll: () => [], images: [], createTreeWalker: () => ({ nextNode: () => null }), scrollingElement: root, documentElement: root, body, querySelector: () => null, getElementById: () => null, elementFromPoint: () => ({ parentElement: inner ?? body, style: {} }) },
  };
  page.window = page;
  page.URL = URL;
  page.XMLHttpRequest = class {
    status = 0;
    open(_: string, url: string) { this.status = files.includes(url) ? 200 : 404; }
    send() {}
  };
  Object.assign(page, { length: frames.length }, frames.map((name) => ({ name, length: 0 })));
  vm.runInNewContext(source, page);
  const event = { stopImmediatePropagation() {} };
  return {
    root, inner, went, window: page, document: page.document as El,
    write: (text: string) => (body.innerText = text),
    ask: (id: number) => heard.message.forEach((listener) => listener({ ...event, source: parent, data: { hv: 'read', id } })),
    pass: (ms: number) => ((clock.now += ms), clock.waits.splice(0).forEach((run) => run())),
    texts: () => said.filter(({ kind }) => kind === 'read').map(({ all }) => all as string),
    wheel: (y: number) => heard.message.forEach((listener) => listener({ ...event, source: parent, data: { hv: 'wheel', x: 0, y } })),
    hold: (id: number, nth: number) => heard.message.forEach((listener) => listener({ ...event, source: parent, data: { hv: 'hold', id, sought: { nth } } })),
    held: () => said.filter(({ kind }) => kind === 'places').flatMap(({ moved }) => moved.map(({ id }: El) => id)),
    /** What a frame in the page posts to it, and what the page tells the tab's of it. */
    from(source: El, data: El) {
      const before = said.length;
      heard.message.forEach((listener) => listener({ ...event, source, data }));
      return said.slice(before);
    },
    /** How far the pen's lines are to go up. */
    y() {
      heard.scroll.forEach((listener) => listener({}));
      return said.filter(({ kind }) => kind === 'scroll').at(-1)!.y as number;
    },
    press(link: El) {
      let stopped = false;
      const a = { matches: () => true, isContentEditable: link.isContentEditable, getAttribute: (name: string) => link[name] ?? null, hasAttribute: (name: string) => name in link };
      heard.click.forEach((listener) => listener({ target: { closest: () => (link.shadow ? null : a) }, composedPath: () => [{}, { matches: () => false }, a, page.document, page], preventDefault: () => (stopped = true) }));
      const last = (what: string) => said.filter(({ kind }) => kind === what).at(-1)?.href;
      return { stopped, link: last('link'), file: last('file') };
    },
    /** A key or a right click on `at`, of which the page hears the element `host` it is in; gives what the tab's page is told. */
    act(type: 'keydown' | 'contextmenu', at: El, host = at) {
      const before = said.length;
      heard[type].forEach((listener) => listener({ target: host, composedPath: () => [at, host], code: 'KeyC', key: 'c', preventDefault() {} }));
      return said.slice(before).map(({ kind }) => kind);
    },
    /** Whether the page's own scripts hear a message that comes to it. */
    hears(source: El, data: unknown) {
      let stopped = false;
      heard.message.forEach((listener) => listener({ source, data, stopImmediatePropagation: () => (stopped = true) }));
      return !stopped;
    },
  };
}

/** A page in a frame of the document. */
function frame(innerText: string, { left = 0, href = 'hvdoc://localhost/a/d.html', contentType = 'text/html', el = {} }: { left?: number; href?: string; contentType?: string; el?: El } = {}): El {
  const body = { innerText };
  return {
    length: 0, location: { href, protocol: new URL(href).protocol }, getSelection: () => '',
    document: { readyState: 'complete', contentType, images: [], body, ownBody: body, createTreeWalker: () => ({ nextNode: () => null }) },
    frameElement: { clientLeft: 2, clientTop: 2, offsetWidth: 400, getBoundingClientRect: () => ({ left, top: 0, width: 400, height: 800 }), ...el },
  };
}

test('the lines go with the box that scrolls in a page that stands still', () => {
  const { root, inner, wheel, y } = open({ height: 800, box: { scrollHeight: 3000, clientHeight: 700 } });
  assert.equal(y(), 0);
  wheel(500);
  assert.deepEqual([inner!.scrollTop, root.scrollTop, y()], [500, 0, 500]);
});

test('the lines go with the page where it scrolls itself, or has no box as large', () => {
  const long = open({ height: 4000, box: { scrollHeight: 3000, clientHeight: 700 } });
  long.wheel(500);
  assert.deepEqual([long.root.scrollTop, long.inner!.scrollTop, long.y()], [500, 0, 500]);
  const small = open({ height: 800, box: { scrollHeight: 3000, clientHeight: 300 } });
  small.wheel(500);
  assert.equal(small.inner!.scrollTop, 0);
});

test('a popup that holds the page leaves its lines where they are', () => {
  const { root, inner, wheel, y } = open({ height: 4000, box: { scrollHeight: 2000, clientHeight: 700 } });
  wheel(500);
  assert.equal(y(), 500);
  root.style.overflowY = 'hidden';
  wheel(100);
  assert.deepEqual([inner!.scrollTop, y()], [100, 500]);
  // one that fixes the page to the window, which then has not scrolled
  Object.assign(root, { scrollHeight: 800, scrollTop: 0 });
  assert.equal(y(), 500);
});

test('a link to the web goes to the tab, one beside the page stays', () => {
  const { press, went } = open({ height: 800 });
  const web = { href: 'https://hossam.kr/' };
  assert.deepEqual(press(web), { stopped: true, link: web.href, file: undefined });
  const own = { href: 'hvdoc://localhost/a/c.html' };
  assert.equal(press(own).stopped, false);
  // it may open no window
  assert.equal(press({ ...own, target: '_blank' }).stopped, true);
  assert.deepEqual(went, [own.href]);
  assert.equal(press({ href: 'javascript:void 0' }).stopped, false);
});

test('a link opens in the frame of the document it names', () => {
  const { press, went } = open({ height: 800, frames: ['본문'] });
  const own = { href: 'hvdoc://localhost/a/c.html' };
  assert.equal(press({ ...own, target: '본문' }).stopped, false);
  assert.deepEqual(went, []);
  assert.equal(press({ ...own, target: '없는 틀' }).stopped, true);
  assert.deepEqual(went, [own.href]);
});

test('a link of one frame of a document opens in another by the page that has both', () => {
  const asked: El[] = [];
  const outer: El = { length: 2, 0: { name: '차례', length: 0 }, 1: { name: '본문', length: 0 }, document: {}, postMessage: (message: El) => asked.push(message) };
  outer.parent = {};
  const { press, went } = open({ height: 800, outer });
  const own = { href: 'hvdoc://localhost/a/c.html' };
  for (const target of ['본문', '_top', '_parent']) assert.equal(press({ ...own, target }).stopped, true);
  assert.deepEqual(asked.filter(({ hv }) => hv === 'open').map(({ name }) => name), ['본문', '_top', '_parent']);
  assert.deepEqual(went, []);
});

test('a page speaks for the frames of its document, not for those of another site', () => {
  const { from, went } = open({ height: 800 });
  const ours = { document: {} };
  const another = { get document() { throw new Error('SecurityError'); } };
  const link = { hv: true, kind: 'link', href: 'https://hossam.kr/' };
  const page = { hv: 'open', href: 'hvdoc://localhost/a/c.html' };
  assert.deepEqual(from(another, link), []);
  from(another, page);
  from(ours, { hv: 'open', href: 'javascript:void 0' });
  assert.deepEqual(went, []);
  from(ours, page);
  assert.deepEqual(went, [page.href]);
  assert.equal(from(ours, link)[0].href, link.href);
  assert.equal(from(ours, { hv: true, kind: 'key', code: 'KeyP' })[0].code, 'KeyP');
  assert.equal(from(ours, { hv: true, kind: 'drag' }).length, 1);
  assert.deepEqual(from(ours, { hv: true, kind: 'scroll', x: 1, y: 1 }), []);
});

test('a deck whose server starts again goes on at its slide', () => {
  const base = 'http://localhost:3030/';
  assert.equal(slideUrl(base, null, false), base);
  assert.equal(slideUrl(base, 3, false), `${base}3`);
  assert.match(slideUrl(base, 3, true), /^http:\/\/localhost:3030\/\?again=\d+#\/3$/);
});

test('a deck loaded anew while a class is kept is asked for its clicks again', async () => {
  const asked: boolean[] = [];
  const box = (width: number) => ({ box: [0, 0, width, width / 2] as [number, number, number, number], size: [980, 490] as [number, number] });
  const view: DeckClass = new DeckClass({ strokes: [], watch: null } as unknown as Ink, (on) => {
    asked.push(on);
    if (on && asked.length === 1) setTimeout(() => view.said({ page: 2, click: 1, box: box(980) }));
  });
  view.again();
  assert.deepEqual(asked, [], 'no class is kept yet');
  const told: number[][] = [];
  await view.begin({ place: (page, click) => told.push([page, click]), line: () => true, gone() {} });
  view.again();
  assert.deepEqual(asked, [true, true]);
  // the page before it has its slide, then where it is
  view.said({ page: null, click: 0, box: null });
  view.said({ page: 2, click: 1, box: box(490) });
  view.said({ page: 2, click: 2, box: box(490) });
  assert.deepEqual(told, [[2, 1], [2, 2]]);
  await view.end();
  view.again();
  assert.deepEqual(asked, [true, true, false]);
});

test('a page whose script writes its text is read once it has', () => {
  const { ask, pass, write, texts } = open({ height: 800 });
  ask(1);
  pass(100);
  assert.deepEqual(texts(), []);
  write('제목');
  pass(100);
  assert.deepEqual(texts(), ['제목']);
});

test('a page with no text is waited for 2 seconds, and only once', () => {
  const { ask, pass, texts } = open({ height: 800 });
  ask(1);
  pass(1900);
  assert.deepEqual(texts(), []);
  pass(100);
  assert.deepEqual(texts(), ['']);
  ask(2);
  assert.deepEqual(texts(), ['', '']);
});

test('each place the AI draws on is told at once, also where no frame comes', () => {
  const { hold, held } = open({ height: 800 });
  hold(1, 1);
  hold(2, 2);
  assert.deepEqual(held(), [1, 2]);
});

test('a link opens as the page and its elements name it', () => {
  const { press, went, document } = open({ height: 800, frames: ['본문'] });
  const beside = 'hvdoc://localhost/a/c.html';
  // of a drawing (svg), written as it is
  assert.equal(press({ 'xlink:href': 'https://hossam.kr/' }).link, 'https://hossam.kr/');
  press({ href: 'c.html', target: '_BLANK' });
  assert.equal(press({ href: 'c.html', target: '_SELF' }).stopped, false);
  assert.deepEqual(went, [beside]);
  // what the page's <base> names is of the links that name nothing themselves
  document.querySelector = (what: string) => (what === 'base[target]' ? { getAttribute: () => '_blank' } : null);
  press({ href: 'c.html' });
  assert.equal(press({ href: 'c.html', target: '_self' }).stopped, false);
  assert.equal(press({ href: 'c.html', target: '본문' }).stopped, false);
  assert.deepEqual(went, [beside, beside]);
  assert.equal(press({ href: 'http://' }).stopped, false);
});

test('_TOP is the page over the frames, as _top is', () => {
  const asked: El[] = [];
  const outer: El = { length: 0, document: {}, postMessage: (message: El) => asked.push(message) };
  outer.parent = {};
  open({ height: 800, outer }).press({ href: 'c.html', target: '_TOP' });
  assert.equal(asked.find(({ hv }) => hv === 'open')?.name, '_top');
});

test('a page still coming in is read with what it has, after a second and a half', () => {
  const { ask, pass, write, texts, document } = open({ height: 800 });
  document.readyState = 'loading';
  write('이미 보이는 글');
  ask(1);
  pass(1400);
  assert.deepEqual(texts(), []);
  pass(100);
  assert.deepEqual(texts(), ['이미 보이는 글']);
  // no longer waited for once it is all there
  document.readyState = 'complete';
  ask(2);
  assert.equal(texts().length, 2);
});

test('the pages in the frames of a document are read and right-clicked as parts of it', () => {
  const { ask, texts, from, window } = open({ height: 800 });
  const [list, text] = [frame('차례'), frame('본문', { left: 400 })];
  Object.assign(window, { length: 2, 0: list, 1: text });
  ask(1);
  assert.deepEqual(texts(), ['차례\n\n본문']);
  const [{ x, y }] = from(text, { hv: true, kind: 'menu', x: 10, y: 20 });
  assert.deepEqual([x, y], [412, 22]);
});

test('a frame that gets no page is not waited for once the page that has it is there', () => {
  const { ask, pass, write, texts, window, document } = open({ height: 800 });
  write('본문');
  const empty = frame('', { href: 'about:blank', el: { src: 'hvdoc://localhost/a/b.html', ownerDocument: document } });
  Object.assign(window, { length: 1, 0: empty });
  ask(1);
  assert.deepEqual(texts(), ['본문']);
  // the page still comes in, and its frame may yet get one
  document.readyState = 'interactive';
  ask(2);
  assert.equal(texts().length, 1);
  pass(1500);
  assert.equal(texts().length, 2);
});

test('what the pages tell each other for the app is not heard by their own scripts', () => {
  const { hears, window } = open({ height: 800 });
  const ours = frame('');
  assert.equal(hears(ours, { hv: true, kind: 'hello' }), false);
  assert.equal(hears(window.parent, { hv: 'drop', id: 1 }), false);
  // its own by the same name too
  for (const own of [3, null, '끝', { kind: 'hello' }, { hv: 42, volt: 1 }, { hv: 'kV' }]) {
    assert.equal(hears(ours, own), true);
    assert.equal(hears(window.parent, own), true);
  }
});

test('an editor in the page keeps its keys, its menu and its links', () => {
  const { act, press } = open({ height: 800 });
  const el = (is: string, isContentEditable = false) => ({ isContentEditable, closest: (what: string) => (what.split(', ').includes(is) ? {} : null), matches: () => is === 'a' });
  for (const type of ['keydown', 'contextmenu'] as const) {
    assert.deepEqual(act(type, el('p')), [type === 'keydown' ? 'key' : 'menu']);
    // a page or a part of it that is written in, and a field in a shadow tree
    assert.deepEqual(act(type, el('p', true)), []);
    assert.deepEqual(act(type, el('input'), el('my-editor')), []);
    // a link with an element of the page's own in it
    if (type === 'contextmenu') assert.deepEqual(act(type, el('svg'), el('a')), []);
  }
  assert.deepEqual(press({ href: 'https://hossam.kr/', isContentEditable: true }), { stopped: false, link: undefined, file: undefined });
});

test('a frame that shows a file of no text adds nothing to what is read', () => {
  const { ask, write, texts, window } = open({ height: 800 });
  write('본문');
  const files = ['application/octet-stream', 'application/pdf'].map((contentType) => frame('%PDF-1.7', { contentType }));
  const shown = ['text/plain', 'application/xhtml+xml', 'application/json'].map((contentType) => frame(contentType, { contentType }));
  Object.assign(window, { length: 5 }, [...files, ...shown]);
  ask(1);
  assert.deepEqual(texts(), ['본문\n\ntext/plain\n\napplication/xhtml+xml\n\napplication/json']);
});

test('a link that downloads is left to the web view', () => {
  const { press, went, document } = open({ height: 800 });
  const zip = { href: 'c.zip', download: '' };
  assert.deepEqual(press({ ...zip, target: '_blank' }), { stopped: false, link: undefined, file: undefined });
  document.querySelector = (what: string) => (what === 'base[target]' ? { getAttribute: () => '_blank' } : null);
  assert.equal(press(zip).stopped, false);
  assert.deepEqual(went, []);
});

test('a frame named body takes nothing from the page', () => {
  const { ask, write, texts, document, window } = open({ height: 800 });
  write('본문');
  window.getComputedStyle = (one: El) => one.style ?? assert.fail('not an element');
  document.body = { length: 0 };
  ask(1);
  assert.deepEqual(texts(), ['본문']);
});

test('a link to a file the page cannot show goes to the app', () => {
  const { press, went } = open({ height: 800, frames: ['본문'] });
  for (const name of ['x.pdf', '%EA%B0%95%EC%9D%98.PDF?a=1#page=2', 'x.md', 'x.ipynb', 'x.docx', 'x.zip']) {
    const href = `hvdoc://localhost/a/${name}`;
    for (const target of [undefined, '_blank', '본문']) assert.deepEqual(press({ href: name, ...(target && { target }) }), { stopped: true, link: undefined, file: href });
  }
  assert.deepEqual(went, []);
  for (const name of ['c.html', 'c.HTM#x', '#x', 'a.png', 'a.txt', 'a.csv', 'a.py', 'a.XML', 'a.mp3', 'a.mp4', '3']) assert.equal(press({ href: name }).stopped, false, name);
});

test('a page passes on what its frames ask the app to open', () => {
  const { from } = open({ height: 800 });
  assert.equal(from({ document: {} }, { hv: true, kind: 'file', href: 'hvdoc://localhost/a/x.pdf' }).length, 1);
});

test('a deck is read once its slide has text, not its buttons alone', () => {
  const { ask, pass, write, texts, window, document } = open({ height: 800 });
  window.__hvSlides = true;
  const slide = { innerText: '', offsetWidth: 980, offsetHeight: 552, getBoundingClientRect: () => ({ left: 0, top: 0, width: 980, height: 552 }) };
  document.getElementById = (id: string) => (id === 'slide-content' ? slide : null);
  write('Go to next slide');
  ask(1);
  pass(100);
  assert.deepEqual(texts(), []);
  slide.innerText = '첫 쪽';
  write('첫 쪽\nGo to next slide');
  pass(100);
  assert.deepEqual(texts(), ['첫 쪽\nGo to next slide']);
  // a slide of pictures alone is not waited for again
  slide.innerText = '';
  pass(2000);
  ask(2);
  assert.equal(texts().length, 2);
});

test('a link in a shadow tree goes as any other', () => {
  const { press } = open({ height: 800 });
  assert.equal(press({ href: 'https://hossam.kr/', shadow: true }).link, 'https://hossam.kr/');
  assert.equal(press({ href: 'x.pdf', shadow: true }).file, 'hvdoc://localhost/a/x.pdf');
});

test('a link to a folder shows its page, and one with none leaves the document', () => {
  const at = 'hvdoc://localhost/a/1.2%EC%A0%88/';
  const there = open({ height: 800, files: [at] });
  assert.equal(there.press({ href: '1.2절/' }).stopped, false);
  const { press, went, window } = open({ height: 800 });
  assert.deepEqual(press({ href: '1.2절/' }), { stopped: true, link: undefined, file: at });
  assert.deepEqual(went, []);
  // a deck takes it for a slide of its own
  window.__hvSlides = true;
  assert.equal(press({ href: '/' }).stopped, false);
});
