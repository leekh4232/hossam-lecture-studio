// Run by the app (export.rs) in Slidev's own export page (/export) of a
// deck's server, in a hidden window, after `window.__hvExport = { slides }`:
// the SVG of each slide's lines by its number (src/html/entry.ts). Once the
// page has drawn its slides, each slide's lines go over it, fixed in its page
// as Slidev's own drawings are, and the page says where its slides are by
// moving to /__hv-export, which the app stops and reads. Windows prints the
// page as Slidev's PDF button does, with its print CSS (a page of the slide's
// size each); macOS draws each slide's box as a page, so the page is laid
// out as print would, on screen. A Slidev without this page is said so.
(() => {
  const job = window.__hvExport;
  const tell = (said) => {
    location.href = `/__hv-export?d=${encodeURIComponent(JSON.stringify(said))}`;
  };
  const mac = navigator.userAgent.includes('Macintosh');
  const SCREEN = `
html,body,#app{height:auto!important;overflow:visible!important;margin:0!important}
div:has(> #export-container){position:static!important;display:block!important;overflow:visible!important;inset:auto!important;padding:0!important}
div:has(> #export-container) > :not(#export-container),#export-container > :not(#export-content){display:none!important}
#export-container{max-width:none!important;max-height:none!important;width:auto!important;overflow:visible!important;padding:0!important}
#export-content{transform:none!important;margin:0!important;display:block!important}
#export-content .print-slide-container{border:0!important;border-radius:0!important;box-shadow:none!important;margin:0!important}
:root{--slidev-slide-scale:1!important}`;
  const started = Date.now();
  let count = -1;
  let steady = 0;

  const shown = (el) => getComputedStyle(el).display !== 'none';
  const fail = (error) => tell({ error: String(error?.message ?? error) });
  const later = () => setTimeout(() => tick().catch(fail), 200);

  function draw(slides) {
    if (mac) document.head.append(Object.assign(document.createElement('style'), { textContent: SCREEN }));
    for (const el of slides) {
      // 003-01: the slide's number, then its click
      const svg = job.slides[parseInt(el.id, 10)];
      if (!svg) continue;
      const node = new DOMParser().parseFromString(svg, 'image/svg+xml').documentElement;
      node.style.zIndex = '1000';
      el.append(document.importNode(node, true));
    }
    if (!mac) return tell({ screen: false });
    const rects = slides.filter(shown).map((el) => {
      const r = el.getBoundingClientRect();
      return [r.left + scrollX, r.top + scrollY, r.width, r.height];
    });
    tell({ rects });
  }

  async function tick() {
    const slides = [...document.querySelectorAll('#export-content .print-slide-container')];
    const waited = Date.now() - started;
    if (!slides.length) {
      if (waited > 20000) return tell({ error: '이 덱을 띄운 Slidev에는 PDF 내보내기 화면(/export)이 없습니다. Slidev 판이나 덱 앞머리의 browserExporter 설정을 확인해 주세요.' });
      return later();
    }
    if (slides.length !== count) {
      count = slides.length;
      steady = Date.now();
    }
    const loaded = [...document.images].every((img) => img.complete);
    if (Date.now() - steady < 1500 || !loaded) {
      if (waited > 90000) return tell({ error: 'Slidev가 슬라이드를 다 그리지 못했습니다' });
      return later();
    }
    await document.fonts.ready;
    draw(slides);
  }

  tick().catch(fail);
})();
