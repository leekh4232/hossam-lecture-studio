// Keeps the changes not saved yet in this browser (임시 보관, DESIGN 「저장 전
// 변경의 임시 보관」): a while after the last change, and when the window is
// hidden, the worker saves a copy with the file's passwords, which goes into
// IndexedDB under the fingerprint of the file the document was opened from,
// and its place, as copies of a file each have changes of their own.
// Opening that file again offers to bring the changes back. A document with
// nothing to save has nothing kept.
import { dropDraft, fingerprint, keepDraft, passDraft, type Draft, type DraftPages, type Found } from '../shared/kept.ts';
import { showSheet, showToast, type SheetAction } from './dom.ts';
import { ago } from './save.ts';
import type { PdfWorker } from './worker-client.ts';

/** How long after the last change the document is kept, in milliseconds. */
const AFTER = 10_000;
/** How long changes that keep coming may wait to be kept (PC판). */
const LONGEST = 60_000;
/** This window, in place of the place of a file the app knows no path of. */
const WINDOW = crypto.randomUUID();

export class Keeper {
  private readonly worker: PdfWorker;
  /** Whether changes are kept at all (환경 설정 S31). */
  private readonly on: () => boolean;
  /** Settles once what is being typed is a change of the document. */
  private readonly settled: () => Promise<void>;
  /** How the document's pages, by their object numbers, go with those of its file. */
  private readonly pagesOf: (refs: number[]) => DraftPages;
  /** The worker's number for the document, 0 for none. */
  private doc = 0;
  /** The fingerprint of its file, and its name. */
  private id = '';
  private name = '';
  /** Where its file is; none when the app does not know (PC판). */
  private path: string | undefined;
  private dirty = false;
  private timer: ReturnType<typeof setTimeout> | 0 = 0;
  /** When the first change not kept yet was made, 0 for none. */
  private since = 0;
  /** What was kept of the document, by this window or by the one it was brought back from; null for nothing since it was last saved. */
  private kept: Pick<Draft, 'id' | 'keptAt'> | null = null;
  /** What is being kept or let go of (PC판). */
  private readonly working = new Set<Promise<void>>();
  /** Whether keeping it failed, which is said once. */
  private failed = false;

  constructor(worker: PdfWorker, on: () => boolean, settled: () => Promise<void>, pagesOf: (refs: number[]) => DraftPages) {
    this.worker = worker;
    this.on = on;
    this.settled = settled;
    this.pagesOf = pagesOf;
    document.addEventListener('visibilitychange', async () => {
      if (!document.hidden) return;
      await this.settled();
      if (this.timer) void this.keep();
    });
  }

  /** `kept` for a document brought back from what was kept. */
  show(doc: number, id: string, name: string, path: string | undefined, kept: Keeper['kept'] = null): void {
    this.clear();
    Object.assign(this, { doc, id, name, path, kept });
  }

  /** When the document was last kept, 0 for not since it was last saved. */
  get keptAt(): number {
    return this.kept?.keptAt ?? 0;
  }

  clear(): void {
    this.stop();
    Object.assign(this, { doc: 0, id: '', dirty: false, kept: null, failed: false, since: 0 });
  }

  /** After a save the document now goes by: what was kept for its old file goes, and later changes are kept for the new one. */
  moved(id: string, name: string, path: string | undefined): void {
    if (id !== this.id || path !== this.path) void this.forget();
    Object.assign(this, { id, name, path });
  }

  /** Hears of every new history: a document with changes is kept a while after the last one, and one without loses what was kept. */
  changed(dirty: boolean): void {
    if (!this.doc) return;
    this.dirty = dirty;
    this.stop();
    if (!dirty) {
      this.since = 0;
      void this.forget();
    } else if (this.on()) {
      this.since ||= Date.now();
      this.timer = setTimeout(() => void this.keep(), Math.max(0, Math.min(AFTER, this.since + LONGEST - Date.now())));
    }
  }

  /** Lets go of what was kept, as when the changes are thrown away. */
  async drop(): Promise<void> {
    this.stop();
    this.dirty = false; // what is being kept now goes too, once it is
    await this.forget();
    await this.idle();
  }

  /** Settles once nothing is being kept or let go of: a tab closed before leaves it half done (PC판). */
  async idle(): Promise<void> {
    while (this.working.size) await Promise.all(this.working);
  }

  /** Counts `work` as being done until it is. */
  private track(work: Promise<void>): Promise<void> {
    const done: Promise<void> = work.catch(() => {}).finally(() => this.working.delete(done));
    this.working.add(done);
    return done;
  }

  private keep(): Promise<void> {
    return this.track(this.keepNow());
  }

  private async keepNow(): Promise<void> {
    this.stop();
    this.since = 0;
    const { doc, id, name, path } = this;
    // asked for together, so that no change comes between them
    const [data, refs] = await Promise.all([this.worker.request('snapshot', doc, {}), this.worker.request('pageRefs', doc, {})]).catch(() => []);
    if (doc !== this.doc || id !== this.id) return;
    if (!data || !refs) return this.cannotKeep(); // as a document too large to be copied
    const kept = { id: `${id} ${path ? await fingerprint(new TextEncoder().encode(path)) : WINDOW}`, keptAt: Date.now() };
    try {
      await keepDraft({ ...kept, name, path, size: data.byteLength, data: data.buffer, pages: this.pagesOf(refs) });
    } catch {
      if (doc === this.doc) this.cannotKeep(); // as when the disk is full
      return;
    }
    // saved, or let go of, while it was written
    if (doc !== this.doc || id !== this.id || path !== this.path) return dropDraft(kept.id, kept.keptAt);
    // what the document was brought back from is in what was just kept
    if (this.kept && this.kept.id !== kept.id) void this.forget();
    this.kept = kept;
    // saved or undone meanwhile: what was just kept is not wanted
    if (!this.dirty) void this.forget();
  }

  private cannotKeep(): void {
    if (!this.failed) showToast('변경을 임시로 보관하지 못했습니다. 지금까지 고친 내용을 잃지 않게 문서를 저장해 주세요');
    this.failed = true;
  }

  private stop(): void {
    clearTimeout(this.timer);
    this.timer = 0;
  }

  /** Deletes what was kept for the document's file. */
  private async forget(): Promise<void> {
    const { kept } = this;
    this.kept = null;
    if (kept) await this.track(dropDraft(kept.id, kept.keptAt));
  }
}

/**
 * Asks whether to bring back the changes kept for a file being opened, a
 * sheet the mockup leaves out, in the look of S18. Settles 'restore', 'leave'
 * for the file as it is, or null for opening nothing, which keeps them. Only
 * the file's own are thrown away here (PC판); those of another copy, whose
 * place is `path`, stay for it.
 */
export function askRestore(name: string, { draft, as }: Found, path: string | undefined): Promise<'restore' | 'leave' | null> {
  const kept = `「${name}」를 고친 내용이 이 컴퓨터에 임시로 보관돼 있습니다(${ago(draft.keptAt, Date.now())}).`;
  return new Promise((resolve) => {
    const drop: SheetAction = {
      label: '버리기',
      look: 'danger',
      run: async () => {
        await dropDraft(draft.id, draft.keptAt).catch(() => {});
        resolve('leave');
      },
    };
    const cancel: SheetAction = { label: '취소', run: () => resolve(null) };
    showSheet(
      {
        own: {
          icon: 'save' as const,
          title: '저장하지 않은 변경이 남아 있습니다',
          text: `${kept} 되살릴까요?`,
          actions: [{ label: '되살리기', main: true, run: () => resolve('restore') }, drop, cancel],
        },
        changed: {
          icon: 'save' as const,
          title: '저장하지 않은 변경이 남아 있습니다',
          text: `${kept} 그 뒤에 파일이 다른 곳에서 바뀌어 이 파일에는 이어 붙일 수 없습니다. 보관된 것을 따로 열면 다른 이름으로 저장할 수 있습니다.`,
          actions: [{ label: '따로 열기', main: true, run: () => resolve('restore') }, { ...drop, apart: true }, { label: '지금 파일 열기', run: () => resolve('leave') }, cancel],
        },
        copy: {
          icon: 'save' as const,
          title: '내용이 같은 다른 파일의 변경이 남아 있습니다',
          text: `${kept} 지금 찾을 수 없는 「${draft.path}」의 것입니다. 이 파일에 되살릴까요? 어느 쪽을 골라도 보관된 것은 지워지지 않습니다.`,
          actions: [
            { label: '되살리기', main: true, run: () => resolve('restore') },
            {
              label: '되살리지 않기',
              run: async () => {
                if (path) await passDraft(draft, path).catch(() => {});
                resolve('leave');
              },
            },
            cancel,
          ],
        },
      }[as],
    );
  });
}
