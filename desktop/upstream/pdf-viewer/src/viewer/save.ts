// Saving (mockup S18–S20, S24): over the file the document came from, as
// another file (다른 이름으로 저장), the passwords the next save puts on (암호와
// 권한), and what to do with changes when the document gives way to another.
// The worker saves a copy of the document and the viewer writes it; once
// written, the worker takes it as the file, so the history counts from it and
// the document goes by that file (DESIGN 「저장 흐름」). File pickers and
// permission requests open before the slow save, while the press that asked
// for them still lets them.
import { fingerprint } from '../shared/kept.ts';
import { andMark, objectMark } from '../shared/korean.ts';
import type { Appended, FileLock, Grant, Lock, Locks, Security, Unsaved } from '../shared/protocol.ts';
import type { Settings } from '../shared/settings.ts';
import { sourceKind } from '../shared/source.ts';
import type { Permissions } from './access.ts';
import { choice, closeSheet, errorLine, formRow, icon, isOn, PDF_TYPES, recheck, sayError, showSheet, showToast, textBox, toggle } from './dom.ts';
import type { Edits } from './edits.ts';
import type { PdfWorker } from './worker-client.ts';

/** The document's file: where a save in place goes. */
export type Target = {
  name: string;
  /** The file to write to; null until there is one. */
  handle: FileSystemFileHandle | null;
  /** The address it was opened from. */
  url: string | null;
  /** The size of its file in bytes. */
  size: number;
  /** The fingerprint of its file, as it was opened or last saved. */
  id: string;
};

/** What a save the document now goes by did. `inPlace`: it wrote over the document's own file; `refs`: the object numbers of the pages it wrote. */
export type Saved = Target & { lock: FileLock; inPlace: boolean; refs: number[] };

/** What a save made, to be written, and the object numbers of its pages. */
type Made<T = Uint8Array<ArrayBuffer>> = { bytes: T; refs: number[] };

/** The numbers a system gives a write that failed (PC판): the file or its folder is not there, the disk is full, the file may not be written, another program holds it. */
type Failures = { gone: number[]; full: number[]; denied: number[]; held: number[] };
const ON_MAC: Failures = { gone: [2], full: [28, 69], denied: [1, 13, 30], held: [] };
const ON_WINDOWS: Failures = { gone: [2, 3], full: [39, 112], denied: [5, 19], held: [32, 33] };
/** Why a write in the app failed, as its error says it. */
const failed = (why: unknown, mac = navigator.userAgent.includes('Mac')): keyof Failures | undefined => {
  if (/read-only/.test(String(why))) return 'denied';
  const code = Number(/os error (\d+)/.exec(String(why))?.[1]);
  const failures = mac ? ON_MAC : ON_WINDOWS;
  return (Object.keys(failures) as (keyof Failures)[]).find((each) => failures[each].includes(code));
};
const REASONS = { gone: '파일이 있던 폴더가 없습니다. ', full: '디스크에 남은 자리가 모자랍니다. ', denied: '읽기 전용이거나 쓸 권한이 없습니다. ', held: '다른 프로그램이 이 파일을 쓰고 있습니다. ' };

/** PC판: a write that failed leaves the file and the changes as they were, and says why and where a copy can go. */
export function cannotWrite(name: string, why: unknown, mac?: boolean): string {
  const reason = failed(why, mac);
  return `「${name}」에 쓰지 못했습니다. ${reason ? REASONS[reason] : ''}변경은 그대로 있습니다. 「다른 이름으로 저장」으로 다른 곳에 저장할 수 있습니다`;
}

/** Where the file of `handle` is, which the handles of the app tell (PC판). */
export const pathOf = (handle?: FileSystemFileHandle | null) => (handle as { path?: string } | null | undefined)?.path;

/** What only what changed is written to when its file is not there any more. */
const GONE = 'gone';
/** What a write in the app fails with when the file is not what it was (PC판, files.rs). */
const CHANGED = 'changed';
/** What the worker gives in place of a save that would break the digital signature of the file it goes over (PC판). */
const SIGNED = 'signed';
/** What a file is after a write in the app: its fingerprint and size. */
type Written = { id: string; size: number };
/** The writer of the app's handles, which tells it once closed (PC판, src/platform/files.ts). */
type AppWritable = FileSystemWritableFileStream & { written?: Written };

/** What 다른 이름으로 저장 was filled with, kept while 암호와 권한 opens from it. */
type AsForm = { name: string; place: Settings['saveTo']; flatten: boolean };

/** The copy 파일 크기 줄이기 made, which 다른 이름으로 저장 writes as it is: its bytes, and what the sheet says of it. */
export type Smaller = { bytes: Uint8Array<ArrayBuffer>; text: string };

/** What a new lock grants first (S24): printing at high resolution, notes and forms. */
const FIRST_GRANTS: Grant[] = ['print', 'print-hq', 'annotate', 'form'];
/** What each choice of 인쇄 grants. */
const PRINTS: Record<string, Grant[]> = { hq: ['print', 'print-hq'], low: ['print'], no: [] };
/** The switches of 허용할 기능, in the mockup's order; printing has its own list. */
const SWITCHES: [Grant, string][] = [
  ['copy', '글·그림 복사'],
  ['annotate', '메모·주석 달기'],
  ['form', '양식 채우기'],
  ['assemble', '쪽 추가·삭제·회전'],
  ['edit', '내용 수정'],
];
/** What the steps of the history are called in the sheet before closing (S18), and how they are counted. */
const STEPS: [ops: string[], name: string, unit: string][] = [
  [['note', 'text'], '메모', '개'],
  [['mark'], '강조', '개'],
  [['shape'], '도형', '개'],
  [['ink'], '펜 판서', '획'],
  [['erase'], '지우개', '번'],
  [['image'], '그림', '개'],
  [['move', 'color', 'width', 'contents', 'delete', 'turn'], '고침', '번'],
  [['field', 'toggle'], '양식', '칸'],
  [['pages'], '쪽 변경', '번'],
];

export class Saver {
  private readonly worker: PdfWorker;
  private readonly edits: Edits;
  private readonly permissions: Permissions;
  private readonly target: () => Target | null;
  private readonly onSaved: (saved: Saved) => void;
  private readonly settings: () => Settings;
  /** Settles when the save being written, and those waiting for it, are done. */
  private saves: Promise<unknown> = Promise.resolve();
  /** The worker's number for the document, 0 for none. */
  private doc = 0;

  /** `target` gives the document's file; `onSaved` hears of every save the document now goes by. */
  constructor(worker: PdfWorker, edits: Edits, permissions: Permissions, target: () => Target | null, onSaved: (saved: Saved) => void, settings: () => Settings) {
    this.worker = worker;
    this.edits = edits;
    this.permissions = permissions;
    this.target = target;
    this.onSaved = onSaved;
    this.settings = settings;
  }

  show(doc: number): void {
    this.doc = doc;
  }

  /**
   * ⌘S and the 「저장」 button: writes the document over its file, or asks
   * where to when it has none it can write (S19, S20). Settles true once saved.
   */
  async save(): Promise<boolean> {
    const target = this.target();
    if (!target) return false;
    const unsaved = await this.unsaved();
    if (unsaved && !hasChanges(unsaved)) {
      showToast('저장할 변경이 없습니다');
      return false;
    }
    if (target.handle) return this.overwrite(target.handle, target.url);
    if (target.url && sourceKind(target.url) === 'file') return this.askFile(target, target.url);
    return this.saveAs();
  }

  /**
   * Runs `save`, which writes a file, once the saves before it are done: the
   * worker takes the bytes written as those of the last save it made. The app
   * does not end meanwhile without waiting for it (PC판).
   */
  alone<T>(save: () => Promise<T>): Promise<T> {
    const done = this.saves.then(save);
    const saves = done.then(
      () => {},
      () => {},
    );
    this.saves = saves;
    window.hvWriting?.(true);
    void saves.then(() => saves === this.saves && window.hvWriting?.(false));
    return done;
  }

  /** Has the buttons follow the document's history again: a save that failed may have opened it again, its steps to undo gone. */
  private async rehear(doc: number): Promise<void> {
    const history = await this.worker.request('history', doc, {}).catch(() => null);
    if (history && doc === this.doc) this.edits.set(history);
  }

  /**
   * Writes the document over `handle`, asking first to write it when the
   * browser has not let it yet, whether to break its digital signature when
   * the save would, unless `broken`, and what to do when the file is not what
   * the document was opened from, unless `anyway`.
   */
  private async overwrite(handle: FileSystemFileHandle, url: string | null, anyway = false, broken = false): Promise<boolean> {
    const { doc } = this;
    if ((await handle.queryPermission({ mode: 'readwrite' })) !== 'granted' && (await handle.requestPermission({ mode: 'readwrite' })) !== 'granted') {
      showToast(`「${handle.name}」에 쓸 수 없어 저장하지 못했습니다`);
      return false;
    }
    const saved = await this.alone(async () => {
      const target = this.target();
      if (!target || doc !== this.doc) return false;
      // only what changed cannot go after a file another program changed
      let made = await this.make(doc, null, false, { inPlace: !anyway, asks: !broken });
      if (made === SIGNED) return SIGNED;
      let written = made && (await this.write(handle, made.bytes, anyway ? undefined : target.id));
      if (written === GONE) {
        // taken away meanwhile, it is written anew, whole
        made = await this.make(doc, null, false, { asks: !broken });
        if (made === SIGNED) return SIGNED;
        written = made && (await this.write(handle, made.bytes));
      }
      if (!made || !written || typeof written === 'string') {
        await this.rehear(doc);
        return written === CHANGED && CHANGED;
      }
      return this.commit(doc, made, { name: handle.name, handle, url, inPlace: true }, written);
    });
    if (saved === SIGNED) return this.askSigned(() => this.overwrite(handle, url, anyway, true));
    return saved === CHANGED ? this.askChanged(handle, url) : saved;
  }

  /** The save writes the whole file anew, which breaks the digital signature it has: goes on with `over`, saves as another file, or does not save. */
  private askSigned(over: () => Promise<boolean>): Promise<boolean> {
    return new Promise((resolve) =>
      showSheet({
        icon: 'warn',
        title: '전자 서명이 깨집니다',
        text: '이 문서에는 전자 서명이 있습니다. 같은 파일에 저장하면 파일 전체를 새로 써서 서명이 더는 맞지 않습니다. 서명한 파일을 남기려면 다른 이름으로 저장하세요.',
        actions: [
          { label: '다른 이름으로 저장', main: true, run: () => void this.saveAs().then(resolve) },
          { label: '그대로 저장', look: 'danger', run: async () => resolve(await over()) },
          { label: '취소', run: () => resolve(false) },
        ],
      }),
    );
  }

  /** The file to write over is not what the document was opened from, or last saved to: another program changed it. */
  private askChanged(handle: FileSystemFileHandle, url: string | null): Promise<boolean> {
    return new Promise((resolve) =>
      showSheet({
        title: `「${handle.name}」의 내용이 문서를 열 때와 다릅니다`,
        text: '문서를 연 뒤에 다른 프로그램에서 이 파일을 바꿨습니다. 덮어쓰면 그 내용은 없어집니다.',
        actions: [
          { label: '덮어쓰기', look: 'danger', apart: true, run: async () => resolve(await this.overwrite(handle, url, true)) },
          { label: '취소', run: () => resolve(false) },
          { label: '다른 이름으로 저장', main: true, run: () => void this.saveAs().then(resolve) },
        ],
      }),
    );
  }

  /** A file opened by its address, which the viewer may write only once the user picks it (S19). */
  private askFile(target: Target, url: string): Promise<boolean> {
    const folder = decodeURIComponent(new URL(url).pathname).split('/').at(-2) ?? '';
    const row = Object.assign(document.createElement('div'), { className: 'lrow box' });
    const label = Object.assign(document.createElement('span'), { className: 'l' });
    label.append(Object.assign(document.createElement('b'), { textContent: target.name }), Object.assign(document.createElement('small'), { textContent: `${folder} 폴더 · ${sizeLabel(target.size)}` }));
    row.append(icon('doc'), label);
    return new Promise((resolve) =>
      showSheet({
        title: '원본 파일에 저장하려면 한 번 골라 주세요',
        text: '브라우저 보안 때문에, 주소창으로 연 파일에 쓰려면 같은 파일을 한 번 골라야 합니다. 고른 뒤로는 이 파일을 바로 저장합니다.',
        content: [row],
        actions: [
          { label: '다른 이름으로 저장', look: 'plain', apart: true, run: () => void this.saveAs().then(resolve) },
          { label: '취소', run: () => resolve(false) },
          {
            label: '파일 고르기',
            main: true,
            run: async () => {
              const handle = await window.showSaveFilePicker({ suggestedName: target.name, types: PDF_TYPES, startIn: WELL_KNOWN[folder.toLowerCase()] }).catch(() => null);
              if (!handle) return false; // the sheet stays for another try
              resolve(await this.overwrite(handle, url));
            },
          },
        ],
      }),
    );
  }

  /**
   * 다른 이름으로 저장 (S20). Settles true once the document goes by the new
   * file, or a copy it does not go by is written: a flattened one, or
   * `smaller`, whose passwords and notes stay as 파일 크기 줄이기 made them.
   */
  async saveAs(form?: AsForm, smaller?: Smaller): Promise<boolean> {
    const target = this.target();
    const doc = this.doc;
    await this.edits.settled();
    const locks = await this.worker.request('locks', doc, {}).catch(() => null);
    if (!target || !locks || doc !== this.doc) return false;
    // 「-메모」 or 「-압축」 once: a copy saved as one before keeps its name
    const mark = smaller ? '-압축' : '-메모';
    const stem = target.name.replace(/\.pdf$/i, '');
    const [nameBox, name] = textBox('text', form?.name ?? (stem.endsWith(mark) ? target.name : `${stem}${mark}.pdf`));
    const [placeBox, place] = choice(
      [
        ['downloads', '내려받기'],
        ['pick', '다른 곳 고르기…'],
      ],
      form?.place ?? this.settings().saveTo,
    );
    const [lockBox, security] = choice(lockChoices(locks), 'next');
    security.disabled = !locks.changeable || !!smaller;
    const mayFlatten = this.permissions.allows('annotate') && !smaller;
    const [notesBox, notes] = choice(
      [
        ['keep', '함께 저장'],
        ['flat', '쪽에 굳혀 저장'],
      ],
      form?.flatten && mayFlatten ? 'flat' : 'keep',
    );
    notes.disabled = !mayFlatten;
    const error = errorLine();
    const nameProblem = () => (name.value.trim() ? '' : '파일 이름을 넣어 주세요');
    recheck(error, nameProblem, name);
    const filled = (): AsForm => ({ name: name.value, place: place.value as AsForm['place'], flatten: notes.value === 'flat' });
    return new Promise((resolve) => {
      // a new lock is set in its own sheet, which comes back here
      security.addEventListener('change', () => {
        if (security.value !== 'new') return;
        closeSheet(); // without its 취소, as it comes back
        void this.secureSheet(
          () => resolve(this.saveAs(filled())),
          () => resolve(false),
        );
      });
      showSheet({
        title: smaller ? '파일 크기 줄이기' : '다른 이름으로 저장',
        text: smaller?.text,
        content: [formRow('파일 이름', nameBox), formRow('위치', placeBox), formRow('암호와 권한', lockBox), formRow('메모·판서', notesBox), error],
        actions: [
          { label: '취소', run: () => resolve(false) },
          {
            label: '저장',
            main: true,
            run: async () => {
              const { place: where, flatten } = filled();
              let file = name.value.trim();
              if (!file) {
                sayError(error, nameProblem());
                return false;
              }
              if (!/\.pdf$/i.test(file)) file += '.pdf';
              let handle: FileSystemFileHandle | null = null;
              /** Whether the file picked is the document's own. */
              let own = false;
              if (where === 'pick') {
                handle = await window.showSaveFilePicker({ suggestedName: file, types: PDF_TYPES }).catch(() => null);
                if (!handle) return false;
                file = handle.name;
                own = !!pathOf(handle) && pathOf(handle) === pathOf(target.handle);
                // the document would go on by a file that is not its own any more (PC판)
                if ((smaller || flatten) && own) {
                  sayError(error, '지금 연 문서의 파일입니다. 사본은 다른 이름으로 저장해 주세요.');
                  return false;
                }
              }
              const wanted = security.value === 'next' ? null : (security.value as Security);
              const write = (asks: boolean): Promise<boolean> => this.alone(async () => {
                const made = smaller ? { bytes: smaller.bytes, refs: [] } : await this.make(doc, wanted, flatten, { asks });
                if (made === SIGNED) return SIGNED;
                const to = made && (handle ? (await this.write(handle, made.bytes)) && { name: file, handle } : await this.download(made.bytes, file));
                if (!to) {
                  await this.rehear(doc);
                  return false;
                }
                if (!smaller && !flatten) return this.commit(doc, made, { ...to, url: null, inPlace: false });
                showToast(smaller ? `크기를 줄여 「${to.name}」에 저장했습니다` : `메모·판서를 쪽에 굳혀 「${to.name}」에 저장했습니다`);
                return true;
              }).then((saved) => (saved === SIGNED ? this.askSigned(() => write(false)) : saved));
              resolve(await write(own));
            },
          },
        ],
      });
    });
  }

  /**
   * 암호와 권한 (S24): the passwords and permissions the next save puts on,
   * which only the owner of a locked file changes. The passwords go to the
   * worker only. `then` runs when the sheet closes, as 다른 이름으로 저장
   * comes back after it; `gaveWay` in its place when another sheet or
   * document came.
   */
  async secureSheet(then?: () => void, gaveWay?: () => void): Promise<void> {
    const doc = this.doc;
    const locks = await this.worker.request('locks', doc, {}).catch(() => null);
    if (doc !== this.doc) return gaveWay?.();
    if (!locks) return then?.();
    if (!locks.changeable) {
      showToast('소유자 암호를 넣어야 암호와 권한을 바꿀 수 있습니다', { label: '소유자 암호로 풀기', run: () => this.permissions.askOwner() });
      return then?.();
    }
    const now = locks.next ?? locks.file;
    const allow = new Set(now.encrypted ? now.allow : FIRST_GRANTS);
    const [userBox, user] = textBox('password', '', '없음(누구나 열 수 있음)');
    const [ownerBox, owner] = textBox('password', '');
    const [printBox, print] = choice(
      [
        ['hq', '고품질'],
        ['low', '저해상도'],
        ['no', '안 됨'],
      ],
      !allow.has('print') ? 'no' : allow.has('print-hq') ? 'hq' : 'low',
    );
    printBox.classList.replace('inp', 'plain');
    const switches = SWITCHES.map(([grant, label]) => ({ grant, label, button: toggle(allow.has(grant), label) }));
    const group = Object.assign(document.createElement('div'), { className: 'group' });
    group.append(listRow('인쇄', printBox), ...switches.map(({ label, button }) => listRow(label, button)));
    const heading = Object.assign(document.createElement('div'), { className: 'group-h', textContent: '허용할 기능' });
    const error = errorLine();
    const problem = () => passwordProblem(user.value, owner.value);
    recheck(error, problem, user, owner);
    const next = () => (sheet.isConnected ? then : gaveWay)?.();
    const sheet = showSheet({
      gaveWay,
      title: '암호와 권한',
      content: [formRow('열기 암호', userBox), formRow('소유자 암호', ownerBox), heading, group, error],
      actions: [
        ...(now.encrypted ? [{ label: '암호 없애기', look: 'danger' as const, apart: true, run: () => this.secure('none', next) }] : []),
        { label: '취소', run: then },
        {
          label: '적용',
          main: true,
          run: async () => {
            const wrong = problem();
            if (wrong) {
              sayError(error, wrong);
              return false;
            }
            const grants = [...PRINTS[print.value], ...switches.filter(({ button }) => isOn(button)).map(({ grant }) => grant)];
            return this.secure({ user: user.value, owner: owner.value, allow: grants } satisfies Lock, next);
          },
        },
      ],
    });
  }

  private async secure(security: Security, then: () => void): Promise<boolean> {
    const doc = this.doc;
    const history = await this.worker.request('secure', doc, { security }).catch(() => null);
    if (doc !== this.doc) {
      then();
      return true;
    }
    if (!history) {
      showToast('암호와 권한을 바꾸지 못했습니다');
      return false;
    }
    this.edits.set(history);
    showToast(security === 'none' ? '저장하면 암호가 풀립니다' : '저장하면 새 암호와 권한이 걸립니다');
    then();
    return true;
  }

  /**
   * Before the document gives way to another (S18): settles true when it may
   * go, saved or let go of with `drop`, and false to keep it. `kept` is when
   * its changes were last kept in this browser, 0 for not yet. `then` is what
   * comes after, as the buttons say it, and `asking` runs before the sheet shows (PC판).
   */
  async leave(kept: number, drop: () => void, then: '닫기' | '열기' = '닫기', asking?: () => void): Promise<boolean> {
    const target = this.target();
    if (!target) return true;
    await this.saves;
    const unsaved = await this.unsaved();
    if (unsaved && !hasChanges(unsaved)) return true;
    const what = unsaved ? changesOf(unsaved.steps, unsaved.passwords) : '';
    const text =
      `${what || '고친 내용을'} 「${target.name}」에 저장할까요?` + (kept ? ` 변경은 이 컴퓨터에 임시로 보관돼 있습니다(${ago(kept, Date.now())}).` : '');
    asking?.();
    return new Promise((resolve) =>
      showSheet({
        icon: 'save',
        title: '저장하지 않은 변경이 있습니다',
        text,
        actions: [
          { label: `저장하고 ${then}`, main: true, run: async () => resolve(await this.save()) },
          {
            label: `저장하지 않고 ${then}`,
            look: 'danger',
            run: () => {
              drop();
              resolve(true);
            },
          },
          { label: '취소', run: () => resolve(false) },
        ],
      }),
    );
  }

  /**
   * What differs from the file, with what was being typed and the changes
   * still being made; null when the worker cannot tell.
   */
  private async unsaved(): Promise<Unsaved | null> {
    let unsaved: Unsaved | null;
    do {
      await this.edits.settled();
      unsaved = await this.worker.request('unsaved', this.doc, {}).catch(() => null);
    } while (this.edits.busy);
    return unsaved;
  }

  /**
   * Document `doc` saved by the worker; null, said, when it could not be.
   * `asks` is for a save over the document's own file: SIGNED when it would
   * break its signature (PC판).
   */
  private make(doc: number, security: Security | null, flatten: boolean, over: { asks: boolean }): Promise<Made | typeof SIGNED | null>;
  /** `inPlace`, for one over that file as it is: only what changed, when it can be (PC판). */
  private make(doc: number, security: null, flatten: false, over: { asks: boolean; inPlace: boolean }): Promise<Made<Uint8Array<ArrayBuffer> | Appended> | typeof SIGNED | null>;
  private async make(doc: number, security: Security | null, flatten: boolean, over: { asks: boolean; inPlace?: boolean }): Promise<Made<Uint8Array<ArrayBuffer> | Appended> | typeof SIGNED | null> {
    // asked for together, so that no change comes between them
    const [bytes, refs] = await Promise.all([this.worker.request('save', doc, { security, flatten, ...over }), this.worker.request('pageRefs', doc, {})]).catch(() => []);
    if (bytes === SIGNED) return SIGNED;
    if (bytes && refs) return { bytes, refs };
    showToast('저장하지 못했습니다');
    return null;
  }

  /**
   * Writes `bytes` to `handle`, or only what changed after the first bytes of
   * its file (PC판, DESIGN 「큰 파일」), which stays as it was until the
   * writing is done. Gives the fingerprint and size of the file it then is,
   * CHANGED when `was` is given and is not the fingerprint of what the file
   * held, GONE when there is no file for what changed to go after, or null,
   * said, when it could not be written.
   */
  private async write(handle: FileSystemFileHandle, bytes: Uint8Array<ArrayBuffer>): Promise<Written | null>;
  private async write(handle: FileSystemFileHandle, bytes: Uint8Array<ArrayBuffer> | Appended, was?: string): Promise<Written | typeof CHANGED | typeof GONE | null>;
  private async write(handle: FileSystemFileHandle, bytes: Uint8Array<ArrayBuffer> | Appended, was?: string): Promise<Written | typeof CHANGED | typeof GONE | null> {
    const whole = bytes instanceof Uint8Array;
    try {
      const file: AppWritable = await handle.createWritable({ keepExistingData: !whole, was } as FileSystemCreateWritableOptions);
      if (!whole) await file.seek(bytes.keep);
      await file.write(whole ? bytes : bytes.tail);
      await file.close();
      return file.written!;
    } catch (why) {
      if (why === CHANGED) return CHANGED;
      if (!whole && failed(why) === 'gone') return GONE;
      showToast(cannotWrite(handle.name, why));
      return null;
    }
  }

  /** Hands `bytes` to the downloads folder as `name`; the app gives the file they went to, named otherwise when there was one (PC판), a browser does not tell. */
  private async download(bytes: Uint8Array<ArrayBuffer>, name: string): Promise<Pick<Target, 'name' | 'handle'> | null> {
    if (!window.saveDownload) return download(bytes, name) ? { name, handle: null } : null;
    const handle = await window.saveDownload(bytes, name).catch(() => null);
    if (!handle) showToast('내려받기 폴더에 저장하지 못했습니다. 변경은 그대로 있습니다');
    return handle && { name: handle.name, handle };
  }

  /**
   * Has the worker take the bytes just written as the file of document `doc`;
   * they are handed over, so nothing uses them after. `written` is what the
   * file is, when the app tells (PC판).
   */
  private async commit(doc: number, { bytes, refs }: Made<Uint8Array<ArrayBuffer> | Appended>, where: Omit<Saved, 'lock' | 'id' | 'size' | 'refs'>, written?: Written): Promise<boolean> {
    const data = bytes instanceof Uint8Array ? bytes : bytes.tail;
    const { id, size } = written ?? { id: await fingerprint(data), size: data.byteLength }; // before they are handed over
    const committed = await this.worker.request('commit', doc, { data: data.buffer }, [data.buffer]).catch(() => null);
    if (doc !== this.doc) return false;
    if (!committed) {
      showToast(`「${where.name}」에 저장했지만 이 문서에 이어서 저장할 수 없습니다. 파일을 다시 열어 주세요`);
      return false;
    }
    this.edits.set(committed.history);
    this.onSaved({ ...where, size, lock: committed.lock, id, refs });
    showToast(`「${where.name}」에 저장했습니다${committed.left ? '. 파일 전체를 새로 쓰지 못해, 지우거나 바꾸기 전의 내용이 파일 안에 남아 있습니다' : ''}`);
    return true;
  }
}

/** Folders the save picker can start in, by the name of the folder a file was opened from. */
const WELL_KNOWN: Record<string, 'desktop' | 'documents' | 'downloads' | undefined> = { desktop: 'desktop', documents: 'documents', downloads: 'downloads' };

/**
 * The choices of 「암호와 권한」 in 다른 이름으로 저장 (DESIGN 「암호가 걸린 파일을
 * 다시 저장할 때」). The first does what the next save would do anyway: keep
 * the file's passwords, or put on those set with 암호와 권한. Only the owner of
 * a locked file gets the others.
 */
export function lockChoices({ file, next, changeable }: Locks): [value: string, label: string][] {
  const choices: [string, string][] = [['next', next ? (next.encrypted ? '정한 새 암호 걸기' : '암호 없애기') : '원래대로 유지']];
  if (!changeable) return choices;
  if (next) choices.push(['keep', '원래대로 유지']);
  choices.push(['new', '새 암호 걸기…']);
  if (file.encrypted && (!next || next.encrypted)) choices.push(['none', '암호 없애기']);
  return choices;
}

/** Whether `unsaved` leaves something to save. */
const hasChanges = ({ steps, passwords }: Unsaved) => steps === null || steps.length > 0 || passwords;

/**
 * Why passwords cannot be put on, '' when they can: an empty owner password
 * would let anyone lift the limits, the same one as the open password too, and
 * a comma ends a save option (DESIGN 「암호 설정」).
 */
function passwordProblem(user: string, owner: string): string {
  if (!owner) return '소유자 암호를 넣어 주세요';
  if (user === owner) return '열기 암호와 소유자 암호는 달라야 합니다';
  if (`${user}${owner}`.includes(',')) return '암호에는 쉼표(,)를 쓸 수 없습니다';
  return '';
}

/**
 * What the steps since the last save did, with the particle that makes it the
 * object of 「저장할까요」: 「메모 2개와 펜 판서 5획을」. Empty when they are
 * not known, as after an undo past the save.
 */
export function changesOf(steps: string[] | null, passwords: boolean): string {
  if (!steps) return '';
  const parts = STEPS.flatMap(([ops, name, unit]) => {
    const count = steps.filter((step) => ops.includes(step.split(' ')[0])).length;
    return count ? [`${name} ${count}${unit}`] : [];
  });
  if (passwords) parts.push('암호 변경');
  if (!parts.length) return '';
  const last = parts.pop()!;
  const before = parts.length ? `${parts.join(', ')}${andMark(parts.at(-1)!)} ` : '';
  return `${before}${last}${objectMark(last)}`;
}

/** How long ago `time` was, as the sheets say it: 방금, 3분 전, 2시간 전, 2일 전. */
export function ago(time: number, now: number): string {
  const minutes = Math.floor((now - time) / 60_000);
  if (minutes < 1) return '방금';
  if (minutes < 60) return `${minutes}분 전`;
  const hours = Math.floor(minutes / 60);
  return hours < 24 ? `${hours}시간 전` : `${Math.floor(hours / 24)}일 전`;
}

/** A file size as the sheets show it: 820KB, 2.4MB. */
export function sizeLabel(bytes: number): string {
  if (bytes < 1_000_000) return `${Math.max(1, Math.round(bytes / 1000))}KB`;
  return `${(bytes / 1_000_000).toFixed(1)}MB`;
}

/** A row of a group in a sheet: its name, then what sets it. */
function listRow(label: string, control: HTMLElement): HTMLElement {
  const row = Object.assign(document.createElement('div'), { className: 'lrow' });
  row.append(Object.assign(document.createElement('span'), { className: 'l', textContent: label }), control);
  control.querySelector('select')?.setAttribute('aria-label', label);
  return row;
}

/** Hands `bytes` to the browser as a download named `name`, into its downloads folder. */
function download(bytes: Uint8Array<ArrayBuffer>, name: string): true {
  const url = URL.createObjectURL(new Blob([bytes], { type: 'application/pdf' }));
  Object.assign(document.createElement('a'), { href: url, download: name }).click();
  // a while later: taken back at once, the download may not start
  setTimeout(() => URL.revokeObjectURL(url), 60_000);
  return true;
}
