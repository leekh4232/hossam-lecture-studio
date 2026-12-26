// What the broadcast window keeps as it is drawn again (main.ts): the picks
// of its lists, read again as the monitors and the networks change, and the
// button the keyboard is on.

export type Item = { value: string; text: string };

/** What a list read again has picked: what it had, else `first`, else its first. */
export function pickOf(items: Item[], before: string, first = ''): string {
  const has = (value: string) => items.some((item) => item.value === value);
  return [before, first].find(has) ?? items[0]?.value ?? '';
}

/** Fills `select` with `items` anew, keeping its pick; whether the pick is another now. */
export function fill(select: HTMLSelectElement, items: Item[], first = ''): boolean {
  const before = select.value;
  const same = select.options.length === items.length && items.every(({ value, text }, i) => select.options[i]!.value === value && select.options[i]!.text === text);
  // left alone, as it may be open
  if (same) return false;
  select.replaceChildren(...items.map(({ value, text }) => new Option(text, value)));
  select.value = pickOf(items, before, first);
  return select.value !== before;
}

const drawn = new WeakMap<Element, string>();

/** Draws `html` in `element` when it is another, the keyboard staying on the button it was on, told by its data. */
export function redraw(element: HTMLElement, html: string): void {
  if (drawn.get(element) === html) return;
  drawn.set(element, html);
  const on = element.contains(document.activeElement) ? (document.activeElement as HTMLElement) : null;
  const was = on && JSON.stringify(on.dataset);
  element.innerHTML = html;
  if (!was) return;
  const buttons = [...element.querySelectorAll('button')];
  // the button gone, the first of those left is nearer than the window's start
  (buttons.find((button) => JSON.stringify(button.dataset) === was) ?? buttons[0])?.focus();
}
