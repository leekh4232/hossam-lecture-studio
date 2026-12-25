// The document of a lecture that is not a PDF: a Slidev deck, an HTML, an md
// or a notebook (docs/LESSON.md 「문서의 형식」). The app draws what each scene
// shows of it once, as the lecture is checked (src-tauri/src/lesson/stage.rs),
// with where all it marks is; the player and the video take those pictures.
import { invoke } from '@tauri-apps/api/core';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { find, type Place, type Places, type Target } from '../ink/steps.ts';
import { viewOf, type Scene, type Timed, type Video } from './lesson.ts';
import type { Lost, Shown, Sheet } from './load.ts';

type Told = { around: string; rects: Rect[] }[];
/** What stage.js says of a view: where the document is in the window, its own pixel in the window's, and the places sought. */
type Drawn = { error?: undefined; box: Rect; unit: number; shown: Told | null; places: Told[] };
/** With the web addresses the page was kept from, and the pictures it could not read. */
type Said = ({ error: string } | Drawn) & { blocked?: string[]; lost?: Lost[] };
type View = { said: Said; picture: Blob; sought: string[] };

/** What a target is looked for by: its text, or the pictures; null for a part of the page. */
const soughtOf = ({ text, picture }: Target): string | null => (typeof text === 'string' ? JSON.stringify({ text }) : picture !== undefined ? '{}' : null);
const placesOf = (told: Told): Place<Rect[]>[] => told.map(({ around, rects }) => ({ around, hold: () => rects }));

export class Staged implements Shown {
  private readonly views: Map<string, View>;

  private constructor(views: Map<string, View>) {
    this.views = views;
  }

  /** Has the app draw `document` of the lecture at `path` as each scene of `times` shows it, `allowed` when the user just let its code run. */
  static async open(path: string, document: string, kind: 'slides' | 'flow', video: Video, times: Timed[], allowed: boolean): Promise<Staged> {
    const slides = kind === 'slides';
    const wanted = new Map<string, { scene: Scene; sought: Set<string> }>();
    for (const { scene, marks } of times) {
      // one whose page was not said right is told of already
      if (slides && !scene.page) continue;
      const key = viewOf(scene);
      const view = wanted.get(key) ?? { scene, sought: new Set() };
      wanted.set(key, view);
      for (const { step } of marks) for (const target of [step.target, step.from]) view.sought.add((target && soughtOf(target)) ?? '');
      view.sought.delete('');
    }
    const all = [...wanted].map(([key, { scene, sought }]) => ({ key, scene, sought: [...sought] }));
    const bytes = await invoke<ArrayBuffer>('lesson_stage', {
      path,
      document,
      slidev: slides,
      allowed,
      width: video.width,
      height: video.height,
      views: all.map(({ scene: { page, click, show }, sought }) => ({ slides, page, click, show, seek: sought.map((each) => JSON.parse(each)) })),
    });
    let at = 0;
    const next = () => {
      const length = new DataView(bytes).getUint32(at, true);
      at += 4 + length;
      return new Uint8Array(bytes, at - length, length);
    };
    return new Staged(new Map(all.map(({ key, sought }) => [key, { said: JSON.parse(new TextDecoder().decode(next())), picture: new Blob([next()], { type: 'image/png' }), sought }])));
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
    const { said, sought } = this.views.get(viewOf(scene))!;
    const { box, places } = said as Drawn;
    const of = async (each: object) => placesOf(places[sought.indexOf(JSON.stringify(each))] ?? []);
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

  async sheet(scene: Scene): Promise<Sheet> {
    const { said, picture } = this.views.get(viewOf(scene))!;
    const { box, unit } = said as Drawn;
    const drawn = await createImageBitmap(picture);
    return { picture: drawn, scale: drawn.width / box[2], unit };
  }

  close(): void {}
}
