// What src-tauri/src/places.js puts on its page: the places of a text or of
// the pictures in a page's DOM, and one of them followed.
import type { Rect } from '../upstream/pdf-viewer/src/shared/protocol.ts';

/** A text, or the pictures when there is none. */
type Sought = { text?: string };

declare global {
  interface Window {
    __hvPlaces?: {
      list(root: Element, sought: Sought, scale: number, view: Rect): { around: string; shown: boolean }[];
      hold(root: () => Element, sought: Sought & { nth: number }, scale: () => number): { rects(): Rect[] | null; element(): Element | null };
    };
  }
}
