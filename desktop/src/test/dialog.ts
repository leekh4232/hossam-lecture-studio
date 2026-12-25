// The system's questions in the automatic run (scripts/build.mjs): answered by
// `hvAnswer` where a step sets it, which is told what was asked, as nobody is
// there to answer the system's own.
import * as system from '@tauri-apps/plugin-dialog-real';

declare global {
  interface Window {
    hvAnswer?: (said: string) => boolean;
  }
}

export const ask: typeof system.ask = async (said, options) => (window.hvAnswer ? window.hvAnswer(said) : system.ask(said, options));
export const message: typeof system.message = async (said, options) => (window.hvAnswer ? (window.hvAnswer(said), 'Ok') : system.message(said, options));
