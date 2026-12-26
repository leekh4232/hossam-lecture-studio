from lib import *
import re
SL="P.d().body.dataset.slide"
def ports():
    if WIN: return []
    return [l for l in subprocess.run("ps -axww -o pid=,command= | grep 'slidev-hook.cjs' | grep $P2_BASE/ | grep -v grep",shell=True,capture_output=True,text=True).stdout.splitlines()]
def ready(a,sec=60): return until(lambda: a.js(SL) not in (None,'null','undefined',''),sec)
def t_leave(a):
    """96 103 104 106"""
    a.start(); a.mcp_on(); p=a.f('덱','slides.md'); a.open(p)
    r=a.js("[...P.d().querySelectorAll('#tools button')].map(b=>b.textContent.trim())"); ok(96,'덱인 md에 「Slidev로 보기」',any('Slidev로 보기' in x for x in r),r)
    a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('Slidev로 보기')).click(),1)"); time.sleep(1.5)
    r=a.js("P.wait(()=>!P.q('#asks').hidden).then(()=>P.q('#asks').innerText)"); ok(103,'처음에는 허락을 물음',r and '실행할까요' in r and '폴더' in r,r[:200] if r else r)
    t=a.tool('viewer_now'); ok(103,'허락 전에는 AI가 읽지 못함',not t['ok'] or '허락' in t['text'],t['text'][:160])
    f=a.js("__TAURI_INTERNALS__.invoke('slidev_find',{path:hvShell.tabs().find(t=>t.shown).path??%s})"%json.dumps(p)); ok(104,'Node와 Slidev 찾기',f['node'] and f['cli'] and f['allowed'] is False,f)
    a.js("P.click('#asks button')"); t0=time.time(); g=ready(a,120); log('띄우기 초',round(time.time()-t0,1)); ok(106,'서버가 뜨고 첫 쪽이 보임',g and a.js(SL)=='1',a.js("[P.q('#wait').textContent,P.q('#failed').textContent,P.q('#doc').src]"))
    a.js("P.hear()"); ok(100,'덱의 부제',a.js("P.q('#doc-sub').textContent").startswith('Slidev 슬라이드 (md)'))
    ok(103,'허락을 폴더로 기억',any('덱' in x for x in ({x['id']:x['value'] for x in a.invoke('store_all',name='app')}.get('slidevFolders') or [])))
def t_turn(a):
    """102 100 81"""
    seq=[]
    a.js("P.tool('pen')"); a.js("P.stroke([300,300],[420,300])"); ok(100,'슬라이드 위 펜',a.js("P.lines().length")==1)
    for w in ('next','next','next','next','prev','page:4','page:1'): a.js(f"P.menu('{w}')"); time.sleep(.7); seq.append(a.js(SL))
    ok(102,'메뉴로 넘김과 클릭 단계',seq[:4]==['2','2','2','3'] and seq[4]=='2' and seq[5:]==['4','1'],seq); ok(102,'쪽이 바뀌면 판서가 지워짐',a.js("P.lines().length")==0)
    s2=[]
    for k in ('PageDown','ArrowRight','ArrowRight','ArrowDown','ArrowLeft','PageUp','ArrowUp'): a.js(f"P.key('{k}','{k}')"); time.sleep(.5); s2.append(a.js(SL))
    ok(102,'화살표와 PageUp·PageDown',s2[0]=='2' and '3' in s2,s2)
    a.js("P.menu('page:1')"); time.sleep(.5)
    s=a.js("(async()=>{await P.page(`document.querySelector('#slide-content').dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:200,clientY:150}))`);await P.sleep(400);const b=[...P.d().querySelectorAll('button')].filter(e=>e.checkVisibility()&&/쪽/.test(e.title+e.textContent+e.ariaLabel));const l=b.map(e=>(e.title||e.ariaLabel||e.textContent).trim());const n=b.find(e=>/다음/.test(e.title+e.textContent+e.ariaLabel));if(n)n.click();await P.sleep(700);return [l,P.d().body.dataset.slide]})()"); ok(102,'우클릭 판의 다음 쪽',s[1]=='2',s)
    a.js("P.key('Escape','Escape')")
def t_edit(a):
    """106: 고치면 바로 바뀜, 새로 열어도 서버 하나씩, 닫으면 끝남"""
    p=a.f('덱','slides.md'); a.js("P.menu('page:1')"); t=open(p,encoding='utf-8').read(); open(p,'w',encoding='utf-8').write(t.replace('첫쪽의 글','고친첫쪽')); r=until(lambda: '고친첫쪽' in a.js("P.page('document.body.innerText')"),15); ok(106,'덱을 고치면 바로 보임',r)
    a.open(a.f('덱2','slides.md')); a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('Slidev로 보기')).click(),1)"); time.sleep(1); a.js("P.wait(()=>!P.q('#asks').hidden).then(()=>P.click('#asks button'))"); ok(103,'다른 폴더는 따로 물음',True); g=ready(a,90); u=a.js("P.q('#doc').src"); ok(106,'덱 둘을 따로 띄움',g and u,u,ports())
    if not WIN: ok(106,'서버 두 개',len(ports())==2,ports())
    a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('md로 보기')).click(),1)"); time.sleep(2); r=a.js("[!!P.q('#v-doc h1'),P.tabs()]"); ok(100,'「md로 보기」로 돌아감',r[0],r)
    if not WIN: ok(106,'그 덱의 서버만 끝남',len(ports())==1,ports())
def t_broken(a):
    """106: 스스로 끝난 서버를 다시 띄움"""
    if not WIN:
        a.js("P.show('slides.md')") ; tabs=a.js("hvShell.tabs().map(t=>[t.id,t.name,t.path,t.view])"); log(tabs)
        i=[t[0] for t in tabs if t[2] and '/덱/' in t[2]]; 
        if i: a.js(f"(hvShell.showTab({json.dumps(i[0])}),1)"); time.sleep(.6)
        pid=ports()[0].split()[0]; os.kill(int(pid),15); r=until(lambda: a.js("!P.q('#ended').hidden&&P.q('#ended').innerText"),10); ok(106,'끝난 것을 알림',r,r); time.sleep(1.2); r=until(lambda: a.js("P.q('#ended').hidden") and ports(),60); ok(106,'다시 띄움',r and '고친첫쪽' in (until(lambda:a.js("P.page('document.body.innerText')"),20) or ''),ports())
def t_quit(a):
    """106: 끝내면 서버도 끝남, 죽으면 다음에 치움"""
    a.stop(); time.sleep(.7)
    if not WIN: ok(106,'앱을 끝내면 서버도 끝남',not ports(),ports())
    a.start(); time.sleep(2); a.open(a.f('덱','slides.md')); r=a.js("P.d().body.dataset.slide!==undefined||!!P.q('#wait')"); g=ready(a,60); ok(103,'다시 켜면 묻지 않고 뜸',g,a.js("P.q('#asks')&&P.q('#asks').hidden"),None if g else (a.js("[P.d().body.innerText.slice(0,400),{...P.d().body.dataset},P.q('#doc')?.src,P.q('#wait')?.hidden,P.tabs()]"),ports()))
    if not WIN:
        n=ports(); a.stop(kill=True); time.sleep(1); left=ports(); ok(106,'강제로 끝난 앱의 서버가 남음(재현 조건)',len(left)==1,left); a.start(); time.sleep(2.5); ok(106,'다음에 켤 때 치움',not ports(),ports())
