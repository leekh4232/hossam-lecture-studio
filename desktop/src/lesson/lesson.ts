// A lecture file (docs/LESSON.md at the top of the repository), apart from
// any screen: what lesson.json says and what is wrong with it, when each
// scene, mark and caption comes, and its subtitles. The player and the video
// both go by the times worked out here, so that they show the same.
import { around, type Shape } from '../ink/marks.ts';
import { check, colorOf, durationOf, isColor, isCount, isNumber, keyOf, PAUSE, type Step, type Target } from '../ink/steps.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';

/** Something wrong, and the scene it is in, by its id or its number. */
export type Fault = { scene: string | null; message: string };
export type Caption = { start_ms: number; end_ms: number; text: string };
export type Video = { width: number; height: number; fps: number; background: string };
/** How a document shows: by its pages, by the slides of a deck and their clicks, or as one page that scrolls. */
export type Kind = 'pages' | 'slides' | 'flow';
export type Scene = {
  id: string;
  /** 0 where the document has none, or it was not said right, which is a fault already told. */
  page: number;
  /** How many clicks of the slide are shown. */
  click: number;
  /** What a document that scrolls is scrolled to, of this scene or the last one before that says it; null for its top. */
  show: Target | null;
  audio: string | null;
  duration_ms: number;
  text: string;
  captions: Caption[] | null;
  steps: Step[];
  keep_marks: boolean;
  lead_ms: number;
  tail_ms: number;
};
export type Lesson = { title: string; document: string; video: Video; scenes: Scene[] };

/** A mark of a lecture: from `begin` to `end` in milliseconds of the whole, once `rects` are found. */
export type Mark = { step: Step; at: number; shape: Shape; color: string; seed: number; begin: number; duration: number; end: number; rects: Rect[]; from: Rect | null };
/** A scene in its time: where it starts and its voice does, in milliseconds of the whole, and the marks on it, those kept from the one before first. */
export type Timed = { scene: Scene; start: number; length: number; voice: number; voice_ms: number; marks: Mark[] };

type Fields = Record<string, unknown>;
const isFields = (value: unknown): value is Fields => typeof value === 'object' && value !== null && !Array.isArray(value);
const isText = (value: unknown): value is string => typeof value === 'string' && value.trim() !== '';
const isTime = (value: unknown): value is number => isNumber(value) && value >= 0;

const TOP = ['format', 'version', 'title', 'document', 'video', 'scenes'];
const VIDEO = ['width', 'height', 'fps', 'background'];
const SCENE = ['id', 'page', 'click', 'show', 'audio', 'duration_ms', 'text', 'captions', 'steps', 'keep_marks', 'lead_ms', 'tail_ms'];
const STEP = ['do', 'id', 'page', 'target', 'from', 'start_ms', 'duration_ms', 'color', 'ids'];
/** What says where a scene is in each kind of document; the others are not used there. */
const PLACE = { pages: ['page'], slides: ['page', 'click'], flow: ['show'] };
const KINDS = { pages: 'PDF', slides: 'Slidev', flow: 'md, ipynb, html' };
const TARGET = ['text', 'nth', 'picture', 'area'];
const CAPTION = ['start_ms', 'end_ms', 'text'];
/** The longest and shortest side of a video, what the systems' H.264 takes. */
const SIDES = [128, 4096];

/** What `value`, the lesson.json of a document of `kind`, says, and everything wrong with it; null when it has no scenes to look at. */
export function read(value: unknown, kind: Kind = 'pages'): { lesson: Lesson | null; errors: Fault[]; warnings: Fault[] } {
  const errors: Fault[] = [];
  const warnings: Fault[] = [];
  let scene: string | null = null;
  const wrong = (message: string) => void errors.push({ scene, message });
  const known = (fields: Fields, names: string[], where = '') => {
    for (const name of Object.keys(fields)) if (!names.includes(name)) warnings.push({ scene, message: `${where}모르는 필드 「${name}」은 쓰지 않습니다` });
  };
  /** Field `name` when `right`, else `none`, telling when it is there and wrong. */
  const take = <T>(fields: Fields, name: string, right: (value: unknown) => value is T, none: T, should: string): T => {
    const said = fields[name];
    if (said === undefined) return none;
    if (right(said)) return said;
    wrong(`${name}은(는) ${should}여야 합니다`);
    return none;
  };
  const done = (lesson: Lesson | null) => ({ lesson, errors, warnings });

  if (!isFields(value)) {
    wrong('lesson.json이 { }로 된 자료가 아닙니다');
    return done(null);
  }
  known(value, TOP);
  if (value.format !== 'hossam-lecture') wrong('format이 "hossam-lecture"가 아닙니다');
  if (value.version !== 1) wrong(`이 앱은 version 1만 엽니다. 파일의 version: ${JSON.stringify(value.version) ?? '없음'}`);
  if (!isText(value.title)) wrong('title(강의 제목)이 없습니다');
  if (!isText(value.document)) wrong('document(보여 줄 문서)가 없습니다');

  const said = value.video === undefined ? {} : value.video;
  if (!isFields(said)) wrong('video는 { }로 적어야 합니다');
  const size = isFields(said) ? said : {};
  known(size, VIDEO, 'video의 ');
  const isSide = (side: unknown): side is number => isCount(side) && side % 2 === 0 && side >= SIDES[0] && side <= SIDES[1];
  const isRate = (fps: unknown): fps is number => isCount(fps) && fps <= 60;
  const side = `${SIDES[0]}에서 ${SIDES[1]} 사이의 짝수`;
  const video: Video = {
    width: take(size, 'width', isSide, 1920, side),
    height: take(size, 'height', isSide, 1080, side),
    fps: take(size, 'fps', isRate, 30, '1에서 60 사이의 정수'),
    background: take(size, 'background', isColor, '#ffffff', '"#ffffff"처럼 적은 색이'),
  };

  if (!Array.isArray(value.scenes) || !value.scenes.length) {
    wrong('scenes(장면 목록)가 없거나 비었습니다');
    return done(null);
  }
  const ids = new Set<string>();
  let shown: Target | null = null;
  const scenes = value.scenes.map((each: unknown, i): Scene => {
    scene = `${i + 1}번째 장면`;
    if (!isFields(each)) wrong('장면은 { }로 적어야 합니다');
    const fields = isFields(each) ? each : {};
    if (!isText(fields.id)) wrong('id가 없습니다');
    else {
      scene = fields.id;
      if (ids.has(scene)) wrong('같은 id의 장면이 또 있습니다');
      ids.add(scene);
    }
    known(fields, SCENE);
    const paged = kind !== 'flow';
    if (paged && !isCount(fields.page)) wrong('page(쪽 번호)를 1 이상의 정수로 적어야 합니다');
    for (const name of ['page', 'click', 'show']) if (fields[name] !== undefined && !PLACE[kind].includes(name)) warnings.push({ scene, message: `${name}은(는) ${KINDS[kind]} 강의에서 쓰지 않습니다` });
    if (!paged) {
      shown = take(fields, 'show', (show): show is Target | null => isFields(show), shown, '{ }로 적은 대상이');
      if (isFields(fields.show)) known(fields.show, TARGET, 'show의 ');
    }
    if (fields.audio !== undefined && !isText(fields.audio)) wrong('audio는 음성 파일의 경로여야 합니다');
    if (fields.audio === undefined && fields.duration_ms === undefined) wrong('audio나 duration_ms 가운데 하나가 있어야 합니다');
    if (fields.audio !== undefined && fields.duration_ms !== undefined) warnings.push({ scene, message: 'audio가 있어 duration_ms는 쓰지 않습니다' });
    const steps = take(fields, 'steps', Array.isArray, [] as unknown[], '목록이').flatMap((step: unknown, n) => {
      const where = `${n + 1}번째 판서`;
      if (!isFields(step)) {
        wrong(`${where}: { }로 적어야 합니다`);
        return [];
      }
      known(step, STEP, `${where}의 `);
      for (const name of ['target', 'from']) {
        const aim = step[name];
        if (isFields(aim)) known(aim, TARGET, `${where} ${name}의 `);
        else if (aim !== undefined) {
          wrong(`${where}: ${name}은 { }로 적어야 합니다`);
          return [];
        }
      }
      if (step.page !== undefined && !paged) warnings.push({ scene, message: `${where}의 page는 ${KINDS[kind]} 강의에서 쓰지 않습니다` });
      else if (step.page !== undefined && step.page !== fields.page) wrong(`${where}: 장면의 쪽(${fields.page})과 다른 쪽(${step.page})에는 그리지 않습니다`);
      try {
        check(step as Step);
        return [step as Step];
      } catch (error) {
        wrong(`${where}: ${(error as Error).message}`);
        return [];
      }
    });
    const captions = take(fields, 'captions', Array.isArray, null as unknown[] | null, '목록이');
    captions?.forEach((caption, n) => {
      if (!isFields(caption) || !isTime(caption.start_ms) || !isTime(caption.end_ms) || caption.end_ms <= caption.start_ms || !isText(caption.text)) {
        wrong(`${n + 1}번째 자막: start_ms, 그보다 늦은 end_ms, text가 모두 있어야 합니다`);
      } else known(caption, CAPTION, `${n + 1}번째 자막의 `);
    });
    const ms = '0 이상의 수(밀리초)';
    return {
      id: scene,
      page: paged && isCount(fields.page) ? fields.page : 0,
      click: kind === 'slides' ? take(fields, 'click', (click): click is number => click === 0 || isCount(click), 0, '0 이상의 정수') : 0,
      show: shown,
      audio: isText(fields.audio) ? fields.audio : null,
      duration_ms: take(fields, 'duration_ms', isTime, 0, ms),
      text: take(fields, 'text', (text): text is string => typeof text === 'string', '', '글자'),
      captions: captions as Caption[] | null,
      steps,
      keep_marks: take(fields, 'keep_marks', (on): on is boolean => typeof on === 'boolean', false, 'true나 false'),
      lead_ms: take(fields, 'lead_ms', isTime, 300, ms),
      tail_ms: take(fields, 'tail_ms', isTime, 600, ms),
    };
  });
  return done({ title: isText(value.title) ? value.title : '', document: isText(value.document) ? value.document : '', video, scenes });
}

/**
 * The scenes in their time, `voices` how long each one's voice is in
 * milliseconds. A mark is where nothing is until its `rects` are found.
 */
export function timesOf(scenes: Scene[], voices: number[]): { times: Timed[]; warnings: Fault[] } {
  const warnings: Fault[] = [];
  const times: Timed[] = [];
  let start = 0;
  scenes.forEach((scene, i) => {
    const late = (message: string) => warnings.push({ scene: scene.id, message });
    const voice = start + scene.lead_ms;
    const voice_ms = voices[i];
    // a step with no time of its own comes after the one before it, as AI 판서's
    let next = 0;
    let last = voice_ms;
    const moves = scene.steps.map((step, at) => {
      const begin = step.start_ms ?? next;
      const duration = durationOf(step);
      next = begin + duration + PAUSE;
      last = Math.max(last, begin + duration);
      if (voice_ms && begin >= voice_ms) late(`${at + 1}번째 판서가 음성(${Math.round(voice_ms)}ms)보다 늦게 시작합니다`);
      return { step, at, begin: voice + begin, duration };
    });
    scene.captions?.forEach(({ start_ms }, n) => {
      if (voice_ms && start_ms >= voice_ms) late(`${n + 1}번째 자막이 음성(${Math.round(voice_ms)}ms)보다 늦게 시작합니다`);
    });

    const before = scene.keep_marks ? times[i - 1] : undefined;
    if (before && before.scene.page !== scene.page) late('앞 장면과 쪽이 달라 keep_marks를 쓰지 않습니다');
    // of their own, as the scene may show them elsewhere
    const marks = before?.scene.page === scene.page ? before.marks.filter(({ end }) => end === Infinity).map((mark) => ({ ...mark })) : [];
    for (const { step, at, begin, duration } of moves.sort((a, b) => a.begin - b.begin)) {
      if (step.do === 'erase') {
        const erased = marks.filter((mark) => mark.end === Infinity && (!step.ids || step.ids.includes(mark.step.id ?? '')));
        for (const id of step.ids ?? []) if (!erased.some((mark) => mark.step.id === id)) late(`${at + 1}번째 판서: 지울 판서 「${id}」이(가) 그때 없습니다`);
        for (const mark of erased) mark.end = begin;
      } else {
        marks.push({ step, at, shape: step.do, color: colorOf(step), seed: keyOf(step, scene.page).seed, begin, duration, end: Infinity, rects: [], from: null });
      }
    }
    const length = scene.lead_ms + last + scene.tail_ms;
    times.push({ scene, start, length, voice, voice_ms, marks });
    start += length;
  });
  return { times, warnings };
}

export const totalOf = (times: Timed[]): number => times.reduce((sum, { length }) => sum + length, 0);
/** How many frames a video of `total` milliseconds has, frame `i` showing the time `i` / `fps`. */
export const framesOf = (total: number, fps: number): number => Math.ceil((total * fps) / 1000 - 1e-6);

/** Which scene shows at `t`, the last one from its start on. */
export function sceneAt(times: Timed[], t: number): number {
  let at = times.length - 1;
  while (at > 0 && times[at].start > t) at--;
  return at;
}

/** What of the document a scene shows: the same words for the same picture. */
export const viewOf = ({ page, click, show }: Scene): string => JSON.stringify([page, click, show]);

/** How far a mark is drawn at `t`: 0 to 1, or null while it is not there. */
export const drawnAt = ({ begin, duration, end }: Mark, t: number): number | null => (t < begin || t >= end ? null : duration ? Math.min(1, (t - begin) / duration) : 1);

/** The subtitles in the time of the whole; a scene with no captions of its own has its text while its voice is heard. */
export function captionsOf(times: Timed[]): Caption[] {
  return times.flatMap(({ scene, start, length, voice, voice_ms }) => {
    const said = scene.captions ?? (scene.text.trim() ? [{ start_ms: 0, end_ms: voice_ms, text: scene.text }] : []);
    return said
      .map(({ start_ms, end_ms, text }) => ({ start_ms: voice + start_ms, end_ms: Math.min(voice + end_ms, start + length), text: text.trim() }))
      .filter(({ start_ms, end_ms }) => end_ms > start_ms);
  });
}

/** `captions` as an SRT file. */
export function srtOf(captions: Caption[]): string {
  const two = (n: number, digits = 2) => String(n).padStart(digits, '0');
  const time = (at: number) => {
    const ms = Math.round(at);
    return `${two(Math.floor(ms / 3_600_000))}:${two(Math.floor(ms / 60_000) % 60)}:${two(Math.floor(ms / 1000) % 60)},${two(ms % 1000, 3)}`;
  };
  // an empty line would end the piece
  return captions.map(({ start_ms, end_ms, text }, i) => `${i + 1}\n${time(start_ms)} --> ${time(end_ms)}\n${text.replace(/\n\s*\n/g, '\n')}\n`).join('\n');
}

/** Where the target and the start of a mark are, as `rects` were found. */
export function placed(mark: Mark, rects: Rect[], from: Rect[] | null): void {
  mark.rects = rects;
  mark.from = from && around(from);
}

/** A fault as one line. */
export const faultLine = ({ scene, message }: Fault): string => (scene ? `[${scene}] ${message}` : message);
