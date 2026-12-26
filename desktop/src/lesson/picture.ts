// What a lecture shows at a time (docs/LESSON.md 「재생」, 「영상 만들기」):
// its document on the background, the marks as far as they are drawn, and the
// subtitle when it is on, on a canvas of the video's size. The player and the
// video draw with this alone.
import type { Rect } from '../../upstream/pdf-viewer/src/shared/protocol.ts';
import { pathData } from '../export/layout.ts';
import { PENS } from '../ink/ink.ts';
import type { Shape } from '../ink/marks.ts';
import { linesAt } from '../ink/steps.ts';
import { askedAt, captionsOf, drawnAt, sceneAt, viewOf, type Caption, type Scene } from './lesson.ts';
import type { Opened, Sheet } from './load.ts';
import { strokeAt, type Stroke } from './stroke.ts';
import { drawQuiz, FONT, wrap, type Asked } from './quiz.ts';

/** Draws `stroke` as it is `ms` after it began, no further than its page. */
function drawStroke(context: CanvasRenderingContext2D, stroke: Stroke, ms: number, page: [number, number], unit: number): void {
  const points = strokeAt(stroke, ms, page);
  if (!points.length) return;
  context.save();
  context.beginPath();
  context.rect(0, 0, ...page);
  context.clip();
  context.globalAlpha = stroke.pen === 'highlighter' ? PENS.marker.opacity : 1;
  context.strokeStyle = context.fillStyle = stroke.color;
  context.lineCap = 'round';
  context.lineWidth = stroke.width * unit;
  if (points.length > 1) context.stroke(new Path2D(pathData(points)));
  else {
    context.beginPath();
    context.arc(...points[0], context.lineWidth / 2, 0, 2 * Math.PI);
    context.fill();
  }
  context.restore();
}

/** The subtitle `text` on a picture of `width`×`height`: its lines by the font `context` is given, and its box. */
export function captionOn(context: CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D, text: string, width: number, height: number): { lines: string[]; size: number; line: number; box: Rect } {
  const size = Math.round(height * 0.04);
  const line = Math.round(size * 1.4);
  context.font = `600 ${size}px ${FONT}`;
  const lines = wrap(context, text, width * 0.84);
  const wide = Math.max(...lines.map((each) => context.measureText(each).width)) + size * 1.2;
  const [left, bottom] = [(width - wide) / 2, height * 0.95];
  return { lines, size, line, box: [left, bottom - lines.length * line - size * 0.5, left + wide, bottom] };
}

/** `opened` as its video shows it at `t`, without subtitles, as a PNG. */
export async function pictureAt(opened: Opened, t: number): Promise<Uint8Array> {
  const { width, height } = opened.lesson!.video;
  const canvas = Object.assign(document.createElement('canvas'), { width, height });
  const picture = new Picture(opened, false);
  await picture.ready(t);
  picture.draw(canvas.getContext('2d', { alpha: false })!, t);
  const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve));
  if (!blob) throw new Error('그림을 만들지 못했습니다');
  // bytes, as the app's page does not know the buffer of a frame for one
  return new Uint8Array(await blob.arrayBuffer());
}

export class Picture {
  /** Whether the subtitles are drawn over the page. */
  captions: boolean;
  /** In the player, which waits for the user, the choice picked of the question shown, from 1, or null; a video counts the time left instead. */
  picked: number | null | undefined;
  private readonly opened: Opened;
  private said: Caption[];
  private sheet: Sheet | null = null;
  /** What of the document the sheet is. */
  private view = '';

  constructor(opened: Opened, captions: boolean) {
    this.opened = opened;
    this.captions = captions;
    this.said = captionsOf(opened.times);
  }

  /** Takes the lecture as it was checked anew. */
  renew(): void {
    this.said = captionsOf(this.opened.times);
  }

  /** Where the page shown is on the picture, by its scale, and its size and a CSS pixel in its own units; null before one is. */
  get frame(): { left: number; top: number; scale: number; unit: number; size: [number, number] } | null {
    if (!this.sheet) return null;
    const { width, height } = this.opened.lesson!.video;
    const { picture, scale, unit } = this.sheet;
    // on whole pixels, so that its letters stay as sharp as they were drawn
    return { left: Math.round((width - picture.width) / 2), top: Math.round((height - picture.height) / 2), scale, unit, size: [picture.width / scale, picture.height / scale] };
  }

  /** Whether what is shown of the document at `t` is at hand. */
  has(t: number): boolean {
    const scene = this.sceneOf(t);
    return !!scene.quiz || this.view === viewOf(scene);
  }

  /** Has what is shown of the document at `t` at hand, and the next of it on its way. */
  async ready(t: number): Promise<void> {
    const scene = this.sceneOf(t);
    if (this.has(t)) return;
    this.sheet = await this.opened.sheet(scene);
    this.view = viewOf(scene);
    const { times } = this.opened;
    const next = times[sceneAt(times, t) + 1];
    // one that fails is told of as its own time comes
    if (next) this.opened.sheet(next.scene).catch(() => {});
  }

  /** What is seen at `t`: the same words for the same picture. */
  keyAt(t: number): string {
    const { times } = this.opened;
    const at = sceneAt(times, t);
    if (times[at].scene.quiz) return JSON.stringify([at, this.quizAt(t), this.captionAt(t)]);
    return JSON.stringify([viewOf(times[at].scene), times[at].marks.map((mark) => [mark.begin, mark.at, drawnAt(mark, t)]).filter(([, , drawn]) => drawn !== null), this.captionAt(t)]);
  }

  /** Draws `t` on `context`, of the video's size; `ready` for it came first. */
  draw(context: CanvasRenderingContext2D, t: number): void {
    const { quiz } = this.sceneOf(t);
    if (quiz) drawQuiz(context, quiz, this.quizAt(t));
    else this.drawPage(context, t);
    const caption = this.captionAt(t);
    if (caption) this.drawCaption(context, caption);
  }

  private drawPage(context: CanvasRenderingContext2D, t: number): void {
    const { video } = this.opened.lesson!;
    const { times } = this.opened;
    const { picture } = this.sheet!;
    const { left, top, scale, unit, size } = this.frame!;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.globalAlpha = 1;
    context.fillStyle = video.background;
    context.fillRect(0, 0, video.width, video.height);
    context.drawImage(picture, left, top);

    context.setTransform(scale, 0, 0, scale, left, top);
    context.lineJoin = 'round';
    for (const mark of times[sceneAt(times, t)].marks) {
      const drawn = drawnAt(mark, t);
      if (drawn === null) continue;
      if (mark.step.do === 'ink') {
        drawStroke(context, mark.step, t - mark.begin, size, unit);
        continue;
      }
      // one whose place is not found, while it is edited
      if (!mark.rects.length) continue;
      const marker = mark.shape === 'highlight';
      context.strokeStyle = mark.color;
      context.globalAlpha = marker ? PENS.marker.opacity : 1;
      context.lineCap = marker ? 'butt' : 'round';
      for (const { points, width } of linesAt(mark.step.do as Shape, mark.rects, mark.from, unit, mark.seed, drawn)) {
        context.lineWidth = width;
        context.stroke(new Path2D(pathData(points)));
      }
    }
  }

  private quizAt(t: number): Asked {
    const { times } = this.opened;
    const at = askedAt(times[sceneAt(times, t)], t);
    if (this.picked !== undefined) return { answer: at === 'answer', picked: this.picked };
    return { answer: at === 'answer', left: typeof at === 'number' ? at : undefined };
  }

  private sceneOf(t: number): Scene {
    const { times } = this.opened;
    return times[sceneAt(times, t)].scene;
  }

  private captionAt(t: number): string | null {
    return (this.captions && this.said.find(({ start_ms, end_ms }) => t >= start_ms && t < end_ms)?.text) || null;
  }

  /** `text` in white on a dark box along the bottom, on as many lines as it takes. */
  private drawCaption(context: CanvasRenderingContext2D, text: string): void {
    const { width, height } = this.opened.lesson!.video;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.globalAlpha = 1;
    context.textAlign = 'center';
    context.textBaseline = 'middle';
    const { lines, size, line, box: [left, top, right, bottom] } = captionOn(context, text, width, height);
    context.fillStyle = 'rgba(0, 0, 0, .72)';
    context.fillRect(left, top, right - left, bottom - top);
    context.fillStyle = '#ffffff';
    lines.forEach((each, i) => context.fillText(each, width / 2, top + size * 0.25 + line * (i + 0.5)));
  }
}
