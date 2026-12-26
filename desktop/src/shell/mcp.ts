// What the app's MCP server (src-tauri/src/mcp.rs) asks the window's page
// about its tabs, and what it answers: each tab's file, the page it shows,
// its text on screen, selected, or whole, and where its pictures are on
// screen, as its viewer tells (window.hvRead). A Markdown's whole text is its
// file, which the app reads itself. One question turns the page of the tab
// shown, as its menu items do, and others have the AI draw over it
// (src/ink/drawing.ts); nothing here changes a document. Those about a
// lecture file are answered in lesson.ts, and of a draft of one in draft.ts.
import { invoke } from '@tauri-apps/api/core';
import { getCurrentWebviewWindow } from '@tauri-apps/api/webviewWindow';
import type { Script } from '../ink/drawing.ts';
import { plainPath } from '../md/paths.ts';
import type { Draw, Picture, Read } from './api.ts';
import { answerDraft, type DraftAsk } from './draft.ts';
import { answerLesson, type LessonAsk } from './lesson.ts';
import { OPENING, pagesOf, whyNoPages } from './pages.ts';
import { waitWhile } from './wait.ts';

/** A tab as this needs it: its viewer, its frame, and the file it shows, not read yet while `loading`; `asleep` reads one its tab was not shown with yet (main.ts). */
export type McpTab = { view: string; frame: HTMLIFrameElement; name: string | null; path: string | null; loading: boolean; asleep: (() => void) | null };
type Ask = { id: number; ask: 'now' | 'read' | 'selection' | 'tabs' | 'go' | 'draw' | 'erase' | 'stop'; tab?: number | null; pages?: string | null; to?: string | null; page?: number | null; pictures?: boolean; script?: Script; ids?: string[] | null };

/** The pictures read at most, and the smallest that can hold a line of text, in pixels. */
const MOST_PICTURES = 8;
const NARROWEST = 60;
const LOWEST = 20;
/** How long a turned page may take to show, in milliseconds. */
const TURN_WAIT = 2000;
/** How long a document read only now may take, in milliseconds. */
const READ_WAIT = 10_000;

const readOf = (tab: McpTab): Read | undefined => (tab.asleep ? undefined : (tab.frame.contentWindow as Window | null)?.hvRead);
/** Why a document that has pages, or a lecture its scenes, has none to read yet: a PDF's viewer tells its name before they are there, and may ask the user something first. Null where there are. */
const noPages = (tab: McpTab) => (['pdf', 'lesson', 'draft'].includes(tab.view) && readOf(tab)?.where().pages === null ? whyNoPages(tab.frame.contentDocument?.getElementById('doc-sub')?.textContent) : null);
const drawOf = (tab: McpTab): Draw | undefined => (tab.frame.contentWindow as Window | null)?.hvDraw;

/** What a tab's document is, in words. */
function kindOf(tab: McpTab): string {
  const told = readOf(tab)?.where().kind;
  if (told) return told;
  if (tab.view === 'slidev') return 'Slidev 슬라이드 (md)';
  return tab.view === 'pdf' ? 'PDF' : tab.view === 'html' ? 'HTML' : tab.view === 'lesson' ? '강의 파일' : tab.view === 'draft' ? '강의 초안' : /\.ipynb$/i.test(tab.path ?? '') ? 'Jupyter 노트북' : 'Markdown';
}

/** A tab's file, and the page it shows of how many. */
function infoOf(tab: McpTab, index: number, shown: boolean): Record<string, unknown> {
  const { page = null, pages = null, shownPages } = readOf(tab)?.where() ?? {};
  return { tab: index + 1, name: tab.name, path: tab.path && plainPath(tab.path), kind: kindOf(tab), shown, page, pages, ...(shownPages ? { shown_pages: shownPages } : {}) };
}

async function answerTo(ask: Ask | LessonAsk | DraftAsk, tabs: McpTab[], shown: McpTab | null, open: (path: string) => Promise<McpTab>): Promise<unknown> {
  if (ask.ask === 'draft') return answerDraft(ask, async (path) => (await open(path)).frame.contentWindow!, (path) => tabs.find((tab) => tab.path === path)?.frame.contentWindow ?? undefined);
  if (ask.ask === 'lesson') {
    const lessonOf = (tab: McpTab) => (tab.frame.contentWindow as Window | null)?.hvLesson;
    return answerLesson(ask, async (path) => lessonOf(await open(path))!, () => tabs.flatMap((tab) => lessonOf(tab) ?? []));
  }
  if (ask.ask === 'tabs') return { tabs: tabs.map((tab, i) => infoOf(tab, i, tab === shown)) };
  if (ask.ask === 'stop') {
    // in every tab: a script goes on in one the user left
    const stopped = tabs.flatMap((tab) => drawOf(tab)?.stop() ?? []);
    return { drawn: stopped.flatMap(({ drawn }) => drawn), cancelled: stopped.flatMap(({ cancelled }) => cancelled) };
  }
  const tab = ask.tab ? tabs[ask.tab - 1] : shown;
  if (!tab?.path) throw new Error(ask.tab ? `${ask.tab}번 탭이 없습니다` : '보이는 문서가 없습니다');
  if (tab.asleep) {
    tab.asleep();
    await waitWhile(() => tab.loading || noPages(tab) === OPENING, READ_WAIT);
  }
  const read = readOf(tab);
  if (!read) throw new Error(OPENING);
  if (ask.ask === 'draw' || ask.ask === 'erase') {
    const draw = drawOf(tab);
    if (!draw) throw new Error('판서할 화면이 아직 준비되지 않았습니다');
    return ask.ask === 'draw' ? draw.play(ask.script!) : draw.erase(ask.ids ?? undefined);
  }
  if (ask.ask === 'selection') return { selected: await read.selected() };
  const index = tabs.indexOf(tab);
  if (ask.ask === 'go') return turn(tab, read, ask, index);
  const info = infoOf(tab, index, tab === shown);
  const why = noPages(tab);
  if (ask.ask === 'now') {
    if (why === OPENING) throw new Error(why);
    // the pictures only for 지금 화면, which reads their text
    const [text, selected, pictures] = await Promise.all([read.shown(), read.selected(), (ask.pictures && read.pictures?.().catch(() => [])) || []]);
    const box = tab.frame.getBoundingClientRect();
    const now = { ...info, shown_text: text, selected, rect: [box.left, box.top, box.width, box.height] };
    // `view`: the window's page, of which Windows' picture is (src-tauri/src/ocr.rs)
    return ask.pictures ? { ...now, pictures: inWindow(pictures, box), view: [innerWidth, innerHeight] } : now;
  }
  // read: a Markdown from its file (mcp.rs), the others as their viewers tell
  if (!read.all) return { ...info, raw: true };
  if (why) throw new Error(why);
  return { ...info, text: await read.all(...pagesOf(ask.pages, read.where().pages)) };
}

/** The pictures of a tab's frame at `box`, in the window's pixels, cut to the frame, those big enough to hold text. */
function inWindow(pictures: Picture[], box: DOMRect): Picture[] {
  return pictures
    .flatMap(({ rect: [x, y, w, h], page }) => {
      const left = Math.max(box.left, box.left + x);
      const top = Math.max(box.top, box.top + y);
      const width = Math.min(box.right, box.left + x + w) - left;
      const height = Math.min(box.bottom, box.top + y + h) - top;
      return width >= NARROWEST && height >= LOWEST ? [{ rect: [left, top, width, height] as Picture['rect'], page }] : [];
    })
    .slice(0, MOST_PICTURES);
}

/**
 * Turns the page of the tab shown as its menu items do (window.hvMenu): the
 * next or the one before, else page `page`, the first or the last, where its
 * viewer goes to a page (viewerMenu.page); and tells the page it shows then.
 */
async function turn(tab: McpTab, read: Read, ask: Ask, index: number): Promise<unknown> {
  const { page, pages } = read.where();
  if (page === null) throw new Error(`${kindOf(tab)}에는 쪽이 없어 넘기지 않습니다. 글은 viewer_read로 읽으세요`);
  const frame = tab.frame.contentWindow as Window;
  const to = ask.page ?? (ask.to === 'first' ? 1 : ask.to === 'last' ? pages : null);
  if (to !== null) {
    if (!frame.viewerMenu?.page) throw new Error(`이 문서(${kindOf(tab)})는 다음·이전 쪽으로만 넘깁니다`);
    if (pages !== null && (to < 1 || to > pages)) throw new Error(`${to}쪽이 없습니다. 이 문서는 ${pages}쪽까지 있습니다`);
    frame.hvMenu?.(`page:${to}`);
  } else if (ask.to === 'next' || ask.to === 'prev') {
    frame.hvMenu?.(ask.to);
  } else {
    throw new Error(ask.to === 'last' ? '전체 쪽 수를 몰라 끝으로 가지 않습니다' : 'to(next, prev, first, last)나 page를 주세요');
  }
  await waitWhile(() => read.where().page === page, TURN_WAIT);
  const moved = read.where().page !== page;
  const note = `${page}쪽에서 넘어가지 않았습니다. 더 갈 쪽이 없거나, 이미 그 쪽이거나, 지금 화면에서는 쪽을 넘길 수 없습니다`;
  return { ...infoOf(tab, index, true), from: page, moved, ...(moved ? {} : { note }) };
}

/** Answers the app's MCP server about the tabs `tabs()`, of which `shown()` is shown; `open` shows a lecture file or a draft in one, started. */
export function serveMcp(tabs: () => McpTab[], shown: () => McpTab | null, open: (path: string) => Promise<McpTab>): void {
  void getCurrentWebviewWindow().listen<(Ask | LessonAsk | DraftAsk) & { id: number }>('mcp-ask', ({ payload }) => {
    void answerTo(payload, tabs(), shown(), open)
      .catch((error: unknown) => ({ error: error instanceof Error ? error.message : String(error) }))
      .then((answer) => invoke('mcp_answer', { id: payload.id, answer }));
  });
}
