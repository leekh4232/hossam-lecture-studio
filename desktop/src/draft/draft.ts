// A draft of a lecture (docs/DRAFT.md at the top of the repository), apart
// from any screen: what draft.json says and what is wrong with it. It is made
// into the lesson.json it would be with voices of the length guessed by their
// letters, so that all a lecture has too is checked, timed and drawn as there
// (src/lesson/).
import { isNumber } from '../ink/steps.ts';
import { isFields, isText, NO_SCENES, read, type Fault, type Fields, type Kind, type Lesson, type Mark, type Timed } from '../lesson/lesson.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';

export type Source = { id: string; title: string; url: string | null; read: string | null };
/** A sentence of a scene: what the voice says, what shows of it, and from when for how long after the voice begins, in milliseconds. */
export type Sentence = { say: string; text: string; sources: string[]; unsure: string | null; from: number; length: number };
export type DraftScene = { id: string; sentences: Sentence[]; note: string | null };
export type Draft = {
  sources: Source[];
  scenes: DraftScene[];
  /** How long the lecture is by its letters, in milliseconds. */
  about_ms: number;
};

/** When each sentence of a scene is said, in milliseconds of its voice, and the file of that voice. */
export type Voice = { spans: { from: number; length: number }[]; audio: string };

const ABOUT = ['topic', 'audience', 'minutes', 'goals', 'request'];
export const SOURCE = ['id', 'title', 'url', 'read'];
export const SENTENCE = ['say', 'text', 'sources', 'unsure'];
/** What a scene has only once it has a voice. */
export const VOICED = ['audio', 'text', 'captions', 'audio_text'];
const TIMED = ['start_ms', 'end_ms'];
/** The letters a voice says in a minute, those of a sentence at most, and how far the length may be off. */
const PER_MINUTE = 370;
const MOST_LETTERS = 60;
const OFF = 0.3;
const MOST_MINUTES = 180;

/** The letters of `text`, its marks among them. */
export const lettersOf = (text: string): number => [...text.replace(/\s/g, '')].length;
const spokenIn = (text: string) => (lettersOf(text) / PER_MINUTE) * 60_000;
const isLink = (value: unknown): value is string => isText(value) && /^https?:\/\//i.test(value) && URL.canParse(value);

/** `ms` as the user is told it. */
export function minutesOf(ms: number): string {
  const s = Math.round(ms / 1000);
  return s < 60 ? `${s}초` : `${Math.floor(s / 60)}분${s % 60 ? ` ${s % 60}초` : ''}`;
}

/** Where `words` are in the `texts`: which one, and at which letter. */
function placesIn(texts: string[], words: string): { at: number; before: string; all: string }[] {
  return texts.flatMap((all, at) => {
    const found = [];
    for (let i = all.indexOf(words); i >= 0; i = all.indexOf(words, i + 1)) found.push({ at, before: all.slice(0, i), all });
    return found;
  });
}

/** When in the voice of `sentences` the `words` a mark starts with are said; throws with why that is not known. */
function saidAt(sentences: Sentence[], words: string): number {
  const shown = placesIn(sentences.map(({ text }) => text), words);
  const places = shown.length ? shown : placesIn(sentences.map(({ say }) => say), words);
  if (!places.length) throw new Error(`on의 말 「${words}」이(가) 대본의 한 문장 안에 없습니다`);
  if (places.length > 1) throw new Error(`on의 말 「${words}」이(가) 대본에 ${places.length}번 나옵니다. 한 번만 나오는 말로 적으세요`);
  const [{ at, before, all }] = places;
  return Math.round(sentences[at].from + (sentences[at].length * lettersOf(before)) / lettersOf(all));
}

/** What `value`, the draft.json of a document of `kind`, says, as the lecture it would be too, and everything wrong with it. With the `voices` of its scenes that lecture is the one made of it. */
export function readDraft(value: unknown, kind: Kind = 'pages', voices?: Voice[]): { draft: Draft; lecture: Fields; lesson: Lesson | null; errors: Fault[]; warnings: Fault[] } {
  const errors: Fault[] = [];
  const warnings: Fault[] = [];
  const draft: Draft = { sources: [], scenes: [], about_ms: 0 };
  let scene: string | null = null;
  const wrong = (message: string) => void errors.push({ scene, message });
  const warn = (message: string) => void warnings.push({ scene, message });
  const known = (fields: Fields, names: string[], where: string) => {
    for (const name of Object.keys(fields)) if (!names.includes(name)) warn(`${where} 모르는 필드 「${name}」은 쓰지 않습니다`);
  };
  const isTexts = (list: unknown): list is string[] => Array.isArray(list) && list.every(isText);
  if (!isFields(value)) {
    wrong('draft.json이 { }로 된 자료가 아닙니다');
    return { draft, lecture: {}, lesson: null, errors, warnings };
  }
  const { about, sources, format, scenes, ...rest } = value;
  if (format !== 'hossam-lecture-draft') wrong('format이 "hossam-lecture-draft"가 아닙니다');

  const asked = isFields(about) ? about : {};
  if (!isText(asked.topic)) wrong('about.topic(주제)이 없습니다');
  known(asked, ABOUT, 'about의');
  for (const name of ['audience', 'request']) if (asked[name] !== undefined && typeof asked[name] !== 'string') wrong(`about의 ${name}는 글자여야 합니다`);
  if (asked.goals !== undefined && !isTexts(asked.goals)) wrong('about의 goals는 비지 않은 글의 목록이어야 합니다');
  const { minutes } = asked;
  const timed = isNumber(minutes) && minutes > 0 && minutes <= MOST_MINUTES ? minutes : null;
  if (minutes !== undefined && timed === null) wrong(`about의 minutes는 0보다 크고 ${MOST_MINUTES} 이하인 수여야 합니다`);

  if (sources !== undefined && !Array.isArray(sources)) wrong('sources는 목록이어야 합니다');
  for (const [i, each] of (Array.isArray(sources) ? sources : []).entries()) {
    const where = `${i + 1}번째 근거`;
    if (!isFields(each)) {
      wrong(`${where}: { }로 적어야 합니다`);
      continue;
    }
    known(each, SOURCE, `${where}의`);
    const { id, title, url, read: when } = each;
    if (!isText(id)) wrong(`${where}: id가 없습니다`);
    else if (draft.sources.some((other) => other.id === id)) wrong(`${where}: 같은 id 「${id}」의 근거가 또 있습니다`);
    if (!isText(title)) wrong(`${where}: title(자료의 제목)이 없습니다`);
    if (url !== undefined && !isLink(url)) wrong(`${where}: url은 http나 https로 시작하는 주소여야 합니다`);
    if (when !== undefined && !isText(when)) wrong(`${where}: read는 "2026-12-26"처럼 적은 날이어야 합니다`);
    if (isText(id)) draft.sources.push({ id, title: isText(title) ? title : '', url: isLink(url) ? url : null, read: isText(when) ? when : null });
  }

  const sentencesOf = (say: unknown, spans?: Voice['spans']): Sentence[] => {
    if (!Array.isArray(say) || !say.length) {
      wrong('say(대본의 문장 목록)가 없거나 비었습니다');
      return [];
    }
    let from = 0;
    return say.map((each: unknown, n) => {
      const where = `${n + 1}번째 문장`;
      const fields = isFields(each) ? each : { say: each };
      known(fields, SENTENCE, `${where}의`);
      const said = isText(fields.say) ? fields.say.trim() : '';
      if (!said) wrong(`${where}: say(읽을 말)가 없습니다`);
      if (fields.text !== undefined && !isText(fields.text)) wrong(`${where}: text는 비지 않은 글이어야 합니다`);
      if (fields.sources !== undefined && !isTexts(fields.sources)) wrong(`${where}: sources는 근거 id의 목록이어야 합니다`);
      if (fields.unsure !== undefined && !isText(fields.unsure)) wrong(`${where}: unsure는 자신 없는 까닭을 적은 글이어야 합니다`);
      const cited = isTexts(fields.sources) ? fields.sources : [];
      for (const id of cited) if (!draft.sources.some((source) => source.id === id)) wrong(`${where}: 근거 「${id}」이(가) sources에 없습니다`);
      const unsure = isText(fields.unsure) ? fields.unsure.trim() : null;
      if (unsure) warn(`${where}은 확인이 필요합니다: ${unsure}`);
      if (lettersOf(said) > MOST_LETTERS) warn(`${where}이 ${lettersOf(said)}자입니다. ${MOST_LETTERS}자 안쪽으로 나누세요`);
      const unread = said.match(/[0-9]+|[A-Za-z]+/g);
      if (unread) warn(`${where}의 읽을 말에 숫자나 영어가 있습니다: ${unread.join(', ')}. 소리 나는 대로 한글로 적으세요`);
      const { length } = spans?.[n] ?? { length: spokenIn(said) };
      const sentence = { say: said, text: isText(fields.text) ? fields.text.trim() : said, sources: cited, unsure, from: spans?.[n].from ?? from, length };
      from += length;
      return sentence;
    });
  };

  /** A step as a lecture has it, by when its words are said. One that is wrong here keeps its place in the list, as they are told of by their number. */
  const stepOf = (step: unknown, n: number, sentences: Sentence[]): unknown => {
    if (!isFields(step)) return step;
    const where = `${n + 1}번째 판서`;
    if (step.do === 'ink') {
      wrong(`${where}: ink는 시각이 있어야 하므로 초안에서는 쓰지 못합니다`);
      return { do: 'erase' };
    }
    const { on, ...drawn } = step;
    for (const name of TIMED) {
      if (drawn[name] !== undefined) wrong(`${where}: ${name}는 음성이 없는 초안에서는 쓰지 않습니다. 시작할 말을 on에 적으세요`);
      delete drawn[name];
    }
    if (on === undefined) return drawn;
    if (!isText(on)) wrong(`${where}: on은 판서를 시작할 말이어야 합니다`);
    else {
      try {
        return { ...drawn, start_ms: saidAt(sentences, on.trim()) };
      } catch (error) {
        wrong(`${where}: ${(error as Error).message}`);
      }
    }
    return drawn;
  };

  const order = [null as string | null];
  const voiced = (Array.isArray(scenes) ? scenes : []).map((each: unknown, i) => {
    scene = isFields(each) && isText(each.id) ? each.id : `${i + 1}번째 장면`;
    order.push(scene);
    if (!isFields(each)) {
      // in its place, by which the others are found in the file
      draft.scenes.push({ id: scene, sentences: [], note: null });
      return each;
    }
    const { say, note, duration_ms, ...fields } = each;
    if (duration_ms !== undefined) warn('모르는 필드 「duration_ms」은 쓰지 않습니다');
    for (const name of VOICED) {
      if (fields[name] !== undefined) wrong(`${name}은(는) 초안에 쓰지 않습니다. 대본은 say에 적으세요`);
      delete fields[name];
    }
    if (note !== undefined && typeof note !== 'string') wrong('note는 글자여야 합니다');
    const left = isText(note) ? note.trim() : null;
    if (left) warn(`답하지 않은 부탁이 있습니다: ${left}`);
    const voice = voices?.[i];
    const sentences = sentencesOf(say, voice?.spans);
    draft.scenes.push({ id: scene, sentences, note: left });
    // a question has no marks, which is told of as in a lecture
    if (Array.isArray(fields.steps) && fields.quiz === undefined) fields.steps = fields.steps.map((step, n) => stepOf(step, n, sentences));
    const text = sentences.map((sentence) => sentence.text).join(' ');
    if (voice) {
      // each until the next, so that none goes out between them
      const end = (n: number) => sentences[n + 1]?.from ?? sentences[n].from + sentences[n].length;
      const captions = sentences.map((sentence, n) => ({ start_ms: sentence.from, end_ms: end(n), text: sentence.text }));
      return { ...fields, audio: voice.audio, text, audio_text: text, captions };
    }
    const spoken = sentences.reduce((sum, { length }) => sum + length, 0);
    return { ...fields, text, duration_ms: Math.round(spoken) };
  });
  scene = null;

  // not written yet, it need not say its document
  const empty = Array.isArray(scenes) && !scenes.length;
  const lecture = { ...rest, format: 'hossam-lecture', scenes: scenes === undefined ? undefined : voiced, ...(empty && rest.document === undefined ? { document: '-' } : {}) };
  const { lesson, ...found } = read(lecture, kind);
  errors.push(...found.errors.filter(({ message }) => !(empty && message === NO_SCENES)));
  warnings.push(...found.warnings);

  if (lesson) {
    draft.about_ms = lesson.scenes.reduce((sum, { duration_ms, lead_ms, tail_ms, quiz }) => sum + lead_ms + duration_ms + (quiz ? quiz.think_ms + quiz.answer_ms : 0) + tail_ms, 0);
    const wanted = (timed ?? 0) * 60_000;
    if (wanted && Math.abs(draft.about_ms - wanted) > wanted * OFF) warn(`어림한 길이(약 ${minutesOf(draft.about_ms)})가 바라는 길이(${minutesOf(wanted)})와 ${OFF * 100}% 넘게 다릅니다`);
  }
  const inOrder = (a: Fault, b: Fault) => order.indexOf(a.scene) - order.indexOf(b.scene);
  return { draft, lecture, lesson, errors: errors.sort(inOrder), warnings: warnings.sort(inOrder) };
}

/** The stages of a draft, in order. */
export const STAGES = ['기획', '대본 쓰는 중', '확인할 수 있음', '승인됨', '음성과 영상'] as const;
/** How far a draft is, as its files and its approval say: one with no faults may still be only half written. */
export function stageOf({ scenes }: Draft, errors: Fault[], approved: boolean, voiced: boolean): (typeof STAGES)[number] {
  if (!scenes.length) return '기획';
  if (errors.length || scenes.some(({ note }) => note)) return '대본 쓰는 중';
  if (!approved) return '확인할 수 있음';
  return voiced ? '음성과 영상' : '승인됨';
}

const areaOf = (rects: Rect[]) => rects.reduce((sum, [left, top, right, bottom]) => sum + Math.max(0, right - left) * Math.max(0, bottom - top), 0);
const shared = (some: Rect[], others: Rect[]) =>
  areaOf(some.flatMap((a) => others.map((b): Rect => [Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.min(a[2], b[2]), Math.min(a[3], b[3])])));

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
