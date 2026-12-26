// Whose a key pressed in the window is, before the window's page does
// anything with it (main.ts); no side effects.
import type { RecState } from '../platform/record-state.ts';

/** Whether a key is that of the count of a recording: Esc cancels it whatever the document does with its keys. */
export const cancelsCount = (key: string, phase: RecState['phase']): boolean => phase === 'counting' && key === 'Escape';

/** The keys a button takes, or that go from one to the next. */
const OF_CONTROL = new Set(['Tab', 'Shift', 'Enter', ' ']);

/**
 * Whether a key pressed in the window's own page stays there: under a dialog
 * of the page (`asked`) all do, and a button of its panels, `target`, keeps
 * those that press it. The focus goes back to the document with any other.
 */
export const staysHere = (key: string, target: Pick<Element, 'closest'> | null, asked: boolean): boolean => asked || (OF_CONTROL.has(key) && !!target?.closest('button'));
