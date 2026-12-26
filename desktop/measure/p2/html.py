from lib import *
import re,unicodedata
def sh(c): return subprocess.run(c,shell=True,capture_output=True,text=True).stdout
def t_page(a):
    """98 html 문서 열기, 폴더 안 파일만, CSP"""
    a.start(); a.mcp_on(); a.open(a.f('웹','가.html')); a.js("P.hear()")
    r=a.js("P.page(`(async()=>{await new Promise(r=>setTimeout(r,700));const g=async u=>{try{const r=await fetch(u);return r.status}catch(e){return 'x'}};const n=i=>document.getElementById(i).naturalWidth;return {a:n('a'),b:n('b'),z:n('z'),h1:getComputedStyle(document.querySelector('h1')).color,near:await g('data.json'),up:await g('../밖/비밀.png'),enc:await g('..%2F밖%2F비밀.png'),web:await g('https://example.com/'),tauri:typeof window.__TAURI_INTERNALS__,ls:(()=>{try{return top.location.href}catch(e){return 'x'}})()}})()`)")
    ok(98,'폴더 안 그림·스타일·자료',r['a']==120 and r['b']==90 and r['h1']=='rgb(1, 2, 3)' and r['near']==200,r)
    ok(98,'폴더 밖과 인터넷은 막음',r['z']==0 and r['up']!=200 and r['enc']!=200 and r['web']=='x' and r['ls']=='x' and (WIN or r['tauri']=='undefined'))
    s=a.js("({ipc:P.d().body.dataset.ipc,sub:P.q('#doc-sub').textContent,name:P.q('#doc-name').textContent})"); ok(98,'앱의 명령이 없는 틀',(WIN or s['ipc']=='false') and s['sub'].startswith('HTML'),s)
def t_ink(a):
    """81 82 83 100"""
    a.js("P.tool('pen')"); r=a.js("P.stroke([300,300],[420,300]).then(()=>P.lines())"); ok(100,'html 위 펜',len(r)==1,r)
    a.js("P.page('scrollTo(0,200)')"); time.sleep(.5); r2=a.js("P.lines()"); ok(100,'스크롤하면 판서가 따라감',abs(r2[0]['b'][1]-(r[0]['b'][1]-200))<=2,r2)
    a.js("P.page('scrollTo(0,0)')"); time.sleep(.3)
    z=a.js("(async()=>{P.menu('zoom-in');await P.sleep(400);const z=P.q('#doc').style.transform,l=P.lines();P.menu('zoom-in');P.menu('zoom-reset');await P.sleep(300);return [z,l,P.q('#doc').style.transform]})()"); ok(83,'html 확대와 원래 크기',z[0]!='scale(1)' and z[1][0]['w']>r[0]['w'],z)
    a.js("P.tool('marker')"); n=a.js("P.stroke([300,340],[420,340]).then(()=>P.lines())"); ok(81,'html 형광펜',len(n)==2 and n[1]['m'],n[-1:])
    a.js("P.tool('eraser')"); n=a.js("P.stroke([360,280],[360,320]).then(()=>P.lines().length)"); u=a.js("(P.menu('undo'),P.lines().length)"); rr=a.js("(P.menu('redo'),P.lines().length)"); c=a.js("(P.menu('clear'),P.lines().length)"); u2=a.js("(P.menu('undo'),P.lines().length)"); ok(81,'html 지우개, 되돌리기, 다시, 모두 지우기',u==2 and c==0 and u2>0 and n==rr,[n,u,rr,c,u2])
    r=a.js("(async()=>{P.tool('pen');P.v().document.querySelector('#stage').dispatchEvent(new (P.v().WheelEvent)('wheel',{deltaY:300,bubbles:true}));await P.sleep(500);const y=await P.page('scrollY');await P.page('scrollTo(0,0)');P.view();return y})()"); ok(101,'펜을 든 채 휠로 문서가 움직임',r==300,r)
    v=a.js("(async()=>{const o={};for(const i of ['#view-menu','#more-menu'])o[i]=await P.items(i).catch(e=>String(e));return o})()"); ok(82,'html 보기 설정과 더 보기 메뉴',all(isinstance(x,list) and x for x in v.values()),v)
    a.js("(()=>{P.d().querySelectorAll(':popover-open').forEach(e=>e.hidePopover());return 1})()")
def t_bridge(a):
    """101"""
    a.js("P.v().__heard.length=0")
    k="P.page(`(()=>{const k=(code,key,o={})=>document.body.dispatchEvent(new KeyboardEvent('keydown',{code,key,bubbles:true,cancelable:true,...o}));k('KeyP','p');return 1})()`)"
    a.js(k); time.sleep(.3); r=a.js("({h:P.heard('key'),t:P.d().body.dataset.markupTool})"); log(r); ok(101,'문서에서 누른 글쇠가 화면에 옴',len(r['h'])==1,r)
    r=a.js("(async()=>{P.view();await P.page(`document.getElementById('t').dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:200,clientY:150}))`);await P.sleep(400);return [P.heard('menu').length,[...P.d().querySelectorAll('.hv-panel,#tool-panel,[class*=panel]')].filter(e=>e.checkVisibility()).map(e=>e.id+'.'+e.className)]})()"); ok(101,'우클릭 판',r[0]==1 and r[1],r)
    a.js("P.d().body.dispatchEvent(new (P.v().PointerEvent)('pointerdown',{bubbles:true}))"); a.js("P.key('Escape','Escape')")
    r=a.js("(async()=>{Object.defineProperty(P.v().navigator,'userActivation',{configurable:true,value:{isActive:true}});await P.page(`document.getElementById('l').click()`);await P.sleep(700);return P.heard('link').map(m=>m.href)})()"); o=a.opened() if not WIN else None; ok(101,'웹 링크는 브라우저로',r==['https://example.com/x'] and (WIN or any('example.com/x' in x for x in o)),r,o)
    r=a.js("(async()=>{const n=P.name();await P.page(`document.body.dispatchEvent(new KeyboardEvent('keydown',{code:'Digit9',key:'9',altKey:true,bubbles:true,cancelable:true}))`);await P.sleep(400);return [n,P.name(),P.heard('key').at(-1)]})()"); ok(101,'Alt+숫자 탭 바꾸기 글쇠',r[2]['code']=='Digit9' and r[2]['altKey'],r)
    r=a.js("(async()=>{await P.page(`(()=>{const d=new DataTransfer();d.items.add(new File(['x'],'x.md'));const e=new DragEvent('dragover',{bubbles:true,cancelable:true,dataTransfer:d});document.body.dispatchEvent(e);return e.defaultPrevented})()`);const p=P.q('#doc').style.pointerEvents;await P.sleep(1900);return [P.heard('drag').length,p,P.q('#doc').style.pointerEvents]})()"); ok(101,'끌어온 파일은 화면으로 넘김',r[0]>=1 and r[2]=='' ,r)
def t_kinds(a):
    """98 100: 상자 스크롤, UTF-16, 동영상"""
    a.open(a.f('웹','상자.html')); a.js("P.tool('pen')"); r=a.js("(async()=>{await P.sleep(400);await P.stroke([300,300],[420,300]);const b=P.lines()[0].b[1];await P.page(`document.getElementById('box').scrollTo(0,120)`);await P.sleep(400);const c=P.lines()[0].b[1];P.view();return [b,c]})()"); ok(100,'안쪽 상자가 스크롤하는 문서의 판서',abs(r[0]-120-r[1])<=2,r)
    a.open(a.f('웹','유티.html')); r=a.js("P.page(`document.getElementById('t').textContent`)"); ok(98,'UTF-16 문서',r=='열여섯비트 글',r)
    a.open(a.f('웹','영상.html')); r=a.js("P.page(`(async()=>{const v=document.getElementById('v');const w=(f,m)=>new Promise(r=>{const e=Date.now()+m;const t=setInterval(()=>{if(f()||Date.now()>e){clearInterval(t);r()}},50)});await w(()=>v.readyState>=1||v.error,8000);const o={d:v.duration,err:v.error&&v.error.message,sk:v.seekable.length&&v.seekable.end(0)};let done=0;v.addEventListener('seeked',()=>done++);const t=v.duration*.8;v.currentTime=t;await w(()=>done&&v.readyState>=2,8000);o.t=v.currentTime;o.want=t;v.currentTime=.2;await w(()=>done>1,8000);o.back=v.currentTime;return o})()`,30000)")
    ok(98,'html 안 동영상의 자리 옮기기',r['err'] is None and abs(r['t']-r['want'])<.3 and abs(r['back']-.2)<.3,r)
def t_built(a):
    """99 102 107: 빌드한 덱"""
    a.open(a.f('빌드덱','index.html')); a.js("P.hear()"); r=a.js("(async()=>{await P.wait(()=>P.d().body.dataset.slide);await P.sleep(700);return [P.d().body.dataset.slide,P.q('#doc-sub').textContent,await P.page('document.body.innerText.slice(0,80)').catch(String)]})()"); ok(99,'빌드한 덱을 알아봄',r[0]=='1' and '빌드한 HTML' in r[1],r)
    a.js("P.tool('pen')"); a.js("P.stroke([300,300],[420,300])")
    seq=[]
    for w in ('next','next','next','prev'): a.js(f"P.menu('{w}')"); time.sleep(.6); seq.append(a.js("P.d().body.dataset.slide"))
    n=a.js("P.lines().length"); went=a.js("P.d().body.dataset.went"); ok(102,'빌드한 덱의 쪽 넘김 메뉴와 판서 지움',n==0 and seq[2] in ('2','3'),seq,n,went)
    for k in ('ArrowRight','PageDown','ArrowDown','PageUp','ArrowLeft'): a.js(f"P.key('{k}','{k}')"); time.sleep(.5); seq.append(a.js("P.d().body.dataset.slide"))
    ok(102,'화면에서 누른 화살표와 PageUp·PageDown',seq[-3]!=seq[3] or seq[-4]!=seq[3],seq)
