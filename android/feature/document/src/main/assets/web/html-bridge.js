// html 문서의 <head> 첫머리에 넣는 다리(HtmlSite.kt). 문서와 같은 곳에서 도므로 여기서 보내는 것은 문서가 꾸밀 수 있고, 받는 쪽(html.js)이 검사함.
// 쪽 번호 읽기와 쪽 넘기기는 PC판의 `desktop/src-tauri/src/html-bridge.js`에서 옮김(AGPL-3.0, Copyright (c) 2026 이광호)
(() => {
  if (parent !== top || parent === window) return; // 문서 안의 틀에서는 돌지 않음
  const tell = (kind, value) => parent.postMessage({ hv: kind, ...value }, '*');
  const isDeck = () => !!document.querySelector('meta[property="slidev:version"]');

  // ---------- 자리와 쪽 ----------

  // Slidev의 주소에 있는 쪽 번호. /3, #/3, #/presenter/3?clicks=2
  function slideNumber() {
    const route = location.hash.startsWith('#/') ? location.hash.slice(1) : location.pathname;
    return Number(/\/(\d+)\/?$/.exec(route.split('?')[0])?.[1]) || null;
  }

  const whole = () => document.scrollingElement ?? document.documentElement;
  // 여백만큼만 움직이는 문서는 안쪽 상자를 봄
  const isLong = () => whole().scrollHeight > innerHeight * 1.1;
  const isHeld = () => [document.documentElement, document.body].some((el) => el && /hidden|clip/.test(getComputedStyle(el).overflowY));

  // 문서를 위아래로 움직이는 것. 문서 전체가 멈춰 있으면 화면을 거의 채우는 안쪽 상자
  let inner = null;
  let moved = null; // 문서 전체가 움직이던 경로
  function scroller() {
    if (isLong() && !isHeld()) {
      moved = location.pathname;
      return whole();
    }
    if (!inner?.isConnected || !fills(inner)) {
      inner = document.elementFromPoint(innerWidth / 2, innerHeight / 2);
      while (inner && !fills(inner)) inner = inner.parentElement;
    }
    return inner ?? whole();
  }

  // 팝업이 뒤의 긴 문서를 잠깐 멈춰 둔 것인지. 판서와 읽던 자리는 뒤의 문서의 것
  const isCovered = () => isHeld() && (moved === location.pathname || (isLong() && floats(scroller())));

  function floats(el) {
    for (; el; el = el.parentElement) if (getComputedStyle(el).position === 'fixed') return true;
    return false;
  }

  // body의 overflow는 html에 적은 것이 없으면 창의 것이 됨
  const fills = (el) =>
    el !== document.documentElement &&
    (el !== document.body || getComputedStyle(document.documentElement).overflowY !== 'visible') &&
    el.scrollHeight > el.clientHeight &&
    el.clientHeight > innerHeight / 2 &&
    el.clientWidth > innerWidth / 2 &&
    /auto|scroll/.test(getComputedStyle(el).overflowY);

  // 판서가 따라갈 상자(화면 좌표). 덱은 슬라이드(그리기 전에는 문서 전체), 그 밖에는 움직이는 글 전체
  function box(deck, page = whole()) {
    const slide = deck && document.getElementById('slide-content');
    if (slide) {
      const { left, top, width, height } = slide.getBoundingClientRect();
      return [left, top, width, height];
    }
    const { left, top } = page === inner ? page.getBoundingClientRect() : { left: 0, top: 0 };
    return [left - page.scrollLeft, top - page.scrollTop, page.scrollWidth, page.scrollHeight];
  }

  // 수업을 강의로 저장하는 동안 보이는 슬라이드와 누른 수를 알림. 빌드한 덱에도 있는 Slidev 앱 자신의 값을 읽음
  let watching = 0;
  let tellPlace = null;
  function watch(on) {
    clearInterval(watching);
    tellPlace = null;
    if (!on) return;
    let said = '';
    tellPlace = () => {
      const { provides } = document.getElementById('app')?.__vue_app__?._context ?? {};
      const nav = provides?.['$$slidev-context']?.nav;
      const now = {
        slide: nav?.currentSlideNo ?? null,
        click: Math.min(nav?.clicks ?? 0, nav?.clicksTotal ?? 0),
        box: box(true),
        width: document.getElementById('slide-content')?.offsetWidth ?? null,
      };
      const text = JSON.stringify(now);
      if (text !== said) tell('at', now);
      said = text;
    };
    watching = setInterval(tellPlace, 50);
    tellPlace();
  }

  let last = '';
  function look() {
    const deck = isDeck();
    const covered = !deck && isCovered();
    // 팝업이 문서를 창에 붙박아 두어 자리를 알 수 없음. 닫으면 돌아옴
    if (covered && !isLong()) return;
    const page = deck ? undefined : covered ? whole() : scroller();
    const now = {
      path: location.pathname,
      at: location.pathname + location.search + location.hash,
      deck,
      slide: deck ? slideNumber() : null,
      total: (deck && window.__slidev__?.nav?.total) || null,
      box: box(deck, page),
      part: deck ? 0 : page.scrollTop / page.scrollHeight,
    };
    const text = JSON.stringify(now);
    if (text !== last) tell('page', now);
    last = text;
  }

  // 안쪽 상자의 글이 늘거나 줄어도 창의 크기는 그대로임
  let soon = 0;
  function lookSoon() {
    soon ||= setTimeout(() => {
      soon = 0;
      look();
    }, 100);
  }

  // 덱은 주소와 창 크기가 바뀐 뒤에 슬라이드를 다시 놓음
  function lookAgain() {
    look();
    setTimeout(look, 300);
  }

  for (const name of ['pushState', 'replaceState']) {
    const original = history[name];
    history[name] = function (...args) {
      original.apply(this, args);
      lookAgain();
      // Slidev의 값은 주소를 바꾼 뒤에 따라옴
      queueMicrotask(() => tellPlace?.());
    };
  }
  addEventListener('popstate', lookAgain);
  addEventListener('hashchange', lookAgain);
  addEventListener('resize', lookAgain);
  // 안쪽 상자의 스크롤은 창까지 올라오지 않음
  addEventListener('scroll', look, { passive: true, capture: true });
  addEventListener('DOMContentLoaded', () => {
    new ResizeObserver(look).observe(document.documentElement);
    if (!isDeck()) {
      const attributeFilter = ['class', 'hidden', 'open'];
      new MutationObserver(lookSoon).observe(document.documentElement, { childList: true, subtree: true, characterData: true, attributeFilter });
      // 그림이 늦게 옴
      addEventListener('load', lookSoon, true);
      return;
    }
    // 슬라이드는 스크립트가 나중에 그림
    const drawing = new MutationObserver(() => {
      if (!document.getElementById('slide-content')) return;
      drawing.disconnect();
      lookAgain();
    });
    drawing.observe(document.documentElement, { childList: true, subtree: true });
  });
  addEventListener('load', () => {
    look();
    tell('loaded');
  });

  // ---------- 앱이 시키는 것 ----------

  // 빌드한 덱에는 __slidev__가 없어 Slidev의 단추를 누르고, 단추도 없으면 화살표 글쇠를 누름
  function turn(next) {
    const nav = window.__slidev__?.nav;
    const button = document.querySelector(`button[title="${next ? 'Go to next slide' : 'Go to previous slide'}"]`);
    if (nav) return next ? nav.next() : nav.prev();
    if (button) return button.click();
    const key = next ? 'ArrowRight' : 'ArrowLeft';
    for (const type of ['keydown', 'keyup']) {
      (document.activeElement ?? document.body).dispatchEvent(new KeyboardEvent(type, { key, code: key, bubbles: true, cancelable: true }));
    }
  }

  addEventListener('message', ({ source, data }) => {
    if (source !== parent) return;
    if (data?.hv === 'turn') turn(data.next);
    if (data?.hv === 'watch') watch(data.on);
    if (data?.hv === 'scrollBy') {
      const page = scroller();
      // 한 화면씩 옮길 때 화면보다 낮은 상자의 글을 건너뛰지 않게 함
      const most = page.clientHeight * 0.9;
      page.scrollBy({ left: data.x, top: Math.min(most, Math.max(-most, data.y)), behavior: 'instant' });
    }
    if (data?.hv === 'scrollTo') {
      const page = isCovered() ? whole() : scroller();
      page.scrollTo({ top: data.part * page.scrollHeight, behavior: 'instant' });
    }
  });

  // ---------- 링크, 막힌 것, 입력 칸 ----------

  // 바깥으로 가는 링크는 앱에 넘기고, 옆 문서는 그대로 엶
  addEventListener('click', (event) => {
    const a = event.target.closest?.('a[href]');
    if (!a || event.defaultPrevented) return;
    let url;
    try {
      url = new URL(a.getAttribute('href'), document.baseURI);
    } catch {
      return; // 주소가 아님
    }
    if (url.origin === location.origin) {
      if (!a.target || a.target === '_self') return;
      // 새 창은 막혀 있으므로 이 자리에서 엶
      event.preventDefault();
      location.assign(url);
    } else if (url.protocol !== 'javascript:') {
      event.preventDefault();
      tell('link', { href: url.href });
    }
  });

  // 스크립트나 meta refresh로 바깥에 가면 CSP가 막고 오류 화면을 띄우므로, 먼저 취소해 보던 문서를 남김. 막는 것은 여전히 CSP임
  window.navigation?.addEventListener('navigate', (event) => {
    if (event.cancelable && !event.destination.url.startsWith(`${location.origin}/`)) event.preventDefault();
  });

  document.addEventListener('securitypolicyviolation', function heard({ blockedURI }) {
    if (!/^(https?|wss?):/.test(blockedURI)) return;
    document.removeEventListener('securitypolicyviolation', heard);
    tell('blocked');
  });

  const isField = (el) => !!el?.closest?.('input, textarea, select, [contenteditable]');
  addEventListener('focusin', ({ target }) => tell('typing', { on: isField(target) }));
  addEventListener('focusout', () => tell('typing', { on: false }));
  addEventListener('input', () => tell('filled'), true);
  tell('typing', { on: false }); // 앞 문서의 입력 칸에서 바로 옮겨 왔을 수 있음
})();
