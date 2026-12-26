// A Slidev deck of a class kept as a lecture (src/class/): tells the slide and
// the click shown, which the deck says (html-bridge.js), and the pen lines on
// it. The lines of a slide go as it is left (DESIGN 「Slidev 쪽 넘김」).
import { Lines, type Line } from '../class/lines.ts';
import type { SlideBox } from '../export/layout.ts';
import type { Ink, Stroke } from '../ink/ink.ts';
import type { ClassView, Telling } from '../shell/api.ts';

/** The slide shown, how many of its clicks, and where it is. */
export type SlidePlace = { page: number | null; click: number; box: SlideBox | null };

/** How long the deck may take to say its slide, in milliseconds. */
const WAIT = 3000;

export class DeckClass implements ClassView {
  private readonly ink: Ink;
  /** Has the deck tell where it is, or stop. */
  private readonly ask: (on: boolean) => void;
  private going: { tell: Telling; lines: Lines; at: SlidePlace & { page: number; box: SlideBox } } | null = null;
  private heard: ((place: SlidePlace) => void) | null = null;

  constructor(ink: Ink, ask: (on: boolean) => void) {
    this.ink = ink;
    this.ask = ask;
  }

  here = () => this.going !== null;

  async begin(tell: Telling): Promise<null> {
    const place = await new Promise<SlidePlace | null>((resolve) => {
      this.heard = resolve;
      setTimeout(() => resolve(null), WAIT);
      this.ask(true);
    });
    this.heard = null;
    const { page, box } = place ?? { page: null, box: null };
    if (!place || page === null || !box) {
      this.ask(false);
      throw new Error('이 Slidev 덱의 쪽 번호를 읽지 못했습니다. 발표자 화면이 아닌 슬라이드 화면을 열거나, 빌드한 덱이면 Slidev 판을 확인해 주세요');
    }
    const lines = new Lines({
      line: ({ id, page, pen, color, width, points, at }) => {
        const { box: [left, top, wide, high], size } = this.going!.at.box;
        return tell.line({ ink: id, page, pen, color, width: (width * size[0]) / wide, points: points.map(([x, y], i) => [(x - left) / wide, (y - top) / high, at[i]]) });
      },
      gone: tell.gone,
    });
    this.going = { tell, lines, at: { ...place, page, box } };
    const now = performance.now();
    tell.place(page, place.click, now);
    // the lines there already are none of the document's, which is copied from its file
    lines.now(page, this.lines(), now);
    this.ink.watch = {
      wrote: (stroke, raw, at) => lines.wrote({ ...lineOf(stroke), raw, at }),
      changed: () => lines.now(this.going!.at.page, this.lines(), performance.now()),
    };
    return null;
  }

  async end(): Promise<void> {
    this.ink.watch = null;
    this.going = null;
    this.ask(false);
  }

  /** The deck goes to slide `page`: its lines go with the slide left, at once, before the deck says the click. */
  leave(page: number | null): void {
    if (!this.going || page === null || page === this.going.at.page) return;
    const { tell, lines, at } = this.going;
    const now = performance.now();
    lines.now(at.page, [], now);
    Object.assign(at, { page, click: 0 });
    tell.place(page, 0, now);
  }

  /** The deck loaded its page anew, which has been asked nothing: it is asked again. */
  again(): void {
    if (this.going) this.ask(true);
  }

  /** The deck says where it is. */
  said({ page, click, box }: SlidePlace): void {
    this.heard?.({ page, click, box });
    if (!this.going || page === null) return;
    this.leave(page);
    const { tell, at } = this.going;
    if (box) at.box = box;
    if (click === at.click) return;
    at.click = click;
    tell.place(page, click, performance.now());
  }

  private lines(): Line[] {
    return this.ink.strokes.map(lineOf);
  }
}

const lineOf = ({ tool, color, width, points }: Stroke) => ({ points, color, width, pen: tool === 'marker' ? ('highlighter' as const) : ('pen' as const) });
