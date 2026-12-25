// A lecture file opened (docs/LESSON.md): its files read from its folder or
// .lecture by the app (src-tauri/src/lesson/), all of it checked, and its
// pages and voices given one at a time, as hours of sound do not stay in
// memory at once. No faults stop the check: it tells all it finds.
import { invoke } from '@tauri-apps/api/core';
import type { PageSize, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { PdfWorker } from '../../upstream/pdf-viewer/src/viewer/worker-client.ts';
import { PX_PER_PT } from '../../upstream/pdf-viewer/src/viewer/geometry.ts';
import { find, partOf, type Places, type Step, type Target } from '../ink/steps.ts';
import { plainPath } from '../md/paths.ts';
import { looksSlidev } from '../slidev/kind.ts';
import { ASKS, runsWith } from '../slidev/leave.ts';
import { chaptersOf, framesOf, placed, read, timesOf, totalOf, viewOf, type Chapter, type Fault, type Kind, type Lesson, type Scene, type Timed, type Video } from './lesson.ts';
import { asLame } from './mp3.ts';
import { fits } from './quiz.ts';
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
/** The document of a lecture, by what each scene shows of it. */
export interface Shown {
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
  sheet(scene: Scene): Promise<Sheet>;
  close(): void;
}

/** Gives what `load` does of `what`, the last few kept by their `keyOf`. */
function kept<T, V>(load: (what: T) => Promise<V>, keyOf: (what: T) => unknown): (what: T) => Promise<V> {
  const all = new Map<unknown, Promise<V>>();
  return (what) => {
    const key = keyOf(what);
    const got = all.get(key) ?? load(what);
    all.delete(key);
    all.set(key, got);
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

  async sheet(scene: Scene): Promise<Sheet> {
    const [width, height] = this.size(scene);
    const scale = Math.min(this.video.width / width, this.video.height / height);
    return { picture: await this.worker.request('render', this.doc, { page: scene.page - 1, scale }), scale, unit: 1 / PX_PER_PT };
  }

  close(): void {
    this.worker.release();
  }
}

export class Opened {
  readonly path: string;
  lesson: Lesson | null = null;
  times: Timed[] = [];
  total = 0;
  chapters: Chapter[] = [];
  errors: Fault[] = [];
  warnings: Fault[] = [];
  /** Whether it waits for the user to let its code run. */
  asks = false;
  private shown: Shown | null = null;

  private constructor(path: string) {
    this.path = path;
  }

  /** Opens the lecture at `path` and checks all of it, `allowed` when the user just let its code run. */
  static async at(path: string, allowed = false): Promise<Opened> {
    const opened = new Opened(path);
    try {
      await opened.check(allowed);
    } catch (error) {
      opened.errors.push({ scene: null, message: said(error) });
    }
    return opened;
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
  }, (i) => i);

  /** What a scene shows of the document. */
  readonly sheet = kept((scene: Scene): Promise<Sheet> => this.shown!.sheet(scene), viewOf);

  private async check(allowed: boolean): Promise<void> {
    const text = new TextDecoder().decode(await readOf(this.path, 'lesson.json'));
    let value: unknown;
    try {
      value = JSON.parse(text);
    } catch (error) {
      throw new Error(`lesson.json을 읽지 못했습니다: ${said(error)}`);
    }
    const file = (value as { document?: unknown } | null)?.document;
    const missed: Fault[] = [];
    const noDocument = (error: unknown) => void missed.push({ scene: null, message: `document: ${said(error)}` });
    const found = typeof file === 'string' && file.trim() ? await this.documentOf(file).catch(noDocument) : undefined;
    const { lesson, errors, warnings } = read(value, found?.kind);
    errors.push(...missed);
    Object.assign(this, { lesson, errors, warnings });
    if (!lesson) return;
    if (found?.kind === 'pages') this.shown = (await Pdf.open(found.data, lesson.document, lesson.video).catch(noDocument)) ?? null;

    const voices: number[] = [];
    for (const [i, { id, audio, duration_ms }] of lesson.scenes.entries()) {
      let ms = duration_ms;
      if (audio !== null) {
        // the file's own trouble is told as it is; else it is no sound
        const bytes = await readOf(this.path, audio).catch((error) => void errors.push({ scene: id, message: `음성: ${said(error)}` }));
        const sound = bytes && (await decode(bytes).catch(() => void errors.push({ scene: id, message: `음성을 읽지 못했습니다: ${audio}` })));
        ms = sound ? (sound.length / RATE) * 1000 : 0;
      }
      voices[i] = ms;
    }
    const timed = timesOf(lesson.scenes, voices);
    this.times = timed.times;
    this.total = totalOf(timed.times);
    const { chapters, warnings: short } = chaptersOf(timed.times, lesson.title);
    this.chapters = chapters;
    warnings.push(...timed.warnings, ...short);
    const { width, height } = lesson.video;
    for (const { id, quiz } of lesson.scenes) if (quiz && !fits(quiz, width, height)) warnings.push({ scene: id, message: '문제가 길어 화면에 다 들어가지 않습니다' });
    if (found && found.kind !== 'pages') {
      const refused = (error: unknown) => {
        this.asks = said(error) === ASKS;
        noDocument(this.asks ? asksText(this.path) : error);
      };
      this.shown = (await Staged.open(this.path, lesson.document, found.kind, lesson.video, this.times, allowed).catch(refused)) ?? null;
    }
    errors.push(...missed.filter((fault) => !errors.includes(fault)));
    if (this.shown) await this.placeMarks(this.shown, found?.kind !== 'flow');
    if (!errors.length && !(this.total > 0)) errors.push({ scene: null, message: '강의의 길이가 0입니다' });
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

  /** Finds what every mark is drawn on, telling of the pages and the targets that are not there. */
  private async placeMarks(shown: Shown, paged: boolean): Promise<void> {
    // where each mark was in the scene before
    const last = new Map<Step, { rects: Rect[]; from: Rect[] | null }>();
    const blocked = new Set<string>();
    // each picture not read, by the first scene it shows in, or null for none
    const lost = new Map<string, string | null>();
    for (const [i, { scene, marks }] of this.times.entries()) {
      // told of already
      if (paged && !scene.page) continue;
      const wrong = (message: string) => void this.errors.push({ scene: scene.id, message });
      const page = scene.page || null;
      for (const url of shown.blocked?.(scene) ?? []) {
        if (blocked.has(url)) continue;
        blocked.add(url);
        // a document that scrolls is all there from its first scene on
        this.warnings.push({ scene: paged ? scene.id : null, message: `인터넷의 파일은 쓰지 않습니다. 강의 폴더에 넣고 상대 경로로 적으세요: ${url}` });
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
        if (scene.show !== this.times[i - 1]?.scene.show) wrong(said(error));
      });
      const at = async (target: Target) => {
        const { held, area } = await find(shown.places(scene), target, page);
        return partOf(held, area);
      };
      const [width, height] = shown.size(scene);
      for (const mark of marks) {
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
      this.errors.push({ scene, message: `그림이 없거나, 문서가 있는 폴더 밖에 있거나, 읽을 수 없는 형식입니다: ${name}${scene ? '' : ' (이 그림이 보이는 장면은 없습니다)'}` });
    }
  }
}
