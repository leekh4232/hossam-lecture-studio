// 낡은 웹뷰에 없는 함수를 채움. 다른 스크립트보다 먼저 읽음. 글과 수식을 여는 가장 낮은 판은 88(WebFence.kt의 canDraw)
(() => {
  const fill = (on, name, value) => name in on || Object.defineProperty(on, name, { value, writable: true, configurable: true });
  // 92부터
  fill(Array.prototype, 'at', function (index) {
    return this[index < 0 ? this.length + index : index];
  });
  // 97부터
  fill(Array.prototype, 'findLastIndex', function (test) {
    let index = this.length - 1;
    while (index >= 0 && !test(this[index], index, this)) index--;
    return index;
  });
  // 105부터
  fill(Element.prototype, 'checkVisibility', function () {
    return this.getClientRects().length > 0;
  });
  // 120부터
  fill(URL, 'canParse', (...address) => {
    try {
      return !!new URL(...address);
    } catch {
      return false;
    }
  });
})();
