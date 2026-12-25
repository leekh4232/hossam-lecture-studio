// What the md and the HTML viewers of a tab do alike for the window's page:
// 문서 닫기 with nothing to save, the menu bar's items for their pen,
// 확대·축소 and full screen, as the right click panel calls them too
// (window.viewerMenu), and the keys Windows keeps from the menu (platform/os.ts).
import { invoke } from '@tauri-apps/api/core';
import { DOC_FILTERS } from '../platform/files.ts';
import { windowsKey } from '../platform/os.ts';
import { shell } from '../platform/shell.ts';
import type { Ink } from './ink.ts';
import type { Bar } from './toolbar.ts';
import type { Zoom } from './zoom.ts';

/** 열기: the app's open dialog, the document picked opening as any the app is handed. */
export async function open(): Promise<void> {
  const path = await invoke<string | null>('pick_open', { filters: DOC_FILTERS });
  if (path) await invoke('open_document', { path });
}

/** 문서 닫기: nothing to save; the window's page puts its first screen in the tab or takes the tab away. */
export async function closeDoc(): Promise<boolean> {
  shell.report(window, { name: null, failed: false, dirty: false });
  return true;
}

/** Does the menu item of a key Windows keeps from the menu. */
export function menuKey(id: string): void {
  if (id === 'settings') shell.openSettings();
  else if (!shell.castKey(id)) window.hvMenu?.(id);
}

// from the page's start, also before serveMenu (md/start.ts)
document.addEventListener('keydown', (event) => {
  const id = windowsKey(event);
  if (!id) return;
  event.preventDefault();
  menuKey(id);
});

/** The menu bar's items for the document: those of every such viewer, and `more` of its own. */
export function serveMenu(ink: Ink, zoom: Zoom, bar: Bar, more: Record<string, (arg?: string) => unknown> = {}): void {
  window.viewerClose = closeDoc;
  const act: Record<string, (arg?: string) => unknown> = {
    open,
    close: closeDoc,
    undo: () => ink.undo(),
    redo: () => ink.redo(),
    clear: () => ink.clear(),
    tool: (tool) => tool && bar.pick(tool),
    fullscreen: () => void shell.setFull(!shell.full),
    ...more,
  };
  window.viewerMenu = act;
  window.hvMenu = (id) => {
    if (zoom.menu(id)) return;
    const [name, arg] = id.split(':');
    act[name]?.(arg);
  };
}
