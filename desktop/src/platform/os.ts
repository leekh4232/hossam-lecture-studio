// Which system the app runs on, and the keys the pages take themselves there;
// no side effects, so the window's page and the frames both use it.

export const mac = navigator.userAgent.includes('Macintosh');

/** The menu items of Ctrl+O, Ctrl+W and Ctrl+, on Windows. */
const WINDOWS_KEYS = new Map([
  ['o', 'open'],
  ['w', 'close'],
  [',', 'settings'],
]);
/** The broadcast's, Ctrl+Shift+B and Ctrl+Shift+H (src/shell/broadcast.ts `castKey`). */
const WINDOWS_SHIFT_KEYS = new Map([
  ['b', 'cast'],
  ['h', 'cast-pause'],
]);

/**
 * The menu item a key press stands for that a page does itself: on Windows
 * the web view keeps the keys from the menu (확인 필요), and the viewer has no
 * key for these.
 */
export function windowsKey(event: Pick<KeyboardEvent, 'key' | 'ctrlKey' | 'altKey' | 'shiftKey' | 'defaultPrevented'>): string | null {
  if (mac || !event.ctrlKey || event.altKey || event.defaultPrevented) return null;
  return (event.shiftKey ? WINDOWS_SHIFT_KEYS : WINDOWS_KEYS).get(event.key.toLowerCase()) ?? null;
}
