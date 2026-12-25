// The parts of Hossam MD Viewer's JavaScript the app's TypeScript uses.
declare module '*/md-viewer/extension/settings.js' {
  export const SCHEMA: { id: string; title: string; fields: unknown[] }[];
  export const DEFAULTS: Record<string, unknown> & { pdfPageSize: string; pdfPageOrientation: string; pdfPageMargin: number; pageBreakBefore: string };
  export const PAPER_SIZES: Record<string, [number, number]>;
}
declare module '*/md-viewer/extension/options.js';
declare module '*/md-viewer/extension/viewer.js';
