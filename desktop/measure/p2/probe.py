# 윈도우 진단: 문서 틀이 앱 명령을 부를 수 있는지, 덱 틀 안의 상태
from lib import *
import export
def targets(a): return json.load(urllib.request.urlopen(f'http://127.0.0.1:{a.dbg}/json',timeout=10))
def ev(ws,code):
    c=CDP(ws); r=c.do('Runtime.evaluate',expression=code,returnByValue=True,awaitPromise=True); c.s.close(); return r.get('result',{}).get('value',r)
IPC="""Promise.race([(async()=>{const out=[];for(const [c,x] of [['store_all',{name:'app'}],['slidev_find',{path:'C:/p2'}]]){try{out.push([c,'됨',JSON.stringify(await window.__TAURI_INTERNALS__.invoke(c,x)).slice(0,120)])}catch(e){out.push([c,'거절',String(e).slice(0,160)])}}return out})(),new Promise(r=>setTimeout(()=>r('답 없음'),6000))])"""
def t_ipc(a):
    """문서 틀의 명령"""
    a.start(); a.open(a.f('웹','가.html')); r=a.js(f"P.page({json.dumps(IPC)})",sec=20); ok('보안','html 문서가 앱의 명령을 못 부름','됨' not in json.dumps(r,ensure_ascii=False),r)
    a.js("P.page(`(__TAURI_INTERNALS__.invoke('store_put',{name:'app',value:{id:'p2probe',value:1}}).catch(()=>0),window.ipc&&window.ipc.postMessage(JSON.stringify({cmd:'store_put',callback:1,error:2,payload:{name:'app',value:{id:'p2probe',value:1}},options:{},__TAURI_INVOKE_KEY__:'x'})),1)`)"); time.sleep(2); ok('보안','부른 명령이 몰래 실행되지도 않음','p2probe' not in json.dumps(a.invoke('store_all',name='app')))
def t_deck(a):
    """덱 틀"""
    a.open(a.f('덱','slides.md')); a.js("(P.unanswer(),P.answer('message.*설치할까요','설치'),1)")
    a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('Slidev로 보기')).click(),1)"); time.sleep(1); a.js("P.wait(()=>P.q('#asks')&&!P.q('#asks').hidden).then(()=>P.click('#asks button'))")
    until(lambda: a.js("P.q('#doc').src"),200); log('src 있음'); ok(106,'덱이 뜸',until(lambda: a.js("P.d().body.dataset.slide")=='1',25)); a.snap(os.path.join(HERE,'shot-probe.png'))
    log('화면',a.js("({src:P.q('#doc')?.src,wait:P.q('#wait')?.textContent,waitHidden:P.q('#wait')?.hidden,failed:P.q('#failed')?.textContent,ds:{...P.d().body.dataset}})"))
    ts=targets(a); log([(t['type'],t['url']) for t in ts])
    port=a.js("P.q('#doc').src").split(':')[2].split('/')[0]
    try:
        with urllib.request.urlopen(f'http://localhost:{port}/',timeout=20) as r: log('서버',r.status,dict(r.headers)); log(r.read().decode()[:2500])
    except Exception as e: log('서버 답 없음',repr(e))
    log(powershell("Get-NetTCPConnection -State Listen | ? LocalPort -in 3030,3031,3032 | ft -a LocalAddress,LocalPort,OwningProcess | Out-String"))
    for t in ts:
        if f':{port}' in t['url']:
            log('틀',ev(t['webSocketDebuggerUrl'],"({href:location.href,text:document.body&&document.body.innerText.slice(0,500),ready:document.readyState,html:document.documentElement.outerHTML.slice(0,1500),res:performance.getEntriesByType('resource').map(r=>[r.name.slice(0,120),r.responseStatus,Math.round(r.duration)]).slice(-25)})"))
            log('덱의 명령',ev(t['webSocketDebuggerUrl'],IPC))
            c=CDP(t['webSocketDebuggerUrl']); c.do('Log.enable'); c.s.settimeout(4); c.do('Runtime.enable')
            try:
                c.do('Page.reload'); end=time.time()+25
                while time.time()<end:
                    r=c.recv()
                    if r.get('method') in ('Log.entryAdded','Runtime.exceptionThrown','Runtime.consoleAPICalled'): log(json.dumps(r,ensure_ascii=False)[:500])
            except Exception as e: log('끝',repr(e))
