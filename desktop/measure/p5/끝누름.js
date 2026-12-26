// 진짜 누름의 차례: 누름 → 칸이 초점을 잃음 → 놓음 → 그대로 남은 단추에만 click
const M=(t,el,x,y)=>el.dispatchEvent(new w.MouseEvent(t,{view:w,button:0,detail:1,bubbles:true,cancelable:true,clientX:x,clientY:y}));
// 윈도우: 창 안의 자리. 진짜 마우스 사건은 파이썬이 웹뷰에 넣음
const spot=(el)=>{el.scrollIntoView({block:'center'});const f=document.querySelector('#frames iframe.shown').getBoundingClientRect(),r=el.getBoundingClientRect();return [Math.round(f.left+r.left+Math.min(20,r.width/2)),Math.round(f.top+r.top+r.height/2)]};
const real=window.__log?async(el,hold=60)=>{el.scrollIntoView({block:'center'});const r=el.getBoundingClientRect(),x=r.left+Math.min(20,r.width/2),y=r.top+r.height/2,off=el.disabled;M('mousedown',el,x,y);const a=d.activeElement;if(a&&a!==d.body&&a!==el)a.blur();await sleep(hold);const t=d.elementFromPoint(x,y)??d.body;M('mouseup',t,x,y);if(el.isConnected&&!off&&(t===el||el.contains(t)))el.click();await sleep(700)}:async(el,hold=60)=>{const [x,y]=spot(el);await hand(`누름 ${x} ${y} ${hold}`);await sleep(700)};
const typing=(el,v)=>{el.focus();el.value=v;el.dispatchEvent(new w.Event('input',{bubbles:true}))};
await until(()=>now().hvLesson);await w.hvLesson.opened;await until(()=>!$('stage').hidden);await sleep(500);const path=new URLSearchParams(w.location.search).get('path');
const list=()=>all('ol li button',$('panel')).map(b=>b.textContent);const errs=()=>all('.errors li',$('panel')).map(x=>x.textContent);const at=()=>$('scenes').selectedIndex;
const seek=async(t)=>{$('at').value=String(t);$('at').dispatchEvent(new w.Event('input',{bubbles:true}));$('at').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(300)};
const go=async(i)=>{$('scenes').selectedIndex=i;$('scenes').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(300)};
$('edit').click();await sleep(400);
// 5번: 장면 끝에 끝나는 판서
await put('tail_ms','0');all('ol li button',$('panel'))[0].click();await sleep(300);await put('start_ms','5000');
if(F('start_ms')){all('ol li button',$('panel'))[0].click();await sleep(300)}
await go(0);all('ol li button',$('panel'))[0].click();await sleep(400);ok('5','목록에서 골라도 그 장면에 남음',at()===0&&!!$('panel').querySelector('.picked [data-key=do]'),at(),list());

// 반쯤 그려진 때를 찾아 그 테두리 자리를 누르고 끎
await go(0);if(!F('do')){all('ol li button',$('panel'))[0].click();await sleep(300)}
let box=null;for(let t=5310;t<9000&&!box;t+=20){await seek(t);if(at()!==0)break;if(!F('do')){all('ol li button',$('panel'))[0].click();await sleep(100);if(at()!==0)await go(0);await seek(t)}const f=$('marks').querySelector('.frame');if(f){const r=f.getBoundingClientRect(),l=$('marks').getBoundingClientRect();box=[(r.left+r.width/2-l.left)/l.width,(r.top+r.height/2-l.top)/l.height,t]}}
box??=[.2,.25,5350];await go(0);if(F('do')){all('ol li button',$('panel'))[0].click();await sleep(300)}await seek(box[2]+100);say('   끌기 전',at(),box,list());await dragTo([box[0],box[1]],[box[0]+.15,box[1]+.2],{altKey:true});await sleep(500);ok('5','반쯤 그려진 판서를 끌어도 빈 판서가 없음',at()===0&&!errs().length&&!list().some(x=>/undefined/.test(x)),at(),list(),errs());ok('5','끌어 옮겨짐',at()===0&&/자리|^1\. 네모( ·|$)/.test(list()[0]),list());
await go(1);say('   둘째 장면',errs(),list());await go(2);say('   셋째',list());await go(0);
// 7번
if(F('do')){all('ol li button',$('panel'))[0].click();await sleep(200)}
w.viewerMenu.save();await until(()=>w.hvLesson.unsaved()===null,5000);await sleep(300);
typing(F('chapter'),'첫 누름');await real(btn('저장',$('panel')));await sleep(500);ok('7','글을 친 뒤 「저장」 첫 누름',(await file(path)).scenes[0].chapter==='첫 누름',status());
w.viewerMenu.save();await until(()=>w.hvLesson.unsaved()===null,5000);await sleep(300);
typing(F('chapter'),'둘째 누름');const c0=all('[data-key^=caption-start]',$('panel')).length;await real(btn('자막 더하기',$('panel')));ok('7','「자막 더하기」 첫 누름과 친 글',all('[data-key^=caption-start]',$('panel')).length===c0+1&&F('chapter').value==='둘째 누름');
typing(F('chapter'),'셋째 누름');await real(btn('되돌리기',$('panel')));ok('7','「되돌리기」 첫 누름',F('chapter').value==='둘째 누름',F('chapter').value);
typing(F('chapter'),'넷째 누름');await real(all('ol li button',$('panel'))[0]);ok('7','판서 목록 첫 누름',!!F('do'));
typing(F('start_ms'),'300');await real(all('button',$('panel')).find(b=>b.textContent.startsWith('지금 시각')));say('   지금 시각',list()[0]);
typing(F('chapter'),'다섯째');await real(all('ol li button',$('panel'))[0]);if(!F('do')){all('ol li button',$('panel'))[0].click();await sleep(400)}const fb=$('marks').querySelector('.frame').getBoundingClientRect(),lb=$('marks').getBoundingClientRect(),pt=[(fb.left+fb.width/2-lb.left)/lb.width,(fb.top+fb.height/2-lb.top)/lb.height];all('ol li button',$('panel'))[0].click();await sleep(300);const shut=!F('do');typing(F('chapter'),'여섯째');P('pointerdown',...pt);await sleep(200);P('pointerup',...pt);await sleep(500);ok('7','글을 친 뒤 화면의 판서 첫 누름',shut&&!!F('do')&&F('chapter').value==='여섯째',shut,pt);
const L=()=>list()[0];all('ol li button',$('panel'))[0].click();await sleep(300);const u0=JSON.stringify((await 0,$('marks').innerHTML));typing(F('chapter'),'여섯째 끌기');P('pointerdown',...pt,{altKey:true});P('pointermove',pt[0]+.1,pt[1]+.1);P('pointerup',pt[0]+.1,pt[1]+.1);await sleep(900);const fc=$('marks').querySelector('.frame')?.getBoundingClientRect();ok('7','글을 친 뒤 화면의 판서 첫 끌기',fc&&Math.hypot(fc.left-fb.left,fc.top-fb.top)>10,L(),errs());
typing(F('chapter'),'일곱째');await real(F('quiz').parentElement);say('   문제 칸(라벨)',!!F('question'));typing(F('chapter'),'여덟째');await real(F('quiz'));say('   문제 칸(상자)',!!F('question'));
typing(F('chapter'),'같은 글');F('chapter').value='여덟째';await real(btn('저장',$('panel')));await until(()=>w.hvLesson.unsaved()===null,3000);say('   단추',btn('저장',$('panel')).disabled,F('chapter').value,!!dlg(),dlg()?.textContent);ok('7','오류 없이 저장',!errs().length&&w.hvLesson.unsaved()===null,status(),errs());
typing(F('chapter'),'아홉째');const s0=F('chapter');const sel=(F('do')||all('ol li button',$('panel'))[0].click(),await sleep(300),F('do'));if(sel){typing(F('chapter'),'열째');sel.focus();await sleep(500);ok('7','글을 친 뒤 고르는 칸이 그대로 남음',sel.isConnected&&d.activeElement===sel);sel.value='circle';sel.dispatchEvent(new w.Event('change'));await sleep(500);ok('7','그 칸에서 고른 것',list()[0].startsWith('1. 동그라미')||/원|동그/.test(list()[0]),list()[0],F('chapter').value)}
