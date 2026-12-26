// The panel of a lecture's editor while it is typed in (src/lesson/edits.ts),
// a press on what is made anew under it (src/lesson/presses.ts), and a mark
// picked, dragged and let go of (src/lesson/editor.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Review } from '../src/draft/review.ts';
import { Editor } from '../src/lesson/editor.ts';
import { putAround } from '../src/lesson/edits.ts';
import { keepPresses } from '../src/lesson/presses.ts';

/** As much of an element as is used, which knows whether it was ever taken out. */
class El {
  parent: El | null = null;
  childNodes: El[] = [];
  className = '';
  left = 0;
  readonly tagName: string;
  readonly name: string;
  constructor(tagName: string, name: string, ...children: El[]) {
    this.tagName = tagName;
    this.name = name;
    this.put(0, children);
  }
  get parentNode() {
    return this.parent;
  }
  get parentElement() {
    return this.parent;
  }
  remove() {
    this.left++;
    this.parent!.childNodes = this.parent!.childNodes.filter((el) => el !== this);
    this.parent = null;
  }
  put(at: number, els: El[]) {
    for (const el of els) {
      if (el.parent) el.remove();
      el.parent = this;
    }
    this.childNodes.splice(at, 0, ...els);
  }
  before(...els: El[]) {
    this.parent!.put(this.parent!.childNodes.indexOf(this), els);
  }
  after(...els: El[]) {
    this.parent!.put(this.parent!.childNodes.indexOf(this) + 1, els);
  }
  get text(): string {
    return this.childNodes.length ? `${this.name}(${this.childNodes.map((el) => el.text).join(' ')})` : this.name;
  }
}
const put = (panel: El, nodes: El, held: El, again: El) => putAround(...([panel, nodes, held, again] as unknown as Parameters<typeof putAround>));

test('the field typed in stays where it is while all around it is made anew', () => {
  const held = new El('INPUT', 'held');
  const panel = new El('ASIDE', 'panel', new El('P', 'old1'), new El('LABEL', 'label', new El('#text', 'was'), held), new El('P', 'old2'));
  const again = new El('INPUT', 'again');
  const anew = () => new El('DIV', 'fresh', new El('P', 'new1'), new El('P', 'new2'), new El('LABEL', 'label', new El('#text', 'now'), again), new El('P', 'new3'));
  assert.equal(put(panel, anew(), held, again), true);
  assert.equal(panel.text, 'panel(new1 new2 label(now held) new3)');
  assert.equal(held.left + held.parent!.left, 0);
  // in a list of its own now: nothing is done
  const other = new El('INPUT', 'again');
  assert.equal(put(panel, new El('DIV', 'fresh', new El('DIV', 'picked', new El('LABEL', 'label', other))), held, other), false);
  assert.equal(panel.text, 'panel(new1 new2 label(now held) new3)');
});

test('a mark taken back or deleted while it is dragged is dragged no more', () => {
  const dragging = () => Object.assign(Object.create(Editor.prototype), { open: true, picked: 0, drag: { moved: true }, scene: 0, past: { undo: () => true, value: { scenes: [{ steps: [{}] }] }, set() {} }, flush() {}, changed() {} });
  for (const act of [(editor: Editor) => editor.undo(false), (editor: Editor) => editor.key('Delete')]) {
    const editor = dragging();
    act(editor);
    assert.deepEqual([editor.picked, editor.drag], [null, null]);
  }
});

test('a drag that waits for the check is not begun once the user takes something back', () => {
  const editor = Object.assign(Object.create(Editor.prototype), { press: { moved: null, up: false }, scene: 0, past: { undo: () => true }, flush() {}, changed() {} });
  editor.undo(false);
  assert.equal(editor.press, null);
});

test('a mark being dragged is let go of as another scene comes or the panel closes', () => {
  for (const act of [(editor: Editor) => editor.follow(1), (editor: Editor) => editor.show(false)]) {
    const editor = Object.assign(Object.create(Editor.prototype), { open: true, picked: 0, drag: { moved: true }, scene: 0, checking: null, panel: {}, layer: {}, flush() {}, render() {} });
    act(editor);
    assert.deepEqual([editor.picked, editor.drag], [null, null]);
  }
});

test('what is typed is taken and checked before the lecture is looked at', async () => {
  const did: string[] = [];
  const editor = Object.assign(Object.create(Editor.prototype), { flush: () => did.push('taken'), checking: Promise.resolve().then(() => did.push('checked')) });
  await editor.settle();
  assert.deepEqual(did, ['taken', 'checked']);
});

/** A page of buttons by their keys, and what is told as they are pressed. */
function pageOf() {
  const on: Record<string, (event: object) => void> = {};
  const clicks: string[] = [];
  const made = (key: string, name: string) => {
    const el = { dataset: { key }, isConnected: true, closest: (what: string) => (what === 'label' ? null : el), click: () => void clicks.push(name), getBoundingClientRect: () => ({ left: 0, top: 0, right: 80, bottom: 20 }) };
    return el;
  };
  const page = { els: [made('지우기', '1'), made('지우기', '2'), made('저장', '3')], querySelectorAll: () => page.els, addEventListener: (what: string, act: (event: object) => void) => (on[what] = act) };
  keepPresses(page as unknown as Document);
  const anew = (...keys: string[]) => {
    for (const el of page.els) el.isConnected = false;
    page.els = keys.map((key, i) => made(key, `${i + 1} anew`));
  };
  return { page, clicks, anew, down: (at: number) => on.mousedown({ button: 0, target: page.els[at] }), up: (clientX = 5) => on.mouseup({ clientX, clientY: 5 }) };
}

test('what is made anew while it is pressed has the click', () => {
  const { clicks, anew, down, up } = pageOf();
  down(1);
  anew('지우기', '지우기', '저장');
  up();
  assert.deepEqual(clicks, ['2 anew']);
  // only once
  up();
  assert.equal(clicks.length, 1);
});

test('no click is given for one that is still there, let go of elsewhere, or that may be another now', () => {
  const { clicks, anew, down, up } = pageOf();
  down(1);
  up();
  down(1);
  anew('지우기', '지우기', '저장');
  up(200);
  down(1);
  anew('지우기', '지우기', '지우기', '저장');
  up();
  assert.deepEqual(clicks, []);
});

test('a press is given to no button of another scene, nor of a draft read anew', () => {
  const editor = Object.assign(Object.create(Editor.prototype), { scene: 0, flush() {}, render() {} });
  const review = Object.assign(Object.create(Review.prototype), { host: { opened: { value: {}, draft: { scenes: [] } }, shown() {} }, panel: {}, render() {} });
  for (const other of [() => editor.follow(1), () => review.reread(undefined)]) {
    const { clicks, anew, down, up } = pageOf();
    down(1);
    other();
    anew('지우기', '지우기', '저장');
    up();
    assert.deepEqual(clicks, []);
  }
});

/** An editor whose first scene ends as its only mark does, and what it was at. */
function atTheEnd() {
  const step = { do: 'underline' };
  const mark = { step, begin: 2000, duration: 1000, end: Infinity, rects: [[0, 0, 10, 10]] };
  const times = [{ start: 0, length: 3000, marks: [mark] }, { start: 3000, length: 1000, marks: [] }];
  const at = { now: 2500 };
  const picture = { frame: { left: 0, top: 0, scale: 1, unit: 1 } };
  const editor = Object.assign(Object.create(Editor.prototype), {
    open: true,
    scene: 0,
    picked: null,
    drag: null,
    press: null,
    tool: null,
    checking: null,
    past: { value: { scenes: [{ steps: [step] }, {}] } },
    layer: { getBoundingClientRect: () => ({ left: 0, top: 0, width: 100, height: 100 }), setPointerCapture() {} },
    host: { opened: { times, lesson: { video: { width: 100, height: 100 } } }, picture, now: () => at.now, pause() {}, seek: (t: number) => ((at.now = t), editor.follow(t >= 3000 ? 1 : 0)) },
    flush() {},
    render() {},
    outline() {},
  });
  const press = { button: 0, clientX: 5, clientY: 5, target: { dataset: {} }, preventDefault() {} };
  return { editor, at, press };
}

test('a mark that ends as its scene does is picked and dragged in that scene', () => {
  const { editor, at, press } = atTheEnd();
  editor.down(press);
  assert.deepEqual([editor.scene, editor.picked, at.now], [0, 0, 2999]);
  assert.ok(editor.drag);
});

test('a press on the picture goes on once what was typed is checked', async () => {
  const { editor, press } = atTheEnd();
  let checked = () => {};
  editor.checking = new Promise<void>((resolve) => (checked = resolve)).then(() => (editor.checking = null));
  editor.down(press);
  editor.move({ ...press, clientX: 50 });
  assert.deepEqual([editor.picked, editor.drag], [null, null]);
  checked();
  await editor.checking;
  assert.equal(editor.picked, 0);
  assert.deepEqual([editor.drag.moved, editor.drag.to], [true, [50, 5]]);
});
