function helpers() {
  const $ = (selector        ) => document.querySelector             (selector) ;
  const frame = () => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done)));
  /** The box of the `nth` place of the document with `find`, a text, a picture (`#1` the first) or what a selector after `>` gives. */
  const box = (find        , nth = 0)          => {
    if (find[0] === '#') return document.querySelectorAll('#v-doc img')[Number(find.slice(1)) - 1].getBoundingClientRect();
    if (find[0] === '>') return document.querySelectorAll(`#v-doc ${find.slice(1)}`)[nth].getBoundingClientRect();
    const walker = document.createTreeWalker($('#v-doc'), NodeFilter.SHOW_TEXT);
    while (walker.nextNode()) {
      const at = (walker.currentNode        ).data.indexOf(find);
      if (at < 0 || nth--) continue;
      const range = document.createRange();
      range.setStart(walker.currentNode, at);
      range.setEnd(walker.currentNode, at + find.length);
      return range.getBoundingClientRect();
    }
    throw new Error(`no ${find}`);
  };
  Element.prototype.setPointerCapture = () => {};
  const ink = {
    box,
    /** Draws a line under each place, all with the pen. */
    async under(...places                     ) {
      $('#strip [data-tool=pen]').click();
      for (const place of places) {
        ($('#v-viewer')               ).scrollTop += box(...place).top - 300;
        await frame();
        const { left, bottom, width } = box(...place);
        const at = (type        , x        ) =>
          $('.hv-ink').dispatchEvent(new PointerEvent(type, { bubbles: true, cancelable: true, pointerId: 9, pointerType: 'pen', button: 0, buttons: 1, clientX: x, clientY: bottom }));
        at('pointerdown', left);
        at('pointermove', left + width / 2);
        at('pointermove', left + width);
        at('pointerup', left + width);
      }
      $('#modes [data-mode=view]').click();
    },
    lines: () => [...document.querySelectorAll('.hv-ink > path')].map((path) => path.getBoundingClientRect()),
    /** How far each line is from under its place, down and to the right. */
    async off(...places                     ) {
      await frame();
      const lines = ink.lines();
      return places.map((place, i) => {
        const [on, line] = [box(...place), lines[i]];
        return line ? [line.top + line.height / 2 - on.bottom, line.left - on.left].map(Math.round) : null;
      });
    },
  };
  Object.assign(window, { ink });
}