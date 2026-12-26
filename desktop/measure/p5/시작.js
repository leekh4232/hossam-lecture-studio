// 강의 만들기 창
await sleep(800);await (window.__log?inv('test_menu_click',{id:'begin'}):inv('plugin:event|emit',{event:'menu',payload:'begin'})).catch(e=>say('메뉴',String(e)));
const x=await until(()=>document.querySelector('dialog.hv-begin[open]'));ok(248,'강의 만들기 창',!!x);
x.querySelector('.main').click();await sleep(300);ok(248,'주제가 없으면 만들지 않음',x.isConnected);
x.querySelector('[name=topic]').value='시험 주제 #1';x.querySelector('[name=minutes]').value='5';x.querySelector('[name=request]').value='쉽게';x.querySelector('.main').click();await until(()=>!x.isConnected);await until(()=>now().hvDraft);await w.hvDraft;await until(()=>!$('stage').hidden);
ok(248,'빈 초안이 열림',!$('start').hidden&&$('start').textContent.includes('AI에게'),new URLSearchParams(w.location.search).get('path').split('/').slice(-2),x.querySelector('.errtxt').textContent);
