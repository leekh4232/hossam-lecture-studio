from lib import *
import deck,export
def t_long(a):
    """검토 1: 끝없이 긴 경로"""
    a.start(); a.open(a.f('웹','긴길.html')); time.sleep(3); ok('검토1','긴 경로가 든 html을 열어도 앱이 살아 있음',a.p.poll() is None and a.js("P.name()")=='긴길.html')
def t_frames(a):
    """검토 2"""
    a.open(a.f('웹','차례.html')); r=a.js("P.page(`(async()=>{document.getElementById('in').click();await new Promise(r=>setTimeout(r,900));return [location.pathname.endsWith(encodeURIComponent('차례')+'.html')||decodeURIComponent(location.pathname),frames.body.document.body.innerText]})()`)"); ok('검토2','목차의 링크가 안쪽 틀에 열림','안쪽쪽' in r[1],r)
    a.open(a.f('웹','옛틀.html')); r=a.js("P.page(`(async()=>{await new Promise(r=>setTimeout(r,500));frames.menu.document.getElementById('m').click();await new Promise(r=>setTimeout(r,900));return [frames.length,frames.menu.document.body.innerText,frames.main.document.body.innerText]})()`)"); ok('검토2','frameset의 목차',r[0]==2 and '안쪽쪽' in r[2],r)
    a.js("P.page(`(frames.main.document.getElementById('top').click(),1)`)"); time.sleep(1); r=a.js("P.page(`document.querySelector('h1')&&document.querySelector('h1').textContent`)"); ok('검토2','_top은 문서 전체가 바뀜',r=='HTML 문서',r)
    a.open(a.f('웹','차례.html')) if False else None
def webs(a): return [x[1] for x in a.js("P.said") if x[0]=='open_web']
def t_links(a):
    """검토 4, 다시 읽은 것 1·3"""
    a.open(a.f('웹','가.html')); a.js("(P.answer('open_web',null),P.said.length=0,1)")
    a.js("(()=>{const o={isActive:true};P.v().__act=o;Object.defineProperty(P.v().navigator,'userActivation',{configurable:true,value:o});return 1})()")
    a.js("P.page(`(async()=>{for(let i=0;i<6;i++){parent.postMessage({hv:true,kind:'link',href:'https://example.com/spam'+i},'*');await new Promise(r=>setTimeout(r,120))}})()`)"); time.sleep(.3); r=webs(a); ok('검토4','잇달아 보낸 여섯에 하나만 열림',len(r)==1,r)
    time.sleep(1.5); a.js("P.page(`document.getElementById('l').click()`)"); time.sleep(2); a.js("P.page(`document.getElementById('l').click()`)"); time.sleep(.5); r=webs(a); ok('검토4','2초 간격으로 누른 둘이 모두 열림',len(r)==3,r)
    a.js("(P.v().__act.isActive=false,1)"); time.sleep(1.2); a.js("P.page(`parent.postMessage({hv:true,kind:'link',href:'https://example.com/none'},'*')`)"); time.sleep(.5); ok('검토4','누름이 없으면 열리지 않음',len(webs(a))==3)
    a.open(a.f('웹','차례.html')); a.js("(()=>{Object.defineProperty(P.v().navigator,'userActivation',{configurable:true,value:{isActive:true}});P.said.length=0;return 1})()")
    a.js("P.page(`(()=>{const d=frames.body.document;const l=d.createElement('a');l.href='https://example.com/inner';d.body.append(l);l.click();d.body.dispatchEvent(new (frames.body.KeyboardEvent)('keydown',{code:'KeyP',key:'p',bubbles:true,cancelable:true}));return 1})()`)"); time.sleep(.6)
    r=webs(a); ok('다시3','안쪽 틀의 웹 링크가 열림',r==['https://example.com/inner'],r); ok('다시3','안쪽 틀에서 누른 펜 글쇠',a.js("P.d().body.dataset.markupTool")=='pen')
def kill(port):
    if WIN: powershell(f"Get-NetTCPConnection -LocalPort {port} -State Listen | % {{ Stop-Process -Id $_.OwningProcess -Force }}")
    else:
        l=[x for x in deck.ports() if x.rstrip().endswith(str(port))]; os.kill(int(l[0].split()[0]),15)
def t_hash(a):
    """검토 5와 3"""
    a.stop(); a.start()
    ok('검토5','hash 덱을 띄움',export.slides(a,a.f('해시덱','slides.md'))); a.js("P.menu('page:3')"); time.sleep(.8); a.js("P.tool('pen')"); a.js("P.stroke([300,300],[420,300])"); u=a.js("P.q('#doc').src"); port=int(u.split(':')[2].split('/')[0])
    # 고칠 수 없게 덱을 깨뜨려 서버가 끝난 채로 둠
    p=a.f('해시덱','slides.md'); t=open(p,encoding='utf-8').read(); open(p,'w',encoding='utf-8').write(t.replace('theme: default','theme: 없는테마')); time.sleep(1); 
    try: kill(port)
    except IndexError: pass
    r=until(lambda: a.js("!P.q('#ended').hidden&&!P.q('#ended button').hidden"),45); ok('검토3','끝난 채로 있음',r,a.js("P.q('#ended').innerText.slice(0,60)"))
    ok('검토3','다른 덱을 띄움',export.slides(a,a.f('덱2','slides.md'))); u2=a.js("P.q('#doc').src"); ok('검토3','끝난 탭의 포트를 쓰지 않음',f':{port}/' not in u2,u,u2)
    open(p,'w',encoding='utf-8').write(t); i=[x['id'] for x in a.js("hvShell.tabs().map(t=>({id:t.id,path:t.path}))") if '해시덱' in (x['path'] or '')][0]; a.js(f"(hvShell.showTab({json.dumps(i)}),1)"); r=until(lambda: a.js("P.q('#ended').hidden"),60); g=until(lambda: 'const a' in (a.js("P.page('document.querySelector(\"#slide-content\").innerText')") or ''),30); time.sleep(1)
    ok('검토5','다시 뜬 뒤 보던 쪽과 판서',r and g and a.js("P.d().body.dataset.slide")=='3' and a.js("P.lines().length")==1,a.js("[P.d().body.dataset.slide,P.lines().length,P.q('#doc').src]"))
