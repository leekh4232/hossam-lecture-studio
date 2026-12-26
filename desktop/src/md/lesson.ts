// The page that shows the md or the notebook of a lecture (docs/LESSON.md) in
// the hidden window that draws it (src-tauri/src/lesson/stage.rs): the md
// viewer with its settings, and nothing of it but the document.
import './chrome.ts';

import '../../upstream/md-viewer/extension/viewer.js';

document.head.append(
  Object.assign(document.createElement('style'), {
    textContent: 'body>:not(#v-viewer){display:none!important}#v-viewer{position:fixed!important;inset:0!important;transition:none!important}',
  }),
);
