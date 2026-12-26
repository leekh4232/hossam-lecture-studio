// The question of a scene that asks (docs/LESSON.md 「멈춤 문제」), on the
// whole of the picture in place of the document. All that shows of it at any
// time is laid out at once, so that nothing moves as the answer comes.
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { formulasOf, type Formula } from './formula.ts';
import type { Quiz } from './lesson.ts';

export const FONT = 'system-ui, -apple-system, "Apple SD Gothic Neo", "Malgun Gothic", sans-serif';
const INK = '#1f2937';
const PLAIN = { fill: '#ffffff', line: '#cbd5e1' };
const RIGHT = { fill: '#dcfce7', line: '#16a34a' };
const WRONG = { fill: '#fee2e2', line: '#dc2626' };
const PICKED = '고른 답';

type Context = CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D;
/** A formula as large as letters of `size`. */
type Sized = { formula: Formula; size: number };
export type Part = string | Sized;
/** `base` is where the letters of a line stand, from the top of its block. */
type Block = { lines: { parts: Part[]; base: number }[]; font: string; top: number };
/** `fits` when none of it goes past the picture, `inset` the letters of a choice from the side of its box. */
type Layout = { fits: boolean; inset: number; question: Block; choices: (Block & { box: Rect })[]; answer: Block; explain: Block; picked: string };
/** What shows of a question: the seconds left to think, or its answer, or neither; and which choice was picked, from 1, of which a video has none. */
export type Asked = { left?: number; answer: boolean; picked?: number | null };

/** `text` on lines of at most `width` by the font `context` has, a word longer than one cut when `cut`. */
export const wrap = (context: Context, text: string, width: number, cut = false): string[] => wrapped(context, [text], width, cut).map((line) => line.join(''));

const widthOf = (context: Context, parts: Part[]) => parts.reduce((sum, part) => sum + (typeof part === 'string' ? context.measureText(part).width : part.formula.width * part.size), 0);

/** `parts` one after another, the letters next to each other as one text. */
function joined(parts: Part[]): Part[] {
  const all: Part[] = [];
  for (const part of parts) {
    const last = all.at(-1);
    if (typeof part === 'string' && typeof last === 'string') all[all.length - 1] = last + part;
    else all.push(part);
  }
  return all;
}

/** `text` on lines as `wrap` has them. A formula goes with the letters it touches as one word, and is never cut. */
export function wrapped(context: Context, text: Part[], width: number, cut: boolean): Part[][] {
  const wide = (parts: Part[]) => widthOf(context, parts) > width;
  // the words of each paragraph, each with the space after it
  const paragraphs: Part[][][] = [[[]]];
  for (const part of text) {
    for (const piece of typeof part === 'string' ? part.split(/(?<=\s)|(?=\n)/) : [part]) {
      const words = paragraphs.at(-1)!;
      if (piece === '\n') paragraphs.push([[]]);
      else words.at(-1)!.push(piece);
      if (typeof piece === 'string' && /[^\S\n]$/.test(piece)) words.push([]);
    }
  }
  return paragraphs.flatMap((words) => {
    const lines: Part[][] = [];
    let kept: Part[] = [];
    const end = () => {
      const [first, last] = [kept[0], kept.at(-1)];
      if (typeof first === 'string') kept[0] = first.trimStart();
      if (typeof last === 'string') kept[kept.length - 1] = (kept.at(-1) as string).trimEnd();
      lines.push(kept);
    };
    const lettersOf = (word: Part[]) => word.flatMap((part): Part[][] => (typeof part === 'string' ? [...part].map((letter) => [letter]) : [[part]]));
    for (const word of words.map(joined).flatMap((each) => (cut && wide(each) ? lettersOf(each) : [each]))) {
      const longer = joined([...kept, ...word]);
      if (kept.length && wide(longer)) {
        end();
        kept = word;
      } else kept = longer;
    }
    end();
    return lines;
  });
}

type Text = (string | Formula)[];
const texts = new WeakMap<Quiz, { question: Text; choices: Text[]; explain: Text }>();
/** Has the formulas of `quiz` read (docs/MATH.md 「멈춤 문제」), before all else that is done with it here. */
export async function readied(quiz: Quiz): Promise<void> {
  const of = (text: string) => formulasOf(text, FONT, INK);
  const [question, explain, ...choices] = await Promise.all([quiz.question, quiz.explain, ...quiz.choices].map(of));
  texts.set(quiz, { question, explain, choices });
}

/** What each choice of `quiz` is read out as, a formula by its TeX. */
export const namesOf = (quiz: Quiz): string[] => texts.get(quiz)!.choices.map((parts) => parts.map((part) => (typeof part === 'string' ? part : part.name)).join(''));

/**
 * Where all of `quiz` goes on a picture of `width`×`height`: the question over
 * its choices and its answer, in the middle, all smaller by the same down to
 * half as they take. The sizes are those of the Android app too. A line is as
 * high as its formulas take.
 */
function layoutOf(context: Context, quiz: Quiz, width: number, height: number): Layout {
  const { question, choices, explain } = texts.get(quiz)!;
  const [left, wide] = [width * 0.1, width * 0.8];
  for (let percent = 100; ; percent -= 5) {
    const unit = (height * percent) / 100;
    const inset = unit * 0.024;
    let at = 0;
    const block = (text: Text, part: number, weight: number, within = wide): Block => {
      const size = unit * part;
      const font = `${weight} ${size}px ${FONT}`;
      context.font = font;
      const { fontBoundingBoxAscent, fontBoundingBoxDescent } = context.measureText('가');
      const over = size * 0.7 + (fontBoundingBoxAscent - fontBoundingBoxDescent) / 2;
      const under = size * 1.4 - over;
      const sized = text.map((each) => (typeof each === 'string' ? each : { formula: each, size: Math.min(size, within / each.width) }));
      const made: Block = { lines: [], font, top: at };
      for (const parts of text.join('') ? wrapped(context, sized, within, true) : []) {
        const formulas = parts.filter((each) => typeof each !== 'string');
        const base = at - made.top + Math.max(over, ...formulas.map(({ formula, size }) => formula.up * size));
        made.lines.push({ parts, base });
        at = made.top + base + Math.max(under, ...formulas.map(({ formula, size }) => formula.down * size));
      }
      return made;
    };
    const asked = block(question, 0.055, 700);
    at += unit * 0.04;
    const picked = `400 ${unit * 0.03}px ${FONT}`;
    context.font = picked;
    const beside = wide - inset * 3 - context.measureText(PICKED).width;
    const offered = choices.map((choice, i) => {
      if (i) at += unit * 0.02;
      const from = at;
      at += unit * 0.014;
      const made = block([`${i + 1}. `, ...choice], 0.042, 400, beside);
      at += unit * 0.014;
      return { ...made, box: [left, from, left + wide, at] as Rect };
    });
    at += unit * 0.04;
    const told = block([`정답 ${quiz.answer}번`], 0.042, 700);
    const why = block(explain, 0.036, 400);
    const fits = at <= height * 0.82;
    if (!fits && percent > 50) continue;
    const down = (height - at) / 2;
    const lower = <B extends Block>(made: B): B => ({ ...made, top: made.top + down });
    return { fits, inset, picked, question: lower(asked), choices: offered.map(({ box: [x0, y0, x1, y1], ...made }) => ({ ...lower(made), box: [x0, y0 + down, x1, y1 + down] })), answer: lower(told), explain: lower(why) };
  }
}

/** Whether all of `quiz` goes on a picture of `width`×`height`. */
export const fits = (quiz: Quiz, width: number, height: number): boolean => layoutOf(new OffscreenCanvas(1, 1).getContext('2d')!, quiz, width, height).fits;

const laid = new WeakMap<Quiz, Layout>();
function layout(context: Context, quiz: Quiz): Layout {
  const { width, height } = context.canvas;
  const found = laid.get(quiz) ?? layoutOf(context, quiz, width, height);
  laid.set(quiz, found);
  return found;
}

/** Where the choices of `quiz` are on the picture `context` draws. */
export const boxesOf = (context: Context, quiz: Quiz): Rect[] => layout(context, quiz).choices.map(({ box }) => box);

/** Draws `quiz` over all of the picture. */
export function drawQuiz(context: Context, quiz: Quiz, { left, answer, picked }: Asked): void {
  const { width, height } = context.canvas;
  const at = layout(context, quiz);
  context.setTransform(1, 0, 0, 1, 0, 0);
  context.globalAlpha = 1;
  context.fillStyle = PLAIN.fill;
  context.fillRect(0, 0, width, height);
  context.lineJoin = 'miter';
  context.lineWidth = height * 0.003;
  const write = (text: string, font: string, x: number, middle: number, color: string) => {
    context.font = font;
    context.textAlign = 'right';
    context.textBaseline = 'alphabetic';
    context.fillStyle = color;
    const { fontBoundingBoxAscent: up, fontBoundingBoxDescent: down } = context.measureText(text);
    context.fillText(text, x, middle + (up - down) / 2);
  };
  const block = ({ lines, font, top }: Block, x: number, color = INK) => {
    for (const { parts, base } of lines) {
      let at = x;
      for (const part of parts) {
        context.font = font;
        if (typeof part === 'string') {
          context.textAlign = 'left';
          context.textBaseline = 'alphabetic';
          context.fillStyle = color;
          context.fillText(part, at, top + base);
        } else part.formula.draw(context, at, top + base, part.size);
        at += widthOf(context, [part]);
      }
    }
  };
  block(at.question, width * 0.1);
  at.choices.forEach((choice, i) => {
    const wrong = answer && i + 1 === picked && i + 1 !== quiz.answer;
    const { fill, line } = answer && i + 1 === quiz.answer ? RIGHT : wrong ? WRONG : PLAIN;
    const [x0, y0, x1, y1] = choice.box;
    context.fillStyle = fill;
    context.strokeStyle = line;
    context.fillRect(x0, y0, x1 - x0, y1 - y0);
    context.strokeRect(x0, y0, x1 - x0, y1 - y0);
    block(choice, x0 + at.inset);
    if (wrong) write(PICKED, at.picked, x1 - at.inset, (y0 + y1) / 2, WRONG.line);
  });
  if (answer) {
    block(at.answer, width * 0.1, RIGHT.line);
    block(at.explain, width * 0.1);
  } else if (left !== undefined) write(`남은 시간 ${left}초`, `400 ${height * 0.036}px ${FONT}`, width - height * 0.036, height * 0.054, INK);
}
