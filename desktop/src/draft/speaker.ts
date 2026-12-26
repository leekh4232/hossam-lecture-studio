// A draft said by the computer (docs/VOICE.md 「화면」): its sentences without
// a voice made one after another, each checked by hearing it
// (src-tauri/src/lesson/speak.rs), while the user listens to those that are
// there. Any of them is made again, or read by the user instead.
import { invoke } from '@tauri-apps/api/core';
import { make } from '../lesson/edits.ts';
import { keepApp, readApp } from '../platform/app-settings.ts';
import { minutesOf } from './draft.ts';
import type { Part } from './voice.ts';
import { Voicing, type Place } from './voicing.ts';

/** How long a sentence takes before this computer has made any, in parts of how long it is: a Mac by its graphics, Windows by its processor, whose cores past 16 add little. */
const PACE = navigator.userAgent.includes('Macintosh') ? 0.5 : 56 / Math.min(navigator.hardwareConcurrency, 16);
/** As many as have to be made for the time they took to tell of the next. */
const ENOUGH = 5;

/** How long sentences that last `ms` by their letters take this computer to make. */
export async function takes(ms: number): Promise<number> {
  return ms * ((await readApp()).voicePace || PACE);
}

/** What goes on: the sentences to make, the first of them being made, how many there were, and how long those done took and are by their letters. */
type Going = { left: Place[]; all: number; took: number; length: number; stopped: boolean };

const same = (a: Place | undefined, b: Place) => a?.scene === b.scene && a.n === b.n;

export class Speaker extends Voicing {
  protected readonly none = '음성 없음';
  protected readonly called = '음성';
  private going: Going | null = null;
  private pace = PACE;

  override get idle(): boolean {
    return !this.going && super.idle;
  }

  // the others are listened to while one is made
  protected override get free(): boolean {
    return !this.busy;
  }

  override end(): void {
    this.halt();
    super.end();
  }

  /** How far it is, for the AI that asked for it. */
  get progress(): { done: number; of: number; left_ms: number } | null {
    const { going } = this;
    return going && { done: going.all - going.left.length, of: going.all, left_ms: Math.round(this.leftOf(going)) };
  }

  /** What went wrong last, as it is shown. */
  get said(): string {
    return this.notice;
  }

  private lengthOf({ scene, n }: Place): number {
    return this.host.opened.draft!.scenes[scene].sentences[n].length;
  }

  private leftOf({ left, took, length }: Going): number {
    // by those made just now, once there are some
    const pace = length ? took / length : this.pace;
    return left.reduce((sum, place) => sum + this.lengthOf(place), 0) * pace;
  }

  /** Makes the sentences without a voice; whether all have one that is right. */
  async makeMissing(): Promise<boolean> {
    if (!this.idle) return false;
    if (this.missing.length) await this.speak(this.missing);
    return !this.missing.length && !this.doubted.length;
  }

  /** Makes the sentences `left`, one after another. */
  private async speak(left: Place[]): Promise<void> {
    if (!this.idle || !left.length) return;
    const going: Going = { left, all: left.length, took: 0, length: 0, stopped: false };
    this.going = going;
    this.stopPlaying();
    this.notice = '';
    this.pace = (await readApp()).voicePace || PACE;
    this.render();
    const failed: Place[] = [];
    let why = '';
    for (; going.left.length && !going.stopped && !why; going.left = going.left.slice(1)) {
      const [place] = going.left;
      const began = performance.now();
      const { opened, computer: voice } = this.host;
      const { text } = opened.draft!.scenes[place.scene].sentences[place.n];
      const made = await invoke<{ stopped: boolean; part: Part | null }>('voice_say', { path: opened.path, sentence: this.spoken[place.scene][place.n], text, voice }).catch((error) => void (why = String(error)));
      if (!made) break;
      going.stopped ||= made.stopped;
      if (going.stopped && !made.part) break;
      if (made.part) this.parts[place.scene][place.n] = made.part;
      else failed.push(place);
      going.took += performance.now() - began;
      going.length += this.lengthOf(place);
      if (going.left.length > 1) this.render();
    }
    const made = going.all - going.left.length;
    this.going = null;
    if (made >= ENOUGH) void keepApp('voicePace', going.took / going.length);
    const { doubted } = this;
    if (why) this.notice = why;
    else if (going.stopped) this.notice = '멈췄습니다. 만든 문장은 남아 있고, 이어서 만들 수 있습니다';
    else if (failed.length) this.notice = `${failed.length}문장은 세 번 만들어도 제대로 되지 않아 남기지 않았습니다. 다시 만들거나 직접 녹음하세요`;
    else if (doubted.length && going.all > 1) this.notice = `모두 만들었습니다. 들어 볼 문장이 ${doubted.length}개 있습니다`;
    else if (going.all > 1) this.notice = '모두 만들었습니다. 들어 보고 「강의 만들기」를 누르세요';
    // the user may be listening to another
    if (!this.playing && going.all > 1) this.turn(failed[0] ?? doubted[0] ?? this.at);
    this.render();
  }

  private halt(): void {
    if (!this.going) return;
    this.going.stopped = true;
    void invoke('voice_say_stop');
  }

  /** Takes the sentence shown as it is, now that the user listened to it. */
  private accept(): Promise<boolean> {
    const { scene, n } = this.at;
    return this.doing(async () => {
      const part = await invoke<Part | null>('voice_accept', { path: this.host.opened.path, file: this.part!.file });
      this.parts[scene][n] = part;
      this.notice = '';
    });
  }

  private get can() {
    const { part, idle } = this;
    // one the user read is taken before one made, which would not be heard
    return { again: idle && !part?.mic, rest: idle && this.missing.length > 0, accept: idle && part?.wrong === 'differs', read: idle };
  }

  protected readonly keys = {
    ' ': () => this.can.rest && void this.speak(this.missing),
    M: () => this.can.again && void this.speak([this.at]),
    U: () => this.can.accept && void this.accept(),
    V: () => this.can.read && this.host.read(this.at),
    R: this.replay,
    ArrowRight: () => this.go(this.next(1)),
    ArrowLeft: () => this.go(this.next(-1)),
    Escape: () => (this.going ? this.halt() : this.idle && this.host.close()),
  };

  protected override labelOf(place: Place): string {
    const { left } = this.going ?? {};
    if (same(left?.[0], place)) return '만드는 중';
    return left?.some((each) => same(each, place)) ? '기다리는 중' : super.labelOf(place);
  }

  protected render(): void {
    const { part, going, can } = this;
    const { keys } = this;
    const label = this.labelOf(this.at);
    const state = [make('b', { textContent: label + (part && !part.wrong && label === this.stateOf(part) ? ` · ${this.secondsOf(part)}` : '') })];
    if (going) {
      const done = going.all - going.left.length;
      state.push(make('b', { textContent: `전체 ${going.all}문장 가운데 ${done}문장 만듦 · 남은 시간 약 ${minutesOf(this.leftOf(going))}` }));
    }
    this.box.classList.toggle('making', !!going);
    this.draw(state, [
      this.act('이전', '←', keys.ArrowLeft, this.busy || !this.next(-1)),
      this.act('다음', '→', keys.ArrowRight, this.busy || !this.next(1)),
      this.listen,
      ...(going
        ? [this.act('멈추기', 'Esc', keys.Escape, going.stopped)]
        : [
            ...(this.missing.length ? [this.act(`남은 ${this.missing.length}문장 만들기`, 'Space', keys[' '], !can.rest)] : []),
            this.act(part ? '다시 만들기' : '이 문장 만들기', 'M', keys.M, !can.again),
            ...(part?.wrong === 'differs' ? [this.act('이대로 쓰기', 'U', keys.U, !can.accept)] : []),
            this.act('직접 녹음', 'V', keys.V, !can.read),
          ]),
    ]);
  }
}
