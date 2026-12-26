window.P=(()=>{
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const mac=navigator.userAgent.includes('Macintosh');
// 맥의 숨은 창은 화면 갱신이 멈추므로 타이머로 대신함
const wake=w=>{ if(mac&&w&&!w.__woke){w.__woke=1;try{Object.defineProperty(w.document,'hidden',{configurable:true,get:()=>false});const st=w.document.createElement('style');st.textContent='*,*::before,*::after{transition:none!important}';w.document.head.append(st)}catch{}const m=new Map();let n=1e6;w.requestAnimationFrame=f=>{const id=++n;m.set(id,w.setTimeout(()=>{m.delete(id);f(w.performance.now())},16));return id};w.cancelAnimationFrame=id=>{w.clearTimeout(m.get(id));m.delete(id)}}return w};
wake(window);
const frame=()=>document.querySelector('#frames iframe.shown');
const v=()=>wake(frame().contentWindow);
const d=()=>v().document;
const q=s=>d().querySelector(s);
// 운영체제의 물음에 답함: 앱이 묻는 길(ipc)을 가로챔
const said=[],answers=[];
const real=window.fetch;
window.fetch=async(url,init)=>{
  const u=decodeURIComponent(String(url));
  const m=/(plugin:dialog\|\w+|pick_save|pick_open\w*|pick_folder\w*)$/.exec(u.split('?')[0]);
  if(m){ let b=init&&init.body; try{b=JSON.parse(typeof b==='string'?b:new TextDecoder().decode(b))}catch{}
    const text=(b&&(b.message||b.name))||''; const a=answers.find(a=>new RegExp(a[0],'s').test(m[1]+' '+text));
    said.push([m[1],text,b&&b.buttons]);
    { const val=!a?(m[1]==='plugin:dialog|message'?'Cancel':null):(typeof a[1]==='function'?a[1](b):a[1]); return new Response(JSON.stringify(val===undefined?null:val),{status:200,headers:{'Tauri-Response':'ok','Content-Type':'application/json'}}) }
  }
  return real(url,init)};
const press=(w,type,x)=>new w.PointerEvent(type,{bubbles:true,cancelable:true,composed:true,pointerId:9,pointerType:'pen',isPrimary:true,button:0,buttons:type==='pointerup'?0:1,clientX:x[0],clientY:x[1],pressure:.5});
const P={sleep,v,d,q,said,frame,
 answer(re,val){answers.unshift([re,val]);return 1},
 unanswer(){answers.length=0;return 1},
 name(){return hvShell.tabs().find(t=>t.shown)?.name??null},
 tabs(){return hvShell.tabs().map(t=>(t.shown?'*':'')+t.name)},
 async show(name){const t=hvShell.tabs().find(t=>t.name===name);hvShell.showTab(t.id);await sleep(500);return P.name()},
 async close(){const id=hvShell.tabs().find(t=>t.shown).id;hvShell.closeTab(id);await sleep(700);return P.tabs()},
 async wait(f,ms=15000){const e=performance.now()+ms;for(;;){let r;try{r=f()}catch{}if(r)return r;if(performance.now()>e)return null;await sleep(60)}},
 click(s){const e=typeof s==='string'?q(s):s;if(!e)throw new Error('없음 '+s);e.click();return true},
 menu(id){v().hvMenu(id);return true},
 // 획: 화면 좌표(문서 프레임)의 점들
 async stroke(...pts){const w=v(),l=q('.hv-ink');const c=w.Element.prototype.setPointerCapture;w.Element.prototype.setPointerCapture=function(i){try{c.call(this,i)}catch{}};
  try{l.dispatchEvent(press(w,'pointerdown',pts[0]));for(let i=1;i<pts.length;i++)for(let k=1;k<=8;k++){const a=pts[i-1],b=pts[i];l.dispatchEvent(press(w,'pointermove',[a[0]+(b[0]-a[0])*k/8,a[1]+(b[1]-a[1])*k/8]));await sleep(4)}l.dispatchEvent(press(w,'pointerup',pts.at(-1)))}finally{w.Element.prototype.setPointerCapture=c}await sleep(120);return P.lines()},
 lines(){return [...d().querySelectorAll('.hv-ink > path')].map(p=>({c:p.getAttribute('stroke'),w:+p.getAttribute('stroke-width'),o:+p.getAttribute('stroke-opacity'),m:p.classList.contains('marker'),b:(r=>[r.x,r.y,r.width,r.height].map(Math.round))(p.getBoundingClientRect())}))},
 key(code,key,o={}){const w=v();const e=new w.KeyboardEvent('keydown',{code,key,bubbles:true,cancelable:true,composed:true,...o});(d().activeElement||d().body).dispatchEvent(e);return e.defaultPrevented},
 tool(t){P.click(`#strip [data-tool=${t}]`);return d().body.dataset.markupTool},
 view(){P.click('#modes [data-mode=view]');return true},
 async items(pop){const p=q(pop);if(!p.matches(':popover-open'))p.showPopover();await sleep(150);return [...p.querySelectorAll('.r,.hd')].map(e=>(e.disabled?'-':'')+(e.getAttribute('aria-checked')==='true'?'*':'')+e.textContent.trim())},
 async item(pop,label){const p=q(pop);if(!p.matches(':popover-open'))p.showPopover();await sleep(150);const e=[...p.querySelectorAll('.r')].find(e=>(e.querySelector('.l')||e).textContent.trim().startsWith(label));if(!e)throw new Error('줄 없음 '+label);e.click();await sleep(250);return !p.matches(':popover-open')},
 // html·덱 안의 agent.js에 묻기
 page(code,ms=8000){const w=v(),f=q('#doc');return new Promise((res,rej)=>{const id=Math.random();const on=e=>{if(e.data&&e.data.p2out===id){w.removeEventListener('message',on);e.data.e?rej(new Error(e.data.e)):res(e.data.v)}};w.addEventListener('message',on);w.setTimeout(()=>f.contentWindow.postMessage({p2:id,code},'*'));setTimeout(()=>{w.removeEventListener('message',on);rej(new Error('문서가 답하지 않음'))},ms)})},
 // 앱의 틀에 온 말을 모음
 hear(){const w=v();if(!w.__heard){w.__heard=[];w.addEventListener('message',e=>{if(e.data&&e.data.hv===true)w.__heard.push(e.data)})}return w.__heard.length},
 heard(k){return (v().__heard||[]).filter(m=>!k||m.kind===k)},
 invoke:(c,a)=>__TAURI_INTERNALS__.invoke(c,a)};
return P})()
