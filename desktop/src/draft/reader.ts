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
import { askClashes } from './clashes.ts';
import { minutesOf } from './draft.ts';
import type { OpenedDraft } from './load.ts';
import { clashesOf, fieldsOf, makingOf, remade } from './remake.ts';
import { BETWEEN, spansOf, spokenOf, type Part, type Spoken, type Voiced } from './voice.ts';

export type ReaderHost = {
  readonly opened: OpenedDraft;
  /** Shows the slide of scene `at`. */
  shown(at: number): void;
  /** What there is so far changed (`Reader.summary`). */
  changed(): void;
  /** Ends the reading. */
  close(): void;
  /** Whether a tab has the file at `path` with changes not saved. */
  unsaved(path: string): boolean;
  /** Has the tab of the file at `path`, just made, read it anew. */
  made(path: string): void;
  /** Opens the file at `path` in a tab. */
  open(path: string): void;
};

/** What came of a sentence cut from the tape, and at which millisecond of it that ends. */
type Cut = { part: Part | null; to: number };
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
  private at: Place = { scene: 0, n: 0 };
  /** Since when a sentence is being read, by the page's clock. */
  private since: number | null = null;
  /** The sentences are read on without a stop: over those that have a voice too, or only up to the next of them. */
  private flow: { over: boolean; wrong: Place[] } | null = null;
  /** At which millisecond of the tape the sentence being read begins, known once the one before is cut. */
  private from: Promise<number> = Promise.resolve(0);
  /** The sentence before, being cut while this one is read. */
  private cutting: Promise<void> = Promise.resolve();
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

  private get voiced(): Promise<Voiced> {
    return invoke<Voiced>('voice_parts', { path: this.host.opened.path, sentences: this.spoken.flat() });
  }

  /** Takes the draft as it is now, at the first sentence without a voice. */
  async start(): Promise<void> {
    this.spoken = spokenOf(this.host.opened.draft!);
    const { parts } = await this.voiced;
    let i = 0;
    // one put there by hand may be silent
    this.parts = this.spoken.map((scene) => scene.map(() => parts[i++]).map((part) => (part?.wrong === 'empty' ? null : part)));
    const scene = Math.max(0, this.parts.findIndex((of) => of.includes(null)));
    this.go({ scene, n: Math.max(0, this.parts[scene].indexOf(null)) });
  }

  /** Lets go of the sounds and the microphone. */
  end(): void {
    clearInterval(this.ticking);
    this.since = null;
    this.stopPlaying();
    void this.sound.close();
    // the next reading begins with its own slide
    this.box.replaceChildren();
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
    this.notice = '';
    this.turn(to);
    this.render();
  }

  private turn(to: Place): void {
    const turned = to.scene !== this.at.scene || !this.box.childElementCount;
    this.at = to;
    if (turned) this.host.shown(to.scene);
  }

  /** Has the app do `act`, one at a time, and tells why it failed; whether it was done. */
  private async doing(act: () => Promise<void>): Promise<boolean> {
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

  /** Begins the sentence, and goes on to those after it without a stop when it `flows`. */
  private record(flows = false): Promise<boolean> {
    return this.doing(async () => {
      this.stopPlaying();
      this.notice = '';
      this.from = Promise.resolve(await invoke<number>('voice_go', { path: this.host.opened.path }));
      this.flow = flows ? { over: this.part !== null, wrong: [] } : null;
      this.since = performance.now();
    });
  }

  /** Keeps what was read up to `to` of the tape as the sentence `at`; what is wrong with it. */
  private async keep(at: Place, to: number, soft: boolean): Promise<Part['wrong']> {
    const cut = this.from.then((from) => invoke<Cut>('voice_cut', { path: this.host.opened.path, sentence: this.spoken[at.scene][at.n], from, to, soft }));
    this.from = cut.then((done) => done.to);
    // told of where it is waited for
    this.from.catch(() => {});
    const { part } = await cut;
    if (part && part.wrong !== 'empty') this.parts[at.scene][at.n] = part;
    return part ? part.wrong : 'empty';
  }

  /** Ends the sentence being read, kept unless it is let go of; `on` goes to the next when nothing is wrong with it. */
  private async stop(kept: boolean, on = false): Promise<void> {
    const { flow, at } = this;
    let wrong = null as Part['wrong'];
    const done = await this.doing(async () => {
      this.since = this.flow = null;
      const to = await invoke<number>('voice_pause', { path: this.host.opened.path });
      await this.cutting;
      if (kept) wrong = await this.keep(at, to, false);
      this.notice = wrong ? WRONG[wrong] : '';
    });
    if (!done) return;
    if (flow) {
      if (wrong) flow.wrong.push(at);
      if (!flow.wrong.length) return;
      this.go(flow.wrong[0]);
      this.tell(`다시 녹음하거나 들어 볼 문장이 ${flow.wrong.length}개 있습니다. 그 가운데 첫 문장입니다`);
    } else if (on && !wrong) this.go(this.next(1));
  }

  /** Goes on to the next sentence without a stop, or ends where there is none to read. */
  private async onward(): Promise<void> {
    const { flow, at } = this;
    const next = this.next(1);
    if (!flow || this.busy) return;
    if (!next || (!flow.over && this.parts[next.scene][next.n])) return this.stop(true);
    await this.doing(async () => {
      const to = await invoke<number>('voice_mark', { path: this.host.opened.path });
      // cut while the next is read
      this.cutting = this.keep(at, to, true).then(
        (wrong) => {
          if (!wrong) return this.render();
          flow.wrong.push(at);
          this.tell(`앞의 「${this.spoken[at.scene][at.n].say}」: ${WRONG[wrong]}`);
        },
        // what comes after it cannot be cut either
        (error) => {
          if (this.flow === flow) void this.stop(false).then(() => this.tell(error));
          else this.tell(error);
        },
      );
      this.since = performance.now();
      this.turn(next);
    });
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
      const nameOf = (id: string) => {
        const { scenes } = opened.lesson!;
        const at = scenes.findIndex((scene) => scene.id === id);
        return `${at + 1}. ${scenes[at].chapter ?? id}`;
      };
      const clashes = clashesOf(what);
      const answer = clashes.length ? await askClashes(clashes.map((id) => ({ id, name: nameOf(id) }))) : kept;
      if (!answer) return null;
      kept = answer;
    } else if (there && (await choose('이미 있는 강의를 새로 만들까요?', '이 폴더의 lesson.json은 앱이 이 초안으로 만든 기록이 없습니다. 만들면 모든 장면을 초안대로 새로 만들어 바꾸며, 지금 강의에서 고친 것은 새 강의에 들어가지 않습니다. 이미 있는 음성 파일은 그대로 둡니다.', ['새로 만들기', '취소']))) return null;
    return { ...remade(what, kept, (id) => fitting('', id, AROUND)), was: there?.stamp ?? null };
  }

  /** Makes the lecture of the sentences, once the user knows which are not heard well. */
  async make(): Promise<void> {
    const { opened } = this.host;
    const { heard } = this.counts(this.parts.flat());
    if (heard && (await choose('이대로 강의를 만들까요?', `소리가 작거나 찢어진 문장이 ${heard}개 있습니다. 「${HEARD}」로 표시한 문장입니다.`, ['만들기', '취소']))) return;
    let done = null as { path: string; quiet: boolean; ids: string[]; length: number } | null;
    await this.doing(async () => {
      this.stopPlaying();
      this.notice = '';
      const asked = await this.asked();
      if (!asked) return;
      const { lesson, voices, made, was } = asked;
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
      this.host.made(result.path);
      this.notice = '';
      const ids = (lesson.scenes as { id: string }[]).map(({ id }) => id);
      const spans = ids.flatMap((id) => (made.scenes[id] ? [spansOf(made.scenes[id].parts).at(-1)!] : []));
      done = { ...result, ids, length: spans.reduce((sum, { from, length }) => sum + from + length, 0) };
    });
    if (!done) return;
    const { path, quiet, ids, length } = done;
    const open = await choose('강의를 만들었습니다', `장면 ${ids.length}개, 음성 ${minutesOf(length)}입니다. 강의를 열면 재생해 보고 「영상 만들기」로 영상을 만들 수 있습니다.${quiet ? ' 녹음이 너무 작아 알맞은 크기까지 키우지 못했습니다. 마이크 음량을 높여 다시 녹음하는 것이 좋습니다.' : ''}`, ['강의 열기', '닫기']);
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
      ' ': () => void (this.flow ? this.onward() : this.recording ? this.stop(true) : this.record()),
      c: () => this.idle && void this.record(true),
      Enter: () => (this.recording ? void this.stop(true, true) : this.go(this.next(1))),
      ArrowRight: () => this.go(this.next(1)),
      ArrowLeft: () => this.go(this.next(-1)),
      r: () => void this.play(this.at).catch((error) => this.tell(error)),
      Escape: () => (this.recording ? void this.stop(false) : this.idle && this.host.close()),
    }[{ KeyR: 'r', KeyC: 'c' }[event.code] ?? event.key];
    if (!act || event.altKey || event.ctrlKey || event.metaKey) return;
    event.preventDefault();
    act();
  }

  private tell(error: unknown): void {
    this.notice = String(error);
    this.render();
  }

  render(): void {
    const { recording, busy, part, flow } = this;
    const say = (place: Place | null) => (place ? this.spoken[place.scene][place.n].say : '');
    const act = (label: string, key: string, does: () => void, off = false) => {
      const el = button(label, does, off);
      el.append(make('kbd', { textContent: key }));
      // a press by the pointer leaves the keys to the reading
      el.addEventListener('click', ({ detail }) => detail && el.blur());
      return el;
    };
    const state = flow ? '이어서 녹음 중' : recording ? '녹음 중' : part ? (part.wrong ? HEARD : `녹음함 · ${((part.to - part.from) / 1000).toFixed(1)}초`) : UNREAD;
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
        ...(flow
          ? [act(this.next(1) ? '다음 문장' : '녹음 끝', 'Space', () => void this.onward(), busy), act('여기까지', 'Enter', () => void this.stop(true), busy), act('이 문장 버리고 끝', 'Esc', () => void this.stop(false), busy)]
          : recording
            ? [act('녹음 끝', 'Space', () => void this.stop(true), busy), act('끝내고 다음', 'Enter', () => void this.stop(true, true), busy), act('취소', 'Esc', () => void this.stop(false), busy)]
            : [
                act('이전', '←', () => this.go(this.next(-1)), busy || !this.next(-1)),
                act(part ? '다시 녹음' : '녹음', 'Space', () => void this.record(), busy),
                act('이어서 녹음', 'C', () => void this.record(true), busy),
                act('다음', '→', () => this.go(this.next(1)), busy || !this.next(1)),
                act(this.playing ? '처음부터 듣기' : '듣기', 'R', () => void this.play(this.at).catch((error) => this.tell(error)), busy || !part),
              ]),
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
