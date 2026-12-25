// A page bundled as its text (scripts/build.mjs, loader text): the PDF viewer's page, whose toolbar the others take (ink/toolbar.ts).
declare module '*.html' {
  const text: string;
  export default text;
}
