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
  const script = document.currentScript?.text;
  const up = (message) => parent.postMessage({ hv: true, ...message }, '*');
  const keyOf = (e) => ({ code: e.code, key: e.key, altKey: e.altKey, ctrlKey: e.ctrlKey, metaKey: e.metaKey, shiftKey: e.shiftKey });
  const mac = navigator.userAgent.includes('Macintosh');
  /** A page written in its frame (srcdoc), which has this script from the page that has it (below): no deck, also in one. */
  const isWritten = location.protocol === 'about:';
  /** A link, also a part of a picture (area) and one in a drawing (svg), whose `href` property is no text. */
  const LINK = 'a[*|href], area[href]';
  /** What an event is of, also in a shadow tree. */
  const targetOf = (e) => e.composedPath()[0];
  const linkOf = (e) => e.composedPath().find((el) => el.matches?.(LINK));
  /** Whether `el` is of a field or an editor, also of a page that is one (designMode). */
  const isWriting = (el) => el.isContentEditable || !!el.closest?.('input, textarea, select, [contenteditable]');
  /** The body of `doc`, which `document.body` is not in a page with a frame named body. */
  const { get } = Object.getOwnPropertyDescriptor(Document.prototype, 'body');
  const bodyOf = (doc) => get.call(doc);
  /** A Slidev deck: a page its server sends (slidev-hook.cjs), or one Slidev built (its meta tag). */
  const slides = () => !isWritten && (window.__hvSlides === true || !!document.querySelector('meta[property="slidev:version"]'));
  // What scrolls the page's text: the page itself, or where it stands still,
  // the box in it that all but fills the window (a report with a side of its
  // own). As the Android app has it (feature/document html-bridge.js).
  const whole = () => document.scrollingElement || document.documentElement;
  const isLong = () => whole().scrollHeight > innerHeight * 1.1;
  const isHeld = () => [document.documentElement, bodyOf(document)].some((el) => el && /hidden|clip/.test(getComputedStyle(el).overflowY));
  // the overflow of the body is the window's, unless the html has its own
  const fills = (el) =>
    el !== document.documentElement &&
    (el !== bodyOf(document) || getComputedStyle(document.documentElement).overflowY !== 'visible') &&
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
      const target = document.activeElement || bodyOf(document);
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
    if (isWriting(targetOf(e))) return;
    up({ kind: 'key', ...keyOf(e) });
  });

  // A right click shows the app's tool panel, as on a PDF's pages, but on a
  // link, a field or text picked, which keep the web view's menu. A deck's
  // own menu gives way to it; another page's own (one that took the event) stays.
  const menu = (e) => {
    const el = targetOf(e);
    if (linkOf(e) || isWriting(el) || String(getSelection()).trim()) return;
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
  // an iframe, a frameset), and one that asks for a window opens in place. One
  // to a file the web view shows as bytes, or that the app opens itself (PDF,
  // md, notebook), goes to the app, which opens it or tells why not.
  /** The files that show in place of the page, of those html.rs `kind_of` knows. */
  const SHOWN = /\.(html|htm|css|js|mjs|json|map|svg|png|jpg|jpeg|gif|webp|avif|ico|mp4|webm|mp3|wav|ogg|txt|csv|tsv|log|xml|xhtml|yaml|yml|toml|ini|py|java|kt|c|h|cpp|hpp|cs|go|rs|rb|php|swift|r|ts|tsx|jsx|vue|scss|sql|sh|bat|ps1)$/i;
  /** Whether a page is one of the document's own: the tab's, over it, and a frame of another site are of another origin. */
  const isOurs = (page) => {
    try {
      return !!page.document;
    } catch {
      return false;
    }
  };
  /** Where the page is of: one written in its frame (srcdoc) is of the page that has it. */
  const home = isWritten ? new URL(document.baseURI) : location;
  const isOwn = (url) => url?.protocol === home.protocol && url.host === home.host;
  /** Whether the app serves the page from the document's folder (html.rs), not a Slidev server. */
  const isServed = home.protocol === 'hvdoc:' || home.host.startsWith('hvdoc.');
  /** Whether `url` is of a file, by its name, that does not show in place of the page. */
  const isForApp = ({ pathname }) => isServed && /\.[^./]+$/.test(pathname) && !SHOWN.test(pathname);
  /** Whether `url` is of a folder with no page of its own: a file asked for on this computer, so at once. */
  const isBareFolder = ({ pathname, href }) => {
    if (!isServed || slides() || !pathname.endsWith('/')) return false;
    const ask = new XMLHttpRequest();
    ask.open('GET', href, false);
    ask.send();
    return ask.status === 404;
  };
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
  const urlOf = (href) => {
    try {
      return new URL(href, document.baseURI);
    } catch {
      return null;
    }
  };
  addEventListener('click', (e) => {
    const a = linkOf(e);
    if (!a || e.defaultPrevented || a.isContentEditable || a.hasAttribute('download')) return;
    const url = urlOf(a.getAttribute('href') ?? a.getAttribute('xlink:href'));
    if (!url) return;
    const { href } = url;
    const named = a.getAttribute('target') ?? document.querySelector('base[target]')?.getAttribute('target') ?? '';
    const name = named.startsWith('_') ? named.toLowerCase() : named;
    const own = isOwn(url);
    if (own && (isForApp(url) || isBareFolder(url))) {
      e.preventDefault();
      return up({ kind: 'file', href });
    }
    if (own ? !name || name === '_self' || frameIn(window, name) : !/^(https?|mailto):$/.test(url.protocol)) return;
    e.preventDefault();
    if (!own) return up({ kind: 'link', href });
    const page = outermost();
    if (page === window) return location.assign(href);
    // the sandbox lets a frame move those in it alone: the page that has both frames does it
    const open = { hv: 'open', name, href };
    if (name === '_top' || frameIn(page, name)) page.postMessage(open, '*');
    else if (name === '_parent') parent.postMessage(open, '*');
    else location.assign(href);
  });

  // The app serves no page written in its frame (srcdoc), so the page that has
  // it gives it this script.
  const given = new WeakSet();
  const give = (frame) => {
    const page = frame.contentWindow;
    if (!script || !page || !isOurs(page) || page.location.protocol !== 'about:' || given.has(page.document)) return;
    given.add(page.document);
    const el = Object.assign(page.document.createElement('script'), { text: script });
    page.document.documentElement?.append(el);
    el.remove();
  };
  document.addEventListener('load', (e) => e.target.localName === 'iframe' && give(e.target), true);
  // those there before a page written in its frame got the script itself
  document.querySelectorAll('iframe').forEach(give);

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

  /** Where the frame `el` has its page, and how much larger it shows it, as on a slide. */
  const insideOf = (el) => {
    const r = el.getBoundingClientRect();
    const size = r.width / el.offsetWidth || 1;
    return { x: r.left + el.clientLeft * size, y: r.top + el.clientTop * size, size, w: r.width, h: r.height };
  };
  /** The page, then those of the document in its frames and theirs, but in a frame that takes no room: where each is in this one, and the box it shows in. */
  function* pagesOf(page = window, at = { x: 0, y: 0, size: 1 }, box = [0, 0, innerWidth, innerHeight]) {
    yield { page, at, box };
    for (let i = 0; i < page.length; i++) {
      if (!isOurs(page[i])) continue;
      const { x, y, size, w, h } = insideOf(page[i].frameElement);
      if (!w || !h) continue;
      const inner = { x: at.x + x * at.size, y: at.y + y * at.size, size: at.size * size };
      yield* pagesOf(page[i], inner, cut([inner.x, inner.y, inner.x + w * at.size, inner.y + h * at.size], box));
    }
  }
  const cut = ([x0, y0, x1, y1], [left, top, right, bottom]) => [Math.max(x0, left), Math.max(y0, top), Math.min(x1, right), Math.min(y1, bottom)];
  /** Whether a page is still coming in, or its frame has yet to get it: an empty one is there before it. One put off until it is scrolled to is not waited for. */
  const isComing = (page) => {
    const { readyState } = page.document;
    if (page === window) return readyState === 'loading';
    const el = page.frameElement;
    // one with no page to get (src="", "#", a file) stays empty: not waited for once the page that has it is there
    if (page.location.protocol === 'about:' && el.ownerDocument.readyState === 'complete') return false;
    if (readyState === 'loading') return true;
    return page.location.href === 'about:blank' && el.loading !== 'lazy' && !!(el.srcdoc || (el.src && el.src !== 'about:blank'));
  };
  const isLoading = () => {
    for (const { page } of pagesOf()) if (isComing(page)) return true;
    return false;
  };

  /** The kinds of a file, not of a text, whose bytes the web view may show as one (a PDF in a frame). */
  const BYTES = /^application\/(?!.*(xml|json|javascript))/;

  // What the app's MCP reads (src/shell/mcp.ts): the text on screen, line by
  // line as the page lays it out, the text selected, all of it, and where the
  // pictures on screen are, cut to it, of which the app reads the text. The
  // pages in frames come after the page that has them; the AI draws on this
  // page alone (below).
  const read = () => {
    const lines = [];
    const all = [];
    const pictures = [];
    let selected = '';
    for (const { page, at, box } of pagesOf()) {
      const doc = page.document;
      if (BYTES.test(doc.contentType)) continue;
      const placed = (r) => [at.x + r.left * at.size, at.y + r.top * at.size, at.x + r.right * at.size, at.y + r.bottom * at.size];
      const body = bodyOf(doc);
      const root = body || doc.documentElement;
      const walker = root && doc.createTreeWalker(root, NodeFilter.SHOW_TEXT);
      let last = null;
      for (let node = walker?.nextNode(); node; node = walker.nextNode()) {
        const text = node.textContent.replace(/\s+/g, ' ').trim();
        const rect = text && node.parentElement?.getBoundingClientRect();
        if (!rect || rect.width === 0) continue;
        const [, y0, , y1] = placed(rect);
        if (y1 <= box[1] || y0 >= box[3]) continue;
        if (node.parentElement === last) lines[lines.length - 1] += ' ' + text;
        else lines.push(text);
        last = node.parentElement;
      }
      for (const img of doc.images) {
        const [x0, y0, x1, y1] = cut(placed(img.getBoundingClientRect()), box);
        if (x1 > x0 && y1 > y0) pictures.push([x0, y0, x1 - x0, y1 - y0]);
      }
      selected ||= String(page.getSelection() ?? '');
      all.push(body?.innerText ?? '');
    }
    return { shown: lines.join('\n'), selected, all: all.filter((text) => text.trim()).join('\n\n'), title: document.title, box: slideBox(), pictures };
  };

  // Asked as the page still comes in, it answers once all of it is there, or
  // after LOAD_WAIT with what there is: one slow script holds up no text. A
  // page whose script writes its text (a built deck) has none as it comes in:
  // looked at again for up to EMPTY_WAIT, and no longer than that from its
  // first question, so a page of pictures alone is waited for only once.
  const LOAD_WAIT = 1500;
  const EMPTY_WAIT = 2000;
  let emptyUntil = 0;
  /** Whether what was read has the text looked for: of a deck its slide's, as its buttons are there first. */
  const hasText = ({ all }) => !!(slides() ? slideEl()?.innerText.trim() : all);
  const answerRead = (id, asked = performance.now()) => {
    const again = () => setTimeout(answerRead, 100, id, asked);
    const now = performance.now();
    const loading = isLoading();
    if (loading && now < asked + LOAD_WAIT) return again();
    const said = read();
    if (!loading) emptyUntil ||= now + EMPTY_WAIT;
    if (!loading && !hasText(said) && now < Math.min(emptyUntil, asked + EMPTY_WAIT)) return again();
    up({ kind: 'read', id, ...said, loading });
  };

  // What the AI draws on (src/ink/drawing.ts): the places of a text or the
  // pictures, in a deck those of its slide; and those it drew on, by the ids
  // the tab's page gave them, told again whenever one moved.
  const drawnOn = () => slideEl() || bodyOf(document);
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

  /** What the tab's page and the frames ask of a page. */
  const ASKED = ['open', 'wheel', 'go', 'read', 'seek', 'watch', 'hold', 'drop', 'reveal'];
  addEventListener('message', (e) => {
    // what is said for the app is not for the page's own scripts
    if (e.data?.hv === true || ASKED.includes(e.data?.hv)) e.stopImmediatePropagation();
    // a turn asked by another page than the tab's is not taken; the check reads that it came
    if (e.source !== parent && e.data?.hv === 'go') up({ kind: 'went', how: 'refused', href: e.source === top ? 'from the window' : 'from another page' });
    if (e.source !== parent) {
      if (!isOurs(e.source)) return;
      // what a frame in this page asks of the page, or of the tab's page, which hears this one only
      if (e.data?.hv === 'open' && isOwn(urlOf(e.data.href))) (frameIn(window, e.data.name) ?? window).location.assign(e.data.href);
      else if (e.data?.hv === true && ['link', 'file', 'key', 'drag'].includes(e.data.kind)) up(e.data);
      else if (e.data?.hv === true && e.data.kind === 'menu') {
        const { x, y, size } = insideOf(e.source.frameElement);
        up({ ...e.data, x: x + e.data.x * size, y: y + e.data.y * size });
      }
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
    else if (e.data?.hv === 'read') answerRead(e.data.id);
    else if (e.data?.hv === 'seek') up({ kind: 'sought', id: e.data.id, places: places.list(drawnOn(), e.data.sought, scale(), [0, 0, innerWidth, innerHeight]) });
    else if (e.data?.hv === 'watch') watch(e.data.on);
    else if (e.data?.hv === 'hold') hold(e.data);
    else if (e.data?.hv === 'drop') followed.delete(e.data.id);
    else if (e.data?.hv === 'reveal') reveal(e.data);
  });
  up({ kind: 'hello', ipc: typeof window.__TAURI_INTERNALS__ !== 'undefined' || typeof window.__TAURI__ !== 'undefined' });
})();
