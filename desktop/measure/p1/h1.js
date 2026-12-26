await open('/tmp/p1/doc/h1.pdf');const hs=()=>$$('.hit[data-kind=Highlight]').map(h=>{const p=pg().getBoundingClientRect(),r=h.getBoundingClientRect();return[(r.top-p.top)/p.height*842,(r.bottom-p.top)/p.height*842,(r.right-p.left)/p.width*595]});
tool('marker');await zz(200);$('[data-free="false"]').click();await zz(200);
const drew=[];for(let r=0;r<20;r++)for(let i=0;i<4;i++){const y=(141+16*i+r*.8),x1=.35+.02*r;const t=performance.now();mdrag([.13,y/842],[x1,(y+(r%3-1)*2)/842]);drew.push([r,i,+y.toFixed(1),+(x1*595).toFixed(0),Math.round(t)]);await zz([0,0,16,40,100][r%5])}
let c=-1;await until(async()=>{const n=hs().length;if(n===c&&n>0)return true;c=n;await zz(1500);return false},20000);
await T('형광펜 80번',()=>{const got=hs();return[drew.length,got.length,drew.filter(([,,y,x])=>!got.some(g=>Math.abs(g[2]-x)<7&&y>g[0]-4&&y<g[1]+4))]});
tool('pen');await zz(200);const c0=()=>$$('.hit[data-kind=Ink] path').reduce((a,p)=>a+(p.getAttribute('d').split('M').length-1),0);
for(let r=0;r<30;r++)for(let i=0;i<4;i++){line([.1+.2*i,.05+r*.012],[.25+.2*i,.05+r*.012],{pointerId:r*4+i+2});await zz([0,0,16,40,100][r%5])}
c=-1;await until(async()=>{const n=c0();if(n===c&&n>0)return true;c=n;await zz(1500);return false},20000);
await T('펜 120번',()=>[c0(),$$('.hit[data-kind=Ink]').length]);
await T('저장',async()=>[await saveNow(),errs]);
