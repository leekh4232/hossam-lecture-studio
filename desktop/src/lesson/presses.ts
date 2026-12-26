// A press on what is made anew while it is held, as the buttons of a panel are
// when the field typed in is left by that very press (edits.ts `fill`), or as
// a file is read again: the browser gives no click for it, as what was pressed
// is gone by the time it is let go of.

/** What is pressed; `data-key` tells those that would be mistaken for another. */
const PRESSED = 'button, input, select, textarea, [data-key]';

let press: { el: HTMLElement; labelled: boolean; at: number; among: number; box: DOMRect } | null = null;

/** Has what is pressed now give no click to what takes its place, which is of something else from here on: another scene, or a file read anew. */
export const forgetPress = () => void (press = null);

/** Gives what took the place of what is pressed on `page` its click. */
export function keepPresses(page: Document): void {
  const alike = (el: HTMLElement) => [...page.querySelectorAll<HTMLElement>(PRESSED)].filter(({ dataset }) => dataset.key === el.dataset.key);

  // by the mouse, as a touch leaves the field only after its pointer is up
  page.addEventListener(
    'mousedown',
    ({ button, target }) => {
      const label = (target as Element).closest('label');
      const el = (label?.control ?? (target as Element).closest<HTMLElement>(PRESSED)) as HTMLElement | null;
      press = null;
      if (button || !el) return;
      const all = alike(el);
      press = { el, labelled: label !== null, at: all.indexOf(el), among: all.length, box: (label ?? el).getBoundingClientRect() };
    },
    true,
  );
  page.addEventListener(
    'mouseup',
    ({ clientX: x, clientY: y }) => {
      const held = press;
      press = null;
      // one that is still there has a click of its own
      if (!held || held.el.isConnected) return;
      const { left, top, right, bottom } = held.box;
      const all = alike(held.el);
      // with one more or less of them, the one in its place may be another
      if (x < left || x > right || y < top || y > bottom || all.length !== held.among) return;
      const el = all[held.at];
      (held.labelled ? el.closest('label')! : el).click();
    },
    true,
  );
}
