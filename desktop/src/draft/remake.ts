// A lecture made again of its draft (docs/VOICE.md 「음성에서 강의까지」),
// apart from any screen: which of its scenes are the draft's and which stay
// as the user changed them in the scene editor. What each was made of is kept
// beside the voices (`Making`), as neither file tells that by itself.
import { isNumber } from '../ink/steps.ts';
import { isFields, isText, SCENE, type Fields } from '../lesson/lesson.ts';
import { readDraft, type Voice } from './draft.ts';
import { filesOf, lectureOf, only, spansOf, type Part } from './voice.ts';

/** What a lecture was made of. */
export type Making = {
  /** Of the draft: what is said of the whole, and the order of its scenes. */
  whole: Fields;
  order: string[];
  /** The scenes as they were made, by their ids: what the draft said of each, the scene, and its voices. */
  scenes: Record<string, { draft: string; lesson: Fields; parts: Part[] }>;
  /** The files of the voices that are the app's to write over. */
  files: string[];
};
/** The making that `text` tells of; null for none, or one that is not whole. */
export function makingOf(text: string | null): Making | null {
  const made = fieldsOf(text);
  if (!made || !isFields(made.whole) || !isFields(made.scenes) || ![made.order, made.files].every((list) => Array.isArray(list) && list.every(isText))) return null;
  const whole = Object.values(made.scenes).every((scene) => isFields(scene) && isText(scene.draft) && isFields(scene.lesson) && Array.isArray(scene.parts));
  return whole ? (made as Making) : null;
}

/** The fields in the JSON `text`, also behind the mark (BOM) that some editors of Windows put first; null for none. */
export function fieldsOf(text: string | null): Fields | null {
  try {
    const value: unknown = JSON.parse((text ?? 'null').replace(/^\uFEFF/, ''));
    return isFields(value) ? value : null;
  } catch {
    return null;
  }
}

/** The draft with the voices of its sentences, and what is there already: the lecture, what it was made of, and the files of its voices. */
export type Remake = { value: unknown; parts: Part[][]; lesson: Fields | null; made: Making | null; files: string[] };

const WHOLE = ['title', 'document', 'video'];
const same = (a: unknown, b: unknown) => JSON.stringify(a) === JSON.stringify(b);
const listOf = (lesson: Fields | null): Fields[] => (Array.isArray(lesson?.scenes) ? lesson.scenes.filter((scene) => isFields(scene) && isText(scene.id)) : []);
const idOf = (scene: Fields) => scene.id as string;

/** What the draft `value` says of each scene that the lecture is made of: not its sources, nor what is to be looked at. */
function saysOf(value: unknown): Map<string, string> {
  const { draft, lecture } = readDraft(value);
  return new Map(draft.scenes.map(({ id, sentences }, i) => [id, JSON.stringify([sentences.map(({ say }) => say), only(SCENE, (lecture.scenes as Fields[])[i])])]));
}

/** The scenes changed in the scene editor since they were made that changed in the draft too, or are gone from it. */
export function clashesOf({ value, lesson, made }: Remake): { id: string; gone: boolean }[] {
  const says = saysOf(value);
  return listOf(lesson).flatMap((scene) => {
    const was = made?.scenes[idOf(scene)];
    const now = says.get(idOf(scene));
    return was && now !== was.draft && !same(scene, was.lesson) ? [{ id: idOf(scene), gone: now === undefined }] : [];
  });
}

/** `scene` with its captions and marks where their sentences, once at `was`, are `now`. */
function moved(scene: Fields, was: Voice['spans'], now: Voice['spans']): Fields {
  if (same(was, now)) return scene;
  const at = (ms: unknown): unknown => {
    if (typeof ms !== 'number') return ms;
    const i = Math.max(0, was.findLastIndex(({ from }) => from <= ms));
    const past = ms - was[i].from;
    // in the quiet after a sentence it is as long after it, but not in the next
    const { from, length } = now[i];
    const to = past <= was[i].length ? from + (past * length) / was[i].length : from + length + past - was[i].length;
    return Math.round(Math.min(to, now[i + 1]?.from ?? Infinity));
  };
  const shift = (list: unknown) =>
    Array.isArray(list)
      ? list.map((each: Fields) => {
          const times = Object.fromEntries(['start_ms', 'end_ms'].flatMap((name) => (each[name] === undefined ? [] : [[name, at(each[name])]])));
          // a stroke is written as fast as it was, and goes no sooner than it is written
          if (isNumber(times.end_ms) && isNumber(each.duration_ms)) times.end_ms = Math.max(times.end_ms, Number(times.start_ms) + Math.max(1, each.duration_ms));
          return { ...each, ...times };
        })
      : list;
  return { ...scene, ...only(['captions', 'steps'], { captions: shift(scene.captions), steps: shift(scene.steps) }) };
}

/** `list` with those of `other` it lacks, each after the one it follows there. */
function joined(list: string[], other: string[]): string[] {
  const all = [...list];
  other.forEach((id, i) => {
    if (!all.includes(id)) all.splice(i ? all.indexOf(other[i - 1]) + 1 : 0, 0, id);
  });
  return all;
}

/**
 * The lecture made again: its lesson.json, the voices to make for it, and
 * what it is made of. The scenes `kept` of those that clash stay as they are
 * with the voices they have.
 */
export function remade({ value, parts, lesson, made: last, files }: Remake, kept: Set<string>, tidy: (id: string) => string): { lesson: Fields; voices: { file: string; parts: Part[] }[]; made: Making } {
  // one the app did not make is made anew as a whole
  const was = lesson && last;
  const now = new Map(was ? listOf(lesson).map((scene) => [idOf(scene), scene]) : []);
  const says = saysOf(value);
  const order = [...says.keys()];
  const gone = (id: string) => !!was?.scenes[id] && !now.has(id);
  const built = order.filter((id) => !gone(id) && !kept.has(id));
  // one the user put in the lecture alone, or kept though it is gone from the draft
  const alone = [...now.keys()].filter((id) => !says.has(id) && (!was!.scenes[id] || kept.has(id)));
  // the voices of the app's own are written over, but for those still said
  const own = last?.files ?? [];
  const still = [...kept, ...alone].map((id) => now.get(id)!.audio);
  const taken = files.filter((name) => !own.includes(`audio/${name}`) || still.includes(`audio/${name}`));
  const named = new Map(filesOf(built, taken, tidy).map((file, i) => [built[i], file]));
  const fresh = lectureOf(value, parts, order.map((id) => named.get(id) ?? ''));

  const scenes = new Map<string, Fields>();
  const made: Making = { whole: only(WHOLE, value as Fields), order, scenes: {}, files: [...new Set([...own, ...named.values()])] };
  const voices: { file: string; parts: Part[] }[] = [];
  order.forEach((id, i) => {
    const before = was?.scenes[id];
    if (before && (gone(id) || kept.has(id))) {
      // told of again the next time, as it is not what the draft says
      made.scenes[id] = before;
      if (kept.has(id)) scenes.set(id, now.get(id)!);
      return;
    }
    const audio = named.get(id)!;
    const draft = says.get(id)!;
    const again = (scene: Fields) => ({ ...moved(scene, spansOf(before!.parts), spansOf(parts[i])), audio });
    const unchanged = before?.draft === draft;
    const scene = unchanged ? again(before.lesson) : (fresh.scenes as Fields[])[i];
    made.scenes[id] = { draft, lesson: scene, parts: parts[i] };
    scenes.set(id, unchanged ? again(now.get(id)!) : scene);
    voices.push({ file: audio, parts: parts[i] });
  });
  for (const id of alone) scenes.set(id, now.get(id)!);

  const both = (ids: string[], others: string[]) => ids.filter((id) => others.includes(id));
  const inOrder = !was || same(both(was.order, order), both(order, was.order));
  const lists = [order, [...now.keys()]].map((ids) => ids.filter((id) => scenes.has(id)));
  const ids = inOrder && was ? joined(lists[1], lists[0]) : joined(lists[0], lists[1]);
  const whole = Object.fromEntries(WHOLE.map((name) => [name, was && same(was.whole[name], made.whole[name]) ? lesson![name] : made.whole[name]]));
  return { lesson: { ...(was ? lesson : fresh), ...whole, scenes: ids.map((id) => scenes.get(id)!) }, voices, made };
}
