// 진짜 누름의 차례: 누름 → 칸이 초점을 잃음 → 놓음 → 그대로 남은 단추에만 click
const M=(t,el,x,y)=>el.dispatchEvent(new w.MouseEvent(t,{view:w,button:0,detail:1,bubbles:true,cancelable:true,clientX:x,clientY:y}));
// 윈도우: 창 안의 자리. 진짜 마우스 사건은 파이썬이 웹뷰에 넣음
const spot=(el)=>{el.scrollIntoView({block:'center'});const f=document.querySelector('#frames iframe.shown').getBoundingClientRect(),r=el.getBoundingClientRect();return [Math.round(f.left+r.left+Math.min(20,r.width/2)),Math.round(f.top+r.top+r.height/2)]};
const real=window.__log?async(el,hold=60)=>{el.scrollIntoView({block:'center'});const r=el.getBoundingClientRect(),x=r.left+Math.min(20,r.width/2),y=r.top+r.height/2,off=el.disabled;M('mousedown',el,x,y);const a=d.activeElement;if(a&&a!==d.body&&a!==el)a.blur();await sleep(hold);const t=d.elementFromPoint(x,y)??d.body;M('mouseup',t,x,y);if(el.isConnected&&!off&&(t===el||el.contains(t)))el.click();await sleep(700)}:async(el,hold=60)=>{const [x,y]=spot(el);await hand(`누름 ${x} ${y} ${hold}`);await sleep(700)};
const typing=(el,v)=>{el.focus();el.value=v;el.dispatchEvent(new w.Event('input',{bubbles:true}))};
await until(()=>now().hvDraft);await w.hvDraft;await until(()=>!$('stage').hidden);await sleep(500);const path=new URLSearchParams(w.location.search).get('path');
const rows=()=>all('#scenes button');const says=()=>all('[data-key=say]',$('panel'));
typing(says()[0],'첫 누름 문장입니다');await real(rows()[1]);ok('7','글을 친 뒤 장면 첫 누름',rows()[1].getAttribute('aria-current')==='true');await real(rows()[0]);ok('7','친 글이 남음',says()[0].value==='첫 누름 문장입니다');
typing(says()[0],'둘째 누름 문장입니다');await real(btn('저장',$('panel')));await sleep(800);ok('7','「저장」 첫 누름',(JSON.stringify(await file(path)).includes('둘째 누름')),status());
let n=says().length;typing(says()[0],'셋째 문장입니다');await real(btn('아래에 문장 더하기',$('panel')));ok('7','「아래에 문장 더하기」 첫 누름',says().length===n+1&&says()[0].value==='셋째 문장입니다',says().map(x=>x.value));
n=says().length;typing(says()[0],'넷째 문장입니다');await real(all('button',$('panel')).filter(b=>b.textContent==='문장 지우기')[1]);ok('7','「문장 지우기」 첫 누름',says().length===n-1&&says()[0].value==='넷째 문장입니다',says().map(x=>x.value));
typing(says()[0],'다섯째 문장입니다');if(btn('확인함',$('panel'))){await real(btn('확인함',$('panel')));ok('7','「확인함」 첫 누름',!btn('확인함',$('panel')))}
typing(F('note'),'여섯째');await real(btn('되돌리기',$('panel')));ok('7','「되돌리기」 첫 누름',F('note').value==='',F('note').value);
