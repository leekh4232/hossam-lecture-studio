// Put first in every HTML page the app serves (html.rs) and in every page of
// a Slidev server it starts (slidev-hook.cjs). Tells the tab's page
// (src/html/entry.ts) where the page scrolled and how big it is, so the pen's
// lines follow it, the slide a deck shows, a right click on the page and a
// file dragged over it; hands it the app's keys; takes its wheel while the
// pen is on, and 이전 쪽 / 다음 쪽 for a deck. By postMessage only: the page has
// nothing of the app.
(() => {
  if (parent === window) return;
  const up = (message) => parent.postMessage({ hv: true, ...message }, '*');
  const keyOf = (e) => ({ code: e.code, key: e.key, altKey: e.altKey, ctrlKey: e.ctrlKey, metaKey: e.metaKey, shiftKey: e.shiftKey });
  const mac = navigator.userAgent.includes('Macintosh');
  /** A Slidev deck: a page its server sends (slidev-hook.cjs), or one Slidev built (its meta tag). */
  const slides = () => window.__hvSlides === true || !!document.querySelector('meta[property="slidev:version"]');
  let at = '';
  const scrolled = () => {
    const page = document.scrollingElement || document.documentElement;
    const now = { kind: 'scroll', x: scrollX, y: scrollY, w: page.scrollWidth, h: page.scrollHeight };
    const said = JSON.stringify(now);
    if (said !== at) up(now);
    at = said;
  };
  addEventListener('scroll', scrolled, { passive: true });
  addEventListener('resize', scrolled);
  addEventListener('load', scrolled);
  addEventListener('DOMContentLoaded', () => new ResizeObserver(scrolled).observe(document.documentElement));

  /** Where a deck shows its slide, in the page's pixels, and the slide's own size, as the pen's lines are kept by slide (DESIGN 「Slidev 판서 모으기」). */
  const slideBox = () => {
    const el = slides() && document.getElementById('slide-content');
    if (!el) return null;
    const r = el.getBoundingClientRect();
    return { box: [r.left + scrollX, r.top + scrollY, r.width, r.height], size: [el.offsetWidth, el.offsetHeight] };
  };

  // The slide shown: the number in Slidev's route, /3 or #/3, also
  // /presenter/3; ?clicks= steps through the same slide.
  let slide;
  const route = () => {
    if (!slides()) return;
    const where = location.hash.startsWith('#/') ? location.hash.slice(1) : location.pathname;
    const n = /\/(\d+)\/?$/.exec(where.split('?')[0])?.[1] ?? null;
    if (n === slide) return;
    slide = n;
    up({ kind: 'slide', n: n === null ? null : Number(n), total: window.__slidev__?.nav?.total ?? null, box: slideBox() });
  };
  for (const name of ['pushState', 'replaceState']) {
    const was = history[name];
    history[name] = function (...args) {
      const result = was.apply(this, args);
      route();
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

  addEventListener('message', (e) => {
    // a turn asked by another page than the tab's is not taken; the check reads that it came
    if (e.source !== parent && e.data?.hv === 'go') up({ kind: 'went', how: 'refused', href: e.source === top ? 'from the window' : 'from another page' });
    if (e.source !== parent) return;
    if (e.data?.hv === 'wheel') scrollBy(e.data.x, e.data.y);
    else if (e.data?.hv === 'go') {
      // what went wrong turning, said to the tab's page, which the check reads
      try {
        go(e.data.next === true, e.data.to);
      } catch (error) {
        up({ kind: 'went', how: 'error', href: `${error?.name}: ${error?.message}` });
      }
    }
    else if (e.data?.hv === 'read') up({ kind: 'read', id: e.data.id, ...read() });
  });
  up({ kind: 'hello', ipc: typeof window.__TAURI_INTERNALS__ !== 'undefined' || typeof window.__TAURI__ !== 'undefined' });
})();
