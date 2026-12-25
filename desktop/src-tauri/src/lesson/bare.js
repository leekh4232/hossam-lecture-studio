// Put first in the hidden window that draws a lecture's document (stage.rs),
// in every frame of it: no bars beside what scrolls. They take room only as
// this computer has them (macOS 「스크롤 막대 보기」, Windows), and the text
// would lie elsewhere (docs/LESSON.md 「문서를 화면에 놓는 법」). In place before
// a script of the page measures it.
(() => {
  const bare = Object.assign(document.createElement('style'), { textContent: '*{scrollbar-width:none!important}::-webkit-scrollbar{display:none!important}' });
  const strip = () => bare.isConnected || document.head?.append(bare);
  new MutationObserver(strip).observe(document, { subtree: true, childList: true });
  strip();
})();
