// The parts of the JavaScript of Hossam MD Viewer and of both editions the app's TypeScript uses.
declare module '*/md-viewer/extension/settings.js' {
  export const SCHEMA: { id: string; title: string; fields: unknown[] }[];
  export const DEFAULTS: Record<string, unknown> & { pdfPageSize: string; pdfPageOrientation: string; pdfPageMargin: number; pageBreakBefore: string };
  export const PAPER_SIZES: Record<string, [number, number]>;
}
declare module '*/md-viewer/extension/options.js';
declare module '*/md-viewer/extension/viewer.js';
declare module '*/md-viewer/extension/vendor/render.js' {
  export function renderMarkdown(source: string, options?: object): string;
  export function renderNotebook(notebook: object, options?: object): string;
}
/** The formulas of Markdown, one file for both editions (docs/MATH.md). */
declare module '*/docs/math/math.js' {
  /** A formula covered in a text (MathText.hide), its two letters in groups. */
  export const HIDDEN: RegExp;
  export class MathText {
    readonly formulas: { written: string; open: string; display: boolean }[];
    hide(text: string): string;
    of(high: string, low: string): { start: number; end: number };
    draw(root: HTMLElement, katex: unknown): void;
  }
  export function formulasIn(text: string): { start: number; end: number }[];
  export function texOf(formula: { written: string; open: string }): string;
  export function mathFonts(): Promise<unknown>;
  export function fitMath(root: HTMLElement, whole?: boolean): void;
  export function textOf(el: Element): string;
  export function copyMath(event: ClipboardEvent): void;
}
declare module '*/md-viewer/extension/anchor.js' {
  export function idOf(title: string): string;
  export function indexOfId(ids: string[], id: string): number;
}
