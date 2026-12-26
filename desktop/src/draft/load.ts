// A draft opened (docs/DRAFT.md): its document and all it marks read and
// checked as those of the lecture it would be (src/lesson/load.ts), and what
// the user approved of it.
import { invoke } from '@tauri-apps/api/core';
import type { Caption, Fault, Kind, Mark } from '../lesson/lesson.ts';
import { Opened } from '../lesson/load.ts';
import { changesSince, type Changes, type Standing } from './approval.ts';
import { readDraft, stageOf, type Draft } from './draft.ts';

export class OpenedDraft extends Opened {
  protected override readonly file = 'draft.json';
  protected override readonly guessed = true;
  draft: Draft | null = null;
  standing: Standing = { files: null, wrong: null, approval: null, voiced: false };
  /** What changed since it was approved; null for one never approved. */
  changes: Changes | null = null;

  static override async at(path: string, allowed = false): Promise<OpenedDraft> {
    const opened = await new OpenedDraft(path).open(allowed);
    if (opened.draft) await opened.stand();
    return opened;
  }

  override async revise(value: unknown): Promise<void> {
    await super.revise(value);
    this.compare();
  }

  /** Takes what the app keeps of its approval, and the seal of its document. */
  async stand(): Promise<void> {
    this.standing = await invoke<Standing>('draft_standing', { path: this.path });
    this.compare();
  }

  private compare(): void {
    const { approval, files } = this.standing;
    this.changes = approval && changesSince(approval.draft, this.value, approval.files === files);
  }

  /** Whether it is as the user approved it, which was without errors. That its code waits for the user's leave is none. */
  get approved(): boolean {
    return this.errors.length === Number(this.asks) && this.changes !== null && !this.changes.whole.length && !this.changes.scenes.size;
  }

  get stage(): ReturnType<typeof stageOf> {
    return stageOf(this.draft!, this.errors, this.approved, this.standing.voiced);
  }

  /** The marks of scene `at` that start as its sentence `n` is said. */
  marksOf(at: number, n: number): Mark[] {
    const timed = this.times[at];
    const sentence = this.draft?.scenes[at]?.sentences[n];
    if (!timed || !sentence) return [];
    // a mark starts at a whole millisecond, and a sentence need not
    const from = timed.voice + sentence.from - 1;
    return timed.marks.filter(({ step, begin }) => timed.scene.steps.includes(step) && begin >= from && begin < from + sentence.length);
  }

  /** What there is to say of scene `id`, or of the whole for null. */
  faultsOf(id: string | null): { errors: string[]; warnings: string[]; hints: string[] } {
    const of = (faults: Fault[]) => faults.flatMap(({ scene, message }) => (scene === id ? [message] : []));
    return { errors: of(this.errors), warnings: of(this.warnings), hints: of(this.hints) };
  }

  protected override reads(value: unknown, kind?: Kind) {
    const { draft, ...lecture } = readDraft(value, kind);
    this.draft = draft;
    return lecture;
  }

  protected override saidIn(i: number): Caption[] {
    return this.draft!.scenes[i].sentences.map(({ from, length, text }) => ({ start_ms: from, end_ms: from + length, text }));
  }
}
