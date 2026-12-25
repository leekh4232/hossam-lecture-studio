// What a lecture shows at a time (docs/LESSON.md 「재생」, 「영상 만들기」):
// its document on the background, the marks as far as they are drawn, and the
// subtitle when it is on, on a canvas of the video's size. The player and the
// video draw with this alone.
import { pathData } from '../export/layout.ts';
import { PENS } from '../ink/ink.ts';
import { linesAt } from '../ink/steps.ts';
import { captionsOf, drawnAt, sceneAt, viewOf, type Caption, type Scene } from './lesson.ts';
import type { Opened, Sheet } from './load.ts';

const FONT = 'system-ui, -apple-system, "Apple SD Gothic Neo", "Malgun Gothic", sans-serif';

export class Picture {
  /** Whether the subtitles are drawn over the page. */
  captions: boolean;
  private readonly opened: Opened;
  private readonly said: Caption[];
  private sheet: Sheet | null = null;
  /** What of the document the sheet is. */
  private view = '';

  constructor(opened: Opened, captions: boolean) {
    this.opened = opened;
    this.captions = captions;
    this.said = captionsOf(opened.times);
  }

  /** Whether what is shown of the document at `t` is at hand. */
  has(t: number): boolean {
    return this.view === viewOf(this.sceneOf(t));
  }

  /** Has what is shown of the document at `t` at hand, and the next of it on its way. */
  async ready(t: number): Promise<void> {
    const scene = this.sceneOf(t);
    const view = viewOf(scene);
    if (view === this.view) return;
    this.sheet = await this.opened.sheet(scene);
    this.view = view;
    const { times } = this.opened;
    const next = times[sceneAt(times, t) + 1];
    // one that fails is told of as its own time comes
    if (next) this.opened.sheet(next.scene).catch(() => {});
  }

  /** What is seen at `t`: the same words for the same picture. */
  keyAt(t: number): string {
    const { times } = this.opened;
    const at = sceneAt(times, t);
    return JSON.stringify([viewOf(times[at].scene), times[at].marks.map((mark) => [mark.begin, mark.at, drawnAt(mark, t)]).filter(([, , drawn]) => drawn !== null), this.captionAt(t)]);
  }

  /** Draws `t` on `context`, of the video's size; `ready` for it came first. */
  draw(context: CanvasRenderingContext2D, t: number): void {
    const { video } = this.opened.lesson!;
    const { times } = this.opened;
    const { picture, scale, unit } = this.sheet!;
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.globalAlpha = 1;
    context.fillStyle = video.background;
    context.fillRect(0, 0, video.width, video.height);
    // on whole pixels, so that its letters stay as sharp as they were drawn
    const [left, top] = [Math.round((video.width - picture.width) / 2), Math.round((video.height - picture.height) / 2)];
    context.drawImage(picture, left, top);

    context.setTransform(scale, 0, 0, scale, left, top);
    context.lineJoin = 'round';
    for (const mark of times[sceneAt(times, t)].marks) {
      const drawn = drawnAt(mark, t);
      if (drawn === null) continue;
      const marker = mark.shape === 'highlight';
      context.strokeStyle = mark.color;
      context.globalAlpha = marker ? PENS.marker.opacity : 1;
      context.lineCap = marker ? 'butt' : 'round';
      for (const { points, width } of linesAt(mark.shape, mark.rects, mark.from, unit, mark.seed, drawn)) {
        context.lineWidth = width;
        context.stroke(new Path2D(pathData(points)));
      }
    }
    const caption = this.captionAt(t);
    if (caption) this.drawCaption(context, caption);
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
    const size = Math.round(height * 0.04);
    const line = Math.round(size * 1.4);
    context.setTransform(1, 0, 0, 1, 0, 0);
    context.globalAlpha = 1;
    context.font = `600 ${size}px ${FONT}`;
    context.textAlign = 'center';
    context.textBaseline = 'middle';
    const lines: string[] = [];
    for (const paragraph of text.split('\n')) {
      let kept = '';
      for (const word of paragraph.split(/(?<=\s)/)) {
        if (kept && context.measureText(kept + word).width > width * 0.84) {
          lines.push(kept.trim());
          kept = '';
        }
        kept += word;
      }
      lines.push(kept.trim());
    }
    const wide = Math.max(...lines.map((each) => context.measureText(each).width)) + size * 1.2;
    const high = lines.length * line + size * 0.5;
    const top = height * 0.95 - high;
    context.fillStyle = 'rgba(0, 0, 0, .72)';
    context.fillRect((width - wide) / 2, top, wide, high);
    context.fillStyle = '#ffffff';
    lines.forEach((each, i) => context.fillText(each, width / 2, top + size * 0.25 + line * (i + 0.5)));
  }
}
