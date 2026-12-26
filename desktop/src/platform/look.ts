// 「화면 모양」 of a viewer (DESIGN 「화면 모양」): the PDF viewer's toolbar and
// strip, which every viewer has (upstream static/viewer.html,
// ink/toolbar.ts), put in the places of the look picked, with the tabs of the
// window, and what does not fit in 더 보기. The buttons stay the viewer's own,
// with their ids and what they do; look.css shows them. 발표 모드 keeps the
// upstream's look in all of them.
import { icon } from '../../upstream/pdf-viewer/src/viewer/dom.ts';
import type { Look } from './app-settings.ts';
import { ART } from './pen-art.ts';
import { shell } from './shell.ts';

/** What a page tells of itself: `frame` for a document in a frame, which cannot scroll clear of what floats over it. */
type Options = { frame?: boolean };

/** The strip's tools in the order the looks show them; the ones picked in 더 보기 show while they are in use. */
const TOOLS = ['pen', 'marker', 'eraser', 'fade', 'text', 'shape', 'note', 'hl', 'ul', 'st'];
/** The rows 더 보기 gets, each pressing a button of the bar; those the look shows itself are left out (look.css). */
const MORE: [label: string, selector: string][] = [
  ['쪽 관리', '#modes [data-mode=pages]'],
  ['붙임 메모', '#strip [data-tool=note]'],
  ['강조', '#strip [data-tool=hl]'],
  ['밑줄', '#strip [data-tool=ul]'],
  ['취소선', '#strip [data-tool=st]'],
  ['서명…', '#sign-btn'],
  ['그림 넣기…', '#image-btn'],
];
const DRAWING = new Set(['pen', 'marker', 'eraser', 'fade']);

function button(id: string, name: string, label: string, act: () => unknown, className = 'ibtn'): HTMLButtonElement {
  const el = Object.assign(document.createElement('button'), { type: 'button', id, className, title: label });
  el.append(icon(name));
  el.setAttribute('aria-label', label);
  el.addEventListener('click', act);
  return el;
}

const span = (className: string) => Object.assign(document.createElement('span'), { className });

/** Puts the toolbar and strip in `root` (the page's body, or the bar's .hpv) in the look picked, now and as it changes. */
export function follow(root: HTMLElement, { frame = false }: Options = {}): void {
  const $ = <T extends HTMLElement = HTMLElement>(selector: string) => root.querySelector<T>(selector)!;
  const [tb, strip, modes, kit, title, side, more] = ['header.tb', '#strip', '#modes', '#tools', '.tb .title', '#side-btn', '#more-menu'].map((selector) => $(selector));
  const tool = (name: string) => strip.querySelector<HTMLElement>(`[data-tool=${name}]`)!;

  /** Has the pencil case of 필통 stand down, its pens' tips in sight. */
  const low = (on: boolean) => root.toggleAttribute('data-low', on);

  // ---------- the parts, put in order once ----------

  const bars = Object.assign(document.createElement('div'), { id: 'look-bars' });
  tb.before(bars);
  bars.append(tb, strip);
  for (const line of root.querySelectorAll('.tb .tsep, .strip > .tsep:not(.pt)')) line.remove();
  const open = button('look-open', 'open', '파일 열기', () => void window.viewerMenu?.open());
  const tabs = Object.assign(document.createElement('div'), { id: 'look-tabs' });
  tabs.setAttribute('role', 'tablist');
  tabs.setAttribute('aria-label', '열린 문서');
  const fold = button('look-fold', 'down', '도구 줄 접기', () => shell.setFolded(!shell.folded));
  tb.append(open, tabs, span('grow'), fold, ...['#rec-btn', '#rec-pause-btn', '#cast-btn', '#present-btn', '#full-btn', '#ai-btn', '#more-btn'].map($));
  strip.querySelector('.sw, #pens')!.before(...TOOLS.map(tool), $('#sign-btn'), $('#image-btn'), span('tsep of-colors'));
  $('#texts').after(span('tsep'), $('#undo-btn'), $('#redo-btn'), strip.querySelector('.grow')!);
  for (const [name, art] of Object.entries(ART)) tool(name).insertAdjacentHTML('beforeend', art);
  bars.append(
    ...(['prev', 'next'] as const).map((way) =>
      button(`look-${way}`, 'chev', way === 'prev' ? '이전 쪽' : '다음 쪽', () => window.viewerMenu?.[way](), 'look-turn'),
    ),
  );

  /** Puts what changes its place with the look in it. In 발표 모드 all of it is on the toolbar, which Alt brings. */
  function place(look: Look, presenting: boolean): void {
    low(frame);
    if (presenting) tb.prepend(side, title, modes, kit);
    else {
      tool('pen').before(modes);
      if (look === 'case') tb.prepend(side, open, kit, tabs, title);
      else if (look === 'stage') {
        strip.prepend(side, title);
        strip.append(kit);
      } else {
        tb.prepend(side);
        strip.append(title, kit);
      }
    }
  }

  // ---------- the tabs ----------

  function drawTabs(): void {
    const list = shell.tabs();
    // not of a frame out of sight, which would take the focus
    const focused = document.hasFocus() && (document.activeElement?.closest('.tab') as HTMLElement | null)?.dataset.tab;
    root.toggleAttribute('data-single', list.length < 2);
    tabs.replaceChildren(
      ...(list.length < 2 ? [] : list).map(({ id, name, path, dirty, shown }) => {
        const label = name ?? '새 탭';
        const tab = Object.assign(document.createElement('div'), { className: 'tab', title: path ?? label, tabIndex: 0 });
        tab.dataset.tab = String(id);
        // drawn anew as the field typed in is left by a press on it (src/lesson/presses.ts)
        tab.dataset.key = `tab-${id}`;
        tab.setAttribute('role', 'tab');
        tab.setAttribute('aria-selected', String(shown));
        tab.setAttribute('aria-label', dirty ? `${label}, 저장하지 않은 변경 있음` : label);
        tab.append(Object.assign(span('name'), { textContent: label }));
        if (dirty) tab.append(Object.assign(span('dot-dirty'), { title: '저장하지 않은 변경' }));
        const close = button('', 'x', '탭 닫기', () => shell.closeTab(id), 'x');
        close.dataset.key = `close-${id}`;
        tab.append(close);
        return tab;
      }),
    );
    // drawn anew under the keyboard, as another document changes
    if (focused) tabs.querySelector<HTMLElement>(`[data-tab="${focused}"]`)?.focus();
    // by scrolling the row alone: scrollIntoView would scroll the page too
    const shown = tabs.querySelector<HTMLElement>('[aria-selected=true]');
    if (shown) tabs.scrollLeft = shown.offsetLeft - (tabs.clientWidth - shown.offsetWidth) / 2;
  }
  const pickTab = (event: Event) => {
    const tab = (event.target as Element).closest<HTMLElement>('.tab');
    if (tab && !(event.target as Element).closest('.x')) shell.showTab(Number(tab.dataset.tab));
  };
  tabs.addEventListener('click', pickTab);
  // the arrows go from tab to tab, Enter and Space show the one gone to
  tabs.addEventListener('keydown', (event) => {
    const tab = event.target as HTMLElement;
    if (!tab.matches('.tab') || event.altKey || event.ctrlKey || event.metaKey) return;
    if (event.key === 'Enter' || event.key === ' ') pickTab(event);
    else if (event.key === 'ArrowLeft') (tab.previousElementSibling as HTMLElement | null)?.focus();
    else if (event.key === 'ArrowRight') (tab.nextElementSibling as HTMLElement | null)?.focus();
    else return;
    event.preventDefault();
    event.stopPropagation();
  });
  // a row that does not fit scrolls sideways with the wheel
  for (const row of [tabs, strip]) {
    row.addEventListener('wheel', (event) => {
      if (!event.deltaX) row.scrollLeft += event.deltaY;
    }, { passive: true });
  }

  // ---------- as the look, the tabs and the document change ----------

  let placed = '';
  function show(): void {
    const { look, folded } = shell;
    const presenting = root.hasAttribute('data-present');
    if (placed !== `${look} ${presenting}`) {
      place(look, presenting);
      placed = `${look} ${presenting}`;
    }
    root.dataset.look = document.documentElement.dataset.look = look;
    root.toggleAttribute('data-doc', !kit.hidden);
    root.toggleAttribute('data-folded', folded);
    fold.title = folded ? '도구 줄 펴기' : '도구 줄 접기';
    fold.setAttribute('aria-label', fold.title);
    fold.setAttribute('aria-expanded', String(!folded));
  }
  /** Has the pencil case no wider than the window, by its size: its pens stand out over it, so it cannot scroll. */
  const fit = () => {
    strip.style.removeProperty('--fit');
    const wide = strip.offsetWidth / innerWidth;
    if (root.dataset.look === 'case' && wide > 1) strip.style.setProperty('--fit', String(Math.floor(1000 / wide) / 1000));
  };
  // also as the tool picked brings its colors and widths
  new ResizeObserver(fit).observe(strip);
  addEventListener('resize', fit);
  window.hvLook = () => {
    show();
    drawTabs();
    fit();
  };
  new MutationObserver(show).observe(root, { attributeFilter: ['data-present'] });
  new MutationObserver(show).observe(kit, { attributeFilter: ['hidden'] });
  window.hvLook();

  // ---------- the tools, there in 보기 too ----------

  const drawing = () => root.hasAttribute('data-markup');
  // whether it was on before this task, as an observer hears of a change once the task is over:
  // the menu bar turns it on and then presses the tool (upstream main.ts)
  let wasDrawing = drawing();
  new MutationObserver(() => (wasDrawing = drawing())).observe(root, { attributeFilter: ['data-markup'] });
  // a press on a tool, a color or a width in 보기 turns 메모·펜 on first
  strip.addEventListener(
    'click',
    (event) => {
      const pressed = (event.target as Element).closest('[data-tool], .sw, .presets button, [data-free], #sign-btn, #image-btn');
      if (!pressed || wasDrawing) return;
      if (!drawing()) modes.querySelector<HTMLElement>('[data-mode=markup]')!.click();
      if (!drawing()) event.stopImmediatePropagation(); // the document does not allow it
      // a pen's card opens when it is pressed again, not when it is picked
      if (!drawing() || pressed.matches('[popovertarget=pen-pop]')) event.preventDefault();
    },
    true,
  );
  const picked = () => strip.querySelector<HTMLElement>('[data-tool][aria-pressed=true]')?.dataset.tool ?? '';
  // the pens of 필통 wear the color each has picked
  const paint = () => {
    const pen = picked();
    const color = strip.querySelector<HTMLElement>('.sw[aria-pressed=true]')?.style.background;
    if (color && (pen === 'pen' || pen === 'marker')) root.style.setProperty(`--ink-${pen}`, color);
  };
  new MutationObserver(paint).observe(strip, { childList: true, subtree: true, attributeFilter: ['aria-pressed'] });
  paint();

  // ---------- out of the way while drawing ----------

  const drawn = () => root.removeAttribute('data-busy');
  document.addEventListener(
    'pointerdown',
    (event) => {
      if (!drawing() || event.button || !DRAWING.has(picked()) || !(event.target as Element).closest('.page, .hv-ink')) return;
      low(true);
      root.toggleAttribute('data-busy', true);
      for (const type of ['pointerup', 'pointercancel']) addEventListener(type, drawn, { once: true, capture: true });
    },
    true,
  );
  for (const type of ['pointerenter', 'pointerdown', 'focusin']) strip.addEventListener(type, () => low(false));
  if (frame) strip.addEventListener('pointerleave', () => low(true));

  // ---------- 더 보기 ----------

  const rows = MORE.map(([label, selector]) => {
    const target = $<HTMLButtonElement>(selector);
    const row = Object.assign(document.createElement('button'), { type: 'button', className: 'r look-more', innerHTML: '<span class="l"></span>' });
    row.setAttribute('role', 'menuitem');
    row.dataset.for = target.id || target.dataset.tool || target.dataset.mode;
    row.firstElementChild!.textContent = label;
    row.addEventListener('click', () => {
      more.hidePopover();
      target.click();
    });
    return { row, target };
  });
  more.prepend(...rows.map(({ row }) => row), document.createElement('hr'));
  more.addEventListener('beforetoggle', () => {
    const doc = root.hasAttribute('data-doc');
    for (const { row, target } of rows) row.disabled = !doc || target.disabled;
  });
}
