// A draft read aloud by the user (docs/VOICE.md 「직접 녹음」): a sentence at a
// time under its slide, each kept as it is read (src-tauri/src/lesson/voice.rs)
// and told of at once when it is not to be heard well, and the lecture made
// once all have a voice. The keys do all of it, so that nobody has to look
// for a button between two sentences.
import { invoke } from '@tauri-apps/api/core';
import { written } from '../lesson/edit.ts';
import { button, choose, make } from '../lesson/edits.ts';
import { AROUND, fitting } from '../platform/fitting.ts';
import { dbfs, meterWidth } from '../platform/record-state.ts';
import { minutesOf } from './draft.ts';
import type { OpenedDraft } from './load.ts';
import { BETWEEN, filesOf, lectureOf, spansOf, spokenOf, type Part, type Spoken } from './voice.ts';

export type ReaderHost = {
  readonly opened: OpenedDraft;
  /** Shows the slide of scene `at`. */
  shown(at: number): void;
  /** What there is so far changed (`Reader.summary`). */
  changed(): void;
  /** Ends the reading. */
  close(): void;
  /** Opens the file at `path` in a tab. */
  open(path: string): void;
};

type Voiced = { parts: (Part | null)[]; files: string[]; lesson: boolean };
type Place = { scene: number; n: number };

const WRONG = {
  empty: '목소리가 들리지 않아 남기지 않았습니다. 마이크를 확인하고 다시 녹음하세요',
  quiet: '소리가 작습니다. 마이크에 더 가까이 대고 다시 녹음하는 것이 좋습니다',
  clipped: '소리가 찢어졌습니다. 마이크에서 조금 떨어져 다시 녹음하는 것이 좋습니다',
};
/** How often the bar of the loudness is drawn, in milliseconds. */
const LOOK = 100;
const HEARD = '들어 볼 것';
const UNREAD = '녹음 안 함';

export class Reader {
  private readonly host: ReaderHost;
  private readonly box: HTMLElement;
  private readonly list: HTMLElement;
  private readonly panel: HTMLElement;
  private spoken: Spoken[][] = [];
  private parts: (Part | null)[][] = [];
  /** The files in the lecture's folder of voices. */
  private files: string[] = [];
  private at: Place = { scene: 0, n: 0 };
  /** Since when a sentence is being read, by the page's clock. */
  private since: number | null = null;
  /** Something asked of the app that is not done. */
  private busy = false;
  private notice = '';
  private readonly sound = new AudioContext();
  private playing: AudioBufferSourceNode | null = null;
  private readonly ticking: number;

  constructor(host: ReaderHost, box: HTMLElement, list: HTMLElement, panel: HTMLElement) {
    this.host = host;
    this.box = box;
    this.list = list;
    this.panel = panel;
    this.ticking = window.setInterval(() => void this.tick(), LOOK);
  }

  /** The scene being read. */
  get scene(): number {
    return this.at.scene;
  }

  /** Whether nothing goes on that has to end first. */
  get idle(): boolean {
    return !this.recording && !this.busy;
  }

  get recording(): boolean {
    return this.since !== null;
  }

  /** Takes the draft as it is now, at the first sentence without a voice; false when a lecture was made of it already. */
  async start(): Promise<boolean> {
    this.spoken = spokenOf(this.host.opened.draft!);
    const { parts, files, lesson } = await invoke<Voiced>('voice_parts', { path: this.host.opened.path, sentences: this.spoken.flat() });
    if (lesson) return false;
    this.files = files;
    let i = 0;
    // one put there by hand may be silent
    this.parts = this.spoken.map((scene) => scene.map(() => parts[i++]).map((part) => (part?.wrong === 'empty' ? null : part)));
    const scene = Math.max(0, this.parts.findIndex((of) => of.includes(null)));
    this.go({ scene, n: Math.max(0, this.parts[scene].indexOf(null)) });
    return true;
  }

  /** Lets go of the sounds and the microphone. */
  end(): void {
    clearInterval(this.ticking);
    this.since = null;
    this.stopPlaying();
    void this.sound.close();
    void invoke('voice_close', { path: this.host.opened.path });
  }

  // ---------- what is read ----------

  private get part(): Part | null {
    return this.parts[this.at.scene][this.at.n];
  }

  /** The sentence `by` after `at`. */
  private next(by: 1 | -1, { scene, n }: Place = this.at): Place | null {
    if (this.spoken[scene][n + by]) return { scene, n: n + by };
    const other = this.spoken[scene + by];
    return other ? { scene: scene + by, n: by > 0 ? 0 : other.length - 1 } : null;
  }

  private go(to: Place | null): void {
    if (!to || !this.idle) return;
    this.stopPlaying();
    const turned = to.scene !== this.at.scene || !this.box.childElementCount;
    this.at = to;
    this.notice = '';
    if (turned) this.host.shown(to.scene);
    this.render();
  }

  /** Has the app do `act`, one at a time, and tells why it failed. */
  private async doing(act: () => Promise<void>): Promise<void> {
    if (this.busy) return;
    this.busy = true;
    this.render();
    await act().catch((error) => void (this.notice = String(error)));
    this.busy = false;
    this.render();
  }

  private record(): Promise<void> {
    return this.doing(async () => {
      this.stopPlaying();
      this.notice = '';
      await invoke('voice_go', { path: this.host.opened.path });
      this.since = performance.now();
    });
  }

  /** Ends the sentence being read, kept unless it is let go of; `on` goes to the next when nothing is wrong with it. */
  private async stop(kept: boolean, on = false): Promise<void> {
    let goes = false;
    await this.doing(async () => {
      this.since = null;
      const { scene, n } = this.at;
      const part = await invoke<Part | null>('voice_stop', { path: this.host.opened.path, sentence: kept ? this.spoken[scene][n] : null });
      if (!kept) return;
      if (part && part.wrong !== 'empty') this.parts[scene][n] = part;
      this.notice = part?.wrong ? WRONG[part.wrong] : '';
      goes = on && part?.wrong === null;
    });
    if (goes) this.go(this.next(1));
  }

  private stopPlaying(): void {
    this.playing?.stop();
    this.playing = null;
  }

  private async play(at: Place): Promise<void> {
    const part = this.parts[at.scene][at.n];
    if (!part || this.recording) return;
    this.stopPlaying();
    const { sound } = this;
    // its first press lets it be heard
    await sound.resume();
    const buffer = await sound.decodeAudioData(await invoke<ArrayBuffer>('lesson_read', { path: this.host.opened.path, file: part.file }));
    if (this.recording) return;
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

  /** Draws how loud it comes in while a sentence is read, and tells once the microphone is gone. */
  private async tick(): Promise<void> {
    if (this.since === null) return;
    const level = await invoke<number | null>('voice_level', { path: this.host.opened.path });
    if (this.since === null || this.busy) return;
    if (level === null) {
      await this.stop(false);
      this.notice = '마이크 소리가 끊겨 이 문장을 남기지 않았습니다. 마이크를 확인한 뒤 다시 녹음하세요';
      return this.render();
    }
    this.box.querySelector<HTMLElement>('.level b')!.style.width = meterWidth(dbfs(level));
    this.box.querySelector('.time')!.textContent = `${((performance.now() - this.since) / 1000).toFixed(1)}초`;
  }

  // ---------- the lecture ----------

  private counts(parts: (Part | null)[]): { done: number; heard: number } {
    return { done: parts.filter(Boolean).length, heard: parts.filter((part) => part?.wrong).length };
  }

  /** What there is so far, for the row over the slide, and whether the lecture can be made of it. */
  get summary(): { said: string; whole: boolean } {
    const parts = this.parts.flat();
    const { done, heard } = this.counts(parts);
    return { said: [`녹음 ${done}/${parts.length}문장`, heard && `${HEARD} ${heard}개`].filter(Boolean).join(' · '), whole: done === parts.length && this.idle };
  }

  /** Makes the lecture of the sentences, once the user knows which are not heard well. */
  async make(): Promise<void> {
    const { opened } = this.host;
    const { heard } = this.counts(this.parts.flat());
    if (heard && (await choose('이대로 강의를 만들까요?', `소리가 작거나 찢어진 문장이 ${heard}개 있습니다. 「${HEARD}」로 표시한 문장입니다.`, ['만들기', '취소']))) return;
    let made: { path: string; quiet: boolean } | null = null;
    await this.doing(async () => {
      this.stopPlaying();
      const parts = this.parts as Part[][];
      const files = filesOf(opened.lesson!.scenes.map(({ id }) => id), this.files, (id) => fitting('', id, AROUND));
      const lesson = lectureOf(opened.value, parts, files);
      this.notice = '강의를 만드는 중입니다…';
      this.render();
      made = await invoke('voice_make', {
        path: opened.path,
        stamp: opened.stamp,
        files: opened.standing.files,
        lesson: written(lesson),
        scenes: files.map((file, i) => ({ file, parts: parts[i] })),
        between: BETWEEN,
        made: written({ draft: opened.value, lesson, parts }),
      });
      this.notice = '';
    });
    if (!made) return;
    const { path, quiet } = made;
    const length = (this.parts as Part[][]).map(spansOf).reduce((sum, spans) => sum + spans.at(-1)!.from + spans.at(-1)!.length, 0);
    const open = await choose('강의를 만들었습니다', `장면 ${this.parts.length}개, 음성 ${minutesOf(length)}입니다. 강의를 열면 재생해 보고 「영상 만들기」로 영상을 만들 수 있습니다.${quiet ? ' 녹음이 너무 작아 알맞은 크기까지 키우지 못했습니다. 마이크 음량을 높여 다시 녹음하는 것이 좋습니다.' : ''}`, ['강의 열기', '닫기']);
    this.host.close();
    if (!open) this.host.open(path);
  }

  // ---------- the screen ----------

  /** Does what `event` is the key of. */
  key(event: KeyboardEvent): void {
    const target = event.target as Element;
    // a button reached by the keyboard is pressed by it
    if (event.repeat || target.closest('dialog') || (target.closest('button') && (event.key === ' ' || event.key === 'Enter'))) return;
    const act = {
      ' ': () => void (this.recording ? this.stop(true) : this.record()),
      Enter: () => (this.recording ? void this.stop(true, true) : this.go(this.next(1))),
      ArrowRight: () => this.go(this.next(1)),
      ArrowLeft: () => this.go(this.next(-1)),
      r: () => void this.play(this.at).catch((error) => this.tell(error)),
      Escape: () => (this.recording ? void this.stop(false) : this.idle && this.host.close()),
    }[event.code === 'KeyR' ? 'r' : event.key];
    if (!act || event.altKey || event.ctrlKey || event.metaKey) return;
    event.preventDefault();
    act();
  }

  private tell(error: unknown): void {
    this.notice = String(error);
    this.render();
  }

  render(): void {
    const { recording, busy, part } = this;
    const say = (place: Place | null) => (place ? this.spoken[place.scene][place.n].say : '');
    const act = (label: string, key: string, does: () => void, off = false) => {
      const el = button(label, does, off);
      el.append(make('kbd', { textContent: key }));
      // a press by the pointer leaves the keys to the reading
      el.addEventListener('click', ({ detail }) => detail && el.blur());
      return el;
    };
    const state = recording ? '녹음 중' : part ? (part.wrong ? HEARD : `녹음함 · ${((part.to - part.from) / 1000).toFixed(1)}초`) : UNREAD;
    this.box.classList.toggle('on', recording);
    this.box.replaceChildren(
      make('p', { className: 'aside', textContent: say(this.next(-1)) }),
      make('p', { className: 'now', textContent: say(this.at) }),
      make('p', { className: 'aside', textContent: say(this.next(1)) }),
      make('div', { className: 'state' }, make('i'), make('b', { textContent: state }), make('span', { className: 'time' }), make('span', { className: 'level', hidden: !recording }, make('b'))),
      make('p', { className: 'note', role: 'status', textContent: this.notice || (part?.wrong ? WRONG[part.wrong] : '') }),
      make(
        'div',
        { className: 'row' },
        act('이전', '←', () => this.go(this.next(-1)), !this.idle || !this.next(-1)),
        recording ? act('녹음 끝', 'Space', () => void this.stop(true), busy) : act(part ? '다시 녹음' : '녹음', 'Space', () => void this.record(), busy),
        recording ? act('끝내고 다음', 'Enter', () => void this.stop(true, true), busy) : act('다음', '→', () => this.go(this.next(1)), busy || !this.next(1)),
        recording ? act('취소', 'Esc', () => void this.stop(false), busy) : act(this.playing ? '처음부터 듣기' : '듣기', 'R', () => void this.play(this.at).catch((error) => this.tell(error)), busy || !part),
      ),
    );
    this.renderLists();
    this.host.changed();
  }

  /** The scenes, and the sentences of the one shown, each with whether it has a voice. */
  private renderLists(): void {
    const { at } = this;
    const row = (current: boolean, to: Place, ...said: Node[]) => {
      const el = make('button', { type: 'button', disabled: !this.idle }, ...said);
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
        return row(scene === at.scene, { scene, n: Math.max(0, parts.indexOf(null)) }, make('b', { textContent: `${scene + 1}. ${chapter ?? id}` }), make('small', { textContent: [`녹음 ${done}/${parts.length}`, heard && `${HEARD} ${heard}`].filter(Boolean).join(' · ') }));
      }),
    );
    const sentences = this.parts[at.scene].map((part, n) => row(n === at.n, { scene: at.scene, n }, make('span', { textContent: this.spoken[at.scene][n].say }), make('small', { className: part?.wrong ? 'stale' : '', textContent: part ? (part.wrong ? HEARD : '녹음함') : UNREAD })));
    this.panel.replaceChildren(make('h3', { textContent: `장면 ${at.scene + 1}의 문장` }), make('ol', {}, ...sentences));
  }
}
