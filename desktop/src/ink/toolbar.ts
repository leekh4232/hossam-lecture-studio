// The toolbar of a page that is not a PDF (md, notebooks, HTML, Slidev decks):
// the PDF viewer's own toolbar and 메모·펜 strip, taken from its page
// (upstream static/viewer.html) with its look (app.css, scoped to the bar by
// scripts/build.mjs), in the same place and order (DESIGN 「툴바」). What the
// page can do is on: the pens, their colors, widths and opacities, undo,
// 확대·축소, full screen, 문서 닫기 and 환경 설정, and what the page adds
// (`Parts`); the rest shows turned off. The right click panel is the PDF
// viewer's (platform/panel.ts).
import PDF_PAGE from '../../upstream/pdf-viewer/static/viewer.html';
import { toolPanel, type Has } from '../platform/panel.ts';
import { aiButton } from '../platform/ai-button.ts';
import { recordButtons } from '../platform/record-buttons.ts';
import { castButton } from '../platform/broadcast-button.ts';
import { follow } from '../platform/look.ts';
import { shell } from '../platform/shell.ts';
import { PENS, type Ink, type PenTool, type Tool } from './ink.ts';
import type { Zoom } from './zoom.ts';

/** What a page adds to the toolbar. */
export type Parts = {
  /** The sidebar button: the md viewer's 목차. */
  side?: { toggle(): void; shown(): boolean };
  /** The find button: the md viewer's 제목 찾기. */
  find?: () => void;
  /** Items of 보기 설정 after 확대 (the md viewer's themes, width and text size). */
  view?: () => HTMLElement[];
  /** Items of 더 보기 before 환경 설정. */
  more?: HTMLElement[];
  /** The document is in a frame of its own (platform/look.ts). */
  frame?: boolean;
};

const PEN_TOOLS = new Set<Tool>(['pen', 'marker', 'eraser']);

/** An item of a menu of the bar, as the PDF viewer's: `checked` for one of a group, null for none. */
export function menuItem(label: string, act: () => void, checked: boolean | null = null, key = ''): HTMLButtonElement {
  const item = Object.assign(document.createElement('button'), { type: 'button', className: 'r' });
  item.setAttribute('role', checked === null ? 'menuitem' : 'menuitemradio');
  if (checked !== null) item.setAttribute('aria-checked', String(checked));
  item.innerHTML = `${checked === null ? '' : '<span class="ck"><svg class="ic sm" aria-hidden="true"><use href="#i-check"/></svg></span>'}<span class="l"></span>${key ? `<span class="kbd">${key}</span>` : ''}`;
  item.querySelector('.l')!.textContent = label;
  item.addEventListener('click', act);
  return item;
}

/** A heading of a menu of the bar. */
export function menuHead(text: string): HTMLElement {
  return Object.assign(document.createElement('div'), { className: 'hd', textContent: text });
}

/** A rule between groups of a menu. */
export const menuRule = () => document.createElement('hr');

/** Sets a slider and how far along its track is filled (--v), and presses the value beside it it is set to (upstream markup.ts setSlider). */
function setSlider(input: HTMLInputElement, value: number): void {
  input.value = String(value);
  const [min, max] = [Number(input.min), Number(input.max)];
  input.style.setProperty('--v', `${((input.valueAsNumber - min) / (max - min)) * 100}%`);
  const output = input.parentElement!.querySelector('output');
  if (output) output.value = input.name === 'width' ? value.toFixed(1) : `${Math.round(value)}%`;
  for (const button of input.closest('#pens, .pop')!.querySelectorAll<HTMLButtonElement>(`.presets[data-for=${input.name}] button`)) {
    button.setAttribute('aria-pressed', String(Math.abs(Number(button.value) - value) < 1e-6));
  }
}

export class Bar {
  readonly root: HTMLElement;
  /** The pen picked last, which the 메모·펜 mode starts with. */
  private last: PenTool = 'pen';
  private readonly openPanel: (x: number, y: number, held?: boolean) => void;
  private readonly ink: Ink;
  private readonly zoom: Zoom;
  private readonly parts: Parts;

  constructor(ink: Ink, zoom: Zoom, parts: Parts = {}, has: Partial<Has> = {}) {
    this.ink = ink;
    this.zoom = zoom;
    this.parts = parts;
    const page = new DOMParser().parseFromString(PDF_PAGE, 'text/html');
    const take = (selector: string) => document.importNode(page.querySelector(selector)!, true) as HTMLElement;
    // the bar's CSS is scoped to .hv-bar (scripts/build.mjs), and a scoped
    // rule matches inside it only: the PDF viewer's colors (.hpv) and its
    // rules of the page (body) go on the element within
    const bar = Object.assign(document.createElement('div'), { className: 'hv-bar' });
    this.root = Object.assign(document.createElement('div'), { className: 'hpv' });
    const viewMenu = Object.assign(take('#view-menu'), { innerHTML: '' });
    this.root.append(take('body > svg'), take('header.tb'), take('#strip'), take('#pen-pop'), viewMenu, take('#more-menu'));
    bar.append(this.root);
    document.body.prepend(bar);
    document.head.append(Object.assign(document.createElement('link'), { rel: 'stylesheet', href: '/bar.css' }));
    this.prune();
    this.wire();
    this.openPanel = toolPanel(this.root, this.root, { pages: () => true, picked: () => false, turns: () => this.root.hasAttribute('data-turns'), ...has });
    follow(this.root, parts);
    // the page below the bar starts where the bar ends, also with the strip shown
    new ResizeObserver(() => document.documentElement.style.setProperty('--hv-bar-h', `${bar.offsetHeight}px`)).observe(bar);
    ink.onChange = () => this.show();
    this.show();
  }

  private $<T extends HTMLElement = HTMLElement>(selector: string): T {
    return this.root.querySelector<T>(selector)!;
  }

  private all<T extends HTMLElement = HTMLElement>(selector: string): T[] {
    return [...this.root.querySelectorAll<T>(selector)];
  }

  /** The document's name and what it is, as the PDF viewer shows its name and pages. */
  title(name: string, sub: string): void {
    this.$('#doc-name').textContent = name;
    this.$('#doc-sub').textContent = sub;
  }

  /** The page turns (a Slidev deck): 이전 쪽 and 다음 쪽 are on. */
  turning(): void {
    this.root.toggleAttribute('data-turns', true);
  }

  /** Opens the right click panel beside (`x`, `y`); `held` while the button is still down (macOS). */
  panelAt(x: number, y: number, held = false): void {
    this.openPanel(x, y, held);
  }

  /** Turns the 메모·펜 mode on with the pen picked last, or off with the view tool. */
  mode(on: boolean): void {
    this.ink.use(on ? this.last : 'view');
  }

  /** A pen of the strip, as its button or the menu bar picks it, turning the 메모·펜 mode on. */
  pick(tool: string): void {
    if (PEN_TOOLS.has(tool as Tool)) this.ink.use(tool as Tool);
  }

  /** What the page cannot do is shown turned off; what is not for the app at all goes. */
  private prune(): void {
    for (const el of this.all('.strip .pt, #tr-btn, #find-box, #more-menu [data-act=translate]')) el.remove();
    this.$('#tools').hidden = false;
    this.$('#side-btn').hidden = false;
    const off = [
      '#modes [data-mode=pages]',
      '#print-btn',
      '#save-btn',
      '#save-as-btn',
      '#present-btn',
      '#strip [data-tool]:not([data-tool=pen],[data-tool=marker],[data-tool=eraser])',
      '#sign-btn',
      '#image-btn',
      '[data-free=false]',
      '#more-menu .r:not([data-act=close],[data-act=settings])',
    ];
    if (!this.parts.side) off.push('#side-btn');
    if (!this.parts.find) off.push('#find-btn');
    for (const el of this.all<HTMLButtonElement>(off.join(','))) {
      el.disabled = true;
      el.setAttribute('aria-disabled', 'true');
      // a button turned off is never shown pressed (the PDF page starts some pressed)
      if (el.hasAttribute('aria-pressed')) el.setAttribute('aria-pressed', 'false');
    }
    // the marker draws freely only
    this.$('[data-free=true]').setAttribute('aria-pressed', 'true');
    this.$('[data-free=false]').setAttribute('aria-pressed', 'false');
    const settings = this.$('#more-menu [data-act=settings]');
    settings.before(...(this.parts.more ?? []));
  }

  private wire(): void {
    const { ink, zoom, parts } = this;
    this.$('#modes').addEventListener('click', (event) => {
      const mode = (event.target as Element).closest<HTMLButtonElement>('[data-mode]');
      if (mode && !mode.disabled) this.mode(mode.dataset.mode === 'markup');
    });
    const strip = this.$('#strip');
    strip.addEventListener('click', (event) => {
      const button = (event.target as Element).closest<HTMLButtonElement>('button');
      if (!button || button.disabled) return;
      const tool = button.dataset.tool as Tool | undefined;
      if (tool) {
        // a pen's card opens when its button is pressed again, not when it is picked (upstream markup.ts)
        if (tool !== ink.tool) event.preventDefault();
        ink.use(tool);
      } else if (button.dataset.color) ink.setColor(Number(button.dataset.color));
      else if (button.closest('.presets')) ink.setPen(button.parentElement!.dataset.for!, Number(button.value));
    });
    const pop = this.$('#pen-pop');
    for (const el of [this.$('#pens'), pop]) {
      el.addEventListener('input', (event) => {
        const input = event.target as HTMLInputElement;
        ink.setPen(input.name, input.valueAsNumber);
      });
    }
    pop.addEventListener('click', (event) => {
      const button = (event.target as Element).closest<HTMLButtonElement>('button');
      if (button?.closest('.presets')) ink.setPen(button.parentElement!.dataset.for!, Number(button.value));
      else if (button?.dataset.part) ink.setPart(button.dataset.part === 'true');
    });
    this.$('#undo-btn').addEventListener('click', () => ink.undo());
    this.$('#redo-btn').addEventListener('click', () => ink.redo());
    this.$('#side-btn').addEventListener('click', () => {
      parts.side?.toggle();
      this.show();
    });
    this.$('#find-btn').addEventListener('click', () => parts.find?.());
    const full = this.$('#full-btn');
    full.addEventListener('click', () => void shell.setFull(!shell.full));
    aiButton(this.$('header.tb'));
    recordButtons(this.$('header.tb'));
    castButton(this.$('header.tb'));
    document.addEventListener('fullscreenchange', () => this.show());
    // 보기 설정: 확대·축소 as the PDF viewer's keys and menu, then the page's own
    const viewMenu = this.$('#view-menu');
    viewMenu.addEventListener('beforetoggle', () => {
      const mod = navigator.userAgent.includes('Macintosh') ? '⌘' : 'Ctrl+';
      viewMenu.replaceChildren(
        menuHead(`확대 ${Math.round(zoom.level * 100)}%`),
        menuItem('확대', zoom.zoomIn, null, `${mod}+`),
        menuItem('축소', zoom.zoomOut, null, `${mod}-`),
        menuItem('100%', zoom.reset, zoom.level === 1, `${mod}0`),
        ...(parts.view?.() ?? []),
      );
    });
    // a menu's item closes it, as the PDF viewer's do
    for (const menu of [viewMenu, this.$('#more-menu')]) {
      menu.addEventListener('click', (event) => {
        if ((event.target as Element).closest('.r:not(:disabled)')) menu.hidePopover();
      });
    }
    // 다른 이름으로 저장 where the page has it (platform/export.ts)
    const [saveAs, saveAsRow] = [this.$<HTMLButtonElement>('#save-as-btn'), this.$<HTMLButtonElement>('#more-menu [data-act=save-as]')];
    saveAsRow.addEventListener('click', () => saveAs.click());
    this.$('#more-menu').addEventListener('beforetoggle', () => {
      saveAsRow.disabled = saveAs.disabled;
      saveAsRow.setAttribute('aria-disabled', String(saveAs.disabled));
    });
    this.$('#more-menu [data-act=close]').addEventListener('click', () => void window.viewerClose?.());
    this.$('#more-menu [data-act=settings]').addEventListener('click', () => shell.openSettings());
  }

  /** Shows the tools as they are: the mode, the pen, its color, width and opacity, and what can be undone. */
  private show(): void {
    const { ink } = this;
    const tool = ink.tool;
    // the 메모·펜 mode is on while a pen is; in 보기 the strip shows the pen used last
    const on = tool !== 'view';
    if (on) this.last = tool;
    const pen = this.last;
    this.root.toggleAttribute('data-markup', on);
    if (!on) this.$('#pen-pop').hidePopover();
    for (const button of this.all('#modes [data-mode]')) button.setAttribute('aria-pressed', String(button.dataset.mode === (on ? 'markup' : 'view')));
    for (const button of this.all('#strip [data-tool]')) button.setAttribute('aria-pressed', String(button.dataset.tool === tool));
    // CSS shows a pen's own parts by the tool (app.css: pen-only, marker-only)
    document.body.dataset.markupTool = this.root.dataset.markupTool = pen;
    const pens = this.$('#pens');
    for (const old of this.all('#strip > .sw')) old.remove();
    pens.hidden = false;
    if (pen !== 'eraser') {
      pens.before(
        ...ink.list(pen).map((color, i) => {
          const button = Object.assign(document.createElement('button'), { type: 'button', className: 'sw', title: `색 ${i + 1}` });
          button.setAttribute('aria-label', `색 ${i + 1}`);
          button.setAttribute('aria-pressed', String(i === Math.min(ink.colors[pen], ink.list(pen).length - 1)));
          button.style.background = color;
          button.dataset.color = String(i);
          return button;
        }),
      );
    }
    const { name, range, widths, opacities } = PENS[pen];
    const { width, opacity } = ink.pens[pen];
    this.$('#pen-title').textContent = name;
    for (const box of this.all('.presets')) {
      const values = box.dataset.for === 'width' ? widths : opacities;
      if (box.dataset.values === String(values)) continue;
      box.dataset.values = String(values);
      box.replaceChildren(...values.map((value) => Object.assign(document.createElement('button'), { type: 'button', value: String(value), textContent: String(value) })));
    }
    for (const input of this.all<HTMLInputElement>('#pens input, #pen-pop input')) {
      if (input.name === 'width') [input.min, input.max, input.step] = range.map(String);
      setSlider(input, input.name === 'width' ? width : opacity * 100);
    }
    for (const button of this.all('#pen-pop [data-part]')) button.setAttribute('aria-pressed', String((button.dataset.part === 'true') === ink.part));
    this.$<HTMLButtonElement>('#undo-btn').disabled = !ink.canUndo;
    this.$<HTMLButtonElement>('#redo-btn').disabled = !ink.canRedo;
    if (this.parts.side) this.$('#side-btn').setAttribute('aria-pressed', String(this.parts.side.shown()));
    const full = this.$('#full-btn');
    full.setAttribute('aria-pressed', String(shell.full));
    full.title = shell.full ? '전체 화면 끝내기' : '전체 화면';
    full.querySelector('use')!.setAttribute('href', shell.full ? '#i-unfull' : '#i-full');
  }
}
