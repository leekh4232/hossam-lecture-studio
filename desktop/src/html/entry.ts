// The HTML viewer of a tab (DESIGN 「html」, 「Slidev」): the page the user
// picked, given as ?path=, in a frame of an origin of its own
// (src-tauri/src/html.rs), or the slides of a Slidev deck's Markdown, given
// as ?slidev=, from a Slidev server the app starts for it (slidev.rs). Over
// it, pen markup that is not saved, 확대·축소 of the page alone and the PDF
// viewer's toolbar (ink/toolbar.ts). The page tells this one where it
// scrolled, the slide it shows, a right click and a file dragged over it, and
// passes on the app's keys (html-bridge.js); this one only ever posts it the
// wheel while the pen is on, 이전 쪽 / 다음 쪽 for a deck, and for the app's MCP
// (src/shell/mcp.ts) a slide to go to and what the AI draws on. A deck's lines
// go as its slide changes, either way (DESIGN 「Slidev 쪽 넘김」).
import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';
import { ask, message } from '@tauri-apps/plugin-dialog';
import { SlideLines, svgOf, type Line, type SlideBox } from '../export/layout.ts';
import { Drawing, type Held, type Place } from '../ink/drawing.ts';
import { Ink, type Space, type Stroke } from '../ink/ink.ts';
import { menuKey, serveMenu } from '../ink/page.ts';
import { Bar } from '../ink/toolbar.ts';
import { Zoom } from '../ink/zoom.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { takeDrops } from '../platform/drop.ts';
import { exportButton, exportPdf } from '../platform/export.ts';
import { windowsKey } from '../platform/os.ts';
import { shell } from '../platform/shell.ts';
import { toast } from '../platform/toast.ts';
import { DeckClass, type SlidePlace } from './class.ts';
import { plainPath } from '../md/paths.ts';
import { OPENING } from '../shell/pages.ts';
import { runsWith } from '../slidev/leave.ts';
import { slideUrl } from '../slidev/url.ts';

const $ = (id: string) => document.getElementById(id)!;
const stage = $('stage');
const frame = $('doc') as HTMLIFrameElement;
const params = new URLSearchParams(location.search);
const deck = params.get('slidev');
const path = deck ?? params.get('path');
const name = path?.split(/[\\/]/).at(-1) ?? null;

// ---------- where a line is: the page, scrolled ----------

/** Where the page has scrolled, in its own pixels, as it last said. */
let scroll = { x: 0, y: 0 };

// A line is kept in the page's own pixels, unzoomed, so it stays on what it
// was drawn over as the page scrolls and zooms.
const space: Space = {
  anchor: () => ({}),
  place: () => ({ x: -scroll.x * zoom.level, y: -scroll.y * zoom.level, sx: zoom.level, sy: zoom.level, w: zoom.level }),
};

// The page is laid out in a frame 1/zoom of the stage and scaled up, as the
// browser zooms a page: its text flows again to the narrower width.
const zoom = new Zoom(fit, stage);
function fit(): void {
  const { clientWidth: w, clientHeight: h } = stage;
  frame.style.width = `${w / zoom.level}px`;
  frame.style.height = `${h / zoom.level}px`;
  frame.style.transform = `scale(${zoom.level})`;
  ink.draw();
}

const ink = new Ink(stage, space);
new ResizeObserver(fit).observe(stage);

// ---------- the toolbar ----------

/** The slide a deck shows, once it said; a page that never says is not a deck. */
let slide: number | null | undefined;

const bar = new Bar(ink, zoom, { frame: true });
const kind = () => (deck ? 'Slidev 슬라이드 (md)' : slide !== undefined ? 'Slidev 슬라이드 (빌드한 HTML)' : 'HTML');
const sub = () => bar.title(name ?? 'Hossam Lecture Studio', path ? `${kind()} · 판서는 저장되지 않음` : '열린 문서 없음');
if (deck) {
  const button = Object.assign(document.createElement('button'), { type: 'button', className: 'btn', textContent: 'md로 보기', title: '이 문서를 md로 봅니다' });
  button.addEventListener('click', () => shell.switchView(window, 'md'));
  bar.root.querySelector('#tools')!.prepend(button);
}

// ---------- a deck's slides ----------

// posted from a task of this page: a call from the window's page (the menu bar)
// would post as that page, which the deck's bridge does not take
const post = (message: { hv: string; [key: string]: unknown }) => setTimeout(() => frame.contentWindow?.postMessage(message, '*'));
const go = (next: boolean) => post({ hv: 'go', next });
/** Slide `to` of a deck's Markdown, which Slidev's dev server goes to (the app's MCP, src/shell/mcp.ts). */
const goTo = (to: number) => post({ hv: 'go', to });
const TURN_KEYS: Record<string, boolean> = { ArrowRight: true, ArrowDown: true, PageDown: true, ArrowLeft: false, ArrowUp: false, PageUp: false };

/** Keeps a class of the deck as a lecture (src/shell/class.ts), once it is known to be one. */
const deckClass = new DeckClass(ink, (on) => post({ hv: 'watch', on }));

/** Where the deck shows its slide, as it last said. */
let slideAt: SlideBox | null = null;
/** The lines of the slides left, which 「PDF로 내보내기」 puts on their pages (DESIGN 「Slidev 판서 모으기」). */
const slideLines = new SlideLines();
/** A line of the page's own pixels (the space above). */
const lineOf = ({ at: _, ...line }: Stroke): Line => line;

function slideShown(n: number | null, box: SlideBox | null): void {
  const first = slide === undefined;
  // a line drawn on one slide is for no other, not even when it is gone back to (owner 2026-12-20);
  // 「PDF로 내보내기」 still has it on that slide's page
  if (!first && n !== slide) {
    deckClass.leave(n);
    slideLines.keep(slide, ink.strokes.map(lineOf), slideAt ?? box);
    ink.reset();
  }
  slideAt = box ?? slideAt;
  slide = n;
  document.body.dataset.slide = String(n);
  if (first) {
    window.hvClass = deckClass;
    bar.turning();
    sub();
  }
}

// A deck's arrow keys turn its slides while this page has the keys, as after drawing.
document.addEventListener('keydown', (event) => {
  const next = TURN_KEYS[event.key];
  // a field of the toolbar (굵기, 투명도) has its own use of them
  if ((event.target as Element).closest?.('input, textarea, select, [contenteditable]')) return;
  if (slide === undefined || next === undefined || event.altKey || event.ctrlKey || event.metaKey || event.defaultPrevented) return;
  event.preventDefault();
  go(next);
});

// ---------- the pointer ----------

// while the pen is on, the layer over the page takes the wheel: the page scrolls by it
stage.addEventListener('wheel', (event) => {
  if (event.ctrlKey || !ink.layer.classList.contains('drawing')) return;
  frame.contentWindow?.postMessage({ hv: 'wheel', x: event.deltaX / zoom.level, y: event.deltaY / zoom.level }, '*');
}, { passive: true });

// A right click on the layer shows the tools there; on the page, the page
// says where (html-bridge.js).
stage.addEventListener('contextmenu', (event) => {
  event.preventDefault();
  bar.panelAt(event.clientX, event.clientY, event.buttons !== 0);
});

// A drag of files over the page (Windows) is let through to this one
// (html-bridge.js): the frame takes no pointer until the drag is over, so the
// drop is this page's (platform/drop.ts).
let dragging: ReturnType<typeof setTimeout> | undefined;
function letThrough(): void {
  frame.style.pointerEvents = 'none';
  clearTimeout(dragging);
  dragging = setTimeout(() => (frame.style.pointerEvents = ''), 1500);
}
addEventListener('dragover', (event) => {
  if (event.dataTransfer?.types.includes('Files')) letThrough();
});
takeDrops();

// ---------- what the page says ----------

type Said =
  | { kind: 'hello'; ipc: boolean }
  | { kind: 'scroll'; x: number; y: number; w: number; h: number }
  | { kind: 'slide'; n: number | null; hash: boolean; total: number | null; box: SlideBox | null }
  | ({ kind: 'place' } & SlidePlace)
  | { kind: 'read'; id: number; shown: string; selected: string; all: string; box: SlideBox | null; pictures: [number, number, number, number][]; loading: boolean }
  | { kind: 'sought'; id: number; places: { around: string; shown: boolean }[] }
  | { kind: 'places'; scale: number; moved: { id: number; rects: Rect[] | null }[] }
  | { kind: 'menu'; x: number; y: number }
  | { kind: 'drag' }
  | { kind: 'link' | 'file'; href: string }
  | { kind: 'went'; how: string; href: string }
  | { kind: 'key'; code: string; key: string; altKey: boolean; ctrlKey: boolean; metaKey: boolean; shiftKey: boolean };

/** Done once the page hears what it is asked, which is lost on it before. */
let greet = () => {};
const greeted = new Promise<void>((resolve) => (greet = resolve));

addEventListener('message', (event: MessageEvent) => {
  const said = event.data as Said & { hv?: unknown };
  if (event.source !== frame.contentWindow || said?.hv !== true) return;
  if (said.kind === 'hello') {
    greet();
    // a page that has the app's commands is a fault of the isolation (DESIGN 「html」)
    if (said.ipc) console.error('the HTML page has Tauri');
    document.body.dataset.ipc = String(said.ipc);
    // a page loaded again follows nothing of what the AI drew on
    drawing.clear();
    deckClass.again();
  } else if (said.kind === 'scroll') {
    scroll = { x: said.x, y: said.y };
    ink.draw();
  } else if (said.kind === 'slide') {
    slides = said.total;
    hashed = said.hash;
    slideShown(said.n, said.box);
  } else if (said.kind === 'place') {
    deckClass.said(said);
  } else if (said.kind === 'read' || said.kind === 'sought') {
    answered(said);
  } else if (said.kind === 'places') {
    for (const { id, rects } of said.moved) followed.get(id)?.({ rects, scale: said.scale });
    drawing.draw();
  } else if (said.kind === 'menu') {
    const box = frame.getBoundingClientRect();
    bar.panelAt(box.left + said.x * zoom.level, box.top + said.y * zoom.level);
  } else if (said.kind === 'went') {
    // how the page turned its slide, or what went wrong (html-bridge.js), for the check
    document.body.dataset.went = `${said.how} ${said.href}`;
  } else if (said.kind === 'drag') {
    letThrough();
  } else if (said.kind === 'link') {
    openLink('open_web', said.href);
  } else if (said.kind === 'file') {
    openLink('open_beside', said.href);
  } else if (said.kind === 'key') {
    key(said);
  }
});

/** When a link was last opened. */
let openedAt = -Infinity;
/** A press in the page counts here too, for a few seconds: a page may post links without one, or many for one, of which one a second opens. */
function openLink(command: 'open_web' | 'open_beside', url: string): void {
  if (performance.now() - openedAt < 1000 || !navigator.userActivation?.isActive) return;
  openedAt = performance.now();
  invoke(command, { url }).catch((why) => toast($('toast'), `링크를 열지 못했습니다. ${why}`));
}

/** A key the page passed on, as a key pressed in this page. */
function key(event: Extract<Said, { kind: 'key' }>): void {
  if (shell.tabKey(event) || shell.recordKey(event) || zoom.key(event)) return;
  const id = windowsKey({ ...event, defaultPrevented: false });
  if (id) menuKey(id);
  else if (!event.altKey && !event.ctrlKey && !event.metaKey && !event.shiftKey) ink.press(event.code);
}

// ---------- what the app's MCP reads (src/shell/mcp.ts) ----------

/** How many slides the deck has, as Slidev's dev server says; a built deck does not. */
let slides: number | null = null;
/** Whether the deck keeps its slide behind the # of its address (`routerMode: hash`). */
let hashed = false;
/** How long the page may take to answer, in milliseconds, and what is said when it does not. */
const PAGE_WAIT = 3000;
const NO_ANSWER = '문서 페이지가 답하지 않았습니다';
/** What the page has been asked and not yet said, by the id asked with. */
const asked = new Map<number, (said: Said) => void>();
let askId = 0;
function answered(said: Extract<Said, { id: number }>): void {
  asked.get(said.id)?.(said);
  asked.delete(said.id);
}
/** The question to the page on its way, which the reads asked meanwhile share. */
let reading: Promise<Extract<Said, { kind: 'read' }>> | null = null;
/** What the page says of its text: it alone can read it. */
function readPage(): Promise<Extract<Said, { kind: 'read' }>> {
  return (reading ??= askPage<'read'>({ hv: 'read' }).finally(() => (reading = null)));
}
/** As readPage, for its text: one still coming in with none yet is not one without text. */
async function readText(): Promise<Extract<Said, { kind: 'read' }>> {
  const said = await readPage();
  if (said.loading && !said.all) throw new Error(OPENING);
  return said;
}
/** Asks the page and gives what it says with the same id. */
function askPage<K extends 'read' | 'sought'>(message: { hv: string; [key: string]: unknown }): Promise<Extract<Said, { kind: K }>> {
  if (!$('asks').hidden) return Promise.reject(new Error('사용자가 앱에서 이 덱의 코드 실행을 허락해야 슬라이드가 열립니다. AI 연결로는 허락할 수 없습니다'));
  const id = ++askId;
  return new Promise((resolve, reject) => {
    asked.set(id, (said) => resolve(said as Extract<Said, { kind: K }>));
    void greeted.then(() => post({ ...message, id }));
    setTimeout(() => asked.delete(id) && reject(new Error(NO_ANSWER)), PAGE_WAIT);
  });
}
window.hvRead = {
  where: () => ({ page: slide ?? null, pages: slide === undefined ? null : slides, kind: kind() }),
  shown: async () => (await readText()).shown,
  selected: async () => (await readPage()).selected,
  // of a deck's Markdown the page has the slide shown alone: the app reads the file
  ...(deck ? {} : { all: async () => (await readText()).all }),
  // the page's pictures, in its pixels, as this page shows them zoomed
  pictures: async () => {
    const { left, top } = frame.getBoundingClientRect();
    const z = zoom.level;
    return (await readPage()).pictures.map(([x, y, w, h]) => ({ rect: [left + x * z, top + y * z, w * z, h * z] as [number, number, number, number] }));
  },
};

// ---------- what the AI draws ----------

// The page finds what it draws on and tells where that is, in the page's own
// pixels, as it moves (html-bridge.js); a deck, its slide's size too.
type Followed = { rects: Rect[] | null; scale: number };
/** Takes where each is, by the ids the page follows them by. */
const followed = new Map<number, (at: Followed) => void>();
const drawing = new Drawing({
  anyPage: false,
  texts: (text) => placesOf({ text }),
  pictures: () => placesOf({}),
  // where the document has pages it is a deck, whose slide only grows and shrinks
  whole: () => follow({ whole: true, nth: 1 }),
});
ink.drawing = window.hvDraw = drawing;

async function placesOf(sought: { text?: string }): Promise<Place[]> {
  const { places } = await askPage<'sought'>({ hv: 'seek', sought });
  return places.map((place, i) => ({ ...place, hold: () => follow({ ...sought, nth: i + 1 }) }));
}

async function follow(sought: object): Promise<Held> {
  const id = ++askId;
  const drop = () => {
    followed.delete(id);
    post({ hv: 'drop', id });
  };
  let at = await new Promise<Followed>((resolve, reject) => {
    followed.set(id, resolve);
    post({ hv: 'hold', id, sought });
    setTimeout(() => reject(new Error(NO_ANSWER)), PAGE_WAIT);
  }).catch((error) => {
    drop();
    throw error;
  });
  followed.set(id, (now) => (at = now));
  return {
    layer: () => ink.under,
    rects() {
      const { x, y, sx, sy } = space.place(null)!;
      return at.rects?.map(([x0, y0, x1, y1]): Rect => [x + x0 * sx, y + y0 * sy, x + x1 * sx, y + y1 * sy]) ?? null;
    },
    unit: () => zoom.level * at.scale,
    reveal([, y0, , y1]) {
      const { y, sy } = space.place(null)!;
      const top = at.rects![0][1];
      post({ hv: 'reveal', id, from: (y0 - y) / sy - top, to: (y1 - y) / sy - top });
    },
    drop,
  };
}

// ---------- the window's page ----------

// 「PDF로 내보내기」 of a deck's Markdown: Slidev's own export page in a hidden
// window, each slide's lines put on its page (export.rs, export-slidev.js).
async function exportDeck(pick: boolean): Promise<void> {
  if (!deck || !name || slide === undefined) return;
  if (!$('ended').hidden) {
    await message('Slidev가 끝나 있어 PDF로 내보낼 수 없습니다. 덱의 오류를 바로잡고 「다시 띄우기」를 누른 뒤 내보내 주세요.', { title: 'PDF로 내보내기', kind: 'warning' });
    return;
  }
  const at = (await readPage().catch(() => null))?.box ?? slideAt;
  const all = slideLines.all(slide, ink.strokes.map(lineOf), at);
  const size = at?.size ?? slideAt?.size;
  const job = { slides: size ? Object.fromEntries([...all].map(([n, lines]) => [n, svgOf(lines, size[0], size[1])])) : {} };
  await exportPdf({ page: new URL('/export', frame.src).href, width: 1280, height: 800, job }, name, ink.settings, pick);
}
if (deck) exportButton(bar.root, (pick) => void exportDeck(pick));

serveMenu(ink, zoom, bar, {
  prev: () => slide !== undefined && go(false),
  next: () => slide !== undefined && go(true),
  ...(deck ? { page: (n?: string) => slide !== undefined && goTo(Number(n)) } : {}),
  export: () => void exportDeck(false),
});

/** What the deck's Slidev server goes by, which ends as this page goes. */
const id = crypto.randomUUID();
/**
 * The address of the deck's slides: a Slidev server of its own, started once
 * the user let the decks of its folder run and this computer has what runs
 * it, which the app installs with leave (DESIGN 「Slidev 실행 환경」).
 */
async function slidesOf(file: string): Promise<string> {
  addEventListener('pagehide', () => void invoke('slidev_stop', { id }));
  const found = await invoke<{ node: string | null; cli: string | null; install_to: string; folder: string; allowed: boolean }>('slidev_find', { path: file });
  if (!found.allowed) await letRun(found.folder);
  if (!found.node || !found.cli) await install(found.install_to, !found.node);
  waiting('Slidev를 띄우는 중입니다…');
  try {
    return await startServer(file, !found.allowed);
  } finally {
    waiting(null);
  }
}

/** When the deck's server last answered; one that ends sooner after it than this is not started again by itself. */
let answeredAt = 0;
const SOON = 10_000;

/** Starts the deck's server and gives the address of its slides. */
async function startServer(file: string, allowed: boolean): Promise<string> {
  const url = await invoke<string>('slidev_start', { path: file, id, allowed });
  answeredAt = performance.now();
  return url;
}

/**
 * The deck's server ended by itself, as Slidev does at a theme it does not
 * find: started again, and while that fails told over the slide, which stays,
 * and tried once more when the deck changed or by the button.
 */
async function serverEnded(file: string, said: string): Promise<void> {
  const box = $('ended');
  const [text, why, button] = [box.querySelector('p')!, box.querySelector('pre')!, box.querySelector('button')!];
  const sign = () => invoke<string>('hash_file', { path: file }).catch(() => null);
  const changed = (was: string | null) =>
    new Promise<void>((resolve) => {
      const looking = setInterval(async () => {
        const now = await sign();
        if (now !== null && now !== was) again();
      }, 2000);
      const again = () => {
        clearInterval(looking);
        resolve();
      };
      button.onclick = again;
    });
  for (let wait = performance.now() - answeredAt < SOON, was = await sign(); ; wait = true) {
    why.textContent = said;
    button.hidden = !wait;
    text.textContent = wait ? 'Slidev가 끝나 덱의 변경이 보이지 않습니다. 덱을 바로잡아 저장하면 다시 띄웁니다.' : 'Slidev가 끝나 다시 띄우는 중입니다…';
    box.hidden = false;
    if (wait) {
      await changed(was);
      button.hidden = true;
      text.textContent = 'Slidev를 다시 띄우는 중입니다…';
    }
    // before it starts, as the deck may change meanwhile
    was = await sign();
    try {
      frame.src = slideUrl(await startServer(file, false), slide ?? null, hashed);
      box.hidden = true;
      return;
    } catch (error) {
      said = String(error);
    }
  }
}

/** Waits for the user to let the decks of `folder` run their code: only by the button, not for the AI. */
async function letRun(folder: string): Promise<void> {
  // the tab has its document while it waits, and 「md로 보기」 and 「닫기」 work
  shell.report(window, { name, failed: false, dirty: false });
  const asks = $('asks');
  asks.querySelector('p')!.textContent = `이 문서를 슬라이드로 보면 ${runsWith('덱에')}\n\n폴더: ${plainPath(folder)}\n허락은 이 폴더의 덱에만 적용하고 앱을 다시 켜도 기억합니다. 하위 폴더에는 적용하지 않습니다. 환경 설정 「창과 탭」에서 지울 수 있습니다.`;
  asks.hidden = false;
  await new Promise((resolve) => asks.querySelector('button')!.addEventListener('click', resolve, { once: true }));
  asks.hidden = true;
}

function waiting(text: string | null): void {
  $('wait').hidden = text === null;
  $('wait').textContent = text ?? '';
}

/** Installs what runs Slidev once the user agrees; throws when they do not, or it fails. */
async function install(to: string, node: boolean): Promise<void> {
  const what = node ? 'Node.js(받는 크기 약 31MB, macOS 기준)와 Slidev' : 'Slidev';
  const yes = await ask(`이 컴퓨터에 Slidev 슬라이드를 띄울 ${what}가 없습니다. 인터넷에서 받아 앱 전용 폴더에 설치할까요?\n\n설치 위치: ${to}\n시스템 설정과 PATH는 바꾸지 않습니다.`, {
    title: 'Slidev 설치',
    kind: 'info',
    okLabel: '설치',
    cancelLabel: '취소',
  });
  if (!yes) throw new Error('Slidev를 설치하지 않아 슬라이드를 열지 않았습니다. 「md로 보기」로 md 화면을 볼 수 있습니다.');
  const unlisten = await listen<string>('slidev-install', ({ payload }) => waiting(`Slidev 설치: ${payload}`));
  try {
    waiting('Slidev 설치를 시작합니다…');
    await invoke('slidev_install');
  } catch (error) {
    throw new Error(`Slidev를 설치하지 못했습니다.\n\n${error}\n\n직접 설치하려면 터미널에서: npm install -g @slidev/cli @slidev/theme-default`);
  } finally {
    unlisten();
    waiting(null);
  }
}

shell.ready(window);
sub();
if (path) {
  try {
    frame.src = deck ? await slidesOf(deck) : await invoke<string>('html_open', { path });
    if (deck) void listen<{ id: string; said: string }>('slidev-ended', ({ payload }) => payload.id === id && void serverEnded(deck, payload.said));
    document.title = name ?? 'HTML';
    shell.report(window, { name, failed: false, dirty: false });
  } catch (error) {
    console.error('cannot open', error);
    frame.hidden = true;
    $('failed').hidden = false;
    $('failed').textContent = error instanceof Error ? error.message : deck ? `Slidev로 열지 못했습니다.\n\n${error}` : `열 수 없는 파일입니다: ${name}`;
    // a deck that does not run keeps its tab, where 「md로 보기」 shows it as text
    shell.report(window, deck ? { name, failed: false, dirty: false } : { name: null, failed: true, dirty: false });
  }
} else {
  shell.report(window, { name: null, failed: false, dirty: false });
}
