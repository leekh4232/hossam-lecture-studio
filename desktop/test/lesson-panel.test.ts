// The panel of a lecture's editor while it is typed in (src/lesson/edits.ts),
// and a mark let go of while it is dragged (src/lesson/editor.ts).
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Editor } from '../src/lesson/editor.ts';
import { putAround } from '../src/lesson/edits.ts';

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
