// Where a recording is (src/shell/record.ts), as the window's page tells the
// pages of the tabs by a channel; no side effects, so both use it.

export const RECORD_CHANNEL = 'hv-rec';

/** The small window of a recording (src-tauri/src/record/info.rs, src/shell/rec-info.ts). */
export const REC_INFO = 'rec-info';
/** What it asks of the window's page: where the recording is, to pause or go on, to end it. */
export type RecControl = 'ask' | 'pause' | 'stop';

export type RecState = {
  /** counting: the 3·2·1 before the file starts; ending: its file is being closed. */
  phase: 'idle' | 'counting' | 'recording' | 'paused' | 'ending';
  /** Date.now() as it started, the time paused before, and the start of the pause now. */
  since: number;
  paused: number;
  pausedAt: number;
  /** Whether this system records, and why not. */
  supported: boolean;
  reason: string;
};

/** What the app says of the system's recording (src-tauri/src/record/mod.rs Info). */
export type RecInfo = {
  supported: boolean;
  reason: string;
  screen: string;
  mic: string;
  hardware: boolean;
  mics: { id: string; name: string }[];
  defaultMic: string;
  recommended: { height: number; fps: number; why: string };
  /** Every quality 설정 offers, with YouTube's bitrate (src-tauri/src/record/quality.rs). */
  qualities: { height: number; fps: number; mbps: number }[];
  defaultFolder: string;
  /** ready: capturing, before the count down ends; ending: its file is being closed. */
  phase: 'idle' | 'ready' | 'recording' | 'paused' | 'ending';
};

/** The time recorded, 04:07 or 1:02:03; none before it starts. */
export function elapsed(state: RecState, now = Date.now()): string {
  if (state.phase !== 'recording' && state.phase !== 'paused') return '';
  return clockOf((state.pausedAt || now) - state.since - state.paused);
}

/** `ms` as 04:07 or 1:02:03. */
export function clockOf(ms: number): string {
  const seconds = Math.max(0, Math.floor(ms / 1000));
  const two = (n: number) => String(n).padStart(2, '0');
  const [h, m, s] = [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60];
  return h ? `${h}:${two(m)}:${two(s)}` : `${two(m)}:${two(s)}`;
}

/** How loud each source came in since last asked, 0 to 1; null for one not heard (src-tauri/src/record/mod.rs Levels). */
export type Levels = { mic: number | null; system: number | null };
/** Why a source cannot be heard, in a word or two and in full (Unheard, there too). */
export type Unheard = { short: string; why: string };

/** A level 0 to 1 in dBFS, -60 for silence; and as the width of a meter's bar, -60 to 0 dBFS across. */
export const dbfs = (level: number) => (level > 0 ? 20 * Math.log10(level) : -60);
export const meterWidth = (db: number) => `${Math.min(100, Math.max(0, ((db + 60) / 60) * 100))}%`;

/** The names of the two buttons now, as the toolbar, the panel and the menu say them. */
const RECORD_NAMES = { idle: '녹화 시작', counting: '녹화 취소', recording: '녹화 끝', paused: '녹화 끝', ending: '녹화 저장 중' };
export const recordName = ({ phase }: RecState) => RECORD_NAMES[phase];
/** Whether 녹화 시작·끝 does anything now. */
export const recordable = ({ supported, phase }: RecState) => supported && phase !== 'ending';
export const pauseName = ({ phase }: RecState) => (phase === 'paused' ? '녹화 다시 시작' : '녹화 일시 정지');
/** Whether pausing does anything now. */
export const pausable = ({ phase }: RecState) => phase === 'recording' || phase === 'paused';
