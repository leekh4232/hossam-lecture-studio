await open('/tmp/p1/doc/real.pdf');tool('marker');await zz(300);$('[data-free="false"]').click();await zz(300);
const n=async k=>{let l=-1;await until(async()=>{const v=kinds(0).filter(x=>x===k).length;if(v===l)return true;l=v;await zz(900);return false},9000);return l};
const L=(i,w)=>[...at(xy(.17,(141+16*i)/842)),...at(xy(.37+.01*(i%5),(141+16*i+w)/842))];
await T('진짜 마우스로 형광펜',async()=>{const r=[];for(const w of[0,3,-3,6]){const v=await n('Highlight');const l=[];for(let i=0;i<8;i++)l.push(L(i,w));await rdrag(l);r.push(await n('Highlight')-v);for(let i=0;i<8;i++){M('undo');await zz(150)}await zz(500)}return r});
await T('두 번 눌러 낱말, 바로 다음 줄',async()=>{const v=await n('Highlight');await br('clicks',[...at(xy(.2,141/842)),2]);await rdrag([L(2,0)]);return[v,await n('Highlight')]});
await T('진짜 마우스로 펜 30번',async()=>{tool('pen');await zz(300);const l=[];for(let i=0;i<30;i++)l.push([...at(xy(.12+.02*i,.06)),...at(xy(.13+.02*i,.1))]);await rdrag(l);await zz(2500);return $$('.hit path').map(p=>p.getAttribute('d').split('M').length-1)});
await T('저장',saveNow);
