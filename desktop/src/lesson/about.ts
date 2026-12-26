// What goes to YouTube with a video (docs/LESSON.md 「유튜브 자료」), apart
// from any screen: the title and the description made of a lecture, the file
// they are in, and what YouTube would not take of them.
import type { Draft } from '../draft/draft.ts';
import { chapterLines, type Chapter, type Fault, type Lesson } from './lesson.ts';

export type About = { title: string; description: string };

/** The most letters YouTube takes. */
export const MOST = { title: 100, description: 5000 };
/** A number of letters as the user is told it. */
export const lettersOf = (n: number) => n.toLocaleString('en');
/** The narrowest cover YouTube takes. */
const NARROWEST = 640;
/** The longest video an account not verified may upload. */
const UNVERIFIED_MS = 15 * 60_000;

/** `text` without what YouTube does not take, by letters that look the same. */
const taken = (text: string) => text.replaceAll('<', '＜').replaceAll('>', '＞');
const link = (url: string) => url.replaceAll('<', '%3C').replaceAll('>', '%3E');

/** The sources of `draft` that the sentences of `lesson`'s scenes name, a line each, in the order they are named. */
function sourceLines({ sources, scenes }: Draft, lesson: Lesson): string[] {
  const kept = scenes.filter(({ id }) => lesson.scenes.some((scene) => scene.id === id));
  const named = new Set(kept.flatMap(({ sentences }) => sentences.flatMap((sentence) => sentence.sources)));
  const lines = new Map<string, string>();
  for (const id of named) {
    const source = sources.find((each) => each.id === id);
    if (!source) continue;
    const { title, url } = source;
    const line = [taken(title), url && link(url)].filter(Boolean).join(' ');
    if (line && !lines.has(url ?? title)) lines.set(url ?? title, `- ${line}`);
  }
  return [...lines.values()];
}

/** What a lecture `total` milliseconds long is told of by, with the sources of the draft it was made of. */
export function aboutOf(lesson: Lesson, chapters: Chapter[], total: number, draft: Draft | null): About {
  const sources = draft ? sourceLines(draft, lesson) : [];
  const parts = [taken(chapterLines(chapters, total)).trimEnd(), sources.length ? ['근거 자료', ...sources].join('\n') : ''];
  return { title: taken(lesson.title).trim().replace(/\s+/g, ' '), description: parts.filter(Boolean).join('\n\n') };
}

/** `about` as its file has it: the title, an empty line, and the description. */
export const aboutText = ({ title, description }: About): string => `${title}\n\n${description.trimEnd()}`.trimEnd() + '\n';
/** What the file of `text` says, whatever wrote it. */
export function readAbout(text: string): About {
  const [title, ...rest] = text.replace(/^\uFEFF/, '').split(/\r?\n/);
  if (!rest[0]?.trim()) rest.shift();
  return { title: title.trim(), description: rest.join('\n').trimEnd() };
}

/** What YouTube would refuse of `about`. */
export function aboutFaults({ title, description }: About): string[] {
  const faults: string[] = [];
  if (!title) faults.push('제목이 비었습니다');
  for (const [name, text, most] of [['제목', title, MOST.title], ['설명', description, MOST.description]] as const) {
    if (text.length > most) faults.push(`${name}이 ${lettersOf(text.length)}자입니다. 유튜브는 ${lettersOf(most)}자까지 받습니다`);
    if (/[<>]/.test(text)) faults.push(`${name}에 <나 >가 있습니다. 유튜브가 받지 않습니다`);
  }
  return faults;
}

/** What there is to look at before a video of `lesson`, `total` milliseconds long, goes to YouTube. */
export function uploadHints({ video: { width, height } }: Lesson, total: number): Fault[] {
  const hints = [
    width < NARROWEST && `표지의 너비가 ${width}픽셀입니다. 유튜브는 ${NARROWEST}픽셀 이상만 받습니다`,
    width * 9 !== height * 16 && '영상이 16:9가 아니어서 표지의 가장자리에 빈 곳이 생길 수 있습니다',
    total > UNVERIFIED_MS && '15분이 넘는 영상은 확인을 마친 유튜브 계정에서만 올릴 수 있습니다',
  ];
  return hints.flatMap((message) => (message ? [{ scene: null, message }] : []));
}
