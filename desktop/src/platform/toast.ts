const hiding = new WeakMap<HTMLElement, ReturnType<typeof setTimeout>>();

/** Shows `text` in the page's notice `el` for a while. */
export function toast(el: HTMLElement, text: string): void {
  el.textContent = text;
  el.hidden = false;
  clearTimeout(hiding.get(el));
  hiding.set(el, setTimeout(() => (el.hidden = true), 3200));
}
