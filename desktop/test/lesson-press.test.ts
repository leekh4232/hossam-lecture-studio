// The panel of a lecture's editor and the row of tabs under a real mouse, in a
// browser (browser.ts): what is pressed is made anew by that very press.
import assert from 'node:assert/strict';
import { join } from 'node:path';
import { after, before, test } from 'node:test';
import { build } from 'esbuild';
import { Browser, skip, type Page } from './browser.ts';

let chrome: Browser;
if (!skip) {
  before(async () => (chrome = await Browser.launch()));
  after(() => chrome?.close());
}

/** `code` as a script of a page, which may import from src/. */
async function scriptOf(code: string): Promise<string> {
  const { outputFiles } = await build({ stdin: { contents: code, resolveDir: join(import.meta.dirname, '../src'), loader: 'ts' }, bundle: true, write: false, format: 'iife' });
  return outputFiles[0].text;
}
/** An empty page with an editor in it, of a lecture whose one scene is `scene`. */
async function editorOf(scene: object): Promise<Page> {
  const page = await chrome.open('nothing');
  await page.run(
    await scriptOf(`
      import { Editor } from './lesson/editor.ts';
      import { keepPresses } from './lesson/presses.ts';
      const [panel, layer] = [document.createElement('aside'), document.createElement('div')];
      document.body.replaceChildren(panel, layer);
      const times = [{ scene: { quiz: null, page: 1, stale: false }, start: 0, length: 3000, voice: 0, marks: [] }];
      const opened = { value: { scenes: [${JSON.stringify(scene)}] }, times, errors: [], lesson: { video: { width: 100, height: 100 } }, revise: async (value) => void (opened.value = value) };
      const editor = new Editor({ opened, picture: { frame: null }, now: () => 0, seek() {}, pause() {}, renewed() {}, changed() {}, goTo() {} }, panel, layer);
      keepPresses(document);
      editor.show(true);
      window.opened = opened;
    `),
  );
  return page;
}

test('the answer picked anew is the one that shows', { skip }, async () => {
  const page = await editorOf({ id: 'q', quiz: { question: '?', choices: ['가', '나'] } });
  const shown = await page.run(async () => {
    const select = document.querySelector<HTMLSelectElement>('[data-key=answer]')!;
    select.focus();
    select.value = '1';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await new Promise((resolve) => setTimeout(resolve, 100));
    return [document.querySelector<HTMLSelectElement>('[data-key=answer]')!.value, (window as any).opened.value.scenes[0].quiz.answer];
  });
  assert.deepEqual(shown, ['1', 1]);
  await page.close();
});

test('a mark is let go of in the list by the press that takes its new time', { skip }, async () => {
  const page = await editorOf({ id: 's', steps: [{ do: 'box', target: { text: 'a' }, start_ms: 200 }] });
  await page.run(() => document.querySelector<HTMLElement>('ol button')!.click());
  await page.run(() => {
    const field = document.querySelector<HTMLInputElement>('[data-key=start_ms]')!;
    field.focus();
    field.value = '900';
  });
  await page.press('ol button');
  assert.deepEqual(await page.run(() => [document.querySelector('ol button')!.ariaPressed, document.querySelector('ol button')!.textContent!.includes('0.9초')]), ['false', true]);
  await page.close();
});

test('a tab drawn anew while it is pressed is shown, and only its own button closes it', { skip }, async () => {
  const did = `window.did = []; const tabs = () => [1, 2].map((id) => ({ id, name: 'a' + id, path: null, dirty: false, shown: id === 1 })); window.hvShell = new Proxy({ tabs, look: 'line', folded: false, recordState: () => ({ phase: 'off' }), castState: () => ({ stage: 'off', viewers: [] }), showTab: (id) => did.push('show ' + id), closeTab: (id) => did.push('close ' + id) }, { get: (known, name) => Reflect.get(known, name) ?? (() => {}) });`;
  const page = await chrome.tab(await chrome.file('a.md', '글\n'), did);
  await page.run(await scriptOf(`import { keepPresses } from './lesson/presses.ts'; keepPresses(document);`));
  for (const selector of ['[data-tab="2"] .name', '[data-tab="2"] .x']) await page.press(selector, () => page.run('window.hvLook()'));
  assert.deepEqual(await page.run('did'), ['show 2', 'close 2']);
  await page.close();
});
