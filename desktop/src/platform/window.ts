// What the viewer has of the browser around it, made of the window's page
// that holds its tab (src/shell/, ARCHITECTURE 「크롬 의존 대체표」): full
// screen, printing on macOS, documents opened as the app opens them, and
// what the page needs to know of the document this tab shows.
import { invoke } from '@tauri-apps/api/core';
import { handleOf, headers } from './files.ts';
import { mac } from './os.ts';
import { takeDrops } from './drop.ts';
import { shell } from './shell.ts';

// ---------- full screen ----------

// The element full screen of a browser becomes the window's own; the page
// holding the tab tells the viewer of it as of the browser's.
Object.defineProperty(Document.prototype, 'fullscreenElement', { configurable: true, get: () => (shell.full ? document.documentElement : null) });
Element.prototype.requestFullscreen = () => shell.setFull(true);
Document.prototype.exitFullscreen = () => shell.setFull(false);

// ---------- printing ----------

// WKWebView does nothing for window.print(); the window's page prints what
// the viewer drew for it. WebView2 prints this frame as a browser does.
if (mac) window.print = (() => shell.print(window)) as unknown as typeof window.print;

// ---------- documents and tabs ----------

/**
 * Opens a document the user picked, dropped or chose from the recent list as
 * the app does (DESIGN 「열기」): in this tab when it shows none, else in a
 * tab of its own, or the tab already showing it is shown. A file dropped on
 * Windows comes with no path the app knows; the window's page opens it in a
 * tab itself. The viewer calls it where it would open the file itself
 * (upstream main.ts).
 */
window.openApart = async (handle) => {
  const { path } = handle as FileSystemFileHandle & { path?: string };
  if (path) return invoke('open_document', { path });
  shell.openHandle(handle);
};

// The first screen takes every kind of document the app opens (DESIGN 「범위」),
// one or more at once; the 「쪽」 grid takes a PDF dropped on it itself.
document.querySelector('#dropzone b')!.textContent = 'PDF · md · ipynb · html을 여기에 끌어다 놓으세요';
takeDrops((target) => !!target.closest?.('#organizer'));

// The window's page knows which document each tab shows, by its name, or
// none: the empty screen with nothing in the title but 「열린 문서 없음」;
// whether it failed to open (「열 수 없음」, upstream main.ts); and whether it
// has changes not saved.
const emptyScreen = document.getElementById('empty')!;
const sub = document.getElementById('doc-sub')!;
const nameEl = document.getElementById('doc-name')!;
const dirty = document.getElementById('doc-dirty')!;
// once a document closes the viewer says its own name, the extension's; here it is the app's
const APP = 'Hossam Lecture Studio';
let reported = '';
// What is being typed in a note, a text box or a field is no change yet, but is to be asked about too as the app ends.
let typed: Element | null = null;
document.addEventListener('input', ({ target }) => {
  if (typed || !(target as Element).matches('.tbox, .note-pop textarea, .field')) return;
  typed = target as Element;
  const wait = setInterval(() => {
    // a note and a text box go once they are kept; a field stays
    if (typed!.isConnected && (!typed!.matches('.field') || typed === document.activeElement)) return;
    clearInterval(wait);
    typed = null;
    watch();
  }, 500);
  watch();
});
// a file being written, a copy too, is not to be cut off as the app ends
let writing = false;
window.hvWriting = (on) => {
  writing = on;
  watch();
};
const watch = () => {
  const none = !emptyScreen.hidden && sub.textContent === '열린 문서 없음';
  if (none && nameEl.textContent !== APP) nameEl.textContent = document.title = APP;
  const name = none ? null : nameEl.textContent;
  const state = { name, failed: !emptyScreen.hidden && sub.textContent === '열 수 없음', dirty: !dirty.hidden || typed !== null || writing };
  const key = JSON.stringify(state);
  if (key === reported) return;
  reported = key;
  shell.report(window, state);
};
new MutationObserver(watch).observe(emptyScreen, { attributes: true, attributeFilter: ['hidden'] });
new MutationObserver(watch).observe(dirty, { attributes: true, attributeFilter: ['hidden'] });
for (const text of [sub, nameEl]) new MutationObserver(watch).observe(text, { childList: true, characterData: true, subtree: true });

// ---------- 환경 설정 ----------

// The viewer's 설정 button opens the extension's options page; here it is a
// panel over the window's tabs (src/shell/). 번역 is Chrome's translator,
// which the app does not have (ARCHITECTURE 「옮기지 못함」).
(window as unknown as { chrome: unknown }).chrome = { runtime: { openOptionsPage: async () => shell.openSettings() } };
document.head.append(Object.assign(document.createElement('style'), { textContent: '#tr-btn,#more-menu [data-act=translate]{display:none!important}' }));


// Whether no file is at a place, as a drive taken out; one that does not answer soon counts as gone too.
window.fileGone = (path) => Promise.race([invoke<boolean>('file_gone', { path }), new Promise<true>((resolve) => setTimeout(resolve, 2000, true))]);

// A file the viewer hands the browser as a download goes to the downloads folder.
window.saveDownload = async (bytes, name) => handleOf(await invoke<string>('save_download', bytes, headers({ name })));
const click = HTMLAnchorElement.prototype.click;
HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
  if (!this.download || !this.href.startsWith('blob:')) return click.call(this);
  const name = this.download;
  void fetch(this.href)
    .then((response) => response.arrayBuffer())
    .then((bytes) => window.saveDownload!(new Uint8Array(bytes), name))
    .catch((error) => console.error('download failed', error));
};
