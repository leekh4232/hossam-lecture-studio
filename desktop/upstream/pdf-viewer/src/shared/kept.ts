// What this browser keeps for a document, found by the fingerprint of its
// file: the changes not saved yet (임시 보관) and the bookmarks (S4). Both are
// in the extension's IndexedDB only; passwords are never kept.
import { read, write } from './db.ts';

/** The SHA-256 of a file's bytes, in hex. */
export async function fingerprint(data: ArrayBuffer | Uint8Array<ArrayBuffer>): Promise<string> {
  const hash = new Uint8Array(await crypto.subtle.digest('SHA-256', data));
  return Array.from(hash, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

/**
 * The document as it was when last kept, saved with the passwords of its file
 * (DESIGN 「저장 전 변경의 임시 보관」). `id` starts with the fingerprint of the
 * file it was opened from, and ends with what tells its place, as copies of a
 * file each have changes of their own (PC판). `path` is that place, none when
 * the app does not know it or an earlier version kept it; `passed`, the places
 * of copies of the file opened without them.
 */
export type Draft = { id: string; name: string; keptAt: number; size: number; data: ArrayBuffer; pages?: DraftPages; path?: string; passed?: string[] };
/**
 * Changes kept, and how they go with the file being opened (PC판): its `own`;
 * those of its place whose file `changed` since, which it does not take; or
 * those of a `copy` of it that is not where it was, as on a drive taken out.
 */
export type Found<T = Draft> = { draft: T; as: 'own' | 'changed' | 'copy' };

/**
 * How the pages of a kept document go with those of its file, whose numbers
 * its bookmarks are kept by: for each page the one of the file it was, -1 for
 * one put in since; how many the file has; and the bookmarks of pages put in.
 */
export type DraftPages = { from: number[]; count: number; added: Bookmark[] };

/** What was kept that goes with the file with fingerprint `file` at `path`; `gone` tells whether no file is at a place. */
export async function draftOf(file: string, path: string | undefined, gone: (path: string) => Promise<boolean>): Promise<Found | undefined> {
  // PC판: the list comes without the bytes, which are read for the one alone
  for (const { draft, as } of draftsFor(await draftList(), file, path)) {
    // asked only of a copy's place, as a drive taken out may take long to answer
    if (as === 'copy' && !(await gone(draft.path!))) continue;
    const whole: Draft | undefined = await read('drafts', (store) => store.get(draft.id));
    if (whole) return { draft: whole, as };
  }
}

/** The changes of `drafts` that may go with the file `file` at `path`, those to ask about first in front. */
export function draftsFor<T extends Pick<Draft, 'id' | 'keptAt' | 'path' | 'passed'>>(drafts: T[], file: string, path?: string): Found<T>[] {
  const found = drafts.flatMap((draft): (Found<T> & { rank: number })[] => {
    const here = draft.path !== undefined && draft.path === path;
    if (!draft.id.startsWith(file)) return here ? [{ draft, as: 'changed', rank: 2 }] : [];
    if (here || !draft.path) return [{ draft, as: 'own', rank: here ? 0 : 1 }];
    return path && draft.passed?.includes(path) ? [] : [{ draft, as: 'copy', rank: 3 }];
  });
  return found.sort((a, b) => a.rank - b.rank || b.draft.keptAt - a.draft.keptAt).map(({ draft, as }) => ({ draft, as }));
}
export const draftList = (): Promise<Draft[]> => read('drafts', (store) => store.getAll());
export const keepDraft = (draft: Draft): Promise<void> => write('drafts', (store) => store.put(draft));
/** Keeps the changes of a file somewhere else, and does not ask about them again for its copy at `path` (PC판). */
export const passDraft = ({ data: _, ...draft }: Draft, path: string): Promise<void> =>
  // without the bytes, which stay as they are
  write('drafts', (store) => store.put({ ...draft, passed: [...(draft.passed ?? []), path] }));
/** Deletes what was kept at `keptAt`, not what its window kept since. */
export const dropDraft = (id: string, keptAt: number): Promise<void> =>
  write('drafts', (store) => {
    const kept: IDBRequest<Draft[]> = store.getAll(); // PC판: without the bytes, unlike get
    kept.onsuccess = () => {
      if (kept.result.some((draft) => draft.id === id && draft.keptAt === keptAt)) store.delete(id);
    };
  });

/** A bookmark: a page, counted from 0, and its name. */
export type Bookmark = { page: number; title: string };
/** `left`: when the file was written over, in whose copies they may still be wanted (PC판). */
export type Bookmarks = { id: string; name: string; marks: Bookmark[]; left?: number };
/** How many files written over keep their bookmarks. */
const LEFT = 100;

export async function bookmarksOf(id: string): Promise<Bookmark[]> {
  const kept: Bookmarks | undefined = await read('bookmarks', (store) => store.get(id));
  return kept?.marks ?? [];
}

/** The bookmarks of every file, but those written over. */
export const bookmarkList = async (): Promise<Bookmarks[]> => (await read<Bookmarks[]>('bookmarks', (store) => store.getAll())).filter(({ left }) => !left);

/** Keeps the bookmarks of a document; none deletes its entry. */
export const keepBookmarks = (id: string, name: string, marks: Bookmark[]): Promise<void> =>
  write('bookmarks', (store) => (marks.length ? store.put({ id, name, marks } satisfies Bookmarks) : store.delete(id)));

/** After the file `id` was written over: another copy of it goes by its bookmarks all the same, so the last LEFT of such files keep them (PC판). */
export const leaveBookmarks = (id: string): Promise<void> =>
  write('bookmarks', (store) => {
    const kept: IDBRequest<Bookmarks[]> = store.getAll();
    kept.onsuccess = () => {
      const own = kept.result.find((entry) => entry.id === id);
      if (!own) return;
      store.put({ ...own, left: Date.now() } satisfies Bookmarks);
      const others = kept.result.filter((entry) => entry.left && entry !== own).sort((a, b) => b.left! - a.left!);
      for (const old of others.slice(LEFT - 1)) store.delete(old.id);
    };
  });

/**
 * Keeps `marks` as the bookmarks of the file `id` in place of `was`, which
 * the store held before, together with what another window with the same file
 * changed meanwhile. Gives what the store holds then.
 */
export async function mergeBookmarks(id: string, name: string, was: Bookmark[], marks: Bookmark[]): Promise<Bookmark[]> {
  let merged = marks;
  await write('bookmarks', (store) => {
    const kept: IDBRequest<Bookmarks | undefined> = store.get(id);
    kept.onsuccess = () => {
      merged = mergeMarks(was, marks, kept.result?.marks ?? was); // an entry gone, as after a save in another window, tells nothing
      if (merged.length) store.put({ id, name, marks: merged } satisfies Bookmarks);
      else store.delete(id);
    };
  });
  return merged;
}

/** `mine` and `theirs`, each made from `was`: what either added, renamed or took away counts, and mine where both renamed. */
export function mergeMarks(was: Bookmark[], mine: Bookmark[], theirs: Bookmark[]): Bookmark[] {
  const titles = (marks: Bookmark[]) => new Map(marks.map(({ page, title }) => [page, title]));
  const [before, own, other] = [titles(was), titles(mine), titles(theirs)];
  return [
    ...mine.flatMap(({ page, title }) => {
      if (title !== before.get(page)) return [{ page, title }]; // added or renamed here
      const now = other.get(page);
      return now === undefined ? [] : [{ page, title: now }];
    }),
    ...theirs.filter(({ page }) => !own.has(page) && !before.has(page)),
  ];
}
