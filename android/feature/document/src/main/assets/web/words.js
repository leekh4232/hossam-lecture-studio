// 강의의 문서(stage.js가 보인 화면)에 보이는 낱말과 그 자리를 읽는 차례로 답함. 장면 편집에서 판서를 놓은 자리의 글을 정할 때만 씀.
// 낱말을 나누는 법은 places.js와 같아야 함: 같은 문단 안에서는 태그가 바뀌어도 한 낱말로 이어짐
(slides) => {
  const SKIPPED = 'script, style, noscript, template, textarea, select, title, [hidden]';
  // 수식 하나는 적은 글 그대로 한 낱말임(docs/MATH.md)
  const FORMULA = '.hv-math';
  const INLINE = /^(inline|contents|ruby.*)$/;
  const root = (slides && document.getElementById('slide-content')) || document.getElementById('v-doc') || document.body;
  const seen = (el) => {
    while (el && getComputedStyle(el).display === 'contents') el = el.parentElement;
    return !!el && el.checkVisibility({ opacityProperty: true, visibilityProperty: true });
  };
  const blockOf = (el) => (el !== root && el.parentElement && INLINE.test(getComputedStyle(el).display) ? blockOf(el.parentElement) : el);
  const { left, top } = slides ? root.getBoundingClientRect() : { left: 0, top: 0 };
  const [x, y] = [Math.ceil(left), Math.ceil(top)];

  const words = [];
  let word = null;
  let block = null;
  const add = (text, { left, top, right, bottom }) => {
    if (!word) words.push((word = { around: '', rects: [[left - x, top - y, right - x, bottom - y]] }));
    word.around += text;
    const [box] = word.rects;
    // 줄을 넘어간 낱말은 첫 줄의 자리만 셈
    if (top - y >= box[3]) return;
    word.rects = [[Math.min(box[0], left - x), Math.min(box[1], top - y), Math.max(box[2], right - x), Math.max(box[3], bottom - y)]];
  };
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, (node) => {
    if (node.nodeType === Node.TEXT_NODE) return NodeFilter.FILTER_ACCEPT;
    if (node.matches(SKIPPED) || node.parentElement?.matches(FORMULA)) return NodeFilter.FILTER_REJECT;
    return node.localName === 'br' || node.matches(FORMULA) ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_SKIP;
  });
  for (let node = walker.nextNode(); node; node = walker.nextNode()) {
    const formula = node.dataset?.written;
    if (!formula && !node.data?.trim()) {
      word = null;
      continue;
    }
    if (!seen(node.parentElement)) continue;
    const own = blockOf(formula ? node : node.parentElement);
    if (own !== block) word = null;
    block = own;
    if (formula) {
      const rects = [...node.querySelectorAll('.katex-html > .katex-base')].map((part) => part.getBoundingClientRect());
      if (rects[0]?.bottom >= 0 && rects[0].top <= innerHeight) rects.forEach((rect, i) => add(i ? '' : formula.replace(/\s+/g, ' '), rect));
      else word = null;
      continue;
    }
    for (const { 0: part, index } of node.data.matchAll(/\s+|[^\s]+/g)) {
      if (!part.trim()) {
        word = null;
        continue;
      }
      const range = document.createRange();
      range.setStart(node, index);
      range.setEnd(node, index + part.length);
      const [rect] = range.getClientRects();
      if (rect && rect.bottom >= 0 && rect.top <= innerHeight) add(part.replace(/[\u200b\u00ad]/g, ''), rect);
      else word = null;
    }
  }
  return JSON.stringify({ places: words });
}
