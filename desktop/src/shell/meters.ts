// The bars of how loud the microphone and the system's sound come in, -60 to
// 0 dBFS across, the same in the small window of a recording (rec-info.ts)
// and in 「녹화 범위」 before it (record.ts); their look is meters.css.
import { invoke } from '@tauri-apps/api/core';
import { dbfs, meterWidth, type Levels } from '../platform/record-state.ts';

/** What stands in a bar's place for each source not heard; empty for one heard. */
export type Off = Record<keyof Levels, string>;
export const OFF = '꺼짐';

/** The bar of the microphone, and the two bars, for drawLevels. */
export const MIC_METER = `
  <div class="hv-meter" data-source="mic"><span>마이크</span><i><b></b></i></div>`;
export const METERS = `${MIC_METER}
  <div class="hv-meter" data-source="system"><span>운영체제 소리</span><i><b></b></i></div>`;

/**
 * Draws the bars in `root` as loud as the sources come in, every 100 ms until
 * the function it gives is called. `off` is read each time; without it a
 * source the app does not hear is off.
 */
export function drawLevels(root: ParentNode, off?: Off): () => void {
  const draw = async () => {
    const levels = await invoke<Levels>('rec_levels');
    for (const meter of root.querySelectorAll<HTMLElement>('.hv-meter')) {
      const source = meter.dataset.source as keyof Levels;
      const level = levels[source];
      const why = off ? off[source] : level === null ? OFF : '';
      if (why) meter.dataset.off = why;
      else delete meter.dataset.off;
      meter.querySelector('b')!.style.width = meterWidth(dbfs(level ?? 0));
    }
  };
  const timer = setInterval(() => void draw().catch(() => {}), 100);
  return () => clearInterval(timer);
}
