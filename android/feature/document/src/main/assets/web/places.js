// PC판의 `desktop/src-tauri/src/places.js`을 그대로 옮김(AGPL-3.0, Copyright (c) 2026 이광호). 두 판이 같은 자리를 찾아야 하므로 함께 고침
// Finds what the AI draws on in a page's DOM (src/ink/drawing.ts): a text as
// the page shows it, by which one of its places, or a picture; and where that
// is now, line by line. One file for the md viewer, which imports it
// (src/md/entry.ts), and for the pages of the HTML viewer, which get it in
// front of html-bridge.js (html.rs, slidev.rs). A rectangle is left, top,
// right and bottom, in the pixels of the window it is asked in.
(() => {
  /** What holds no text a reader sees. */
  const SKIPPED = 'script, style, noscript, template, textarea, select, title, [hidden]';
  /** What a word runs on through; the text of any other element stands apart from what is beside it. */
  const INLINE = /^(inline|contents|ruby.*)$/;
  /** A formula of an md (docs/MATH.md): its text is the one written, not the letters it is drawn with. */
  const FORMULA = '.hv-math';
  /** The smallest drawing (svg) taken as a picture, not an icon, in the page's own pixels. */
  const PICTURE = [60, 20];
  /** The first letter that can be one with the letter before it. */
  const FIRST_JOINING = '\u0300';
  /** Letters given before and after a text, to tell its places apart. */
  const AROUND = 20;
  /** How soon what is not there is looked for again, in milliseconds. */
  const AGAIN = 500;

  /** Whether `el` shows: also not a part of a slide that a click has yet to bring. */
  const seen = (el) => {
    while (el && getComputedStyle(el).display === 'contents') el = el.parentElement;
    if (!el) return false;
    return el.checkVisibility ? el.checkVisibility({ opacityProperty: true, visibilityProperty: true }) : el.getClientRects().length > 0;
  };

  /**
   * The text `root` shows with each run of spaces as one, a space between
   * blocks, and where each letter is. A letter written apart, as its jamo or
   * with its accent after it, is the one letter it shows as.
   */
  const flatten = (root) => {
    const letters = [];
    const at = [];
    const space = () => {
      if (letters.length && letters.at(-1) !== ' ') {
        letters.push(' ');
        at.push(null);
      }
    };
    const letter = (c, node, i) => {
      const last = at.at(-1);
      const joined = c >= FIRST_JOINING && last?.[0] === node ? (letters.at(-1) + c).normalize() : '';
      if (joined.length === 1) {
        letters[letters.length - 1] = joined;
        last[2] = i + 1;
      } else {
        for (const part of c.normalize()) {
          letters.push(part);
          at.push([node, i, i + 1]);
        }
      }
    };
    const blocks = new Map();
    const blockOf = (el) => {
      if (!blocks.has(el)) blocks.set(el, el !== root && el.parentElement && INLINE.test(getComputedStyle(el).display) ? blockOf(el.parentElement) : el);
      return blocks.get(el);
    };
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, (node) => {
      if (node.nodeType === Node.TEXT_NODE) return NodeFilter.FILTER_ACCEPT;
      if (node.matches(SKIPPED) || node.parentElement?.matches(FORMULA)) return NodeFilter.FILTER_REJECT;
      return node.localName === 'br' || node.matches(FORMULA) ? NodeFilter.FILTER_ACCEPT : NodeFilter.FILTER_SKIP;
    });
    let block = null;
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const data = node.data ?? node.dataset.written ?? '';
      if (!data.trim()) {
        space();
        continue;
      }
      if (!seen(node.parentElement)) continue;
      const own = blockOf(node.nodeType === Node.TEXT_NODE ? node.parentElement : node);
      if (own !== block) space();
      block = own;
      for (let i = 0; i < data.length; i++) {
        const c = data[i];
        if (/\s/.test(c)) space();
        else if (!/[\u200b\u00ad]/.test(c)) letter(c, node, i);
      }
    }
    return { text: letters.join(''), at };
  };

  /** The text of `root` as flatten() has it, one for all that is looked for in the same turn. */
  let flat = null;
  const textOf = (root) => {
    if (flat?.root !== root) {
      flat = { root, ...flatten(root) };
      setTimeout(() => (flat = null));
    }
    return flat;
  };

  /** A range for each text node the letters at `places` run over. */
  const rangesOf = (places) => {
    const ranges = [];
    for (const place of places) {
      if (!place) continue;
      const [node, start, end] = place;
      let range = ranges.at(-1);
      if (node.nodeType !== Node.TEXT_NODE) {
        // a formula is one whole, whichever of its letters is sought
        if (range?.formula === node) continue;
        range = document.createRange();
        range.selectNode(node);
        range.formula = node;
        ranges.push(range);
        continue;
      }
      if (range?.startContainer !== node) {
        range = document.createRange();
        range.setStart(node, start);
        ranges.push(range);
      }
      range.setEnd(node, end);
    }
    return ranges;
  };

  /** Every place of `text` in `root`, in order, each as a range for each text node it runs over. */
  const texts = (root, text) => {
    const wanted = text.normalize().replace(/[\u200b\u00ad]/g, '').replace(/\s+/g, ' ').trim();
    if (!wanted) return [];
    const all = textOf(root);
    const found = [];
    for (let i = all.text.indexOf(wanted); i >= 0; i = all.text.indexOf(wanted, i + wanted.length)) {
      const end = i + wanted.length;
      const ranges = rangesOf(all.at.slice(i, end));
      found.push({ around: `${all.text.slice(Math.max(0, i - AROUND), i)}[${wanted}]${all.text.slice(end, end + AROUND)}`, ranges });
    }
    return found;
  };

  /** Every picture of `root`, in order; its own pixels are `scale` of the window's. */
  const pictures = (root, scale) =>
    [...root.querySelectorAll('img, canvas, video, svg, .mermaid')].flatMap((el) => {
      // Slidev draws a Mermaid out of the page's reach, in a shadow root; others leave its svg in the page
      if (el.matches('.mermaid') && !el.shadowRoot) return [];
      // Slidev's own layer of lines, over its slides
      if (el.localName === 'svg' && el.parentElement?.closest('#slide-content') && !el.closest('.slidev-page')) return [];
      if (!seen(el)) return [];
      const { width, height } = el.getBoundingClientRect();
      const size = [width / scale, height / scale];
      if (el.localName === 'svg' && (el.parentElement?.closest('svg, .katex, mjx-container') || size[0] < PICTURE[0] || size[1] < PICTURE[1])) return [];
      return [{ around: `${el.getAttribute('alt') || (el.shadowRoot ? 'mermaid' : el.localName)} ${size.map(Math.round).join('×')}`, el }];
    });

  const elementOf = (range) => range.formula ?? range.startContainer.parentElement;
  /** The boxes of what `range` holds: of a formula, those of its parts as drawn, within what it shows when it is scrolled in itself. */
  const boxesOf = (range) => {
    if (!range.formula) return [...range.getClientRects()];
    const all = [...range.formula.querySelectorAll('.katex-html > .katex-base')].map((part) => part.getBoundingClientRect());
    if (!range.formula.matches('.hv-wide')) return all;
    const { left, right } = range.formula.getBoundingClientRect();
    return all.map((box) => new DOMRect(Math.max(box.left, left), box.top, Math.max(0, Math.min(box.right, right) - Math.max(box.left, left)), box.height));
  };

  /** The boxes of `ranges`, those side by side on a line as one. */
  const lines = (ranges) => {
    const found = [];
    for (const { left, top, right, bottom, width, height } of ranges.flatMap(boxesOf)) {
      if (!width || !height) continue;
      const last = found.at(-1);
      const level = last && Math.min(last[3], bottom) - Math.max(last[1], top) > Math.min(last[3] - last[1], height) / 2;
      const near = last && left - last[2] < height * 1.5 && last[0] - right < height * 1.5;
      if (level && near) found[found.length - 1] = [Math.min(last[0], left), Math.min(last[1], top), Math.max(last[2], right), Math.max(last[3], bottom)];
      else found.push([left, top, right, bottom]);
    }
    return found;
  };

  const rectsOf = ({ ranges, el }) => {
    if (ranges) return seen(elementOf(ranges[0])) ? lines(ranges) : [];
    const { left, top, right, bottom, width } = el.getBoundingClientRect();
    return width ? [[left, top, right, bottom]] : [];
  };

  /** The words of `root`, each with where its letters are: a formula is one word, spaces and all. */
  const wordsOf = (root) => {
    const { text, at } = flatten(root);
    const found = [];
    for (const { 0: word, index } of text.matchAll(/\S+/g)) {
      const places = at.slice(index, index + word.length);
      const last = found.at(-1);
      const [node] = places[0];
      if (node.nodeType !== Node.TEXT_NODE && last?.places.at(-1)[0] === node) {
        last.word += ` ${word}`;
        last.places.push(...places);
      } else found.push({ word, places });
    }
    return found;
  };

  /** The places of the text `sought.text` in `root`; with none, `root` itself when it is sought whole, else its pictures. */
  const find = (root, sought, scale) => {
    if (sought.text !== undefined) return texts(root, sought.text);
    return sought.whole ? [{ around: '', el: root }] : pictures(root, scale);
  };

  globalThis.__hvPlaces = {
    /** The places sought in `root`: what is around each, and whether it is within `view` now. */
    list: (root, sought, scale, view) =>
      find(root, sought, scale).map((place) => ({
        around: place.around,
        shown: rectsOf(place).some(([left, top, right, bottom]) => right > view[0] && bottom > view[1] && left < view[2] && top < view[3]),
      })),

    /** The places sought in `root` as they are now, with their boxes and an element each is in. */
    boxes: (root, sought, scale) => {
      flat = null;
      return find(root, sought, scale).map((place) => ({ around: place.around, rects: rectsOf(place), element: place.el ?? elementOf(place.ranges[0]) }));
    },

    /** The words `root` shows of its text within `view`, in the order they are read, with their boxes. */
    words: (root, view) =>
      wordsOf(root).flatMap(({ word, places }) => {
        const rects = lines(rangesOf(places));
        return rects.some(([left, top, right, bottom]) => right > view[0] && bottom > view[1] && left < view[2] && top < view[3]) ? [[word, rects]] : [];
      }),

    /**
     * The words of `root` a part of which does not show, past `view` or past a
     * box they are in that hides it; only past the sides when `flows`, as what
     * is above and below is scrolled to.
     */
    cut: (root, view, flows) => {
      const boxes = new Map();
      /** What the text of `el` shows within; null where all is hidden on purpose, as what only a screen reader reads is. */
      const boxOf = (el) => {
        if (!el || el === document.body) return view;
        if (boxes.has(el)) return boxes.get(el);
        const { position, overflowX, overflowY } = getComputedStyle(el);
        const outer = position === 'fixed' ? view : boxOf(position === 'absolute' && el.offsetParent ? el.offsetParent : el.parentElement);
        let box = outer;
        if (outer && overflowX !== 'visible' && !INLINE.test(getComputedStyle(el).display)) {
          const { left, top, right, bottom, width, height } = el.getBoundingClientRect();
          box = width <= 2 || height <= 2 ? null : [Math.max(outer[0], left), overflowY === 'visible' ? outer[1] : Math.max(outer[1], top), Math.min(outer[2], right), overflowY === 'visible' ? outer[3] : Math.min(outer[3], bottom)];
        }
        boxes.set(el, box);
        return box;
      };
      const part = (from, to, least, most) => Math.max(0, Math.min(to, most) - Math.max(from, least)) / (to - from);
      return wordsOf(root).flatMap(({ word, places }) => {
        const box = boxOf(places[0][0].parentElement);
        if (!box) return [];
        // its boxes are only of what it shows
        const wide = places.some(([node]) => node.nodeType !== Node.TEXT_NODE && node.matches('.hv-wide'));
        const hidden = lines(rangesOf(places)).some(([left, top, right, bottom]) => {
          if (flows && (bottom <= view[1] || top >= view[3])) return false;
          return wide || part(left, right, box[0], box[2]) < 0.8 || (!flows && part(top, bottom, box[1], box[3]) < 0.6);
        });
        return hidden ? [word] : [];
      });
    },

    /** Follows the `sought.nth` of those places, found again when the page made its text anew. */
    hold: (root, sought, scale) => {
      let place = null;
      let looked = -Infinity;
      const there = () => (place?.ranges ? place.ranges.every((range) => !range.collapsed && range.startContainer.isConnected) : place?.el.isConnected);
      return {
        /** Its boxes now, one a line, or null while it does not show. */
        rects() {
          if (!there()) {
            if (performance.now() - looked < AGAIN) return null;
            looked = performance.now();
            place = find(root(), sought, scale())[sought.nth - 1] ?? null;
            if (!place) return null;
          }
          const rects = rectsOf(place);
          return rects.length ? rects : null;
        },
        /** The element it is in. */
        element: () => place?.el ?? (place && elementOf(place.ranges[0])) ?? null,
      };
    },
  };
})();
