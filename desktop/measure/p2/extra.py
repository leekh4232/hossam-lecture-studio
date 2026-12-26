# 0.1.12에서 가져온 고침과 이번에 고친 것을 실제 앱에서 봄
from lib import *
from make import png
from export import export,pdf
from md import SEL,rd
def put(a,name,data):
    p=a.f('더',name); os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'wb').write(data if isinstance(data,bytes) else data.encode()); return p
def only(a): a.js("(async()=>{for(let i=0;i<9&&hvShell.tabs().length>1;i++)await P.close();return 1})()")
TXT="P.q('#v-doc').innerText"
def t_read(a):
    a.start(); a.mcp_on()
    a.open(put(a,'옛.md','# 옛 글\n\n안녕하세요 똠방각하\n'.encode('cp949'))); t=a.js(TXT); ok(84,'CP949 md','안녕하세요 똠방각하' in t,t)
    a.open(put(a,'유티.md','\ufeff# 열여섯\n\n가나다\n'.encode('utf-16-le'))); t=a.js(TXT); ok(84,'UTF-16 md','가나다' in t,t)
    a.open(put(a,'줄표.md','---\n# 첫 제목\n첫 글\n---\n둘째 글\n')); t=a.js(TXT); ok(84,'줄표 사이의 글','첫 글' in t and '둘째 글' in t,t)
    big='A'*16_000_000
    a.open(put(a,'큰그림.md',f'# 큰 그림\n\n![](data:image/png;base64,{big})\n\n값은 $a_i$ 입니다\n')); r=a.js("(async()=>{await P.wait(()=>P.q('#v-doc .katex'));return ["+TXT+".slice(0,60),P.d().querySelectorAll('#v-doc .katex').length]})()"); ok(84,'16MB data 그림과 수식','큰 그림' in r[0] and r[1]==1,r);only(a)
    for n,c,w in (('빈.ipynb','','빈 파일'),('잘린.ipynb','{"cells":[','노트북 형식'),('옛.ipynb','{"worksheets":[{"cells":[]}],"nbformat":3}','nbformat 3')): a.open(put(a,n,c)); t=a.js(TXT); ok(85,n,w in t,t[:120])
    only(a)
    out={'cell_type':'code','execution_count':1,'metadata':{},'source':'x = "'+'긴 글 '*200+'"\ny = 2','outputs':[{'output_type':'display_data','metadata':{},'data':{'image/png':[base64.b64encode(png(50,20,(9,9,9))).decode()+'\n']}}]}
    a.open(put(a,'줄그림.ipynb',json.dumps({'cells':[out],'metadata':{},'nbformat':4,'nbformat_minor':5}))); r=a.js("P.wait(()=>P.q('#v-doc img').naturalWidth===50)"); ok(85,'줄 목록인 그림 출력',r)
def t_names(a):
    only(a)
    put(a,'C# 1.2#d.svg','<svg xmlns="http://www.w3.org/2000/svg" width="30" height="10"/>'); put(a,'왜?.png' if not WIN else '왜.png',png(30,10,(1,2,3))); put(a,'C# 글.md','# 이름에 샵\n'); put(a,'절대.png',png(31,10,(1,2,3)))
    full=a.f('더','절대.png'); q='왜?.png' if not WIN else '왜.png'
    a.open(put(a,'이름.md',f'![](<C# 1.2#d.svg>)\n\n![](<{q}>)\n\n![](<{full}>)\n\n[샵](<C# 글.md>)\n\n![](attachment:x.png) ![](//server/share/x.png)\n')); 
    r=a.js("(async()=>{const g=()=>[...P.d().querySelectorAll('#v-doc img')];await P.wait(()=>g().slice(0,3).every(i=>i.naturalWidth>=30),6000);await P.wait(()=>g().slice(3).every(i=>'lost' in i.dataset),4000);return g().map(i=>[i.naturalWidth,'lost' in i.dataset])})()"); ok(87,'#, ?, 전체 경로인 그림',[x[0] for x in r[:3]]==[30,30,31] and r[3:]==[[0,True],[0,True]],r)
    a.js("(P.q('#v-doc a').click(),1)"); ok(91,'이름에 #이 든 문서로 가는 링크',until(lambda: a.js("P.name()")=='C# 글.md',6),a.js("P.name()"))
def t_html(a):
    only(a)
    bad='\n'.join(['# 제목','','<meta http-equiv="refresh" content="0;url=https://example.invalid/">','<base href="https://example.invalid/">','<style>p.x{color:rgb(1,2,3)} } .hv-bar{display:none!important} #v-viewer{display:none!important} body{background:red!important}</style>','<form action="https://example.invalid/" target="_top"><button id="zz">보내기</button></form>','<svg width="90" height="30"><a xlink:href="https://example.com/svg" target="_top"><text id="tt" y="20">그림 링크</text></a></svg>','<iframe src="https://example.invalid/"></iframe>','','<p class="x">본문</p>',''])
    a.open(put(a,'나쁜.md',bad)); r=a.js("""(async()=>{await P.sleep(800);P.q('#zz').click();P.q('#tt').dispatchEvent(new (P.v().MouseEvent)('click',{bubbles:true,cancelable:true}));await P.sleep(1200);const g=e=>P.v().getComputedStyle(P.q(e));return {name:P.name(),top:location.href,bar:g('.hv-bar').display,view:g('#v-viewer').display,bg:g('body').backgroundColor,p:g('#v-doc p.x').color,left:P.d().querySelectorAll('#v-doc :is(meta,base,iframe,form)').length}})()""")
    ok(84,'문서의 HTML이 앱 화면을 움직이지 못함',r['name']=='나쁜.md' and 'example' not in r['top'] and r['bar']!='none' and r['view']!='none' and r['bg']!='rgb(255, 0, 0)' and r['p']=='rgb(1, 2, 3)' and r['left']==0,r)
    if not WIN: ok(91,'그림(SVG) 속 웹 링크는 브라우저로',a.opened()[-1:]==['https://example.com/svg'],a.opened()[-2:])
def t_place(a):
    only(a)
    """글이 밀려도 판서가 목록 항목과 표 줄에 남음"""
    li='\n'.join(f'- {i}번째 항목입니다. '+'긴 글이 줄을 바꾸며 이어집니다. '*6 for i in range(1,31)); tr='\n'.join(f'| {i}줄 | '+'표 안의 긴 글입니다. '*9+' |' for i in range(1,31))
    a.open(put(a,'긴목록.md',f'# 긴 목록\n\n{li}\n\n| 이름 | 값 |\n|---|---|\n{tr}\n\n끝 문단\n'))
    at="(async()=>{const o=[];const L=P.lines();for(const [i,s] of ['li:nth-child(25)','tbody tr:nth-child(25)'].entries()){const r=P.q('#v-doc '+s).getBoundingClientRect();o.push([Math.round(L[i].b[1]-r.y),Math.round(L[i].b[0]-r.x)])}return o})()"
    a.js("(async()=>{P.tool('pen');for(const s of ['li:nth-child(25)','tbody tr:nth-child(25)']){const e=P.q('#v-doc '+s);e.scrollIntoView({block:'center'});await P.sleep(200);const r=e.getBoundingClientRect();await P.stroke([r.x+10,r.y+12],[r.x+60,r.y+12])}P.view();return 1})()"); b=a.js(at)
    for what,do in (('본문 폭',"P.click('#v-width [data-width=full]')"),('글자 크기',"P.item('#view-menu','글자 크게')")):
        a.js(do); a.js("P.sleep(700)"); c=a.js(at); ok(94,what+'을 바꿔도 목록 항목과 표 줄의 판서가 그 자리',all(abs(x[0]-y[0])<=3 for x,y in zip(b,c)),b,c)
    f=export(a,"P.menu('export')",'긴목록.pdf'); d=f and pdf(f)
    if ok(109,'긴 목록과 표를 내보냄',d and d['n']>=2 and '30줄' in ''.join(d['text']),d and d['n']):
        import fitz; D=fitz.open(f); got=[]
        for key in ('25번째 항목입니다','25줄'):
            for p in D:
                h=p.search_for(key)
                if h: got.append(any(abs(g['rect'].y0-h[0].y0)<14 and g['rect'].x0<h[0].x1+60 for g in p.get_drawings() if g['type']=='s' and g['rect'].width>15)); break
        ok(109,'내보낸 판서가 그 항목과 줄에 있음',got==[True,True],got)
    a.js("P.click('#v-width [data-width=normal]')"); a.js("P.item('#view-menu','원본 크기')")
def t_table(a):
    only(a)
    w='아주 긴 낱말이 든 칸 '*6; a.open(put(a,'표.md',f'| 가운데 | 오른쪽 | 왼쪽 |\n|:-:|--:|---|\n| 1 | 2 | 3 |\n\n|'+f' {w} |'*9+'\n|'+'---|'*9+'\n|'+' DataFrame |'*9+'\n\n| '+'a'*200+' | b |\n|---|---|\n| 1 | 2 |\n\n![](없음.png) ![](attachment:q.png) ![](C:\\\\x\\\\y.png)\n'))
    r=a.js("(()=>{const w=P.v();return {al:[...P.d().querySelectorAll('#v-doc td')].slice(0,3).map(e=>w.getComputedStyle(e).textAlign.replace('-webkit-','')),over:[...P.d().querySelectorAll('#v-doc table')].map(t=>t.offsetWidth-t.parentElement.clientWidth)}})()"); ok(84,'표의 정렬과 넓은 표',r['al'][:2]==['center','right'] and all(x<=0 for x in r['over']),r)
    t=time.time(); f=export(a,"P.menu('export')",'표.pdf'); sec=time.time()-t; ok(109,'없는 그림이 든 문서도 바로 내보냄',f and sec<8,round(sec,1))
def t_again(a):
    only(a)
    """저장 도중의 빈 파일, 접은 목차, 새로 생긴 그림, MCP의 보이는 글"""
    body='# 가\n\n![](늦은.png)\n\n## 나\n\n'+'본문 글입니다. '*400+'\n\n# 다\n\n## 라\n\n'+'다른 글입니다. '*400+'\n'; p=put(a,'다시.md',body); a.open(p)
    a.js("(async()=>{const b=P.q('#side-btn');if(P.q('#v-toggle-left').getAttribute('aria-pressed')!=='true')b.click();await P.sleep(300);P.q('#v-toc .v-twist[aria-expanded]').click();P.q('#v-viewer').scrollTop=400;return 1})()"); n=a.js("[...P.d().querySelectorAll('#v-toc .v-node')].filter(e=>!e.hidden).length")
    open(p,'w').write(''); time.sleep(.5); mid=a.js(TXT); open(p,'w',encoding='utf-8').write(body+'\n새 글\n'); put(a,'늦은.png',png(44,10,(1,2,3))); r=a.js("(async()=>{const o=await P.wait(()=>P.q('#v-doc').textContent.includes('새 글'),9000);await P.sleep(300);return [!!o,P.q('#v-viewer').scrollTop,[...P.d().querySelectorAll('#v-toc .v-node')].filter(e=>!e.hidden).length]})()"); ok(88,'다시 그려도 자리와 접은 목차가 남음',r[0] and abs(r[1]-400)<=30 and r[2]==n,r,n,len(mid))
    ok(88,'나중에 생긴 그림이 보임',a.js("P.wait(()=>P.q('#v-doc img').naturalWidth===44,9000)"))
    s=a.js("P.v().hvRead.shown()"); ok(294,'AI가 읽는 보이는 글은 보이는 문단만','본문 글' in s and '새 글' not in s,s[:60],len(s))
def t_mark2(a):
    only(a)
    p=put(a,'굵게.md','이것은 **중요**한 말이다. 값 $a_i$ 끝\r\n\r\n| a \\| b | 값 |\r\n|---|---|\r\n| x | 값둘 |\r\n'); a.open(p)
    mk="(async()=>{P.click('#v-marker [data-color=yellow]');await P.sleep(900);return P.q('#v-toast').hidden?'':P.q('#v-toast').textContent})()"
    for w in ('중요','값둘'): a.js(SEL%json.dumps(w)); t=a.js(mk); ok(89,'강조 '+w,t=='',t)
    t=rd(p); ok(89,'굵은 글씨와 표를 지키며 원본에 씀',t=='이것은 <mark>**중요**</mark>한 말이다. 값 $a_i$ 끝\r\n\r\n| a \\| b | 값 |\r\n|---|---|\r\n| x | <mark>값둘</mark> |\r\n',t); ok(89,'화면도 굵은 글씨',a.js("!!P.q('#v-doc mark strong')"))
