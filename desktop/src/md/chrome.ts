// What the md viewer of Hossam MD Viewer has of Chrome (ARCHITECTURE 「md
// 확장의 크롬 API」), made of the app: its settings kept by the app as the
// store `md`, which every md tab and the settings page share, and its file
// reads by the app's commands. Imported before the viewer, which uses them
// from its first line.
import { invoke } from '@tauri-apps/api/core';
import { handleOf } from '../platform/files.ts';
import { shell } from '../platform/shell.ts';
import { pathOf } from './paths.ts';

type Changes = Record<string, { oldValue?: unknown; newValue?: unknown }>;
type Listener = (changes: Changes, area: string) => void;

declare global {
  interface Window {
    /** The md viewers' listeners for changed settings, kept by the window's page for all its frames. */
    hvMdListeners?: Set<Listener>;
    hvReadFileUrl?(url: string): Promise<Blob>;
    hvHandleOf?(url: string): FileSystemFileHandle;
  }
}

const listeners = (top!.hvMdListeners ??= new Set());

/** Tells every md viewer of the window, the frames gone left out. */
function tell(changes: Changes): void {
  for (const listener of [...listeners]) {
    try {
      listener(changes, 'local');
    } catch {
      listeners.delete(listener);
    }
  }
}

const kept = () => invoke<{ id: string; value: unknown }[]>('store_all', { name: 'md' });

// its side panels start closed, as the PDF viewer's, for the document to have the window's width (DESIGN 「화면 모양」)
const CLOSED: Record<string, unknown> = { leftOpen: false, rightOpen: false };

const local = {
  async get(defaults: Record<string, unknown>) {
    return { ...defaults, ...CLOSED, ...Object.fromEntries((await kept()).map(({ id, value }) => [id, value])) };
  },
  async set(values: Record<string, unknown>) {
    for (const [id, value] of Object.entries(values)) await invoke('store_put', { name: 'md', value: { id, value } });
    tell(Object.fromEntries(Object.entries(values).map(([key, newValue]) => [key, { newValue }])));
  },
  async clear() {
    const all = await kept();
    for (const { id } of all) await invoke('store_delete', { name: 'md', id });
    // without a new value the viewer takes its own default, which has them open
    tell(Object.fromEntries(all.map(({ id, value }) => [id, { oldValue: value, ...(id in CLOSED && { newValue: CLOSED[id] }) }])));
  },
};

const never = { addListener() {}, removeListener() {} };

(window as unknown as { chrome: unknown }).chrome = {
  storage: {
    local,
    onChanged: {
      addListener(listener: Listener) {
        listeners.add(listener);
        addEventListener('pagehide', () => listeners.delete(listener));
      },
    },
  },
  runtime: {
    openOptionsPage: async () => shell.openSettings('md/options.html'),
    getManifest: () => ({ version: HV_VERSION, description: 'Hossam Lecture Studio의 md · ipynb 보기' }),
  },
  // the app reads any file it opened; there are no web addresses to ask for
  extension: { isAllowedFileSchemeAccess: async () => true },
  permissions: { contains: async () => false, request: async () => false, remove: async () => false, onAdded: never, onRemoved: never },
};

declare const HV_VERSION: string;

// ---------- files ----------

const TYPES: Record<string, string> = { svg: 'image/svg+xml', png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp', avif: 'image/avif', bmp: 'image/bmp', ico: 'image/x-icon' };

const params = new URLSearchParams(location.search);
/** The document this viewer was given (?file=), whose folder its pictures are read from. */
const docUrl = params.get('file');
/** Its path as the app keeps it (?path=), which its URL does not give back on Windows (\\?\…, paths.ts). */
const docPath = params.get('path') || (docUrl && pathOf(docUrl));
/** The path of a file URL, the document's own as the app keeps it. */
const pathOfUrl = (url: string) => (url === docUrl && docPath) || pathOf(url);

window.hvReadFileUrl = async (url) => {
  // a picture on another computer (file://server/…) is not asked for: Windows would sign in there
  if (docUrl && new URL(url).host !== new URL(docUrl).host) throw new Error('다른 컴퓨터의 그림입니다');
  const path = pathOfUrl(url);
  const bytes = docUrl && url === docUrl ? await invoke<ArrayBuffer>('read_file', { path }) : await invoke<ArrayBuffer>('read_near', { doc: docPath, path });
  return new Blob([bytes], { type: TYPES[path.split('.').at(-1)?.toLowerCase() ?? ''] ?? '' });
};

window.hvHandleOf = (url) => handleOf(pathOfUrl(url));
