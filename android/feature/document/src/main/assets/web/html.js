// html 문서 화면. 문서는 출처가 다른 틀(#doc) 안에 있고 여기서는 문서를 들여다볼 수 없음. 주고받는 것은 html-bridge.js의 메시지뿐임.
// 앱(WebPage.kt)이 window.page의 함수를 부르고, 화면은 앱이 넘긴 메시지 통로(port)로 알림

import * as ink from './ink.js';

// 판서의 굵기와 세로 자리를 재는 슬라이드의 폭(px). 슬라이드가 커지고 작아지면 판서도 함께 바뀜
const SLIDE_WIDTH = 980;

const page = document.getElementById('v-page');
let frame = document.getElementById('doc');
let origin = ''; // 문서의 출처
let base = '/'; // 문서를 연 경로
let port = null;
let deck = false;
let size = ''; // 지금 쪽의 폭과 배율
let shown = null; // 보고 있는 쪽의 이름. 덱은 슬라이드마다, 그 밖에는 문서 안에서 옮겨 간 파일마다 하나
const others = new Map(); // 보고 있지 않은 쪽의 판서
let start = 0; // 문서를 다 읽으면 갈 자리(문서 높이의 비율)
let seen = { at: '', part: 0 }; // 틀 안의 지금 주소와 보던 자리. 웹뷰를 내려놓았다가 여기로 돌아옴
let place = [0, 0];
let reporting = 0;
let watching = false; // 수업을 강의로 저장하는 중

const native = (name, ...args) => port.postMessage(JSON.stringify({ name, args }));
const ask = (kind, value) => frame.contentWindow.postMessage({ hv: kind, ...value }, origin);

// ---------- 문서가 보낸 것. 문서가 꾸밀 수 있으므로 꼴을 검사함 ----------

const isCount = (value) => Number.isInteger(value) && value > 0 && value < 1e5;

const isSize = (value) => Number.isFinite(value) && value > 0;

const HEARD = {
  page({ path, at, deck: isDeck, slide, total, box, part }) {
    if (!Array.isArray(box) || box.length !== 4 || !box.every(Number.isFinite) || typeof path !== 'string') return;
    deck = isDeck === true;
    const down = Number.isFinite(part) ? Math.min(1, Math.max(0, part)) : 0;
    if (typeof at === 'string' && at.startsWith('/')) seen = { at, part: down };
    const number = deck && isCount(slide) ? slide : null;
    put(box);
    show(number ? `slide ${number}` : path);
    if (deck) native('slide', number ?? 0, isCount(total) ? total : 0);
    // 옆 문서로 옮겨 갔으면 처음 문서의 자리를 그대로 둠
    if (number) report(number, 0);
    else if (!deck && path === base && !start) report(0, down);
  },
  loaded() {
    if (start && !deck) ask('scrollTo', { part: start });
    start = 0;
    if (watching) ask('watch', { on: true });
  },
  // 보이는 슬라이드와 누른 수. 수업을 강의로 저장하는 동안만 옴
  at({ slide, click, box, width }) {
    if (!watching || !isCount(slide) || !Number.isInteger(click) || click < 0 || !isSize(width)) return;
    if (!Array.isArray(box) || box.length !== 4 || !box.every(Number.isFinite) || !isSize(box[2]) || !isSize(box[3])) return;
    native('at', slide, click, ...box, width);
  },
  // 사용자가 누르지 않았는데 문서가 다른 앱을 열지 못하게 함
  link({ href }) {
    if (typeof href === 'string' && navigator.userActivation.isActive) native('link', href);
  },
  blocked: () => native('blocked'),
  typing: ({ on }) => native('typing', on === true),
  filled: () => native('filled'),
};

addEventListener('message', ({ source, data, ports }) => {
  if (source === frame.contentWindow) {
    if (Object.hasOwn(HEARD, data?.hv)) HEARD[data.hv](data);
  } else if (!port && ports.length) {
    // 문서를 열기 전이므로 보낼 수 있는 것은 앱뿐임
    port = ports[0];
    ink.watchHistory((canUndo, canRedo) => {
      native('history', canUndo, canRedo);
      tellLines(shown, ink.strokesNow());
    });
    ink.watchFading(() => native('faded'));
    native('ready');
  }
});

// ---------- 쪽과 판서 ----------

// 판서를 붙인 빈 쪽을 문서의 자리에 맞춤. 폭과 배율이 그대로면 판서를 다시 그리지 않아도 함께 움직임
function put([left, top, width, height]) {
  page.style.left = `${left}px`;
  page.style.top = `${top}px`;
  page.style.width = `${width}px`;
  page.style.height = `${height}px`;
  const scale = deck && width > 0 ? width / SLIDE_WIDTH : 1;
  if (size === `${width} ${scale}`) return;
  size = `${width} ${scale}`;
  ink.setScale(scale);
  ink.draw();
}

function show(name) {
  if (name === shown) return;
  const before = shown;
  shown = name;
  const left = ink.swap(others.get(name));
  others.delete(name);
  if (before !== null && (left.done.length || left.undone.length)) others.set(before, left);
  native('elsewhere', [...others.values()].some(({ done }) => done.length > 0));
}

// 수업을 강의로 저장하는 동안 쪽에 있는 선을 알림. 점과 굵기는 폭이 SLIDE_WIDTH인 슬라이드의 것
function tellLines(name, strokes) {
  const slide = watching && /^slide (\d+)$/.exec(name)?.[1];
  if (!slide) return;
  const said = strokes.flatMap(({ lines, color, width, marker }) =>
    lines.map((line) => ({ points: line.map(([x, y]) => [x * SLIDE_WIDTH, y]), color, width, marker })),
  );
  native('lines', Number(slide), said);
}

function report(...next) {
  place = next;
  reporting ||= setTimeout(() => {
    reporting = 0;
    native('place', ...place);
  }, 100);
}

// ---------- 앱이 부르는 것 ----------

window.page = {
  // 문서를 엶. block은 슬라이드 번호(덱이 아니면 0), offset은 문서 높이의 비율. kept는 내려놓기 전에 pack이 준 것
  open(from, at, { block, offset }, kept) {
    origin = from;
    base = at;
    start = block ? 0 : offset;
    if (kept) {
      seen = kept.seen;
      start = seen.part;
      kept.pages.forEach(([name, packed]) => others.set(name, ink.unpack(packed)));
    }
    // 주소가 같으면 다시 읽지 않으므로 틀을 새로 만듦
    const next = frame.cloneNode();
    // Slidev는 주소의 경로나 해시에서 쪽을 읽음
    next.src = kept?.seen.at ? `${origin}${seen.at}` : block ? `${origin}${base}${block}#/${block}` : `${origin}${base}`;
    frame.replaceWith(next);
    frame = next;
  },
  // 웹뷰를 내려놓기 전에 옮겨 둘 것. 문서를 다 읽기 전이면 가려던 자리를 줌
  pack() {
    const pages = [...others];
    if (shown !== null) pages.push([shown, undefined]);
    return { seen: { at: seen.at, part: start || seen.part }, pages: pages.map(([name, page]) => [name, ink.pack(page)]) };
  },
  // 덱은 쪽을 넘기고 그 밖에는 한 화면씩 움직임
  turn(next) {
    if (deck) ask('turn', { next });
    else ask('scrollBy', { x: 0, y: innerHeight * (next ? 0.9 : -0.9) });
  },
  watchClass(on) {
    watching = on;
    // 떠난 슬라이드에 남은 판서도 알림
    for (const [name, { strokes }] of others) tellLines(name, strokes);
    tellLines(shown, ink.strokesNow());
    ask('watch', { on });
  },
  scrollBy: (x, y) => ask('scrollBy', { x, y }),
  ...ink.COMMANDS,
};
