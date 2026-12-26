// What the screens that change a file of a lecture do alike (docs/LESSON.md
// 「장면 편집」, docs/DRAFT.md 「고침과 부탁」): the values it had, each checked at
// once as it would be from the file (Opened.revise) and written only by
// 「저장」, the questions before one is lost, and a panel of fields that is made
// anew with each change while what is being typed goes on.
import { invoke } from '@tauri-apps/api/core';
import { message } from '@tauri-apps/plugin-dialog';
import { isComposing } from '../../upstream/pdf-viewer/src/shared/composing.ts';
import { Past, written } from './edit.ts';
import type { Opened } from './load.ts';

/** An element with `props` and `children`. */
export const make = <K extends keyof HTMLElementTagNameMap>(tag: K, props: Partial<HTMLElementTagNameMap[K]> = {}, ...children: (Node | string)[]): HTMLElementTagNameMap[K] => {
  const el = Object.assign(document.createElement(tag), props);
  el.append(...children);
  return el;
};
/** A button of a panel, which `data-key` names. */
export const button = (textContent: string, act: () => void, disabled = false) => {
  const el = make('button', { type: 'button', textContent, disabled });
  el.dataset.key = textContent;
  el.addEventListener('click', act);
  return el;
};

/** Asks the user in a box of the page, `answers` left to right, the last for leaving it; which was picked. */
export function choose(title: string, text: string, answers: string[]): Promise<number> {
  return new Promise((resolve) => {
    // .sheet: what the window looks for as it closes (src/shell/main.ts)
    const dialog = make('dialog', { className: 'sheet' }, make('h3', { textContent: title }), make('p', { textContent: text }));
    const done = (at: number) => {
      dialog.remove();
      resolve(at);
    };
    dialog.append(make('div', { className: 'acts' }, ...answers.map((answer, i) => button(answer, () => done(i)))));
    dialog.addEventListener('cancel', () => done(answers.length - 1));
    document.body.append(dialog);
    dialog.showModal();
  });
}
/** Puts `text` on the clipboard, and tells on `button` that it did. */
export async function copy(button: HTMLButtonElement, text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text);
  } catch {
    return void message(text, { title: '복사하지 못했습니다. 이 글을 직접 옮기세요', kind: 'warning' });
  }
  const label = button.textContent;
  Object.assign(button, { textContent: '복사했습니다', disabled: true });
  setTimeout(() => Object.assign(button, { textContent: label, disabled: false }), 1500);
}
/** When `at` was, in milliseconds since 1970, as the user is told it. */
export const timeOf = (at: number) => new Date(at).toLocaleString('ko-KR', { dateStyle: 'medium', timeStyle: 'short' });
/** A list of `lines`, as text alone. */
export const listOf = (className: string, lines: string[]) => make('ul', { className }, ...lines.map((textContent) => make('li', { textContent })));

/**
 * Puts `nodes` in `panel` but for `again`, one of them or in one, in whose
 * place `held` stays: taken out of the page even for a moment, it would lose
 * the letter being composed in it and where its cursor is. False when the two
 * do not lie alike, with nothing done.
 */
export function putAround(panel: Element, nodes: Element, held: Element, again: Element): boolean {
  const pathOf = (el: Element, top: Element) => {
    const path = [];
    for (let at = el; at !== top; at = at.parentElement!) path.unshift(at);
    return path;
  };
  const [was, now] = [pathOf(held, panel), pathOf(again, nodes)];
  if (was.length !== now.length || was.some(({ tagName }, i) => tagName !== now[i].tagName)) return false;
  was.forEach((el, i) => {
    for (const other of [...el.parentNode!.childNodes]) if (other !== el) other.remove();
    const all = [...now[i].parentNode!.childNodes];
    const at = all.indexOf(now[i]);
    el.before(...all.slice(0, at));
    el.after(...all.slice(at + 1));
    el.className = now[i].className;
  });
  return true;
}

/** What a screen gives what changes its file. */
export type EditsHost = {
  opened: Opened;
  /** Whether there is anything not saved. */
  changed(dirty: boolean): void;
  /** Opens the file at `path` in place of this one, or anew. */
  goTo(path: string): void;
};

export abstract class Edits<Host extends EditsHost> {
  protected readonly host: Host;
  protected readonly panel: HTMLElement;
  protected past: Past;
  protected notice = '';
  /** The check going on, of the last change. */
  protected checking: Promise<void> | null = null;
  /** What the user calls the file. */
  protected readonly called: string = '강의 파일';
  private showing = false;
  /** The field the focus goes to while the one left is taken. */
  private next: Element | null = null;
  /** What each field had, and what takes what is typed in it. */
  private readonly takes = new WeakMap<Element, { was: string; take: (now: string) => void }>();
  /** Settles when the save going on, and those waiting for it, are done. */
  private saving: Promise<unknown> = Promise.resolve();

  constructor(host: Host, panel: HTMLElement) {
    this.host = host;
    this.panel = panel;
    this.past = new Past(host.opened.value);
    panel.addEventListener('input', () => this.typed(true));
  }

  /** Shows the panel as things are now (`fill`). */
  protected abstract render(): void;
  /** Why the file is not written as it is now. */
  protected refuses(): string | null {
    return null;
  }

  get dirty(): boolean {
    return this.past.dirty;
  }

  /** Saves what was changed, once the saves before it are done; false when the file is not what the editor has. */
  save(): Promise<boolean> {
    const done = this.saving.then(() => this.write());
    this.saving = done.catch(() => {});
    return done;
  }

  private async write(): Promise<boolean> {
    await this.settle();
    if (!this.dirty) return true;
    const why = this.refuses();
    if (why) return this.tell(why);
    const { opened } = this.host;
    const { value } = this.past;
    const write = (force: boolean, to?: string) => invoke<{ state: 'saved' | 'changed' | 'denied'; stamp: string }>('lesson_save', { path: opened.path, to, stamp: opened.stamp, text: written(value), force });
    try {
      let { state, stamp } = await write(false);
      if (state === 'changed') {
        const answer = await choose(`다른 프로그램이 이 ${this.called}을 고쳤습니다`, '덮어쓰면 그 프로그램이 고친 내용이 없어집니다. 파일을 다시 읽으면 여기서 저장하지 않은 편집이 없어집니다.', ['덮어쓰기', '파일 다시 읽기', '취소']);
        if (answer === 1) this.host.goTo(opened.path);
        if (answer) return false;
        ({ state, stamp } = await write(true));
      }
      if (state === 'denied') {
        if (!/\.lecture$/i.test(opened.path)) return this.tell('강의 폴더에 쓸 권한이 없어 저장하지 못했습니다. 권한을 바꾼 뒤 다시 저장하세요');
        const answer = await choose('이 파일에는 저장할 수 없습니다', '파일을 고칠 권한이 없습니다. 다른 이름으로 저장하면 원래 파일은 그대로 남습니다.', ['다른 이름으로 저장', '취소']);
        const to = answer ? null : await invoke<string | null>('pick_save', { name: opened.path.split(/[\\/]/).at(-1), filters: [{ name: '강의 파일', extensions: ['lecture'] }] });
        if (!to) return false;
        ({ state } = await write(false, to));
        if (state !== 'saved') return this.tell('그 자리에도 저장할 수 없습니다. 다른 폴더를 고르세요');
        if (this.past.value !== value) return this.tell('저장하는 동안 고친 것은 새 파일에 없습니다. 한 번 더 저장하세요');
        this.kept(value);
        this.host.goTo(to);
        return true;
      }
      opened.stamp = stamp;
      this.kept(value);
      this.notice = this.dirty ? '저장했습니다. 저장하는 동안 고친 것은 한 번 더 저장하세요' : '저장했습니다';
      this.render();
      return !this.dirty;
    } catch (error) {
      return this.tell(String(error));
    }
  }

  /** Takes in what is typed, and waits until the screen has it as the file would. */
  async settle(): Promise<void> {
    this.flush();
    await this.checking;
  }

  /** Lets go of what is not saved once the user says so, `asking` before they are asked; false when they stay. */
  async leave(asking = () => {}): Promise<boolean> {
    this.flush();
    if (!this.dirty) return true;
    asking();
    const answer = await choose('저장하지 않은 편집이 있습니다', '저장하지 않으면 고친 내용이 없어집니다.', ['저장', '저장 안 함', '취소']);
    return answer === 0 ? this.save() : answer === 1;
  }

  private kept(value: unknown): void {
    this.past.keep(value);
    this.host.changed(this.dirty);
  }

  protected tell(notice: string): false {
    this.notice = notice;
    this.render();
    return false;
  }

  /** Takes in what is being typed. */
  protected flush(): void {
    if (this.panel.contains(document.activeElement)) (document.activeElement as HTMLElement).blur();
  }

  /** Tells whether there is something typed that is not taken yet: it is lost with the page too, and the press that leaves it may save it or take it back. */
  private typed(on: boolean): void {
    this.host.changed(on || this.dirty);
    const can = { 되돌리기: on || this.past.can(false), 저장: on || this.dirty };
    for (const [key, is] of Object.entries(can)) this.panel.querySelector<HTMLButtonElement>(`[data-key=${key}]`)!.disabled = !is;
  }

  /** Has the file checked as it is now, and then `done` before it shows. */
  protected recheck(done: () => void): void {
    const { host, past } = this;
    this.notice = '';
    host.changed(this.dirty);
    this.checking ??= (async () => {
      let value: unknown;
      while (value !== past.value) {
        value = past.value;
        await host.opened.revise(value);
      }
    })()
      .catch((error) => void (this.notice = String(error)))
      .then(() => {
        this.checking = null;
        done();
        this.render();
      });
    this.render();
  }

  // ---------- the panel ----------

  /** A line of the panel: `label` over what is typed, taken once it is left. */
  protected field(key: string, label: string, was: string, take: (now: string) => void, props: Partial<HTMLInputElement> & { rows?: number } = {}): HTMLElement {
    const { rows, ...rest } = props;
    const el = rows ? make('textarea', { rows, value: was }) : make('input', { value: was, ...rest });
    el.dataset.key = key;
    el.dataset.was = was;
    this.takes.set(el, { was, take });
    el.addEventListener(rest.type === 'color' ? 'change' : 'focusout', (event) => {
      if (this.showing) return;
      // those of the field it stayed in place of (`fill`)
      const { was, take } = this.takes.get(el)!;
      if (el.value === was) return this.typed(false);
      this.next = (event as FocusEvent).relatedTarget as Element | null;
      take(el.value);
      this.next = null;
    });
    if (!rows) el.addEventListener('keydown', (event) => (event as KeyboardEvent).key === 'Enter' && !isComposing(event as KeyboardEvent) && el.blur());
    return make('label', {}, label, el);
  }

  /** A line of the panel: `label` over a choice of `all`, by their values. */
  protected pickOf<T extends string>(key: string, label: string, was: T, all: Record<T, string>, take: (now: T) => void): HTMLElement {
    const el = make('select', {}, ...Object.entries<string>(all).map(([value, name]) => new Option(name, value, false, value === was)));
    el.dataset.key = key;
    el.dataset.was = was;
    this.takes.set(el, { was, take: take as (now: string) => void });
    el.addEventListener('change', () => this.takes.get(el)!.take(el.value));
    return make('label', {}, label, el);
  }

  /** Puts `nodes` in the panel. What is being typed goes on, also over a check that ends. */
  protected fill(...nodes: Node[]): void {
    const { panel, takes } = this;
    const fresh = make('div', {}, ...nodes);
    const keyed = (top: Element) => [...top.querySelectorAll<HTMLInputElement>('[data-key]')];
    const held = keyed(panel).find((el) => el === document.activeElement || (el === this.next && takes.has(el)));
    // which of those of its key
    const alike = (top: Element) => keyed(top).filter((el) => el.dataset.key === held?.dataset.key);
    const again = held && alike(fresh)[alike(panel).indexOf(held)];
    const field = again && takes.get(again);
    const { scrollTop } = panel;
    this.showing = true;
    if (field && putAround(panel, fresh, held, again)) {
      // the list of a choice may be open, which goes on as it is unless there is another
      if (held.tagName === 'SELECT' && held.innerHTML !== again.innerHTML) {
        const { value } = held;
        held.replaceChildren(...again.childNodes);
        // Chromium picks the last of those put in one by one
        held.value = value;
      }
      // set only when it is another, as that moves the cursor
      if (held.value === held.dataset.was && held.value !== field.was) held.value = field.was;
      held.dataset.was = field.was;
      takes.set(held, field);
    } else {
      panel.replaceChildren(...fresh.childNodes);
      again?.focus();
      if (field) again!.value = held!.value;
    }
    this.showing = false;
    // the buttons made anew know nothing of it
    if (field && held!.value !== field.was) this.typed(true);
    panel.scrollTop = scrollTop;
  }

  abstract undo(redo: boolean): void;

  /** The buttons for all changes, and what there is to say of them. */
  protected tools(): Node[] {
    const { past, checking } = this;
    const said = this.notice || (checking ? '확인하는 중…' : this.dirty ? '저장하지 않은 편집 있음' : '');
    return [
      make('div', { className: 'row' }, button('되돌리기', () => this.undo(false), !past.can(false)), button('다시 하기', () => this.undo(true), !past.can(true)), button('저장', () => void this.save(), !this.dirty)),
      make('p', { role: 'status', textContent: said }),
    ];
  }
}
