// A class as it was given, kept as a lecture file (docs/LESSON.md 「수업을
// 강의로 저장하기」), apart from any screen: when its pages turned and its
// lines were written, as told while it went on, and the scenes that come of
// it. What was told is written down line by line, so that a class cut off is
// made into its lecture from the same notes.
import { THICKEST, type Stroke } from '../lesson/stroke.ts';

/** The page shown, or the slide after so many clicks, from `t` milliseconds of the sound on. */
export type Place = { t: number; page: number; click: number };
/** A line written from `t` on, as a stroke of a lecture has it: its points' times count from there. */
export type Written = { t: number; ink: number; page: number; pen: Stroke['pen']; color: string; width: number; points: Stroke['points'] };
/** The lines of these numbers gone at `t`: erased, undone, or let go of with their slide. */
export type Gone = { t: number; gone: number[] };
export type Note = Place | Written | Gone;
/** The first line of the notes: what is said of the whole. */
export type Head = { title: string; document: string };

/** What a scene's voice is cut from: milliseconds of the class's sound. */
export type Cut = { file: string; from: number; to: number };

/** A page stayed on shorter than this makes no scene, in milliseconds. */
const SHORTEST = 500;

/** Which milliseconds of the sound a time of the computer's clock was at: the time paused is left out. */
export class Clock {
  private readonly spans: { from: number; ms: number; on: boolean }[] = [];

  go(at: number): void {
    this.spans.push({ from: at, ms: this.spans.at(-1)?.ms ?? 0, on: true });
  }

  /** Paused at `at`, with `ms` of sound until then. */
  pause(at: number, ms: number): void {
    this.spans.push({ from: at, ms, on: false });
  }

  private spanAt(at: number): number {
    return this.spans.findLastIndex(({ from }) => from <= at);
  }

  /** Whether it was not paused; what is told before the start counts from there. */
  on(at: number): boolean {
    return this.spans[this.spanAt(at)]?.on ?? true;
  }

  ms(at: number): number {
    const i = this.spanAt(at);
    if (i < 0) return 0;
    const { from, ms, on } = this.spans[i];
    return on ? Math.min(ms + at - from, this.spans[i + 1]?.ms ?? Infinity) : ms;
  }
}

/** The notes of `text`, a line each; one cut off as it was written is left out. */
export function notesOf(text: string): { head: Head; notes: Note[] } {
  const [head, ...notes] = text.split('\n').flatMap((line) => {
    try {
      return [JSON.parse(line)];
    } catch {
      return [];
    }
  });
  return { head, notes };
}

/** The scenes' ids and files: s001, s002 … */
const nameOf = (i: number) => `s${String(i + 1).padStart(3, '0')}`;

type Visit = { from: number; to: number; page: number; click: number };

/** The pages shown one after another in `total` milliseconds, each only once it changed. */
function visitsOf(notes: Note[], total: number): Visit[] {
  const visits: Visit[] = [];
  const places = notes.filter((note): note is Place => !('ink' in note) && !('gone' in note)).sort((a, b) => a.t - b.t);
  for (const { t, page, click } of places) {
    const last = visits.at(-1);
    if (last && last.page === page && last.click === click) continue;
    const from = last ? Math.min(Math.round(t), total) : 0;
    if (last) last.to = from;
    visits.push({ from, to: total, page, click });
  }
  return visits;
}

/** The scenes of `visits`: the sound of a page passed by goes before the next one's, or after the last's. */
function scenesOf(visits: Visit[]): Visit[] {
  const scenes: Visit[] = [];
  let from = 0;
  for (const visit of visits) {
    if (visit.to - visit.from < SHORTEST) continue;
    const last = scenes.at(-1);
    // back on the page it was on, as one was only passed by
    if (last && last.page === visit.page && last.click === visit.click) last.to = visit.to;
    else scenes.push({ ...visit, from });
    from = visit.to;
  }
  if (!scenes.length) return visits.slice(-1).map((visit) => ({ ...visit, from: 0 }));
  scenes.at(-1)!.to = visits.at(-1)!.to;
  return scenes;
}

const inPage = ([x, y]: Stroke['points'][number]) => x >= 0 && x <= 1 && y >= 0 && y <= 1;

/** The lesson.json of a class of `total` milliseconds, and where its scenes' voices are in its sound. */
export function lessonOf({ title, document }: Head, notes: Note[], total: number): { lesson: object; cuts: Cut[] } {
  const visits = visitsOf(notes, total);
  const goneAt = new Map(notes.flatMap((note) => ('gone' in note ? note.gone.map((id): [number, number] => [id, Math.round(note.t)]) : [])));
  const lines = notes
    .filter((note): note is Written => 'ink' in note)
    .sort((a, b) => a.t - b.t)
    .flatMap(({ t, ink, page, pen, color, width, points }) => {
      const from = Math.round(t);
      // a line still being written as the page turned ends there
      const until = visits.find((visit) => visit.to > from)?.to ?? total;
      const kept = points.map(([x, y, ms]): Stroke['points'][number] => [x, y, Math.round(ms)]).filter(([, , ms]) => from + ms <= until);
      if (!kept.some(inPage)) return [];
      return [{ from, to: from + kept.at(-1)![2], gone: goneAt.get(ink) ?? Infinity, page, look: { pen, color, width: Math.min(width, THICKEST) }, points: kept }];
    });

  const scenes = scenesOf(visits);
  return {
    cuts: scenes.map(({ from, to }, i) => ({ file: `audio/${nameOf(i)}.wav`, from, to })),
    lesson: {
      format: 'hossam-lecture',
      version: 1,
      title,
      document,
      scenes: scenes.map(({ from, to, page, click }, i) => {
        const steps = lines
          .filter((line) => line.page === page && line.from < to && line.gone > from)
          .map((line) => {
            // there before the scene, or written in it
            const there = line.from < from;
            const start_ms = there ? 0 : line.from - from;
            const duration_ms = there ? 0 : line.to - line.from;
            const end_ms = line.gone < to ? { end_ms: Math.max(line.gone - from, start_ms + duration_ms, start_ms + 1) } : {};
            return { do: 'ink', ...line.look, start_ms, duration_ms, ...end_ms, points: there ? line.points.map(([x, y]) => [x, y, 0]) : line.points };
          });
        return { id: nameOf(i), page, ...(click ? { click } : {}), audio: `audio/${nameOf(i)}.wav`, ...(steps.length ? { steps } : {}), lead_ms: 0, tail_ms: 0 };
      }),
    },
  };
}
