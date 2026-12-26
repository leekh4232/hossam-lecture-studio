// The PDF viewer of a class kept as a lecture (src/class/): tells the page
// read and the lines on the pages, as the PDF itself has them after each
// change: those of the pen and the marker, and the marks on text, each line of
// it as a stroke along it. Shapes, notes and text boxes are not told.
import { Lines, type Line } from '../class/lines.ts';
import type { ClassView } from '../shell/api.ts';
import type { Annot, Color, Point, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { PX_PER_PT } from '../../upstream/pdf-viewer/src/viewer/geometry.ts';

/** The widest a lecture's line can be (docs/LESSON.md). */
const WIDEST = 100;

const { view, worker } = window.hvPages!;
const hex = (color: Color) => `#${color.map((part) => Math.round(part * 255).toString(16).padStart(2, '0')).join('')}`;

/** The marks on text, and where a stroke in place of one goes: the pen, how far down the line of text, and how wide, by its height. */
const MARKS: Record<string, { pen: 'pen' | 'highlighter'; down: number; width: number }> = {
  Highlight: { pen: 'highlighter', down: 0.5, width: 1 },
  Underline: { pen: 'pen', down: 0.95, width: 0.07 },
  Squiggly: { pen: 'pen', down: 0.95, width: 0.07 },
  StrikeOut: { pen: 'pen', down: 0.5, width: 0.07 },
};

/** A place on a page turned by `turns` quarters since it was `width` by `height`, as it was before. */
function turnBack([x, y]: Point, turns: number, { width, height }: { width: number; height: number }): Point {
  if (turns === 1) return [y, height - x];
  if (turns === 2) return [width - x, height - y];
  if (turns === 3) return [width - y, x];
  return [x, y];
}

/** The lines an annotation is in a lecture, each place as `back` says it was when the class began. */
function linesOf({ kind, lines, areas, color: inks, width }: Annot, back: (point: Point) => Point = (point) => point): Line[] {
  if (!inks) return [];
  const color = hex(inks);
  const mark = MARKS[kind];
  if (!mark) return (lines ?? []).map((points) => ({ points: points.map(back), color, width }));
  return areas.map((area: Rect) => {
    const [[ax, ay], [bx, by]] = [back([area[0], area[1]]), back([area[2], area[3]])];
    const [x0, y0, x1, y1] = [Math.min(ax, bx), Math.min(ay, by), Math.max(ax, bx), Math.max(ay, by)];
    const width = (y1 - y0) * mark.width;
    // a stroke's round ends reach past it by half its width
    const [y, end] = [y0 + (y1 - y0) * mark.down, Math.min(width, x1 - x0) / 2];
    return { points: [[x0 + end, y], [x1 - end, y]], color, width, pen: mark.pen };
  });
}

/** The document a class began with, by the viewer's number. */
let doc = 0;
/** What is told of, one after another: a page's number is known only once the changes of the pages before it are read. */
let told = Promise.resolve();

window.hvClass = {
  here: () => view.doc === doc,

  async begin(tell) {
    if (!view.hasPages) throw new Error('열린 PDF가 없습니다');
    doc = view.doc;
    const ask = worker.request.bind(worker);
    if ((await ask('locks', doc, {})).file.open) throw new Error('암호가 걸린 PDF는 강의로 저장하지 못합니다');
    /** The pages' object numbers and how far each is turned: as the lecture's document has them, and now. */
    const pagesNow = () => Promise.all([ask('pageRefs', doc, {}), ask('pageTurns', doc, {})]);
    const [first, firstTurns] = await pagesNow();
    let [refs, turns] = [first, firstTurns];
    /** The number in the lecture of the page now at `i`, 0 for one put in since. */
    const numberOf = (i: number) => first.indexOf(refs[i]) + 1;

    const sizes = new Map(first.map((_, i) => [i + 1, view.sizeOf(i)]));
    const lines = new Lines({
      line({ id, page, pen, color, width, points, at }) {
        const size = sizes.get(page)!;
        return tell.line({ ink: id, page, pen, color, width: Math.min(width * PX_PER_PT, WIDEST), points: points.map(([x, y], i) => [x / size.width, y / size.height, at[i]]) });
      },
      gone: tell.gone,
    });
    // what the file has is the document's; what is not saved yet is a line of the lecture there already
    const { bytes, unsaved } = await ask('lecture', doc, {});
    /** Takes a place on the page now at `i`, `page` in the lecture, back to where it was before the page was turned. */
    const backOf = (i: number, page: number) => (point: Point) => turnBack(point, (turns[i] - firstTurns[page - 1] + 4) % 4, sizes.get(page)!);
    const read = async (i: number, page: number) => (await ask('overlay', doc, { page: i })).annots.flatMap((annot) => linesOf(annot, backOf(i, page)));
    // a page without any is not read
    const listed = await ask('list', doc, {});
    const before = performance.now();
    for (const [i, annots] of listed.entries()) {
      if (!annots.some(({ kind }) => kind === 'Ink' || kind in MARKS)) continue;
      const opacities = new Map(unsaved[i].map(({ ref, opacity }) => [ref, opacity]));
      const all = (await ask('overlay', doc, { page: i })).annots;
      lines.begin(i + 1, all.filter(({ ref }) => !opacities.has(ref)).flatMap((annot) => linesOf(annot)));
      // a line seen through is the marker's
      const penOf = (ref: number) => ((opacities.get(ref) ?? 1) < 1 ? ('highlighter' as const) : ('pen' as const));
      lines.now(i + 1, all.flatMap((annot) => linesOf(annot).map((line) => ({ pen: penOf(annot.ref), ...line }))), before);
    }

    let shown = 0;
    const show = (page: number, at: number) => {
      // a page put in since is not in the lecture, which stays where it was
      if (!page || page === shown) return;
      shown = page;
      tell.place(page, 0, at);
    };
    /** Does `then` after the changes of the pages before it are told of. */
    const next = (then: () => void | Promise<void>) => {
      // the document closed meanwhile
      told = told.then(then).catch(() => {});
    };
    const turned = () => {
      const [i, at] = [view.page, performance.now()];
      next(() => show(numberOf(i), at));
    };
    const fading: number[] = [];
    /** How many changes of the pages are not read yet, and the lecture's pages to read once they are: a place on a page now is by the pages after them. */
    let paging = 0;
    const late = new Set<number>();
    window.hvWatch = {
      turned,
      edited(pages, paged) {
        const at = performance.now();
        if (paged) paging++;
        next(async () => {
          if (paged) {
            [refs, turns] = await pagesNow();
            show(numberOf(view.page), performance.now());
            paging--;
          }
          for (const i of paged ? refs.keys() : pages) {
            const page = numberOf(i);
            if (!page || (paged && !lines.has(page) && !late.has(page))) continue;
            if (paging) late.add(page);
            else lines.now(page, await read(i, page), at);
          }
          if (!paging) late.clear();
        });
      },
      wrote(i, line, fades) {
        next(() => {
          const page = numberOf(i);
          if (!page) return;
          // the page written on is the one looked at, also with another beside it
          show(page, line.at[0]);
          const back = backOf(i, page);
          const drawn = { ...line, points: line.points.map(back), raw: line.raw.map(back), color: hex(line.color) };
          if (!fades) return lines.wrote(drawn);
          const id = lines.alone(page, drawn);
          if (id !== null) fading.push(id);
        });
      },
      faded() {
        const at = performance.now();
        next(() => {
          if (fading.length) tell.gone(fading.splice(0), at);
        });
      },
    };
    turned();
    return bytes;
  },

  async end() {
    await told;
    window.hvWatch = undefined;
    doc = 0;
  },
} satisfies ClassView;
