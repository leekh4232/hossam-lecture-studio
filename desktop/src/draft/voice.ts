// The voice of a draft (docs/VOICE.md at the top of the repository), apart
// from any screen: which sentence is which, and the lecture their voices are
// made into. Where a voice came from is not asked here.
import { SCENE, TOP, type Fields } from '../lesson/lesson.ts';
import { readDraft, type Draft, type Voice } from './draft.ts';

/** A sentence by what is read, and which of those that read alike in the lecture it is. */
export type Spoken = { say: string; nth: number };
/** A voice the computer speaks in (src-tauri/src/speech/tool.rs): the user's, or the one that comes with the model. */
export type Computer = 'own' | 'preset';
/** A sentence's voice: its file, the milliseconds of it that are kept, what is wrong with it, what is heard in it where that differs, and whether the user read it (src-tauri/src/lesson/voice.rs). */
export type Part = { file: string; from: number; to: number; wrong: 'empty' | 'quiet' | 'clipped' | 'differs' | null; heard: string | null; mic: boolean };

/** What `wrong` is with a voice, for the user to do something about; `heard` is what is heard in it. */
export function wrongSaid(wrong: Part['wrong'], heard: string | null = null): string {
  if (!wrong) return '';
  return {
    empty: '목소리가 들리지 않아 남기지 않았습니다. 마이크를 확인하고 다시 녹음하세요',
    quiet: '소리가 작습니다. 마이크에 더 가까이 대고 다시 녹음하는 것이 좋습니다',
    clipped: '소리가 찢어졌습니다. 마이크에서 조금 떨어져 다시 녹음하는 것이 좋습니다',
    differs: `받아쓴 글이 대본과 다릅니다. 들어 보고 그대로 쓰거나 다시 만드세요: 「${heard}」`,
  }[wrong];
}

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
