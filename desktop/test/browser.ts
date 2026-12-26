// A page of dist/ in a real browser without a window, driven over the DevTools
// protocol, for what needs a page to be seen: the app's commands the md viewer
// calls are answered here, from a folder of the test's own.
//   npm run build:web && CHROME=<Chrome for Testing or Chromium> npm test
import { type ChildProcess, spawn } from 'node:child_process';
import { once } from 'node:events';
import { existsSync } from 'node:fs';
import { mkdtemp, readFile, realpath, rm, writeFile } from 'node:fs/promises';
import { createServer, type IncomingMessage, type Server } from 'node:http';
import type { AddressInfo } from 'node:net';
import { tmpdir } from 'node:os';
import { basename, dirname, extname, join, sep } from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';
import { pathToFileURL } from 'node:url';

const DIST = join(import.meta.dirname, '../dist');
/** Why the tests in a page are not run, or false when they are. */
export const skip = !process.env.CHROME ? 'CHROME is not set' : !existsSync(DIST) && 'dist/ is not built';

const TYPES: Record<string, string> = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };

export async function until<T>(what: string, check: () => Promise<T>, seconds = 15): Promise<T> {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(50)) {
    const value = await check();
    if (value) return value;
  }
  throw new Error(`timed out: ${what}`);
}

const bodyOf = async (request: IncomingMessage) => Buffer.concat(await request.toArray());

/** A picture 300 wide. */
export const SVG = (height: number, fill = 'black') => `<svg xmlns="http://www.w3.org/2000/svg" width="300" height="${height}"><rect width="300" height="${height}" fill="${fill}"/></svg>`;
/** The bytes of a notebook of `cells`. */
export const notebook = (...cells: object[]) => JSON.stringify({ cells, metadata: {}, nbformat: 4, nbformat_minor: 5 });
/** Whether the pictures of the document are all in, each an SVG of the above. */
export const PICTURES = `[...document.querySelectorAll('#v-doc img')].every((img) => img.naturalWidth === 300)`;

export type Page = Awaited<ReturnType<Browser['open']>>;

export class Browser {
  /** The md viewer's settings, as the app keeps them. */
  settings = new Map<string, unknown>();
  /** What the system's questions asked, and the answer they get. */
  asked: string[] = [];
  answer = 'Cancel';
  /** What the page of 「PDF로 내보내기」 told the app last. */
  told: { error?: string; rects?: [number, number, number, number][]; paper?: [number, number]; scale?: number } | null = null;
  /** What was handed over to be laid out as a PDF last. */
  exported: { job: { strokes: { at: { text: string } }[] } } | null = null;
  /** A command held back until `release`, as a file that is slow to come. */
  private held: { command: string; until: Promise<void> } | null = null;
  release = () => {};
  private calls = 0;
  private waiting = new Map<number, { done(result: any): void; fail(error: Error): void }>();

  private dir: string;
  private server: Server;
  private browser: ChildProcess;
  private socket: WebSocket;

  private constructor(dir: string, server: Server, browser: ChildProcess, socket: WebSocket) {
    this.dir = dir;
    this.server = server;
    this.browser = browser;
    this.socket = socket;
  }

  static async launch(): Promise<Browser> {
    const dir = await realpath(await mkdtemp(join(tmpdir(), 'hls-page-')));
    const process_ = spawn(process.env.CHROME!, ['--headless=new', '--remote-debugging-port=0', `--user-data-dir=${dir}/profile`, '--no-first-run', '--use-mock-keychain', 'about:blank'], { stdio: 'ignore' });
    process.once('exit', () => process_.kill());
    const [port, path] = await until('browser start', async () => {
      const lines = (await readFile(`${dir}/profile/DevToolsActivePort`, 'utf8').catch(() => '')).split('\n');
      return lines[1] ? lines : null;
    }).then((lines) => lines!);
    const socket = new WebSocket(`ws://127.0.0.1:${port}${path}`);
    await once(socket as unknown as NodeJS.EventEmitter, 'open');
    const server = createServer();
    const made = new Browser(dir, server, process_, socket);
    socket.addEventListener('message', ({ data }) => {
      const { id, result, error } = JSON.parse(String(data));
      const call = made.waiting.get(id);
      made.waiting.delete(id);
      if (error) call?.fail(new Error(error.message));
      else call?.done(result);
    });
    server.on('request', async (request, response) => {
      const { pathname, searchParams } = new URL(request.url!, 'http://localhost');
      try {
        // where the page of 「PDF로 내보내기」 goes once it is laid out (src/md/export.ts): the app stops the move
        if (pathname === '/__hv-export') {
          made.told = JSON.parse(searchParams.get('d')!);
          response.writeHead(204).end();
        } else if (request.method === 'POST') {
          const args = JSON.parse(decodeURIComponent(String(request.headers['x-args'] ?? '{}')));
          response.end(await made.invoke(basename(pathname), args, await bodyOf(request)));
        } else {
          const bytes = await readFile(join(DIST, pathname));
          response.setHeader('content-type', TYPES[extname(pathname)] ?? 'application/octet-stream').end(bytes);
        }
      } catch (error) {
        response.writeHead(500).end(String(error));
      }
    });
    await new Promise<void>((done) => server.listen(0, '127.0.0.1', done));
    return made;
  }

  /** The app's commands (src-tauri/src/), as far as the md viewer needs them. */
  private async invoke(command: string, args: any, body: Buffer): Promise<Buffer | string> {
    if (command === this.held?.command) await this.held.until;
    // a page told it is on Windows gives a path with its separators, from after its first
    const plain = (path: string) => (path.includes('\\') ? `/${path.replaceAll('\\', '/')}` : path);
    switch (command) {
      case 'store_all':
        return JSON.stringify([...this.settings].map(([id, value]) => ({ id, value })));
      case 'store_put':
        this.settings.set(args.value.id, args.value.value);
        return 'null';
      case 'store_delete':
        this.settings.delete(args.id);
        return 'null';
      case 'read_near':
        if (!plain(args.path).startsWith(dirname(plain(args.doc)) + sep)) throw new Error('not in the folder');
        return readFile(plain(args.path));
      case 'read_file':
        return readFile(plain(args.path));
      case 'write_file':
        await writeFile(args.path, body);
        return JSON.stringify({ id: '', size: body.length });
      case 'list_fonts':
        return '[]';
      case 'pick_save':
        return JSON.stringify(join(this.dir, args.name));
      case 'export_pdf':
        this.exported = args;
        return JSON.stringify('a.pdf');
      case 'message': // the plugin of the system's dialogs
        this.asked.push(args.message);
        return JSON.stringify(this.answer);
    }
    throw new Error(`no command ${command}`);
  }

  hold(command: string): void {
    this.held = { command, until: new Promise((done) => (this.release = done)) };
  }

  private send(method: string, params: object = {}, sessionId?: string): Promise<any> {
    return new Promise((done, fail) => {
      this.waiting.set(++this.calls, { done, fail });
      this.socket.send(JSON.stringify({ id: this.calls, method, params, sessionId }));
    });
  }

  /** Writes a file in a folder of its own; gives its path. */
  async file(name: string, content: string | Uint8Array): Promise<string> {
    const path = join(await mkdtemp(join(this.dir, 'f')), name);
    await writeFile(path, content);
    return path;
  }

  /** A page of dist/, `first` run in it ahead of its own. `run` takes an expression, or a function and its arguments. */
  async open(address: string, { width = 1400, height = 800, windows = false } = {}, first = '') {
    const { targetId } = await this.send('Target.createTarget', { url: 'about:blank' });
    const { sessionId } = await this.send('Target.attachToTarget', { targetId, flatten: true });
    const run = async (code: string | ((...args: any[]) => unknown), ...args: unknown[]): Promise<any> => {
      const expression = typeof code === 'function' ? `(${code})(${args.map((arg) => JSON.stringify(arg)).join(',')})` : code;
      const { result, exceptionDetails } = await this.send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }, sessionId);
      if (exceptionDetails) throw new Error(exceptionDetails.exception?.description ?? exceptionDetails.text);
      return result.value;
    };
    await this.send('Page.enable', {}, sessionId);
    // the app of the window's page: raw bytes come as an ArrayBuffer, the rest as JSON
    const app = () => {
      const raw = ['read_file', 'read_near'];
      Object.assign(window, {
        // what the window's page answers a viewer; it hears the rest and does nothing
        hvShell: new Proxy({ tabs: () => [], recordState: () => ({ phase: 'off' }), castState: () => ({ stage: 'off', viewers: [] }) }, { get: (known, name) => Reflect.get(known, name) ?? (() => {}) }),
        __TAURI_INTERNALS__: {
          invoke: async (command: string, args: any, options?: { headers?: Record<string, string> }) => {
            const bytes = ArrayBuffer.isView(args);
            const told = bytes ? Object.fromEntries(Object.entries(options?.headers ?? {}).map(([name, value]) => [name, decodeURIComponent(value)])) : args;
            const response = await fetch(`/${command.split('|').at(-1)}`, { method: 'POST', headers: { 'x-args': encodeURIComponent(JSON.stringify(told ?? {})) }, body: bytes ? (args as unknown as BodyInit) : null });
            if (!response.ok) throw await response.text();
            return raw.includes(command) ? response.arrayBuffer() : response.json();
          },
        },
      });
    };
    await this.send('Page.addScriptToEvaluateOnNewDocument', { source: `(${app})(); ${first}` }, sessionId);
    await this.send('Emulation.setDeviceMetricsOverride', { width, height, deviceScaleFactor: 1, mobile: false }, sessionId);
    if (windows) await this.send('Emulation.setUserAgentOverride', { userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/150.0.0.0 Safari/537.36' }, sessionId);
    await this.send('Page.navigate', { url: `http://127.0.0.1:${(this.server.address() as AddressInfo).port}/${address}` }, sessionId);
    return {
      run,
      /** A press of the left button on the element at `selector`, let go of where it began once `held` is done. */
      press: async (selector: string, held = async () => {}) => {
        const [x, y] = await run((what: string) => {
          const { left, top, width, height } = document.querySelector(what)!.getBoundingClientRect();
          return [left + Math.min(20, width / 2), top + height / 2];
        }, selector);
        const button = (type: string) => this.send('Input.dispatchMouseEvent', { type, x, y, button: 'left', clickCount: 1 }, sessionId);
        await button('mousePressed');
        await held();
        await button('mouseReleased');
      },
      until: (code: string) => until(code, () => run(code).catch(() => false)),
      /** The page as a PDF, by the commands the app gives WebView2 (src-tauri/src/export.rs). */
      print: async ({ paper: [paperWidth, paperHeight], scale }: { paper: [number, number]; scale: number }) => {
        await this.send('Emulation.setEmulatedMedia', { media: 'screen' }, sessionId);
        const margins = { marginTop: 0, marginBottom: 0, marginLeft: 0, marginRight: 0 };
        const { data } = await this.send('Page.printToPDF', { printBackground: true, displayHeaderFooter: false, ...margins, scale, preferCSSPageSize: false, paperWidth, paperHeight }, sessionId);
        return Buffer.from(data, 'base64');
      },
      close: () => this.send('Target.closeTarget', { targetId }),
    };
  }

  /** The md viewer with the document at `path`, once it is drawn. */
  async view(path: string, size?: { width?: number; height?: number }): Promise<Page> {
    const page = await this.open(`md/lesson.html?file=${encodeURIComponent(pathToFileURL(path).href)}`, size);
    await page.until(`document.title === ${JSON.stringify(basename(path))} && !document.body.classList.contains('v-no-doc')`);
    return page;
  }

  /** The md viewer of a tab, with the app's toolbar and pen, once the document at `path` is drawn. */
  async tab(path: string, first?: string): Promise<Page> {
    const page = await this.open(`md/viewer.html?file=${encodeURIComponent(pathToFileURL(path).href)}`, {}, first);
    await page.until(`document.title === ${JSON.stringify(basename(path))} && !!window.viewerMenu && document.getElementById('v-empty').hidden`);
    return page;
  }

  /** The document at `path` laid out as 「PDF로 내보내기」 does with `job` (src/md/export.ts); tells where its pages are. */
  async laidOut(path: string, job: object, windows = false) {
    const page = await this.open(`md/export.html?file=${encodeURIComponent(pathToFileURL(path).href)}`, { windows });
    await page.until(`document.title === ${JSON.stringify(basename(path))}`);
    this.told = null;
    await page.run((job: unknown) => void Object.assign(window, { __hvExport: job }), job);
    const told = (await until('the layout', async () => this.told))!;
    if (told.error) throw new Error(told.error);
    return { page, told };
  }

  /** Opens a document, runs a function in the page and closes it. */
  async inView(name: string, content: string | Uint8Array, run: string | (() => unknown), size?: { width?: number; height?: number }): Promise<any> {
    const page = await this.view(await this.file(name, content), size);
    try {
      return await page.run(run);
    } finally {
      await page.close();
    }
  }

  async close(): Promise<void> {
    this.socket.close();
    this.server.closeAllConnections();
    this.server.close();
    if (this.browser.exitCode === null) {
      this.browser.kill();
      await once(this.browser, 'exit');
    }
    await rm(this.dir, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
  }
}
