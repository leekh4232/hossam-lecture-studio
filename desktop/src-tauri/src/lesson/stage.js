// Put first in the hidden window that draws a lecture's document (stage.rs),
// after places.js: brings the document to the page, the click or the place a
// scene shows (docs/LESSON.md 「문서를 화면에 놓는 법」), waits until all of it
// is drawn, and says where the document is in the window and where the texts
// and pictures sought are. The app asks again and again (`look`), and each
// time moves this page on: a web view out of sight has no frames of its own
// and slow timers.
(() => {
  const places = window.__hvPlaces;
  delete window.__hvPlaces;
  if (window !== top || location.protocol === 'about:') return;
  /** The web addresses the page was kept from since the last answer. */
  const blocked = new Set();
  addEventListener('securitypolicyviolation', ({ blockedURI }) => /^(http|ws)s?:/.test(blockedURI) && blocked.add(blockedURI), true);
  /** How long nothing changes in a page that is all drawn, and how long one that never rests is waited for, in milliseconds. */
  const QUIET = 300;
  const RESTLESS = 5000;
  /** How long a page may take to load what it shows. */
  const LIMIT = 45_000;

  const now = () => performance.now();
  let frames = new Map();
  let last = 0;
  window.requestAnimationFrame = (then) => {
    frames.set(++last, then);
    return last;
  };
  window.cancelAnimationFrame = (id) => void frames.delete(id);

  let changed = now();
  const watch = new MutationObserver(() => (changed = now()));
  watch.observe(document, { subtree: true, childList: true, attributes: true, characterData: true });

  let asked = 0;
  let answer = null;
  let ticks = [];
  const tick = () => new Promise((resolve) => ticks.push(resolve));

  /** Nothing goes over slowly from one look to another, so that Slidev also lets the slide before go at once. */
  const still = Object.assign(document.createElement('style'), { textContent: '*,::before,::after{transition:none!important}' });

  /** One step on: a frame for the page, with what moves put at its end. */
  const move = () => {
    if (!still.isConnected) document.head?.append(still);
    const due = frames;
    frames = new Map();
    for (const then of due.values()) {
      try {
        then(now());
      } catch (error) {
        console.error(error);
      }
    }
    for (const animation of document.getAnimations()) {
      if (animation.playState === 'finished') continue;
      try {
        animation.finish();
      } catch {
        // one without an end
        animation.cancel();
      }
    }
    const waiting = ticks;
    ticks = [];
    for (const go of waiting) go();
  };

  const until = async (got, what) => {
    for (const end = now() + LIMIT; now() < end; await tick()) {
      const value = got();
      if (value) return value;
    }
    throw new Error(what);
  };

  const shows = (el) => el.checkVisibility?.() ?? true;
  /** Whether the md viewer could not read the picture `img` (src/md/lesson.ts), or never will, as it is no file. */
  const isLost = (img) => {
    if (!window.hvLost || !img.dataset.src || img.getAttribute('src')) return false;
    try {
      const url = new URL(img.dataset.src, new URLSearchParams(location.search).get('file'));
      return url.protocol !== 'file:' || window.hvLost.has(url.href);
    } catch {
      return true;
    }
  };
  /** The name of a picture as written, without the %s the viewer puts in it. */
  const nameOf = ({ dataset: { src } }) => {
    try {
      return decodeURIComponent(src);
    } catch {
      return src;
    }
  };
  /** The pictures that could not be read, by the names the document gives them, and whether each shows now. */
  const lostNow = () =>
    [...document.images].filter(isLost).map((img) => {
      const { top, bottom, left, right } = img.getBoundingClientRect();
      return { name: nameOf(img), seen: shows(img) && bottom >= 0 && top <= innerHeight && right >= 0 && left <= innerWidth };
    });
  /** What the page still loads, as the user is told; null for nothing. */
  const loading = () => {
    if (document.readyState !== 'complete') return '문서';
    // set once, as setting it is a change too
    for (const img of document.querySelectorAll('img[loading=lazy]')) img.loading = 'eager';
    if ([...document.images].some((img) => !img.complete || (!img.getAttribute('src') && img.dataset.src && !isLost(img)))) return '그림';
    if (document.fonts.status !== 'loaded') return '글꼴';
    if ([...document.querySelectorAll('.slidev-slide-loading')].some(shows) || [...document.querySelectorAll('.slidev-page')].filter(shows).length > 1) return '슬라이드';
    if ([...document.querySelectorAll('.mermaid')].some((el) => el.shadowRoot && shows(el) && !el.shadowRoot.querySelector('svg'))) return 'Mermaid 그림';
    return null;
  };
  /** Waits until all is loaded and nothing changes any more. */
  const drawn = async () => {
    const began = now();
    changed = began;
    for (;;) {
      await tick();
      const left = loading();
      if (left) {
        if (now() - began > LIMIT) throw new Error(`화면을 다 그리지 못했습니다: ${left}을(를) 읽는 중에 멈췄습니다`);
      } else if (now() - changed > QUIET || now() - began > RESTLESS) return;
    }
  };

  /** Slidev's own navigation: what its app gives its slides, as a built deck has no `__slidev__`. */
  const navOf = () => {
    const { provides } = document.getElementById('app')?.__vue_app__?._context ?? {};
    const nav = provides?.['$$slidev-context']?.nav;
    return typeof nav?.go === 'function' ? nav : null;
  };

  const goTo = async ({ page, click }) => {
    const nav = await until(navOf, 'Slidev 덱을 열지 못했습니다. 빌드한 덱이면 Slidev 판을 확인해 주세요');
    if (page > nav.total) throw new Error(`${page}쪽이 없습니다. 문서는 ${nav.total}쪽까지 있습니다`);
    // its clicks are known once the slide is there
    if (nav.currentSlideNo !== page) await nav.go(page);
    await until(() => nav.currentSlideNo === page && document.getElementById('slide-content'), `${page}쪽으로 가지 못했습니다`);
    await drawn();
    if (click > nav.clicksTotal) throw new Error(`${page}쪽의 클릭은 ${nav.clicksTotal}번까지 있습니다(click: ${click})`);
    if (nav.clicks !== click) {
      await nav.go(page, click);
      await drawn();
    }
  };

  /** What scrolls `el` up and down: the page, or a part of it that fills most of it. */
  const scrollerOf = (el) => {
    for (let at = el; at && at !== document.body && at !== document.documentElement; at = at.parentElement) {
      if (/auto|scroll/.test(getComputedStyle(at).overflowY) && at.scrollHeight > at.clientHeight && at.clientHeight > innerHeight / 2) return at;
    }
    return document.scrollingElement;
  };
  /** Brings place `nth` of those found to the middle, `area` of it when it says so; its top to the top when it is higher than the window. */
  const bring = ({ element, rects }, area) => {
    if (!rects.length) return;
    let [top, bottom] = [Math.min(...rects.map((rect) => rect[1])), Math.max(...rects.map((rect) => rect[3]))];
    if (area) [top, bottom] = [top + (bottom - top) * area[1], top + (bottom - top) * (area[1] + area[3])];
    const by = bottom - top > innerHeight ? top : (top + bottom - innerHeight) / 2;
    scrollerOf(element).scrollBy({ top: by, behavior: 'instant' });
  };

  const run = async ({ slides, page, click, show, seek }) => {
    if (slides) await goTo({ page, click });
    else {
      // the md viewer has its document once it takes this off
      await until(() => document.body && !document.body.classList.contains('v-no-doc'), '문서를 열지 못했습니다');
      await drawn();
    }
    const root = (slides && document.getElementById('slide-content')) || document.getElementById('v-doc') || document.body;
    const { left: x0, top: y0, right: x1, bottom: y1 } = slides ? root.getBoundingClientRect() : new DOMRect(0, 0, innerWidth, innerHeight);
    const unit = slides ? (x1 - x0) / root.offsetWidth : 1;
    // whole pixels within the slide, so that what is behind it does not show at its edges
    const [left, top] = [Math.ceil(x0), Math.ceil(y0)];
    const [width, height] = [Math.floor(x1) - left, Math.floor(y1) - top];
    const of = (sought) => places.boxes(root, sought, unit);
    const within = (rects) => rects.map(([x0, y0, x1, y1]) => [x0 - left, y0 - top, x1 - left, y1 - top]);
    const told = (sought) => of(sought).map(({ around, rects }) => ({ around, rects: within(rects) }));
    let shown = null;
    if (show) {
      const found = () => of(show.text === undefined ? {} : { text: show.text });
      shown = found().map(({ around }) => ({ around, rects: [] }));
      const nth = (show.text === undefined ? show.picture : show.nth) ?? (shown.length === 1 ? 1 : 0);
      // twice, as what comes into sight may move the rest
      for (let i = 0; i < 2 && shown[nth - 1]; i++) {
        bring(found()[nth - 1], show.text === undefined ? show.area : null);
        await drawn();
      }
    }
    return { box: [left, top, width, height], scroll: [scrollX, scrollY], unit, shown, places: seek.map(told), words: places.words(root, [x0, y0, x1, y1]).map(([word, rects]) => [word, within(rects)]), cut: places.cut(root, [x0, y0, x1, y1], !slides), lost: lostNow() };
  };

  window.__hvStage = {
    /** Has the page do `job`, the `n`th, when it does not yet, and goes on with it; what came of it, or null until it is done. */
    look(n, job) {
      if (asked !== n) {
        asked = n;
        answer = null;
        run(job)
          .catch((error) => ({ error: String(error?.message ?? error) }))
          .then((came) => {
            if (asked !== n) return;
            answer = { ...came, blocked: [...blocked] };
            blocked.clear();
          });
      }
      move();
      return answer && JSON.stringify(answer);
    },
  };
})();
