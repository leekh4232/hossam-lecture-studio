// The voice of a draft given to it a sentence at a time (docs/VOICE.md), under
// the slide of each: what reading it aloud (reader.ts) and having the computer
// say it (speaker.ts) have alike, which is all but how a sentence gets its
// voice. One listens to any of them, and the lecture is made of them.
import { invoke } from '@tauri-apps/api/core';
import { written } from '../lesson/edit.ts';
import { button, choose, make } from '../lesson/edits.ts';
import { forgetPress } from '../lesson/presses.ts';
import { AROUND, fitting } from '../platform/fitting.ts';
import { askClashes } from './clashes.ts';
import { minutesOf } from './draft.ts';
import type { OpenedDraft } from './load.ts';
import { clashesOf, fieldsOf, makingOf, remade } from './remake.ts';
import { BETWEEN, spansOf, spokenOf, type Computer, type Part, type Spoken, type Voiced, wrongSaid } from './voice.ts';

export type VoicingHost = {
  readonly opened: OpenedDraft;
  /** The voice of the computer picked for the draft, if any. */
  readonly computer: Computer | null;
  /** Shows the slide of scene `at`. */
  shown(at: number): void;
  /** What there is so far changed (`Voicing.summary`). */
  changed(): void;
  /** Ends `voicing`, unless another took its place meanwhile. */
  close(voicing: Voicing): void;
  /** Whether a tab has the file at `path` with changes not saved. */
  unsaved(path: string): boolean;
  /** Has the tab of the file at `path`, just made, read it anew; false when it was left, as it has changes not saved. */
  made(path: string): boolean;
  /** Opens the file at `path` in a tab. */
  open(path: string): void;
  /** Has the user read the sentence at `place`, and those after it. */
  read(place: Place): void;
};

export type Place = { scene: number; n: number };

const HEARD = '들어 볼 것';

export abstract class Voicing {
  protected readonly host: VoicingHost;
  protected readonly box: HTMLElement;
  private readonly list: HTMLElement;
  private readonly panel: HTMLElement;
  protected spoken: Spoken[][] = [];
  protected parts: (Part | null)[][] = [];
  protected at: Place = { scene: 0, n: 0 };
  /** Something asked of the app that is not done. */
  protected busy = false;
  protected notice = '';
  private readonly sound = new AudioContext();
  protected playing: AudioBufferSourceNode | null = null;

  constructor(host: VoicingHost, box: HTMLElement, list: HTMLElement, panel: HTMLElement) {
    this.host = host;
    this.box = box;
    this.list = list;
    this.panel = panel;
  }

  /** What a sentence is when it has no voice, and what the voices are called. */
  protected abstract readonly none: string;
  protected abstract readonly called: string;

  /** What the keys do, by the letter on them or their names. */
  protected abstract readonly keys: Record<string, () => void>;
  protected abstract render(): void;

  /** The scene shown. */
  get scene(): number {
    return this.at.scene;
  }

  /** Whether nothing goes on that has to end first. */
  get idle(): boolean {
    return !this.busy;
  }

  /** What was last told of, as it is shown. */
  get said(): string {
    return this.notice;
  }

  /** Whether another sentence can be shown. */
  protected get free(): boolean {
    return this.idle;
  }

  private get voiced(): Promise<Voiced> {
    return invoke<Voiced>('voice_parts', { path: this.host.opened.path, sentences: this.spoken.flat(), voice: this.host.computer });
  }

  /** Takes the draft as it is now, at `place` or the first sentence without a voice. */
  async start(place?: Place): Promise<void> {
    this.spoken = spokenOf(this.host.opened.draft!);
    const { parts } = await this.voiced;
    let i = 0;
    // one put there by hand may be silent
    this.parts = this.spoken.map((scene) => scene.map(() => parts[i++]).map((part) => (part?.wrong === 'empty' ? null : part)));
    this.go(place ?? this.missing[0] ?? { scene: 0, n: 0 });
  }

  /** Lets go of the sounds. */
  end(): void {
    this.stopPlaying();
    void this.sound.close();
    // the next one begins with its own slide
    this.box.replaceChildren();
  }

  // ---------- the sentences ----------

  /** The sentences without a voice. */
  protected get missing(): Place[] {
    return this.placesOf((part) => !part);
  }

  /** The sentences the user is to listen to. */
  protected get doubted(): Place[] {
    return this.placesOf((part) => !!part?.wrong);
  }

  private placesOf(is: (part: Part | null) => boolean): Place[] {
    return this.parts.flatMap((parts, scene) => parts.flatMap((part, n) => (is(part) ? [{ scene, n }] : [])));
  }

  protected get part(): Part | null {
    return this.parts[this.at.scene][this.at.n];
  }

  /** The sentence `by` after `at`. */
  protected next(by: 1 | -1, { scene, n }: Place = this.at): Place | null {
    if (this.spoken[scene][n + by]) return { scene, n: n + by };
    const other = this.spoken[scene + by];
    return other ? { scene: scene + by, n: by > 0 ? 0 : other.length - 1 } : null;
  }

  protected go(to: Place | null): void {
    if (!to || !this.free) return;
    this.stopPlaying();
    this.notice = '';
    this.turn(to);
    this.render();
  }

  protected turn(to: Place): void {
    forgetPress();
    const turned = to.scene !== this.at.scene || !this.box.childElementCount;
    this.at = to;
    if (turned) this.host.shown(to.scene);
  }

  /** Has the app do `act`, one at a time, and tells why it failed; whether it was done. */
  protected async doing(act: () => Promise<void>): Promise<boolean> {
    if (this.busy) return false;
    this.busy = true;
    this.render();
    const done = await act().then(
      () => true,
      (error) => {
        this.notice = String(error);
        return false;
      },
    );
    this.busy = false;
    this.render();
    return done;
  }

  /** Whether nothing may be played now. */
  protected get silent(): boolean {
    return false;
  }

  protected stopPlaying(): void {
    this.playing?.stop();
    this.playing = null;
  }

  /** Plays the sentence shown. */
  protected async play(): Promise<void> {
    const { part } = this;
    if (!part || this.silent) return;
    this.stopPlaying();
    const { sound } = this;
    // its first press lets it be heard
    await sound.resume();
    const buffer = await sound.decodeAudioData(await invoke<ArrayBuffer>('lesson_read', { path: this.host.opened.path, file: part.file }));
    if (this.silent) return;
    this.stopPlaying();
    const source = Object.assign(sound.createBufferSource(), { buffer });
    source.connect(sound.destination);
    source.addEventListener('ended', () => {
      if (this.playing === source) this.playing = null;
      this.render();
    });
    source.start(0, part.from / 1000, (part.to - part.from) / 1000);
    this.playing = source;
    this.render();
  }

  // ---------- the lecture ----------

  private counts(parts: (Part | null)[]): { done: number; heard: number } {
    return { done: parts.filter(Boolean).length, heard: parts.filter((part) => part?.wrong).length };
  }

  /** What there is so far, for the row over the slide, and whether the lecture can be made of it. */
  get summary(): { said: string; whole: boolean } {
    const parts = this.parts.flat();
    const { done, heard } = this.counts(parts);
    return { said: [`${this.called} ${done}/${parts.length}문장`, heard && `${HEARD} ${heard}개`].filter(Boolean).join(' · '), whole: done === parts.length && this.idle };
  }

  /** What the lecture is made of, once the user said what becomes of the one there is; null when they let go of it. */
  private async asked(): Promise<(ReturnType<typeof remade> & { was: string | null }) | null> {
    const { opened } = this.host;
    const { files, lesson: there, made } = await this.voiced;
    if (there && this.host.unsaved(there.path)) {
      await choose('강의에 저장하지 않은 편집이 있습니다', '열려 있는 강의 탭에서 저장하거나 되돌린 뒤 다시 만드세요.', ['확인']);
      return null;
    }
    const what = { value: opened.value, parts: this.parts as Part[][], files, lesson: fieldsOf(there?.text ?? null), made: makingOf(made) };
    let kept = new Set<string>();
    if (what.lesson && what.made) {
      const nameOf = (id: string, gone: boolean) => {
        const scenes = gone ? (what.lesson!.scenes as { id: string; chapter?: string }[]) : opened.lesson!.scenes;
        const at = scenes.findIndex((scene) => scene.id === id);
        return `${at + 1}. ${scenes[at].chapter ?? id}`;
      };
      const clashes = clashesOf(what);
      const answer = clashes.length ? await askClashes(clashes.map(({ id, gone }) => ({ id, name: nameOf(id, gone), gone }))) : kept;
      if (!answer) return null;
      kept = answer;
    } else if (there && (await choose('이미 있는 강의를 새로 만들까요?', '이 폴더의 lesson.json은 앱이 이 초안으로 만든 기록이 없습니다. 만들면 모든 장면을 초안대로 새로 만들어 바꾸며, 지금 강의에서 고친 것은 새 강의에 들어가지 않습니다. 이미 있는 음성 파일은 그대로 둡니다.', ['새로 만들기', '취소']))) return null;
    return { ...remade(what, kept, (id) => fitting('', id, AROUND)), was: there?.stamp ?? null };
  }

  /** Makes the lecture of the sentences, once the user knows which are not heard well; `alone` when nobody waits to be told of it. */
  async make(alone = false): Promise<void> {
    const { opened } = this.host;
    const { heard } = this.counts(this.parts.flat());
    if (heard && (await choose('이대로 강의를 만들까요?', `「${HEARD}」로 표시한 문장이 ${heard}개 있습니다. 소리가 작거나 찢어졌거나, 받아쓴 글이 대본과 다른 문장입니다.`, ['만들기', '취소']))) return;
    let left = false;
    let done = null as { path: string; quiet: boolean; ids: string[]; length: number } | null;
    await this.doing(async () => {
      this.stopPlaying();
      this.notice = '';
      const asked = await this.asked();
      if (!asked) return;
      const { lesson, voices, made, was } = asked;
      // it may have been read anew as this screen opened
      if (!this.host.opened.approved) throw '그 사이에 초안이나 문서가 바뀌어 강의를 만들지 않았습니다. 「음성 화면 닫기」를 누르고 바뀐 곳을 확인해 다시 승인하세요';
      this.notice = '강의를 만드는 중입니다…';
      this.render();
      const result = await invoke<{ path: string; quiet: boolean }>('voice_make', {
        path: opened.path,
        stamp: opened.stamp,
        files: opened.standing.files,
        was,
        lesson: written(lesson),
        scenes: voices,
        between: BETWEEN,
        made: written(made),
      });
      left = !this.host.made(result.path);
      this.notice = '';
      const ids = (lesson.scenes as { id: string }[]).map(({ id }) => id);
      const spans = ids.flatMap((id) => (made.scenes[id] ? [spansOf(made.scenes[id].parts).at(-1)!] : []));
      done = { ...result, ids, length: spans.reduce((sum, { from, length }) => sum + from + length, 0) };
    });
    if (!done) return;
    if (alone && !left) return this.host.close(this);
    const { path, quiet, ids, length } = done;
    const open = await choose('강의를 만들었습니다', `장면 ${ids.length}개, 음성 ${minutesOf(length)}입니다. 강의를 열면 재생해 보고 「영상 만들기」로 영상을 만들 수 있습니다.${quiet ? ' 녹음이 너무 작아 알맞은 크기까지 키우지 못했습니다. 마이크 음량을 높여 다시 녹음하는 것이 좋습니다.' : ''}${left ? ' 만드는 동안 강의 탭에서 고친 것이 있어 그 탭은 다시 읽지 않았습니다. 그 탭에서 저장하면 새 강의와 고친 것 가운데 무엇을 남길지 묻습니다.' : ''}`, ['강의 열기', '닫기']);
    this.host.close(this);
    if (!open) this.host.open(path);
  }

  // ---------- the screen ----------

  /** Does what `event` is the key of. */
  key(event: KeyboardEvent): void {
    const target = event.target as Element;
    // a button reached by the keyboard is pressed by it
    if (event.repeat || target.closest('dialog') || (target.closest('button') && (event.key === ' ' || event.key === 'Enter'))) return;
    // by its place, as a Korean keyboard gives another letter
    const act = this.keys[/^Key([A-Z])$/.exec(event.code)?.[1] ?? (event.key.length === 1 ? event.key.toUpperCase() : event.key)];
    if (!act || event.altKey || event.ctrlKey || event.metaKey) return;
    event.preventDefault();
    act();
  }

  protected tell(error: unknown): void {
    this.notice = String(error);
    this.render();
  }

  /** What becomes of a sentence with `part`, in a word. */
  protected stateOf(part: Part | null): string {
    if (!part) return this.none;
    return part.wrong ? HEARD : part.mic ? '녹음함' : '만듦';
  }

  protected secondsOf(part: Part): string {
    return `${((part.to - part.from) / 1000).toFixed(1)}초`;
  }

  protected act(label: string, key: string, does: () => void, off = false): HTMLButtonElement {
    const el = button(label, does, off);
    el.append(make('kbd', { textContent: key }));
    // a press by the pointer leaves the keys to the sentences
    el.addEventListener('click', ({ detail }) => detail && el.blur());
    return el;
  }

  /** The button that plays the sentence shown, under the key R. */
  protected get listen(): HTMLButtonElement {
    const el = this.act(this.playing ? '처음부터 듣기' : '듣기', 'R', this.replay, this.busy || !this.part);
    // its name changes as the sound ends
    el.dataset.key = 'listen';
    return el;
  }
  protected readonly replay = (): void => void this.play().catch((error) => this.tell(error));

  /** Draws the sentence shown between its neighbours, `state` of it with what follows that, and `acts`. */
  protected draw(state: Node[], acts: HTMLButtonElement[]): void {
    // what is told of last may be just what is wrong
    const said = [...new Set([this.notice, this.part ? wrongSaid(this.part.wrong, this.part.heard) : ''])].filter(Boolean);
    const say = (place: Place | null) => (place ? this.spoken[place.scene][place.n].say : '');
    this.box.replaceChildren(
      make('p', { className: 'aside', textContent: say(this.next(-1)) }),
      make('p', { className: 'now', textContent: say(this.at) }),
      make('p', { className: 'aside', textContent: say(this.next(1)) }),
      make('div', { className: 'state' }, make('i'), ...state),
      make('p', { className: 'note', role: 'status', textContent: said.join('. ') }),
      make('div', { className: 'row' }, ...acts),
    );
    this.renderLists();
    this.host.changed();
  }

  /** The scenes, and the sentences of the one shown, each with whether it has a voice. */
  private renderLists(): void {
    const { at } = this;
    const row = (current: boolean, to: Place, ...said: Node[]) => {
      const el = make('button', { type: 'button', disabled: !this.free }, ...said);
      el.setAttribute('aria-current', String(current));
      el.addEventListener('click', (event) => {
        if (event.detail) el.blur();
        this.go(to);
      });
      return make('li', {}, el);
    };
    this.list.replaceChildren(
      ...this.parts.map((parts, scene) => {
        const { done, heard } = this.counts(parts);
        const { id, chapter } = this.host.opened.lesson!.scenes[scene];
        return row(scene === at.scene, { scene, n: Math.max(0, parts.indexOf(null)) }, make('b', { textContent: `${scene + 1}. ${chapter ?? id}` }), make('small', { textContent: [`${this.called} ${done}/${parts.length}`, heard && `${HEARD} ${heard}`].filter(Boolean).join(' · ') }));
      }),
    );
    const sentences = this.parts[at.scene].map((part, n) => row(n === at.n, { scene: at.scene, n }, make('span', { textContent: this.spoken[at.scene][n].say }), make('small', { className: part?.wrong ? 'stale' : '', textContent: this.labelOf({ scene: at.scene, n }) })));
    this.panel.replaceChildren(make('h3', { textContent: `장면 ${at.scene + 1}의 문장` }), make('ol', {}, ...sentences));
  }

  /** What the list says of the sentence at `place`. */
  protected labelOf({ scene, n }: Place): string {
    return this.stateOf(this.parts[scene][n]);
  }
}
