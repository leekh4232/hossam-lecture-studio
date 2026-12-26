// The window's page (DESIGN 「창과 탭」): a tab for each document, each the
// extension's viewer in a frame of its own, so a document keeps its page,
// zoom, pen strokes and undo history while another tab is shown. The tabs show
// in the top row of the viewer shown (platform/look.ts). With tabs off (설정), a document opens in
// place of the one shown, after the viewer asks about changes not saved. The
// page has what is the window's: the documents the app hands it to open, the
// menu bar's items, 환경 설정, full screen, printing on macOS, the question
// before the window closes, and a file dragged over it. The frames reach the app through this page's Tauri
// (scripts/build.mjs) and reach the page as `hvShell` (api.ts).
import { invoke } from '@tauri-apps/api/core';
import { getCurrentWebview } from '@tauri-apps/api/webview';
import { getCurrentWebviewWindow } from '@tauri-apps/api/webviewWindow';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { APP_DEFAULTS, keepApp, readApp, type Look } from '../platform/app-settings.ts';
import { fileUrl } from '../md/paths.ts';
import { handDrop } from '../platform/drop.ts';
import { talkToAi } from './ai.ts';
import { beginLecture } from './begin.ts';
import { closes, type Question } from './closing.ts';
import { classState, endClass, followClass, toggleClass } from './class.ts';
import { cancelsCount, staysHere } from './keys.ts';
import { cancelLesson, makeLesson, makingLesson } from './lesson.ts';
import { serveMcp } from './mcp.ts';
import { castKey, castState, castStop, castToggle, followBroadcast } from './broadcast.ts';
import { askMicrophone, followRecording, readRecordKeys, recordKey, recState, togglePause, toggleRecording } from './record.ts';
import { mac, windowsKey } from '../platform/os.ts';
import { followUpdate } from './update.ts';
import type { Shell, TabKey } from './api.ts';

const APP = 'Hossam Lecture Studio';
const win = getCurrentWebviewWindow();

/**
 * A tab: its frame, the document it shows (its
 * name, none for a tab showing none) and the file of that document when the
 * app knows it. A tab given a document is `loading` until its viewer tells
 * what it shows; `failed` when it could not open it, `dirty` with changes
 * not saved.
 * `ready` once its viewer has started (`started`), `next` while its document
 * closes for another to take its place. `asleep` reads its document, put off
 * until the tab is first shown: of many opened at once only the one shown
 * takes the time and memory of being read.
 */
type Tab = {
  id: number;
  /** What its frame shows: the PDF viewer (also the first screen), the md viewer, an HTML apart or a Slidev deck's slides (src/html/), the player of a lecture file (src/lesson/), or the review of a draft of one (src/draft/). */
  view: View;
  frame: HTMLIFrameElement;
  name: string | null;
  path: string | null;
  loading: boolean;
  failed: boolean;
  dirty: boolean;
  ready: boolean;
  next: boolean;
  asleep: (() => void) | null;
  started: Promise<void>;
  start: () => void;
};
/** A document the app hands over, by its file. */
type Opening = { path: string };
type View = 'pdf' | 'md' | 'html' | 'slidev' | 'lesson' | 'draft';

const frames = document.getElementById('frames')!;
const tabs: Tab[] = [];
let shown: Tab | null = null;
let lastId = 0;

const viewOf = (tab: Tab) => tab.frame.contentWindow as (Window & typeof globalThis) | null;
const tabOf = (frame: Window) => tabs.find((tab) => tab.frame.contentWindow === frame);
const showsNone = (tab: Tab) => !tab.loading && tab.name === null;
const baseName = (path: string) => path.split(/[\\/]/).at(-1) ?? path;
/** The keys go to the document shown. */
const focusShown = () => shown && viewOf(shown)?.focus();

// ---------- 설정 of the window ----------

/** 「화면 모양」 and whether 한 줄 정리's tools are folded, which every viewer shows (platform/look.ts). */
let look: Look = APP_DEFAULTS.look;
let folded = APP_DEFAULTS.toolsFolded;
/** Whether documents open in tabs (설정 「창과 탭」, kept by the app as `app`). */
let tabsOn = APP_DEFAULTS.tabs;
/** The Markdown documents seen as Slidev slides (「Slidev로 보기」), by path. */
let slidevDocs: string[] = [];

async function readSettings(): Promise<void> {
  const app = await readApp();
  ({ look, toolsFolded: folded } = app);
  tabsOn = app.tabs === true;
  slidevDocs = Array.isArray(app.slidevDocs) ? app.slidevDocs.filter((each): each is string => typeof each === 'string') : [];
  await readRecordKeys();
}

/** Keeps in `slidevDocs` whether the Markdown at `path` is seen as slides; the others as they are kept, which may be more than were read at the start. */
async function keepSlidev(path: string, slides: boolean): Promise<void> {
  slidevDocs = [...slidevDocs.filter((each) => each !== path), ...(slides ? [path] : [])];
  const kept = (await readApp()).slidevDocs.filter((each) => each !== path);
  await keepApp('slidevDocs', slides ? [...kept, path] : kept);
}

/** The kinds of document the app opens, by their names (DESIGN 「범위」, docs.rs KINDS). */
const DOCUMENT = /\.(pdf|md|markdown|ipynb|html?|lecture)$|^(lesson|draft)\.json$/i;

/** How the document at `path` is shown, by its kind (DESIGN 「범위」), a Markdown as its slides once the user chose so. */
function viewOfPath(path: string): View {
  if (/\.(md|markdown)$/i.test(path)) return slidevDocs.includes(path) ? 'slidev' : 'md';
  if (/\.(lecture|json)$/i.test(path)) return /^draft\.json$/i.test(baseName(path)) ? 'draft' : 'lesson';
  return /\.ipynb$/i.test(path) ? 'md' : /\.html?$/i.test(path) ? 'html' : 'pdf';
}

/** The page of `view` showing the document at `path`, of entry `recent` in the recent list. */
function pageOf(view: View, path: string, recent: string): string {
  if (view === 'md') return `md/viewer.html?file=${encodeURIComponent(fileUrl(path))}&path=${encodeURIComponent(path)}`;
  if (view === 'html') return `html.html?path=${encodeURIComponent(path)}`;
  if (view === 'lesson' || view === 'draft') return `${view}.html?path=${encodeURIComponent(path)}`;
  if (view === 'slidev') return `html.html?slidev=${encodeURIComponent(path)}`;
  return `viewer.html?recent=${encodeURIComponent(recent)}`;
}

/** Has every viewer show the look, the fold and the tabs as they are now. */
function tellViewers(): void {
  for (const tab of tabs) viewOf(tab)?.hvLook?.();
}

let telling = false;

/** Tells the app the tabs, for the title and 열린 문서, and the viewers, once for all changes of a task. */
function changed(): void {
  if (telling) return;
  telling = true;
  queueMicrotask(() => {
    telling = false;
    tellViewers();
    keepTabs();
    void invoke('tabs_changed', { tabs: tabs.map(({ id, name, view }) => ({ id, name, view })), shown: shown?.id ?? null, dirty: tabs.some((tab) => tab.dirty) });
  });
}

// The page is read anew when its process dies, or the web view is told to
// reload: the documents of its tabs open again then (OPEN_KEY lives as long
// as the window), as the app itself goes on with what they had.
const OPEN_KEY = 'hv-open';
/** A page that dies again this soon after, in milliseconds, dies of one of its documents: they stay closed. */
const AGAIN = 60_000;
/** `at` is when documents were last opened again so, 0 for never. */
type Open = { paths: string[]; shown: string | null; dirty: boolean; at: number };
function keepTabs(): void {
  const paths = tabs.flatMap(({ path }) => path ?? []);
  sessionStorage.setItem(OPEN_KEY, JSON.stringify({ paths, shown: shown?.path ?? null, dirty: tabs.some((tab) => tab.dirty), at: openedAgain } satisfies Open));
}
/** What was open before this page was read anew; none as the window opens. */
const before: Open | null = JSON.parse(sessionStorage.getItem(OPEN_KEY) ?? 'null');
let openedAgain = before?.at ?? 0;
/** Tells that the page was read anew, and gives the documents to open again. */
function openAgain(): Opening[] {
  if (!before?.paths.length) return [];
  const stays = Date.now() - before.at < AGAIN;
  const unsaved = before.dirty ? ' 저장하지 않은 변경이 있던 PDF를 열 때는 임시로 보관된 것이 있으면 되살릴지 묻습니다. 다른 문서는 마지막에 저장한 내용입니다.' : '';
  const names = before.paths.map(baseName).join(', ');
  void message(stays ? `앱 화면이 거듭 멈춰 열려 있던 문서를 다시 열지 않았습니다.${unsaved}\n\n열려 있던 문서: ${names}` : `앱 화면이 멈추거나 새로 읽혀 열려 있던 문서 ${before.paths.length}개를 다시 열었습니다.${unsaved}`, { title: APP, kind: 'warning' });
  if (stays) return [];
  openedAgain = Date.now();
  return before.paths.map((path) => ({ path }));
}

/** What a tab showing no document has. */
const NO_DOC: Pick<Tab, 'name' | 'path' | 'loading' | 'failed' | 'dirty'> = { name: null, path: null, loading: false, failed: false, dirty: false };

/** The tab is to show the document `name`, of the file at `path` when the app knows it, by name until its viewer shows it. */
function given(tab: Tab, name: string, path: string | null): void {
  Object.assign(tab, NO_DOC, { name, path, loading: true });
}

/**
 * Loads a new viewer in the tab, with the document `opening` or none; it takes
 * 설정 anew. Only now does the document go in the recent list, so one not
 * opened stays out of it; the viewer opens it by the id of its entry.
 */
function load(tab: Tab, opening?: Opening): void {
  tab.ready = false;
  tab.asleep = null;
  const started = (tab.started = new Promise<void>((resolve) => (tab.start = resolve)));
  tab.view = opening ? viewOfPath(opening.path) : 'pdf';
  if (!opening) {
    tab.frame.src = 'viewer.html';
    return;
  }
  given(tab, baseName(opening.path), opening.path);
  // a later load of the tab takes its place
  const go = (src: string) => {
    if (tab.started === started) tab.frame.src = src;
  };
  void invoke<string>('remember_opening', { path: opening.path }).then(
    (recent) => go(pageOf(tab.view, opening.path, recent)),
    (error) => {
      console.error('cannot open', error);
      tab.view = 'pdf';
      go('viewer.html');
      void message(`문서를 열지 못했습니다.\n\n${error}`, { title: baseName(opening.path), kind: 'error' });
    },
  );
}

/**
 * Alt+1~9 (⌥ on macOS, the key in the same place): the tab of that number
 * from the left, while tabs are on (DESIGN 「창과 탭」). Fixed, not one of
 * 「단축키」; true when it is the key, so the document does nothing with it.
 */
function tabKey(event: TabKey): boolean {
  const n = /^Digit([1-9])$/.exec(event.code)?.[1];
  if (!n || !tabsOn || !event.altKey || event.ctrlKey || event.metaKey || event.shiftKey || !settingsPanel.hidden) return false;
  const tab = tabs[Number(n) - 1];
  if (tab) show(tab);
  return true;
}

/** Whether `target` takes typing, where a letter is a letter and not a key of 「단축키」. */
const typing = (target: EventTarget | null) => !!(target as Element | null)?.closest?.('input, textarea, select, [contenteditable]:not([contenteditable=false])');

/** tabKey and the recording's keys for a key pressed in this page or in a tab's viewer, ahead of their own keys but those of `hvTakes`, which Esc in the count still goes before. */
function onTabKey(event: KeyboardEvent): void {
  const taken = !settingsPanel.hidden || event.defaultPrevented || typing(event.target) || (!cancelsCount(event.key, recState().phase) && (event.view as Window | null)?.hvTakes?.(event));
  const recording = !taken && recordKey(event);
  if (!recording && !tabKey(event)) return;
  event.preventDefault();
  event.stopImmediatePropagation();
}

/** Gives the tab the document `name` as `given` does, which `read` reads once the tab is shown. */
function sleep(tab: Tab, name: string, path: string | null, read: () => void): void {
  given(tab, name, path);
  tab.view = path ? viewOfPath(path) : 'pdf';
  tab.asleep = read;
}

/** A new tab, its frame empty until it loads a viewer. */
function add(): Tab {
  const frame = document.createElement('iframe');
  // load() gives it its own `started`
  const tab: Tab = { id: ++lastId, view: 'pdf', frame, ...NO_DOC, ready: false, next: false, asleep: null, started: Promise.resolve(), start: () => {} };
  frame.addEventListener('load', () => frame.contentWindow?.addEventListener('keydown', onTabKey, true));
  frames.append(frame);
  tabs.push(tab);
  return tab;
}

function show(tab: Tab): void {
  shell.closeSettings(); // it lies over the tabs
  // a lecture is not heard from a tab out of sight
  if (shown && shown !== tab) viewOf(shown)?.hvLesson?.pause();
  shown = tab;
  tab.asleep?.();
  for (const each of tabs) each.frame.classList.toggle('shown', each === tab);
  focusShown();
  changed();
}

/**
 * Takes the tab away: its viewer, worker and memory go with its frame. The
 * last tab stays, as the first screen.
 */
function remove(tab: Tab): void {
  const at = tabs.indexOf(tab);
  if (at < 0) return;
  if (tabs.length === 1) {
    Object.assign(tab, NO_DOC);
    // the first screen is the PDF viewer's
    if (tab.view !== 'pdf') load(tab);
    return changed();
  }
  tabs.splice(at, 1);
  tab.frame.src = 'about:blank'; // the engine lets go of the document sooner
  tab.frame.remove();
  tab.start(); // a viewer that never started lets go of what waits for it
  if (shown === tab) show(tabs[Math.min(at, tabs.length - 1)]);
  else {
    changed();
    focusShown();
  }
}

/**
 * The tab's 닫기 button: as 문서 닫기, shown first, as the viewer asks there
 * about changes not saved; the tab goes once its document closed. One whose
 * viewer has not started goes at once, and one asleep without being shown.
 */
async function close(tab: Tab): Promise<void> {
  if (tab.asleep || (await closeShown(tab))) remove(tab);
}

/** Shows the tab and closes its document there; true when it closed, or its viewer has not started. */
async function closeShown(tab: Tab): Promise<boolean> {
  show(tab);
  const closeDoc = viewOf(tab)?.viewerClose;
  return !closeDoc || closeDoc(tab.next);
}

/**
 * With tabs off: the document shown closes, its viewer asking about changes
 * not saved, and `then` opens another in its tab. False when the user kept it.
 */
async function replace(tab: Tab, then: () => void): Promise<boolean> {
  tab.next = true;
  try {
    if (!(await closeShown(tab))) return false;
  } finally {
    tab.next = false;
  }
  then();
  show(tab);
  return true;
}

/** Opens a file the app knows no path of, as a dropped one on Windows: the tab showing it already, or one of its own (place). */
async function openIn(handle: FileSystemFileHandle, batch: Batch): Promise<void> {
  const same = await tabWith(handle);
  if (same) return bring(same, batch);
  const read = (tab: Tab) => {
    tab.asleep = null;
    // also in place of an md or HTML, whose viewer opens no handle
    if (!tab.ready || !viewOf(tab)?.viewerOpen) load(tab);
    void tab.started.then(() => viewOf(tab)?.viewerOpen?.(handle));
  };
  await place((tab) => sleep(tab, handle.name, null, () => read(tab)), batch);
}

/** Tells of the files dropped that the app does not open. */
async function tellUnopened(names: string[]): Promise<void> {
  await message(`열 수 없는 파일입니다. PDF · md · ipynb · html · 강의 파일(.lecture, lesson.json)과 초안(draft.json)을 엽니다.\n\n열지 않은 파일: ${names.join(', ')}`, { title: APP, kind: 'info' });
}

/**
 * Documents opened together: the tab to show once all have theirs, and
 * whether the user kept the document shown (취소), after which the rest of
 * them does not open. `inTabs`: each in a tab of its own.
 */
type Batch = { shows: Tab | null; kept: boolean; inTabs: boolean };

/** Shows the tab once the batch is through; at once with tabs off, where the next document takes its place. */
function bring(tab: Tab, batch: Batch): void {
  if (batch.inTabs) batch.shows = tab;
  else show(tab);
}

/**
 * Where a document opens (DESIGN 「창과 탭」): the tab shown if it shows
 * none, else with tabs on a new tab, with tabs off the tab shown in place of
 * its document. `put` gives the tab its document.
 */
async function place(put: (tab: Tab) => void, batch: Batch): Promise<void> {
  if (batch.kept) return;
  if (shown && !showsNone(shown) && !batch.inTabs) {
    const tab = shown;
    batch.kept = !(await replace(tab, () => put(tab)));
    return;
  }
  const tab = shown && showsNone(shown) ? shown : add();
  put(tab);
  bring(tab, batch);
}

/** One opening after another, so a question about one is answered before the next. */
let taking = Promise.resolve();
const queued = (task: () => Promise<void>) => (taking = taking.then(task).catch((error) => console.error('cannot open', error)));

/** Opens documents one batch after another; `again` those that were open together, in tabs also with tabs off. */
const inBatch = (open: (batch: Batch) => Promise<void>, again = false) =>
  queued(async () => {
    const batch: Batch = { shows: null, kept: false, inTabs: again || tabsOn };
    try {
      await open(batch);
    } finally {
      // the user may have closed it meanwhile
      if (batch.shows && tabs.includes(batch.shows)) show(batch.shows);
    }
  });

/** Opens the documents the app handed over, and shows the last of them, or the one at `path`. */
const takeAll = (openings: Opening[], path?: string | null, again = false) =>
  inBatch(async (batch) => {
    for (const opening of openings) {
      const showing = tabs.find((tab) => tab.path === opening.path);
      // one that failed to open is read again; one being read or asking (a password) is only shown
      if (showing?.failed) load(showing, opening);
      if (showing) bring(showing, batch);
      else await place((tab) => sleep(tab, baseName(opening.path), opening.path, () => load(tab, opening)), batch);
    }
    const last = path && tabs.find((tab) => tab.path === path);
    if (last) bring(last, batch);
  }, again);
/** Opens the lecture or the draft at `path`, which the app made. */
const openPicked = (path: string) => void takeAll([{ path }]);
/** The page of the lecture or the draft at `path`, shown in its tab; none where it could not be opened. */
async function shownPage(path: string): Promise<Window | null> {
  await takeAll([{ path }]);
  const tab = tabs.find((each) => each.path === path);
  await tab?.started;
  return (tab && viewOf(tab)) ?? null;
}
/** Shows the lecture file or the draft at `path` for the app's MCP, read anew when a tab has it already; its tab, once its player started. */
async function openLesson(path: string): Promise<Tab> {
  const showing = tabs.find((tab) => tab.path === path);
  if (showing?.dirty) throw new Error('사용자가 이 파일을 앱에서 편집하고 아직 저장하지 않아 다시 열지 않습니다. 저장하거나 되돌려 달라고 한 뒤 다시 하세요');
  if (showing) {
    load(showing, { path });
    show(showing);
  } else await takeAll([{ path }]);
  const tab = tabs.find((each) => each.path === path);
  if (!tab) throw new Error('강의 파일을 열지 않았습니다. 사용자가 열린 문서를 닫지 않았을 수 있습니다');
  await tab.started;
  return tab;
}
const takeHanded = async () => takeAll(await invoke<Opening[]>('take_openings'));

/** The SHA-256 of `data` in hex, as the app's hash_file gives it. */
async function sha256(data: ArrayBuffer): Promise<string> {
  return [...new Uint8Array(await crypto.subtle.digest('SHA-256', data))].map((byte) => byte.toString(16).padStart(2, '0')).join('');
}

/** The tab showing the file of `handle`, one the app knows no path of: the same name, size and content (DESIGN 「창과 탭」). */
async function tabWith(handle: FileSystemFileHandle): Promise<Tab | undefined> {
  const named = tabs.filter((tab) => tab.path && baseName(tab.path) === handle.name);
  if (!named.length) return;
  const file = await handle.getFile();
  const id = await sha256(await file.arrayBuffer());
  for (const tab of named) {
    if (tab.path && (await invoke<string>('hash_file', { path: tab.path }).catch(() => null)) === id) return tab;
  }
}

// ---------- full screen ----------

// The window's full screen is the viewers' (platform/window.ts). They hear of
// it as of the browser's, also when the system's button ends it.
let full = false;

async function fullChanged(): Promise<void> {
  const now = await win.isFullscreen();
  if (now === full) return;
  full = now;
  window.scrollTo(0, 0); // the page never scrolls; the tab shown takes all of it
  for (const tab of tabs) {
    const view = viewOf(tab);
    view?.document.dispatchEvent(new view.Event('fullscreenchange'));
  }
}
// macOS goes to full screen with an animation, after which the size changes
void win.onResized(() => void fullChanged());

// ---------- printing (macOS) ----------

// WKWebView does nothing for window.print(), so the app opens the system's
// print sheet for the window, which prints this page: the pages the viewer
// drew for printing come here for it. It tells nothing when the sheet closes;
// the window losing focus to the sheet and getting it back, in the viewer or
// in this page, is taken for that, or the sheet's not taking it within
// PRINT_WAIT (unconfirmed, ARCHITECTURE 「확인하지 못한 것」).
const PRINT_WAIT = 3000;
const printOut = document.getElementById('print-out')!;

async function print(frame: Window): Promise<void> {
  // moved, not copied: the viewer empties its own once printing is over
  printOut.replaceChildren(...(frame.document.getElementById('print-out')?.children ?? []));
  // waits for the pages still loading only: decoding them all ahead takes the memory the viewer saves by drawing one at a time
  const loading = [...printOut.querySelectorAll('img')].filter((img) => !img.complete);
  await Promise.all(loading.map((img) => new Promise((resolve) => ['load', 'error'].forEach((type) => img.addEventListener(type, resolve, { once: true })))));
  document.body.classList.add('printing');
  /** The first `type` event in the viewer or this page. */
  const either = (type: 'blur' | 'focus') => new Promise((resolve) => [window, frame].forEach((each) => each.addEventListener(type, resolve, { once: true })));
  try {
    const blurred = Promise.race([either('blur').then(() => true), new Promise<boolean>((resolve) => setTimeout(() => resolve(false), PRINT_WAIT))]);
    await invoke('print_window');
    if (await blurred) await either('focus');
  } finally {
    document.body.classList.remove('printing');
    printOut.replaceChildren();
  }
}

// ---------- what the viewers ask of the window ----------

const shell: Shell = {
  get look() {
    return look;
  },
  setLook(next) {
    look = next;
    void keepApp('look', look);
    tellViewers();
  },
  get folded() {
    return folded;
  },
  setFolded(on) {
    folded = on;
    void keepApp('toolsFolded', folded);
    tellViewers();
  },
  tabs: () => tabs.map((tab) => ({ id: tab.id, name: tab.name, path: tab.path, dirty: tab.dirty, shown: tab === shown })),
  showTab(id) {
    const tab = tabs.find((each) => each.id === id);
    if (tab) show(tab);
  },
  closeTab(id) {
    const tab = tabs.find((each) => each.id === id);
    if (tab) void close(tab);
  },
  get full() {
    return full;
  },
  setFull: async (on) => {
    await win.setFullscreen(on);
    await fullChanged();
  },
  print,
  report(frame, { name, failed, dirty }) {
    const tab = tabOf(frame);
    // the first screen still in the frame of a tab asleep
    if (!tab || tab.asleep) return;
    tab.dirty = dirty;
    // the empty screen a viewer starts with, before it reads the document it was given
    if (tab.loading && name === null && !tab.ready) return changed();
    // also an md or HTML that did not open, now closed: the PDF viewer's failed screen is its first screen
    const had = !tab.loading && (tab.name !== null || (tab.failed && !failed && tab.view !== 'pdf'));
    Object.assign(tab, { loading: false, failed });
    if (name !== null) tab.name = name;
    else {
      // also a document that did not open: the tab no longer holds its file
      Object.assign(tab, { name: null, path: null });
      // 문서 닫기 takes its tab away while others are open, but not one closing for another
      if (had && tabs.length > 1 && !tab.next) return remove(tab);
      // an md or HTML closed in the last tab leaves the first screen, which is the PDF viewer's
      if (had && tab.view !== 'pdf' && !tab.next) load(tab);
    }
    changed();
  },
  moved(frame, path) {
    const tab = tabOf(frame);
    if (tab && tab.name !== null && tab.path !== path) {
      tab.path = path;
      changed();
    }
  },
  openHandle(handle) {
    void inBatch((batch) => openIn(handle, batch));
  },
  async openDropped(files, handles) {
    // WebView2 gives the files' paths to the app, which opens them as on macOS (drop_win.rs)
    const webview = (window as { chrome?: { webview?: { postMessageWithAdditionalObjects?(message: string, objects: File[]): void } } }).chrome?.webview;
    if (webview?.postMessageWithAdditionalObjects && files.length) {
      try {
        webview.postMessageWithAdditionalObjects('hv-drop', files);
        return;
      } catch {} // it failed: as below
    }
    // a file handle has no path: only a PDF opens without one; the others are
    // read by their path and folder (DESIGN 「끌어 놓기」)
    const all = await handles;
    const names = (keep: (name: string) => boolean) => all.map(({ name }) => name).filter(keep);
    const pdf = (name: string) => /\.pdf$/i.test(name);
    const others = names((name) => !DOCUMENT.test(name));
    const pathless = names((name) => DOCUMENT.test(name) && !pdf(name));
    if (others.length) void tellUnopened(others);
    if (pathless.length) void message(`Windows에서는 PDF만 끌어 놓아 엽니다. 다른 형식은 「열기」(Ctrl+O)로 여세요.\n\n열지 않은 파일: ${pathless.join(', ')}`, { title: APP, kind: 'info' });
    const pdfs = all.filter(({ name }) => pdf(name));
    // with tabs off a document takes the place of the one shown: the first of them only
    void inBatch(async (batch) => {
      for (const handle of tabsOn ? pdfs : pdfs.slice(0, 1)) await openIn(handle, batch);
    });
  },
  switchView(frame, view) {
    const tab = tabOf(frame);
    if (!tab?.path) return;
    const path = tab.path;
    void keepSlidev(path, view === 'slidev').catch(() => {});
    load(tab, { path });
  },
  recordKey: (event) => settingsPanel.hidden && recordKey(event),
  recordToggle: () => void toggleRecording(),
  recordPause: () => void togglePause(),
  recordState: recState,
  castToggle: () => void castToggle(),
  castState,
  castKey,
  makeLesson: (path) => void makeLesson(path),
  async finishLesson(path) {
    const lesson = (await shownPage(path))?.hvLesson;
    const stamp = await invoke<string>('lesson_stamp', { path }).catch(() => null);
    // one changed since it was opened is not what the video shows
    const old = lesson && !lesson.unsaved() && (await lesson.opened).stamp !== stamp;
    if (old) shell.reopen(path);
    void (old ? (await shownPage(path))?.hvLesson : lesson)?.finish();
  },
  voiceAgain: async (path, id) => void (await shownPage(path))?.hvVoiceAgain?.(id),
  askMicrophone,
  closeMicrophone: (path) => void invoke('voice_close', { path }),
  stopSpeaking: () => void invoke('voice_say_stop'),
  openFile: openPicked,
  reopen(path) {
    const tab = tabs.find((each) => each.path === path);
    if (tab?.dirty) return false;
    if (tab) load(tab, { path });
    return true;
  },
  talkToAi: () => void talkToAi(shown?.path ?? null, () => shell.openSettings()),
  async inOtherTab(frame, path) {
    const other = tabs.find((tab) => tab.path === path && viewOf(tab) !== frame);
    if (other) await message('다른 탭에 열려 있는 파일입니다. 다른 이름을 고르거나 그 탭을 닫은 뒤 다시 저장해 주세요.', { title: baseName(path), kind: 'warning' });
    return !!other;
  },
  tabKey,
  ready(frame) {
    const tab = tabOf(frame);
    if (!tab) return;
    tab.ready = true;
    tab.start();
  },
  openSettings(page = 'options.html') {
    if (!settingsPanel.hidden) return;
    // anew each time, with the settings as they are now
    settingsFrame.src = page;
    settingsPanel.hidden = false;
    // Tab and a screen reader stay out of the document behind
    frames.inert = true;
    settingsFrame.focus();
  },
  closeSettings() {
    if (settingsPanel.hidden) return;
    settingsPanel.hidden = true;
    frames.inert = false;
    settingsFrame.src = 'about:blank';
    // each viewer takes 환경 설정 again as it shows again (upstream main.ts)
    for (const tab of tabs) {
      const view = viewOf(tab);
      view?.document.dispatchEvent(new view.Event('visibilitychange'));
    }
    void readSettings().catch(() => {});
    focusShown();
  },
};
window.hvShell = shell;

// ---------- 환경 설정 ----------

// The extension's options page with the app's own (src/pdf/options-entry.ts), over the tabs.
const settingsPanel = document.getElementById('settings')!;
const settingsFrame = document.getElementById('settings-frame') as HTMLIFrameElement;
document.getElementById('settings-close')!.addEventListener('click', () => shell.closeSettings());

/** The tab whose question about changes not saved the closing window waits for. */
let asking: Tab | null = null;

/** What the closing window asks of a class, by what the app is doing with it. */
const CLASS_CLOSES = {
  preparing: { said: '수업 저장을 준비하고 있습니다. 아직 녹음한 것은 없습니다. 그만두고 닫을까요?', close: '그만두고 닫기', stay: '계속 준비' },
  keeping: { said: '수업을 저장하고 있습니다. 수업 저장을 끝내고 닫을까요?', close: '끝내고 닫기', stay: '계속 수업' },
  making: { said: '수업을 강의로 만들고 있습니다. 지금 닫으면 다음에 앱을 켤 때 마무리합니다. 닫을까요?', close: '닫기', stay: '계속 만들기' },
};

/** Asks in each tab about its document with changes not saved, showing it, with the viewer's own question as 문서 닫기 has. */
const leaveTabs: Question = async () => {
  const letGo: (() => Promise<void>)[] = [];
  for (const tab of [...tabs]) {
    const leave = viewOf(tab)?.viewerLeave;
    if (!leave) continue;
    const left = await leave(() => {
      asking = tab;
      show(tab);
    });
    asking = null;
    if (!left) return false;
    letGo.push(left);
  }
  return () => Promise.all(letGo.map((each) => each()));
};

/** What the app does that closing cuts off, as closing_work (lib.rs) tells of what this page does not know. */
type Work = { uploading: boolean; exporting: boolean };
/** What the closing window asks about each thing going on, and what ends it; none when it is not. */
const ENDS: ((work: Work) => { said: string; close: string; stay: string; end: () => unknown } | null)[] = [
  // a broadcast going on ends only once asked (docs/broadcast/ARCHITECTURE.md 「스스로 바뀌는 경우」)
  () => (castState().stage === 'off' ? null : { said: '방송 중입니다. 방송을 끄고 닫을까요?', close: '방송 끄고 닫기', stay: '취소', end: castStop }),
  () => {
    const klass = classState();
    return klass && { ...CLASS_CLOSES[klass], end: () => endClass('', true) };
  },
  () => (makingLesson() ? { said: '강의 영상을 만들고 있습니다. 취소하고 닫을까요?', close: '취소하고 닫기', stay: '계속 만들기', end: cancelLesson } : null),
  // these two end with the window (lib.rs)
  ({ uploading }) => (uploading ? { said: '유튜브에 올리고 있습니다. 올리기를 그만두고 닫을까요?', close: '그만두고 닫기', stay: '계속 올리기', end: () => {} } : null),
  ({ exporting }) => (exporting ? { said: 'PDF를 내보내고 있습니다. 그만두고 닫을까요?', close: '그만두고 닫기', stay: '계속 내보내기', end: () => {} } : null),
];
const endsOf =
  (work: Work) =>
  (what: (typeof ENDS)[number]): Question =>
  async () => {
    const going = what(work);
    if (!going) return null;
    const { said, close: okLabel, stay: cancelLabel, end } = going;
    return (await ask(said, { title: APP, kind: 'warning', okLabel, cancelLabel })) && end;
  };

// The window asks before it closes about each document with changes not
// saved and what goes on in the app.
void win.onCloseRequested(async (event) => {
  // closed again while a question is there: it stays to be answered
  if (asking && tabs.includes(asking) && viewOf(asking)?.document.querySelector('.sheet[open]')) {
    show(asking);
    return event.preventDefault();
  }
  const work = await invoke<Work>('closing_work');
  if (!(await closes([leaveTabs, ...ENDS.map(endsOf(work))]))) event.preventDefault();
});

// The app opens a file dropped on the window itself (macOS), so the viewer
// shown only shows that one is over it, as its own drop handling would.
void getCurrentWebview().onDragDropEvent(({ payload }) => {
  const zone = shown && viewOf(shown)?.document.getElementById('dropzone');
  zone?.classList.toggle('over', payload.type === 'enter' || payload.type === 'over');
});

window.addEventListener('keydown', onTabKey, true);

// A key pressed while this page has the focus (the settings panel's head, a panel's button) does what it does in a viewer, and the keys go back to it.
document.addEventListener('keydown', (event) => {
  if (!settingsPanel.hidden) {
    if (event.key === 'Escape') shell.closeSettings();
    return;
  }
  if (staysHere(event.key, event.target as Element, !!document.querySelector('dialog[open]'))) return;
  const id = windowsKey(event);
  if (id) event.preventDefault();
  // 설정 keeps the keys
  if (id === 'settings') return shell.openSettings();
  if (id && !castKey(id) && shown) viewOf(shown)?.hvMenu?.(id);
  focusShown();
});

// A file dropped on this page and not on a viewer (the settings panel's head): the web
// view would go to the file in place of the page, losing every tab. On macOS
// the app takes drops itself; on Windows the page opens the file.
document.addEventListener('dragover', (event) => event.preventDefault());
document.addEventListener('drop', (event) => {
  event.preventDefault();
  if (mac) return;
  handDrop(event, (files, handles) => shell.openDropped(files, handles));
});

// ---------- start ----------

// the documents the app was given to start with, as any opened after (DESIGN 「창과 탭」)
const [, handed] = await Promise.all([
  // one that cannot be read, as while another program holds it, is not to keep the documents from opening
  readSettings().catch((error) => {
    console.error('cannot read the settings', error);
    void message('설정을 읽지 못해 기본값으로 열었습니다. 저장된 설정은 그대로 있습니다. 앱을 다시 켜면 다시 읽습니다.', { title: APP, kind: 'warning' });
  }),
  invoke<Opening[]>('take_openings'),
]);
const again = openAgain();
const first = [...again, ...handed];
if (first.length) void takeAll(first, handed.length ? null : before?.shown, again.length > 0);
else {
  const tab = add();
  load(tab);
  show(tab);
}
// the items of the menu bar for the document go to the tab shown (platform/menu.ts), 설정 to this page
await Promise.all([
  // while 설정 shows, an item for the document closes it first, rather than acting on a document out of sight
  win.listen<string>('menu', ({ payload }) => {
    if (payload === 'settings') shell.openSettings();
    else if (payload === 'record') void toggleRecording();
    else if (payload === 'pause') void togglePause();
    else if (payload === 'class') void toggleClass();
    else if (payload === 'begin') beginLecture(openPicked);
    else if (!settingsPanel.hidden) shell.closeSettings();
    else if (shown) viewOf(shown)?.hvMenu?.(payload);
  }),
  win.listen<number>('show-tab', ({ payload }) => shell.showTab(payload)),
  win.listen('opening', () => void takeHanded()),
  // files dropped on the window (macOS) that the app does not open (docs.rs open_dropped)
  win.listen<string[]>('unopened', ({ payload }) => void tellUnopened(payload)),
]);
// any handed over before this page heard of them
await takeHanded();
serveMcp(() => tabs, () => shown, openLesson);
const classShown = () => {
  const frame = shown && viewOf(shown);
  return frame && shown?.name && !shown.loading ? { frame, name: shown.name, path: shown.path } : null;
};
await Promise.all([followClass(classShown, openPicked), followRecording(() => shown?.name?.replace(DOCUMENT, '') ?? null), followBroadcast(), followUpdate(win, recState)]);

