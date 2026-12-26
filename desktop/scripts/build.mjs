// Builds the app's pages into dist/, which Tauri packs into the app: the
// window's page with its tabs from src/shell/, the extension's static viewer
// and options pages from upstream/pdf-viewer/static/, the md viewer's pages
// and themes from upstream/md-viewer/extension/ in dist/md/, the TypeScript
// entry points bundled by esbuild, and mupdf copied as is.
import { cp, readFile, rm, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { build } from 'esbuild';

const out = 'dist';
const { version, productName } = JSON.parse(await readFile('src-tauri/tauri.conf.json', 'utf8'));

await rm(out, { recursive: true, force: true });
await cp('upstream/pdf-viewer/static', out, { recursive: true });
// The extensions' pages say the app's name in place of their own.
const named = (html) => html.replace(/Hossam (PDF|MD) Viewer/g, productName);
for (const page of ['viewer.html', 'options.html']) await writeFile(`${out}/${page}`, named(await readFile(`${out}/${page}`, 'utf8')));
for (const file of ['index.html', 'shell.css', 'meters.css', 'rec-info.html']) await cp(`src/shell/${file}`, `${out}/${file}`);
await cp('src/html/html.html', `${out}/html.html`);
for (const file of ['lesson.html', 'lesson.css']) await cp(`src/lesson/${file}`, `${out}/${file}`);
await cp('src/draft/draft.html', `${out}/draft.html`);
// the screen broadcast's window and its badge of the full screen (src/broadcast/)
await cp('src/broadcast/index.html', `${out}/broadcast.html`);
// the window 「불편한 점 보내기」 (src/feedback/)
await cp('src/feedback/index.html', `${out}/feedback.html`);
// the window 「유튜브에 올리기」 (src/youtube/)
await cp('src/youtube/index.html', `${out}/youtube.html`);
// The md, HTML and Slidev viewers show the PDF viewer's toolbar with its look
// (src/ink/toolbar.ts): its CSS for the bar alone, so that it does not touch
// the md viewer's page, nor that page's CSS the bar. A scoped rule matches
// inside .hv-bar only: the page's rules (body) go to the bar's .hpv within.
// The buttons (DESIGN 「Windows 단추」): .main's flex:1 takes a button in a
// column (.sheet.center .acts) to the height of its text, which flex-basis
// gives back on every system; on Windows, where Malgun Gothic fills a 28 px
// button, every button is 32 px high. Each system's runner builds its own
// app, and a rule of the CSS reaches every frame.
const buttons = `\n.sheet.center .acts .btn{flex-basis:auto}\n${process.platform === 'win32' ? '.btn{height:32px;padding:0 14px}\n' : ''}`;
// The colors (DESIGN 「색 칸 테두리」): the ring around each is the text's
// color, which shows on the bar in both themes; the extension's faint black
// one leaves black unseen in the dark. The one picked keeps its accent ring.
const ring = 'inset 0 0 0 1px var(--label2)';
const swatches = `.sw,.colors input[type=color]::-webkit-color-swatch{box-shadow:${ring}}\n.sw[aria-pressed=true]{box-shadow:${ring},0 0 0 2px var(--bg),0 0 0 4px var(--accent)}\n`;
// 「화면 모양」 (src/platform/look.ts) of the toolbar and of the pages with it
const look = await readFile('src/platform/look.css', 'utf8');
const appCss = (await readFile('upstream/pdf-viewer/static/app.css', 'utf8')) + buttons + swatches + look;
await writeFile(`${out}/app.css`, appCss);
await writeFile(
  `${out}/bar.css`,
  `.hv-bar{position:fixed;inset:0 0 auto 0;z-index:40}\n@scope (.hv-bar) {\n${appCss.replace('html,body{height:100%;margin:0}', '').replace(/(?<![\w.#-])body\b/g, '.hpv')}\n}\n${await readFile('src/platform/look-page.css', 'utf8')}`,
);
// the app's licence, which 설정's 정보 shows
await cp('LICENSE', `${out}/LICENSE.txt`);
// the voice engine built into the program (src-tauri/src/speech/): four works under the MIT licence
const engine = 'upstream/qwentts.cpp';
const licences = await Promise.all([['qwentts.cpp', engine], ['ggml', `${engine}/ggml`], ['whisper.cpp', 'upstream/whisper.cpp']].map(async ([name, from]) => `${name}\n\n${await readFile(`${from}/LICENSE`, 'utf8')}`));
// the fourth, in ggml, is one file with its licence at its head
const sgemm = await readFile(`${engine}/ggml/src/ggml-cpu/llamafile/sgemm.cpp`, 'utf8');
const [head] = /^(\/\/.*\r?\n)+/.exec(sgemm) ?? [''];
if (!/^\/\/ Copyright .*Mozilla[^]*Permission is hereby granted[^]*SOFTWARE\.\s*$/.test(head)) throw new Error('the licence at the head of sgemm.cpp is not as it was');
licences.push(`llamafile\n\n${head.replace(/^\/\/ ?/gm, '')}`);
await writeFile(`${out}/VOICE-LICENSE.txt`, licences.join('\n\n'));
// The md viewer's pages load the app's bundles in place of their own scripts,
// which those bundle with the stand-ins for Chrome (src/md/).
const md = 'upstream/md-viewer/extension';
await cp(`${md}/media`, `${out}/md/media`, { recursive: true });
for (const file of ['viewer.css', 'options.css']) await cp(`${md}/${file}`, `${out}/md/${file}`);
// export.html is the viewer's page for 「PDF로 내보내기」 (src/md/export.ts), lesson.html that of a lecture (src/md/lesson.ts)
for (const [page, script, from] of [['viewer', 'md', 'viewer'], ['options', 'md-options', 'options'], ['export', 'md-export', 'viewer'], ['lesson', 'md-lesson', 'viewer']]) {
  const html = await readFile(`${md}/${from}.html`, 'utf8');
  const moved = html.replace(`src="${from}.js"`, `src="../${script}.js"`);
  if (moved === html) throw new Error(`${md}/${from}.html has no script ${from}.js to replace`);
  await writeFile(`${out}/md/${page}.html`, named(moved).replace('</head>', '  <link rel="stylesheet" href="katex/katex.min.css">\n  <link rel="stylesheet" href="math.css">\n</head>'));
}
// the formulas (docs/MATH.md): KaTeX's look and the fonts the web views take of it
const katex = 'node_modules/katex';
await cp('../docs/math/math.css', `${out}/md/math.css`);
await cp(`${katex}/dist/katex.min.css`, `${out}/md/katex/katex.min.css`);
await cp(`${katex}/dist/fonts`, `${out}/md/katex/fonts`, { recursive: true, filter: (file) => !/\.(ttf|woff)$/.test(file) });
await cp(`${katex}/LICENSE`, `${out}/md/katex/LICENSE.txt`);
await cp(`${md}/../LICENSE`, `${out}/md/LICENSE.txt`);
await cp(`${md}/THIRD_PARTY_NOTICES.md`, `${out}/md/THIRD_PARTY_NOTICES.md`);

// mupdf.js loads mupdf-wasm.wasm from next to itself (import.meta.url), so
// its three files are copied side by side instead of being bundled.
for (const file of ['mupdf.js', 'mupdf-wasm.js', 'mupdf-wasm.wasm']) {
  await cp(`node_modules/mupdf/dist/${file}`, `${out}/vendor/mupdf/${file}`);
}
await cp('node_modules/mupdf/LICENSE', `${out}/vendor/mupdf/LICENSE.txt`);

// `import ... from "mupdf"` in the worker becomes an import of the copy above.
const mupdfCopy = {
  name: 'mupdf-copy',
  setup(b) {
    b.onResolve({ filter: /^mupdf$/ }, () => ({ path: './vendor/mupdf/mupdf.js', external: true }));
  },
};

// The extension keeps its data in IndexedDB (shared/db.ts); the app keeps it
// in its data folder, for all its windows (src/platform/db.ts).
const appStore = {
  name: 'app-store',
  setup(b) {
    b.onResolve({ filter: /\/db\.ts$/ }, ({ path, resolveDir }) =>
      resolve(resolveDir, path) === resolve('upstream/pdf-viewer/src/shared/db.ts') ? { path: resolve('src/platform/db.ts') } : undefined,
    );
  },
};

// The md viewer's PDF export with a password, which the app leaves out
// (DESIGN 「1차에서 뺌」): its button is hidden, so its code is never loaded.
const noPdfExport = {
  name: 'no-pdf-export',
  setup(b) {
    b.onResolve({ filter: /\/encrypt\.js$/ }, () => ({ path: 'encrypt.js', external: true }));
  },
};

// The system's questions answered by the automatic run (src/test/dialog.ts).
const testDialog = {
  name: 'test-dialog',
  setup(b) {
    const real = resolve('node_modules/@tauri-apps/plugin-dialog/dist-js/index.js');
    b.onResolve({ filter: /^@tauri-apps\/plugin-dialog(-real)?$/ }, ({ path }) => ({ path: path.endsWith('-real') ? real : resolve('src/test/dialog.ts') }));
  },
};

await build({
  entryPoints: {
    // HV_TEST=1: with the automatic run of src/test/, for an app built with --features test-driver
    shell: process.env.HV_TEST === '1' ? 'src/test/entry.ts' : 'src/shell/main.ts',
    // the small window of a recording (src-tauri/src/record/info.rs)
    'rec-info': 'src/shell/rec-info.ts',
    viewer: 'src/pdf/entry.ts',
    options: 'src/pdf/options-entry.ts',
    md: 'src/md/entry.ts',
    'md-options': 'src/md/options-entry.ts',
    'md-export': 'src/md/export.ts',
    'md-lesson': 'src/md/lesson.ts',
    html: 'src/html/entry.ts',
    lesson: 'src/lesson/entry.ts',
    draft: 'src/draft/entry.ts',
    broadcast: 'src/broadcast/main.ts',
    feedback: 'src/feedback/main.ts',
    youtube: 'src/youtube/main.ts',
    'pdf-worker': 'upstream/pdf-viewer/src/worker/pdf-worker.ts',
  },
  outdir: out,
  bundle: true,
  format: 'esm',
  // Safari 17 and WebView2 (Chromium) are the oldest web views the app runs in
  target: ['safari17', 'chrome125'],
  plugins: [mupdfCopy, appStore, noPdfExport, ...(process.env.HV_TEST === '1' ? [testDialog] : [])],
  // the PDF viewer's page as text, whose toolbar the other viewers take (src/ink/toolbar.ts)
  loader: { '.html': 'text' },
  // Each tab's viewer is a frame of the window's page and reaches the app
  // through that page's Tauri: macOS gives Tauri to the top frame only, and
  // so every frame calls the app the same way on both systems.
  define: { 'window.__TAURI_INTERNALS__': 'top.__TAURI_INTERNALS__', HV_VERSION: JSON.stringify(version) },
  logLevel: 'info',
});
