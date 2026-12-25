// A draft opened (docs/DRAFT.md): its document and all it marks read and
// checked as those of the lecture it would be (src/lesson/load.ts).
import type { Kind } from '../lesson/lesson.ts';
import { Opened, type Checked } from '../lesson/load.ts';
import { overlapsOf, readDraft, type Draft } from './draft.ts';

export class OpenedDraft extends Opened {
  protected override readonly file = 'draft.json';
  protected override readonly guessed = true;
  draft: Draft | null = null;

  static override at(path: string, allowed = false): Promise<OpenedDraft> {
    return new OpenedDraft(path).open(allowed);
  }

  protected override reads(value: unknown, kind?: Kind) {
    const { draft, ...lecture } = readDraft(value, kind);
    this.draft = draft;
    return lecture;
  }

  protected override async checked(value: unknown, allowed: boolean): Promise<Checked> {
    const checked = await super.checked(value, allowed);
    checked.warnings.push(...overlapsOf(checked.times));
    return checked;
  }
}
