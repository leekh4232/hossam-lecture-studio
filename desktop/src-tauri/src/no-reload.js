// Put first in every frame of the app's window (docs.rs): a right click where
// nothing else takes it opens no menu, as the web view's own there has
// 「새로 고침」, which reads the whole window anew. A field, a link, a picture
// and text picked keep theirs.
(() => {
  const stop = (event) => {
    if (event.defaultPrevented) return;
    const at = event.composedPath()[0];
    if (at instanceof Element && at.closest('input, textarea, select, a[href], img, video, audio, [contenteditable]:not([contenteditable=false])')) return;
    if (!String(getSelection()).trim()) event.preventDefault();
  };
  // added as the click comes, so that it hears it after all the page's own
  addEventListener('contextmenu', () => addEventListener('contextmenu', stop, { once: true }), true);
})();
