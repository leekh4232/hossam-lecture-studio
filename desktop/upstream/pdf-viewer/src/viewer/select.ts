// Text selection on the pages. A drag selects the text between its ends, a
// double click a word and a triple click a line; ⌘C copies it. The pages have
// no text in the DOM, so every move asks the worker what text lies between
// the two points, at most one request at a time.
import type { Point, Rect, SelectMode, Selection } from '../shared/protocol.ts';
import type { PageView } from './pages.ts';
import type { PdfWorker } from './worker-client.ts';

export class TextSelection {
  private readonly view: PageView;
  private readonly worker: PdfWorker;
  /** The page the selection is on, -1 for none. */
  private page = -1;
  private from: Point = [0, 0];
  private to: Point = [0, 0];
  private mode: SelectMode = 'chars';
  private dragging = false;
  /** Whether the drag went anywhere since the press. */
  private moved = false;
  /** Bumped by every new selection, so a late answer about an older one is dropped. */
  private serial = 0;
  /** Settles once the worker answered about where the drag is now; null while nothing is asked. */
  private asking: Promise<void> | null = null;
  private askAgain = false;
  /** The layer the selection is drawn in. */
  private marks: HTMLElement | null = null;
  private rects: Rect[] = [];
  private text = '';
  private readonly onChange: () => void;
  private readonly onCut: (page: number, selected: Promise<Selection>, mode: SelectMode) => void;
  /** The document the selection is in. */
  private doc = 0;

  /**
   * `mayCopy` answers whether the document lets its text be copied, and says
   * why not when it does not; `onChange` hears of every change of the selection,
   * and `onCut` of what a drag, a double or a triple click selected that was
   * taken away before the worker answered about it.
   */
  constructor(view: PageView, worker: PdfWorker, scroller: HTMLElement, mayCopy: () => boolean, onChange: () => void, onCut: (page: number, selected: Promise<Selection>, mode: SelectMode) => void) {
    this.view = view;
    this.worker = worker;
    this.onChange = onChange;
    this.onCut = onCut;
    // Mouse events, not pointer events: only mousedown counts the clicks of a double or triple click.
    scroller.addEventListener('mousedown', (event) => this.start(event));
    const move = (event: MouseEvent) => {
      if (!this.dragging) return;
      this.moved = true;
      this.to = view.pointOn(this.page, event.clientX, event.clientY);
      void this.ask();
    };
    addEventListener('mousemove', move);
    addEventListener('mouseup', async (event) => {
      if (!this.dragging) return;
      if (this.moved) move(event);
      this.dragging = false;
      // a quick drag ends before the worker answered about its end
      this.ending = true;
      const { serial } = this;
      await this.asking;
      if (serial !== this.serial) return;
      this.ending = false;
      onChange();
    });
    scroller.addEventListener('keydown', (event) => {
      if (event.key !== 'Escape') return;
      // taking a selection away takes the press, so it does not also leave the mode (단축키)
      if (this.rects.length) event.preventDefault();
      this.ending = false;
      this.clear();
    });
    document.addEventListener('copy', (event) => {
      // text chosen in a text box is copied by the browser as usual
      if (!this.text || document.activeElement?.matches('input, textarea')) return;
      event.preventDefault();
      if (mayCopy()) event.clipboardData?.setData('text/plain', this.text);
    });
  }

  /** Whether the mouse is up and the text up to there not told yet. */
  private ending = false;

  /** Where the selected text is, the text, and what it was grown to, once the mouse is up; null for none. */
  get current(): { page: number; rects: Rect[]; text: string; mode: SelectMode } | null {
    return this.dragging || this.ending || !this.rects.length ? null : { page: this.page, rects: this.rects, text: this.text, mode: this.mode };
  }

  /** Takes away what was selected while the worker has not answered about it, which `onCut` then hears of. */
  cut(): void {
    if (this.ending) this.clear();
  }

  clear(): void {
    const { page, from, to, mode, doc } = this;
    if (this.ending && (this.moved || mode !== 'chars') && doc === this.view.doc) this.onCut(page, this.worker.request('select', doc, { page, from, to, mode }), mode);
    this.serial++;
    this.page = -1;
    this.dragging = this.ending = this.moved = false;
    this.marks?.replaceChildren();
    this.marks = null;
    this.rects = [];
    this.text = '';
    this.onChange();
  }

  private start(event: MouseEvent): void {
    if (event.button !== 0) return;
    const target = event.target as Element;
    if (target.closest('a, .ui')) return; // a link is followed, and the viewer's own boxes on a page take their clicks
    if (event.detail >= 3 && !this.moved) this.ending = false; // the word of a double click is part of the line of a triple one
    this.clear();
    const page = this.view.pageOf(target);
    if (page < 0) return;
    this.page = page;
    this.doc = this.view.doc;
    this.from = this.to = this.view.pointOn(page, event.clientX, event.clientY);
    this.mode = event.detail >= 3 ? 'lines' : event.detail === 2 ? 'words' : 'chars';
    this.dragging = true;
    if (this.mode !== 'chars') void this.ask();
  }

  private ask(): Promise<void> {
    this.askAgain = true;
    return (this.asking ??= this.answer().finally(() => (this.asking = null)));
  }

  private async answer(): Promise<void> {
    while (this.askAgain && this.page >= 0) {
      this.askAgain = false;
      const { serial, page } = this;
      try {
        const selection = await this.worker.request('select', this.view.doc, { page, from: this.from, to: this.to, mode: this.mode });
        if (serial === this.serial) this.draw(selection);
      } catch {
        // the document was replaced, and the selection with it
      }
    }
  }

  private draw({ rects, text }: Selection): void {
    this.marks ??= this.view.layer(this.page, 'sel');
    this.marks.replaceChildren();
    for (const rect of rects) this.view.mark(this.page, 'sel', rect);
    this.rects = rects;
    this.text = text;
    this.onChange();
  }
}
