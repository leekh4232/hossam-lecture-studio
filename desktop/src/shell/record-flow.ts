// The order of a recording as the window's page drives it (record.ts): which
// press starts, cancels, pauses or ends it, and what one that ends by itself
// (src-tauri/src/record/mod.rs `rec-ending`, `rec-ended`) does to each. What
// it does to the app is given to it, so that test/record.test.ts can run it.
import type { RecInfo, RecState } from '../platform/record-state.ts';

/** What a recording ended as (src-tauri/src/record/mod.rs Ended). */
export type Ended = { path: string | null; error: string | null };
/** A source of the sound, as the app names it. */
export type Source = 'mic' | 'system';

export type Doing = {
  state(): RecState;
  set(next: Partial<RecState>): void;
  /** Asks what to record and starts the capture: the sources it goes without, or null when it did not start. */
  open(): Promise<Source[] | null>;
  /** Tells of the sources it goes without. */
  tellMissing(missing: Source[]): Promise<void>;
  /** Counts 3·2·1; `cancel` ends the count at once, and `done` is then false. */
  count(): { done: Promise<boolean>; cancel(): void };
  go(): Promise<void>;
  pause(paused: boolean): Promise<void>;
  /** Null when it is ending by itself already. */
  stop(): Promise<Ended | null>;
  /** What the one being ended became, once its file is closed; null when it ends by itself. */
  closed(): Promise<Ended | null>;
  tellEnded(ended: Ended): Promise<void>;
};

export function recordFlow(doing: Doing) {
  /** From the press until it records, while the state says idle at first. */
  let opening = false;
  /** Whether the recording being opened has ended by itself. */
  let over = false;
  let pausing = false;
  let cancelCount: (() => void) | null = null;
  const phase = () => doing.state().phase;

  async function start(): Promise<void> {
    over = false;
    const missing = await doing.open();
    if (!missing) return;
    if (missing.length && !over) await doing.tellMissing(missing);
    if (over) return;
    doing.set({ phase: 'counting' });
    const count = doing.count();
    cancelCount = count.cancel;
    const counted = await count.done;
    cancelCount = null;
    // it ended by itself meanwhile, which `ended` tells
    if (phase() !== 'counting') return;
    if (!counted) return end(false);
    // the file's time starts as it is told to go, not as that returns
    const since = Date.now();
    await doing.go();
    if (phase() === 'counting') doing.set({ phase: 'recording', since, paused: 0, pausedAt: 0 });
  }

  /** Ends the recording; one ending by itself already is told by `ended`. */
  async function end(tell: boolean): Promise<void> {
    doing.set({ phase: 'ending' });
    const ended = await doing.stop();
    if (!ended) return;
    doing.set({ phase: 'idle' });
    if (tell) await doing.tellEnded(ended);
  }

  return {
    /** Starts a recording, cancels its count or ends it, by where it is; nothing while one is asked for or its file is closed. */
    async toggle(): Promise<void> {
      // first, as the count is still of the press that opened it
      if (phase() === 'counting') return cancelCount?.();
      if (opening || phase() === 'ending') return;
      if (phase() !== 'idle') return end(true);
      opening = true;
      await start().finally(() => (opening = false));
    },
    /** Pauses, or goes on. A press while the one before is being done is let go. */
    async pause(): Promise<void> {
      const at = phase();
      if (pausing || (at !== 'recording' && at !== 'paused')) return;
      pausing = true;
      const now = Date.now();
      await doing.pause(at === 'recording').finally(() => (pausing = false));
      if (phase() !== at) return;
      if (at === 'recording') doing.set({ phase: 'paused', pausedAt: now });
      else doing.set({ phase: 'recording', paused: doing.state().paused + now - doing.state().pausedAt, pausedAt: 0 });
    },
    /** Takes over the one the page before this drove, which the app says is at `phase` and was `kept` last; its process died. */
    async takeOver(phase: RecInfo['phase'], kept: RecState | null): Promise<void> {
      if (doing.state().phase !== 'idle' || phase === 'idle') return;
      if (phase === 'ending') {
        doing.set({ phase });
        const ended = await doing.closed();
        if (ended) await this.ended(ended);
      } else if (!kept) return;
      // the count went with the page
      else if (phase === 'ready') await doing.stop();
      else doing.set({ phase, since: kept.since, paused: kept.paused, pausedAt: phase === 'paused' ? kept.pausedAt || Date.now() : 0 });
    },
    /** It began to end by itself. */
    ending(): void {
      over = true;
      doing.set({ phase: 'ending' });
      cancelCount?.();
    },
    /** It has ended by itself. */
    async ended(ended: Ended): Promise<void> {
      doing.set({ phase: 'idle' });
      await doing.tellEnded(ended);
    },
  };
}
