// The names of the files the app makes, on both systems.

/** What a file's name may get around it: ` (99)` and `.mp4` (record/mod.rs), and `.` and `.hv-<pid>` while its index is moved (files.rs). */
const AFTER_NAME = 24;
/** How much of a path on Windows is left for what is around a lecture's folder and in it. */
export const AROUND = ' '.repeat(160);

/** As much of `title` as a file's name in `folder` holds after `start`, on both systems; a lecture's folder, voices and video have it too. */
export function fitting(start: string, title: string, folder: string): string {
  const tidy = (name: string) => name.replace(/[. ]+$/, '');
  const whole = tidy(title.normalize('NFC').replace(/[<>:"/\\|?*\p{Cc}]/gu, '_'));

  // macOS takes 255 bytes of UTF-8 in a name, and AVAssetWriter's URL takes Hangul
  // apart into its letters (NFD), 6 or 9 bytes a syllable
  const bytes = (name: string) => new TextEncoder().encode(name.normalize('NFD')).length;
  // Windows takes 259 characters in a path
  const fits = (name: string) => bytes(name) <= 255 - AFTER_NAME && folder.length + 1 + name.length <= 259 - AFTER_NAME;
  let kept = '';
  for (const { segment } of new Intl.Segmenter('ko').segment(whole)) {
    if (!fits(start + kept + segment)) break;
    kept += segment;
  }
  return tidy(kept);
}
