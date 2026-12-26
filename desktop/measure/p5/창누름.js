// 진짜 누름의 차례: 누름 → 칸이 초점을 잃음 → 놓음 → 그대로 남은 단추에만 click
const M=(t,el,x,y)=>el.dispatchEvent(new w.MouseEvent(t,{view:w,button:0,detail:1,bubbles:true,cancelable:true,clientX:x,clientY:y}));
// 윈도우: 창 안의 자리. 진짜 마우스 사건은 파이썬이 웹뷰에 넣음
const spot=(el)=>{el.scrollIntoView({block:'center'});const f=document.querySelector('#frames iframe.shown').getBoundingClientRect(),r=el.getBoundingClientRect();return [Math.round(f.left+r.left+Math.min(20,r.width/2)),Math.round(f.top+r.top+r.height/2)]};
const real=window.__log?async(el,hold=60)=>{el.scrollIntoView({block:'center'});const r=el.getBoundingClientRect(),x=r.left+Math.min(20,r.width/2),y=r.top+r.height/2,off=el.disabled;M('mousedown',el,x,y);const a=d.activeElement;if(a&&a!==d.body&&a!==el)a.blur();await sleep(hold);const t=d.elementFromPoint(x,y)??d.body;M('mouseup',t,x,y);if(el.isConnected&&!off&&(t===el||el.contains(t)))el.click();await sleep(700)}:async(el,hold=60)=>{const [x,y]=spot(el);await hand(`누름 ${x} ${y} ${hold}`);await sleep(700)};
const typing=(el,v)=>{el.focus();el.value=v;el.dispatchEvent(new w.Event('input',{bubbles:true}))};

await until(()=>now().hvLesson);await w.hvLesson.opened;await until(()=>!$('stage').hidden);await sleep(800);await hand('앞으로');
const go=async(i)=>{$('scenes').selectedIndex=i;$('scenes').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(300)};const st=()=>all('ol li button',$('panel'));const saved=async()=>{w.viewerMenu.save();await until(()=>w.hvLesson.unsaved()===null,5000);return file(new URLSearchParams(w.location.search).get('path'))};
$('edit').click();await sleep(500);
// P5-12: 정답이던 2번 보기를 지우고, 펼친 목록에서 글쇠로 1번을 다시 고름
await go(1);say('   보기',all('.choice',$('panel')).length,F('answer').value);await real(all('.choice button',$('panel'))[1]);ok('12','정답이던 보기를 지움',F('answer').value==='',F('answer').value);
await real(F('answer'));const op=F('answer');ok('12','정답 칸을 누름',d.activeElement===op,d.activeElement?.outerHTML.slice(0,80));await hand('찍기 정답목록');await hand('글쇠 up');await hand('글쇠 up');await hand('글쇠 enter');await sleep(800);const v=F('answer').value;await hand('찍기 정답고름');ok('12','고른 정답이 그대로 보임',v==='1'&&F('answer').selectedOptions[0]?.textContent==='1번',v,all('option',F('answer')).map(o=>o.textContent));const f1=await saved();ok('12','보이는 정답과 저장된 정답이 같음',String(f1.scenes[1].quiz.answer)===F('answer').value,f1.scenes[1].quiz.answer);
// 글을 친 직후 고르는 칸을 처음 누름: 목록이 펼쳐진 채 남아 고를 수 있어야 함
await go(0);if(!F('do')){await real(st()[0])}ok('16','판서 고르기',!!F('do'));typing(F('chapter'),'고르는 칸 누름');const sel=F('do'),was=sel.value;await real(sel);ok('11','글을 친 뒤 고르는 칸이 남음',sel.isConnected&&d.activeElement===sel);await hand('찍기 종류목록');await hand('글쇠 up');await hand('글쇠 enter');await sleep(800);ok('11','펼친 목록에서 고름',F('do').value!==was&&F('chapter').value==='고르는 칸 누름',was,F('do').value);
// P5-16
typing(F('start_ms'),'400');await real(st()[0]);ok('16','시각을 고친 뒤 목록 첫 누름',!F('do')&&/0\.4초/.test(st()[0].textContent),st()[0].textContent);await saved();
// P5-13: 재생 중 장면이 넘어가는 동안 누르고 있음
const ids=()=>all('option',$('scenes')).map(o=>o.textContent).join(),n0=ids(),seek=async(t)=>{$('at').value=String(t);$('at').dispatchEvent(new w.Event('input',{bubbles:true}));$('at').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(200)};
await go(2);const start=+$('at').value;await go(3);const end=+$('at').value;for(const what of ['장면 지우기','뒤로']){await seek(Math.max(start,end-1800));const b=btn(what,$('panel')),[x,y]=spot(b);K(d.body,' ');await sleep(100);const from=$('scenes').selectedIndex;await hand(`내림 ${x} ${y}`);const during=$('scenes').selectedIndex;await until(()=>$('scenes').selectedIndex===3,5000);await sleep(100);await hand('올림');await sleep(600);ok('13','장면이 바뀐 뒤 놓은 「'+what+'」는 먹지 않음',from===2&&during===2&&$('scenes').selectedIndex===3&&ids()===n0,from,during,$('scenes').selectedIndex,ids());if($('play').textContent==='일시 정지')K(d.body,' ');await sleep(200)}
