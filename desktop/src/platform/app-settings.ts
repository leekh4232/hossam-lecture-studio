// The app's own settings (설정 「화면 모양」, 「창과 탭」, 「녹화」), kept by the app as
// `app` with their defaults: the window's page reads look, toolsFolded, tabs,
// maxTabs, the Markdown seen as Slidev slides and the recording's, the app
// rememberWindow, recentCount, mcpDraw and mcpLesson (src-tauri).
import { invoke } from '@tauri-apps/api/core';
import type { Computer } from '../draft/voice.ts';

/**
 * 설정 「녹화」 (DESIGN 「녹화」): the folder (empty for the system's 동영상),
 * the last scope, the quality (height 0 for the one recommended), the
 * microphone and the system's sound, with the values recommended.
 */
export type RecordSettings = {
  folder: string;
  scope: 'window' | 'display';
  height: number;
  fps: number;
  micOn: boolean;
  /** Empty for the system's default microphone. */
  micId: string;
  micVolume: number;
  denoiseOn: boolean;
  denoise: number;
  systemOn: boolean;
  systemVolume: number;
  /** The automatic run's test pattern and tones (test-driver builds only). */
  synthetic?: boolean;
};

/** The values 설정 「녹화」 recommends, and starts with. */
export const RECORD_DEFAULTS: RecordSettings = {
  folder: '',
  scope: 'window',
  height: 0,
  fps: 30,
  micOn: true,
  micId: '',
  micVolume: 1,
  denoiseOn: true,
  denoise: 0.7,
  systemOn: true,
  systemVolume: 0.7,
};

/** 설정 「화면 모양」 (DESIGN 「화면 모양」): 한 줄 정리, 무대, 필통 (look.ts, look.css). */
export const LOOKS = ['line', 'stage', 'case'] as const;
export type Look = (typeof LOOKS)[number];

/** `computerVoices`: the voice of the computer the user picked for the draft at a path; `voicePace`: how long this computer took over a sentence, in parts of how long it is by its letters, 0 until it made some (src/draft/speaker.ts). */
export const APP_DEFAULTS = { look: 'line' as Look, toolsFolded: false, tabs: true, maxTabs: 5, rememberWindow: true, recentCount: 20, slidevDocs: [] as unknown[], slidevFolders: [] as string[], mcpDraw: false, mcpLesson: false, record: RECORD_DEFAULTS, computerVoices: {} as Record<string, Computer>, voicePace: 0 };
export type AppSettings = typeof APP_DEFAULTS;

export async function readApp(): Promise<AppSettings> {
  const kept = await invoke<{ id: string; value: unknown }[]>('store_all', { name: 'app' });
  const app = { ...APP_DEFAULTS, ...Object.fromEntries(kept.map(({ id, value }) => [id, value])) };
  // a setting added later takes its default
  // and a look this version does not have, the first
  return { ...app, look: LOOKS.includes(app.look) ? app.look : APP_DEFAULTS.look, record: { ...RECORD_DEFAULTS, ...app.record } };
}

export const keepApp = (id: keyof AppSettings, value: unknown) => invoke<void>('store_put', { name: 'app', value: { id, value } });
