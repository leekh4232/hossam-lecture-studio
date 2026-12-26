// The automatic run that checks the app on this Mac, built only with
// HV_TEST=1 and run only by an app built with `--features test-driver`, when
// HV_TEST_PLAN names a plan. The window's page does the plan's steps one by
// one, on the viewer of the tab shown, with clicks and synthetic pen strokes
// as a user would, and writes what happened to the plan's log after each step.
import { invoke } from '@tauri-apps/api/core';
import { getCurrentWindow } from '@tauri-apps/api/window';
import type { Look } from '../platform/app-settings.ts';
import { CAST_CHANNEL } from '../platform/broadcast-state.ts';
import { RECORD_CHANNEL } from '../platform/record-state.ts';

type Step =
  | { do: 'wait-doc' }
  | { do: 'pen'; page: number }
  | { do: 'save' }
  | { do: 'close-doc' }
  | { do: 'recent'; row: number }
  | { do: 'pick'; path: string }
  | { do: 'drop'; paths: string[] }
  | { do: 'second-run'; args: string[] }
  | { do: 'windows' }
  | { do: 'tabs' }
  | { do: 'tab-close'; index: number }
  | { do: 'sheet'; button: string }
  | { do: 'full' }
  | { do: 'menu-tree' }
  | { do: 'menu'; id: string }
  | { do: 'fonts' }
  | { do: 'text-undo' }
  | { do: 'keep'; store: 'app' | 'settings'; id: string; value?: unknown }
  | { do: 'settings' }
  | { do: 'place'; path: string; scroll?: number; old?: boolean }
  | { do: 'hold'; seconds: number; mark: string }
  | { do: 'key'; code: string; into?: string }
  | { do: 'about' }
  | { do: 'panel'; x: number; y: number }
  | { do: 'panel-press'; label?: string; color?: number }
  | { do: 'select-text'; x: number; y: number }
  | { do: 'textbox-panel' }
  | { do: 'md' }
  | { do: 'open-md'; path: string }
  | { do: 'md-pen'; block: number }
  | { do: 'md-look'; font?: 'up' | 'down'; theme?: string; style?: string }
  | { do: 'md-key'; code: string }
  | { do: 'md-panel' }
  | { do: 'md-edit'; path: string; text: string }
  | { do: 'md-settings' }
  | { do: 'tab-show'; index: number }
  | { do: 'pdf-ink' }
  | { do: 'open-html'; path: string }
  | { do: 'html' }
  | { do: 'html-probe' }
  | { do: 'html-pen' }
  | { do: 'html-wheel'; y: number }
  | { do: 'html-key'; code: string }
  | { do: 'doc-menu'; id: string }
  | { do: 'alt-key'; digit: number }
  | { do: 'bar' }
  | { do: 'doc-panel' }
  | { do: 'slidev-switch'; to: 'slidev' | 'md' }
  | { do: 'slide-go'; next: boolean }
  | { do: 'mcp'; on: boolean }
  | { do: 'md-select' }
  | { do: 'theme'; dark: boolean }
  | { do: 'look'; look: Look; folded?: boolean }
  | { do: 'press'; on: string; settings?: boolean; window?: boolean }
  | { do: 'finish'; press?: string; over?: string; nth?: number; type?: [string, string]; seek?: number; after?: number }
  | { do: 'lesson'; press?: string; at?: number; key?: string; menu?: string; type?: [string, string]; drag?: { from: [number, number]; to: [number, number]; corner?: number; alt?: boolean }; after?: number }
  | { do: 'class'; press?: 'start' | 'pause' | 'end' | 'close'; menu?: string; tool?: 'pen' | 'marker' | 'eraser' | 'fade'; stroke?: [from: number, to: number, y: number]; after?: number }
  | { do: 'begin'; type?: Record<string, string>; press?: string; after?: number }
  | { do: 'pen-down'; up?: boolean }
  | { do: 'drag'; from: [number, number]; to: number }
  | { do: 'size'; width: number; height: number }
  | { do: 'snap'; path: string }
  | { do: 'window'; label: string; script?: string; after?: number; path: string }
  | { do: 'refused'; command: string }
  | { do: 'on-air'; on: boolean }
  | { do: 'mcp-bar' }
  | { do: 'mcp-settings' }
  | { do: 'record'; scope: 'window' | 'display'; record: Record<string, unknown>; seconds: number; pause: number; after: number }
  | { do: 'rec-settings' };

type Plan = { log: string; steps: Step[] };
type Entry = Record<string, unknown>;

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));
/** As `sleep`, for a moment only: a window out of sight has its timers slowed, but not its messages. */
async function moment(ms: number): Promise<void> {
  const { port1, port2 } = new MessageChannel();
  for (const end = performance.now() + ms; performance.now() < end; ) {
    await new Promise((resolve) => {
      port1.onmessage = resolve;
      port2.postMessage(null);
    });
  }
}

/** Where a long step got to, written beside the plan's log as it goes (`<log>.marks`). */
let logPath = '';
const marks: string[] = [];
const mark = (what: string) => {
  marks.push(`${Date.now()} ${what}`);
  void invoke('test_log', { path: `${logPath}.marks`, text: marks.join('\n') });
};

/** The viewer of the tab shown, as its frame's window. */
const view = () => document.querySelector<HTMLIFrameElement>('#frames iframe.shown')!.contentWindow as Window & typeof globalThis;
const byId = (id: string) => view().document.getElementById(id)!;

async function until<T>(check: () => T | null | undefined | false, ms: number): Promise<T> {
  const end = performance.now() + ms;
  for (;;) {
    let value: T | null | undefined | false = null;
    try {
      value = check();
    } catch {} // a frame between pages
    if (value) return value;
    if (performance.now() > end) throw new Error(`timed out after ${ms} ms`);
    await sleep(50);
  }
}

const docShown = () => byId('empty').hidden && view().document.querySelector('#pages .page canvas');
const toast = () => byId('toast').textContent ?? '';

/** A wavy pen line across the middle of page `page`, made of synthetic pointer events of the viewer's own frame. */
async function penLine(page: number): Promise<Entry> {
  const w = view();
  const doc = w.document;
  doc.querySelector<HTMLElement>('[data-mode=markup]')!.click();
  doc.querySelector<HTMLElement>('[data-tool=pen]')!.click();
  doc.querySelectorAll<HTMLElement>('#pages .page')[page].scrollIntoView({ block: 'center' });
  const box = await until(() => {
    const box = doc.querySelectorAll<HTMLElement>('#pages .page')[page];
    return box?.querySelector('canvas') && box;
  }, 30_000);
  await sleep(500);
  const rect = box.getBoundingClientRect();
  const y0 = (Math.max(rect.top, 0) + Math.min(rect.bottom, w.innerHeight)) / 2;
  const points = Array.from({ length: 24 }, (_, i) => [rect.left + rect.width * (0.25 + (0.5 * i) / 23), y0 + Math.sin(i / 3) * 30]);
  const init = (x: number, y: number, buttons: number): PointerEventInit => ({
    bubbles: true, cancelable: true, composed: true, pointerId: 7, pointerType: 'pen', isPrimary: true, button: 0, buttons, clientX: x, clientY: y, pressure: buttons ? 0.5 : 0,
  });
  // the web view lets only a pointer it knows be captured; a synthetic one is not
  const capture = w.Element.prototype.setPointerCapture;
  w.Element.prototype.setPointerCapture = function (id: number) {
    try {
      capture.call(this, id);
    } catch {}
  };
  try {
    const [x, y] = points[0];
    (doc.elementFromPoint(x, y) ?? box).dispatchEvent(new w.PointerEvent('pointerdown', init(x, y, 1)));
    for (const [px, py] of points.slice(1)) {
      box.dispatchEvent(new w.PointerEvent('pointermove', init(px, py, 1)));
      await sleep(16);
    }
    const [ex, ey] = points.at(-1)!;
    box.dispatchEvent(new w.PointerEvent('pointerup', init(ex, ey, 0)));
  } finally {
    w.Element.prototype.setPointerCapture = capture;
  }
  await until(() => !byId('doc-dirty').hidden, 15_000);
  doc.querySelector<HTMLElement>('[data-mode=view]')!.click();
  return { dirty: true };
}

/** Presses the pointer at (`x`, `y`) on the viewer's `box` and lets go, with synthetic events. */
function click(box: HTMLElement, x: number, y: number): void {
  const w = view();
  const init = (buttons: number): PointerEventInit => ({ bubbles: true, cancelable: true, composed: true, pointerId: 8, pointerType: 'mouse', isPrimary: true, button: 0, buttons, clientX: x, clientY: y });
  // the web view lets only a pointer it knows be captured; a synthetic one is not
  const capture = w.Element.prototype.setPointerCapture;
  w.Element.prototype.setPointerCapture = function (id: number) {
    try {
      capture.call(this, id);
    } catch {}
  };
  try {
    (w.document.elementFromPoint(x, y) ?? box).dispatchEvent(new w.PointerEvent('pointerdown', init(1)));
    box.dispatchEvent(new w.PointerEvent('pointerup', init(0)));
  } finally {
    w.Element.prototype.setPointerCapture = capture;
  }
}

/** A right click at (`x`, `y`) on what is there, or on `on`: whether the page took it, and the panel it opened. */
async function rightClick(x: number, y: number, on?: Element): Promise<Entry> {
  const w = view();
  const panel = w.document.querySelector<HTMLElement>('.hv-panel');
  if (panel?.matches(':popover-open')) panel.hidePopover();
  const target = on ?? w.document.elementFromPoint(x, y)!;
  const event = new w.MouseEvent('contextmenu', { bubbles: true, cancelable: true, composed: true, button: 2, buttons: 0, clientX: x, clientY: y });
  target.dispatchEvent(event);
  await sleep(300);
  return { target: target.className, taken: event.defaultPrevented, ...panelNow() };
}

/** The right click's panel: whether it is open, where, and its buttons by row (* pressed, - off). */
function panelNow(): Entry {
  const w = view();
  const panel = w.document.querySelector<HTMLElement>('.hv-panel');
  if (!panel?.matches(':popover-open')) return { open: false };
  const r = panel.getBoundingClientRect();
  return {
    open: true,
    rect: [r.left, r.top, r.right, r.bottom].map(Math.round),
    window: [w.innerWidth, w.innerHeight],
    inside: r.left >= 0 && r.top >= 0 && r.right <= w.innerWidth && r.bottom <= w.innerHeight,
    rows: [...panel.querySelectorAll('.row')].map((row) =>
      [...row.querySelectorAll('button')].map((b) => `${b.getAttribute('aria-pressed') === 'true' ? '*' : ''}${b.disabled ? '-' : ''}${b.getAttribute('aria-label')}`),
    ),
  };
}

/** The tool, mode, color and width the strip shows now. */
function toolsNow(): Entry {
  const doc = view().document;
  const pressed = (selector: string) => doc.querySelector<HTMLElement>(`${selector}[aria-pressed=true]`);
  return {
    tool: pressed('#strip [data-tool]')?.dataset.tool ?? null,
    mode: pressed('#modes [data-mode]')?.dataset.mode ?? null,
    color: pressed('#strip > .sw')?.dataset.color ?? null,
    width: (pressed('#pens .presets[data-for=width] button') as HTMLButtonElement | null)?.value ?? null,
  };
}

/** The point at fractions (`x`, `y`) of the first page, or of an md's or HTML's layer of lines. */
function onPage(x: number, y: number): [HTMLElement, number, number] {
  const page = view().document.querySelector<HTMLElement>('#pages .page, .hv-ink')!;
  const r = page.getBoundingClientRect();
  return [page, r.left + r.width * x, r.top + r.height * y];
}

/** What the window shows once a document opened, in its tab or a new one, shows. */
async function opened(): Promise<Entry> {
  await sleep(500);
  await until(docShown, 60_000);
  return shownNow();
}

/** The tabs as the window's page shows them, and the viewer of the one shown. */
async function shownNow(): Promise<Entry> {
  const doc = view().document;
  return {
    title: await getCurrentWindow().title(),
    bar: doc.querySelector('#look-tabs .tab') !== null,
    tabs: barNow(),
    frames: document.querySelectorAll('#frames iframe').length,
    name: byId('doc-name').textContent,
    sub: byId('doc-sub').textContent,
    empty: !byId('empty').hidden,
    dirty: !byId('doc-dirty').hidden,
    sheet: doc.querySelector('.sheet[open]')?.textContent?.slice(0, 160) ?? null,
    toast: toast(),
    find: !byId('find-box').hidden,
    present: doc.body.hasAttribute('data-present'),
    full: await getCurrentWindow().isFullscreen(),
    pageWidth: Math.round(doc.querySelector('#pages .page')?.getBoundingClientRect().width ?? 0),
  };
}

// ---------- md and notebooks ----------

const mdShown = () => {
  const doc = view().document;
  return view().location.pathname.endsWith('/md/viewer.html') && !doc.body.classList.contains('v-no-doc') && doc.querySelector('#v-doc > *') && doc;
};

/** The tabs of the window. */
const barNow = () => window.hvShell!.tabs().map(({ name, shown }) => `${shown ? '*' : ''}${name ?? '-'}`);
/** The tab of `index`, by its place in the row. */
const tabAt = (index: number) => window.hvShell!.tabs()[index].id;

const rounded = (r: DOMRect) => [r.left, r.top, r.width, r.height].map(Math.round);

/** The md viewer of the tab shown: the document, its look, and the pen lines over it, each with the box of block `block` (the one drawn on). */
async function mdNow(block = 2): Promise<Entry> {
  const doc = await until(mdShown, 30_000);
  await sleep(800);
  const lines = [...doc.querySelectorAll('.hv-ink path')];
  const target = doc.querySelectorAll('#v-doc > *')[block];
  return {
    tabs: barNow(),
    title: await getCurrentWindow().title(),
    name: doc.getElementById('v-filename')!.textContent,
    kind: doc.getElementById('v-kind')!.textContent,
    theme: doc.documentElement.dataset.viewerTheme,
    style: doc.documentElement.dataset.docStyle,
    fontSize: doc.documentElement.style.fontSize,
    blocks: doc.querySelectorAll('#v-doc > *').length,
    toc: doc.querySelectorAll('#v-toc a').length,
    highlighted: doc.querySelectorAll('#v-doc .hljs, #v-doc [class^=hljs-]').length,
    images: [...doc.querySelectorAll<HTMLImageElement>('#v-doc img')].map((img) => `${img.getAttribute('data-src') ?? img.getAttribute('src')}:${img.naturalWidth}`),
    live: !doc.getElementById('v-live')!.hidden,
    lines: lines.length,
    lineBox: lines[0] ? rounded(lines[0].getBoundingClientRect()) : null,
    blockBox: target ? rounded(target.getBoundingClientRect()) : null,
    tool: doc.body.dataset.markupTool ?? null,
    went: doc.body.dataset.went ?? null,
  };
}

/** A wavy pen line over the middle of block `block` of the md viewer shown, made of synthetic pointer events. */
async function mdPen(block: number): Promise<Entry> {
  const doc = await until(mdShown, 30_000);
  doc.querySelector<HTMLElement>('.hv-bar #strip [data-tool=pen]')!.click();
  const target = doc.querySelectorAll<HTMLElement>('#v-doc > *')[block];
  target.scrollIntoView({ block: 'center' });
  await sleep(500);
  const r = target.getBoundingClientRect();
  await stroke(doc.querySelector('.hv-ink')!, r.left + r.width * 0.2, r.left + r.width * 0.8, r.top + r.height / 2);
  doc.querySelector<HTMLElement>('.hv-bar #modes [data-mode=view]')!.click();
  return mdNow(block);
}

// ---------- html ----------

const htmlShown = () => {
  const doc = view().document;
  return view().location.pathname.endsWith('/html.html') && doc.getElementById('doc') && doc;
};

/** Where each HTML viewer's page last heard its page scrolled and the slides it said (html-bridge.js), from the first look at it. */
const heard = new WeakMap<Window, Entry | null>();
function listen(w: Window): void {
  if (heard.has(w)) return;
  heard.set(w, null);
  w.addEventListener('message', (event) => {
    const said = event.data;
    // where it scrolled, and every slide it said
    if (said?.hv && said.kind === 'scroll') heard.set(w, { ...heard.get(w), x: said.x, y: said.y });
    if (said?.hv && said.kind === 'slide') heard.set(w, { ...heard.get(w), slides: [...((heard.get(w)?.slides as number[]) ?? []), said.n] });
    if (said?.hv && said.kind === 'went') heard.set(w, { ...heard.get(w), went: [...((heard.get(w)?.went as string[]) ?? []), `${said.how} ${said.href}`] });
  });
}

/** The computed look of the bar, its pressed mode and button and a button that is off, to hold beside the PDF viewer's. */
function lookOf(bar: Element): Entry {
  const w = view();
  const look = (el: Element | null) => {
    if (!el) return null;
    const css = w.getComputedStyle(el);
    return [css.backgroundColor, css.color, css.boxShadow, css.borderColor, css.opacity, css.fontWeight].join(' | ');
  };
  return {
    bar: look(bar),
    mode: look(bar.querySelector('#modes [aria-pressed=true]')),
    modeOff: look(bar.querySelector('#modes [aria-pressed=false]:not(:disabled)')),
    pressed: look(bar.querySelector('.ibtn[aria-pressed=true]')),
    off: look(bar.querySelector('button:disabled, button[aria-disabled=true]')),
  };
}

/** The toolbar of the viewer shown: its buttons in order (- off), the menus' items, and whether the old floating strip is gone. */
function barShown(): Entry {
  const doc = view().document;
  const bar = doc.querySelector('.hv-bar header.tb') ?? doc.querySelector('header.tb');
  if (!bar) return { bar: null };
  const shown = (el: Element) => !(el as HTMLElement).hidden && !el.closest('[hidden]:not(#tools)');
  return {
    buttons: [...bar.querySelectorAll('button')].filter(shown).map((b) => `${b.disabled || b.getAttribute('aria-disabled') === 'true' ? '-' : ''}${b.id || b.dataset.mode || b.textContent!.trim()}`),
    strip: [...doc.querySelectorAll('#strip [data-tool]')].map((b) => `${(b as HTMLButtonElement).disabled ? '-' : ''}${(b as HTMLElement).dataset.tool}`),
    top: Math.round(bar.getBoundingClientRect().top),
    height: Math.round(bar.getBoundingClientRect().height),
    oldStrip: !!doc.querySelector('.hv-strip'),
    look: lookOf(bar),
  };
}

/** The HTML viewer of the tab shown: its frame (whose page this one cannot reach), and the pen lines over it. */
async function htmlNow(): Promise<Entry> {
  const doc = await until(htmlShown, 30_000);
  listen(view());
  await sleep(1000);
  const frame = doc.getElementById('doc') as HTMLIFrameElement;
  const lines = [...doc.querySelectorAll('.hv-ink path')];
  let reached: string;
  try {
    reached = frame.contentDocument ? 'reached' : 'no document';
  } catch (error) {
    reached = String(error).slice(0, 80);
  }
  return {
    tabs: barNow(),
    title: await getCurrentWindow().title(),
    src: frame.src.replace(/\/[0-9a-f]{24}\//, '/<id>/'),
    sandbox: frame.getAttribute('sandbox'),
    reached,
    ipc: doc.body.dataset.ipc ?? null,
    failed: !doc.getElementById('failed')!.hidden,
    transform: frame.style.transform,
    said: heard.get(view()) ?? null,
    stageTop: doc.getElementById('stage')!.scrollTop,
    sub: doc.querySelector('.hv-bar #doc-sub')?.textContent ?? null,
    slide: doc.body.dataset.slide ?? null,
    frame: rounded(frame.getBoundingClientRect()),
    lines: lines.length,
    lineBox: lines[0] ? rounded(lines[0].getBoundingClientRect()) : null,
    tool: doc.body.dataset.markupTool ?? null,
  };
}

/** A wavy pen line of synthetic pointer events on the layer `layer` of the viewer shown, from x0 to x1 at y. */
async function stroke(layer: Element, x0: number, x1: number, y: number): Promise<void> {
  const w = view();
  const init = (x: number, y: number, buttons: number): PointerEventInit => ({
    bubbles: true, cancelable: true, composed: true, pointerId: 9, pointerType: 'pen', isPrimary: true, button: 0, buttons, clientX: x, clientY: y,
  });
  const capture = w.Element.prototype.setPointerCapture;
  w.Element.prototype.setPointerCapture = function (id: number) {
    try {
      capture.call(this, id);
    } catch {}
  };
  try {
    const points = Array.from({ length: 20 }, (_, i) => [x0 + ((x1 - x0) * i) / 19, y + Math.sin(i / 3) * 6]);
    layer.dispatchEvent(new w.PointerEvent('pointerdown', init(points[0][0], points[0][1], 1)));
    for (const [x, y] of points.slice(1)) {
      layer.dispatchEvent(new w.PointerEvent('pointermove', init(x, y, 1)));
      await moment(16);
    }
    layer.dispatchEvent(new w.PointerEvent('pointerup', init(points[19][0], points[19][1], 0)));
  } finally {
    w.Element.prototype.setPointerCapture = capture;
  }
}

/** What the viewer shown shows, whichever kind it is. */
async function docNow(): Promise<Entry> {
  if (htmlShown()) return htmlNow();
  if (mdShown()) return { ...(await mdNow()), zoom: view().document.getElementById('v-doc')!.style.zoom };
  return shownNow();
}

async function run(step: Step): Promise<Entry> {
  switch (step.do) {
    case 'wait-doc': {
      const start = performance.now();
      await until(docShown, 300_000);
      return { shownMs: Math.round(performance.now() - start), pages: view().document.querySelectorAll('#pages .page').length, ...(await shownNow()) };
    }
    case 'pen':
      return penLine(step.page);
    case 'save': {
      const before = toast();
      const start = performance.now();
      byId('save-btn').click();
      const said = await until(() => toast() !== before && /저장했습니다|못했습니다|없습니다/.test(toast()) && toast(), 900_000);
      return { toast: said, saveMs: Math.round(performance.now() - start), dirty: !byId('doc-dirty').hidden };
    }
    case 'close-doc':
      view().document.querySelector<HTMLElement>('[data-act=close]')!.click();
      await sleep(2000);
      return shownNow();
    case 'recent': {
      const rows = await until(() => {
        const rows = view().document.querySelectorAll<HTMLElement>('#recent-list > *');
        return rows.length > 0 && rows;
      }, 10_000);
      const names = [...rows].map((row) => row.textContent);
      rows[step.row].click();
      return { rows: names, after: await opened() };
    }
    case 'pick':
      // the open dialog cannot be clicked here: the file it would give, opened as one picked
      await invoke('test_pick', { path: step.path });
      return { after: await opened() };
    case 'drop':
      // a drop on the window cannot be made here: the paths the system would give, as dropped (macOS)
      await invoke('test_drop', { paths: step.paths });
      // a dropped md or HTML is no PDF to wait for: the tabs a while after
      await sleep(3000);
      return { tabs: barNow() };
    case 'second-run':
      return { exit: await invoke('test_second_run', { args: step.args }), after: await opened(), windows: await invoke('test_windows') };
    case 'windows':
      return { windows: await invoke('test_windows') };
    case 'tabs':
      return shownNow();
    case 'tab-close':
      window.hvShell!.closeTab(tabAt(step.index));
      await sleep(2000);
      return shownNow();
    case 'sheet': {
      const button = [...view().document.querySelectorAll<HTMLElement>('.sheet[open] button')].find((b) => b.textContent?.trim() === step.button);
      if (!button) throw new Error(`no button ${step.button}`);
      button.click();
      await sleep(2000);
      return shownNow();
    }
    case 'full': {
      const button = byId('full-btn');
      // where the page and the viewer stand, for the top of the first page cut off in full screen (Windows)
      const state = async () => ({
        ...(await shownNow()),
        element: view().document.fullscreenElement !== null,
        pressed: button.getAttribute('aria-pressed'),
        shellScrollY: window.scrollY,
        frameHeight: view().innerHeight,
        mainScrollTop: view().document.querySelector('.main')?.scrollTop ?? null,
      });
      button.click();
      await sleep(3000);
      const on = await state();
      button.click();
      await sleep(3000);
      return { on, off: await state() };
    }
    case 'menu-tree':
      return { menu: await invoke('test_menu') };
    case 'menu':
      // the item as if clicked with the window in front: the app's own handling, not a click on the bar
      await invoke('test_menu_click', { id: step.id });
      await sleep(1500);
      return { after: await shownNow() };
    case 'fonts': {
      // the system's fonts reach the viewer's frame through the window's page
      const fonts = (await view().queryLocalFonts?.()) ?? [];
      const korean = fonts.find((font) => /Apple SD Gothic Neo/.test(font.family));
      return { count: fonts.length, korean: korean?.postscriptName, bytes: korean ? (await korean.blob()).size : 0 };
    }
    case 'text-undo': {
      // the menu's 실행 취소 in a text box of the viewer undoes its typing
      const doc = view().document;
      const input = doc.body.appendChild(doc.createElement('input'));
      input.focus();
      doc.execCommand('insertText', false, 'abc');
      const typed = input.value;
      await invoke('test_menu_click', { id: 'undo' });
      await sleep(500);
      const after = input.value;
      input.remove();
      return { typed, after };
    }
    case 'keep':
      // a setting as 설정 keeps it, or none (the default) without a value; the window's page takes it when 설정 closes
      if (step.value === undefined) await invoke('store_delete', { name: step.store, id: step.id });
      else await invoke('store_put', { name: step.store, value: { id: step.id, value: step.value } });
      window.hvShell!.openSettings();
      await sleep(500);
      window.hvShell!.closeSettings();
      return {};
    case 'settings': {
      window.hvShell!.openSettings();
      const frame = document.getElementById('settings-frame') as HTMLIFrameElement;
      const doc = await until(() => frame.contentDocument?.getElementById('sec-window') && frame.contentDocument, 10_000);
      const seen = {
        nav: [...doc.querySelectorAll('#nav [role=tab]')].map((tab) => `${tab.getAttribute('aria-selected') === 'true' ? '*' : ''}${tab.textContent}`),
        rows: [...doc.querySelectorAll('section:not([hidden]) .lrow .l')].map((label) => label.firstChild?.textContent),
        open: [...doc.querySelectorAll('#sec-open .lrow:not([hidden]) .l')].filter((label) => label.closest('.group:not([hidden])')).map((label) => label.firstChild?.textContent),
        version: doc.getElementById('about-version')?.textContent,
      };
      frame.contentWindow!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await sleep(500);
      return { ...seen, closedByEsc: document.getElementById('settings')!.hidden };
    }
    case 'record': {
      // a synthetic recording (a test pattern and two tones, asking the system for nothing) as the toolbar starts it:
      // the scope's choice, 3·2·1, the toolbar while it records, a pause, and its end without the closing message
      await invoke('store_put', { name: 'app', value: { id: 'record', value: { ...step.record, scope: step.scope === 'window' ? 'display' : 'window', synthetic: true } } });
      const bar = () => {
        const rec = view().document.getElementById('rec-btn');
        const pause = view().document.getElementById('rec-pause-btn');
        return { rec: rec && { on: rec.classList.contains('on'), title: rec.title, time: rec.textContent }, pause: pause && { title: pause.title, disabled: (pause as HTMLButtonElement).disabled } };
      };
      const before = bar();
      mark('toggle');
      window.hvShell!.recordToggle();
      const pick = await until(() => document.querySelector<HTMLDialogElement>('.hv-rec-pick'), 10_000);
      const picked = pick.querySelector<HTMLInputElement>('input:checked')?.value;
      const choices = [...pick.querySelectorAll('.hv-choice')].map((choice) => choice.textContent?.trim());
      pick.querySelector<HTMLInputElement>(`input[value=${step.scope}]`)!.click();
      pick.querySelector<HTMLElement>('[value=start]')!.click();
      mark('picked');
      const counts: string[] = [];
      const counted = performance.now();
      const count = await until(() => document.querySelector<HTMLElement>('.hv-count'), 10_000);
      mark('counting');
      const { fontSize, color, pointerEvents } = getComputedStyle(count);
      const countStyle = { fontSize, color, pointerEvents };
      while (document.querySelector('.hv-count')) {
        if (counts.at(-1) !== count.textContent) counts.push(count.textContent ?? '');
        await sleep(100);
      }
      const countMs = Math.round(performance.now() - counted);
      mark(`counted ${window.hvShell!.recordState().phase}`);
      await sleep(step.seconds * 1000);
      const recording = { state: window.hvShell!.recordState().phase, ...bar() };
      mark('pause');
      window.hvShell!.recordPause();
      await sleep(step.pause * 1000);
      const paused = { state: window.hvShell!.recordState().phase, ...bar() };
      mark(`resume ${paused.state}`);
      window.hvShell!.recordPause();
      await sleep(step.after * 1000);
      mark(`stop ${window.hvShell!.recordState().phase}`);
      const ended = await invoke('rec_stop');
      mark('stopped');
      return { before, picked, choices, counts, countStyle, countMs, recording, paused, ended };
    }
    case 'rec-settings': {
      window.hvShell!.openSettings();
      const frame = document.getElementById('settings-frame') as HTMLIFrameElement;
      const doc = await until(() => frame.contentDocument?.getElementById('sec-record') && frame.contentDocument, 10_000);
      doc.querySelector<HTMLElement>('[aria-controls=sec-record]')!.click();
      await sleep(300);
      const section = doc.getElementById('sec-record')!;
      const seen = {
        shown: !section.hidden,
        rows: [...section.querySelectorAll('.lrow .l')].map((label) => label.textContent),
        quality: [...section.querySelectorAll('select option')].map((option) => option.textContent),
        notes: [...section.querySelectorAll('p')].map((p) => p.textContent),
      };
      frame.contentWindow!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
      await sleep(500);
      return seen;
    }
    case 'place': {
      // the reading place kept for the file at `path`, after scrolling the viewer to `scroll`;
      // `old` keeps it again as places were kept before they said `at` (the middle of the view)
      const main = view().document.querySelector<HTMLElement>('.main');
      if (main && step.scroll !== undefined) {
        main.scrollTop = step.scroll;
        await sleep(1500);
      }
      const entry = (await invoke<Entry[]>('store_all', { name: 'recent' })).find((e) => e.path === step.path);
      if (step.old && entry?.place) {
        const place = { ...(entry.place as Entry) };
        delete place.at;
        delete place.px;
        await invoke('store_put', { name: 'recent', value: { ...entry, place } });
      }
      return { mainScrollTop: main?.scrollTop ?? null, clientHeight: main?.clientHeight ?? null, sub: byId('doc-sub').textContent, place: entry?.place ?? null };
    }
    case 'hold':
      // time for a program outside (the MCP's check calls it); the log names the hold before it starts
      await sleep(step.seconds * 1000);
      return {};
    case 'md-select': {
      // the first paragraph of the md shown selected, as a user would drag over it
      const doc = await until(mdShown, 30_000);
      const p = doc.querySelector('#v-doc p')!;
      view().getSelection()!.selectAllChildren(p);
      return { selected: String(view().getSelection()) };
    }
    case 'theme':
      // the window's own look, dark or light; the bar of the viewer shown then
      await invoke('test_theme', { dark: step.dark });
      await sleep(800);
      return { dark: view().matchMedia('(prefers-color-scheme: dark)').matches, ...barShown() };
    case 'look': {
      // 「화면 모양」, as 환경 설정 picks it, and the row of tools folded or not
      window.hvShell!.setLook(step.look);
      window.hvShell!.setFolded(step.folded === true);
      await sleep(600);
      const main = view().document.querySelector<HTMLElement>('#main, #v-viewer, #stage');
      return { look: view().document.documentElement.dataset.look, main: main && rounded(main.getBoundingClientRect()), ...toolsNow() };
    }
    case 'press': {
      // a button of the viewer shown, of 환경 설정, or of the window's own page, by its selector
      const doc = step.window ? document : step.settings ? (document.getElementById('settings-frame') as HTMLIFrameElement).contentDocument! : view().document;
      const button = await until(() => doc.querySelector<HTMLElement>(step.on), 5_000);
      button.click();
      await sleep(600);
      return { shown: button.checkVisibility(), ...(step.settings ? {} : toolsNow()) };
    }
    case 'finish': {
      // the video made of a lecture, looked at: a button pressed there or `over` it in the window, a field typed in, and what it shows a while after
      const doc = view().document;
      const said: string[] = [];
      window.hvAnswer = view().hvAnswer = (what) => said.push(what) > 0;
      if (step.over) (await until(() => document.querySelector<HTMLElement>(step.over!), 5_000)).click();
      if (step.press) (await until(() => doc.querySelectorAll<HTMLElement>(step.press!)[step.nth ?? 0], 5_000)).click();
      if (step.type) {
        const field = doc.querySelector<HTMLInputElement>(step.type[0])!;
        field.value = step.type[1];
        field.dispatchEvent(new Event('input', { bubbles: true }));
      }
      const video = doc.querySelector('video');
      if (step.seek !== undefined && video) video.currentTime = step.seek;
      await sleep(step.after ?? 500);
      const all = (selector: string, of: ParentNode = doc) => [...of.querySelectorAll<HTMLElement>(selector)].filter((each) => each.checkVisibility()).map((each) => `${each.textContent!.trim()}${(each as HTMLButtonElement).disabled ? ' -' : ''}`);
      const fields = [...doc.querySelectorAll<HTMLTextAreaElement>('#made > label > :is(input, textarea)')].map(({ value }) => value);
      const cover = doc.querySelector<HTMLImageElement>('#made .cover');
      return { said, tab: view().location.pathname, on: doc.getElementById('finish')?.hidden === false, head: all('#finish .head > *'), found: all('#made h3, #made > div > ol button'), fields, counts: all('#made > label > span'), refused: all('#made .errors li'), scenes: all('#made .scenes button'), video: video && { at: video.currentTime, length: video.duration, width: video.videoWidth, ready: video.readyState, error: video.error?.message, paused: video.paused }, cover: cover && [cover.naturalWidth, cover.naturalHeight, cover.src.split('?')[1]], asked: doc.querySelector('dialog')?.textContent, making: all('.hv-making > *', document) };
    }
    case 'lesson': {
      // the player of a lecture: a button pressed, a key, a time gone to, a field of the editor typed in, or a drag over the picture in fractions of it, and what it shows a while after
      const doc = view().document;
      const text = (id: string) => (byId(id).checkVisibility() ? byId(id).textContent!.trim() : null);
      if (step.press) (await until(() => doc.querySelector<HTMLElement>(step.press!), 5_000)).click();
      if (step.key) doc.body.dispatchEvent(new (view().KeyboardEvent)('keydown', { key: step.key, bubbles: true, cancelable: true }));
      if (step.at !== undefined) {
        const slider = byId('at') as HTMLInputElement;
        slider.value = String(step.at);
        for (const type of ['input', 'change']) slider.dispatchEvent(new Event(type));
      }
      if (step.menu) view().viewerMenu![step.menu]!();
      if (step.type) {
        const field = await until(() => doc.querySelector<HTMLInputElement>(`#panel [data-key="${step.type![0]}"]`), 5_000);
        field.focus();
        field.value = step.type[1];
        field.dispatchEvent(new Event('input', { bubbles: true }));
        if (field.matches('select, [type=color]')) field.dispatchEvent(new Event('change'));
        else field.dispatchEvent(new (view().FocusEvent)('focusout'));
      }
      if (step.drag) {
        const { from, to, corner, alt: altKey } = step.drag;
        const layer = byId('marks');
        const { left, top, width, height } = layer.getBoundingClientRect();
        const capture = view().Element.prototype.setPointerCapture;
        view().Element.prototype.setPointerCapture = () => {};
        const on = corner === undefined ? layer : layer.querySelector(`[data-corner="${corner}"]`)!;
        for (const [type, [x, y]] of [['pointerdown', from], ['pointermove', to], ['pointerup', to]] as const) {
          (type === 'pointerdown' ? on : layer).dispatchEvent(new (view().PointerEvent)(type, { bubbles: true, cancelable: true, pointerId: 9, button: 0, altKey, clientX: left + width * x, clientY: top + height * y }));
        }
        view().Element.prototype.setPointerCapture = capture;
      }
      await sleep(step.after ?? 300);
      const editing = byId('panel').checkVisibility() && {
        said: doc.querySelector('#panel [role=status]')?.textContent,
        errors: [...doc.querySelectorAll('#panel .errors li')].map((each) => each.textContent),
        marks: [...doc.querySelectorAll('#panel ol button')].map((each) => (each.ariaPressed === 'true' ? '* ' : '') + each.textContent),
        frame: doc.querySelectorAll('#marks .frame').length,
      };
      const now = { editing, asked: doc.querySelector('dialog h3')?.textContent, dirty: window.hvShell!.tabs().find(({ shown }) => shown)?.dirty };
      if (view().hvDraft) {
        // the review of a draft, by the same steps
        const rows = [...doc.querySelectorAll('#scenes button')].map((each) => `${each.ariaCurrent === 'true' ? '* ' : ''}${each.querySelector('b')!.textContent} | ${each.querySelector('small')!.textContent}`);
        return { ...now, rows, summary: text('summary'), standing: text('standing'), faults: text('faults'), outside: text('outside'), failed: text('failed'), none: text('none'), start: text('start'), stage: doc.querySelector('#stages [aria-current]')?.textContent, copy: text('copy'), voice: text('voice'), make: text('make') && `${text('make')}${(byId('make') as HTMLButtonElement).disabled ? ' -' : ''}`, read: text('read'), approve: `${text('approve')}${(byId('approve') as HTMLButtonElement).disabled ? ' -' : ''}`, warned: [...doc.querySelectorAll('#panel .warned li')].map((each) => each.textContent), fields: [...doc.querySelectorAll<HTMLTextAreaElement>('#panel textarea')].map(({ value }) => value) };
      }
      return { ...now, scene: (byId('scenes') as HTMLSelectElement).selectedIndex, time: text('time'), at: Number((byId('at') as HTMLInputElement).value), play: text('play'), quiz: text('quiz'), choices: byId('choices').children.length, asking: view().hvLesson!.asking() };
    }
    case 'begin': {
      // the dialog of a new lecture on the window's own page: its fields typed in and a button pressed, and what it says a while after
      const part = (selector: string) => document.querySelector<HTMLElement>(`.hv-begin ${selector}`);
      for (const [name, value] of Object.entries(step.type ?? {})) (part(`[name=${name}]`) as HTMLInputElement).value = value;
      if (step.press) part(step.press)!.click();
      await sleep(step.after ?? 300);
      return { shown: !!part('form'), from: part('.from span')?.textContent, copied: part('.copied')?.textContent, error: part('.errtxt')?.textContent };
    }
    case 'class': {
      // a class kept as a lecture: begun by the menu, a button of its panel, an item of the document's menu, or a tool drawn over the page shown in fractions of it; what the panel shows a while after, and what the user was told
      const said: string[] = [];
      window.hvAnswer = (what) => said.push(what) > 0;
      const panel = document.querySelector('.hv-class')!;
      let dialog: string | undefined;
      if (step.press === 'start') {
        await invoke('test_menu_click', { id: 'class' });
        const pick = await until(() => document.querySelector<HTMLDialogElement>('.hv-rec-pick') ?? said.length > 0, 10_000);
        if (pick !== true) {
          dialog = pick.textContent!.replace(/\s+/g, ' ');
          pick.querySelector<HTMLElement>('[value=start]')!.click();
          await until(() => panel.checkVisibility() || said.length > 0, 10_000);
        }
      } else if (step.press === 'close') {
        await invoke('test_menu_click', { id: 'quit' });
      } else if (step.press) {
        panel.querySelector<HTMLElement>(`[value=${step.press}]`)!.click();
        if (step.press === 'end') await until(() => !panel.checkVisibility() && said.length > 1, 15_000);
      }
      const { document: doc, viewerMenu } = view();
      if (step.menu) viewerMenu![step.menu]!();
      if (step.tool) viewerMenu!.tool!(step.tool);
      if (step.stroke) {
        const layer = doc.querySelector('.hv-ink');
        const page = layer ? doc.getElementById('stage')! : doc.querySelectorAll('#pages .page')[view().hvRead!.where().page! - 1];
        const { left, top, width, height } = page.getBoundingClientRect();
        const [from, to, y] = step.stroke;
        await stroke(layer ?? page, left + width * from, left + width * to, top + height * y);
      }
      await sleep(step.after ?? 300);
      return { dialog, said, panel: panel.checkVisibility() ? panel.textContent : null, level: panel.querySelector('u')!.style.width, where: view().hvRead?.where(), tabs: window.hvShell!.tabs().map(({ name }) => name) };
    }
    case 'pen-down': {
      // the pointer down on the document and held, or let go
      const w = view();
      const [x, y] = [w.innerWidth / 2, w.innerHeight / 2];
      const target = w.document.elementFromPoint(x, y)!;
      const event = new w.PointerEvent(step.up ? 'pointerup' : 'pointerdown', { bubbles: true, cancelable: true, pointerId: 9, pointerType: 'mouse', isPrimary: true, button: 0, buttons: step.up ? 0 : 1, clientX: x, clientY: y });
      const capture = w.Element.prototype.setPointerCapture;
      w.Element.prototype.setPointerCapture = () => {};
      target.dispatchEvent(event);
      w.Element.prototype.setPointerCapture = capture;
      await sleep(500);
      const root = w.document.querySelector<HTMLElement>('.hv-bar > .hpv') ?? w.document.body;
      return { target: target.className, busy: root.hasAttribute('data-busy'), low: root.hasAttribute('data-low') };
    }
    case 'drag': {
      // the tool picked drawn along a line of the first page, from a place on it to another across, in fractions of the page
      const [page, x, y] = onPage(...step.from);
      const to = onPage(step.to, 0)[1];
      await stroke(page, x, to, y);
      // the viewer selects text, as the marker does, by the mouse's events
      const w = view();
      for (const [type, at] of [['mousedown', x], ['mousemove', to], ['mouseup', to]] as const) {
        (w.document.elementFromPoint(at, y) ?? page).dispatchEvent(new w.MouseEvent(type, { bubbles: true, cancelable: true, button: 0, buttons: type === 'mouseup' ? 0 : 1, detail: 1, clientX: at, clientY: y }));
        await sleep(200);
      }
      await sleep(1200);
      return { boxes: [...page.querySelectorAll<HTMLElement>('.hit')].map((hit) => `${hit.dataset.kind} ${Math.round(hit.offsetLeft)}-${Math.round(hit.offsetLeft + hit.offsetWidth)}`), lines: page.querySelectorAll('path').length, dirty: !byId('doc-dirty').hidden };
    }
    case 'size':
      await invoke('test_size', { width: step.width, height: step.height });
      await sleep(800);
      return { size: [innerWidth, innerHeight] };
    case 'snap':
      await sleep(300);
      await invoke('test_snap', { path: step.path, size: [innerWidth, innerHeight] });
      return {};
    case 'window':
      // another window of the app: a script run there, and its picture a while after
      await invoke('test_window', { label: step.label, script: step.script ?? '', after: step.after ?? 800, path: step.path });
      return {};
    case 'refused':
      // a command that this window, which shows documents, may not call
      return { said: await invoke(step.command).then(() => 'done', String) };
    case 'on-air': {
      // the toolbar as while it records and broadcasts, told so by their channels; nothing is recorded or sent
      const post = (channel: string, state: object) => new BroadcastChannel(channel).postMessage(state);
      post(RECORD_CHANNEL, { ...window.hvShell!.recordState(), supported: true, phase: step.on ? 'recording' : 'idle', since: Date.now() - 768_000 });
      post(CAST_CHANNEL, { ...window.hvShell!.castState(), stage: step.on ? 'on' : 'off', scope: 'window' });
      await sleep(700);
      return { time: byId('rec-btn').textContent, cast: byId('cast-btn').textContent };
    }
    case 'mcp-bar': {
      // the toolbar's button 「AI와 대화」, not pressed: it would open an AI of this computer
      const button = view().document.getElementById('ai-btn')!;
      const { on } = await invoke<{ on: boolean }>('mcp_state');
      return { title: button.title, on };
    }
    case 'mcp-settings': {
      // 환경 설정's switch of the MCP, which follows the toolbar's
      window.hvShell!.openSettings();
      const frame = document.getElementById('settings-frame') as HTMLIFrameElement;
      const doc = await until(() => frame.contentDocument?.getElementById('sec-window') && frame.contentDocument, 10_000);
      await sleep(800);
      const toggle = doc.querySelector('button[role=switch][aria-label="AI 연결(MCP)"]');
      const seen = { switch: toggle?.getAttribute('aria-checked') ?? null };
      window.hvShell!.closeSettings();
      await sleep(500);
      return seen;
    }
    case 'mcp': {
      // 환경 설정's switch of the MCP: whether it runs, where, and any error (the key stays out of the log)
      const { on, url, error } = await invoke<{ on: boolean; url: string; error: string | null }>('mcp_set', { on: step.on });
      return { on, url, error };
    }
    case 'key': {
      // a key of 단축키 by its place, as the viewer hears it; with `into`, pressed in that field (as when typing)
      const doc = view().document;
      const target = step.into ? byId(step.into) : doc.body;
      if (step.into) {
        byId('find-btn').click();
        target.focus();
      }
      const event = new (view().KeyboardEvent)('keydown', { code: step.code, key: step.code.replace(/^Key/, '').toLowerCase(), bubbles: true, cancelable: true });
      target.dispatchEvent(event);
      await sleep(300);
      const tool = doc.querySelector('#strip [data-tool][aria-pressed=true]') as HTMLElement | null;
      const mode = doc.querySelector('[data-mode][aria-pressed=true]') as HTMLElement | null;
      if (step.into) (doc.activeElement as HTMLElement | null)?.blur();
      return { taken: event.defaultPrevented, tool: tool?.dataset.tool ?? null, mode: mode?.dataset.mode ?? null, focused: doc.activeElement?.id ?? null };
    }
    case 'about':
      return { about: await invoke('test_about') };
    case 'panel': {
      // a right click at fractions (`x`, `y`) of the pages' view
      const r = byId('main').getBoundingClientRect();
      return rightClick(r.left + r.width * step.x, r.top + r.height * step.y);
    }
    case 'panel-press': {
      // a button of the open panel by its label, or the swatch at `color`
      const buttons = [...view().document.querySelectorAll<HTMLButtonElement>('.hv-panel button')];
      const button = step.color !== undefined ? buttons.filter((b) => b.classList.contains('sw'))[step.color] : buttons.find((b) => b.getAttribute('aria-label') === step.label);
      if (!button) throw new Error(`no button ${step.label ?? step.color}`);
      button.click();
      await sleep(500);
      return { ...toolsNow(), open: panelNow().open };
    }
    case 'select-text': {
      // a double click on a word at fractions (`x`, `y`) of the first page, as the viewer's selection hears it
      const w = view();
      const [page, x, y] = onPage(step.x, step.y);
      const target = w.document.elementFromPoint(x, y) ?? page;
      for (const type of ['mousedown', 'mouseup']) target.dispatchEvent(new w.MouseEvent(type, { bubbles: true, cancelable: true, button: 0, detail: 2, clientX: x, clientY: y }));
      await until(() => w.document.querySelector('#pages .layer.sel > *'), 10_000);
      return { marks: w.document.querySelectorAll('#pages .layer.sel > *').length };
    }
    case 'md':
      return mdNow();
    case 'open-md':
      await invoke('test_pick', { path: step.path });
      await sleep(1500);
      return mdNow();
    case 'md-pen':
      return mdPen(step.block);
    case 'md-look': {
      // the look changed as its toolbar does: the lines follow their block
      const doc = view().document;
      if (step.font) doc.getElementById(step.font === 'up' ? 'v-font-up' : 'v-font-down')!.click();
      if (step.theme) doc.querySelector<HTMLElement>(`[data-theme-id="${step.theme}"]`)?.click();
      if (step.style) doc.querySelector<HTMLElement>(`[data-style-id="${step.style}"]`)?.click();
      await sleep(1500);
      return mdNow();
    }
    case 'md-key': {
      const w = view();
      const event = new w.KeyboardEvent('keydown', { code: step.code, key: step.code.replace(/^Key/, '').toLowerCase(), bubbles: true, cancelable: true });
      w.document.body.dispatchEvent(event);
      await sleep(300);
      return { taken: event.defaultPrevented, ...(await mdNow()) };
    }
    case 'md-panel':
    case 'doc-panel': {
      // a right click in the middle of the document: the panel of the tools comes to the pointer
      const doc = view().document;
      const r = (doc.getElementById('v-viewer') ?? doc.getElementById('stage') ?? byId('main')).getBoundingClientRect();
      return rightClick(r.left + r.width * 0.5, r.top + r.height * 0.4);
    }
    case 'md-edit': {
      // the file changed by another program: the viewer draws it again and the lines keep to their blocks
      const before = await mdNow();
      await invoke('write_file', new TextEncoder().encode(step.text), { headers: { path: encodeURIComponent(step.path), was: '' } });
      await sleep(3000);
      return { before, after: await mdNow() };
    }
    case 'md-settings': {
      view().document.getElementById('v-options')!.click();
      const frame = document.getElementById('settings-frame') as HTMLIFrameElement;
      const doc = await until(() => frame.contentDocument?.querySelector('#form section, #form fieldset, #form > *') && frame.contentDocument, 10_000);
      await sleep(500);
      const seen = { page: frame.contentWindow!.location.pathname, nav: [...doc.querySelectorAll('#nav a, #nav button')].map((item) => item.textContent?.trim()) };
      window.hvShell!.closeSettings();
      return seen;
    }
    case 'pdf-ink':
      // the pen lines of the PDF's pages, after a key or an item of the menu
      await sleep(1500);
      return { ink: view().document.querySelectorAll('#pages [data-kind=Ink]').length, toast: toast(), dirty: !byId('doc-dirty').hidden };
    case 'open-html':
      await invoke('test_pick', { path: step.path });
      await sleep(1500);
      return htmlNow();
    case 'html':
      return htmlNow();
    case 'html-probe': {
      // what the test page found it may do (its script posts it to the viewer's page)
      const w = view();
      const probe = await new Promise((resolve, reject) => {
        const heard = (event: MessageEvent) => {
          if (!event.data?.probe) return;
          w.removeEventListener('message', heard);
          resolve(event.data.probe);
        };
        w.addEventListener('message', heard);
        setTimeout(() => reject(new Error('no probe')), 10_000);
      });
      return { probe };
    }
    case 'html-pen': {
      const doc = await until(htmlShown, 30_000);
      doc.querySelector<HTMLElement>('.hv-bar #strip [data-tool=pen]')!.click();
      const r = doc.getElementById('stage')!.getBoundingClientRect();
      await stroke(doc.querySelector('.hv-ink')!, r.left + r.width * 0.2, r.left + r.width * 0.6, r.top + r.height * 0.3);
      return htmlNow();
    }
    case 'html-wheel': {
      // the wheel over the layer while the pen is on scrolls the page, and the line goes with it
      const doc = await until(htmlShown, 30_000);
      const w = view();
      const r = doc.getElementById('stage')!.getBoundingClientRect();
      doc.getElementById('stage')!.dispatchEvent(new w.WheelEvent('wheel', { bubbles: true, cancelable: true, deltaY: step.y, clientX: r.left + 50, clientY: r.top + 50 }));
      return htmlNow();
    }
    case 'html-key': {
      const w = view();
      const event = new w.KeyboardEvent('keydown', { code: step.code, key: step.code.replace(/^Key/, '').toLowerCase(), bubbles: true, cancelable: true });
      w.document.body.dispatchEvent(event);
      await sleep(300);
      return { taken: event.defaultPrevented, ...(await htmlNow()) };
    }
    case 'doc-menu':
      await invoke('test_menu_click', { id: step.id });
      await sleep(1500);
      return docNow();
    case 'alt-key': {
      // Alt(⌥)+숫자 pressed in the viewer shown: the tab of that number
      const w = view();
      const event = new w.KeyboardEvent('keydown', { code: `Digit${step.digit}`, key: String(step.digit), altKey: true, bubbles: true, cancelable: true });
      w.document.body.dispatchEvent(event);
      await sleep(1500);
      return { taken: event.defaultPrevented, tabs: barNow() };
    }
    case 'bar':
      return barShown();
    case 'slidev-switch': {
      // 「Slidev로 보기」 or 「md로 보기」 by the title's button; a deck is shown once it says its slide
      const doc = view().document;
      const button = [...doc.querySelectorAll<HTMLElement>('.hv-bar .btn, .btn')].find((b) => b.textContent?.includes(step.to === 'slidev' ? 'Slidev로 보기' : 'md로 보기'));
      if (!button) throw new Error(`no button to ${step.to}`);
      button.click();
      if (step.to === 'md') return mdNow();
      await until(() => htmlShown() && view().document.body.dataset.slide !== undefined, 240_000);
      return htmlNow();
    }
    case 'slide-go':
      // the panel's 이전·다음 쪽 do what the menu's do
      const called = view().viewerMenu?.[step.next ? 'next' : 'prev']?.();
      await sleep(2000);
      return { called: String(called), ...(await htmlNow()) };
    case 'tab-show':
      window.hvShell!.showTab(tabAt(step.index));
      await sleep(1000);
      return mdShown() ? mdNow() : { tabs: barNow() };
    case 'textbox-panel': {
      // a new text box typed on the first page, and a right click in it; the box left empty goes as 보기 is picked
      const doc = view().document;
      view().viewerMenu?.tool?.('text');
      await sleep(300);
      const [page, x, y] = onPage(0.6, 0.85);
      click(page, x, y);
      const box = await until(() => doc.querySelector<HTMLElement>('.tbox'), 5_000);
      await sleep(300);
      const r = box.getBoundingClientRect();
      const inBox = await rightClick(r.left + 2, r.top + 2, box);
      doc.querySelector<HTMLElement>('#modes [data-mode=view]')!.click();
      await sleep(500);
      return { ...inBox, boxLeft: doc.querySelector('.tbox') !== null, dirty: !byId('doc-dirty').hidden, ...toolsNow() };
    }
  }
}

async function drive(plan: Plan): Promise<void> {
  const log: Entry[] = [];
  logPath = plan.log;
  const write = () => invoke('test_log', { path: plan.log, text: JSON.stringify(log, null, 1) });
  for (const step of plan.steps) {
    const entry: Entry = { ...step, at: Date.now() };
    log.push(entry);
    await write();
    try {
      Object.assign(entry, await run(step), { end: Date.now() });
    } catch (error) {
      Object.assign(entry, { error: String(error), end: Date.now() });
    }
    await write();
  }
  log.push({ do: 'done', at: Date.now() });
  await write();
  await invoke('test_exit');
}

void invoke<string | null>('test_plan').then((plan) => {
  if (plan) void drive(JSON.parse(plan));
});
