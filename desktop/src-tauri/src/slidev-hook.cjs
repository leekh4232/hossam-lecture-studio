// Preloaded into the Slidev server the app starts (`node --require`, slidev.rs),
// which writes `const HV_BRIDGE = "…";` in front of this file. Seven changes to
// how Slidev runs, none to the deck:
// - every HTML page the server sends gets the app's bridge first in its head
//   (html-bridge.js), so the tab's page hears the slide shown, the keys and
//   the right click by postMessage, as it does for an HTML file (html.rs);
// - the pages of a lecture's deck are kept from the web by the policy in HV_CSP
//   (docs/LESSON.md 「인터넷과 코드」);
// - every answer says whose server it is (HV_SLIDEV_ID), as another program may
//   have taken the port before it;
// - a deck on another drive of Windows than Slidev is known not to have it in its
//   folder: its path from there does not begin with "..", and Vite would leave
//   Slidev's own packages as they are, which the page cannot load; and Slidev's
//   components, v-click among them, are looked for from the drive they are on,
//   as the glob of the deck's folder finds none on another;
// - a component of the deck's own is shown before one of Slidev's or the theme's
//   of the same name: which came first went by the names of their folders;
// - one Vite cache per server, named after its port (HV_SLIDEV_PORT), so two
//   decks open at once do not overwrite each other's pre-bundled files;
// - folders with square brackets, braces, "!(", "+(" or "@(" ("[01] course")
//   still find the deck's components; the braces of the glob's own extensions
//   stay as they are.
// The last two are Open with Slidev's vite-cache.js and glob-fix.js
// (leekh4232/open-with-slidev e14f646, plugin/server/, MIT, the same author).
const http = require('http');
const { register } = require('module');

const SCRIPT = `<script>window.__hvSlides=true;${HV_BRIDGE}</script>`;

/** The page with the bridge after its <head …>, or first when it has none. */
function withBridge(page) {
  if (page.includes('window.__hvSlides')) return page;
  const head = /<head[^>]*>/i.exec(page);
  const at = head ? head.index + head[0].length : 0;
  return page.slice(0, at) + SCRIPT + page.slice(at);
}

// Vite sends a page whole, with res.end(html): the bridge goes in then, while
// the headers can still change
const end = http.ServerResponse.prototype.end;
http.ServerResponse.prototype.end = function (chunk, ...rest) {
  if (!this.headersSent && process.env.HV_SLIDEV_ID) this.setHeader('HV-Server', process.env.HV_SLIDEV_ID);
  const kind = String(this.getHeader('content-type') ?? '');
  if (chunk && !this.headersSent && kind.includes('text/html') && (typeof chunk === 'string' || Buffer.isBuffer(chunk))) {
    chunk = withBridge(String(chunk));
    this.removeHeader('content-length');
    this.removeHeader('etag');
    if (process.env.HV_CSP) this.setHeader('Content-Security-Policy', process.env.HV_CSP);
  }
  return end.call(this, chunk, ...rest);
};

const hooks = String.raw`// The first found of a name is the one shown: the deck's own, wherever its
// folder is, as when Slidev is in it. Those of one drive are looked for at once,
// as Slidev has them, for the order of the others to be its own.
const search = String((globs, how) => {
  const driveOf = (path) => (/^[a-z]:/i.exec(path) ?? [''])[0].toLowerCase()
  const files = [...new Set(globs.map(driveOf))].flatMap((drive) => {
    const those = globs.filter((glob) => driveOf(glob) === drive)
    return globSync(those, drive && drive !== driveOf(how.cwd) ? { ...how, cwd: those[0].slice(0, 3) } : how)
  })
  const own = how.cwd.replace(/\/$/, '') + '/components/'
  const isOwn = (file) => file.startsWith(own)
  return [...files.filter(isOwn), ...files.filter((file) => !isOwn(file))]
})
export async function load(url, context, nextLoad) {
  const result = await nextLoad(url, context)
  if (!result.source) return result
  if (url.includes('/unplugin-vue-components/dist/')) result.source = String(result.source).replace('/[()]/g', '/[()[\\]]|[!+@](?=\\()|[{}](?=.*\\/)/g')
    .replace('= globSync(ctx.options.globs, {', '= (' + search + ')(ctx.options.globs, {')
  if (url.includes('/@slidev/cli/dist/') && process.env.HV_SLIDEV_PORT) result.source = String(result.source).replace(/cacheDir: isInstalledGlobally\.value \?[^\n]*/, 'cacheDir: join(options.cliRoot, "node_modules/.vite/hv-port-" + process.env.HV_SLIDEV_PORT)')
  if (url.includes('/@slidev/cli/dist/')) result.source = String(result.source).replace(/(slash\(relative\(userRoot, \w*nvocationNodeModules\)\))\.startsWith\("\.\."\)/, '/^([.][.]|[a-z]:)/i.test($1)')
  return result
}`;

if (register) register('data:text/javascript,' + encodeURIComponent(hooks));
