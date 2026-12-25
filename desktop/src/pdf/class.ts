// The PDF viewer of a class kept as a lecture (src/class/): tells the page
// read and the lines on the pages, as the PDF itself has them after each
// change: those of the pen and the marker, and the marks on text, each line of
// it as a stroke along it. Shapes, notes and text boxes are not told.
import { Lines, type Line } from '../class/lines.ts';
import type { ClassView } from '../shell/api.ts';
import type { Annot, Color, Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';

/** The page a lecture's document is laid out on, in CSS pixels (docs/LESSON.md 「문서를 화면에 놓는 법」). */
const [WIDE, HIGH] = [1280, 720];

const { view, worker } = window.hvPages!;
const hex = (color: Color) => `#${color.map((part) => Math.round(part * 255).toString(16).padStart(2, '0')).join('')}`;

/** The marks on text, and where a stroke in place of one goes: the pen, how far down the line of text, and how wide, by its height. */
const MARKS: Record<string, { pen: 'pen' | 'highlighter'; down: number; width: number }> = {
  Highlight: { pen: 'highlighter', down: 0.5, width: 1 },
  Underline: { pen: 'pen', down: 0.95, width: 0.07 },
  Squiggly: { pen: 'pen', down: 0.95, width: 0.07 },
  StrikeOut: { pen: 'pen', down: 0.5, width: 0.07 },
};

/** The lines an annotation is in a lecture. */
function linesOf({ kind, lines, areas, color: inks, width }: Annot): Line[] {
  if (!inks) return [];
  const color = hex(inks);
  const mark = MARKS[kind];
  if (!mark) return (lines ?? []).map((points) => ({ points, color, width }));
  return areas.map(([x0, y0, x1, y1]: Rect) => {
    const width = (y1 - y0) * mark.width;
    // a stroke's round ends reach past it by half its width
    const [y, end] = [y0 + (y1 - y0) * mark.down, Math.min(width, x1 - x0) / 2];
    return { points: [[x0 + end, y], [x1 - end, y]], color, width, pen: mark.pen };
  });
}

/** The document a class began with, by the viewer's number. */
let doc = 0;
/** The changes of its pages, read and told of one after another. */
let told = Promise.resolve();

window.hvClass = {
  here: () => view.doc === doc,

  async begin(tell) {
    if (!view.hasPages) throw new Error('열린 PDF가 없습니다');
    doc = view.doc;
    const ask = worker.request.bind(worker);
    if ((await ask('locks', doc, {})).file.open) throw new Error('암호가 걸린 PDF는 강의로 저장하지 못합니다');
    /** The pages as the lecture's document has them, by their object numbers, and those of the pages now. */
    const first = await ask('pageRefs', doc, {});
    let refs = first;
    /** The number in the lecture of the page now at `i`, 0 for one put in since. */
    const numberOf = (i: number) => first.indexOf(refs[i]) + 1;

    const sizes = new Map(first.map((_, i) => [i + 1, view.sizeOf(i)]));
    const lines = new Lines({
      line({ id, page, pen, color, width, points, at }) {
        const size = sizes.get(page)!;
        const scale = Math.min(WIDE / size.width, HIGH / size.height);
        return tell.line({ ink: id, page, pen, color, width: width * scale, points: points.map(([x, y], i) => [x / size.width, y / size.height, at[i]]) });
      },
      gone: tell.gone,
    });
    // what the file has is the document's; what is not saved yet is a line of the lecture there already
    const { bytes, unsaved } = await ask('lecture', doc, {});
    const read = async (i: number) => (await ask('overlay', doc, { page: i })).annots.flatMap(linesOf);
    // a page without any is not read
    const listed = await ask('list', doc, {});
    const before = performance.now();
    for (const [i, annots] of listed.entries()) {
      if (!annots.some(({ kind }) => kind === 'Ink' || kind in MARKS)) continue;
      const opacities = new Map(unsaved[i].map(({ ref, opacity }) => [ref, opacity]));
      const all = (await ask('overlay', doc, { page: i })).annots;
      lines.begin(i + 1, all.filter(({ ref }) => !opacities.has(ref)).flatMap(linesOf));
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
    const turned = () => show(numberOf(view.page), performance.now());
    const fading: number[] = [];
    window.hvWatch = {
      turned,
      edited(pages, paged) {
        const at = performance.now();
        told = told
          .then(async () => {
            if (paged) {
              refs = await ask('pageRefs', doc, {});
              turned();
            }
            for (const i of paged ? refs.keys() : pages) {
              const page = numberOf(i);
              if (page && (!paged || lines.has(page))) lines.now(page, await read(i), at);
            }
          })
          // the document closed meanwhile
          .catch(() => {});
      },
      wrote(i, line, fades) {
        const page = numberOf(i);
        if (!page) return;
        // the page written on is the one looked at, also with another beside it
        show(page, line.at[0]);
        const drawn = { ...line, color: hex(line.color) };
        if (!fades) return lines.wrote(drawn);
        const id = lines.alone(page, drawn);
        if (id !== null) fading.push(id);
      },
      faded() {
        if (fading.length) tell.gone(fading.splice(0), performance.now());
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
