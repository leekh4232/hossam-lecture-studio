import re
from suite import *
SECS.clear()
N=30; dirty_=lambda: A.tabs()
def docs():
    a=[]
    for i in range(1,11):
        p=open(f('a.pdf'),'rb').read().replace(b'a Page',b'%c Page'%(96+i)); n=f('t%02d.pdf'%i); open(n,'wb').write(p); a.append(n)
        n=f('t%02d.md'%(i+10)); open(n,'w',encoding='utf-8').write('# 문서 %d\n\n'%i+''.join('본문 문단 %d apple\n\n'%k for k in range(80))); a.append(n)
        n=f('t%02d.html'%(i+20)); open(n,'w',encoding='utf-8').write('<!doctype html><meta charset=utf-8><title>h%d</title><h1>쪽 %d</h1>'%(i,i)+'<p>글 apple</p>'*120); a.append(n)
    return a
import ctypes as _c
_q=None if WIN else _c.CDLL('/usr/lib/system/libquarantine.dylib'); _r=None if WIN else _c.CDLL(None).responsibility_get_pid_responsible_for_pid
webs=lambda: {p for p in subprocess.run(['pgrep','-f','WebKit.WebContent'],capture_output=True,text=True).stdout.split() if _r(int(p))==A.p.pid}
def mem():
    if WIN: return int(powershell("[int]((Get-Process msedgewebview2 -ea 0 | measure WorkingSet64 -Sum).Sum/1MB)") or 0)
    t=0
    for p in webs()-before:
        r=subprocess.run(['footprint','-p',p],capture_output=True,text=True).stdout; m=re.search(r'Footprint: ([\d.]+) (KB|MB|GB)',r)
        if m: t+=float(m[1])*{'KB':1/1024,'MB':1,'GB':1024}[m[2]]
    return round(t)
real=lambda p: p.replace('\\','/').split('/')[-1]
names=lambda: [t.strip('*!') for t in A.tabs()]
loaded=lambda: A.js("[...document.querySelectorAll('#frames iframe')].filter(f=>f.contentWindow.location.href!=='about:blank').length")
pic=lambda: A.js("[...$$('#pages .page canvas')].map(c=>c.toDataURL()).join().length+':'+page()+':'+width()+':'+Math.round($('#pages').parentElement.scrollTop)")
def bar(): # both ends of the row come into view by scrolling it, and the shown tab is in view
    return A.js("{const b=$('#look-tabs'),t=[...b.querySelectorAll('.tab')],R=b.getBoundingClientRect(),inn=e=>{const r=e.getBoundingClientRect();return r.left>=R.left-1&&r.right<=R.right+1};const s=inn(b.querySelector('[aria-selected=true]'));const x=b.scrollLeft;b.scrollLeft=0;const a=inn(t[0]);b.scrollLeft=0;for(let i=0;i<99;i++)b.dispatchEvent(new (v().WheelEvent)('wheel',{deltaY:100}));const z=inn(t.at(-1));b.scrollLeft=x;return [t.length,s,a,z,Math.round(R.width),v().innerWidth]}")
@section
def many():
    global before
    before=set(); a=docs(); A.start(f('b.pdf')); A.shown('b.pdf'); A.js("invoke('store_put',{name:'app',value:{id:'maxTabs',value:2}})")
    A.settings('창과 탭'); t=A.js("sd().getElementById('sec-window').innerText"); ok(301,'최대 탭 수' not in t and '탭 사용' in t,'설정에 최대 탭 수가 없음'); A.unsettle()
    A.menu('다음 쪽'); time.sleep(.5); A.menu('펜'); A.stroke(.2,.3,.6,.35); time.sleep(.5); p0=pic(); m0=mem(); t0=time.time()
    A.drop(*a); ok_=A.wait("tabs().length===31",20000); A.shown(real(a[-1])); t1=round(time.time()-t0,1); ok(143,ok_ and names()==['b.pdf']+[real(x) for x in a] and A.tabs()[-1].startswith('*'),'30개를 한꺼번에 놓음, 전에 저장된 maxTabs=2는 무시',[t1,len(names())])
    ok(144,loaded()==2,'보이는 것만 읽음',loaded()); m1=mem(); ok(144,all(bar()[1:4]),'탭 줄 양 끝까지 감',bar()); shot('bar') if WIN else None
    ids=A.js("S.tabs().map(t=>t.id)"); bad=[]; ms=[]; t0=time.time()
    for i,x in enumerate(a[:-1],1):
        A.js("{const b=$('#look-tabs [data-tab=\"%d\"]');b.click();return 1}"%ids[i])
        if not A.shown(real(x),10000): bad.append(real(x))
        if i%10==9: ms.append(mem())
    ok(144,not bad and loaded()==31 and A.alive(),'탭 줄에서 눌러 30개를 모두 봄',[bad,loaded(),round(time.time()-t0,1)]); ms.append(mem()); log('메모리 MB: 하나',m0,'30개 놓은 뒤',m1,'차례로 다 본 뒤',ms)
    t0=time.time(); A.menu('b.pdf','열린 문서'); A.shown('b.pdf'); time.sleep(1); p1=pic(); ok(144,p0==p1 and A.tabs()[0]=='*b.pdf!','앞 탭의 판서, 쪽, 확대, 스크롤이 그대로',[p0,p1,A.tabs()[0]])
    if WIN: h=A.main(); U.SetWindowPos(V(h),0,40,40,520,640,4)
    else: A.raw("window.__TAURI_INTERNALS__.invoke('test_size',{width:520,height:640})")
    time.sleep(1.2); b=bar(); ok(144,all(b[1:4]),'좁은 창에서도 탭 줄 양 끝까지 감',b); shot('narrow') if WIN else None
    A.js("S.closeTab(%d)"%ids[3]); time.sleep(1); ok(144,len(names())==30,'탭 닫기',len(names()))
    said=A.answer(A.closewin,'취소',False) if WIN else None
    if WIN: time.sleep(.5); ok(146,A.js("!!$('.sheet[open]')") or 'b.pdf' in said,'닫을 때 판서를 물음',said); A.js("[...$$('.sheet[open] button')].find(b=>b.textContent.includes('저장하지 않'))?.click()"); rc=A.end(15); ok(146,rc==0,'31개에서 닫고 끝남',rc); A.kill() if rc is None else None
    else: A.kill()
    time.sleep(1); A.start(f('b.pdf')); time.sleep(1.5); q=A.js("$('.sheet[open]')?.textContent.slice(0,60)"); log('되살리기 물음',q); q and A.js("{[...$$('.sheet[open] button')].find(b=>b.textContent.trim()==='되살리기').click();return 1}"); ok(144,A.shown('b.pdf') and len(names())==1,'다시 켜면 정상',A.tabs()); A.kill()
@section
def oneby():
    a=docs(); A.start(*a[:4]); ok(158,A.wait("tabs().length===4") and A.shown(real(a[3])) and loaded()==1,'켤 때 받은 넷',[A.tabs(),loaded()])
    ids=A.js("S.tabs().map(t=>t.id)"); A.js("S.closeTab(%d)"%ids[0]); time.sleep(.5); ok(144,loaded()==1 and len(names())==3 and A.tabs()[-1].startswith('*'),'잠든 탭은 읽지 않고 닫힘',[A.tabs(),loaded()])
    A.key('Digit1','1',alt=True); ok(145,A.shown(real(a[1])),'Alt+1로 잠든 탭을 깨움',A.tabs())
    t0=time.time()
    for x in a[4:]: A.second(x)
    ok(141,A.wait("tabs().length===29") and A.shown(real(a[-1])),'차례로 하나씩 열기',[len(names()),round(time.time()-t0,1)])
    if WIN:
        A.settings('창과 탭'); A.js("row('AI 연결(MCP)').querySelector('.tog').click()"); time.sleep(1.5); A.unsettle(); k=A.js("app()")['mcpKey']; A.drop(*[f(x) for x in ('c.pdf','h1.html','a.pdf')]); time.sleep(1); ok(143,len(names())==32,'html 탭 위에 끌어 놓기',A.tabs()[-4:]); n0=loaded()
        def ask(name,args={}):
            q=urllib.request.Request('http://127.0.0.1:47615/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':name,'arguments':args}}).encode(),{'Authorization':'Bearer '+k,'Content-Type':'application/json','Accept':'application/json, text/event-stream'}); return urllib.request.urlopen(q,timeout=30).read().decode()
        l=ask('viewer_tabs'); r=ask('viewer_read',{'tab':30}); ok(303,'c.pdf' in l and 'Page' in r and A.tabs()[-1]=='*a.pdf','AI가 잠든 탭을 읽음, 보이는 탭은 그대로',[n0,loaded(),r[:200]])
    A.kill()
if __name__=='__main__':
    which=sys.argv[2] if len(sys.argv)>2 else 'x'
    for s in SECS:
        if which not in ('x',s.__name__): continue
        log('########',s.__name__)
        try: s()
        except Exception as e: log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__)); WIN and shot('stop-'+s.__name__)
        try: A.kill()
        except Exception: pass
    log('확인',len(RES),'에러',len([r for r in RES if not r[1]])); shutil.rmtree(W,ignore_errors=True)
