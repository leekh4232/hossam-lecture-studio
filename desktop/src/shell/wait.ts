// Waiting on a viewer (src/shell/mcp.ts); no side effects.

/** Looks every 50 ms whether `still` holds, for `ms` at most by the clock: a window behind others runs its timers late. */
export async function waitWhile(still: () => boolean, ms: number): Promise<void> {
  const until = performance.now() + ms;
  while (still() && performance.now() < until) await new Promise((done) => setTimeout(done, 50));
}
