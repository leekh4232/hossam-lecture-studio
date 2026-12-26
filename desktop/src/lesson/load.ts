// A lecture file opened (docs/LESSON.md): its files read from its folder or
// .lecture by the app (src-tauri/src/lesson/), all of it checked, and its
// pages and voices given one at a time, as hours of sound do not stay in
// memory at once. No faults stop the check: it tells all it finds.
import { invoke } from '@tauri-apps/api/core';
import type { PageSize, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { PdfWorker } from '../../upstream/pdf-viewer/src/viewer/worker-client.ts';
import { PX_PER_PT } from '../../upstream/pdf-viewer/src/viewer/geometry.ts';
import { find, partOf, type Places, type Target } from '../ink/steps.ts';
import { plainPath } from '../md/paths.ts';
import { looksSlidev } from '../slidev/kind.ts';
import { ASKS, runsWith } from '../slidev/leave.ts';
import { chaptersOf, framesOf, placed, read, timesOf, totalOf, viewOf, type Act, type Caption, type Chapter, type Fault, type Kind, type Lesson, type Scene, type Timed, type Video } from './lesson.ts';
import { cutOf, looksOf, scaleOf, type Page } from './looks.ts';
import { asLame } from './mp3.ts';
import { captionOn } from './picture.ts';
import { fits, readied } from './quiz.ts';
import { Staged } from './stage.ts';

/** The sound of a video, and what the player hears. */
export const RATE = 48_000;
/** The pages and the voices kept at hand: the one shown, the next and the one before. */
const KEPT = 3;

const said = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** What the user is told before letting the code of the lecture at `path` run. */
export const runsText = (path: string) =>
  `이 강의의 문서는 Slidev md입니다. 열면 ${runsWith('강의에')}\n\n${isPacked(path) ? `묶음: ${plainPath(path)}\n허락은 이번 한 번만 적용합니다.` : `폴더: ${plainPath(path).replace(/[\\/][^\\/]*$/, '')}\n허락은 앱을 끌 때까지 이 폴더에만 적용합니다. 그동안 바뀐 파일도 묻지 않고 실행합니다.`}`;
const isPacked = (path: string) => /\.lecture$/i.test(path);
const asksText = (path: string) =>
  `Slidev md 강의는 강의에 든 코드를 실행하므로 사용자가 허락해야 합니다. AI 연결로는 허락할 수 없습니다. ${isPacked(path) ? '묶음(.lecture)은 열 때마다 허락을 받으므로, 폴더로 푼 강의나 빌드한 html을 쓰세요' : '앱에서 이 강의를 열어 「허락하고 열기」를 누른 뒤 다시 하거나, 빌드한 html을 쓰세요'}`;

/** What a scene shows of the document, as large as the video holds it: the pixels to one of the document's units, and how many of those a CSS pixel is, which the marks' lines go by. */
export type Sheet = { picture: ImageBitmap; scale: number; unit: number };
/** A picture that could not be read, and whether it shows. */
export type Lost = { name: string; seen: boolean };
/** A word a scene shows, in the order it is read, and its place on each line it is on. */
export type Word = { text: string; rects: Rect[] };
/** The document of a lecture, by what each scene shows of it. */
export interface Shown {
  /** Has what the scenes of `times` show at hand, with where all they mark is. */
  want(times: Timed[]): Promise<void>;
  /** Throws with why `scene` cannot be shown. */
  check(scene: Scene): Promise<void>;
  /** Throws with why what `scene` is scrolled to is not found, in a document that scrolls. */
  found?(scene: Scene): Promise<void>;
  /** Where things are in what `scene` shows. */
  places(scene: Scene): Places<Rect[]>;
  /** How large what `scene` shows is: a mark out of it is not seen. */
  size(scene: Scene): [number, number];
  /** The web addresses the document was kept from as it came to `scene`. */
  blocked?(scene: Scene): string[];
  /** The document's pictures that could not be read, by the names it gives them, and whether each shows in `scene`. */
  lost?(scene: Scene): Lost[];
  /** What there is to read in what `scene` shows, which the editor's marks are put on. */
  words(scene: Scene): Promise<Word[]>;
  /** What there is to look for faults in what `scene` shows. */
  page(scene: Scene): Promise<Page>;
  sheet(scene: Scene): Promise<Sheet>;
  close(): void;
}

/** Gives what `load` does of `what`, the last few that did not fail kept by their `keyOf`. */
export function kept<T, V>(load: (what: T) => Promise<V>, keyOf: (what: T) => unknown): (what: T) => Promise<V> {
  const all = new Map<unknown, Promise<V>>();
  return (what) => {
    const key = keyOf(what);
    const got = all.get(key) ?? load(what);
    all.delete(key);
    all.set(key, got);
    // the disk may be back the next time
    got.catch(() => all.get(key) === got && all.delete(key));
    if (all.size > KEPT) all.delete(all.keys().next().value!);
    return got;
  };
}

/** The bytes of `file` of the lecture at `path`. A name may be kept with its Hangul whole or taken apart (macOS). */
async function readOf(path: string, file: string): Promise<ArrayBuffer> {
  let first: unknown;
  for (const name of new Set([file, file.normalize('NFC'), file.normalize('NFD')])) {
    try {
      return await invoke<ArrayBuffer>('lesson_read', { path, file: name });
    } catch (error) {
      first ??= error;
    }
  }
  throw new Error(String(first));
}

/** Sound of any kind the web view reads, at `RATE`. */
const decode = (bytes: ArrayBuffer): Promise<AudioBuffer> => new OfflineAudioContext(2, 1, RATE).decodeAudioData(asLame(bytes));

/** A CSS pixel in points. */
const UNIT = 1 / PX_PER_PT;

class Pdf implements Shown {
  private readonly worker = new PdfWorker();
  private readonly video: Video;
  private doc = 0;
  /** The sizes of its pages, in points. */
  private pages: PageSize[] = [];

  private constructor(video: Video) {
    this.video = video;
  }

  static async open(data: ArrayBuffer, file: string, video: Video): Promise<Pdf> {
    const pdf = new Pdf(video);
    const { doc, result } = await pdf.worker.open(data);
    if (!result.ok) {
      pdf.close();
      throw new Error(result.reason === 'password' ? `암호가 걸린 PDF는 쓰지 못합니다(${file})` : `PDF를 읽지 못했습니다(${file})`);
    }
    pdf.doc = doc;
    pdf.pages = result.pages;
    return pdf;
  }

  async want(): Promise<void> {}

  async check({ page }: Scene): Promise<void> {
    if (page > this.pages.length) throw new Error(`${page}쪽이 없습니다. 문서는 ${this.pages.length}쪽까지 있습니다`);
  }

  places(): Places<Rect[]> {
    return {
      texts: async (needle, page) => (await this.worker.request('textPlaces', this.doc, { page: page! - 1, needle })).map(({ around, rects }) => ({ around, hold: () => rects })),
      pictures: async (page) =>
        (await this.worker.request('pageImages', this.doc, { page: page! - 1 })).map((rect) => ({ around: `그림 ${Math.round(rect[2] - rect[0])}×${Math.round(rect[3] - rect[1])}pt`, hold: () => [rect] })),
      whole: (page) => [[0, 0, this.pages[page - 1].width, this.pages[page - 1].height]],
    };
  }

  size({ page }: Scene): [number, number] {
    const { width, height } = this.pages[page - 1];
    return [width, height];
  }

  words({ page }: Scene): Promise<Word[]> {
    return this.worker.request('words', this.doc, { page: page - 1 });
  }

  async page(scene: Scene): Promise<Page> {
    const [size, words] = [this.size(scene), await this.words(scene)];
    return { size, scale: scaleOf(size, this.video), unit: UNIT, words, cut: cutOf(words, size) };
  }

  async sheet(scene: Scene): Promise<Sheet> {
    const scale = scaleOf(this.size(scene), this.video);
    return { picture: await this.worker.request('render', this.doc, { page: scene.page - 1, scale }), scale, unit: UNIT };
  }

  close(): void {
    this.worker.release();
  }
}

const noDocument = (error: unknown): Fault => ({ scene: null, message: `document: ${said(error)}` });

/** What lesson.json comes to with its document and its voices. */
export type Checked = { lesson: Lesson | null; times: Timed[]; total: number; chapters: Chapter[]; errors: Fault[]; warnings: Fault[]; /** What may be wrong and may not, for a person to look at. */ hints: Fault[] };

export class Opened implements Checked {
  readonly path: string;
  /** The file at `path` that says all else, beside its document. */
  protected readonly file: string = 'lesson.json';
  /** Whether how long its voices are is only guessed. */
  protected readonly guessed: boolean = false;
  /** What lesson.json says, as it is in the file. */
  value: unknown = null;
  /** Which file that is, which the app tells one changed since by. */
  stamp = '';
  lesson: Lesson | null = null;
  times: Timed[] = [];
  total = 0;
  chapters: Chapter[] = [];
  errors: Fault[] = [];
  warnings: Fault[] = [];
  hints: Fault[] = [];
  /** Whether it waits for the user to let its code run. */
  asks = false;
  shown: Shown | null = null;
  private document: { kind: Kind; data: ArrayBuffer } | undefined;
  /** Why the document cannot be read. */
  private missed: Fault | null = null;
  /** How long each voice is, or what is wrong with it, by its file. */
  private readonly lengths = new Map<string, { ms: number; wrong?: string }>();

  protected constructor(path: string) {
    this.path = path;
  }

  /** Opens the lecture at `path` and checks all of it, `allowed` when the user just let its code run. */
  static at(path: string, allowed = false): Promise<Opened> {
    return new Opened(path).open(allowed);
  }

  protected async open(allowed: boolean): Promise<this> {
    try {
      await this.check(allowed);
    } catch (error) {
      this.errors.push({ scene: null, message: said(error) });
    }
    return this;
  }

  get frames(): number {
    return framesOf(this.total, this.lesson!.video.fps);
  }

  /** Lets go of the document. */
  close(): void {
    this.shown?.close();
  }

  /** The voice of scene `i`, null for one without. */
  readonly voice = kept(async (i: number): Promise<AudioBuffer | null> => {
    const { audio } = this.lesson!.scenes[i];
    return audio === null ? null : decode(await readOf(this.path, audio));
  }, (i) => this.lesson!.scenes[i].audio);

  /** What a scene shows of the document. */
  readonly sheet = kept((scene: Scene): Promise<Sheet> => this.shown!.sheet(scene), viewOf);

  private async check(allowed: boolean): Promise<void> {
    this.stamp = await invoke<string>('lesson_stamp', { path: this.path });
    const text = new TextDecoder().decode(await readOf(this.path, this.file));
    try {
      this.value = JSON.parse(text);
    } catch (error) {
      throw new Error(`${this.file}을 읽지 못했습니다: ${said(error)}`);
    }
    const file = (this.value as { document?: unknown } | null)?.document;
    if (typeof file === 'string' && file.trim()) this.document = await this.documentOf(file).catch((error) => void (this.missed = noDocument(error)));
    Object.assign(this, await this.checked(this.value, allowed));
  }

  /** Takes `value` in place of what lesson.json said, checked as it would be from the file. */
  async revise(value: unknown): Promise<void> {
    const checked = await this.checked(value, false);
    Object.assign(this, { value, ...checked });
  }

  /** How long the voice in `file` is. */
  private async lengthOf(file: string): Promise<{ ms: number; wrong?: string }> {
    const known = this.lengths.get(file);
    if (known) return known;
    // the file's own trouble is told as it is; else it is no sound
    const length = await readOf(this.path, file).then(
      (bytes) => decode(bytes).then(
        (sound) => ({ ms: (sound.length / RATE) * 1000 }),
        () => ({ ms: 0, wrong: `음성을 읽지 못했습니다: ${file}` }),
      ),
      (error) => ({ ms: 0, wrong: `음성: ${said(error)}` }),
    );
    this.lengths.set(file, length);
    return length;
  }

  /** What `value` says as a lesson.json, of a document of `kind`. */
  protected reads(value: unknown, kind?: Kind): ReturnType<typeof read> {
    return read(value, kind);
  }

  protected async checked(value: unknown, allowed: boolean): Promise<Checked> {
    const { document } = this;
    const { lesson, errors, warnings } = this.reads(value, document?.kind);
    const checked: Checked = { lesson, times: [], total: 0, chapters: [], errors, warnings, hints: [] };
    if (this.missed) errors.push(this.missed);
    if (!lesson) return checked;
    let { shown } = this;
    let refused: Fault | null = null;
    if (document?.kind === 'pages') shown ??= await Pdf.open(document.data, lesson.document, lesson.video).catch((error) => ((refused = noDocument(error)), null));

    const voices: number[] = [];
    for (const { id, audio, duration_ms } of lesson.scenes) {
      const { ms, wrong } = audio === null ? { ms: duration_ms } : await this.lengthOf(audio);
      if (wrong) errors.push({ scene: id, message: wrong });
      voices.push(ms);
    }
    const timed = timesOf(lesson.scenes, voices, this.guessed);
    const { times } = timed;
    const total = totalOf(times);
    const { chapters, warnings: short } = chaptersOf(times, lesson.title);
    Object.assign(checked, { times, total, chapters });
    warnings.push(...timed.warnings, ...short);
    const { width, height } = lesson.video;
    for (const { id, quiz } of lesson.scenes) {
      if (!quiz) continue;
      await readied(quiz);
      if (!fits(quiz, width, height)) warnings.push({ scene: id, message: '문제가 길어 화면에 다 들어가지 않습니다' });
    }
    if (document && document.kind !== 'pages') shown ??= new Staged(this.path, lesson.document, document.kind, lesson.video, allowed);
    try {
      await shown?.want(times);
      this.shown = shown;
    } catch (error) {
      this.asks = said(error) === ASKS;
      refused = noDocument(this.asks ? asksText(this.path) : error);
      shown = null;
    }
    if (refused) errors.push(refused);
    if (shown) await this.placeMarks(shown, document?.kind !== 'flow', checked);
    // while it has errors, not all is in its place
    if (shown && !errors.length) await this.look(shown, checked);
    if (!errors.length && !(total > 0)) errors.push({ scene: null, message: '강의의 길이가 0입니다' });
    return checked;
  }

  /** What the document `file` is, by its name and what it has in it (docs/LESSON.md 「문서의 형식」). */
  private async documentOf(file: string): Promise<{ kind: Kind; data: ArrayBuffer }> {
    if (!/\.(pdf|html?|md|markdown|ipynb)$/i.test(file)) throw new Error(`PDF, html, md, ipynb만 됩니다(${file})`);
    const data = await readOf(this.path, file);
    if (/\.pdf$/i.test(file)) return { kind: 'pages', data };
    if (/\.ipynb$/i.test(file)) return { kind: 'flow', data };
    const text = new TextDecoder().decode(data);
    const slides = /\.html?$/i.test(file) ? /<meta[^>]+slidev:version/i.test(text) : looksSlidev(text);
    return { kind: slides ? 'slides' : 'flow', data };
  }

  /** The sentences of the voice of scene `i` and when each is said, from its start. */
  protected saidIn(i: number, lesson: Lesson): Caption[] {
    return lesson.scenes[i].captions ?? [];
  }

  /** Looks over what the scenes show and say (looks.ts). */
  private async look(shown: Shown, { lesson, times, warnings, hints }: Checked): Promise<void> {
    const { video } = lesson!;
    const pages = await Promise.all(times.map(({ scene }) => (scene.quiz ? null : shown.page(scene))));
    const context = new OffscreenCanvas(1, 1).getContext('2d')!;
    const found = looksOf(times, pages, times.map((_, i) => this.saidIn(i, lesson!)), video, (text) => captionOn(context, text, video.width, video.height).box);
    warnings.push(...found.warnings);
    hints.push(...found.hints);
  }

  /** Finds what every mark is drawn on, telling of the pages and the targets that are not there. */
  private async placeMarks(shown: Shown, paged: boolean, { times, errors, warnings }: Checked): Promise<void> {
    // where each mark was in the scene before
    const last = new Map<Act, { rects: Rect[]; from: Rect[] | null }>();
    const blocked = new Set<string>();
    // each picture not read, by the first scene it shows in, or null for none
    const lost = new Map<string, string | null>();
    for (const [i, { scene, marks }] of times.entries()) {
      // told of already
      if (paged && !scene.page) continue;
      const wrong = (message: string) => void errors.push({ scene: scene.id, message });
      const page = scene.page || null;
      for (const url of shown.blocked?.(scene) ?? []) {
        if (blocked.has(url)) continue;
        blocked.add(url);
        // a document that scrolls is all there from its first scene on
        warnings.push({ scene: paged ? scene.id : null, message: `인터넷의 파일은 쓰지 않습니다. 강의 폴더에 넣고 상대 경로로 적으세요: ${url}` });
      }
      try {
        await shown.check(scene);
      } catch (error) {
        wrong(said(error));
        continue;
      }
      // nothing of the document shows
      if (scene.quiz) continue;
      for (const { name, seen } of shown.lost?.(scene) ?? []) lost.set(name, lost.get(name) ?? (seen ? scene.id : null));
      let scrolled = true;
      await shown.found?.(scene).catch((error) => {
        scrolled = false;
        // it stays that of the scenes after, which say nothing of it
        if (scene.show !== times[i - 1]?.scene.show) wrong(said(error));
      });
      const at = async (target: Target) => {
        const { held, area } = await find(shown.places(scene), target, page);
        return partOf(held, area);
      };
      const [width, height] = shown.size(scene);
      for (const mark of marks) {
        // a stroke says itself where it is
        if (mark.step.do === 'ink') continue;
        const { target, from } = mark.step;
        const own = scene.steps.includes(mark.step);
        try {
          const rects = await at(target!);
          if (own && scrolled && !rects.some(([left, top, right, bottom]) => right > 0 && bottom > 0 && left < width && top < height)) {
            throw new Error(page ? '대상이 쪽 밖에 있습니다' : '대상이 이 장면의 화면 밖에 있습니다. 장면의 show로 보이게 하세요');
          }
          last.set(mark.step, { rects, from: from && mark.shape === 'arrow' ? await at(from) : null });
        } catch (error) {
          if (own) wrong(`${mark.at + 1}번째 판서: ${said(error)}`);
        }
        // one kept from the scene before stays where it was when what it is on does not show
        const there = last.get(mark.step);
        if (there) placed(mark, there.rects, there.from);
      }
    }
    for (const [name, scene] of lost) {
      errors.push({ scene, message: `그림이 없거나, 문서가 있는 폴더 밖에 있거나, 읽을 수 없는 형식입니다: ${name}${scene ? '' : ' (이 그림이 보이는 장면은 없습니다)'}` });
    }
  }
}
