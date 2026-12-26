// The picture of a lecture in the page of its tab (entry.ts, src/draft/entry.ts):
// as large as its place holds it, with the pen of the md and HTML viewers
// over it, whose lines stay on their page and are never saved, the PDF
// viewer's toolbar, and what the window asks of a tab whose file is changed.
import { Ink, type Space } from '../ink/ink.ts';
import { closeDoc, serveMenu } from '../ink/page.ts';
import { Bar } from '../ink/toolbar.ts';
import { Zoom } from '../ink/zoom.ts';
import { mac } from '../platform/os.ts';
import type { Edits, EditsHost } from './edits.ts';

export class Board {
  readonly ink: Ink;
  readonly bar: Bar;
  private readonly zoom: Zoom;
  private readonly view: HTMLElement;
  private readonly sheet: HTMLElement;
  private readonly canvas: HTMLCanvasElement;
  /** The page shown, or the place of a document without pages, which a line is kept on, in the video's pixels. */
  private page = '';

  /** `canvas` of the video's size in `sheet`, in the middle of `view`. */
  constructor(view: HTMLElement, sheet: HTMLElement, canvas: HTMLCanvasElement) {
    this.view = view;
    this.sheet = sheet;
    this.canvas = canvas;
    const space: Space = {
      anchor: () => this.page,
      place: (at) => {
        const scale = canvas.width ? sheet.clientWidth / canvas.width : 1;
        return at === this.page ? { x: 0, y: 0, sx: scale, sy: scale, w: scale } : null;
      },
    };
    this.zoom = new Zoom(() => this.fit(), view);
    this.ink = new Ink(sheet, space);
    this.bar = new Bar(this.ink, this.zoom, { frame: true });
    new ResizeObserver(() => this.fit()).observe(view);
  }

  /** The picture as large as its place holds it, times the zoom. */
  fit(): void {
    const { view, sheet, zoom } = this;
    const { width, height } = this.canvas;
    // scroll bars only for a larger picture: once there, they would keep themselves there by the room they take
    view.style.overflow = zoom.level > 1 ? 'auto' : 'hidden';
    const scale = Math.min(view.offsetWidth / width, view.offsetHeight / height) * zoom.level;
    sheet.style.width = `${Math.floor(width * scale)}px`;
    sheet.style.height = `${Math.floor(height * scale)}px`;
    this.ink.draw();
  }

  /** The picture is of `page` now. */
  turn(page: string): void {
    if (this.page === page) return;
    this.page = page;
    this.ink.draw();
  }

  /** Has the menu bar do `more` here, and the window ask of what `edits` has not saved, `first` whether to leave at all. */
  serve(edits: () => (Edits<EditsHost> & { readonly on?: boolean }) | null, more: Record<string, (arg?: string) => unknown>, first: (asking?: () => void) => Promise<boolean> = async () => true): void {
    /** 실행 취소 of the typing in a field, of the changes, or of the pen. */
    const undo = (redo: boolean) => () => {
      const now = edits();
      if ((document.activeElement as HTMLElement | null)?.matches('input:not([type=range]), textarea')) document.execCommand(redo ? 'redo' : 'undo');
      else if (now && now.on !== false) now.undo(redo);
      else if (redo) this.ink.redo();
      else this.ink.undo();
    };
    const leave = async (asking?: () => void) => (await first(asking)) && ((await edits()?.leave(asking)) ?? true);
    /** 문서 닫기, asking about what is not saved first. */
    const close = async () => (await leave()) && closeDoc();
    serveMenu(this.ink, this.zoom, this.bar, { undo: undo(false), redo: undo(true), save: () => edits()?.save(), close, ...more });
    window.viewerClose = close;
    window.viewerLeave = async (asking) => ((await leave(asking)) ? async () => {} : null);
    document.addEventListener('keydown', (event) => {
      // Windows keeps these from the menu
      const menu = !mac && event.ctrlKey && !event.altKey && !event.defaultPrevented ? { s: 'save', z: event.shiftKey ? 'redo' : 'undo', y: 'redo' }[event.key.toLowerCase()] : undefined;
      if (!menu) return;
      event.preventDefault();
      window.viewerMenu![menu]();
    });
  }
}
