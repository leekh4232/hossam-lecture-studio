const inv=window.__TAURI_INTERNALS__.invoke,out=[];window.__out=out;
const say=(...a)=>{out.push(a.map(x=>typeof x==='string'?x:JSON.stringify(x)).join(' '));if(window.__log)return inv('test_log',{path:window.__log,text:out.join('\n')})};
// 숨은 창은 타이머가 느리므로 앱 명령의 답으로 기다림
const sleep=async(ms)=>{const end=performance.now()+ms;if(!window.__log)return new Promise(r=>setTimeout(r,ms));do await inv('test_plan');while(performance.now()<end)};
const until=async(f,ms=8000)=>{for(const end=Date.now()+ms;Date.now()<end;await sleep(50)){try{const v=await f();if(v)return v}catch{}}return null};
const ok=(n,what,yes,...more)=>say(yes?'통과':'에러',n,what,...more);
let w,d;const now=()=>{const f=document.querySelector('#frames iframe.shown');w=f.contentWindow;d=f.contentDocument;if(window.__log&&!w.__raf){w.__raf=1;w.requestAnimationFrame=(f)=>{sleep(16).then(()=>f(w.performance.now()));return 1}}return w};
const $=(id)=>d.getElementById(id);
const all=(sel,top=d)=>[...top.querySelectorAll(sel)];
const btn=(t,top=d)=>all('button',top).find(b=>b.textContent===t||b.title===t||b.getAttribute('aria-label')===t);
const press=(t,top=d)=>{const b=btn(t,top);b?.click();return !!b&&!b.disabled};
const K=(el,key,more={})=>{const e=new el.ownerDocument.defaultView.KeyboardEvent('keydown',{key,view:el.ownerDocument.defaultView,bubbles:true,cancelable:true,...more});el.dispatchEvent(e);return e.defaultPrevented};
const dlg=()=>all('dialog[open]').at(-1);
const answer=async(t)=>{const x=await until(dlg,3000);const h=x?.querySelector('h3')?.textContent;if(x)press(t,x);await sleep(150);return h};
const F=(k)=>$('panel').querySelector(`[data-key="${k}"]`);
const put=async(k,v)=>{const el=F(k);el.focus();el.value=v;el.blur();el.dispatchEvent(new w.Event(el.type==='color'||el.tagName==='SELECT'?'change':'x'));await sleep(500)};
const status=()=>$('panel').querySelector('[role=status]')?.textContent;
const file=async(p)=>JSON.parse(new TextDecoder().decode(await inv('read_file',{path:p})));
const P=(t,x,y,more={})=>{const l=$('marks'),r=l.getBoundingClientRect();(more.on??l).dispatchEvent(new w.PointerEvent(t,{pointerId:1,button:0,buttons:1,bubbles:true,cancelable:true,clientX:r.left+x*r.width,clientY:r.top+y*r.height,...more}))};
const dragTo=async(a,b,more={})=>{P('pointerdown',...a,more);P('pointermove',...b,{...more,on:undefined});P('pointerup',...b,{...more,on:undefined});await sleep(700)};
if(window.__log){let last=performance.now();const tick=async()=>{for(;;){await inv('test_plan');const n=performance.now();if(n-last>1000)say('   멈칫',Math.round(n-last),'ms');last=n;if(out.at(-1)==='END')return}};void tick()}

// 윈도우에서만: 파이썬이 실제 글쇠와 창을 다룸. 맥이면 null
const hand=async(what,ms=20000)=>{if(window.__log)return null;const n=(window.__asked=(window.__asked??0)+1);window.__got=undefined;say('!'+n+' '+what);await until(()=>window.__did===n,ms);return window.__got};
const wins=async()=>window.__log?(await inv('test_windows')).windows.map(([l])=>l):hand('창들');
