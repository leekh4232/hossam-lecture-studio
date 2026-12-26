// The formulas of a question (docs/MATH.md 「멈춤 문제」). A canvas takes no
// html, so each is laid out once by KaTeX in the page, unseen, and its
// letters, lines and curves are read off with where they are, to be drawn at
// any size.
import katex from 'katex';
import { MathText, mathFonts } from '../../../docs/math/math.js';

type Context = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;
/** Draws a piece of a formula which starts at `x` on the line `y`, `scale` times as large as it was laid out. */
type Piece = (context: Context, x: number, y: number, scale: number) => void;
/** Its size is by that of the letters around it: how wide it is, and how far it goes over the line they stand on and under it. */
export type Formula = { name: string; width: number; up: number; down: number; draw(context: Context, x: number, y: number, size: number): void };

/** The size it is laid out at: large, as the page rounds the width of a line to whole pixels. */
const LAID = 1000;

/** `text` with each formula KaTeX can draw in place of what is written, as MATH.md finds them. `font` is for the letters KaTeX has none of. */
export async function formulasOf(text: string, font: string, color: string): Promise<(string | Formula)[]> {
  const math = new MathText();
  const hidden = math.hide(text);
  if (!math.formulas.length) return [text];
  // all on the line of the text, also those that stand by themselves in a document
  for (const formula of math.formulas) formula.display = false;
  await styled();
  const root = document.createElement('div');
  root.textContent = hidden;
  math.draw(root, katex);
  return [...root.childNodes].map((node) => (node instanceof Text ? node.data : (formulaOf(node as HTMLElement, font, color) ?? (node as HTMLElement).dataset.written!)));
}

let styles: Promise<unknown> | undefined;
/** Has the look and the fonts of KaTeX in the page, once there is a formula. */
function styled(): Promise<unknown> {
  const link = (href: string) =>
    new Promise((resolve, reject) => {
      const sheet = Object.assign(document.createElement('link'), { rel: 'stylesheet', href, onload: resolve, onerror: () => reject(new Error(`수식의 모양을 읽지 못했습니다: ${href}`)) });
      document.head.append(sheet);
    });
  return (styles ??= Promise.all(['md/katex/katex.min.css', 'md/math.css'].map(link)).then(mathFonts));
}

/** The formula KaTeX made as `made`; null for one turned over, which is not read off right. */
function formulaOf(made: HTMLElement, font: string, color: string): Formula | null {
  if (made.querySelector('.reflectbox')) return null;
  const holder = document.createElement('div');
  holder.style.cssText = `position:fixed;left:0;top:0;visibility:hidden;white-space:nowrap;width:max-content;font:${LAID}px ${font};--np-text-font:${font};color:${color}`;
  holder.setAttribute('aria-hidden', 'true');
  holder.append(made);
  document.body.append(holder);
  try {
    // nothing of its own, it stands on the line of what is after it
    const probe = (before: ChildNode) => {
      const mark = document.createElement('i');
      mark.style.cssText = 'display:inline-block;width:0;height:0';
      before.before(mark);
      return mark;
    };
    const walker = document.createTreeWalker(made, NodeFilter.SHOW_TEXT, (node) => (/[^\s\u200b]/.test((node as Text).data) ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_REJECT));
    const texts: Text[] = [];
    while (walker.nextNode()) texts.push(walker.currentNode as Text);
    const line = probe(made);
    const probes = new Map(texts.map((text) => [text, probe(text)]));

    const [left, base] = [line.getBoundingClientRect().left, line.getBoundingClientRect().bottom];
    const struts = [...made.querySelectorAll('.katex-strut')].map((strut) => strut.getBoundingClientRect());
    const pieces: Piece[] = [];
    const read = (el: Element) => {
      if (el instanceof SVGSVGElement) return void pieces.push(...curvesOf(el, holder, left, base));
      pieces.push(...boxOf(el, left, base));
      for (const node of el.childNodes) {
        if (node instanceof Element) read(node);
        else if (probes.has(node as Text)) pieces.push(lettersOf(node as Text, probes.get(node as Text)!.getBoundingClientRect(), left, base));
      }
    };
    read(made);
    return {
      name: made.getAttribute('aria-label')!,
      width: holder.getBoundingClientRect().width / LAID,
      up: Math.max(0, ...struts.map(({ top }) => base - top)) / LAID,
      down: Math.max(0, ...struts.map(({ bottom }) => bottom - base)) / LAID,
      draw(context, x, y, size) {
        context.save();
        for (const piece of pieces) piece(context, x, y, size / LAID);
        context.restore();
      },
    };
  } finally {
    holder.remove();
  }
}

function lettersOf({ data, parentElement }: Text, at: DOMRect, left: number, base: number): Piece {
  const { fontStyle, fontWeight, fontSize, fontFamily, color } = getComputedStyle(parentElement!);
  return (context, x, y, scale) => {
    context.font = `${fontStyle} ${fontWeight} ${parseFloat(fontSize) * scale}px ${fontFamily}`;
    context.textAlign = 'left';
    context.textBaseline = 'alphabetic';
    context.fillStyle = color;
    context.fillText(data, x + (at.left - left) * scale, y + (at.bottom - base) * scale);
  };
}

/** What `el` is filled with and the lines on its sides: of a fraction, a box, a table. */
function boxOf(el: Element, left: number, base: number): Piece[] {
  const style = getComputedStyle(el);
  const { left: x0, top: y0, width, height } = el.getBoundingClientRect();
  const fill = (color: string, at: number, top: number, wide: number, high: number): Piece => (context, x, y, scale) => {
    context.fillStyle = color;
    context.fillRect(x + (at - left) * scale, y + (top - base) * scale, wide * scale, high * scale);
  };
  const pieces = style.backgroundColor === 'rgba(0, 0, 0, 0)' ? [] : [fill(style.backgroundColor, x0, y0, width, height)];
  for (const side of ['top', 'right', 'bottom', 'left']) {
    const thick = parseFloat(style.getPropertyValue(`border-${side}-width`));
    if (!thick) continue;
    const color = style.getPropertyValue(`border-${side}-color`);
    const upright = side === 'left' || side === 'right';
    const [at, top] = [side === 'right' ? x0 + width - thick : x0, side === 'bottom' ? y0 + height - thick : y0];
    const long = upright ? height : width;
    const dashed = style.getPropertyValue(`border-${side}-style`) === 'dashed';
    const [dash, step] = dashed ? [thick * 3, thick * 6] : [long, long];
    for (let from = 0; from < long; from += step) {
      const part = Math.min(dash, long - from);
      pieces.push(upright ? fill(color, at, top + from, thick, part) : fill(color, at + from, top, part, thick));
    }
  }
  return pieces;
}

/** The curves and lines of `svg`, such as a root, cut off where the page cuts them. */
function curvesOf(svg: SVGSVGElement, holder: Element, left: number, base: number): Piece[] {
  const { left: x0, top: y0, width, height } = svg.getBoundingClientRect();
  let [clipLeft, clipTop, clipRight, clipBottom] = [x0, y0, x0 + width, y0 + height];
  for (let el = svg.parentElement!; el !== holder; el = el.parentElement!) {
    if (getComputedStyle(el).overflowX !== 'hidden') continue;
    const rect = el.getBoundingClientRect();
    [clipLeft, clipTop, clipRight, clipBottom] = [Math.max(clipLeft, rect.left), Math.max(clipTop, rect.top), Math.min(clipRight, rect.right), Math.min(clipBottom, rect.bottom)];
  }
  const view = svg.viewBox.baseVal;
  const seen = view?.width ? view : { x: 0, y: 0, width, height };
  const [align, fit] = (svg.getAttribute('preserveAspectRatio') ?? 'xMidYMid').split(' ');
  let [scaleX, scaleY] = [width / seen.width, height / seen.height];
  if (align !== 'none') scaleX = scaleY = fit === 'slice' ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
  const [, alignX, alignY] = /^x(Min|Mid|Max)Y(Min|Mid|Max)/.exec(align) ?? ['', 'Min', 'Min'];
  const part = { Min: 0, Mid: 0.5, Max: 1 } as Record<string, number>;
  const atX = x0 + (width - seen.width * scaleX) * part[alignX] - seen.x * scaleX;
  const atY = y0 + (height - seen.height * scaleY) * part[alignY] - seen.y * scaleY;
  const { color } = getComputedStyle(svg);

  const placed = (draw: (context: Context) => void): Piece => (context, x, y, scale) => {
    context.save();
    context.translate(x, y);
    context.scale(scale, scale);
    context.translate(-left, -base);
    context.beginPath();
    context.rect(clipLeft, clipTop, clipRight - clipLeft, clipBottom - clipTop);
    context.clip();
    context.translate(atX, atY);
    context.scale(scaleX, scaleY);
    context.fillStyle = context.strokeStyle = color;
    draw(context);
    context.restore();
  };
  return [...svg.children].flatMap((el) => {
    if (el instanceof SVGPathElement) {
      const path = new Path2D(el.getAttribute('d')!);
      return placed((context) => context.fill(path));
    }
    if (!(el instanceof SVGLineElement)) return [];
    const [x1, y1, x2, y2] = [el.x1, el.y1, el.x2, el.y2].map((length) => length.baseVal.value);
    const thick = parseFloat(getComputedStyle(el).strokeWidth);
    return placed((context) => {
      context.lineWidth = thick;
      context.beginPath();
      context.moveTo(x1, y1);
      context.lineTo(x2, y2);
      context.stroke();
    });
  });
}
