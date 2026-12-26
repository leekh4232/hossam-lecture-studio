await open('/tmp/p1/doc/u1.pdf');await T('열기',async()=>[$$('#pages .page').length,dirty(),kinds(0),$$('.field').map(f=>f.value)]);
const px=(fx,fy)=>{const c=pg().querySelector('canvas');return[...c.getContext('2d').getImageData(c.width*fx|0,c.height*fy|0,1,1).data].slice(0,3)};
const icon=()=>{const c=pg().querySelector('canvas');const g=c.getContext('2d').getImageData(c.width*500/595|0,c.height*82/842|0,c.width*20/595|0,c.height*20/842|0).data;let n=0;for(let i=0;i<g.length;i+=4)if(g[i]<128)n++;return n};
await T('바로 적힌 메모와 펜',async()=>{const a=icon();tool('pen');await zz(200);line([.2,.4],[.5,.45]);await zz(900);line([.2,.5],[.5,.55]);await zz(900);return[a,icon(),kinds(0)]});
await mode('view');
const put=async(find,v)=>{const f=$$('.field').find(find);f.focus();f.value=v;f.dispatchEvent(new (W().Event)('input',{bubbles:true}));f.dispatchEvent(new (W().Event)('change',{bubbles:true}));f.blur();await zz(900)};
await T('목록 고르고 취소하고 다시',async()=>{const L=f=>f.tagName==='SELECT';await put(L,'이영희');M('undo');await zz(700);const u=$$('.field').find(L)?.value;await put(L,'이영희');return[u,$$('.field').find(L)?.value]});
await T('리치 텍스트',async()=>{await put(f=>f.value==='old words','새 글 new');return $$('.field').map(f=>f.value)});
await T('그림 여섯 번',async()=>{const r=[];for(let i=0;i<6;i++){await next('/tmp/p1/src/noise.png');$('#image-btn').click();await zz(1500);if($('.selbox'))await key('Escape');await zz(250)}return kinds(0).filter(k=>k==='Stamp').length});
await T('둘째 쪽 지우기',async()=>{await mode('pages');await until(()=>$$('#grid .thumb').length);await zz(400);$$('#grid .thumb')[1].dispatchEvent(new (W().MouseEvent)('click',{bubbles:true,cancelable:true,detail:1}));await zz(200);$('#gbar [data-act=delete],#strip [data-act=delete]').click();await zz(900);if(sheet())await press('삭제');return[$$('#pages .page').length,dirty()]});
await T('저장',saveNow);
await T('다른 이름 창',async()=>{M('save-as');await until(sheet);return[sheet(),$$('.sheet[open] button').map(b=>b.textContent.trim())]});
await T('다른 이름으로 저장',async()=>{const b=$$('.sheet[open] button').filter(b=>/저장/.test(b.textContent)).at(-1);b.click();await until(()=>!sheet(),15000);await zz(2500);return[name(),dirty(),toast()]});

await open('/tmp/p1/doc/u2.pdf');
await T('어긋난 문서 굳혀 저장',async()=>{M('save-as');await until(sheet);const s=$$('.sheet[open] select').at(-1);fill($$('.sheet[open] input')[0],'u2-flat');s.value='flat';s.dispatchEvent(new (W().Event)('change',{bubbles:true}));await zz(300);await press('저장');await until(()=>!sheet());await zz(1500);return[name(),dirty(),toast(),kinds()]});
