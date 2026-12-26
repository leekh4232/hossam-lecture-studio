const spy=[];const w0=W();const P=w0.Worker.prototype,pm=P.postMessage;const seen2=new WeakSet();
await open('/tmp/p1/doc/h4.pdf');const t0=performance.now();
const WP=W().Worker.prototype,opm=WP.postMessage;WP.postMessage=function(m,...a){if(!seen2.has(this)){seen2.add(this);this.addEventListener('message',e=>{const s=JSON.stringify(e.data,(k,v)=>v&&v.byteLength?'[b]':v);if(spy.want?.has(e.data.id))spy.push(['<',e.data.id,Math.round(performance.now()-t0),s.slice(0,120)])})}
 if(m&&/change|select/.test(JSON.stringify(m).slice(0,200))){(spy.want??=new Set()).add(m.id);spy.push(['>',m.id,Math.round(performance.now()-t0),JSON.stringify(m).slice(0,170)])}return opm.call(this,m,...a)};
const task=()=>new Promise(r=>{const c=new MessageChannel();c.port1.onmessage=r;c.port2.postMessage(0)});
tool('marker');await zz(200);$('[data-free="false"]').click();await zz(200);
const q={pointerType:'mouse'};const drag=async(a,b)=>{const go=async(t,m,at,o={})=>{ev(t,at,{...q,...o});ev(m,at,{...q,...o});await task()};
 await go('pointerdown','mousedown',xy(...a));for(let i=1;i<=6;i++)await go('pointermove','mousemove',xy(a[0]+(b[0]-a[0])*i/6,a[1]+(b[1]-a[1])*i/6),{on:pg()});await go('pointerup','mouseup',xy(...b),{buttons:0,on:pg()})};

const marks=()=>spy.filter(x=>x[0]==='>'&&x[3].includes('"op":"mark"')).length;let want=0,bad=[];
for(let r=0;r<9;r++){const from=spy.length;for(let i=0;i<40;i++){const y=(141+16*(i%8)+(i>>3)*2.1),w=[0,2,-2][r%3];spy.push(['drag',r,i,Math.round(performance.now()-t0),+y.toFixed(1)]);await drag([.16,y/842],[.36+.01*(i%8),(y+w)/842]);for(let k=0;k<(r*7+i)%4;k++)await task()}
 want+=40;let k=-1;await until(async()=>{const n=marks();if(n===k)return true;k=n;await zz(1100);return false},6000);
 if(marks()<want){bad.push([r,want,marks()]);if(bad.length<4)await say('빠짐'+r,spy.slice(from));want=marks()}}
await say('회차',[want,bad]);
