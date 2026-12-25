// Local Font Access of Chrome, which WKWebView and WebView2 do not have, made
// of the app's list_fonts and read_font: the fonts of this computer for the
// text boxes (upstream viewer/fonts.ts). The app lists them without asking.
import { invoke } from '@tauri-apps/api/core';

type Font = Omit<FontData, 'blob'>;

let listed: Promise<Font[]> | undefined;

window.queryLocalFonts = async (options) => {
  listed ??= invoke<Font[]>('list_fonts');
  const wanted = options?.postscriptNames;
  const fonts = (await listed).filter((font) => !wanted || wanted.includes(font.postscriptName));
  return fonts.map((font) => ({ ...font, blob: async () => new Blob([await invoke<ArrayBuffer>('read_font', { name: font.postscriptName })]) }));
};
