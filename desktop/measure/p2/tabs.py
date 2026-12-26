# 탭이 스스로 사라지는지: 여닫음을 모두 적어 두고 한꺼번에 열기, 다시 읽는 도중에 열기, 뒤의 파일이 없어지기
from lib import *
from extra import put
import random
def fire(a,*ps): return subprocess.Popen([a.exe,*ps],env={**a.env,'HV_TEST_EVAL':''},stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
SPY="(()=>{window.__gone=[];const r=Element.prototype.remove;HTMLIFrameElement.prototype.remove=function(){__gone.push(new Error().stack.split('\\n').slice(0,6).join(' < '));return r.call(this)};return 1})()"
def names(a): return sorted(unicodedata.normalize('NFC',str(x).lstrip('*')) for x in a.js("P.tabs()"))
def same(a,want,sec=25):
    until(lambda: names(a)==sorted(want),sec); time.sleep(1.5); return names(a)==sorted(want)
def arm(a): a.js(HELP+';1',raw=True); a.js(SPY)
def t_all(a):
    a.start(); a.js(SPY)
    kinds=[('md','# 글\n\n본문\n'),('ipynb','{"cells":['),('html','<h1>글</h1>'),('md','# 글\n\n$a_i$\n'),('ipynb','')]
    ps=[put(a,f'묶{i}.{kinds[i%5][0]}',kinds[i%5][1]) for i in range(20)]; want=[os.path.basename(p) for p in ps]
    fire(a,*ps); ok(5,'20개를 한꺼번에 열어도 모두 탭으로',same(a,want),len(names(a)))
    more=[put(a,f'따로{i}.md',f'# 따로 {i}\n') for i in range(12)]; want+=[os.path.basename(p) for p in more]
    for p in more: fire(a,p); time.sleep(.05)
    ok(5,'따로따로 잇달아 12개를 더 열어도 모두 남음',same(a,want),len(names(a)))
    a.js("(async()=>{for(const t of hvShell.tabs()){hvShell.showTab(t.id);await P.sleep(60)}await P.sleep(1500);return 1})()",sec=60)
    ok(5,'잠든 탭을 빠르게 모두 넘겨도 남음',same(a,want) and a.js('__gone')==[],a.js('__gone'))
    gone=[p for p in ps[:8]]
    for p in gone: os.rename(p,p+'.치움')
    time.sleep(3); a.js("(async()=>{for(const t of hvShell.tabs().slice(0,9)){hvShell.showTab(t.id);await P.sleep(1300)}return 1})()",sec=60)
    ok(5,'연 파일이 없어져도 탭과 보던 글이 남음',same(a,want) and a.js('__gone')==[],a.js('__gone'))
    for p in gone: os.rename(p+'.치움',p)
    a.js("(P.said.length=0,setTimeout(()=>location.reload(),50),1)",raw=True); time.sleep(.35)
    late=[put(a,f'도중{i}.md','# 도중\n') for i in range(3)]; want+=[os.path.basename(p) for p in late]
    for p in late: fire(a,p); time.sleep(.15)
    until(lambda: a._raw("document.readyState==='complete' && !!window.hvShell",'main',2),40); arm(a)
    ok(5,'화면이 다시 읽히는 도중에 열어도 앞의 것과 새것이 모두 있음',same(a,want),len(names(a)),len(want),sorted(set(want)-set(names(a))))
    a.js("(async()=>{for(const t of hvShell.tabs()){hvShell.showTab(t.id);await P.sleep(40)}await P.sleep(1000);return 1})()",sec=60)
    ok(5,'되살린 탭을 모두 넘겨도 남음',same(a,want) and a.js('__gone')==[],a.js('__gone'))
    dup=len(want); fire(a,*ps[:5]); time.sleep(2); ok(5,'열린 문서를 다시 열면 탭이 늘거나 줄지 않음',len(names(a))==dup,len(names(a)),dup)
    n=a.js("(async()=>{const s=hvShell.tabs();hvShell.closeTab(s[3].id);await P.sleep(800);return [s.length,hvShell.tabs().length,s[3].name,hvShell.tabs().some(t=>t.name===s[3].name)]})()"); ok(5,'×는 그 탭 하나만 닫음',n[1]==n[0]-1 and not n[3] and len(a.js('__gone'))==1,n)
def t_five(a):
    """전에 사라졌던 그 순서"""
    a.stop(); a.fresh(); a.start(); a.js(SPY); want=[]
    for n,c in (('옛.md','# 옛\n\n안녕하세요 똠방각하\n'.encode('cp949')),('유티.md','\ufeff# 열여섯\n'.encode('utf-16-le')),('줄표.md','---\n# 첫\n---\n'),('큰그림.md','# 큰\n\n![](data:image/png;base64,'+'A'*16_000_000+')\n\n$a_i$\n'),('빈.ipynb',''),('잘린.ipynb','{"cells":['),('옛.ipynb','{"worksheets":[{"cells":[]}],"nbformat":3}'),('줄그림.ipynb','{"cells":[],"metadata":{},"nbformat":4,"nbformat_minor":5}')):
        a.open(put(a,n,c)); want.append(n)
        if n=='큰그림.md': a.js("P.close()"); want.remove(n); a.js("(__gone.length=0,1)")
    ok(5,'그때의 순서로 열어도 탭이 모두 남고 물음 창이 없음',same(a,want) and a.js('__gone')==[] and a.js('P.said')==[],names(a),a.js('P.said'))
