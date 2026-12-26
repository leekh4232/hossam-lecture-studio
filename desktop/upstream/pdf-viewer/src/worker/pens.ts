// The pens of the Android app (PC판, desktop/DESIGN.md 「Android의 펜」): a
// drawing of its 연필, 만년필 or 크레용 has the key HPVPen and an appearance
// the app draws itself, which mupdf would draw anew as a plain line whenever
// the drawing changes. Here it is drawn as the app draws it, with the same
// numbers: a drawing changed here can be changed there again. What must stay
// the same as in android/: PenKind.kt, NibOutline.kt, GrainPaper.kt and
// GrainRaster.kt (core/model), PdfPens.kt (engine/pdf).
//
// << /Kind /pencil /Strokes [ << /D (how hard and how far leaned at each point) /P [ its pictures ] >> … ] >>
// a picture: << … /HPVAt [ left top ] /HPVPage [ a b c d e f ] >>
//
// /Strokes goes with /InkList, one for one; a 사인펜 has none and is a plain line.
import * as mupdf from 'mupdf';
import type { Color, Point, Rect } from '../shared/protocol.ts';

/** A point of a line: where, how hard the pen was pressed (0 to 1), and how far it leaned (degrees). */
type Felt = [x: number, y: number, pressure: number, tilt: number];
type Style = { color: Color; width: number; opacity: number };

type Nib = { slant: number; flat: number; thinnest: number; thickest: number };
type Grain = {
  /** The grains of the paper: their radius in cells, and how strong they are. */
  paper: [radius: number, strength: number][];
  spread: number;
  swell: number;
  lightest: number;
  heaviest: number;
  curve: number;
  softness: number;
  seep: number;
  body: number;
  flow: number;
  lean: [from: number, to: number];
  leanWidth: number;
  leanFade: number;
};

export const NIBS: Record<string, Nib> = { fountain: { slant: -45, flat: 0.38, thinnest: 0.45, thickest: 1.35 } };
export const GRAINS: Record<string, Grain> = {
  pencil: {
    paper: [[0, 1], [1, 0.8], [4, 0.3]],
    spread: 1.25,
    swell: 0.3,
    lightest: 0.3,
    heaviest: 1.2,
    curve: 0.75,
    softness: 0.6,
    seep: 0.4,
    body: 0.5,
    flow: 2.4,
    lean: [45, 62],
    leanWidth: 3.5,
    leanFade: 0.4,
  },
  crayon: {
    paper: [[1, 0.7], [3, 1], [6, 0.4]],
    spread: 1,
    swell: 0.2,
    lightest: 0.45,
    heaviest: 1.15,
    curve: 0.8,
    softness: 0.35,
    seep: 0.5,
    body: 1,
    flow: 3,
    lean: [50, 65],
    leanWidth: 3,
    leanFade: 0.25,
  },
};

const PEN = 'HPVPen';
/** Where a picture of a line is on the page, in cells from its upper left. */
const CORNER = 'HPVAt';
/** What took places of the page to those of the PDF as the picture was drawn: another once the page was turned or cut, by any program. */
const PAGE = 'HPVPage';
/** The first line of an appearance either app drew. */
const MARK = '%HPVPen\n';
const PRESSURE = 0.5;

// ---------- the lines ----------

const strokesOf = (annot: mupdf.PDFAnnotation) => annot.getObject().get(PEN, 'Strokes');

/** The lines of a drawing, their points with how the pen was held where that is kept. */
export function linesOf(annot: mupdf.PDFAnnotation): Point[][] {
  const lines: Point[][] = annot.getInkList();
  const strokes = strokesOf(annot);
  if (!strokes.isArray()) return lines;
  return lines.map((line, i) => {
    const kept = strokes.get(i, 'D');
    const feel = kept.isString() ? kept.asByteString() : null;
    // another program changed the line: how it was pressed cannot be told
    const known = feel?.length === line.length * 2;
    return line.map(([x, y], k): Felt => (known ? [x, y, feel[k * 2] / 100, feel[k * 2 + 1]] : [x, y, PRESSURE, 0]) as Felt) as unknown as Point[];
  });
}

/** Half of how wide the drawing is at a point, by its pen. */
export function halfOf(annot: mupdf.PDFAnnotation): (p: Point) => number {
  const width = annot.getBorderWidth();
  const kind = annot.getObject().get(PEN, 'Kind');
  const name = kind.isName() ? kind.asName() : '';
  if (name in NIBS) return (p) => nibHalf(NIBS[name], width, felt(p));
  if (name in GRAINS) return (p) => grainHalf(GRAINS[name], width, felt(p));
  return () => width / 2;
}

const nibHalf = (nib: Nib, width: number, p: Felt) => (width / 2) * (nib.thinnest + (nib.thickest - nib.thinnest) * p[2]);
const grainHalf = (grain: Grain, width: number, p: Felt) => (width * grain.spread * (1 + grain.swell * (p[2] - PRESSURE)) + leaning(grain, p) * (grain.leanWidth + width)) / 2;
/** How far the pen leans, 0 to 1. */
function leaning(grain: Grain, p: Felt): number {
  const t = clamped((p[3] - grain.lean[0]) / (grain.lean[1] - grain.lean[0]));
  return t * t * (3 - 2 * t);
}

/** Moves the points of `lines` by `to`; how the pen was held stays. */
export const moved = (lines: Point[][], to: (p: Point) => Point): Point[][] =>
  lines.map((line) => line.map(([x, y, ...feel]) => [...to([x, y]), ...feel] as unknown as Point));

/** Gives a drawing `lines` in place of the ones it has; one that is in `before`, the lines it had, keeps its pictures. */
export function setLines(pdf: mupdf.PDFDocument, annot: mupdf.PDFAnnotation, lines: Point[][], before: Point[][] = []): void {
  annot.setInkList(lines.map((line) => line.map(([x, y]): Point => [x, y])));
  const old = strokesOf(annot);
  if (!old.isArray()) return;
  const strokes = pdf.newArray();
  for (const line of lines) {
    const at = before.indexOf(line);
    const kept = at < 0 ? null : old.get(at);
    strokes.push(kept?.isDictionary() ? kept : strokeOf(pdf, line));
  }
  annot.getObject().get(PEN).put('Strokes', strokes);
}

/** Tells of `lines` added to a drawing after the ones it had. */
export function addStrokes(pdf: mupdf.PDFDocument, annot: mupdf.PDFAnnotation, lines: Point[][]): void {
  const strokes = strokesOf(annot);
  if (strokes.isArray()) for (const line of lines) strokes.push(strokeOf(pdf, line));
}

function strokeOf(pdf: mupdf.PDFDocument, line: Point[]): mupdf.PDFObject {
  const stroke = pdf.newDictionary();
  stroke.put('D', pdf.newByteString(new Uint8Array(line.flatMap((p) => feelOf(p).map(Math.round)))));
  return stroke;
}

const feelOf = (p: Point): [number, number] => {
  const [, , pressure = PRESSURE, tilt = 0] = p as unknown as Felt;
  return [pressure * 100, tilt];
};
const felt = ([x, y, pressure = PRESSURE, tilt = 0]: number[]): Felt => [x, y, pressure, tilt];

// ---------- the appearance ----------

/** Lets the pictures of a drawing go, to be drawn again: its width changed, or another program drew it since. */
export function forgetPictures(annot: mupdf.PDFAnnotation, always: boolean): void {
  const strokes = strokesOf(annot);
  if (!strokes.isArray()) return;
  const form = annot.getObject().get('AP', 'N');
  if (!always && form.isStream() && form.readStream().asString().startsWith(MARK)) return;
  strokes.forEach((stroke) => stroke.isDictionary() && stroke.delete('P'));
}

/** Gives the pictures of a drawing another color, which is a picture of one cell under the grain. */
export function tintPictures(annot: mupdf.PDFAnnotation, color: Color): void {
  strokesOf(annot).forEach((stroke) => stroke.get('P').forEach((picture) => picture.writeStream(bytesOf(color))));
}

const bytesOf = (color: Color) => new Uint8Array(color.map((v) => Math.round(v * 255)));

/** Puts the look of its pen in the appearance mupdf drew of `annot`, and fits its box to it; one without a pen of its own stays. */
export function paintPen(pdf: mupdf.PDFDocument, page: mupdf.PDFPage, annot: mupdf.PDFAnnotation, color: Color): void {
  const obj = annot.getObject();
  const kind = obj.get(PEN, 'Kind');
  const name = kind.isName() ? kind.asName() : '';
  const form = obj.get('AP', 'N');
  const lines = linesOf(annot).map((line) => line.map(felt));
  if (!(name in NIBS || name in GRAINS) || !form.isStream() || !lines.some((line) => line.length)) return;
  const toPdf = mupdf.Matrix.invert(page.getTransform());
  const style = { color, width: annot.getBorderWidth(), opacity: annot.getOpacity() };
  const { box, content, resources } = name in NIBS ? paintNib(NIBS[name], lines, style, toPdf) : paintGrain(pdf, annot, GRAINS[name], lines, style, toPdf);
  const rect = mupdf.Rect.transform(box, toPdf);
  form.writeStream(MARK + content);
  form.put('BBox', rect);
  form.put('Resources', resources);
  obj.put('Rect', rect);
  // the margin of the plain lines
  obj.delete('RD');
}

type Painted = { box: Rect; content: string; resources: Record<string, unknown> };

function paintNib(nib: Nib, lines: Felt[][], { color, width, opacity }: Style, m: mupdf.Matrix): Painted {
  const shapes = lines.flatMap((line) => (line.length ? outline(nib, line, width) : []));
  const at = ([x, y]: Point) => `${rounded(x * m[0] + y * m[2] + m[4], 100)} ${rounded(x * m[1] + y * m[3] + m[5], 100)}`;
  const paths = shapes.map((shape) => shape.map((p, i) => `${at(p)} ${i ? 'l' : 'm'}\n`).join(''));
  return {
    box: around(shapes.flat(), 1),
    content: `/A gs ${color.map((v) => rounded(v, 1000)).join(' ')} rg\n${paths.join('')}f`,
    resources: { ExtGState: { A: { ca: opacity } } },
  };
}

function paintGrain(pdf: mupdf.PDFDocument, annot: mupdf.PDFAnnotation, grain: Grain, lines: Felt[][], style: Style, toPdf: mupdf.Matrix): Painted {
  const strokes = strokesOf(annot);
  const images: Record<string, mupdf.PDFObject> = {};
  let content = '';
  let count = 0;
  let box = around(lines.flat(), 1);
  lines.forEach((line, i) => {
    let stroke = strokes.get(i);
    // another program may have changed the lines
    if (!stroke.isDictionary()) stroke = strokes.put(i, strokeOf(pdf, line as unknown as Point[]));
    if (!stand(stroke.get('P'), toPdf)) {
      const pictures = pdf.newArray();
      for (const mask of draw(grain, line, style)) pictures.push(pictureOf(pdf, mask, style.color, toPdf));
      stroke.put('P', pictures);
    }
    stroke.get('P').forEach((picture) => {
      const [x0, y0, x1, y1] = placeOf(picture);
      // leaned a little: mupdf stretches a picture that stands straight to the
      // cells of the screen, which moves the grain as the page is zoomed
      const place = mupdf.Matrix.concat([x1 - x0, SKEW, 0, y0 - y1, x0, y1], toPdf);
      images[`P${count}`] = picture;
      content += `q ${place.map((v) => rounded(v, 1e5)).join(' ')} cm /P${count++} Do Q\n`;
      box = [Math.min(box[0], x0), Math.min(box[1], y0), Math.max(box[2], x1), Math.max(box[3], y1)];
    });
  });
  return { box, content, resources: { XObject: images } };
}

const SKEW = 1e-3;
/** Not so fine that its text would have an exponent, which a content stream does not take. */
const rounded = (v: number, scale: number) => Math.round(v * scale) / scale;

function around(points: number[][], by: number): Rect {
  let [x0, y0, x1, y1] = [Infinity, Infinity, -Infinity, -Infinity];
  for (const [x, y] of points) [x0, y0, x1, y1] = [Math.min(x0, x), Math.min(y0, y), Math.max(x1, x), Math.max(y1, y)];
  return [x0 - by, y0 - by, x1 + by, y1 + by];
}

/** Whether `pictures` of a line are there and were drawn on the page as it lies now; those of before HPVPage are drawn again once. */
function stand(pictures: mupdf.PDFObject, toPdf: mupdf.Matrix): boolean {
  if (!pictures.isArray()) return false;
  let stood = true;
  pictures.forEach((picture) => {
    const page = picture.get(PAGE);
    stood &&= page.isArray() && toPdf.every((v, i) => Math.abs(page.get(i).asNumber() - v) <= 0.05);
  });
  return stood;
}

/** Where a picture is on the page, in points from its upper left. */
function placeOf(picture: mupdf.PDFObject): Rect {
  const [left, top] = [picture.get(CORNER, 0).asNumber(), picture.get(CORNER, 1).asNumber()];
  const mask = picture.get('SMask');
  return [left, top, left + mask.get('Width').asNumber(), top + mask.get('Height').asNumber()].map((cell) => cell / PER_PT) as Rect;
}

/** A picture of one cell of `color` with `mask` over it, so that another color leaves the large mask alone. */
function pictureOf(pdf: mupdf.PDFDocument, { left, top, width, height, alpha }: Mask, color: Color, toPdf: mupdf.Matrix): mupdf.PDFObject {
  const image = (w: number, h: number, colors: string) => ({ Type: 'XObject', Subtype: 'Image', Width: w, Height: h, ColorSpace: colors, BitsPerComponent: 8 });
  const mask = pdf.addRawStream(deflated(width, height, alpha), {
    ...image(width, height, 'DeviceGray'),
    // no squares when the page is zoomed far in
    Interpolate: true,
    Filter: 'FlateDecode',
    DecodeParms: { Predictor: 15, Colors: 1, BitsPerComponent: 8, Columns: width },
  });
  return pdf.addStream(bytesOf(color), { ...image(1, 1, 'DeviceRGB'), SMask: mask, [CORNER]: [left, top], [PAGE]: [...toPdf] });
}

/** Gray cells deflated, by mupdf's PNG of them: its data is what a PDF takes with PNG's predictors. */
function deflated(width: number, height: number, cells: Uint8Array): Uint8Array {
  const pixmap = new mupdf.Pixmap(mupdf.ColorSpace.DeviceGray, [0, 0, width, height], false);
  try {
    const pixels = pixmap.getPixels();
    const stride = pixmap.getStride();
    for (let y = 0; y < height; y++) pixels.set(cells.subarray(y * width, (y + 1) * width), y * stride);
    const png = pixmap.asPNG();
    const view = new DataView(png.buffer, png.byteOffset, png.byteLength);
    const parts: Uint8Array[] = [];
    // after the signature, chunks of a length, a name, the data and a checksum
    for (let at = 8; at < png.length; at += 12 + view.getUint32(at)) {
      if (view.getUint32(at + 4) === 0x49444154 /* IDAT */) parts.push(png.subarray(at + 8, at + 8 + view.getUint32(at)));
    }
    const data = new Uint8Array(parts.reduce((sum, part) => sum + part.length, 0));
    let from = 0;
    for (const part of parts) {
      data.set(part, from);
      from += part.length;
    }
    return data;
  } finally {
    pixmap.destroy();
  }
}

// ---------- 만년필: the outline of a flat nib (NibOutline.kt) ----------

/** Below this cosine of two ways (a turn of about 50°) the line turns sharply. */
const SHARP = 0.64;
const CORNERS = 16;

/** What a flat nib leaves along `line`: shapes that all turn the same way, to fill as one path by the nonzero rule. */
export function outline(nib: Nib, line: Felt[], width: number): Point[][] {
  const [cos, sin] = [Math.cos((nib.slant * Math.PI) / 180), Math.sin((nib.slant * Math.PI) / 180)];
  const toPage = (along: number, across: number): Point => [along * cos - across * sin, along * sin + across * cos];
  const half = (p: Felt) => nibHalf(nib, width, p);
  const footprint = (p: Felt) =>
    Array.from({ length: CORNERS }, (_, i): Point => {
      const angle = (2 * Math.PI * i) / CORNERS;
      const [dx, dy] = toPage(Math.cos(angle) * half(p), Math.sin(angle) * half(p) * nib.flat);
      return [p[0] + dx, p[1] + dy];
    });
  // of points in one place, the last
  const points = line.filter((p, i) => i === line.length - 1 || p[0] !== line[i + 1][0] || p[1] !== line[i + 1][1]);
  const ways = points.slice(1).map((b, i): Point => {
    const [dx, dy] = [b[0] - points[i][0], b[1] - points[i][1]];
    const length = Math.hypot(dx, dy);
    return [dx / length, dy / length];
  });
  /** The band from point `first` to point `last`. */
  const ribbon = (first: number, last: number): Point[] => {
    const [left, right]: Point[][] = [[], []];
    for (let i = first; i <= last; i++) {
      const before = ways[i > first ? i - 1 : i];
      const after = ways[i < last ? i : i - 1];
      // how far the nib goes to the left of the way
      const [wx, wy] = [before[1] + after[1], -before[0] - after[0]];
      const [x, y] = [wx * cos + wy * sin, wy * cos - wx * sin];
      const length = Math.hypot(x, y * nib.flat);
      const reach = half(points[i]);
      const [dx, dy] = toPage((x / length) * reach, ((y * nib.flat) / length) * reach * nib.flat);
      left.push([points[i][0] + dx, points[i][1] + dy]);
      right.push([points[i][0] - dx, points[i][1] - dy]);
    }
    return [...left, ...right.reverse()];
  };
  const shapes = [footprint(points[0])];
  let start = 0;
  for (let i = 1; i < points.length; i++) {
    if (i < points.length - 1 && ways[i - 1][0] * ways[i][0] + ways[i - 1][1] * ways[i][1] > SHARP) continue;
    shapes.push(ribbon(start, i), footprint(points[i]));
    start = i;
  }
  return shapes;
}

// ---------- 연필 and 크레용: lead on the grain of the paper (GrainPaper.kt, GrainRaster.kt) ----------

/** The cells of a point (288 dpi). */
const PER_PT = 4;
/** The closest two dabs are, in cells. */
const CLOSEST = 0.75;
/** How dark a place filled up is, at which the opacity holds. */
const FULL = 0.95;
/** From one tile to the next, how far each goes over its neighbors, and its side, in cells. */
const STEP = 256;
const LAP = 4;
const SIDE = STEP + 2 * LAP;
const LEVELS = 31;
/** The periods of the two weaves a paper is the sum of. */
const SMALL = 367;
const LARGE = 512;

type Mask = { left: number; top: number; width: number; height: number; alpha: Uint8Array };
type Tile = { left: number; top: number; amounts: Float32Array };

const mod = (a: number, n: number) => ((a % n) + n) % n;
const clamped = (v: number) => Math.max(0, Math.min(1, v));

/** The sum of two even heights (0 to 255) as an even height again (0 to 1). */
const HEIGHTS = Float32Array.from({ length: 511 }, (_, i) => (i < 255 ? (i / 255) ** 2 / 2 : 1 - (2 - i / 255) ** 2 / 2));
/** The share of a tile in the cells it has together with its neighbor. */
const SHARE = Float32Array.from({ length: SIDE }, (_, i) => Math.min(1, Math.min(i + 0.5, SIDE - i - 0.5) / (2 * LAP)));

const woven = new Map<Grain, [small: Uint8Array, large: Uint8Array]>();
function weavesOf(grain: Grain): [small: Uint8Array, large: Uint8Array] {
  const known = woven.get(grain);
  if (known) return known;
  const made: [Uint8Array, Uint8Array] = [weave(grain.paper, SMALL), weave(grain.paper, LARGE)];
  woven.set(grain, made);
  return made;
}

/** The heights of a square of paper that goes on into itself on every side. */
export function weave(paper: Grain['paper'], period: number): Uint8Array {
  const random = javaRandom(period);
  const sum = new Float32Array(period * period);
  for (const [radius, strength] of paper) {
    let noise = new Float32Array(sum.length);
    for (let i = 0; i < noise.length; i++) noise[i] = random() - 0.5;
    // twice along and twice across
    for (let i = 0; i < 4; i++) noise = blurred(noise, period, radius);
    for (let i = 0; i < sum.length; i++) sum[i] += Math.fround(Math.fround(noise[i] * Math.fround(strength)) * (2 * radius + 1));
  }
  const ranks = sum.slice().sort();
  const rankOf = (v: number) => {
    let [low, high] = [0, ranks.length - 1];
    while (low < high) {
      const middle = (low + high) >> 1;
      if (ranks[middle] < v) low = middle + 1;
      else high = middle;
    }
    return low;
  };
  return Uint8Array.from(sum, (v) => Math.floor((rankOf(v) * 255) / (sum.length - 1)));
}

/** Blurred along its rows, and turned over: rows for columns. */
function blurred(from: Float32Array, period: number, radius: number): Float32Array<ArrayBuffer> {
  const to = new Float32Array(from.length);
  // the other end of the row at each end, for no seam
  const row = new Float32Array(period + 2 * radius);
  for (let y = 0; y < period; y++) {
    for (let i = 0; i < row.length; i++) row[i] = from[y * period + mod(i - radius, period)];
    for (let x = 0; x < period; x++) {
      let sum = 0;
      for (let k = x; k <= x + 2 * radius; k++) sum += row[k];
      to[x * period + y] = sum / (2 * radius + 1);
    }
  }
  return to;
}

/** The numbers (0 to 1) of java.util.Random(seed).nextFloat(), for the same paper as on Android. */
export function javaRandom(seed: number): () => number {
  // 48 bits in two halves, as their product goes over what a number holds
  const [timesHigh, timesLow] = [0x5de, 0xece66d];
  let [high, low] = [0, seed];
  [high, low] = [high ^ timesHigh, low ^ timesLow];
  return () => {
    const product = low * timesLow + 0xb;
    high = (high * timesLow + low * timesHigh + Math.floor(product / 0x1000000)) % 0x1000000;
    low = product % 0x1000000;
    return high / 0x1000000;
  };
}

/** The pictures of `line` drawn with a grained pen, one for each tile it goes over. */
export function draw(grain: Grain, line: Felt[], { width, opacity }: Style): Mask[] {
  const weaves = weavesOf(grain);
  // a faint pen leaves less: an opacity of its own would show where two tiles meet
  const ink = Math.log(1 - FULL * opacity) / Math.log(1 - FULL);
  const radius = (p: Felt) => grainHalf(grain, width, p) * PER_PT;
  const spacing = (p: Felt) => Math.max(CLOSEST, radius(p) / 4);
  // the first point in the middle of the first tile, for a letter to lie in one
  const left = Math.floor(line[0][0] * PER_PT) - STEP / 2;
  const top = Math.floor(line[0][1] * PER_PT) - STEP / 2;
  const tiles = new Map<string, Tile>();

  const stamp = (p: Felt, times = 1) => {
    const [x, y, r] = [p[0] * PER_PT, p[1] * PER_PT, radius(p)];
    const depth = (grain.lightest + (grain.heaviest - grain.lightest) * p[2] ** grain.curve) * (1 - grain.leanFade * leaning(grain, p));
    const amount = (grain.flow * ink * times * spacing(p)) / (2 * r);
    const steps = (at: number) => [Math.floor((at - r - LAP) / STEP), Math.floor((at + r + LAP) / STEP)];
    const [[row0, row1], [column0, column1]] = [steps(y - top), steps(x - left)];
    for (let row = row0; row <= row1; row++) {
      for (let column = column0; column <= column1; column++) {
        const name = `${column} ${row}`;
        let tile = tiles.get(name);
        if (!tile) tiles.set(name, (tile = { left: left + column * STEP - LAP, top: top + row * STEP - LAP, amounts: new Float32Array(SIDE * SIDE) }));
        press(tile, grain, weaves, x, y, r, depth, amount);
      }
    }
  };
  // the lead goes only half over an end: the other half
  const stampEnd = (p: Felt) => stamp(p, radius(p) / spacing(p));

  stampEnd(line[0]);
  let ahead = 0;
  for (let i = 1; i < line.length; i++) {
    const [a, b] = [line[i - 1], line[i]];
    const length = Math.hypot(b[0] - a[0], b[1] - a[1]) * PER_PT;
    while (ahead < length) {
      const at = a.map((v, k) => v + ((b[k] - v) * ahead) / length) as Felt;
      stamp(at);
      ahead += spacing(at);
    }
    ahead -= length;
  }
  stampEnd(line.at(-1)!);
  return [...tiles.values()].flatMap(cropped);
}

/** Presses the lead once at (`x`, `y`) on what of it `tile` has. */
function press({ left, top, amounts }: Tile, { body, softness, seep }: Grain, [small, large]: [Uint8Array, Uint8Array], x: number, y: number, r: number, depth: number, amount: number): void {
  const span = (center: number) => [Math.max(0, Math.floor(center - r)), Math.min(SIDE - 1, Math.ceil(center + r))];
  const [[x0, x1], [y0, y1]] = [span(x - left), span(y - top)];
  for (let row = y0; row <= y1; row++) {
    const dy = top + row + 0.5 - y;
    const smallRow = mod(top + row, SMALL) * SMALL;
    const largeRow = mod(top + row, LARGE) * LARGE;
    for (let column = x0; column <= x1; column++) {
      const dx = left + column + 0.5 - x;
      const out = (dx * dx + dy * dy) / (r * r);
      // shallower to the edge, where it leaves lead on the high places only
      const contact = depth * (1 - out * (1 - body + body * out * out));
      if (contact <= 0) continue;
      const height = HEIGHTS[small[smallRow + mod(left + column, SMALL)] + large[largeRow + mod(left + column, LARGE)]];
      amounts[row * SIDE + column] += amount * (clamped((contact + height - 1) / softness) + contact * contact * seep);
    }
  }
}

/** How dark each cell of `tile` is, without the empty edges but for one cell; none when it is empty. */
function cropped({ left, top, amounts }: Tile): Mask[] {
  const alpha = new Uint8Array(SIDE * SIDE);
  let [x0, y0, x1, y1] = [SIDE, SIDE, -1, -1];
  for (let y = 0; y < SIDE; y++) {
    for (let x = 0; x < SIDE; x++) {
      const amount = amounts[y * SIDE + x];
      const level = amount && Math.round((1 - Math.exp(-amount * SHARE[x] * SHARE[y])) * LEVELS);
      if (!level) continue;
      alpha[y * SIDE + x] = Math.floor((level * 255) / LEVELS);
      [x0, y0, x1, y1] = [Math.min(x0, x), Math.min(y0, y), Math.max(x1, x), Math.max(y1, y)];
    }
  }
  if (x1 < 0) return [];
  [x0, y0] = [Math.max(0, x0 - 1), Math.max(0, y0 - 1)];
  const [width, height] = [Math.min(SIDE, x1 + 2) - x0, Math.min(SIDE, y1 + 2) - y0];
  const cut = new Uint8Array(width * height);
  for (let y = 0; y < height; y++) cut.set(alpha.subarray((y0 + y) * SIDE + x0, (y0 + y) * SIDE + x0 + width), y * width);
  return [{ left: left + x0, top: top + y0, width, height, alpha: cut }];
}
