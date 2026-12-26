// The tool panel of a right click (DESIGN 「우클릭 도구 판」): a right click on
// the pages of a document opens a small square panel beside the pointer,
// tools on the first row, the colors and widths of the tool in use on the
// next, undo, redo and the pages on the last, and 복사 and 영역 캡처 under
// them. Each button does what the strip, the toolbar or the menu bar does
// already (their own buttons, window.viewerMenu), and the panel shows what is
// picked now; it closes as one is pressed, outside it or with Esc. Fields
// typed in, links and the viewer's own boxes on a page keep the browser's
// menu, and the 「쪽」 grid its own (upstream organizer.ts). The md, HTML and
// Slidev viewers have the same panel over the same toolbar (src/ink/toolbar.ts),
// whose tools they lack are turned off. The last row has the recording's
// buttons, as the toolbar's (record-buttons.ts).
import { pausable, pauseName, recordable, recordName } from './record-state.ts';
import { shell } from './shell.ts';

/** What the panel reads of the viewer: whether the pages are shown, text is picked on them, and they turn. */
export type Has = { pages(): boolean; picked(): boolean; turns(): boolean };

/**
 * The panel of the toolbar and strip in `root`, put in `holder`; it gives
 * the function that opens it beside a point of the window.
 */
export function toolPanel(root: ParentNode, holder: Element, has: Has): (x: number, y: number, held?: boolean) => void {
  const strip = root.querySelector<HTMLElement>('#strip')!;

  const panel = Object.assign(document.createElement('div'), { className: 'pop hv-panel', popover: 'auto' });
  panel.setAttribute('role', 'toolbar');
  panel.setAttribute('aria-label', '도구 판');
  holder.append(panel);
  document.head.append(
    Object.assign(document.createElement('style'), {
      textContent:
        '.hv-panel{inset:auto;padding:6px;display:none;flex-direction:column;gap:4px}' +
        '.hv-panel:popover-open{display:flex}' +
        '.hv-panel .row{display:flex;align-items:center;gap:2px;flex-wrap:wrap;max-width:240px}' +
        '.hv-panel .row+.row{border-top:1px solid var(--sep);padding-top:4px}' +
        '.hv-panel .sw{margin:3px}' +
        '.hv-panel .prev .ic{transform:scaleX(-1)}',
    }),
  );

  /** The tools of the first row, as the strip and the menu bar name them. */
  const TOOLS = [
    ['pen', '펜'],
    ['marker', '형광펜'],
    ['eraser', '지우개'],
    ['text', '글 상자'],
    ['shape', '도형'],
  ] as const;

  const pressed = (selector: string) => root.querySelector(`${selector}[aria-pressed=true]`) !== null;
  const click = (selector: string) => root.querySelector<HTMLElement>(selector)?.click();
  const markupOn = () => pressed('#modes [data-mode=markup]');
  /** A color or a width is for the 메모·펜 mode, which it turns on as the mode's button does. */
  const inMarkup = (selector: string) => () => {
    if (!markupOn()) click('#modes [data-mode=markup]');
    click(selector);
  };

  function button(className: string, label: string, act: () => unknown, inside: string): HTMLButtonElement {
    const el = Object.assign(document.createElement('button'), { type: 'button', className, title: label, innerHTML: inside });
    el.setAttribute('aria-label', label);
    el.addEventListener('click', () => {
      panel.hidePopover();
      act();
    });
    return el;
  }

  /** A button with an icon of the viewer's; `on` shows it pressed, `off` turned off. */
  function iconButton(icon: string, label: string, act: () => unknown, on: boolean | null = null, off = false): HTMLButtonElement {
    const el = button('ibtn', label, act, `<svg class="ic" aria-hidden="true"><use href="#i-${icon}"/></svg>`);
    if (on !== null) el.setAttribute('aria-pressed', String(on));
    el.disabled = off;
    return el;
  }

  /** A row of the panel holding `items`; none when there are none. */
  function rowOf(items: HTMLElement[]): HTMLElement | null {
    if (!items.length) return null;
    const el = Object.assign(document.createElement('div'), { className: 'row' });
    el.append(...items);
    return el;
  }

  /** Does item `name` of the menu bar, as the menu does (src/platform/menu.ts). */
  const viewer = (name: string, arg?: string) => () => window.viewerMenu?.[name]?.(arg);
  const disabled = (selector: string) => !!root.querySelector<HTMLButtonElement>(selector)?.disabled;

  /** A copy of the strip's button `original`, pressed as it is, which presses it in the 메모·펜 mode. */
  function mirror(original: HTMLElement, className: string, label: string, selector: string, inside = ''): HTMLButtonElement {
    const copy = button(className, label, inMarkup(selector), inside);
    copy.setAttribute('aria-pressed', String(original.getAttribute('aria-pressed') === 'true'));
    return copy;
  }

  /** The panel's buttons, as the tools, colors and history are now. */
  function fill(): void {
    const on = markupOn();
    const tools = TOOLS.map(([tool, name]) => iconButton(tool, name, viewer('tool', tool), on && pressed(`#strip [data-tool=${tool}]`), disabled(`#strip [data-tool=${tool}]`)));
    tools.push(iconButton('view', '보기', () => click('#modes [data-mode=view]'), pressed('#modes [data-mode=view]')));
    // the strip's swatches and widths are those of the tool in use; the eraser has no color
    const colors: HTMLElement[] =
      document.body.dataset.markupTool === 'eraser'
        ? []
        : [...strip.querySelectorAll<HTMLElement>(':scope > .sw')].map((sw) => {
            const copy = mirror(sw, 'sw', sw.title, `#strip > .sw[data-color="${sw.dataset.color}"]`);
            copy.style.background = sw.style.background;
            return copy;
          });
    if (!strip.querySelector<HTMLElement>('#pens')!.hidden) {
      const width = Object.assign(document.createElement('span'), { className: 'seg presets' });
      for (const preset of strip.querySelectorAll<HTMLButtonElement>('#pens .presets[data-for=width] button')) {
        width.append(mirror(preset, '', `굵기 ${preset.value}`, `#pens .presets[data-for=width] button[value="${preset.value}"]`, preset.value));
      }
      colors.push(width);
    }
    const prev = iconButton('chev', '이전 쪽', viewer('prev'), null, !has.turns());
    prev.classList.add('prev');
    const history = [
      iconButton('undo', '실행 취소', viewer('undo'), null, disabled('#undo-btn')),
      iconButton('redo', '다시 실행', viewer('redo'), null, disabled('#redo-btn')),
      prev,
      iconButton('chev', '다음 쪽', viewer('next'), null, !has.turns()),
    ];
    // 복사 copies the text picked on the pages as ⌘C and 편집 › 복사 do (the viewer's copy event, upstream select.ts)
    const words: HTMLButtonElement[] = [];
    if (has.picked()) words.push(button('btn', '복사', () => document.execCommand('copy'), '복사'));
    const capture = root.querySelector<HTMLElement>('#more-menu [data-act=capture]')!;
    const captureBtn = button('btn', '영역 캡처', () => capture.click(), '영역 캡처');
    captureBtn.disabled = capture.getAttribute('aria-disabled') === 'true';
    words.push(captureBtn);
    const recording = shell.recordState();
    const record = button('btn', recordName(recording), () => shell.recordToggle(), recordName(recording));
    record.disabled = !recordable(recording);
    const pause = button('btn', pauseName(recording), () => shell.recordPause(), pauseName(recording));
    pause.disabled = !pausable(recording);
    panel.replaceChildren(...[tools, colors, history, words, [record, pause]].flatMap((items) => rowOf(items) ?? []));
  }

  /** Opens the panel beside (`x`, `y`), kept in the window; with a button still down (a Mac asks for the menu as it goes down), once it is let go, as letting it go outside the panel would close it again. */
  function open(x: number, y: number, held = false): void {
    if (held) {
      addEventListener('pointerup', () => setTimeout(() => open(x, y)), { once: true });
      return;
    }
    if (!has.pages()) return;
    fill();
    panel.showPopover();
    panel.style.left = `${Math.max(4, Math.min(x + 2, innerWidth - panel.offsetWidth - 4))}px`;
    panel.style.top = `${Math.max(4, Math.min(y + 2, innerHeight - panel.offsetHeight - 4))}px`;
  }
  return open;
}

/** A right click on the pages of a document opens the panel, but on a field, a link or a box of the viewer's. */
export function pdfPanel(): void {
  const pages = document.getElementById('pages')!;
  const open = toolPanel(document, document.body, {
    pages: () => !pages.hidden,
    picked: () => !!document.querySelector('#pages .layer.sel > *'),
    turns: () => true,
  });
  document.getElementById('main')!.addEventListener('contextmenu', (event) => {
    const target = event.target as Element;
    if (event.defaultPrevented || pages.hidden) return;
    if (target.closest('a, input, textarea, select, [contenteditable]:not([contenteditable=false]), .ui')) return;
    event.preventDefault();
    open(event.clientX, event.clientY, event.buttons !== 0);
  });
}
