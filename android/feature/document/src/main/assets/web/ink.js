// 판서. md와 ipynb(page.js), html(html.js)이 함께 씀. 선은 글의 블록에 붙여 두고 글이 다시 흐르면 블록 자리에서 다시 그림. 파일에는 저장하지 않음.
// 가로는 블록 폭의 비율, 세로와 굵기는 글자 크기의 비율로 둠. 화면 좌표는 모두 보이는 영역의 CSS px

const SVG = 'http://www.w3.org/2000/svg';
// 노트북의 코드, 출력, 원문 셀
export const CELL_BLOCKS = '.jp-InputArea-editor, .jp-OutputArea, .jp-RawCell';
// 목록과 표는 항목과 줄로 나눔. 안에 판서를 넣을 수 없는 요소는 뺌
const BLOCKS =
  '.markdown-body > :not(ul, ol, table, hr, img, svg, br), .markdown-body li, .markdown-body tr, ' +
  `.jp-RenderedHTML tr, ${CELL_BLOCKS}, ` +
  '.v-page'; // html 문서의 쪽 하나

const root = document.documentElement;
const doc = document.getElementById('v-doc');
const layers = Object.fromEntries(['marker', 'pen', 'fading'].map((name) => [name, document.getElementById(`v-ink-${name}`)]));

let scale = 1;
let strokes = []; // { block, lines: [[[x, y], ...], ...], color, width, opacity, marker }
let undone = [];
let done = [];
let fading = [];
let fadeTimer = 0;
let beforeErase = null; // 지우개로 쓸기 시작할 때의 선. 한 번 쓸기가 되돌리기 한 단계
let onHistory = () => {};
let onFaded = () => {};

export function watchHistory(listener) {
  onHistory = listener;
}

// 지워지는 펜의 선이 모두 사라짐
export function watchFading(listener) {
  onFaded = listener;
}

export const strokesNow = () => strokes;

// 새 문서나 다른 쪽으로 감. 지금 쪽의 판서와 되돌리기를 돌려주고 그 쪽의 것(kept)을 둠. 처음 보는 쪽이면 kept가 없음
export function swap(kept) {
  const left = { strokes, done, undone };
  ({ strokes, done, undone } = kept ?? { strokes: [], done: [], undone: [] });
  dropFading();
  beforeErase = null;
  changed();
  return left;
}

const allBlocks = () => [doc, ...doc.querySelectorAll(BLOCKS)];

// 웹뷰를 내려놓는 동안 앱이 들고 있을 꼴로 바꿈. 같은 글을 다시 그리면 블록의 차례가 같으므로 블록을 차례로 적음.
// 되돌리기의 단계마다 앞 단계와 같은 첫머리의 수와 나머지 선만 적음. 다 적으면 선이 많을 때 너무 커짐
export function pack(page = { strokes, done, undone }) {
  const blocks = allBlocks();
  const steps = [...page.done, page.strokes, ...[...page.undone].reverse()];
  const all = [...new Set(steps.flat())];
  const numbers = new Map(all.map((stroke, i) => [stroke, i]));
  return {
    all: all.map((stroke) => ({ ...stroke, block: blocks.indexOf(stroke.block) })),
    steps: steps.map((step, i) => {
      let same = 0;
      while (same < step.length && step[same] === steps[i - 1]?.[same]) same++;
      return [same, ...step.slice(same).map((stroke) => numbers.get(stroke))];
    }),
    now: page.done.length,
  };
}

// pack을 되돌려 swap에 넘길 것을 만듦
export function unpack({ all, steps, now }) {
  const blocks = allBlocks();
  const known = all.map((stroke) => ({ ...stroke, block: blocks[stroke.block] ?? doc }));
  let last = [];
  const full = steps.map(([same, ...rest]) => (last = [...last.slice(0, same), ...rest.map((i) => known[i])]));
  return { strokes: full[now], done: full.slice(0, now), undone: full.slice(now + 1).reverse() };
}

export function setScale(next) {
  scale = next;
}

// ---------- 긋기 ----------

export function add(stroke) {
  const anchored = anchor(stroke);
  if (anchored) commit([...strokes, anchored]);
}

// 지워지는 펜
export function addFading(stroke, seconds) {
  const anchored = anchor(stroke);
  if (anchored) fading.push(anchored);
  draw();
  releaseFading(seconds);
}

// 마지막 획에서 seconds초 뒤에 한꺼번에 사라짐
export function releaseFading(seconds) {
  holdFading();
  fadeTimer = setTimeout(() => {
    layers.fading.classList.add('v-gone');
    fadeTimer = setTimeout(() => {
      dropFading();
      draw();
    }, 500);
  }, seconds * 1000);
}

function dropFading() {
  fading = [];
  onFaded();
}

// 지워지는 펜으로 다시 긋기 시작함. 앞의 획도 함께 남김
export function holdFading() {
  clearTimeout(fadeTimer);
  layers.fading.classList.remove('v-gone');
}

// path를 따라 지움. part면 닿은 부분만, 아니면 닿은 선을 통째로
export function erase(path, radius, part) {
  beforeErase ??= strokes;
  strokes = strokes.flatMap((stroke) => {
    const place = placeOf(stroke.block);
    if (!place) return [stroke];
    const lines = stroke.lines.map((line) => line.map(place.toView));
    const left = cut(lines, path, radius + (stroke.width * scale) / 2, part);
    if (!left) return [stroke];
    return left.length ? [{ ...stroke, lines: left.map((line) => line.map(place.toBlock)) }] : [];
  });
  draw();
  drawEraser(path[path.length - 1], radius);
}

export function endErase() {
  const before = beforeErase;
  beforeErase = null;
  if (before && (before.length !== strokes.length || before.some((stroke, i) => stroke !== strokes[i]))) {
    const after = strokes;
    strokes = before;
    commit(after);
  } else {
    draw();
  }
}

// ---------- 되돌리기 ----------

function commit(next) {
  done.push(strokes);
  undone = [];
  strokes = next;
  changed();
}

export function undo() {
  if (!done.length) return;
  undone.push(strokes);
  strokes = done.pop();
  changed();
}

export function redo() {
  if (!undone.length) return;
  done.push(strokes);
  strokes = undone.pop();
  changed();
}

export function clear() {
  if (strokes.length) commit([]);
}

function changed() {
  draw();
  onHistory(done.length > 0, undone.length > 0);
}

// ---------- 자리 ----------

// 블록의 지금 자리와 좌표 바꾸기. 접힌 글처럼 보이지 않으면 null
function placeOf(block) {
  const box = block.getBoundingClientRect();
  if (!box.width) return null;
  return {
    toView: ([x, y]) => [box.left + x * box.width, box.top + y * scale],
    toBlock: ([x, y]) => [(x - box.left) / box.width, (y - box.top) / scale],
  };
}

// 선 가운데가 든 가장 작은 블록, 없으면 가장 가까운 블록에 붙임
function anchor({ points, width, ...style }) {
  const xs = points.map(([x]) => x);
  const ys = points.map(([, y]) => y);
  const block = blockAt((Math.min(...xs) + Math.max(...xs)) / 2, (Math.min(...ys) + Math.max(...ys)) / 2);
  if (!block) return null;
  return { ...style, block, width: width / scale, lines: [points.map(placeOf(block).toBlock)] };
}

function blockAt(x, y) {
  // 글이 없는 문서에서는 본문 전체
  let found = doc.getBoundingClientRect().width ? doc : null;
  let nearest = Infinity;
  for (const block of doc.querySelectorAll(BLOCKS)) {
    const box = block.getBoundingClientRect();
    if (!box.width) continue;
    const away = Math.hypot(Math.max(box.left - x, 0, x - box.right), Math.max(box.top - y, 0, y - box.bottom));
    // 거리가 같으면 뒤의 것이 안쪽 블록
    if (away <= nearest) {
      found = block;
      nearest = away;
    }
  }
  return found;
}

// ---------- 그리기 ----------

export function draw() {
  const origin = layers.pen.getBoundingClientRect();
  const paths = { marker: [], pen: [], fading: [] };
  for (const stroke of strokes) paths[stroke.marker ? 'marker' : 'pen'].push(pathOf(stroke, origin));
  for (const stroke of fading) paths.fading.push(pathOf(stroke, origin));
  for (const name in paths) layers[name].replaceChildren(...paths[name].filter(Boolean));
}

// origin은 선을 넣을 SVG의 왼쪽 위
function pathOf(stroke, origin) {
  const place = placeOf(stroke.block);
  if (!place) return null;
  const at = (point) => {
    const [x, y] = place.toView(point);
    return `${(x - origin.left).toFixed(2)} ${(y - origin.top).toFixed(2)}`;
  };
  const path = document.createElementNS(SVG, 'path');
  path.setAttribute('d', stroke.lines.map((line) => `M${line.map(at).join('L')}`).join(''));
  path.setAttribute('stroke', stroke.color);
  path.setAttribute('stroke-width', stroke.width * scale);
  path.setAttribute('stroke-opacity', stroke.opacity);
  return path;
}

function drawEraser([x, y], radius) {
  const origin = layers.pen.getBoundingClientRect();
  const circle = document.createElementNS(SVG, 'circle');
  circle.classList.add('v-eraser');
  circle.setAttribute('cx', x - origin.left);
  circle.setAttribute('cy', y - origin.top);
  circle.setAttribute('r', radius);
  layers.pen.append(circle);
}

// ---------- PDF로 내보내기 ----------

// 선을 블록 안에 넣어 쪽이 나뉘어도 블록과 함께 움직이게 함. 표의 줄에는 넣을 수 없어 첫 칸에 넣음
export function putInBlocks() {
  root.classList.add('v-printing');
  const blocks = new Set(strokes.map((stroke) => stroke.block));
  for (const block of blocks) {
    const host = block.cells?.[0] ?? block;
    block.classList.add('v-inked');
    host.classList.add('v-inked');
    for (const marker of [true, false]) {
      const own = strokes.filter((stroke) => stroke.block === block && stroke.marker === marker);
      if (!own.length) continue;
      const svg = document.createElementNS(SVG, 'svg');
      svg.setAttribute('class', `v-ink v-printed${marker ? ' v-marker' : ''}`);
      host.append(svg);
      const origin = svg.getBoundingClientRect();
      svg.append(...own.map((stroke) => pathOf(stroke, origin)).filter(Boolean));
    }
  }
}

export function takeOutOfBlocks() {
  doc.querySelectorAll('.v-printed').forEach((svg) => svg.remove());
  doc.querySelectorAll('.v-inked').forEach((el) => el.classList.remove('v-inked'));
  root.classList.remove('v-printing');
}

// ---------- 지우개 셈(앱의 InkMath.erase와 같음) ----------

// path에서 reach 안에 든 곳을 뺀 선들. 하나도 닿지 않았으면 null
function cut(lines, path, reach, part) {
  let touched = false;
  const left = [];
  for (const line of lines) {
    const dense = densify(line, reach / 2);
    const hits = dense.map(({ point }) => distanceTo(point, path) <= reach);
    if (!hits.includes(true)) {
      left.push(line);
      continue;
    }
    touched = true;
    if (!part) continue;
    let run = [];
    const end = () => {
      // 점 하나짜리 조각은 티끌이라 버림. 채워 넣은 점은 양 끝만 남김
      if (run.length > 1) left.push(run.filter((p, i) => p.own || i === 0 || i === run.length - 1).map((p) => p.point));
      run = [];
    };
    dense.forEach((p, i) => (hits[i] ? end() : run.push(p)));
    end();
  }
  return touched ? left : null;
}

// 점 사이로 지우개가 빠져나가지 않게 step보다 넓은 곳을 채움. own은 원래 있던 점
function densify(line, step) {
  const dense = [{ point: line[0], own: true }];
  for (let i = 1; i < line.length; i++) {
    const [ax, ay] = line[i - 1];
    const [bx, by] = line[i];
    const pieces = Math.ceil(Math.hypot(bx - ax, by - ay) / step);
    for (let k = 1; k < pieces; k++) dense.push({ point: [ax + ((bx - ax) * k) / pieces, ay + ((by - ay) * k) / pieces], own: false });
    dense.push({ point: line[i], own: true });
  }
  return dense;
}

function distanceTo([x, y], path) {
  let near = Math.hypot(x - path[0][0], y - path[0][1]);
  for (let i = 1; i < path.length; i++) {
    const [ax, ay] = path[i - 1];
    const dx = path[i][0] - ax;
    const dy = path[i][1] - ay;
    const length = dx * dx + dy * dy;
    const t = length ? Math.min(1, Math.max(0, ((x - ax) * dx + (y - ay) * dy) / length)) : 0;
    near = Math.min(near, Math.hypot(x - ax - t * dx, y - ay - t * dy));
  }
  return near;
}

// 앱(WebPage.kt)이 부르는 이름
export const COMMANDS = { addInk: add, addFading, holdFading, releaseFading, erase, endErase, undo, redo, clearInk: clear };
