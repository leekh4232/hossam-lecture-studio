await open('/tmp/p1/doc/pens.pdf');const ink=()=>kinds(0);
const dark=async(y)=>{const c=pg().querySelector('canvas');const g=c.getContext('2d');const w=c.width,h=c.height;const d=g.getImageData(w*.15|0,h*(y-.02)|0,w*.5|0,h*.06|0).data;let n=0;for(let i=0;i<d.length;i+=4)if(d[i]<200)n++;return n};
const Y=k=>(340+80*k)/842;const all=async()=>[await dark(Y(0)),await dark(Y(1)),await dark(Y(2)),await dark(Y(3))];
await T('Android의 펜 네 가지',async()=>[ink(),await all()]);
await T('한 획만 지우고 나머지 그대로',async()=>{tool('eraser');await zz(300);const v=await all();line([.3,Y(0)+.03],[.3,Y(0)+.045]);await zz(1200);return[v,await all(),ink()]});
await T('저장하고 다시 엶',async()=>{const r=await saveNow();await sh('cp /tmp/p1/doc/pens.pdf /tmp/p1/doc/pens-saved.pdf');await open('/tmp/p1/doc/pens-saved.pdf');return[r,await all()]});
