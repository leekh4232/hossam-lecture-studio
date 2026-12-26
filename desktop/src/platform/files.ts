// The File System Access API of Chrome, which WKWebView and WebView2 do not
// have, made of the app's file dialogs and file commands, so the viewer's
// picker, open and save code runs unchanged. The app reads and writes only the
// files the user picked (ARCHITECTURE 「파일 명령」), so a handle is only ever
// made for one of those.
import { invoke } from '@tauri-apps/api/core';
import { shell } from './shell.ts';

/** The bytes of the file at `path`, sent raw rather than as JSON. */
const readPath = (path: string) => invoke<ArrayBuffer>('read_file', { path });

/** Headers of a command whose body is raw bytes; header values are ASCII, so text goes percent-encoded. */
export const headers = (values: Record<string, string | number>) => ({
  headers: Object.fromEntries(Object.entries(values).map(([name, value]) => [name, encodeURIComponent(String(value))])),
});

const baseName = (path: string) => path.split(/[\\/]/).at(-1) ?? path;

/** The dialog filters of the picker's `types`. */
const filters = (types: FilePickerTypes = []) =>
  types.map((type) => ({ name: type.description ?? '', extensions: Object.values(type.accept).flat().map((ext) => ext.replace(/^\./, '')) }));

const aborted = () => new DOMException('The user aborted a request.', 'AbortError');

type Written = { id: string; size: number };
type PathHandle = { kind: 'file'; name: string; path: string };

/**
 * A file handle for `path`, a file the user picked. It knows how big the file
 * was when last read or written, which a write after the file checks the file
 * still is; and the fingerprint of what it last wrote after the file, which it
 * then need not read the file again for.
 */
export function handleOf(path: string): FileSystemFileHandle {
  const name = baseName(path);
  let size = -1;
  let written: Written | null = null;
  const handle = {
    kind: 'file',
    name,
    path,
    getFile: async () => {
      const data = await readPath(path);
      size = data.byteLength;
      // the bytes as they came, not a second copy out of the File: a document may be hundreds of MB
      return Object.assign(new File([data], name), { arrayBuffer: async () => data });
    },
    fingerprint: async () => written?.id ?? invoke<string>('hash_file', { path }),
    queryPermission: async () => 'granted',
    requestPermission: async () => 'granted',
    isSameEntry: async (other: Partial<PathHandle>) => other.path === path,
    /**
     * The whole file anew, or, with `keepExistingData`, the bytes written
     * after a `seek` in place of the rest of the file, the one way the viewer
     * writes into a file it keeps (save.ts writeAfter).
     */
    createWritable: async ({ keepExistingData = false } = {}) => {
      const parts: (Uint8Array | string)[] = [];
      let keep = -1;
      return {
        seek: async (position: number) => void (keep = position),
        write: async (data: Uint8Array | string) => void parts.push(data),
        truncate: async () => {},
        close: async () => {
          written = null;
          const [first] = parts;
          // the md viewer writes text; the bytes of a document are not copied
          const bytes = parts.length === 1 && typeof first !== 'string' ? first : new Uint8Array(await new Blob(parts as BlobPart[]).arrayBuffer());
          if (!keepExistingData) {
            await invoke<void>('write_file', bytes, headers({ path }));
            size = bytes.byteLength;
            return;
          }
          if (keep < 0 || size < 0) throw new DOMException('Where to write in the file is not known.', 'InvalidStateError');
          written = await invoke<Written>('write_after', bytes, headers({ path, keep, size }));
          size = written.size;
        },
      };
    },
  };
  return handle as unknown as FileSystemFileHandle;
}

/** The kinds of document the app opens (DESIGN 「범위」), as the open dialog lists them. */
export const DOC_FILTERS = [
  { name: '문서', extensions: ['pdf', 'md', 'markdown', 'ipynb', 'html', 'htm', 'lecture'] },
  { name: 'PDF', extensions: ['pdf'] },
  { name: 'Markdown · Notebook', extensions: ['md', 'markdown', 'ipynb'] },
  { name: 'HTML', extensions: ['html', 'htm'] },
  { name: '강의 파일(.lecture, lesson.json)과 초안(draft.json)', extensions: ['lecture', 'json'] },
];
/** The 「파일 열기」 of the PDF viewer opens every kind (upstream main.ts pickFile). */
window.hvDocTypes = DOC_FILTERS.map(({ name, extensions }) => ({ description: name, accept: { 'application/octet-stream': extensions.map((ext) => `.${ext}`) } }));

window.showOpenFilePicker = async (options) => {
  const path = await invoke<string | null>('pick_open', { filters: filters(options?.types) });
  if (!path) throw aborted();
  return [handleOf(path)];
};

window.showSaveFilePicker = async (options) => {
  const path = await invoke<string | null>('pick_save', { name: options?.suggestedName ?? null, folder: options?.startIn ?? null, filters: filters(options?.types) });
  // the file of another tab is not written over: each tab would keep its own changes to it
  if (!path || (await shell.inOtherTab(window, path))) throw aborted();
  return handleOf(path);
};
