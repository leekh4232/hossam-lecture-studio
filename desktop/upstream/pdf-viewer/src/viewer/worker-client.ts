// The page's side of pdf-worker.js: waits for its "ready" message, sends each
// request with the number of the document it is about, and settles it with
// the matching reply. In PC판 each document gets a worker of its own, started
// when it opens, as the memory mupdf's WASM takes never shrinks while its
// worker lives (DESIGN 「큰 파일」); the fonts given to the worker before are
// given to the new one too.
import type { CallName, Calls, OpenResult, WorkerReply } from '../shared/protocol.ts';

type Pending = { resolve: (result: unknown) => void; reject: (error: Error) => void };
type Running = { worker: Worker; ready: Promise<void> };

export class PdfWorker {
  /** The worker of the document shown; null until a request needs one, or once released. */
  private running: Running | null = null;
  /** Whether the running worker has opened a document, so the next one opens in a new worker. */
  private used = false;
  private readonly pending = new Map<number, Pending>();
  /** The fonts given to the worker, by name, for each new one. */
  private readonly fonts = new Map<string, ArrayBuffer>();
  private nextId = 1;
  private lastDoc = 0;

  /** Ends the worker and frees what mupdf took; the next request starts another. */
  release(): void {
    if (!this.running) return;
    this.running.worker.terminate();
    this.running = null;
    this.used = false;
    const error = new Error('PDF worker stopped');
    for (const call of this.pending.values()) call.reject(error);
    this.pending.clear();
  }

  /**
   * Opens a document in place of the current one, handing the bytes over.
   * Later requests about it go with `doc`. `base` is the file a document kept
   * in this browser was made from.
   */
  async open(data: ArrayBuffer, base?: ArrayBuffer): Promise<{ doc: number; result: OpenResult }> {
    if (this.used) this.release();
    this.used = true;
    const doc = ++this.lastDoc;
    return { doc, result: await this.send('open', doc, { data, base }, base ? [data, base] : [data]) };
  }

  /** Asks about document `doc`, handing `transfer` over; rejects if the worker has opened another one since. */
  request<K extends Exclude<CallName, 'open'>>(type: K, doc: number, args: Calls[K]['args'], transfer: Transferable[] = []): Promise<Calls[K]['result']> {
    if (type === 'font') {
      const { name, data } = args as Calls['font']['args'];
      this.fonts.set(name, data.slice(0));
    }
    return this.send(type, doc, args, transfer);
  }

  private start(): Running {
    const worker = new Worker('pdf-worker.js', { type: 'module' });
    const ready = new Promise<void>((resolve, reject) => {
      worker.addEventListener('message', ({ data: message }: MessageEvent<WorkerReply>) => {
        if (message.type === 'ready') return resolve();
        const call = this.pending.get(message.id);
        this.pending.delete(message.id);
        if ('error' in message) call?.reject(new Error(message.error));
        else call?.resolve(message.result);
      });
      // A worker that fails to load or dies answers nothing more, so every
      // waiting request fails now instead of waiting forever.
      worker.addEventListener('error', () => {
        const error = new Error('PDF worker stopped');
        reject(error);
        if (this.running?.worker !== worker) return;
        for (const call of this.pending.values()) call.reject(error);
        this.pending.clear();
      });
    });
    ready.catch(() => {}); // every request awaits it and sees the rejection itself
    // before any request, which waits for `ready` after this: a worker hears nothing until then
    void ready.then(() => {
      for (const [name, data] of this.fonts) {
        const copy = data.slice(0);
        worker.postMessage({ type: 'font', doc: 0, id: 0, name, data: copy }, [copy]);
      }
    });
    return { worker, ready };
  }

  private async send<K extends CallName>(type: K, doc: number, args: Calls[K]['args'], transfer: Transferable[] = []): Promise<Calls[K]['result']> {
    this.running ??= this.start();
    const { worker, ready } = this.running;
    await ready;
    if (this.running?.worker !== worker) throw new Error('PDF worker stopped');
    const id = this.nextId++;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve: resolve as (result: unknown) => void, reject });
      worker.postMessage({ ...args, type, doc, id }, transfer);
    });
  }
}
