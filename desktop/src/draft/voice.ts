// The voice of a draft (docs/VOICE.md at the top of the repository), apart
// from any screen: which sentence is which, and the lecture their voices are
// made into. Where a voice came from is not asked here.
import { SCENE, TOP, type Fields } from '../lesson/lesson.ts';
import { readDraft, type Draft, type Voice } from './draft.ts';

/** A sentence by what is read, and which of those that read alike in the lecture it is. */
export type Spoken = { say: string; nth: number };
/** A sentence's voice: its file, the milliseconds of it that are kept, and what is wrong with it (src-tauri/src/lesson/voice.rs). */
export type Part = { file: string; from: number; to: number; wrong: 'empty' | 'quiet' | 'clipped' | null };

/** What there is of a draft's voice (src-tauri/src/lesson/voice.rs): that of each sentence, the files of the scenes' voices, the lecture there, and what the app last made one of. */
export type Voiced = { parts: (Part | null)[]; files: string[]; lesson: { path: string; text: string; stamp: string } | null; made: string | null };

/** The quiet between two sentences, in milliseconds. */
export const BETWEEN = 350;

/** The sentences of each scene of `draft`. */
export function spokenOf({ scenes }: Draft): Spoken[][] {
  const seen = new Map<string, number>();
  return scenes.map(({ sentences }) =>
    sentences.map(({ say }) => {
      const nth = seen.get(say) ?? 0;
      seen.set(say, nth + 1);
      return { say, nth };
    }),
  );
}

/** When each of `parts` is said in the voice they are made into. */
export function spansOf(parts: Part[]): Voice['spans'] {
  let at = 0;
  return parts.map(({ from, to }) => {
    const span = { from: at, length: to - from };
    at += span.length + BETWEEN;
    return span;
  });
}

/** The names Windows keeps for itself, whatever follows them. */
const KEPT = /^(con|prn|aux|nul|com\d|lpt\d)(\.|$)/i;

/** The files of the voices of the scenes `ids`, none of them one of `taken`; `tidy` makes a name both systems take. */
export function filesOf(ids: string[], taken: string[], tidy: (id: string) => string): string[] {
  // neither system tells large letters from small, nor macOS a Hangul whole from one taken apart
  const keyOf = (name: string) => name.normalize('NFC').toLowerCase();
  const used = new Set(taken.map(keyOf));
  return ids.map((id) => {
    const tidied = tidy(id) || 'scene';
    const name = KEPT.test(tidied) ? `_${tidied}` : tidied;
    let file = `${name}.wav`;
    for (let n = 2; used.has(keyOf(file)); n++) file = `${name}-${n}.wav`;
    used.add(keyOf(file));
    return `audio/${file}`;
  });
}

/** The fields of `names` alone, in that order. */
export const only = (names: string[], fields: Fields): Fields => Object.fromEntries(names.flatMap((name) => (fields[name] === undefined ? [] : [[name, fields[name]]])));

/** The lesson.json of the draft `value` with the voices `parts` of its scenes' sentences, made into `files`. */
export function lectureOf(value: unknown, parts: Part[][], files: string[]): Fields {
  const voices = parts.map((of, i) => ({ spans: spansOf(of), audio: files[i] }));
  const { lecture } = readDraft(value, undefined, voices);
  // what the app does not know of stays the draft's
  return only(TOP, { ...lecture, scenes: (lecture.scenes as Fields[]).map((scene) => only(SCENE, scene)) });
}
