// The document of a lecture that is not a PDF: a Slidev deck, an HTML, an md
// or a notebook (docs/LESSON.md 「문서의 형식」). The app draws what each scene
// shows of it once, as the lecture is checked (src-tauri/src/lesson/stage.rs),
// with where all it marks is; the player and the video take those pictures.
import { invoke } from '@tauri-apps/api/core';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { find, type Place, type Places, type Target } from '../ink/steps.ts';
import { viewOf, type Scene, type Timed, type Video } from './lesson.ts';
import type { Lost, Shown, Sheet, Word } from './load.ts';
import { scaleOf, type Page } from './looks.ts';

type Told = { around: string; rects: Rect[] }[];
/** What stage.js says of a view: where the document is in the window, its own pixel in the window's, and the places sought. */
type Drawn = { error?: undefined; box: Rect; unit: number; shown: Told | null; places: Told[]; words: [text: string, rects: Rect[]][]; /** The words cut off. */ cut: string[] };
/** With the web addresses the page was kept from, and the pictures it could not read. */
type Said = ({ error: string } | Drawn) & { blocked?: string[]; lost?: Lost[] };
type View = { said: Said; picture: Blob; sought: string[] };
type Wanted = { scene: Scene; sought: string[] };

/** What a target is looked for by: its text, or the pictures; null for a part of the page. */
const soughtOf = ({ text, picture }: Target): string | null => (typeof text === 'string' ? JSON.stringify({ text }) : picture !== undefined ? '{}' : null);
const placesOf = (told: Told): Place<Rect[]>[] => told.map(({ around, rects }) => ({ around, hold: () => rects }));

export class Staged implements Shown {
  private readonly views = new Map<string, View>();
  private readonly path: string;
  private readonly document: string;
  private readonly slides: boolean;
  private readonly video: Video;
  private readonly allowed: boolean;

  /** `document` of the lecture at `path`, `allowed` when the user just let its code run. */
  constructor(path: string, document: string, kind: 'slides' | 'flow', video: Video, allowed: boolean) {
    this.path = path;
    this.document = document;
    this.slides = kind === 'slides';
    this.video = video;
    this.allowed = allowed;
  }

  async want(times: Timed[]): Promise<void> {
    const wanted = new Map<string, { scene: Scene; sought: Set<string> }>();
    for (const { scene, marks } of times) {
      // one whose page was not said right is told of already
      if (this.slides && !scene.page) continue;
      const key = viewOf(scene);
      const view = wanted.get(key) ?? { scene, sought: new Set() };
      wanted.set(key, view);
      for (const { step } of marks) for (const target of step.do === 'ink' ? [] : [step.target, step.from]) view.sought.add((target && soughtOf(target)) ?? '');
      view.sought.delete('');
    }
    const missing = [...wanted].flatMap(([key, { scene, sought }]) => {
      const had = this.views.get(key)?.sought;
      const rest = [...sought].filter((each) => !had?.includes(each));
      return had && !rest.length ? [] : [{ scene, sought: [...(had ?? []), ...rest] }];
    });
    if (missing.length) await this.draw(missing);
  }

  /** Has the app draw what each scene of `all` shows, and say where all that is sought in it is. */
  private async draw(all: Wanted[]): Promise<void> {
    const bytes = await invoke<ArrayBuffer>('lesson_stage', {
      path: this.path,
      document: this.document,
      slidev: this.slides,
      allowed: this.allowed,
      width: this.video.width,
      height: this.video.height,
      views: all.map(({ scene: { page, click, show }, sought }) => ({ slides: this.slides, page, click, show, seek: sought.map((each) => JSON.parse(each)) })),
    });
    let at = 0;
    const next = () => {
      const length = new DataView(bytes).getUint32(at, true);
      at += 4 + length;
      return new Uint8Array(bytes, at - length, length);
    };
    for (const { scene, sought } of all) {
      const said: Said = JSON.parse(new TextDecoder().decode(next()));
      const picture = new Blob([next()], { type: 'image/png' });
      const before = this.views.get(viewOf(scene));
      // drawn once more for another mark on it, it is the picture it was, kept from the same addresses
      this.views.set(viewOf(scene), before ? { said: { ...said, blocked: before.said.blocked }, picture: before.picture, sought } : { said, picture, sought });
    }
  }

  async check(scene: Scene): Promise<void> {
    const { said } = this.views.get(viewOf(scene))!;
    if (said.error !== undefined) throw new Error(said.error);
  }

  async found(scene: Scene): Promise<void> {
    const { shown } = this.views.get(viewOf(scene))!.said as Drawn;
    if (!scene.show || !shown) return;
    const told = async () => placesOf(shown);
    await find({ texts: told, pictures: told }, scene.show, null).catch((error) => {
      throw new Error(`show: ${error.message}`);
    });
  }

  places(scene: Scene): Places<Rect[]> {
    const key = viewOf(scene);
    const { box } = this.views.get(key)!.said as Drawn;
    const of = async (each: object) => {
      const wanted = JSON.stringify(each);
      const { sought: had } = this.views.get(key)!;
      if (!had.includes(wanted)) await this.draw([{ scene, sought: [...had, wanted] }]);
      const { said, sought } = this.views.get(key)!;
      if (said.error !== undefined) throw new Error(said.error);
      return placesOf(said.places[sought.indexOf(wanted)]);
    };
    return { texts: (text) => of({ text }), pictures: () => of({}), whole: () => [[0, 0, box[2], box[3]]] };
  }

  blocked(scene: Scene): string[] {
    return this.views.get(viewOf(scene))!.said.blocked ?? [];
  }

  lost(scene: Scene): Lost[] {
    return this.views.get(viewOf(scene))!.said.lost ?? [];
  }

  size(scene: Scene): [number, number] {
    const { box } = this.views.get(viewOf(scene))!.said as Drawn;
    return [box[2], box[3]];
  }

  async words(scene: Scene): Promise<Word[]> {
    return (this.views.get(viewOf(scene))!.said as Drawn).words.map(([text, rects]) => ({ text, rects }));
  }

  async page(scene: Scene): Promise<Page> {
    const { unit, cut } = this.views.get(viewOf(scene))!.said as Drawn;
    const size = this.size(scene);
    return { size, scale: scaleOf(size, this.video), unit, words: await this.words(scene), cut };
  }

  async sheet(scene: Scene): Promise<Sheet> {
    const { said, picture } = this.views.get(viewOf(scene))!;
    const { box, unit } = said as Drawn;
    const drawn = await createImageBitmap(picture);
    return { picture: drawn, scale: drawn.width / box[2], unit };
  }

  close(): void {}
}
