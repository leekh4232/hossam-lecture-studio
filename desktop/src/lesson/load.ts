// A lecture file opened (docs/LESSON.md): its files read from its folder or
// .lecture by the app (src-tauri/src/lesson/), all of it checked, and its
// pages and voices given one at a time, as hours of sound do not stay in
// memory at once. No faults stop the check: it tells all it finds.
import { invoke } from '@tauri-apps/api/core';
import type { PageSize, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { PdfWorker } from '../../upstream/pdf-viewer/src/viewer/worker-client.ts';
import { find, partOf, type Places, type Target } from '../ink/steps.ts';
import { framesOf, placed, read, timesOf, totalOf, type Fault, type Lesson, type Timed } from './lesson.ts';

/** The sound of a video, and what the player hears. */
export const RATE = 48_000;
/** The pages and the voices kept at hand: the one shown, the next and the one before. */
const KEPT = 3;

const said = (error: unknown) => (error instanceof Error ? error.message : String(error));

/** Gives what `load` does of a key, the last few kept. */
function kept<K, V>(load: (key: K) => Promise<V>): (key: K) => Promise<V> {
  const all = new Map<K, Promise<V>>();
  return (key) => {
    const got = all.get(key) ?? load(key);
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
const decode = (bytes: ArrayBuffer): Promise<AudioBuffer> => new OfflineAudioContext(2, 1, RATE).decodeAudioData(bytes);

export class Opened {
  readonly path: string;
  lesson: Lesson | null = null;
  times: Timed[] = [];
  total = 0;
  errors: Fault[] = [];
  warnings: Fault[] = [];
  /** The sizes of the document's pages, in points. */
  pages: PageSize[] = [];
  private readonly worker = new PdfWorker();
  private doc = 0;

  private constructor(path: string) {
    this.path = path;
  }

  /** Opens the lecture at `path` and checks all of it. */
  static async at(path: string): Promise<Opened> {
    const opened = new Opened(path);
    try {
      await opened.check();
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
    this.worker.release();
  }

  /** The voice of scene `i`, null for one without. */
  readonly voice = kept(async (i: number): Promise<AudioBuffer | null> => {
    const { audio } = this.lesson!.scenes[i];
    return audio === null ? null : decode(await readOf(this.path, audio));
  });

  /** Page `page` (1 first) as large as the video holds it, and the pixels to a point. */
  readonly sheet = kept(async (page: number): Promise<{ picture: ImageBitmap; scale: number }> => {
    const { width, height } = this.lesson!.video;
    const size = this.pages[page - 1];
    const scale = Math.min(width / size.width, height / size.height);
    return { picture: await this.worker.request('render', this.doc, { page: page - 1, scale }), scale };
  });

  private async check(): Promise<void> {
    const text = new TextDecoder().decode(await readOf(this.path, 'lesson.json'));
    let value: unknown;
    try {
      value = JSON.parse(text);
    } catch (error) {
      throw new Error(`lesson.json을 읽지 못했습니다: ${said(error)}`);
    }
    const { lesson, errors, warnings } = read(value);
    Object.assign(this, { lesson, errors, warnings });
    if (!lesson) return;
    if (lesson.document) await this.openDocument(lesson.document).catch((error) => errors.push({ scene: null, message: said(error) }));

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
    warnings.push(...timed.warnings);
    if (this.pages.length) await this.placeMarks();
    if (!errors.length && !(this.total > 0)) errors.push({ scene: null, message: '강의의 길이가 0입니다' });
  }

  private async openDocument(file: string): Promise<void> {
    if (!/\.pdf$/i.test(file)) throw new Error(`document: 지금은 PDF 강의만 됩니다(${file})`);
    const data = await readOf(this.path, file).catch((error) => {
      throw new Error(`document: ${said(error)}`);
    });
    const { doc, result } = await this.worker.open(data);
    if (!result.ok) throw new Error(result.reason === 'password' ? `document: 암호가 걸린 PDF는 쓰지 못합니다(${file})` : `document: PDF를 읽지 못했습니다(${file})`);
    this.doc = doc;
    this.pages = result.pages;
  }

  /** Finds what every mark is drawn on, telling of the pages and the targets that are not there. */
  private async placeMarks(): Promise<void> {
    const places: Places<Rect[]> = {
      texts: async (needle, page) => (await this.worker.request('textPlaces', this.doc, { page: page! - 1, needle })).map(({ around, rects }) => ({ around, hold: () => rects })),
      pictures: async (page) =>
        (await this.worker.request('pageImages', this.doc, { page: page! - 1 })).map((rect) => ({ around: `그림 ${Math.round(rect[2] - rect[0])}×${Math.round(rect[3] - rect[1])}pt`, hold: () => [rect] })),
      whole: (page) => [[0, 0, this.pages[page - 1].width, this.pages[page - 1].height]],
    };
    for (const { scene, marks } of this.times) {
      if (!scene.page) continue;
      if (scene.page > this.pages.length) {
        this.errors.push({ scene: scene.id, message: `${scene.page}쪽이 없습니다. 문서는 ${this.pages.length}쪽까지 있습니다` });
        continue;
      }
      const at = async (target: Target) => {
        const { held, area } = await find(places, target, scene.page);
        return partOf(held, area);
      };
      // those kept from the scene before have their places
      for (const mark of marks.filter(({ step }) => scene.steps.includes(step))) {
        const { target, from } = mark.step;
        try {
          placed(mark, await at(target!), from && mark.shape === 'arrow' ? await at(from) : null);
        } catch (error) {
          this.errors.push({ scene: scene.id, message: `${mark.at + 1}번째 판서: ${said(error)}` });
        }
      }
    }
  }
}
