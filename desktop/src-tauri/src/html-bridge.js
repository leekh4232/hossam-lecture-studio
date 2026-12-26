// Put first in every HTML page the app serves (html.rs) and in every page of
// a Slidev server it starts (slidev-hook.cjs). Tells the tab's page
// (src/html/entry.ts) where the page scrolled and how big it is, so the pen's
// lines follow it, the slide a deck shows, a right click on the page and a
// file dragged over it; hands it the app's keys; takes its wheel while the
// pen is on, and 이전 쪽 / 다음 쪽 for a deck; and finds and follows what the AI
// draws on (places.js, put in front of this one). By postMessage only: the
// page has nothing of the app.
(() => {
  const places = window.__hvPlaces;
  delete window.__hvPlaces;
  if (parent === window) return;
  const up = (message) => parent.postMessage({ hv: true, ...message }, '*');
  const keyOf = (e) => ({ code: e.code, key: e.key, altKey: e.altKey, ctrlKey: e.ctrlKey, metaKey: e.metaKey, shiftKey: e.shiftKey });
  const mac = navigator.userAgent.includes('Macintosh');
  /** A Slidev deck: a page its server sends (slidev-hook.cjs), or one Slidev built (its meta tag). */
  const slides = () => window.__hvSlides === true || !!document.querySelector('meta[property="slidev:version"]');
  // What scrolls the page's text: the page itself, or where it stands still,
  // the box in it that all but fills the window (a report with a side of its
  // own). As the Android app has it (feature/document html-bridge.js).
  const whole = () => document.scrollingElement || document.documentElement;
  const isLong = () => whole().scrollHeight > innerHeight * 1.1;
  const isHeld = () => [document.documentElement, document.body].some((el) => el && /hidden|clip/.test(getComputedStyle(el).overflowY));
  // the overflow of the body is the window's, unless the html has its own
  const fills = (el) =>
    el !== document.documentElement &&
    (el !== document.body || getComputedStyle(document.documentElement).overflowY !== 'visible') &&
    el.scrollHeight > el.clientHeight &&
    el.clientHeight > innerHeight / 2 &&
    el.clientWidth > innerWidth / 2 &&
    /auto|scroll/.test(getComputedStyle(el).overflowY);
  const floats = (el) => {
    for (; el; el = el.parentElement) if (getComputedStyle(el).position === 'fixed') return true;
    return false;
  };
  let inner = null;
  /** The path of the page that itself scrolled. */
  let moved = null;
  const scroller = () => {
    if (slides()) return whole();
    if (isLong() && !isHeld()) {
      moved = location.pathname;
      return whole();
    }
    if (!inner?.isConnected || !fills(inner)) {
      inner = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
      while (inner && !fills(inner)) inner = inner.parentElement;
    }
    return inner ?? whole();
  };
  /** A popup holds the long page behind it still: the lines are the page's, not the popup's. */
  const isCovered = () => !slides() && isHeld() && (moved === location.pathname || (isLong() && floats(scroller())));
  /** What the pen's lines and the AI's drawings go with, and how far it has scrolled, as last known while a popup holds the page where that cannot be told. */
  const drawnIn = () => (isCovered() ? whole() : scroller());
  let gone = [0, 0];
  const scrolledBy = () => {
    if (!isCovered() || isLong()) gone = [drawnIn().scrollLeft, drawnIn().scrollTop];
    return gone;
  };

  let at = '';
  const scrolled = () => {
    const page = drawnIn();
    const [x, y] = scrolledBy();
    const now = { kind: 'scroll', x, y, w: page.scrollWidth, h: page.scrollHeight };
    const said = JSON.stringify(now);
    if (said !== at) up(now);
    at = said;
  };
  // a box's scroll does not come up to the window
  addEventListener('scroll', scrolled, { passive: true, capture: true });
  addEventListener('resize', scrolled);
  addEventListener('load', scrolled);
  addEventListener('DOMContentLoaded', () => new ResizeObserver(scrolled).observe(document.documentElement));

  const slideEl = () => (slides() && document.getElementById('slide-content')) || null;
  /** Where a deck shows its slide, in the page's pixels, and the slide's own size, as the pen's lines are kept by slide (DESIGN 「Slidev 판서 모으기」). */
  const slideBox = () => {
    const el = slideEl();
    if (!el) return null;
    const r = el.getBoundingClientRect();
    return { box: [r.left + scrollX, r.top + scrollY, r.width, r.height], size: [el.offsetWidth, el.offsetHeight] };
  };

  // The slide shown: the number in Slidev's route, /3 or #/3, also
  // /presenter/3; ?clicks= steps through the same slide.
  let slide;
  /** Tells the slide and the click while a class is kept (watch below). */
  let told = null;
  const route = () => {
    if (!slides()) return;
    const hash = location.hash.startsWith('#/');
    const where = hash ? location.hash.slice(1) : location.pathname;
    const n = /\/(\d+)\/?$/.exec(where.split('?')[0])?.[1] ?? null;
    if (n === slide) return;
    slide = n;
    up({ kind: 'slide', n: n === null ? null : Number(n), hash, total: window.__slidev__?.nav?.total ?? null, box: slideBox() });
  };
  for (const name of ['pushState', 'replaceState']) {
    const was = history[name];
    history[name] = function (...args) {
      const result = was.apply(this, args);
      route();
      // once Slidev's own state follows its route: a timer alone tells it late in a window behind others
      queueMicrotask(() => told?.());
      return result;
    };
  }
  addEventListener('popstate', route);
  addEventListener('hashchange', route);
  addEventListener('load', route);

  /** 이전 쪽 / 다음 쪽 of a deck: Slidev's own, its own buttons, or its arrow keys; slide `to` by Slidev's own, which a built deck has not (the app's MCP). */
  // A built deck has no __slidev__ (Slidev sets it in its dev server only);
  // its 「Go to next slide」 button does the same; its keys are pressed and let go,
  // as Slidev's keys go by both. The page says which way it went (for the check).
  const go = (next, to) => {
    const nav = window.__slidev__?.nav;
    const button = document.querySelector(`button[title="${next ? 'Go to next slide' : 'Go to previous slide'}"]`);
    let how = 'keys';
    if (typeof to === 'number') {
      how = 'nav to';
      if (typeof nav?.go === 'function') nav.go(to);
    } else if (typeof nav?.next === 'function') {
      how = 'nav';
      next ? nav.next() : nav.prev();
    } else if (button) {
      how = 'button';
      button.click();
    } else {
      const key = next ? 'ArrowRight' : 'ArrowLeft';
      const target = document.activeElement || document.body;
      for (const type of ['keydown', 'keyup']) target.dispatchEvent(new KeyboardEvent(type, { key, code: key, bubbles: true, cancelable: true }));
    }
    // the route as it is once the deck went, whichever way it changed it
    setTimeout(() => {
      try {
        route();
        up({ kind: 'went', how, href: location.href });
      } catch (error) {
        up({ kind: 'went', how: `${how} error`, href: `${error?.name}: ${error?.message}` });
      }
    }, 300);
  };

  // The slide and the click shown, told while a class is kept (src/html/class.ts):
  // Slidev's own, which its app gives its slides, also in a built deck.
  let watching = 0;
  const watch = (on) => {
    clearInterval(watching);
    told = null;
    let said = '';
    const place = () => {
      const { provides } = document.getElementById('app')?.__vue_app__?._context ?? {};
      const nav = provides?.['$$slidev-context']?.nav;
      const now = { kind: 'place', page: nav?.currentSlideNo ?? null, click: Math.min(nav?.clicks ?? 0, nav?.clicksTotal ?? 0), box: slideBox() };
      if (JSON.stringify(now) !== said) up(now);
      said = JSON.stringify(now);
    };
    if (!on) return;
    told = place;
    watching = setInterval(place, 50);
    place();
  };

  // the app's own keys, before the page's: Alt+숫자 for the tabs, and on
  // Windows Ctrl+O, Ctrl+W, Ctrl+, and the broadcast's Ctrl+Shift+B and
  // Ctrl+Shift+H that the menu does not hear there
  addEventListener('keydown', (e) => {
    const tab = e.altKey && /^Digit[1-9]$/.test(e.code);
    const keys = e.shiftKey ? ['b', 'h'] : ['o', 'w', ','];
    const menu = !mac && e.ctrlKey && !e.altKey && keys.includes(e.key.toLowerCase());
    if (!tab && !menu) return;
    e.preventDefault();
    e.stopImmediatePropagation();
    up({ kind: 'key', ...keyOf(e) });
  }, true);
  // a key the page left alone: the pen's keys of 「단축키」
  addEventListener('keydown', (e) => {
    if (e.defaultPrevented || e.isComposing || e.altKey || e.ctrlKey || e.metaKey) return;
    if (e.target.closest?.('input, textarea, select, [contenteditable]')) return;
    up({ kind: 'key', ...keyOf(e) });
  });

  // A right click shows the app's tool panel, as on a PDF's pages, but on a
  // link, a field or text picked, which keep the web view's menu. A deck's
  // own menu gives way to it; another page's own (one that took the event) stays.
  const menu = (e) => {
    if (e.target.closest?.('a[href], input, textarea, select, [contenteditable]') || String(getSelection()).trim()) return;
    if (!slides() && e.defaultPrevented) return;
    e.preventDefault();
    if (slides()) e.stopImmediatePropagation();
    up({ kind: 'menu', x: e.clientX, y: e.clientY });
  };
  addEventListener('contextmenu', (e) => slides() && menu(e), true);
  addEventListener('contextmenu', (e) => !slides() && menu(e));

  // A link to the web goes to the browser, by the tab's page: the frame may
  // open no window, and has the document's page to keep. One to a page beside
  // it opens in the frame of the document it names (a table of contents with
  // an iframe, a frameset), and one that asks for a window opens in place.
  /** Whether a page is one of the document's own: the tab's, over it, and a frame of another site are of another origin. */
  const isOurs = (page) => {
    try {
      return !!page.document;
    } catch {
      return false;
    }
  };
  const isOwn = (url) => url.protocol === location.protocol && url.host === location.host;
  const outermost = () => {
    let page = window;
    while (page.parent !== page && isOurs(page.parent)) page = page.parent;
    return page;
  };
  /** The frame `name` in `page` or in one of its frames. */
  const frameIn = (page, name) => {
    for (let i = 0; i < page.length; i++) {
      try {
        const found = page[i].name === name ? page[i] : frameIn(page[i], name);
        if (found) return found;
      } catch {}
    }
    return null;
  };
  addEventListener('click', (e) => {
    const a = e.target.closest?.('a[href]');
    if (!a || e.defaultPrevented) return;
    const own = isOwn(a);
    if (own ? !a.target || a.target === '_self' || frameIn(window, a.target) : !/^(https?|mailto):$/.test(a.protocol)) return;
    e.preventDefault();
    if (!own) return up({ kind: 'link', href: a.href });
    const page = outermost();
    if (page === window) return location.assign(a.href);
    // the sandbox lets a frame move those in it alone: the page that has both frames does it
    const open = { hv: 'open', name: a.target, href: a.href };
    if (a.target === '_top' || frameIn(page, a.target)) page.postMessage(open, '*');
    else if (a.target === '_parent') parent.postMessage(open, '*');
    else location.assign(a.href);
  });

  // A file dragged from the system over the page (Windows, where the web view
  // has the drop): the page neither goes to it nor takes it, and the tab's page
  // lets the drag through to itself, which opens it as the app opens documents.
  const files = (e) => [...(e.dataTransfer?.types ?? [])].includes('Files');
  for (const type of ['dragenter', 'dragover', 'drop']) {
    addEventListener(type, (e) => {
      if (!files(e)) return;
      e.preventDefault();
      e.stopImmediatePropagation();
      if (type !== 'drop') up({ kind: 'drag' });
    }, true);
  }

  // What the app's MCP reads (src/shell/mcp.ts): the text on screen, line by
  // line as the page lays it out, the text selected, all of it, and where the
  // pictures on screen are, cut to it, of which the app reads the text.
  const read = () => {
    const lines = [];
    const walker = document.createTreeWalker(document.body || document.documentElement, NodeFilter.SHOW_TEXT);
    let last = null;
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const text = node.textContent.replace(/\s+/g, ' ').trim();
      const box = node.parentElement?.getBoundingClientRect();
      if (!text || !box || box.bottom <= 0 || box.top >= innerHeight || box.width === 0) continue;
      if (node.parentElement === last) lines[lines.length - 1] += ' ' + text;
      else lines.push(text);
      last = node.parentElement;
    }
    const pictures = [...document.images].flatMap((img) => {
      const r = img.getBoundingClientRect();
      const [left, top] = [Math.max(r.left, 0), Math.max(r.top, 0)];
      const [right, bottom] = [Math.min(r.right, innerWidth), Math.min(r.bottom, innerHeight)];
      return right > left && bottom > top ? [[left, top, right - left, bottom - top]] : [];
    });
    return { shown: lines.join('\n'), selected: String(getSelection()), all: document.body?.innerText ?? '', title: document.title, box: slideBox(), pictures };
  };

  // A page whose script writes its text (a built deck) has none as it comes in:
  // looked at again for up to EMPTY_WAIT from the first question, so a page
  // of pictures alone is waited for only once.
  const EMPTY_WAIT = 2000;
  let emptyUntil = 0;
  const answerRead = (id) => {
    const said = read();
    emptyUntil ||= performance.now() + EMPTY_WAIT;
    if (!said.all.trim() && performance.now() < emptyUntil) setTimeout(answerRead, 100, id);
    else up({ kind: 'read', id, ...said });
  };

  // What the AI draws on (src/ink/drawing.ts): the places of a text or the
  // pictures, in a deck those of its slide; and those it drew on, by the ids
  // the tab's page gave them, told again whenever one moved.
  const drawnOn = () => slideEl() || document.body;
  /** How much larger than its own size a deck shows its slide. */
  const scale = () => {
    const at = slideBox();
    return at ? at.box[2] / at.size[0] : 1;
  };
  const followed = new Map();
  let following = 0;
  const follow = () => {
    const moved = [];
    const [x, y] = scrolledBy();
    for (const [id, one] of followed) {
      const rects = one.held.rects()?.map(([x0, y0, x1, y1]) => [x0 + x, y0 + y, x1 + x, y1 + y]) ?? null;
      const said = JSON.stringify(rects);
      if (said !== one.said) moved.push({ id, rects });
      one.said = said;
    }
    if (moved.length) up({ kind: 'places', scale: scale(), moved });
    following = followed.size ? requestAnimationFrame(follow) : 0;
  };
  const hold = ({ id, sought }) => {
    followed.set(id, { held: places.hold(drawnOn, sought, scale), said: '' });
    // not by the frame to come: a window behind others has none, and the tab's page waits for this one
    cancelAnimationFrame(following);
    follow();
  };
  /** Scrolls to what the AI draws on when it does not show: from `from` to `to` pixels below its top. A deck's slide does not scroll. */
  const reveal = ({ id, from, to }) => {
    const held = followed.get(id)?.held;
    const top = () => held?.rects()?.[0][1];
    if (slides() || top() === undefined) return;
    const away = () => top() + from < 0 || top() + to > innerHeight;
    // what scrolls in the page first, then the page to the part drawn on
    if (away()) held.element()?.scrollIntoView({ block: 'center', behavior: 'instant' });
    if (away()) scroller().scrollBy({ top: top() + (from + to - innerHeight) / 2, behavior: 'instant' });
  };

  addEventListener('message', (e) => {
    // a turn asked by another page than the tab's is not taken; the check reads that it came
    if (e.source !== parent && e.data?.hv === 'go') up({ kind: 'went', how: 'refused', href: e.source === top ? 'from the window' : 'from another page' });
    if (e.source !== parent) {
      if (!isOurs(e.source)) return;
      // what a frame in this page asks of the page, or of the tab's page, which hears this one only; its places are not this page's
      if (e.data?.hv === 'open' && isOwn(new URL(e.data.href))) (frameIn(window, e.data.name) ?? window).location.assign(e.data.href);
      else if (e.data?.hv === true && ['link', 'key', 'drag'].includes(e.data.kind)) up(e.data);
      return;
    }
    if (e.data?.hv === 'wheel') scroller().scrollBy({ left: e.data.x, top: e.data.y, behavior: 'instant' });
    else if (e.data?.hv === 'go') {
      // what went wrong turning, said to the tab's page, which the check reads
      try {
        go(e.data.next === true, e.data.to);
      } catch (error) {
        up({ kind: 'went', how: 'error', href: `${error?.name}: ${error?.message}` });
      }
    }
    else if (e.data?.hv === 'read') {
      const answer = () => answerRead(e.data.id);
      // asked as the page still comes in: once all of it is there
      if (document.readyState === 'loading') addEventListener('DOMContentLoaded', answer, { once: true });
      else answer();
    }
    else if (e.data?.hv === 'seek') up({ kind: 'sought', id: e.data.id, places: places.list(drawnOn(), e.data.sought, scale(), [0, 0, innerWidth, innerHeight]) });
    else if (e.data?.hv === 'watch') watch(e.data.on);
    else if (e.data?.hv === 'hold') hold(e.data);
    else if (e.data?.hv === 'drop') followed.delete(e.data.id);
    else if (e.data?.hv === 'reveal') reveal(e.data);
  });
  up({ kind: 'hello', ipc: typeof window.__TAURI_INTERNALS__ !== 'undefined' || typeof window.__TAURI__ !== 'undefined' });
})();
