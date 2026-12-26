from lib import *
import unicodedata
def rd(p): return open(p,encoding='utf-8',newline='').read()
SEL="""(async()=>{const w=P.v(),d=P.d();const t=%s;const it=d.createTreeWalker(d.getElementById('v-doc'),NodeFilter.SHOW_TEXT);let n;while((n=it.nextNode())){const i=n.data.indexOf(t);if(i>=0){n.parentElement.scrollIntoView({block:'center'});const r=d.createRange();r.setStart(n,i);r.setEnd(n,i+t.length);const s=w.getSelection();s.removeAllRanges();s.addRange(r);n.parentElement.dispatchEvent(new w.MouseEvent('mouseup',{bubbles:true}));await P.sleep(200);return !P.q('#v-marker').hidden}}return 'none'})()"""
def t_open(a):
    a.start(); a.mcp_on(); a.open(a.f('문서','가.md'))
    r=a.js("""(async()=>{await P.wait(()=>P.q('#v-doc .katex'));await P.sleep(1200);const d=P.d();return {blocks:d.querySelectorAll('#v-doc > *').length,h:d.querySelectorAll('#v-doc h2').length,table:d.querySelectorAll('#v-doc table td').length,code:!!d.querySelector('#v-doc pre [class^=hljs]'),check:d.querySelectorAll('#v-doc input[type=checkbox]').length,quote:!!d.querySelector('#v-doc blockquote'),katex:d.querySelectorAll('#v-doc .katex').length,bad:d.querySelectorAll('#v-doc .katex-error').length,img:[...d.querySelectorAll('#v-doc img')].map(i=>[i.alt,i.naturalWidth]),title:d.querySelector('#doc-name').textContent,sub:d.querySelector('#doc-sub').textContent}})()""")
    ok(84,'md를 열어 그림',r['h']>=21 and r['table']==4 and r['code'] and r['check']==2 and r['quote'],r)
    img=dict(r['img']); ok(87,'문서 옆 그림(폴더, %, 나뉜 이름, svg)',img['빨강']==120 and img['퍼센트']==80 and img['나뉜']==90 and img['원']>0,img); ok(87,'폴더 밖과 없는 그림은 보이지 않음',img['밖']==0 and img['없음']==0)
    ok(86,'글 속 수식과 따로 선 수식',r['katex']==2 and r['bad']==0)
def t_ink(a):
    """판서 81 82 83 94"""
    r=a.js("P.tool('pen')"); b=a.js("(e=>{const r=e.getBoundingClientRect();return [r.x,r.y,r.width,r.height]})(P.q('#v-doc h1'))"); x,y,w,h=b; y+=h/2
    l=a.js(f"P.stroke([{x+20},{y}],[{x+300},{y+5}])"); ok(81,'md 펜',len(l)==1 and not l[0]['m'],l)
    a.js("P.tool('marker')"); l=a.js(f"P.stroke([{x+20},{y+60}],[{x+300},{y+60}])"); ok(81,'md 형광펜',len(l)==2 and l[1]['m'] and l[1]['o']<1,l[1:])
    a.js("P.click('#undo-btn')"); n1=len(a.js('P.lines()')); a.js("P.click('#redo-btn')"); n2=len(a.js('P.lines()')); ok(81,'md 되돌리기와 다시 실행',(n1,n2)==(1,2))
    a.js("P.tool('eraser')"); a.js("P.click('#pen-pop [data-part=true]')"); l=a.js(f"P.stroke([{x+150},{y-30}],[{x+150},{y+30}])"); ok(81,'md 지우개(지나간 곳만)',len(l)==3,len(l))
    a.js("P.click('#pen-pop [data-part=false]')"); l=a.js(f"P.stroke([{x+60},{y-30}],[{x+60},{y+30}])"); ok(81,'md 지우개(획 전체)',len(l)==2,len(l))
    a.js("P.menu('undo')"); m=len(a.js('P.lines()')); a.js("P.menu('redo')"); ok(81,'메뉴의 실행 취소',m==3 and len(a.js('P.lines()'))==2,m)
    a.js("P.view()"); a.js("P.key('KeyC','c')"); ok(81,'C로 모두 지우기',len(a.js('P.lines()'))==0); a.js("P.menu('undo')"); ok(81,'모두 지우기를 되돌림',len(a.js('P.lines()'))==2); a.js("P.menu('clear')"); ok(81,'메뉴의 판서 모두 지우기',len(a.js('P.lines()'))==0)
    keys=a.js("(async()=>{const o=[];const s=P.v();for(const [c,k] of [['KeyP','p'],['KeyH','h'],['KeyE','e'],['Escape','Escape']]){P.key(c,k);await P.sleep(60);o.push([k,P.q('#strip [data-tool][aria-pressed=true]')?.dataset.tool??null])}return o})()"); log('도구 글쇠',keys); ok(81,'도구 글쇠가 도구를 바꿈',len({k[1] for k in keys})>=3,keys)
    # 색, 굵기, 투명도
    a.js("P.tool('pen')"); s=a.js("[...P.d().querySelectorAll('#strip > .sw')].map(e=>e.getAttribute('aria-pressed'))"); 
    a.js("(()=>{const b=P.d().querySelectorAll('#strip > .sw')[1];b.click();const i=P.q('#pen-pop input[name=width]');i.value='6';i.dispatchEvent(new (P.v().Event)('input',{bubbles:true}));const o=P.q('#pen-pop input[name=opacity]');o.value='50';o.dispatchEvent(new (P.v().Event)('input',{bubbles:true}));return 1})()")
    l=a.js(f"P.stroke([{x+20},{y}],[{x+300},{y}])"); c0=a.js("P.d().querySelectorAll('#strip > .sw')[1].getAttribute('aria-pressed')"); ok(82,'색·굵기·투명도',l[0]['w']==6 and l[0]['o']==.5 and c0=='true',l)
    v=a.js("P.items('#view-menu')"); m=a.js("P.items('#more-menu')"); ok(82,'보기 설정과 더 보기의 줄',len(v)>20 and any('md 보기 설정' in t for t in m),v,m); a.js("P.q('#more-menu').hidePopover()")
    # 확대: 글쇠, 메뉴, 휠
    z="Number(P.q('#v-doc').style.zoom||1)"
    a.js("P.key('Equal','=',{ctrlKey:!0})"); z1=a.js(z); l2=a.js("(async()=>{await P.sleep(150);return P.lines()})()"); a.js("P.key('Digit0','0',{ctrlKey:!0})"); z2=a.js(z); a.js("P.sleep(1100)"); a.js("P.menu('zoom-out')"); z3=a.js(z); a.js("P.menu('zoom-reset')"); a.js("P.item('#view-menu','확대')"); z4=a.js(z); a.js("P.item('#view-menu','100%')")
    a.js("(async()=>{P.q('#v-viewer').dispatchEvent(new (P.v().WheelEvent)('wheel',{deltaY:-100,ctrlKey:true,bubbles:true,cancelable:true}));await P.sleep(200)})()"); z5=a.js(z); a.js("P.menu('zoom-reset')")
    ok(83,'md 확대·축소(글쇠, 메뉴, 보기 설정, 휠)',z1>1 and z2==1 and z3<1 and z4>1 and z5>1.2 and a.js(z)==1,[z1,z2,z3,z4,z5]); ok(83,'확대하면 판서도 굵어짐',l2[0]['w']>l[0]['w'],l2[0],l[0])
    # 우클릭 판
    r=a.js(f"(async()=>{{const w=P.v(),e=P.d().elementFromPoint({x+30},{y+200});P.view();e.dispatchEvent(new w.MouseEvent('contextmenu',{{bubbles:true,cancelable:true,button:2,clientX:{x+30},clientY:{y+200}}}));await P.sleep(200);const p=P.q('.hv-panel');const o=p.matches(':popover-open');const n=p.querySelectorAll('button').length;p.hidePopover();return [o,n]}})()"); ok(82,'우클릭 판',r[0] and r[1]>5,r)
def t_follow(a):
    """88 94: 파일이 바뀌면 다시 그리고 판서가 블록을 따라감"""
    p=a.f('문서','가.md'); a.js("(P.menu('clear'),P.q('#v-doc blockquote').scrollIntoView({block:'center'}),1)"); time.sleep(.3)
    b=a.js("(async()=>{P.tool('pen');const r=P.q('#v-doc blockquote').getBoundingClientRect();const l=await P.stroke([r.x+30,r.y+r.height/2],[r.x+200,r.y+r.height/2]);P.view();return [r.y,l[0].b[1]]})()")
    t=rd(p); open(p,'w',encoding='utf-8',newline='').write(t.replace('## 개요 & 목표','새로 끼운 문단 하나.\n\n새로 끼운 문단 둘.\n\n## 개요 & 목표'))
    r=a.js("P.wait(()=>P.q('#v-doc').textContent.includes('새로 끼운 문단 둘'),9000)"); ok(88,'파일을 바꾸면 다시 그림',r)
    c=a.js("(async()=>{await P.sleep(400);const r=P.q('#v-doc blockquote').getBoundingClientRect();return [r.y,P.lines()[0]?.b[1]]})()"); ok(94,'판서가 인용문을 따라 움직임',c[1] is not None and abs((c[1]-c[0])-(b[1]-b[0]))<=2,b,c)
    import make; open(a.f('문서','그림','빨강.png'),'wb').write(make.png(200,30,(0,0,0))); r=a.js("P.wait(()=>[...P.d().querySelectorAll('#v-doc img')].find(i=>i.alt==='빨강').naturalWidth===200,9000)"); ok(88,'그림을 바꾸면 다시 그림',r)
    a.js("(P.tool('pen'),1)"); a.open(a.f('문서','나.md')); a.js("P.show('가.md')"); ok(94,'다른 탭을 다녀와도 판서가 남음',len(a.js('P.lines()'))==1); a.js("P.menu('clear')"); a.js("P.view()")
def t_toc(a):
    """90"""
    a.js("P.click('#side-btn')"); r=a.js("(async()=>{await P.sleep(300);const n=P.d().querySelectorAll('#v-toc a').length;const f=P.q('#v-toc-filter');f.value='7번째';f.dispatchEvent(new (P.v().Event)('input',{bubbles:true}));await P.sleep(200);const s=[...P.d().querySelectorAll('#v-toc a')].filter(e=>e.checkVisibility()).map(e=>e.textContent.trim());f.value='';f.dispatchEvent(new (P.v().Event)('input',{bubbles:true}));return [n,s]})()"); ok(90,'목차와 제목 찾기',r[0]>=42 and any('7번째' in t for t in r[1]) and len(r[1])<10,r)
    r=a.js("(async()=>{const a=[...P.d().querySelectorAll('#v-toc a')].find(e=>e.textContent.includes('9번째'));a.click();await P.sleep(700);const h=[...P.d().querySelectorAll('#v-doc h2')].find(e=>e.textContent.includes('9번째'));return h.getBoundingClientRect().top-P.q('#v-viewer').getBoundingClientRect().top})()"); ok(90,'목차를 누르면 그 제목으로 감',-5<=r<200,r)
    r=a.js("(async()=>{const all=()=>[...P.d().querySelectorAll('#v-toc a')].filter(e=>e.checkVisibility()).length;const b=all();const t=P.q('#v-toc .v-twist, #v-toc button, #v-toc [class*=twist]');if(!t)return 'no twist '+P.q('#v-toc').innerHTML.slice(0,300);t.click();await P.sleep(200);const c=all();t.click();await P.sleep(200);return [b,c,all()]})()"); ok(90,'목차 접기와 펴기',isinstance(r,list) and r[1]<r[0]==r[2],r)
    r=a.js("(async()=>{await P.item('#view-menu','미니맵');await P.sleep(700);const m=P.q('#v-minimap').getBoundingClientRect();const w=P.v();const vw=P.q('#v-viewer');vw.scrollTop=0;const ev=(t,y)=>new w.PointerEvent(t,{bubbles:true,cancelable:true,pointerId:5,button:0,buttons:1,clientX:m.x+20,clientY:y});const c=w.Element.prototype.setPointerCapture;w.Element.prototype.setPointerCapture=()=>{};P.q('#v-minimap').dispatchEvent(ev('pointerdown',m.y+150));P.q('#v-minimap').dispatchEvent(ev('pointerup',m.y+150));w.Element.prototype.setPointerCapture=c;await P.sleep(400);return [m.width,P.q('#v-mm-content').children.length,vw.scrollTop]})()"); ok(90,'미니맵을 눌러 옮김',r[0]>50 and r[1]>0 and r[2]>50,r)
    a.js("P.menu('find')"); ok(90,'메뉴의 찾기가 제목 찾기로 감',a.js("P.d().activeElement.id")=='v-toc-filter')
def t_links(a):
    """91"""
    go="(async()=>{const a=[...P.d().querySelectorAll('#v-doc a')].find(e=>e.textContent===%s);a.scrollIntoView();await P.sleep(100);a.click();await P.sleep(900);return [P.name(),P.q('#v-viewer')?.scrollTop,P.q('#v-toast')?.hidden?'':P.q('#v-toast')?.textContent]})()"
    r=a.js(go%'"절로"'); ok(91,'문서 안 제목으로 감',r[0]=='가.md' and r[1]>50,r)
    r=a.js(go%'"둘째 문서"'); ok(91,'다른 md가 새 탭에서 열림',r[0]=='나.md' and len(a.js('P.tabs()'))>=2,r,a.js('P.tabs()'))
    a.js("P.show('가.md')"); r=a.js(go%'"노트북"'); ok(91,'노트북 링크가 탭에서 열림',r[0]=='노트.ipynb',r); a.js("P.show('가.md')")
    r=a.js(go%'"없는 문서"'); ok(91,'없는 문서는 알리고 그대로',r[0]=='가.md' and '못했습니다' in r[2],r)
    if not WIN:
        a.js(go%'"웹"'); a.js(go%'"메일"'); time.sleep(.5); ok(91,'웹과 메일 링크는 브라우저로',a.opened()[-2:]==['https://example.com/a?b=1,2','mailto:a@example.com'],a.opened())
    else:
        a.js(go%'"웹"'); time.sleep(4); r=powershell("(Get-CimInstance Win32_Process | ? {$_.CommandLine -match 'example.com/a'} | select -First 1).CommandLine"); ok(91,'웹 링크가 기본 브라우저로','example.com/a?b=1,2' in r,r[:200])
def t_look(a):
    """92"""
    a.js("(async()=>{for(const s of ['#v-toggle-left','#v-toggle-right'])if(P.q(s).getAttribute('aria-pressed')==='true'){P.click(s);await P.sleep(300)}})()")
    r=a.js("""(async()=>{const e=P.d().documentElement,o={t:[],s:[],w:[],f:[]};const L=(m)=>[...P.d().querySelectorAll(m)];
     for(const id of L('#v-theme-menu [data-theme-id]').map(x=>x.dataset.themeId)){P.q(`#v-theme-menu [data-theme-id="${id}"]`).click();await P.sleep(250);o.t.push([id,e.dataset.viewerTheme,P.v().getComputedStyle(P.d().body).backgroundColor+[...P.d().querySelectorAll('#v-doc [class^=hljs-]')].slice(0,6).map(x=>P.v().getComputedStyle(x).color).join()])}
     for(const id of L('#v-style-menu [data-style-id]').map(x=>x.dataset.styleId)){P.q(`#v-style-menu [data-style-id="${id}"]`).click();await P.sleep(200);o.s.push([id,e.dataset.docStyle])}
     for(const b of ['wide','full','normal']){P.click(`#v-width [data-width=${b}]`);await P.sleep(300);o.w.push(Math.round(P.q('#v-doc').getBoundingClientRect().width))}
     for(const l of ['글자 크게','글자 작게','원본 크기']){await P.item('#view-menu',l);o.f.push(e.style.fontSize)} return o})()""")
    ok(92,'색상 테마 9종',len(r['t'])==9 and all(i==j for i,j,_ in r['t']) and len({c for *_,c in r['t']})>=6,r['t']); ok(92,'스타일 테마 6종',len(r['s'])==6 and all(i==j for i,j in r['s']),r['s']); ok(92,'본문 폭 3단계',r['w'][2]<=r['w'][0]<=r['w'][1] and r['w'][2]<r['w'][1],r['w']); ok(92,'글자 크기',len(set(r['f']))==2 and r['f'][1]==r['f'][2],r['f'])
    a.js("P.click('#v-theme-menu [data-theme-id=light]')")
def t_options(a):
    """93"""
    a.js("P.item('#more-menu','md 보기 설정')"); time.sleep(1.2)
    r=a.js("(()=>{const f=[...document.querySelectorAll('iframe')].find(f=>f.contentWindow.location.pathname.endsWith('/md/options.html'));window.__o=f;return f&&{s:[...f.contentDocument.querySelectorAll('section')].map(s=>s.id),n:f.contentDocument.querySelectorAll('[id^=f-]').length,seen:f.checkVisibility()}})()"); ok(93,'md 보기 설정이 열림',r and r['s'][-2:]==['view','notebook'] and r['n']>=21,r)
    st=lambda: {x['id']:x['value'] for x in a.invoke('store_all',name='md')}
    before=st(); a.js("(async()=>{const d=__o.contentDocument,w=__o.contentWindow;const set=(k,v)=>{const e=d.getElementById('f-'+k);if(e.type==='checkbox')e.checked=v;else e.value=v;e.dispatchEvent(new w.Event('change',{bubbles:true}))};set('theme','dracula');if(d.getElementById('f-theme').value==='')set('theme',[...d.querySelectorAll('#f-theme option')].at(-1).value);set('baseFontSize',24);set('showLineNumbers','on');set('tocDepth',1);set('hideOutputs',true);set('hideCodeCells',true);set('docWidth',700);set('tableNowrap','all');set('docStyle',[...d.querySelectorAll('#f-docStyle option')].at(-1).value);await P.sleep(700)})()"); s=st(); ok(93,'바꾼 값이 저장됨',s.get('baseFontSize')==24 and s.get('hideOutputs') is True and s.get('tocDepth') in (1,'1'),s)
    r=a.js("(()=>({size:P.d().documentElement.style.fontSize,theme:P.d().documentElement.dataset.viewerTheme,toc:P.d().querySelectorAll('#v-toc a').length}))()"); ok(93,'열린 문서에 바로 반영',r['toc']==1 and r['theme']!='light',r)
    a.open(a.f('문서','노트.ipynb')); a.js("P.sleep(600)"); r=a.js("(()=>{const t=P.q('#v-doc').innerText;return [t.includes('안녕 3.14'),t.includes('import math'),t.includes('글과')]})()"); ok(93,'노트북의 코드와 출력 숨기기',r==[False,False,True],r)
    a.js("P.item('#more-menu','md 보기 설정')"); time.sleep(1.2); a.js("(window.__o=[...document.querySelectorAll('iframe')].find(f=>f.contentWindow.location.pathname.endsWith('/md/options.html')),1)")
    r=a.js("(async()=>{P.answer('.*',true);P.answer('message.*되돌릴','되돌리기');const d=__o.contentDocument;const n=P.said.length;d.getElementById('reset').click();await P.sleep(900);return P.said.slice(n)})()"); s=st(); ok(93,'기본값으로 되돌리기',len(r)==1 and 'baseFontSize' not in s,r,s)
    r=a.js("(()=>[P.q('#v-doc').innerText.includes('안녕 3.14'),P.d().documentElement.dataset.viewerTheme])()"); ok(93,'되돌린 값이 열린 문서에 반영',r==[True,'light'],r)
    a.js("hvShell.closeSettings()")
def t_notebook(a):
    """85"""
    a.js("P.show('노트.ipynb')"); r=a.js("(async()=>{await P.sleep(600);const d=P.d(),t=P.q('#v-doc').innerText;return {t:['안녕 3.14','ZeroDivisionError','값','글과'].map(x=>t.includes(x)),img:[...d.querySelectorAll('#v-doc img')].map(i=>i.naturalWidth),katex:d.querySelectorAll('#v-doc .katex').length,esc:t.includes('[0;31m'),kind:P.q('#doc-sub').textContent}})()"); ok(85,'셀, 출력, 표, 그림, 오류, 붙인 그림',all(r['t']) and r['img']==[64,70] and r['katex']==1 and not r['esc'],r)
def t_math(a):
    if not a.p: a.start()
    """86"""
    a.open(a.f('문서','수식.md')); r=a.js("""(async()=>{await P.sleep(1500);const d=P.d(),w=P.v();const ms=[...d.querySelectorAll('#v-doc .hv-math')];const o={n:d.querySelectorAll('#v-doc .katex').length,m:ms.length,bad:[...d.querySelectorAll('#v-doc .katex-error')].map(e=>e.textContent.slice(0,40))};const doc=P.q('#v-doc').getBoundingClientRect();o.over=ms.filter(m=>{const r=(m.querySelector('.katex-html')||m).getBoundingClientRect();return r.right>doc.right+40&&w.getComputedStyle(m).overflowX==='visible'}).length;const p=d.querySelector('#v-doc p .hv-math').closest('p');const r=d.createRange();r.selectNodeContents(p);w.getSelection().removeAllRanges();w.getSelection().addRange(r);const dt=new w.DataTransfer();const e=new w.ClipboardEvent('copy',{bubbles:true,cancelable:true,clipboardData:dt});p.dispatchEvent(e);o.copy=dt.getData('text/plain').slice(0,160);return o})()"""); ok(86,'수식 문서를 그리고 복사',r['n']>15 and '$' in r['copy'] and r['over']==0,r)
    a.open(a.f('문서','수식.ipynb')); r=a.js("P.d().querySelectorAll('#v-doc .katex').length"); ok(86,'노트북의 수식',r>0,r)
def t_mark(a):
    """89: 강조를 원본에 씀"""
    p=a.f('문서','강조.md'); a.open(p)
    mk="(async()=>{P.click('#v-marker %s');await P.sleep(900);return P.q('#v-toast').hidden?'':P.q('#v-toast').textContent})()"
    for word,sel,want in (('고유하나','[data-tag=b]','고유하나'),('고유두울','[data-tag=i]','고유두울'),('고유세엣','[data-tag=u]','고유세엣'),('고유네엣','[data-color=yellow]','고유네엣'),('고유다섯','[data-color=pink]','고유다섯')):
        s=a.js(SEL%json.dumps(word)); t=a.js(mk%sel); ok(89,f'강조 {sel} {word}',s is True and t=='' ,t)
    for c,w in (('green','첫째'),('blue','둘째')):
        s=a.js(SEL%json.dumps(w)); t=a.js(mk%f'[data-color={c}]'); ok(89,f'강조 {c} {w}',s is True and t=='',t)
    t=rd(p); import re; marks=re.findall(r'<mark([^>]*)>([^<]*)</mark>',t); ok(89,'네 색이 저마다 다른 태그로 원본에 들어감',{x[1] for x in marks}=={'고유네엣','고유다섯','첫째','둘째'} and len({x[0] for x in marks})==4,marks)
    c=a.js("[...P.d().querySelectorAll('#v-doc mark')].map(e=>P.v().getComputedStyle(e).backgroundColor)"); ok(89,'화면의 네 색이 서로 다름',len(c)==4 and len(set(c))==4,c)
    t=rd(p); log(t); ok(89,'원본에 태그로 들어감','<b>고유하나</b>' in t and '<i>고유두울</i>' in t and '<u>고유세엣</u>' in t and '<mark' in t.split('고유네엣')[0][-60:] and '고유다섯' in t)
    r=a.js("(()=>({m:P.d().querySelectorAll('#v-doc mark').length,b:P.q('#v-bm-count').textContent}))()"); ok(90,'형광펜이 북마크에 모임',r['m']==4 and r['b']=='4',r)
    r=a.js("(async()=>{P.click('#v-right [data-tab=bookmarks]');await P.sleep(200);const b=P.d().querySelectorAll('#v-bookmarks .v-bm');b[0].click();await P.sleep(200);return b.length})()"); ok(90,'북마크를 누름',r==4,r)
    a.js(SEL%json.dumps('고유하나')); a.js(mk%'#v-marker-clear' if False else "(async()=>{P.click('#v-marker-clear');await P.sleep(900)})()"); ok(89,'강조 지우기','<b>고유하나</b>' not in rd(p) and '고유하나' in rd(p))
    q=a.f('문서','씨피.md'); was=open(q,'rb').read(); a.open(q); a.js(SEL%json.dumps('english')); t=a.js(mk%'[data-tag=b]'); ok(89,'UTF-8이 아닌 파일은 그대로 두고 알림',open(q,'rb').read()==was and 'UTF-8' in t,t)
    q=a.f('문서','읽기만.md'); os.chmod(q,0o444); a.open(q); a.js(SEL%json.dumps('바꿀수없는')); t=a.js(mk%'[data-tag=b]'); ok(89,'읽기 전용은 알림','못했습니다' in t,t); os.chmod(q,0o644)
def t_blank(a):
    """95: 화면이 시작하지 못했을 때"""
    r=a.js("""(async()=>{const f=document.createElement('iframe');f.style='position:absolute;width:600px;height:400px';document.body.append(f);const src=P.frame().src;const w=await new Promise(res=>{f.src=src.replace(/file=[^&]*/,'file=%ZZ');const t=setInterval(()=>{const w=f.contentWindow;if(w&&w.document&&w.document.getElementById('v-hint')&&w.hvMenu){clearInterval(t);res(w)}},1)});w.dispatchEvent(new w.ErrorEvent('error',{message:'시험 오류',error:new w.Error('시험 오류')}));await P.sleep(50);const o=[w.document.getElementById('v-hint').textContent,w.document.getElementById('v-empty').hidden,typeof w.viewerClose];f.remove();return o})()"""); ok(95,'시작하지 못하면 안내',r[0].startswith('문서를 열지 못했습니다') and r[1] is False,r)
    r=a.js("(async()=>{const n=P.tabs().length;P.menu('close');await P.sleep(700);return [n,P.tabs().length]})()"); ok(95,'메뉴의 닫기',r[1]==r[0]-1,r)
