// 8 자유·색, 9 세 번 누르기, 10 도형을 칸 위에서
await open('/tmp/p1/doc/h1.pdf');tool('marker');await zz(300);$('[data-free="false"]').click();await zz(300);
const n=()=>kinds(0).filter(k=>k==='Highlight').length;const boxes=()=>$$('.hit').filter(h=>h.dataset.kind==='Highlight').map(h=>[Math.round(parseFloat(h.style.left)*10)/10,Math.round(parseFloat(h.style.width)*10)/10]);
const Y=k=>(146+16*k)/842;
await T('끌고 바로 자유',async()=>{const a=n();mdrag([.16,Y(0)],[.4,Y(0)]);$('[data-free="true"]').click();await zz(1200);const b=n();$('[data-free="false"]').click();await zz(200);return[a,b]});
const sws=()=>$$('#strip > .sw');
const colorAt=async(fx,fy)=>{const c=pg().querySelector('canvas'),g=c.getContext('2d');const d=g.getImageData(c.width*fx|0,c.height*fy|0,1,1).data;return[...d].slice(0,3)};
await T('끌고 바로 색',async()=>{sws()[0].click();await zz(200);mdrag([.16,Y(1)],[.4,Y(1)]);sws()[2].click();await zz(1200);const first=await colorAt(.2,(146+16-6.5)/842);mdrag([.16,Y(2)],[.4,Y(2)]);await zz(1200);const later=await colorAt(.2,(146+32-6.5)/842);sws()[0].click();await zz(200);return[n(),first,later]});
const multi=async(at,times,gap)=>{for(let d=1;d<=times;d++){const c=xy(...at),t=D().elementFromPoint(c.clientX,c.clientY),q={pointerType:'mouse',detail:d,on:t};ev('pointerdown',c,{...q,detail:0});ev('mousedown',c,q);ev('pointerup',c,{...q,detail:0,buttons:0});ev('mouseup',c,{...q,buttons:0});ev('click',c,{...q,buttons:0});if(d<times)await zz(gap)}};
let k=4;for(const gap of [0,40,120,250,400,700,120,400])await T('세 번 누르기 '+gap,async()=>{const a=n();await multi([.25,Y(k)],3,gap);await zz(1300);const b=boxes().at(-1);const c=n();M('undo');await zz(700);const u=n();M('redo');await zz(700);k+=2;return[a,c,b,'취소',u,n(),$('.selbox')?.className??null]});
await T('다른 자리를 빠르게',async()=>{const a=n();await multi([.25,Y(k)],2,100);await zz(150);mclick([.4,Y(k)]);await zz(1200);const c=n();k+=2;return[a,c]});
await T('두 번 누르기',async()=>{const a=n();await multi([.25,Y(k)],2,100);await zz(1200);k+=2;return[a,n(),boxes().at(-1)]});
await T('두 번 누르고 1초 뒤 그 칠을 누름',async()=>{await zz(300);mclick([.25,Y(k-2)]);await zz(700);return[n(),$('.selbox')?.className??null]});
await T('저장',saveNow);
await open('/tmp/p1/doc/form.pdf');
await T('도형을 양식 칸 위에서',async()=>{const r=[];const f=$$('.field')[0].getBoundingClientRect(),p=pg().getBoundingClientRect();const a=[(f.left+f.width/2-p.left)/p.width,(f.top+f.height/2-p.top)/p.height];for(const s of ['Square','Circle','Line']){$(`#shape-menu [data-shape=${s}]`).click();tool('shape');await zz(200);$('#shape-menu').hidePopover?.();mdrag(a,[a[0]+.2,a[1]+.1]);await zz(900);r.push(kinds(0).at(-1))}return[r,D().activeElement.tagName]});
await T('보기에서는 칸을 누름',async()=>{await mode('view');const f=$$('.field')[0];const c=center(f);return D().elementFromPoint(c.clientX,c.clientY)===f});
const file=async(c)=>{const cv=document.createElement('canvas');cv.width=60;cv.height=60;const g=cv.getContext('2d');g.fillStyle=c;g.fillRect(0,0,60,60);const b=await new Promise(r=>cv.toBlob(r));return new (W().File)([await b.arrayBuffer()],c+'.png',{type:'image/png'})};
await T('칸 채우고 취소하고 다시 채움',async()=>{const F=()=>$$('.field').find(f=>f.tagName!=='BUTTON'&&f.type!=='checkbox');const put=async v=>{const f=F();f.focus();f.value=v;f.dispatchEvent(new (W().Event)('change',{bubbles:true}));f.blur();await zz(900)};await put('이영희 abc');M('undo');await zz(800);await put('이영희 abc');return[F().value,await saveNow()]});
