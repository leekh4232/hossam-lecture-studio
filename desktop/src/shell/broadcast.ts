// The screen broadcast as the window's page follows it: the app's state
// (src-tauri/src/broadcast/mod.rs), kept here as it comes in `broadcast-state`
// and told to the tabs' toolbars by a channel (platform/broadcast-button.ts).
import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';
import { CAST_CHANNEL, CAST_OFF, type CastState } from '../platform/broadcast-state.ts';

const channel = new BroadcastChannel(CAST_CHANNEL);
let state: CastState = CAST_OFF;

/** The state now. */
export const castState = (): CastState => state;

/** The toolbar's button: as the menu's 「화면 방송」. */
export const castToggle = (): Promise<void> => invoke('broadcast_toggle');

/** Ctrl+Shift+B and Ctrl+Shift+H, which Windows keeps from the menu (platform/os.ts `windowsKey`): true when `id` is one. */
export function castKey(id: string): boolean {
  if (id === 'cast') void castToggle();
  else if (id === 'cast-pause') void invoke('broadcast_toggle_pause');
  else return false;
  return true;
}

/** Ends the broadcast, as the window closes. */
export const castStop = (): Promise<void> => invoke('broadcast_stop');

function take(next: CastState): void {
  // an older state that came late is dropped
  if (next.serial < state.serial) return;
  state = next;
  channel.postMessage(state);
}

/** Listens for the state and asks for it once, for what changed before this page started. */
export async function followBroadcast(): Promise<void> {
  await listen<CastState>('broadcast-state', ({ payload }) => take(payload));
  take(await invoke<CastState>('broadcast_status'));
}
