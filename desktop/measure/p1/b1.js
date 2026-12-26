await open('/tmp/p1/doc/big.pdf');await zz(1500);
await T('350MB 열기',()=>[$('#doc-sub').textContent,$$('#pages .page').length]);
await T('펜과 저장',async()=>{tool('pen');await zz(300);line([.1,.05],[.5,.05]);await zz(2500);const t=Date.now();const r=await saveNow();return[r,Date.now()-t]});
await T('지우고 저장',async()=>{tool('eraser');await zz(300);line([.3,.04],[.3,.06]);await zz(2500);const t=Date.now();const r=await saveNow();await until(()=>!dirty()||sheet(),20000);return[kinds(0),r,Date.now()-t,toast(),dirty()]});
await T('이어서 펜과 저장',async()=>{tool('pen');await zz(300);line([.1,.08],[.5,.08]);await zz(2500);const r=await saveNow();return[r,kinds(0)]});
