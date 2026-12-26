// The scenes of a draft and their sentences, for the user to read, change and
// leave notes on (docs/DRAFT.md 「대본 확인 화면」). Each change is a new value
// of draft.json, checked at once and written as an edited lecture is
// (src/lesson/edits.ts). What a draft says comes from an AI: it is only ever
// put here as text.
import { invoke } from '@tauri-apps/api/core';
import { Past, put, putScene, scenesOf } from '../lesson/edit.ts';
import { button, Edits, listOf, make, type EditsHost } from '../lesson/edits.ts';
import { isFields } from '../lesson/lesson.ts';
import { forgetPress } from '../lesson/presses.ts';
import type { Sentence } from './draft.ts';
import type { OpenedDraft } from './load.ts';

export type ReviewHost = EditsHost & {
  opened: OpenedDraft;
  /** The draft shows scene `at` now, or was checked anew. */
  shown(at: number): void;
  /** Draws again what is marked as sentence `n` of scene `at` is said. */
  replay(at: number, n: number): void;
};

/** What each scene says, as in the file. */
const sayOf = (value: unknown, at: number): unknown[] => {
  const { say } = scenesOf(value)[at];
  return Array.isArray(say) ? say : [];
};

export class Review extends Edits<ReviewHost> {
  protected override readonly called = '초안';
  private readonly list: HTMLElement;
  /** The scene whose sentences show. */
  scene = 0;
  /** Whether only the scenes changed since the approval are listed. */
  onlyChanged = false;

  constructor(host: ReviewHost, panel: HTMLElement, list: HTMLElement) {
    super(host, panel);
    this.list = list;
  }

  /** Whether something typed is not taken yet. */
  get typing(): boolean {
    const held = document.activeElement as HTMLInputElement | null;
    return this.panel.contains(held) && held!.dataset.was !== undefined && held!.value !== held!.dataset.was;
  }

  /** The draft as it is changed here. */
  get value(): unknown {
    return this.past.value;
  }

  /** Whether anything was changed or typed since it was `was`. */
  changedSince(was: unknown): boolean {
    return this.typing || this.value !== was;
  }

  /** Takes the file as it was read anew, at the scene it stood at. */
  reread(was: string | undefined): void {
    this.past = new Past(this.host.opened.value);
    this.notice = '';
    this.show(Math.max(0, this.host.opened.draft!.scenes.findIndex(({ id }) => id === was)));
  }

  goTo(at: number): void {
    if (!this.host.opened.draft!.scenes[at]) return;
    this.flush();
    this.show(at);
  }

  private show(at: number): void {
    forgetPress();
    this.scene = at;
    this.host.shown(at);
    this.panel.scrollTop = 0;
    this.render();
  }

  undo(redo: boolean): void {
    this.flush();
    if (this.past.undo(redo)) this.recheck(() => this.host.shown(this.scene));
  }

  private set(value: unknown): void {
    this.past.set(value);
    this.recheck(() => this.host.shown(this.scene));
  }

  private setSay(say: unknown[]): void {
    this.set(putScene(this.past.value, this.scene, { say }));
  }

  private change(n: number, fields: { say?: string; text?: string; unsure?: undefined }): void {
    const say = sayOf(this.past.value, this.scene);
    const was = say[n];
    const now = put(isFields(was) ? was : { say: was }, fields);
    // one written as its words alone stays so
    this.setSay(say.with(n, !isFields(was) && now.text === undefined ? now.say : now));
  }

  render(): void {
    const { draft } = this.host.opened;
    const scene = draft!.scenes[this.scene];
    this.renderList();
    if (!scene) return this.fill(...this.tools());
    const { errors, warnings, hints } = this.host.opened.faultsOf(scene.id);
    this.fill(
      ...this.tools(),
      make('h3', { textContent: `장면 ${this.scene + 1} · ${scene.id}` }),
      ...(errors.length ? [listOf('errors', errors)] : []),
      ...(warnings.length ? [listOf('warned', warnings)] : []),
      ...(hints.length ? [make('p', { className: 'hinted', textContent: '살펴볼 것' }), listOf('hinted', hints)] : []),
      ...scene.sentences.map((sentence, n) => this.sentence(sentence, n)),
      ...(scene.sentences.length ? [] : [make('div', { className: 'row' }, button('문장 더하기', () => this.setSay(['새 문장'])))]),
      make('h3', { textContent: '이 장면에 남기는 부탁' }),
      this.field('note', 'AI가 이대로 고친 뒤 지웁니다', scene.note ?? '', (note) => this.set(putScene(this.past.value, this.scene, { note: note.trim() ? note.trim() : undefined })), { rows: 3 }),
    );
  }

  private sentence({ say, text, sources, unsure }: Sentence, n: number): HTMLElement {
    const { draft } = this.host.opened;
    const all = sayOf(this.past.value, this.scene);
    const cited = sources.flatMap((id) => draft!.sources.find((source) => source.id === id) ?? []);
    const card = make(
      'div',
      { className: 'picked' },
      this.field('say', `문장 ${n + 1} · 읽을 말`, say, (now) => this.change(n, { say: now }), { rows: 2 }),
      this.field('text', '자막과 화면에 보일 글(비우면 읽을 말과 같음)', text === say ? '' : text, (now) => this.change(n, { text: now.trim() ? now : undefined }), { rows: text === say ? 1 : 2 }),
      ...cited.map(({ title, url, read }) => {
        const about = make('p', { className: 'source' }, `근거: ${title}${read ? ` (${read}에 읽음)` : ''}`);
        // the address itself is what is pressed, seen before it is
        if (url) about.append(button(url, () => void invoke('open_source', { url }).catch((error) => void this.tell(String(error)))));
        return about;
      }),
      ...(unsure ? [make('p', { className: 'stale', textContent: `확인 필요: ${unsure}` }), make('div', { className: 'row' }, button('확인함', () => this.change(n, { unsure: undefined })))] : []),
      make('div', { className: 'row' }, ...(this.host.opened.marksOf(this.scene, n).length ? [button('판서 보기', () => {})] : []), button('아래에 문장 더하기', () => this.setSay(all.toSpliced(n + 1, 0, '새 문장'))), button('문장 지우기', () => this.setSay(all.toSpliced(n, 1)), all.length === 1)),
    );
    card.dataset.key = 'card';
    // also by the button in it, which is there for the keyboard
    card.addEventListener('click', ({ target }) => {
      const pressed = (target as Element).closest('button');
      if (!pressed || pressed.dataset.key === '판서 보기') this.host.replay(this.scene, n);
    });
    return card;
  }

  private renderList(): void {
    const { opened } = this.host;
    const { changes, lesson } = opened;
    const held = this.list.contains(document.activeElement);
    const rows = opened.draft!.scenes.flatMap(({ id, sentences, note }, at) => {
      const changed = changes?.scenes.has(id) ?? false;
      if (this.onlyChanged && !changed) return [];
      const { page, chapter } = lesson?.scenes[at] ?? {};
      const { errors, warnings, hints } = opened.faultsOf(id);
      const said = [page ? `${page}쪽` : '', changed ? '바뀜' : '', errors.length ? `오류 ${errors.length}` : '', warnings.length ? `경고 ${warnings.length}` : '', hints.length ? `살펴볼 것 ${hints.length}` : '', note ? '부탁' : ''].filter(Boolean).join(' · ');
      const row = make('button', { type: 'button' }, make('b', { textContent: `${at + 1}. ${chapter ?? id}` }), make('span', { textContent: sentences[0]?.text ?? '' }), make('small', { textContent: said }));
      row.dataset.key = `scene-${id}`;
      row.classList.toggle('wrong', errors.length > 0);
      row.classList.toggle('changed', changed);
      row.setAttribute('aria-current', String(at === this.scene));
      row.addEventListener('click', () => this.goTo(at));
      return [make('li', {}, row)];
    });
    this.list.replaceChildren(...rows);
    if (held) this.list.querySelector<HTMLElement>('[aria-current=true]')?.focus();
  }
}
