# 맥 앱의 WebKit에서: 강조를 무작위로 쓰기, 판서가 제 줄을 따라가기, 되돌리기 뒤 목차, 내보내기의 숨은 판서
from lib import *
from extra import put,only
import re
W=os.path.join(HERE,'wk','')
def rd(p): return open(p,encoding='utf-8',newline='').read()
IN="const w=P.v(),X=(function(window,document,getSelection,NodeFilter,MouseEvent,PointerEvent,Element,requestAnimationFrame){return %s})(w,w.document,()=>w.getSelection(),w.NodeFilter,w.MouseEvent,w.PointerEvent,w.Element,w.requestAnimationFrame);"
# 숨은 창의 타이머는 1초로 느려지므로 메시지로 대신함
FAST="{const w=P.v();if(!w.__fast){w.__fast=1;const real=w.clearTimeout.bind(w),off=new Set();let n=5e8;w.setTimeout=(f,ms=0,...a)=>{const id=++n,end=performance.now()+ms,c=new MessageChannel();c.port1.onmessage=()=>{if(off.delete(id))return c.port1.close();if(performance.now()<end)return c.port2.postMessage(0);c.port1.close();f(...a)};c.port2.postMessage(0);return id};w.clearTimeout=id=>id>5e8?off.add(id):real(id)}}"
strip=lambda t: re.sub(r'[*_~]','',re.sub(r'</?(?:b|i|u|mark|strong|em|del)(?:\s[^>]*)?>','',t,flags=re.I))
empty=lambda t: len(re.findall(r'<(b|i|u|mark)(?:\s[^>]*)?></\1>',t))
def cells(p): return [rd(p)] if p.endswith('.md') else [''.join(c['source']) for c in json.loads(rd(p))['cells']]
def t_fuzz(a):
    a.start(); n=dict(문서=0,누름=0,씀=0,거절=0,글자바뀜=0,화면바뀜=0,다른자리=0,빈태그=0); act=rd(W+'act.js'); end=time.time()+70; i=0
    while time.time()<end and i<28:
        name=f"무{i//2}.{('md','ipynb')[i%2]}"; i+=1; p=put(a,name,rd(W+name)); a.open(p); was=cells(p)
        r=a.js("(async()=>{"+FAST+IN%act.replace('setTimeout(','w.setTimeout(')+"let s=%d;const o=[];const e=performance.now()+6000;for(let k=0;k<30&&performance.now()<e;k++){s=s*48271%%2147483647;o.push(await X(s));await new Promise(f=>w.setTimeout(f,5))}return o})()"%(9000+i),sec=60)
        time.sleep(.3); now=cells(p); r=[x for x in r if x]; n['문서']+=1; n['누름']+=len(r); w=[x for x in r if x['wrote']]; n['씀']+=len(w); n['거절']+=len(r)-len(w)
        n['글자바뀜']+=sum(strip(x)!=strip(y) for x,y in zip(was,now)); n['화면바뀜']+=sum(not x['same'] for x in w); n['다른자리']+=sum(bool(x['wrong']) for x in w); n['빈태그']+=max(0,sum(map(empty,now))-sum(map(empty,was)))
        if strip(''.join(was))!=strip(''.join(now)): log('바뀜',name)
        if i%6==0: only(a)
    ok('강조','무작위 강조',n['씀']>300 and not any(n[k] for k in ('글자바뀜','화면바뀜','다른자리','빈태그')),n)
F='긴 글이 줄을 바꾸며 이어집니다. '*14
def ink(a,code): return a.js("(async()=>{const ink=P.v().ink;"+code+"})()")
def near(a,what,places,slack=5):
    pl=json.dumps(places,ensure_ascii=False); r=None
    for _ in range(12):
        r=ink(a,f"return await ink.off(...{pl})")
        if all(x and abs(x[0])<=slack and abs(x[1])<=40 for x in r): break
        time.sleep(.2)
    ok('판서',what,all(x and abs(x[0])<=slack and abs(x[1])<=40 for x in r),r)
def load(a): a.js("(()=>{"+IN%rd(W+'ink.js')+"X();return 1})()")
def t_ink(a):
    if not a.p: a.start()
    tb='<table><tbody>'+''.join(f'<tr><td>줄{i}</td><td>같은 값</td></tr>' for i in range(6))+'</tbody></table>'
    li=f'- 바깥 항목 {F}\n  - 안쪽 하나 {F}\n  - 안쪽 둘\n- 다음 항목\n'
    md=f'# 제목\n\n{F}\n\n{li}\n> 인용의 처음 {F}\n>\n> - 인용 속 항목 {F}\n>\n> 인용의 마지막 문단\n\n끝 문단\n'
    c=lambda t,s,**o: dict(cell_type=t,metadata={},source=s,**o)
    nb=json.dumps(dict(cells=[c('markdown',f'설명 문단 {F}\n\n{li}'),c('code','import pandas\nlast_line',execution_count=1,outputs=[dict(output_type='execute_result',execution_count=1,metadata={},data={'text/html':tb})]),c('markdown','뒤의 글')],metadata={},nbformat=4,nbformat_minor=5))
    for name,doc,pl in (('판서.md',md,[['바깥 항목'],['안쪽 하나'],['안쪽 둘'],['다음 항목'],['인용의 처음'],['인용 속 항목'],['인용의 마지막'],['끝 문단']]),('판서.ipynb',nb,[['설명 문단'],['바깥 항목'],['last_line'],['줄3'],['뒤의 글']])):
        a.open(put(a,name,doc)); load(a); j=json.dumps(pl,ensure_ascii=False); ink(a,f"await ink.under(...{j});return 1"); near(a,name+' 그림',pl)
        for s in ('zoom-in','zoom-in','zoom-in','zoom-reset'): a.js(f"P.menu('{s}')"); near(a,f'{name} {s}',pl)
        for s in ('#v-width [data-width=full]','#v-width [data-width=normal]','#v-font-up','#v-font-down'): a.js(f"P.click('{s}')"); near(a,f'{name} {s}',pl,12)
    svg=lambda col: f'<svg xmlns="http://www.w3.org/2000/svg" width="300" height="60"><rect width="300" height="60" fill="{col}"/></svg>'
    put(a,'가.svg',svg('red')); put(a,'나.svg',svg('blue')); b='![](가.svg)\n\n![](나.svg)\n\n![](가.svg)\n\n같은 문단\n\n사이 글\n\n같은 문단\n\n| 이름 | 값 |\n|---|---|\n'+'| 같은 | 줄 |\n'*4+'\n끝\n'
    p=put(a,'같은글.md',b); pl=[['#2'],['#3'],['같은 문단',1],['같은',4]]; a.open(p); a.js("P.sleep(500)"); load(a); ink(a,f"await ink.under(...{json.dumps(pl)});return 1"); near(a,'그림과 같은 글',pl)
    for k,t in enumerate(('새 문단\n\n'+b,b.replace('사이 글','고친 글'),b)):
        put(a,'같은글.md',t+f'\n{k}번째\n'); a.js(f"P.wait(()=>P.q('#v-doc').textContent.includes('{k}번째')&&[...P.d().querySelectorAll('#v-doc img')].every(i=>i.naturalWidth===300))"); near(a,f'문서를 고침 {k}',pl)
    a.open(put(a,'접기.md','<details open><summary>여닫기</summary>\n\n접히는 문단\n\n</details>\n\n아래 글\n')); load(a); ink(a,'await ink.under(["접히는 문단"],["아래 글"]);return 1')
    n=[]
    for _ in 1,2: a.js("(async()=>{P.click('#v-doc summary');await P.sleep(400)})()"); n.append(ink(a,'return ink.lines().length'))
    ok('판서','접으면 숨고 펴면 돌아옴',n==[1,2],n)
def t_again(a):
    """두 번째 검토의 에러: 안쪽 목록, 빈 셀, 두 단, 표 뒤의 수식, 읽던 자리, 빈칸 든 강조"""
    if not a.p: a.start()
    c=lambda t,s,**o: dict(cell_type=t,metadata={},source=s,**o); code=lambda s: c('code',s,execution_count=1,outputs=[]); nb=lambda *x: json.dumps(dict(cells=x,metadata={},nbformat=4,nbformat_minor=5))
    def go(name,was,pl,now,seen):
        a.open(put(a,name,was)); load(a); j=json.dumps(pl,ensure_ascii=False); ink(a,f"await ink.under(...{j});return 1"); near(a,name+' 그림',pl)
        put(a,name,now); a.js(f"P.wait(()=>P.q('#v-doc').textContent.includes('{seen}'))"); near(a,name+' 고침',pl)
    go('안쪽.md','- 준비물\n  - 연필\n  - 지우개\n',[['준비물'],['연필']],'- 준비물\n  - 연필\n  - 색종이\n  - 가위\n','색종이')
    go('빈셀.ipynb',nb(code('a = 1'),code(''),code('b = 2')),[['>pre.hljs',1]],nb(code('changed = 1'),code(''),code('added = 3'),code('b = 2')),'added')
    two=lambda r: f'<table><tr valign="top"><td><p style="width:300px;white-space:normal">왼쪽 글 {F}왼쪽 끝</p></td><td><p>오른쪽 {r}</p><p>둘째 {F}</p></td></tr></table>\n'
    go('두단.md',two('원래'),[['왼쪽 글'],['둘째']],two('고친 글'),'고친 글')
    go('겹친.md',f'<div><div>겉의 글 {F}<p>속 문단 {F}</p></div></div>\n\n이웃 글\n',[['겉의 글'],['속 문단']],f'<div><div>겉의 글 {F}<p>속 문단 {F}</p></div></div>\n\n고친 이웃\n','고친 이웃')
    a.js("P.menu('zoom-in')"); near(a,'겹친.md zoom-in',[['겉의 글'],['속 문단']]); a.js("P.menu('zoom-reset')")
    p=put(a,'일부.md','<b>첫 문단\n\n둘째 문단</b>\n\n셋째 문단\n'); a.open(p); a.js("(async()=>{const w=P.v(),d=P.d(),t=[...d.querySelectorAll('#v-doc p')].slice(-2).map(e=>{const i=d.createTreeWalker(e,4);let n,l;while(n=i.nextNode())if(n.data.trim())l=n;return l});w.getSelection().setBaseAndExtent(t[0],0,t[1],t[1].length);P.q('#v-doc').dispatchEvent(new w.MouseEvent('mouseup',{bubbles:true}));await P.sleep(300);P.click('#v-marker [data-tag=b]');await P.sleep(900)})()"); ok('강조','일부 문단만 골라도 나머지의 굵게가 남음',rd(p)=='<b>첫 문단\n\n둘째 문단</b>\n\n<b>셋째 문단</b>\n',rd(p))
    a.open(put(a,'표수식.md','| a | b |\n|---|---|\n| 1 | 2 |\n$$\ny = x\n$$\n\n$$\nz\n$$\n')); r=a.js("[P.d().querySelectorAll('#v-doc .hv-math').length,/[\\ufdd0\\ufdd1]/.test(P.q('#v-doc').textContent)]"); ok('수식','표 바로 뒤의 여러 줄은 글자 그대로',r==[1,False],r)
    import md; p=put(a,'빈칸.md','# <b>제목 </b>\n\n글\n'); a.open(p); s=a.js(md.SEL%json.dumps('제목')); a.js("(async()=>{P.click('#v-marker [data-tag=b]');await P.sleep(900)})()"); ok('강조','끝에 빈칸이 든 강조가 지워짐',rd(p)=='# 제목 \n\n글\n',rd(p))
def t_pdf(a):
    """접은 글을 펴고 그은 판서와 이모지가 걸린 문단: 앱의 PDF"""
    if not a.p: a.start()
    p=put(a,'접은글.md','<details><summary>여닫기</summary>\n\n'+'\n\n'.join(f'접힌 문단 {i}번 {F}' for i in range(40))+'\n\n</details>\n\n'+'가'*59+'😀 이모지 문단\n'); a.open(p); load(a)
    a.js("P.click('#v-doc summary')"); ink(a,"await ink.under(['접힌 문단 39번'],['이모지 문단']);return 1"); a.js("P.answer('.*',true)+P.answer('message.*','PDF로 저장')"); a.js("P.click('#save-btn')")
    out=until(lambda: [x for x in os.listdir(a.down) if unicodedata.normalize('NFC',x).startswith('접은글') and x.endswith('.pdf')],60); time.sleep(1); ok('PDF','만들어짐',bool(out),out,a.js('P.said.slice(-2)'))
    if out: pdf(os.path.join(a.down,out[0]))
def pdf(path):
    import fitz
    d=fitz.open(path); n=[len(p.get_text().strip()) for p in d]; ok('PDF','빈 쪽이 없음',len(n)>1 and min(n)>50,n)
    for w in ('접힌 문단 39번','이모지 문단'):
        got=[]
        for p in d:
            for r in p.search_for(w):
                got+=[[round(g['rect'].y0-r.y1,1),round(g['rect'].x0-r.x0,1),round(g['rect'].width/r.width,2)] for g in p.get_drawings() if 's' in g['type'] and abs(g['rect'].y0-r.y1)<8 and abs(g['rect'].x0-r.x0)<8]
        ok('PDF',f'{w}의 판서가 제자리',len(got)==1 and .8<got[0][2]<1.2,got)
def t_reset(a):
    if not a.p: a.start()
    a.open(put(a,'되돌림.md','# 가\n\n## 나\n\n글\n')); L="P.q('#v-toggle-left').getAttribute('aria-pressed')"; b=a.js(L)
    a.js("(async()=>{if(P.q('#v-toggle-left').getAttribute('aria-pressed')!=='true')P.click('#v-toggle-left');await P.sleep(300)})()"); o=a.js(L)
    a.js("P.item('#more-menu','md 보기 설정')"); time.sleep(1.2)
    a.js("(async()=>{P.answer('message.*되돌릴','되돌리기');[...document.querySelectorAll('iframe')].find(f=>f.contentWindow.location.pathname.endsWith('/md/options.html')).contentDocument.getElementById('reset').click();await P.sleep(900);hvShell.closeSettings()})()"); n=a.js(L)
    ok('되돌리기','되돌린 뒤 목차가 새 문서처럼 접힘',o=='true' and n!='true',[b,o,n])
