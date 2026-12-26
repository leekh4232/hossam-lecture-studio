// 진짜 누름의 차례: 누름 → 칸이 초점을 잃음 → 놓음 → 그대로 남은 단추에만 click
const M=(t,el,x,y)=>el.dispatchEvent(new w.MouseEvent(t,{view:w,button:0,detail:1,bubbles:true,cancelable:true,clientX:x,clientY:y}));
// 윈도우: 창 안의 자리. 진짜 마우스 사건은 파이썬이 웹뷰에 넣음
const spot=(el)=>{el.scrollIntoView({block:'center'});const f=document.querySelector('#frames iframe.shown').getBoundingClientRect(),r=el.getBoundingClientRect();return [Math.round(f.left+r.left+Math.min(20,r.width/2)),Math.round(f.top+r.top+r.height/2)]};
const real=window.__log?async(el,hold=60)=>{el.scrollIntoView({block:'center'});const r=el.getBoundingClientRect(),x=r.left+Math.min(20,r.width/2),y=r.top+r.height/2,off=el.disabled;M('mousedown',el,x,y);const a=d.activeElement;if(a&&a!==d.body&&a!==el)a.blur();await sleep(hold);const t=d.elementFromPoint(x,y)??d.body;M('mouseup',t,x,y);if(el.isConnected&&!off&&(t===el||el.contains(t)))el.click();await sleep(700)}:async(el,hold=60)=>{const [x,y]=spot(el);await hand(`누름 ${x} ${y} ${hold}`);await sleep(700)};
const typing=(el,v)=>{el.focus();el.value=v;el.dispatchEvent(new w.Event('input',{bubbles:true}))};
await until(()=>now().hvLesson);await w.hvLesson.opened;await until(()=>!$('stage').hidden);await sleep(1200);
const tabs=()=>hvShell.tabs(),T=(i)=>d.querySelector(`[data-tab="${tabs()[i].id}"]`),shown=()=>tabs().findIndex(t=>t.shown);say('   탭',tabs().length,shown());
const home=shown(),other=home?0:1,back=async()=>{hvShell.showTab(tabs()[home].id);await sleep(500);now()};
// 탭 줄은 드러난 문서의 것: 칸에 글을 치고 다른 탭을 누름
$('edit').click();await sleep(400);typing(F('chapter'),'탭 누름');const old=T(other);await real(T(other),200);ok('4','글 칸에서 다른 탭 첫 누름',shown()===other,'단추가 바뀜',!old.isConnected);await back();ok('4','친 글이 남음',F('chapter').value==='탭 누름');
F('chapter').focus();await real(T(other),150);ok('4','치지 않고 초점만 있을 때',shown()===other);await back();d.activeElement.blur();
await real(T(other));ok('4','초점이 없을 때',shown()===other);await back();
const row=$('look-tabs');K(T(home),'ArrowLeft');ok('4','화살표로 옮기기',d.activeElement===T(home-1),d.activeElement.className);row.style.cssText='flex:none;width:120px;overflow-x:auto';
const s0=row.scrollLeft;row.dispatchEvent(new w.WheelEvent('wheel',{deltaY:row.scrollLeft>20?-60:60,bubbles:true}));await sleep(200);ok('4','탭 줄 넘기기',row.scrollLeft!==s0,s0,row.scrollLeft,row.scrollWidth,row.clientWidth);
const M1=(t,b)=>T(other).dispatchEvent(new w.MouseEvent(t,{view:w,button:b,bubbles:true,cancelable:true}));let n=tabs().length;M1('mousedown',1);M1('mouseup',1);M1('auxclick',1);await sleep(300);say('   가운데 단추 뒤 탭 수',n,tabs().length,'드러난 것',shown()===home);
n=tabs().length;const gone=tabs().at(-1).id===tabs()[home].id?tabs()[0].id:tabs().at(-1).id;typing(F('chapter'),'닫기 누름');await real(d.querySelector(`[data-tab="${gone}"] .x`),200);await until(()=>tabs().length===n-1,3000);ok('4','다른 탭의 × 첫 누름',tabs().length===n-1&&!tabs().some(t=>t.id===gone)&&tabs().some(t=>t.dirty),tabs().map(t=>[t.name,t.shown]));
// 6번과 1번. 닫는 탭을 먼저 드러내는 것은 원래 차례라 강의 탭으로 돌아옴
hvShell.showTab(tabs().find(t=>t.dirty).id);await sleep(500);now();const st=()=>all('ol li button',$('panel'));if(!F('do')){st()[0].click();await sleep(300)}typing(F('start_ms'),'400');await real(st()[0]);ok('6','시각을 고친 뒤 목록 첫 누름으로 고름 풀기',!F('do')&&/0\.4초/.test(st()[0].textContent),st()[0].textContent);
const go=async(i)=>{$('scenes').selectedIndex=i;$('scenes').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(300)};await go(1);await real([...all('.choice button',$('panel'))][1]);ok('1','정답이던 보기를 지움',F('answer').value==='');F('answer').focus();F('answer').value='1';F('answer').dispatchEvent(new w.Event('change',{bubbles:true}));await sleep(500);ok('1','다시 고른 정답이 보임',F('answer').value==='1'&&F('answer').options.length===2,F('answer').value);
await go(0);
// 2번: 장면이 바뀌는 순간의 누름
const c0=$('scenes').options.length;$('at').value='0';await go(0);const b=btn('장면 지우기',$('panel'));b.scrollIntoView({block:'center'});const r=b.getBoundingClientRect();if(window.__log)M('mousedown',b,r.left+5,r.top+5);else await hand('내림 '+spot(b).join(' '));$('after').click();await sleep(200);if(window.__log)M('mouseup',d.elementFromPoint(r.left+5,r.top+5)??d.body,r.left+5,r.top+5);else await hand('올림');await sleep(500);ok('2','장면이 바뀐 뒤 놓은 누름은 먹지 않음',$('scenes').options.length===c0&&$('scenes').selectedIndex===1,$('scenes').options.length);
