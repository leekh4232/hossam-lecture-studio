// 확대·축소 of a page that is not a PDF (DESIGN 「확대·축소」): the document
// alone, pictures and tables with the text, by the PDF viewer's levels and
// keys (⌘/Ctrl + = - 0) and its pinch (Ctrl+wheel). Each tab keeps its own
// level while it is open; nothing keeps it after.
import { clampZoom, stepZoom } from '../../upstream/pdf-viewer/src/viewer/geometry.ts';

export class Zoom {
  level = 1;
  private pinch = 1;
  private pinching = 0;
  /** When a key last zoomed: the menu item of the same key is not done again (platform/menu.ts does so for a PDF). */
  private keyed = -Infinity;
  private readonly apply: (level: number, was: number) => void;

  /** `apply` shows the document at `level`; the pinch is heard on `pinchOn`. */
  constructor(apply: (level: number, was: number) => void, pinchOn: HTMLElement) {
    this.apply = apply;
    document.addEventListener('keydown', (event) => {
      if (this.key(event)) event.preventDefault();
    });
    // one mouse wheel notch (deltaY about 100) zooms by about 1.4 times, as in the PDF viewer
    pinchOn.addEventListener('wheel', (event) => {
      if (!event.ctrlKey) return;
      event.preventDefault();
      this.pinch *= Math.exp(-Math.max(-100, Math.min(100, event.deltaY)) / 300);
      cancelAnimationFrame(this.pinching);
      this.pinching = requestAnimationFrame(() => {
        this.set(this.level * this.pinch);
        this.pinch = 1;
      });
    }, { passive: false });
  }

  set(level: number): void {
    const was = this.level;
    this.level = clampZoom(level);
    if (this.level !== was) this.apply(this.level, was);
  }

  zoomIn = () => this.set(stepZoom(this.level, 1));
  zoomOut = () => this.set(stepZoom(this.level, -1));
  reset = () => this.set(1);

  /** Does the menu bar's item `id` when it is one of 확대·축소; false when it is not. */
  menu(id: string): boolean {
    const acts: Record<string, () => void> = { 'zoom-in': this.zoomIn, 'zoom-out': this.zoomOut, 'zoom-reset': this.reset };
    const act = acts[id];
    if (!act) return false;
    if (performance.now() - this.keyed > 1000) act();
    return true;
  }

  /** Does ⌘/Ctrl + = - 0 (a key the document's own frame passed on, too); true when it was one. */
  key(event: Pick<KeyboardEvent, 'key' | 'metaKey' | 'ctrlKey' | 'altKey'>): boolean {
    if (!(event.metaKey || event.ctrlKey) || event.altKey) return false;
    if (event.key === '=' || event.key === '+') this.zoomIn();
    else if (event.key === '-') this.zoomOut();
    else if (event.key === '0') this.reset();
    else return false;
    this.keyed = performance.now();
    return true;
  }
}
