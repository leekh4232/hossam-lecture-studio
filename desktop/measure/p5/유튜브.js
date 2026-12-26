const head=()=>document.querySelector('.hv-making b')?.textContent;
const ready=async()=>{await until(()=>now().hvLesson);await w.hvLesson.opened;await until(()=>!$('stage').hidden);await sleep(400)};
await ready();const path=new URLSearchParams(w.location.search).get('path');
const begin=async(cap)=>{press('영상 만들기…');const x=await until(()=>document.querySelector('dialog.hv-pick[open]'));x.querySelector('input').checked=cap;x.querySelector('[value=start]').click()};
await begin(false);await until(()=>head()==='영상을 저장했습니다',40000);document.querySelector('.hv-making [value=finish]').click();const fin=()=>$('finish');await until(()=>!fin().hidden);await until(()=>fin().querySelector('video').readyState>=2);await until(()=>!btn('승인…',fin()).disabled);press('승인…',fin());await answer('승인');await until(()=>btn('승인…',fin()).hidden);
press('유튜브에 올리기…',fin());await until(async()=>(await wins())?.find(l=>l.includes('youtube')));await sleep(1200);if(window.__log)await inv('test_window',{label:'youtube',script:window.__yt,after:60000,path:'/tmp/hvrun/p5/yt.png'})
else say('   끝',await hand('가짜유튜브',90000));