// A lecture file (docs/LESSON.md at the top of the repository), apart from
// any screen: what lesson.json says and what is wrong with it, when each
// scene, mark and caption comes, and its subtitles. The player and the video
// both go by the times worked out here, so that they show the same.
import { around, SHAPES, type Shape } from '../ink/marks.ts';
import { check, colorOf, durationOf, isColor, isCount, isNumber, keyOf, PAUSE, type Step, type Target } from '../ink/steps.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { checkStroke, NOT_STROKE, STROKE, type Stroke } from './stroke.ts';

/** Something wrong, and the scene it is in, by its id or its number. */
export type Fault = { scene: string | null; message: string };
export type Caption = { start_ms: number; end_ms: number; text: string };
export type Video = { width: number; height: number; fps: number; background: string };
/** How a document shows: by its pages, by the slides of a deck and their clicks, or as one page that scrolls. */
export type Kind = 'pages' | 'slides' | 'flow';
/** A question a scene asks in place of the document, and how long the video leaves for it and for its answer. */
export type Quiz = { question: string; choices: string[]; /** From 1. */ answer: number; explain: string; think_ms: number; answer_ms: number };
export type Scene = {
  id: string;
  /** The title of the chapter that starts with it. */
  chapter: string | null;
  quiz: Quiz | null;
  /** 0 where the document has none, or it was not said right, which is a fault already told. */
  page: number;
  /** How many clicks of the slide are shown. */
  click: number;
  /** What a document that scrolls is scrolled to, of this scene or the last one before that says it; null for its top. */
  show: Target | null;
  audio: string | null;
  duration_ms: number;
  text: string;
  /** Whether its voice says something else than `text`, by what audio_text says it was made of. */
  stale: boolean;
  captions: Caption[] | null;
  steps: Act[];
  keep_marks: boolean;
  lead_ms: number;
  tail_ms: number;
};
/** What is drawn or erased in a scene. */
export type Act = Step | Stroke;
export type Lesson = { title: string; document: string; video: Video; scenes: Scene[] };

/** A mark of a lecture: from `begin` to `end` in milliseconds of the whole, once `rects` are found; a stroke needs none. */
export type Mark = { step: Act; at: number; shape: Shape | 'ink'; color: string; seed: number; begin: number; duration: number; end: number; rects: Rect[]; from: Rect | null };
/** A scene in its time: where it starts and its voice does, in milliseconds of the whole, and the marks on it, those kept from the one before first. One that asks waits for the answer from `asked` on, and shows it from `told` on. */
export type Timed = { scene: Scene; start: number; length: number; voice: number; voice_ms: number; asked: number; told: number; marks: Mark[] };
export type Chapter = { scene: string; start_ms: number; title: string };

export type Fields = Record<string, unknown>;
export const isFields = (value: unknown): value is Fields => typeof value === 'object' && value !== null && !Array.isArray(value);
export const isText = (value: unknown): value is string => typeof value === 'string' && value.trim() !== '';
const isTime = (value: unknown): value is number => isNumber(value) && value >= 0;

export const TOP = ['format', 'version', 'title', 'document', 'video', 'scenes'];
export const VIDEO = ['width', 'height', 'fps', 'background'];
export const SCENE = ['id', 'page', 'click', 'show', 'audio', 'duration_ms', 'text', 'captions', 'steps', 'keep_marks', 'lead_ms', 'tail_ms', 'chapter', 'quiz', 'audio_text'];
export const QUIZ = ['question', 'choices', 'answer', 'explain', 'think_ms', 'answer_ms'];
/** What a scene that asks does not use. */
const UNASKED = ['steps', 'show', 'keep_marks'];
export const STEP = ['do', 'id', 'page', 'target', 'from', 'start_ms', 'duration_ms', 'color', 'ids', ...STROKE];
/** What a step of a lecture does: `ink` in no other script. */
const DOES: unknown[] = [...SHAPES, 'ink', 'erase'];
/** What says where a scene is in each kind of document; the others are not used there. */
const PLACE = { pages: ['page'], slides: ['page', 'click'], flow: ['show'] };
const KINDS = { pages: 'PDF', slides: 'Slidev', flow: 'md, ipynb, html' };
export const TARGET = ['text', 'nth', 'picture', 'area'];
const CAPTION = ['start_ms', 'end_ms', 'text'];
/** The longest and shortest side of a video, what the systems' H.264 takes. */
const SIDES = [128, 4096];
/** The shortest and longest a video waits for an answer, and shows it. */
const WAITS = [1000, 120_000];
const MOST_CHOICES = 5;
export const NO_SCENES = 'scenes(장면 목록)가 없거나 비었습니다';
/** What YouTube takes for chapters: how many at least, and how long each. */
const [CHAPTERS, CHAPTER_MS] = [3, 10_000];

/** `text` on one line. */
const lineOf = (text: string) => text.trim().replace(/\s+/g, ' ');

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
  const quizOf = (said: unknown): Quiz | null => {
    if (said === undefined) return null;
    if (!isFields(said)) {
      wrong('quiz는 { }로 적어야 합니다');
      return null;
    }
    known(said, QUIZ, 'quiz의 ');
    const { question, choices, answer, explain } = said;
    if (!isText(question)) wrong('quiz의 question(문제)이 없습니다');
    const offered = Array.isArray(choices) && choices.length >= 2 && choices.length <= MOST_CHOICES && choices.every(isText) ? choices : null;
    if (!offered) wrong('quiz의 choices(보기)는 비지 않은 글 2~5개여야 합니다');
    if (!isCount(answer) || answer > (offered?.length ?? MOST_CHOICES)) wrong('quiz의 answer는 1에서 보기의 수 사이의 정수여야 합니다');
    if (explain !== undefined && typeof explain !== 'string') wrong('quiz의 explain은 글자여야 합니다');
    const wait = (name: string, none: number) => {
      const ms = said[name] ?? none;
      if (isNumber(ms) && ms >= WAITS[0] && ms <= WAITS[1]) return ms;
      wrong(`quiz의 ${name}는 ${WAITS[0]}에서 ${WAITS[1]} 사이의 수(밀리초)여야 합니다`);
      return none;
    };
    return {
      question: isText(question) ? question.trim() : '',
      choices: offered?.map((choice) => choice.trim()) ?? [],
      answer: isCount(answer) ? answer : 1,
      explain: typeof explain === 'string' ? explain.trim() : '',
      think_ms: wait('think_ms', 10_000),
      answer_ms: wait('answer_ms', 5000),
    };
  };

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
    wrong(NO_SCENES);
    return done(null);
  }
  const ids = new Set<string>();
  let shown: Target | null = null;
  const scenes = value.scenes.map((each: unknown, i): Scene => {
    scene = `${i + 1}번째 장면`;
    if (!isFields(each)) wrong('장면은 { }로 적어야 합니다');
    let fields = isFields(each) ? each : {};
    if (!isText(fields.id)) wrong('id가 없습니다');
    else {
      scene = fields.id;
      if (ids.has(scene)) wrong('같은 id의 장면이 또 있습니다');
      ids.add(scene);
    }
    known(fields, SCENE);
    const asks = fields.quiz !== undefined;
    if (asks) {
      for (const name of UNASKED) if (fields[name] !== undefined) warnings.push({ scene, message: `멈춤 문제 장면에서는 ${name}를 쓰지 않습니다` });
      fields = Object.fromEntries(Object.entries(fields).filter(([name]) => !UNASKED.includes(name)));
    }
    const paged = kind !== 'flow';
    if (paged && !isCount(fields.page)) wrong('page(쪽 번호)를 1 이상의 정수로 적어야 합니다');
    for (const name of ['page', 'click', 'show']) if (fields[name] !== undefined && !PLACE[kind].includes(name)) warnings.push({ scene, message: `${name}은(는) ${KINDS[kind]} 강의에서 쓰지 않습니다` });
    if (!paged) {
      shown = take(fields, 'show', (show): show is Target | null => isFields(show), shown, '{ }로 적은 대상이');
      if (isFields(fields.show)) known(fields.show, TARGET, 'show의 ');
    }
    if (fields.audio !== undefined && !isText(fields.audio)) wrong('audio는 음성 파일의 경로여야 합니다');
    if (!asks && fields.audio === undefined && fields.duration_ms === undefined) wrong('audio나 duration_ms 가운데 하나가 있어야 합니다');
    if (fields.audio !== undefined && fields.duration_ms !== undefined) warnings.push({ scene, message: 'audio가 있어 duration_ms는 쓰지 않습니다' });
    const steps = take(fields, 'steps', Array.isArray, [] as unknown[], '목록이').flatMap((step: unknown, n) => {
      const where = `${n + 1}번째 판서`;
      if (!isFields(step)) {
        wrong(`${where}: { }로 적어야 합니다`);
        return [];
      }
      known(step, STEP, `${where}의 `);
      const written = step.do === 'ink';
      for (const name of written ? NOT_STROKE : STROKE) {
        if (step[name] !== undefined) warnings.push({ scene, message: `${where}: ${written ? `ink에서는 ${name}을 쓰지 않습니다` : `${name}${name === 'pen' ? '은' : '는'} ink에서만 씁니다`}` });
      }
      for (const name of written ? [] : NOT_STROKE) {
        const aim = step[name];
        if (isFields(aim)) known(aim, TARGET, `${where} ${name}의 `);
        else if (aim !== undefined) {
          wrong(`${where}: ${name}은 { }로 적어야 합니다`);
          return [];
        }
      }
      if (step.page !== undefined && !paged) warnings.push({ scene, message: `${where}의 page는 ${KINDS[kind]} 강의에서 쓰지 않습니다` });
      else if (step.page !== undefined && step.page !== fields.page) wrong(`${where}: 장면의 쪽(${fields.page ?? '없음'})과 다른 쪽(${step.page})에는 그리지 않습니다`);
      try {
        if (written && !paged) throw new Error('ink는 쪽이 있는 문서(PDF, Slidev)에서만 씁니다');
        if (written) checkStroke(step);
        else if (!DOES.includes(step.do)) throw new Error(`do는 ${DOES.join(', ')} 중 하나여야 합니다`);
        else check(step as Step);
        return [step as Act];
      } catch (error) {
        wrong(`${where}: ${(error as Error).message}`);
        return [];
      }
    });
    const captions = take(fields, 'captions', Array.isArray, null as unknown[] | null, '목록이');
    const right = captions?.filter((caption, n): caption is Caption => {
      if (!isFields(caption) || !isTime(caption.start_ms) || !isTime(caption.end_ms) || caption.end_ms <= caption.start_ms || !isText(caption.text)) {
        wrong(`${n + 1}번째 자막: start_ms, 그보다 늦은 end_ms, text가 모두 있어야 합니다`);
        return false;
      }
      known(caption, CAPTION, `${n + 1}번째 자막의 `);
      return true;
    });
    if (fields.chapter !== undefined && !isText(fields.chapter)) wrong('chapter는 챕터의 제목이어야 합니다');
    const { text, audio_text: voiced } = fields;
    if (voiced !== undefined && typeof voiced !== 'string') wrong('audio_text는 글자여야 합니다');
    const stale = isText(fields.audio) && typeof voiced === 'string' && voiced.trim() !== (typeof text === 'string' ? text.trim() : '');
    if (stale) warnings.push({ scene, message: '대본이 음성과 다릅니다. 음성을 다시 만들고 audio_text를 새 대본으로 고치세요' });
    const ms = '0 이상의 수(밀리초)';
    return {
      id: scene,
      chapter: isText(fields.chapter) ? lineOf(fields.chapter) : null,
      quiz: quizOf(fields.quiz),
      page: paged && isCount(fields.page) ? fields.page : 0,
      click: kind === 'slides' ? take(fields, 'click', (click): click is number => click === 0 || isCount(click), 0, '0 이상의 정수') : 0,
      show: shown,
      audio: isText(fields.audio) ? fields.audio : null,
      duration_ms: take(fields, 'duration_ms', isTime, 0, ms),
      text: take(fields, 'text', (text): text is string => typeof text === 'string', '', '글자'),
      stale,
      captions: right ?? null,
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
 * milliseconds, or only a guess at it, by which nothing is told to be late
 * (`guessed`). A mark is where nothing is until its `rects` are found.
 */
export function timesOf(scenes: Scene[], voices: number[], guessed = false): { times: Timed[]; warnings: Fault[] } {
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
      const duration = step.do === 'ink' ? step.duration_ms : durationOf(step);
      next = begin + duration + PAUSE;
      last = Math.max(last, begin + duration);
      if (!guessed && voice_ms && begin >= voice_ms) late(`${at + 1}번째 판서가 음성(${Math.round(voice_ms)}ms)보다 늦게 시작합니다`);
      // one with no time at all was there before the scene
      const there = step.do === 'ink' && !begin && !duration;
      return { step, at, begin: there ? start : voice + begin, duration };
    });
    scene.captions?.forEach(({ start_ms }, n) => {
      if (voice_ms && start_ms >= voice_ms) late(`${n + 1}번째 자막이 음성(${Math.round(voice_ms)}ms)보다 늦게 시작합니다`);
    });

    const before = scene.keep_marks ? times[i - 1] : undefined;
    if (before?.scene.quiz) late('앞 장면이 멈춤 문제라 keep_marks를 쓰지 않습니다');
    else if (before && before.scene.page !== scene.page) late('앞 장면과 쪽이 달라 keep_marks를 쓰지 않습니다');
    // of their own, as the scene may show them elsewhere; one erased just as its scene ended is gone, by sums that may differ in their last digit
    const marks = before?.scene.page === scene.page ? before.marks.filter(({ end }) => end > start + 1e-6).map((mark) => ({ ...mark, end: Infinity })) : [];
    for (const { step, at, begin, duration } of moves.sort((a, b) => a.begin - b.begin)) {
      if (step.do === 'erase') {
        const erased = marks.filter((mark) => mark.end > begin && (!step.ids || step.ids.includes(mark.step.id ?? '')));
        for (const id of step.ids ?? []) if (!erased.some((mark) => mark.step.id === id)) late(`${at + 1}번째 판서: 지울 판서 「${id}」이(가) 그때 없습니다`);
        for (const mark of erased) mark.end = begin;
      } else {
        const written = step.do === 'ink';
        const end = written && step.end_ms !== undefined ? voice + step.end_ms : Infinity;
        marks.push({ step, at, shape: step.do, color: written ? step.color : colorOf(step), seed: written ? 0 : keyOf(step, scene.page).seed, begin, duration, end, rects: [], from: null });
      }
    }
    const { think_ms, answer_ms } = scene.quiz ?? { think_ms: 0, answer_ms: 0 };
    const length = scene.lead_ms + last + think_ms + answer_ms + scene.tail_ms;
    const asked = voice + voice_ms;
    times.push({ scene, start, length, voice, voice_ms, asked, told: asked + think_ms, marks });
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

/** The chapters: the first from the start, by the lecture's `title` when its scene names none. None where no scene names one. */
export function chaptersOf(times: Timed[], title: string): { chapters: Chapter[]; warnings: Fault[] } {
  const warnings: Fault[] = [];
  const chapters = times.flatMap(({ scene, start }, i) => {
    const named = scene.chapter ?? (i ? null : lineOf(title));
    return named === null ? [] : [{ scene: scene.id, start_ms: start, title: named }];
  });
  if (!times.some(({ scene }) => scene.chapter !== null)) return { chapters: [], warnings };
  if (chapters.length < CHAPTERS) warnings.push({ scene: null, message: `챕터가 ${chapters.length}개입니다. 유튜브는 ${CHAPTERS}개 이상이어야 챕터로 씁니다` });
  chapters.forEach(({ scene, start_ms, title: named }, i) => {
    if ((chapters[i + 1]?.start_ms ?? totalOf(times)) - start_ms < CHAPTER_MS) warnings.push({ scene, message: `「${named}」 챕터가 ${CHAPTER_MS / 1000}초보다 짧습니다. 유튜브가 챕터로 쓰지 않습니다` });
  });
  return { chapters, warnings };
}

/** `ms` of a lecture as a clock tells it. */
export function clock(ms: number): string {
  const s = Math.floor(ms / 1000);
  return `${Math.floor(s / 60)}:${two(s % 60)}`;
}

const two = (n: number, digits = 2) => String(n).padStart(digits, '0');

/** `chapters` as the lines YouTube takes in a description, of a video of `total` milliseconds. */
export function chapterLines(chapters: Chapter[], total: number): string {
  const time = (ms: number) => {
    const s = Math.floor(ms / 1000);
    const rest = `${two(Math.floor(s / 60) % 60)}:${two(s % 60)}`;
    return total >= 3_600_000 ? `${Math.floor(s / 3600)}:${rest}` : rest;
  };
  return chapters.map(({ start_ms, title }) => `${time(start_ms)} ${title}\n`).join('');
}

/** What of a question shows at `t`: that alone, with the seconds left to think, or with its answer. */
export function askedAt({ asked, told }: Timed, t: number): 'question' | 'answer' | number {
  if (t < asked) return 'question';
  return t < told ? Math.ceil((told - t) / 1000) : 'answer';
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
