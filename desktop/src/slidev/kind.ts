// Which Markdown is a Slidev deck (DESIGN 「Slidev」 md 원본): one whose front
// matter has a key only Slidev uses. A plain Markdown with --- rules is not
// taken for one; the md view's 「Slidev로 보기」 shows a deck either way only
// when this says so, and the app remembers the choice for the document.
const SLIDEV_KEYS = /^(theme|layout|drawings|transition|highlighter|colorSchema|aspectRatio|canvasWidth|routerMode|mdc|presenter|download|exportFilename|fonts|addons|seoMeta|class|background|hideInToc)\s*:/m;

export function looksSlidev(text: string): boolean {
  const front = /^\uFEFF?---\r?\n([\s\S]*?)\r?\n---\s*(\r?\n|$)/.exec(text);
  return !!front && SLIDEV_KEYS.test(front[1]);
}
