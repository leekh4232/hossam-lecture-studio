// What changed in a draft since the user approved it (docs/DRAFT.md 「승인」),
// apart from any screen: by what each says and not how it is written, so that
// neither the order of its fields, nor what the app does not know of, nor a
// note takes an approval back.
import { isFields, isText, QUIZ, SCENE, STEP, TARGET, VIDEO, type Fields } from '../lesson/lesson.ts';
import { SENTENCE, SOURCE, VOICED } from './draft.ts';

/** The draft approved as it was, when, and the seal of its document (src-tauri/src/lesson/approve.rs). */
export type Approval = { at: number; draft: string; files: string };
export type Standing = {
  /** The seal of the document now; null with `wrong`, or while there is none. */
  files: string | null;
  wrong: string | null;
  approval: Approval | null;
  /** Whether there are voices or a lecture made of it. */
  voiced: boolean;
};
/** What changed of the whole, as the user is told it, and in which scenes. */
export type Changes = { whole: string[]; scenes: Set<string> };

type Clean = (value: unknown) => unknown;
/** Has of a value the fields of `names` alone, in that order, some of them through their own. */
const only = (names: string[], inner: Record<string, Clean> = {}): Clean => (value) =>
  isFields(value) ? names.filter((name) => value[name] !== undefined).map((name) => [name, inner[name] ? inner[name](value[name]) : value[name]]) : value;
const each = (clean: Clean): Clean => (value) => (Array.isArray(value) ? value.map(clean) : value);

const target = only(TARGET);
const video = only(VIDEO);
const source = only(SOURCE);
const steps = each(only([...STEP, 'on'], { target, from: target }));
const listOf = (value: unknown): Fields[] => (Array.isArray(value) ? value.filter(isFields) : []);

/** What each scene of `draft` says, by its id, with the sources its sentences name. */
function scenesOf(draft: Fields): Map<string, string> {
  const cited = each((id) => source(listOf(draft.sources).find((one) => one.id === id)) ?? id);
  const sentence = only(SENTENCE, { sources: cited });
  const say = each((one) => sentence(isFields(one) ? one : { say: one }));
  const scene = only([...SCENE.filter((name) => !VOICED.includes(name)), 'say'], { show: target, quiz: only(QUIZ), steps, say });
  return new Map(listOf(draft.scenes).flatMap((one) => (isText(one.id) ? [[one.id, JSON.stringify(scene(one))]] : [])));
}

/** Which of `now` were moved from where they stood in `was`: the fewest without which the others are in the order they were. */
function movedOf(was: string[], now: string[]): string[] {
  const both = now.filter((id) => was.includes(id));
  // the longest run in order that ends at each, and the one before it there
  const runs: { length: number; before: number }[] = [];
  both.forEach((id, i) => {
    let best = { length: 1, before: -1 };
    for (let j = 0; j < i; j++) if (was.indexOf(both[j]) < was.indexOf(id) && runs[j].length + 1 > best.length) best = { length: runs[j].length + 1, before: j };
    runs.push(best);
  });
  const kept = new Set<string>();
  let at = runs.reduce((most, { length }, i) => (length > (runs[most]?.length ?? 0) ? i : most), -1);
  for (; at >= 0; at = runs[at].before) kept.add(both[at]);
  return both.filter((id) => !kept.has(id));
}

/** What of the draft `now` is not as it was approved, `sameFiles` when its document is. */
export function changesSince(approved: string, now: unknown, sameFiles: boolean): Changes {
  const was = JSON.parse(approved) as Fields;
  const is = isFields(now) ? now : {};
  const [before, after] = [scenesOf(was), scenesOf(is)];
  const whole: string[] = [];
  if (was.title !== is.title) whole.push('강의 제목이 바뀌었습니다');
  if (JSON.stringify(video(was.video)) !== JSON.stringify(video(is.video))) whole.push('영상의 크기나 배경이 바뀌었습니다');
  const sameDocument = sameFiles && was.document === is.document;
  if (!sameDocument) whole.push('문서나 그 옆의 파일이 바뀌었습니다');
  // known by no id of its own, one of them is in neither list
  if (Array.isArray(is.scenes) && is.scenes.length !== after.size) whole.push('id가 없거나 다른 장면과 같은 장면이 있습니다');
  for (const id of before.keys()) if (!after.has(id)) whole.push(`장면 「${id}」이(가) 없어졌습니다`);
  const changed = sameDocument ? [...after].flatMap(([id, says]) => (before.get(id) === says ? [] : [id])) : [...after.keys()];
  return { whole, scenes: new Set([...changed, ...movedOf([...before.keys()], [...after.keys()])]) };
}
