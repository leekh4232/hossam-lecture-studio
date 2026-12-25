// The clock of a lecture playing (docs/LESSON.md 「재생」): the sound's own
// time, by which the page, the marks and the subtitles go. Each scene's voice
// is given to the system for its exact time ahead, the next one as the one
// before ends, so that a tab out of sight goes on without a gap.
import { sceneAt, type Timed } from './lesson.ts';
import { RATE, type Opened } from './load.ts';

/** What the sound takes to begin, in seconds, so that none of the first is cut. */
const BEGIN = 0.05;

export class Player {
  playing = false;
  /** Called as it stops by itself, at the end. */
  onEnd = () => {};
  /** Called as it stops at a question, to wait for the user. */
  onAsk = () => {};
  private readonly opened: Opened;
  private readonly context = new AudioContext({ sampleRate: RATE });
  /** Where it stands while it does not play, in milliseconds. */
  private at = 0;
  /** The sound's time of the lecture's start while it plays, in seconds; null until the voice is ready. */
  private zero: number | null = null;
  /** Where it stops by itself while it plays: at the next question, or the end. */
  private until = Infinity;
  /** What is given to the system to play. */
  private sources: AudioScheduledSourceNode[] = [];
  /** Which play this is: what an earlier one waited for comes too late. */
  private run = 0;

  constructor(opened: Opened) {
    this.opened = opened;
  }

  /** The time it shows, in milliseconds of the whole. */
  get now(): number {
    if (this.zero === null) return this.at;
    return Math.min(this.until, Math.max(this.at, (this.context.currentTime - this.zero) * 1000));
  }

  /** The scene whose question it stands at, for the user to answer or go on from; null while there is none. */
  get asking(): number | null {
    const { times, total } = this.opened;
    const at = sceneAt(times, this.now);
    return times[at].scene.quiz && !this.playing && this.at >= times[at].asked && this.at < times[at].told ? at : null;
  }

  async play(): Promise<void> {
    if (this.playing || this.asking !== null) return;
    const { times, total } = this.opened;
    if (this.at >= total) this.at = 0;
    this.playing = true;
    const run = ++this.run;
    const scene = sceneAt(times, this.at);
    this.until = times.find((timed) => this.asks(timed))?.asked ?? total;
    await Promise.all([this.context.resume(), this.opened.voice(scene).catch(() => null)]);
    if (run !== this.run) return;
    this.zero = this.context.currentTime + BEGIN - this.at / 1000;
    void this.give(scene, run);
    if (!this.asks(times[scene])) void this.give(scene + 1, run);
  }

  pause(): void {
    if (!this.playing) return;
    this.at = this.now;
    this.stop();
    void this.context.suspend();
  }

  /** Goes to `t`, playing on when it was. */
  seek(t: number): void {
    const { playing } = this;
    this.stop();
    this.at = Math.min(this.opened.total, Math.max(0, t));
    if (playing) void this.play();
  }

  /** Whether it is to stop at the question of `timed`, not begun past it. */
  private asks({ scene, asked }: Timed): boolean {
    return scene.quiz !== null && this.at < asked;
  }

  private stop(): void {
    this.playing = false;
    this.zero = null;
    this.run++;
    for (const source of this.sources) {
      source.onended = null;
      source.stop();
      source.disconnect();
    }
    this.sources = [];
  }

  /** Has the system play scene `i` at its time. */
  private async give(i: number, run: number): Promise<void> {
    const timed = this.opened.times[i];
    if (!timed) return;
    // a voice gone since the check is a silent scene, which goes on
    const voice = await this.opened.voice(i).catch((error) => void console.error('no voice', error));
    if (run !== this.run) return;
    const { context } = this;
    const now = context.currentTime;
    const at = (ms: number) => this.zero! + ms / 1000;
    if (voice) {
      const source = new AudioBufferSourceNode(context, { buffer: voice });
      const gone = Math.max(0, now - at(timed.voice));
      if (gone < voice.duration) this.begin(source, () => source.start(Math.max(now, at(timed.voice)), gone));
    }
    // silence as long as the scene, whose end is heard of also while the page is out of sight
    const asks = this.asks(timed);
    const end = at(asks ? timed.asked : timed.start + timed.length);
    const mark = new ConstantSourceNode(context, { offset: 0 });
    this.begin(mark, () => mark.start(now));
    mark.stop(Math.max(now, end));
    mark.onended = () => {
      const next = this.opened.times[i + 1];
      if (next && !asks) return void (this.asks(next) || this.give(i + 2, run));
      this.at = this.until;
      this.stop();
      if (asks) this.onAsk();
      else this.onEnd();
    };
  }

  private begin(source: AudioScheduledSourceNode, start: () => void): void {
    source.connect(this.context.destination);
    start();
    this.sources.push(source);
  }
}
