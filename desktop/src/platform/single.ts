// A button's work done one at a time; no side effects.

/** `work` as it runs one at a time: called again before it ends, it does nothing. */
export function single<Given extends unknown[]>(work: (...given: Given) => Promise<void>): (...given: Given) => Promise<void> {
  let running = false;
  return async (...given) => {
    if (running) return;
    running = true;
    try {
      await work(...given);
    } finally {
      running = false;
    }
  };
}
