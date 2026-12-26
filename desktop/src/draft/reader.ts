// A draft read aloud by the user (docs/VOICE.md 「직접 녹음」): a sentence at a
// time under its slide, each kept as it is read (src-tauri/src/lesson/voice.rs)
// and told of at once when it is not to be heard well. The keys do all of it,
// so that nobody has to look for a button between two sentences.
import { invoke } from '@tauri-apps/api/core';
import { make } from '../lesson/edits.ts';
import { dbfs, meterWidth } from '../platform/record-state.ts';
import { wrongSaid, type Part } from './voice.ts';
import { Voicing, type Place, type VoicingHost } from './voicing.ts';

/** What came of a sentence cut from the tape, and at which millisecond of it that ends. */
type Cut = { part: Part | null; to: number };

/** How often the bar of the loudness is drawn, in milliseconds. */
const LOOK = 100;

export class Reader extends Voicing {
  protected readonly none = '녹음 안 함';
  protected readonly called = '녹음';
  /** Since when a sentence is being read, by the page's clock. */
  private since: number | null = null;
  /** The sentences are read on without a stop: over those that have a voice too, or only up to the next of them. */
  private flow: { over: boolean; wrong: Place[] } | null = null;
  /** At which millisecond of the tape the sentence being read begins, known once the one before is cut. */
  private from: Promise<number> = Promise.resolve(0);
  /** The sentence before, being cut while this one is read. */
  private cutting: Promise<void> = Promise.resolve();
  private readonly ticking: number;

  constructor(host: VoicingHost, box: HTMLElement, list: HTMLElement, panel: HTMLElement) {
    super(host, box, list, panel);
    this.ticking = window.setInterval(() => void this.tick(), LOOK);
  }

  override get idle(): boolean {
    return !this.recording && super.idle;
  }

  get recording(): boolean {
    return this.since !== null;
  }

  protected override get silent(): boolean {
    return this.recording;
  }

  /** Lets go of the microphone too. */
  override end(): void {
    clearInterval(this.ticking);
    this.since = null;
    super.end();
    void invoke('voice_close', { path: this.host.opened.path });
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
      this.notice = wrongSaid(wrong);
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
          this.tell(`앞의 「${this.spoken[at.scene][at.n].say}」: ${wrongSaid(wrong)}`);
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

  protected readonly keys = {
    ' ': () => void (this.flow ? this.onward() : this.recording ? this.stop(true) : this.record()),
    C: () => this.idle && void this.record(true),
    Enter: () => (this.recording ? void this.stop(true, true) : this.go(this.next(1))),
    ArrowRight: () => this.go(this.next(1)),
    ArrowLeft: () => this.go(this.next(-1)),
    R: this.replay,
    Escape: () => (this.recording ? void this.stop(false) : this.idle && this.host.close(this)),
  };

  protected render(): void {
    const { recording, busy, part, flow } = this;
    const state = flow ? '이어서 녹음 중' : recording ? '녹음 중' : this.stateOf(part) + (part && !part.wrong ? ` · ${this.secondsOf(part)}` : '');
    this.box.classList.toggle('on', recording);
    this.draw(
      [make('b', { textContent: state }), make('span', { className: 'time' }), make('span', { className: 'level', hidden: !recording }, make('b'))],
      flow
        ? [this.act(this.next(1) ? '다음 문장' : '녹음 끝', 'Space', () => void this.onward(), busy), this.act('여기까지', 'Enter', () => void this.stop(true), busy), this.act('이 문장 버리고 끝', 'Esc', () => void this.stop(false), busy)]
        : recording
          ? [this.act('녹음 끝', 'Space', () => void this.stop(true), busy), this.act('끝내고 다음', 'Enter', () => void this.stop(true, true), busy), this.act('취소', 'Esc', () => void this.stop(false), busy)]
          : [
              this.act('이전', '←', () => this.go(this.next(-1)), busy || !this.next(-1)),
              this.act(part?.mic ? '다시 녹음' : '녹음', 'Space', () => void this.record(), busy),
              this.act('이어서 녹음', 'C', () => void this.record(true), busy),
              this.act('다음', '→', () => this.go(this.next(1)), busy || !this.next(1)),
              this.listen,
            ],
    );
  }
}
