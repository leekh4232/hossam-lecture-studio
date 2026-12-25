// Where the AI draws on a PDF (src/ink/drawing.ts): over its pages, in the
// PDF's points, so that a mark keeps its place at any zoom. It is no
// annotation: nothing of it goes into the file, its undo or its print.
import { Drawing, type Held, type Place } from '../ink/drawing.ts';
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { PX_PER_PT } from '../../upstream/pdf-viewer/src/viewer/geometry.ts';

const { view, worker } = window.hvPages!;

// above the annotations, which the pages show in their picture and their boxes
document.head.append(Object.assign(document.createElement('style'), { textContent: '.layer.ai{z-index:4}.layer.ai>svg{inset:0;width:100%;height:100%;overflow:visible}' }));

/** The drawing of page `i`, in points: one for all its marks. */
function layerOf(i: number): SVGElement {
  const layer = view.layer(i, 'ai');
  let svg = layer.querySelector('svg');
  if (!svg) {
    svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    const { width, height } = view.sizeOf(i);
    svg.setAttribute('viewBox', `0 0 ${width} ${height}`);
    svg.setAttribute('preserveAspectRatio', 'none');
    layer.append(svg);
  }
  return svg;
}

/** `rects` of page `i`, until the pages are shown anew, as after one was moved. */
function held(i: number, rects: Rect[]): Held {
  const svg = layerOf(i);
  return {
    layer: () => (svg.isConnected ? svg : null),
    rects: () => rects,
    unit: () => 1 / PX_PER_PT,
    reveal: (rect) => view.reveal(i, rect),
  };
}

window.hvDraw = new Drawing({
  anyPage: true,
  async texts(needle, page): Promise<Place[]> {
    const places = await worker.request('textPlaces', view.doc, { page: page! - 1, needle });
    return places.map(({ around, rects }) => ({ around, hold: () => held(page! - 1, rects) }));
  },
  async pictures(page): Promise<Place[]> {
    const rects = await worker.request('pageImages', view.doc, { page: page! - 1 });
    return rects.map((rect) => ({ around: `그림 ${Math.round(rect[2] - rect[0])}×${Math.round(rect[3] - rect[1])}pt`, hold: () => held(page! - 1, [rect]) }));
  },
  whole(page) {
    const { width, height } = view.sizeOf(page - 1);
    return held(page - 1, [[0, 0, width, height]]);
  },
});
