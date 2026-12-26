// 멈춤 문제의 수식. 글은 앱(QuizSheet.kt)이 그리고, 여기서는 수식의 크기를 재고 앱이 정한 자리에 그림
import './katex/katex.min.js';
import { MathText, mathFonts } from './math.js';

/** 크기를 잴 때의 글자 크기(CSS px) */
const EM = 100;
let formulas = [];

/** [texts]마다 글과 수식의 조각. 수식은 [폭, 밑줄 위, 밑줄 아래, TeX]이고 크기는 글자 크기에 견준 것. JSON으로 돌려줌 */
function read(texts) {
  const math = new MathText();
  const lines = texts.map((text) => {
    const line = document.createElement('p');
    line.textContent = math.hide(text);
    return line;
  });
  // 따로 선 수식도 글 속에 넣음
  for (const formula of math.formulas) formula.display = false;
  document.body.replaceChildren(...lines);
  math.draw(document.body, katex);
  formulas = [...document.querySelectorAll('.hv-math')];
  for (const el of formulas) el.style.fontSize = `${EM}px`;
  return JSON.stringify(lines.map((line) => [...line.childNodes].map((node) => (node.nodeType === Node.TEXT_NODE ? node.data : sizeOf(node)))));
}

function sizeOf(el) {
  const { baseline, top, bottom } = heightOf(el);
  return [el.getBoundingClientRect().width / EM, (baseline - top) / EM, (bottom - baseline) / EM, el.getAttribute('aria-label')];
}

/** KaTeX는 조각마다 높이만큼의 기둥을 세움 */
function heightOf(el) {
  const struts = [...el.querySelectorAll('.katex-strut')].map((strut) => ({
    rect: strut.getBoundingClientRect(),
    raised: parseFloat(getComputedStyle(strut).verticalAlign) || 0,
  }));
  if (!struts.length) return { baseline: 0, top: 0, bottom: 0 };
  const [{ rect, raised }] = struts;
  return {
    baseline: rect.bottom + raised,
    top: Math.min(...struts.map((strut) => strut.rect.top)),
    bottom: Math.max(...struts.map((strut) => strut.rect.bottom)),
  };
}

/** 수식을 [몇 번째, 글자 크기, 왼쪽, 밑줄]대로 놓음 */
function place(spots) {
  document.body.replaceChildren(...formulas);
  for (const [index, size, left] of spots) Object.assign(formulas[index].style, { fontSize: `${size}px`, left: `${left}px`, top: 0 });
  const raised = spots.map(([index]) => heightOf(formulas[index]).baseline);
  spots.forEach(([index, , , baseline], i) => (formulas[index].style.top = `${baseline - raised[i]}px`));
}

function ground(color) {
  document.body.style.background = color;
}

// 웹뷰 89보다 낡으면 모듈의 맨 위에서 await를 쓸 수 없음
mathFonts().then(() => (window.quiz = { read, place, ground }));
