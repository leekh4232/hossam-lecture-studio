// What the app looks for in a lecture on its own (docs/LESSON.md 「자동 점검」),
// apart from any screen, by the times of its scenes and the words they show:
// the text cut off, which is sure, and what a person should look at, which is
// only likely. None of it keeps a lecture from its video, nor a draft from
// being approved.
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import type { Shape } from '../ink/marks.ts';
import { linesAt } from '../ink/steps.ts';
import { captionsOf, type Caption, type Fault, type Mark, type Timed, type Video } from './lesson.ts';
import type { Word } from './load.ts';

/** What a scene shows to read: how large it is, its pixels in the video, a CSS pixel in its units, its words, and those cut off. */
export type Page = { size: [number, number]; scale: number; unit: number; words: Word[]; cut: string[] };
/** The box of the subtitle `text` on the video. */
export type Box = (text: string) => Rect;

/** How large what is of `width`×`height` goes on the video. */
export const scaleOf = ([width, height]: [number, number], video: Video) => Math.min(video.width / width, video.height / height);

/** The letters of `text`, its marks among them. */
export const lettersOf = (text: string): number => [...text.replace(/\s/g, '')].length;
/** The most letters of a sentence. */
export const MOST_LETTERS = 60;
/** The least time a letter takes to say, and the most, with that of a pause: far from any voice heard so far (100 to 230 a letter). */
const LEAST_MS = 70;
const [PAUSE_MS, MOST_MS] = [2000, 300];
/** The fewest letters whose time says anything. */
const FEW = 5;
/** How far from what is said of its target a mark may start. */
const OFF_MS = 1000;
/** The least height of a line of text, of that of the video. */
const SMALL = 0.02;
/** How much of a page is small before it is told of. */
const MOSTLY = 0.5;
/** How much of a word is under a subtitle before it is hidden. */
const HIDDEN = 0.3;
/** How many letters are told of the words found. */
const TOLD = 40;

const areaOf = (rects: Rect[]) => rects.reduce((sum, [left, top, right, bottom]) => sum + Math.max(0, right - left) * Math.max(0, bottom - top), 0);
const shared = (some: Rect[], others: Rect[]) =>
  areaOf(some.flatMap((a) => others.map((b): Rect => [Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.min(a[3], b[3])])));
const secondsOf = (ms: number) => `${Math.round(ms / 100) / 10}초`;
/** The `words` as they are told of: the first of them. */
const quoted = (words: string[]) => {
  const all = words.join(' ');
  return all.length > TOLD ? `「${all.slice(0, TOLD)}…」(단어 ${words.length}개)` : `「${all}」`;
};
const ownOf = ({ scene, marks }: Timed) => marks.filter(({ step }) => scene.steps.includes(step));

/** The voices far too long or short for what they say, and the subtitles of too many letters. */
export function voicesOf(times: Timed[]): Fault[] {
  return times.flatMap(({ scene: { id, audio, text, captions }, voice_ms }) => {
    const said = captions ?? (text.trim() ? [{ start_ms: 0, end_ms: voice_ms, text }] : []);
    return said.flatMap(({ start_ms, end_ms, text }, n) => {
      const where = captions ? `${n + 1}번째 자막` : '대본';
      const letters = lettersOf(text);
      const ms = Math.min(end_ms, voice_ms) - start_ms;
      // a digit or a Latin letter is read as up to three
      const read = letters + 2 * (text.match(/[0-9A-Za-z]/g)?.length ?? 0);
      const found: Fault[] = [];
      if (captions && letters > MOST_LETTERS) found.push({ scene: id, message: `${where}이 ${letters}자로 깁니다(${MOST_LETTERS}자 안쪽 권장)` });
      if (!audio || ms <= 0 || letters < FEW) return found;
      const off = ms < letters * LEAST_MS ? '짧습니다. 빠진 말이 있는지' : ms > PAUSE_MS + read * MOST_MS ? '깁니다. 늘어지거나 빈 곳이 있는지' : null;
      if (off) found.push({ scene: id, message: `${where}의 음성(${secondsOf(ms)})이 글(${letters}자)에 견주어 ${off} 들어 보세요` });
      return found;
    });
  });
}

/** The marks seen at one time whose targets lie on more than half of the smaller; an arrow only points at its own. */
export function overlapsOf(times: Timed[]): Fault[] {
  const nameOf = ({ step, at }: Mark, { scene }: Timed) => (scene.steps.includes(step) ? `${at + 1}번째 판서` : '앞 장면에서 남긴 판서');
  return times.flatMap((timed) => {
    const marks = timed.marks.filter(({ shape, rects }) => shape !== 'arrow' && rects.length);
    return marks.flatMap((mark, i) =>
      marks.slice(i + 1).flatMap((other) => {
        // two of the scene before are told of there
        if (![mark, other].some(({ step }) => timed.scene.steps.includes(step))) return [];
        const together = mark.begin < other.end && other.begin < mark.end;
        if (!together || shared(mark.rects, other.rects) <= Math.min(areaOf(mark.rects), areaOf(other.rects)) / 2) return [];
        return [{ scene: timed.scene.id, message: `${nameOf(mark, timed)}와 ${nameOf(other, timed)}의 대상이 겹칩니다` }];
      }),
    );
  });
}

/** How far `points` go within `box`, in steps of `step`. */
function lengthIn(points: [number, number][], [left, top, right, bottom]: Rect, step: number): number {
  let length = 0;
  points.slice(1).forEach(([x1, y1], i) => {
    const [x0, y0] = points[i];
    const far = Math.hypot(x1 - x0, y1 - y0);
    const pieces = Math.max(1, Math.ceil(far / step));
    for (let k = 0; k < pieces; k++) {
      const t = (k + 0.5) / pieces;
      const [x, y] = [x0 + (x1 - x0) * t, y0 + (y1 - y0) * t];
      if (x > left && x < right && y > top && y < bottom) length += far / pieces;
    }
  });
  return length;
}

/** The marks whose lines go through words other than those they are of. A highlight hides nothing, and a stroke is where a person drew it. */
export function crossingsOf(timed: Timed, { words, unit }: Page): Fault[] {
  return ownOf(timed).flatMap(({ shape, at, rects, from, seed }) => {
    if (shape === 'ink' || shape === 'highlight' || !rects.length) return [];
    const lines = linesAt(shape as Shape, rects, from, unit, seed, 1);
    const meant = from ? [...rects, from] : rects;
    const crossed = words.filter((word) => {
      if (shared(word.rects, meant) > areaOf(word.rects) / 4) return false;
      return word.rects.some(([left, top, right, bottom]) => {
        const high = bottom - top;
        // where its letters are, without the room over and under them
        const letters: Rect = [left, top + high / 4, right, bottom - high / 4];
        return lines.some(({ points }) => lengthIn(points as [number, number][], letters, unit) > Math.min(high * 0.45, (right - left) * 0.8));
      });
    });
    return crossed.length ? [{ scene: timed.scene.id, message: `${at + 1}번째 판서가 대상이 아닌 글을 지나갑니다: ${quoted(crossed.map(({ text }) => text))}` }] : [];
  });
}

/** The marks that start well before or after their own words are said, by the sentences `said` of the scene, from the start of its voice; what is not said word for word tells nothing. */
export function mistimedOf(timed: Timed, said: Caption[]): Fault[] {
  const plain = (text: string) => text.replace(/\s/g, '').toLowerCase();
  return ownOf(timed).flatMap(({ step, at, begin }) => {
    const words = step.do === 'ink' ? '' : plain(step.target?.text ?? '');
    const saying = words.length > 1 ? said.filter(({ text }) => plain(text).includes(words)) : [];
    if (!saying.length) return [];
    const start = begin - timed.voice;
    const early = Math.min(...saying.map(({ start_ms }) => start_ms)) - start;
    const late = start - Math.max(...saying.map(({ end_ms }) => end_ms));
    if (Math.max(early, late) <= OFF_MS) return [];
    return [{ scene: timed.scene.id, message: `${at + 1}번째 판서가 대상을 말하는 문장보다 ${early > 0 ? `${secondsOf(early)} 일찍` : `${secondsOf(late)} 늦게`} 시작합니다` }];
  });
}

/** How high the lines at `rects` are on the video, of its height. */
const highOf = (rects: Rect[], { scale }: Page, { height }: Video) => (Math.max(...rects.map(([, top, , bottom]) => bottom - top)) * scale) / height;
/** Whether a word is a formula: how high it is says nothing of how large its letters are, as `$x$` is lower than a line. */
const isFormula = ({ text }: Word) => /^(\$|\\[([])/.test(text);
const percent = (part: number) => `${(part * 100).toFixed(1)}%`;

/** The page of `timed` when most of its letters are small on the video. */
export function smallOf(timed: Timed, page: Page, video: Video): Fault[] {
  const letters = (some: Word[]) => some.reduce((sum, { text }) => sum + text.length, 0);
  const words = page.words.filter((word) => !isFormula(word));
  const small = words.filter(({ rects }) => highOf(rects, page, video) < SMALL);
  if (letters(small) <= letters(words) * MOSTLY) return [];
  const { text, rects } = small[small.length >> 1];
  return [{ scene: timed.scene.id, message: `글이 작습니다. 절반 넘는 글의 줄 높이가 영상 높이의 ${percent(SMALL)}보다 낮습니다(「${text}」 ${percent(highOf(rects, page, video))})` }];
}

/** The marks of texts small on the video. */
export function smallTargetsOf(timed: Timed, page: Page, video: Video): Fault[] {
  return ownOf(timed).flatMap(({ step, at, rects }) => {
    if (step.do === 'ink' || step.target?.text === undefined || !rects.length || highOf(rects, page, video) >= SMALL) return [];
    if (page.words.some((word) => isFormula(word) && shared(word.rects, rects))) return [];
    return [{ scene: timed.scene.id, message: `${at + 1}번째 판서의 대상 글이 작습니다(줄 높이가 영상 높이의 ${percent(highOf(rects, page, video))})` }];
  });
}

/** The words the subtitles of a scene go over, when they are drawn on the video. */
export function hiddenOf(timed: Timed, { words, scale, size }: Page, { width, height }: Video, boxOf: Box): Fault[] {
  const [left, top] = [(width - size[0] * scale) / 2, (height - size[1] * scale) / 2];
  const boxes = captionsOf([timed]).map(({ text }) => boxOf(text));
  const under = words.filter(({ rects }) => {
    const seen = rects.map(([x0, y0, x1, y1]): Rect => [left + x0 * scale, top + y0 * scale, left + x1 * scale, top + y1 * scale]);
    return boxes.some((box) => shared(seen, [box]) > areaOf(seen) * HIDDEN);
  });
  return under.length ? [{ scene: timed.scene.id, message: `자막을 영상 안에 넣으면 글을 가립니다: ${quoted(under.map(({ text }) => text))}` }] : [];
}

/** The `words` of a PDF's page of `size` that go past its sides. It gives no letter wholly out of the page, so one over a side is the last of a word cut. */
export function cutOf(words: Word[], [width, height]: [number, number]): string[] {
  return words.flatMap(({ text, rects }) => {
    const cut = rects.some(([left, top, right, bottom]) => {
      const high = bottom - top;
      return Math.max(-left, right - width) > high * 0.1 || Math.max(-top, bottom - height) > high * 0.4;
    });
    return cut ? [text] : [];
  });
}

/** All there is to tell of `times`, each with what it shows, or null for none, and the sentences said in it. A text cut off is told once a page. */
export function looksOf(times: Timed[], pages: (Page | null)[], said: Caption[][], video: Video, boxOf: Box): { warnings: Fault[]; hints: Fault[] } {
  const warnings: Fault[] = [];
  const hints = [...voicesOf(times), ...overlapsOf(times)];
  const told = new Set<string>();
  const once = (page: number, faults: Fault[]) =>
    faults.filter(({ message }) => {
      const key = `${page} ${message}`;
      return !told.has(key) && told.add(key);
    });
  times.forEach((timed, i) => {
    const page = pages[i];
    hints.push(...mistimedOf(timed, said[i]));
    if (!page) return;
    const { id, page: number } = timed.scene;
    const cut = page.cut.filter((word) => !told.has(`${number} ${word}`));
    for (const word of cut) told.add(`${number} ${word}`);
    if (cut.length) warnings.push({ scene: id, message: `글이 화면에서 잘립니다: ${quoted(cut)}` });
    hints.push(...crossingsOf(timed, page), ...smallTargetsOf(timed, page, video), ...once(number, smallOf(timed, page, video)), ...once(number, hiddenOf(timed, page, video, boxOf)));
  });
  const order = new Map(times.map(({ scene }, i) => [scene.id, i]));
  return { warnings, hints: hints.sort((a, b) => order.get(a.scene!)! - order.get(b.scene!)!) };
}
