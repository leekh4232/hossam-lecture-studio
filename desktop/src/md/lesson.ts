// The page that shows the md or the notebook of a lecture (docs/LESSON.md) in
// the hidden window that draws it (src-tauri/src/lesson/stage.rs): the md
// viewer with its settings, and nothing of it but the document.
import './chrome.ts';

/** The addresses of the pictures that could not be read, for which stage.js does not wait. */
const lost = (window.hvLost = new Set<string>());
const read = window.hvReadFileUrl!;
window.hvReadFileUrl = (url, type) =>
  read(url, type).catch((error) => {
    lost.add(url);
    throw error;
  });
// once the reads go by the above
await import('../../upstream/md-viewer/extension/viewer.js');

document.head.append(
  Object.assign(document.createElement('style'), {
    textContent: 'body>:not(#v-viewer){display:none!important}#v-viewer{position:fixed!important;inset:0!important;transition:none!important}',
  }),
);
