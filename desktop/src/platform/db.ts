// In place of the extension's IndexedDB module (upstream shared/db.ts, which
// the build swaps for this file): the same read and write, kept by the app in
// its data folder, so every window of the app sees the same recent documents,
// signatures, kept changes, bookmarks and settings (ARCHITECTURE 「저장소」).
// What the viewer asks of a store is only get, getAll, put and delete, which
// this file does with the app's store commands. A recent document is kept by
// the path of its file instead of its handle; changes kept go to files of
// their own, as they are as big as the document.
import { invoke } from '@tauri-apps/api/core';
import { handleOf, headers } from './files.ts';
import { shell } from './shell.ts';

type Store = 'recent' | 'signatures' | 'drafts' | 'bookmarks' | 'settings' | 'app';
type Value = Record<string, unknown> & { id: string };

/** A recent document as the app keeps it, by the path of its file, and as the viewer reads it, with a handle. */
const recentIn = ({ handle, ...entry }: Value) => ({ ...entry, path: (handle as { path?: string } | undefined)?.path });
const recentOut = (entry: Value) => (typeof entry.path === 'string' ? { ...entry, handle: handleOf(entry.path) } : entry);

/** Puts the viewer's recent entry for the document it shows, whose file the window's page then knows (as after 다른 이름으로 저장). */
async function putRecent(entry: Value) {
  await invoke<void>('store_put', { name: 'recent', value: entry });
  if (typeof entry.path === 'string') shell.moved(window, entry.path);
}

/** What is kept of changes beside their bytes. */
type KeptInfo = { id: string; name: string; keptAt: number; size: number; pages?: unknown; path?: string; passed?: string[] };

async function draftOf(id: string) {
  const info = await invoke<KeptInfo | null>('kept_info', { id });
  return info ? { ...info, id, data: await invoke<ArrayBuffer>('kept_get', { id }) } : undefined;
}

/** What is known of the changes goes after their bytes, as a header has no room for the pages of a long document; without bytes those kept stay. */
async function keepDraft({ id, data, ...record }: Value) {
  if (data) await invoke<void>('kept_put', new Uint8Array(data as ArrayBuffer), headers({ id }));
  await invoke<void>('kept_record', { id, record });
}

/** The four requests of a store, each a command. */
const commands = {
  get: (name: Store, id: string) =>
    name === 'drafts' ? draftOf(id) : invoke<Value | null>('store_get', { name, id }).then((v) => (v && name === 'recent' ? recentOut(v) : (v ?? undefined))),
  // the kept changes without their bytes: the viewer only lists them
  getAll: (name: Store) =>
    name === 'drafts' ? invoke<Value[]>('kept_list') : invoke<Value[]>('store_all', { name }).then((all) => (name === 'recent' ? all.map(recentOut) : all)),
  put: (name: Store, value: Value) => (name === 'drafts' ? keepDraft(value) : name === 'recent' ? putRecent(recentIn(value)) : invoke<void>('store_put', { name, value })),
  delete: (name: Store, id: string) => (name === 'drafts' ? invoke<void>('kept_delete', { id }) : invoke<void>('store_delete', { name, id })),
};

/** An IDBRequest as far as the viewer uses one: its result, and onsuccess when it is there. */
class Request<T> {
  result!: T;
  error: unknown = null;
  onsuccess: (() => void) | null = null;
  onerror: (() => void) | null = null;
}

/** A store whose requests each start a command, handed to `track` to be waited for. */
function store(name: Store, track: (done: Promise<unknown>) => void): IDBObjectStore {
  const request = <T,>(run: () => Promise<T>) => {
    const asked = new Request<T>();
    track(
      run().then(
        (result) => {
          asked.result = result;
          asked.onsuccess?.();
        },
        (error) => {
          asked.error = error;
          asked.onerror?.();
          throw error;
        },
      ),
    );
    return asked;
  };
  return {
    get: (id: string) => request(() => commands.get(name, id)),
    getAll: () => request(() => commands.getAll(name)),
    put: (value: Value) => request(() => commands.put(name, value)),
    delete: (id: string) => request(() => commands.delete(name, id)),
  } as unknown as IDBObjectStore;
}

/** The answer to what `ask` asks of store `name`. */
export async function read<T>(name: Store, ask: (store: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  let done: Promise<unknown> = Promise.resolve();
  const request = ask(store(name, (asked) => (done = asked)));
  await done;
  return request.result;
}

/** Settles when what `change` does to store `name` is written, with what its requests' onsuccess do too. */
export async function write(name: Store, change: (store: IDBObjectStore) => void): Promise<void> {
  const pending: Promise<unknown>[] = [];
  change(store(name, (asked) => pending.push(asked)));
  // a request made in an onsuccess joins the list before the one it came from settles
  for (let i = 0; i < pending.length; i++) await pending[i];
}
