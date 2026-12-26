// The broadcast's state (src-tauri/src/broadcast/mod.rs State), as the
// window's page tells the pages of the tabs by a channel; no side effects,
// so the window's page, the toolbars and the broadcast window all use it.

export const CAST_CHANNEL = 'hv-cast';

export type CastViewer = { id: number; address: string; since: number; watching: boolean };

export type CastState = {
  stage: 'off' | 'starting' | 'on' | 'stopping';
  paused: boolean;
  scope: string;
  viewers: CastViewer[];
  address: string;
  url: string;
  code: string;
  qr: string;
  mic: 'on' | 'off' | 'none' | '';
  lost: boolean;
  minimized: boolean;
  publicNetwork: boolean;
  nobody: boolean;
  notice: string;
  error: string;
  /** The system's settings `error` points to ("screen"), opened by a button beside it. */
  settings: string;
  serial: number;
};

export const CAST_OFF: CastState = {
  stage: 'off', paused: false, scope: '', viewers: [], address: '', url: '', code: '', qr: '', mic: '',
  lost: false, minimized: false, publicNetwork: false, nobody: false, notice: '', error: '', settings: '', serial: 0,
};

/** The viewers whose browsers connected. */
export const watching = (state: CastState) => state.viewers.filter((v) => v.watching).length;

/** What the toolbar's button says now (docs/broadcast/ARCHITECTURE.md 「켜기·끄기와 상태」). */
export function castLabel(state: CastState): string {
  switch (state.stage) {
    case 'starting':
      return '시작 중…';
    case 'stopping':
      return '끄는 중…';
    case 'on':
      return state.lost ? '화면 끊김' : state.paused ? '일시 정지' : `방송 중 ${watching(state)}`;
    default:
      return '방송';
  }
}
