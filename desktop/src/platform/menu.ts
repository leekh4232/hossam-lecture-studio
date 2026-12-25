// The items of the menu bar for the document (src-tauri/src/menu.rs) come to
// the window as `menu` events, which the window's page hands the tab shown
// (src/shell/), and the viewer does them as its toolbar and keys do
// (window.viewerMenu, upstream main.ts). A press the page took itself is not
// done again when it reaches the menu too. The viewer tells the app the first
// key of each action of 설정 「단축키」, which the menu bar shows with the
// item of that action (src-tauri/src/menu.rs).
import { invoke } from '@tauri-apps/api/core';
import { keyName, loadSettings } from '../../upstream/pdf-viewer/src/shared/settings.ts';
import { mac, windowsKey } from './os.ts';
import { shell } from './shell.ts';

/** The key of each item that has one, as the page hears it with ⌘ or Ctrl. */
const KEYS: Record<string, string> = {
  open: 'o',
  save: 's',
  'save-as': 's',
  print: 'p',
  close: 'w',
  undo: 'z',
  redo: mac ? 'z' : 'y',
  find: 'f',
  'zoom-in': '=',
  'zoom-out': '-',
  'zoom-reset': '0',
};
/** When the page last did each key itself. */
const done: Record<string, number> = {};
const SAME_PRESS = 1000;

const keyOf = (event: KeyboardEvent) => (event.key === '+' ? '=' : event.key.toLowerCase());

// after every listener of the document
window.addEventListener('keydown', (event) => {
  if ((event.metaKey || event.ctrlKey) && event.defaultPrevented) done[keyOf(event)] = performance.now();
});

document.addEventListener('keydown', (event) => {
  const id = windowsKey(event);
  if (!id) return;
  event.preventDefault();
  if (id === 'settings') shell.openSettings();
  else if (!shell.castKey(id)) window.viewerMenu?.[id]();
});

window.hvMenu = (id) => {
  const key = KEYS[id];
  if (key && performance.now() - (done[key] ?? -Infinity) < SAME_PRESS) return;
  const [name, arg] = id.split(':');
  window.viewerMenu?.[name]?.(arg);
};

/** Tells the app the first key of each action, as the viewer starts and as it takes 환경 설정 again (upstream main.ts). */
async function showMenuKeys(): Promise<void> {
  const { shortcuts } = await loadSettings();
  const keys = Object.fromEntries(Object.entries(shortcuts).flatMap(([action, [first]]) => (first ? [[action, keyName(first)]] : [])));
  await invoke('menu_keys', { keys });
}
void showMenuKeys();
document.addEventListener('visibilitychange', () => {
  if (!document.hidden) void showMenuKeys();
});
