await inv('store_put',{name:'app',value:{id:'record',value:{synthetic:true}}});await sleep(1500);
hvShell.openSettings('options.html#sec-voice');const docs=(top=document)=>[top,...[...top.querySelectorAll('iframe')].flatMap(f=>f.contentDocument?docs(f.contentDocument):[])];
const o=await until(()=>docs().find(x=>x.querySelector('#sec-voice .lrow')));const sec=o.querySelector('#sec-voice');const b=(t)=>[...sec.querySelectorAll('button')].find(x=>x.textContent===t);const row=()=>[...sec.querySelectorAll('.lrow')].at(-1).textContent;
ok(264,'모델 줄',sec.querySelectorAll('.lrow').length===4,[...sec.querySelectorAll('.lrow')].map(x=>x.textContent));
const start=async()=>{(b('녹음…')??b('다시 녹음…')).click();const m=await until(()=>docs().map(x=>x.querySelector('dialog.hv-rec-pick[open]')).find(Boolean));m.querySelector('[value=start]').click();return until(()=>b('읽기 시작'))};
ok(265,'녹음 화면',!!(await start()));b('읽기 시작').click();await until(()=>b('다 읽음'));await sleep(2000);b('다 읽음').click();await until(()=>/남기지 않았습니다/.test(sec.textContent));ok(265,'짧으면 남기지 않음',/읽은 길이가/.test(sec.textContent),[...sec.querySelectorAll('[role=status]')].at(-1).textContent);
await until(()=>b('읽기 시작')||b('취소'));b('읽기 시작').click();await until(()=>b('다 읽음'));await sleep(7000);b('다 읽음').click();await until(()=>b('듣기'),6000);ok(265,'녹음 남김',!!b('듣기'),row(),[...sec.querySelectorAll('[role=status]')].at(-1).textContent);
const wav=await inv('voice_own_sound').catch(String);ok(265,'듣기의 소리',wav.byteLength>200000,wav.byteLength??wav);
