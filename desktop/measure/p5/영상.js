const head=()=>document.querySelector('.hv-making b')?.textContent;
const ready=async()=>{await until(()=>now().hvLesson);await w.hvLesson.opened;await until(()=>!$('stage').hidden);await sleep(400)};
await ready();const path=new URLSearchParams(w.location.search).get('path');
const begin=async(cap)=>{press('영상 만들기…');const x=await until(()=>document.querySelector('dialog.hv-pick[open]'));x.querySelector('input').checked=cap;x.querySelector('[value=start]').click()};
$('make').click();let x=await until(()=>document.querySelector('dialog.hv-pick[open]'));ok(236,'영상 만들기 창',!!x,x?.querySelector('p').textContent);x.querySelector('[value=cancel]').click();await sleep(200);ok(236,'취소하면 닫힘',!document.querySelector('dialog.hv-pick'));
await begin(true);await until(()=>head()==='영상 만드는 중');say('   ',head());document.querySelector('.hv-making [value=end]').click();await until(()=>head()!=='영상 만드는 중',8000);ok(237,'만들기 취소',head()==='영상 만들기를 취소했습니다',head());
await begin(false);await until(()=>head()==='영상을 저장했습니다'||head()==='영상을 만들지 못했습니다',40000);ok(237,'영상 만들기',head()==='영상을 저장했습니다',document.querySelector('.hv-making span').textContent);
document.querySelector('.hv-making [value=finish]').click();const fin=()=>$('finish');await until(()=>!fin().hidden);ok(217,'완성본 확인',!fin().hidden);
const st=()=>fin().querySelector('[role=status]').textContent;const v=fin().querySelector('video');await until(()=>v.readyState>=2,8000);ok(238,'영상을 읽음',v.readyState>=2&&v.duration>5,v.duration,v.videoWidth,v.error?.message);
const ti=fin().querySelector('aside input');const set=(el,t)=>{el.value=t;el.dispatchEvent(new w.Event('input',{bubbles:true}))};
set(ti,'고친 제목');set(fin().querySelector('textarea'),'고친 설명\n00:00 처음');await sleep(1500);const s1=await inv('finish_standing',{path});ok(239,'제목과 설명 저장',s1.about.startsWith('고친 제목\n'),st());
set(ti,'가'.repeat(101));await sleep(900);ok(239,'100자가 넘으면 승인 못 함',btn('승인…',fin()).disabled,all('.errors li',fin()).map(e=>e.textContent));set(ti,'고친 제목');await sleep(900);
const img=fin().querySelector('img.cover'),c0=img.src;v.currentTime=3;await sleep(600);press('영상의 지금 화면을 표지로',fin());await until(()=>img.src!==c0);ok(240,'표지 바꾸기',img.src!==c0&&(await until(()=>img.naturalWidth>0)),img.naturalWidth);
const sc=()=>all('ol.scenes>li',fin());sc()[2].querySelector('.line button').click();await sleep(400);ok(238,'장면을 누르면 그 자리로',v.currentTime>2,v.currentTime);
sc()[2].querySelector('input').click();await until(()=>btn('편집으로',fin()));ok(241,'고칠 장면이면 승인 못 함',btn('승인…',fin()).disabled,st());press('편집으로',fin());await sleep(500);ok(241,'편집으로',fin().hidden&&!$('panel').hidden&&$('scenes').selectedIndex===2);
$('edit').click();await w.hvLesson.finish();await sleep(500);sc()[2].querySelector('input').click();await until(()=>!btn('승인…',fin()).disabled);press('승인…',fin());const h=await answer('승인');await until(()=>btn('승인…',fin()).hidden);ok(238,'승인',btn('승인…',fin()).hidden,h,st());
set(ti,'또 고침');await sleep(1500);ok(238,'글을 고치면 승인이 풀림',!btn('승인…',fin()).hidden,st());set(ti,'고친 제목');await sleep(1500);say('   되돌리면',st());
press('유튜브에 올리기…',fin());await sleep(2000);{const l=await wins();ok(242,'올리기 창',l.some(x=>x.includes('youtube')),l)}
