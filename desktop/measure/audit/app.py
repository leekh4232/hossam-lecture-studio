# Times the voices of the built app on this computer: python voice.py <exe> <draft folder>
import sys,os,json,time,socket,struct,base64,subprocess,urllib.request,threading
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
EXE=os.path.abspath(sys.argv[1]); HERE=os.path.abspath(os.path.dirname(__file__))
def log(*a): print(time.strftime('%H:%M:%S'),*a,flush=True)
class CDP:
    def __init__(s,url):
        host,path=url[5:].split('/',1); h,p=host.split(':'); s.s=socket.create_connection((h,int(p)),20); s.s.settimeout(20); s.n=0
        s.s.sendall(f'GET /{path} HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {base64.b64encode(os.urandom(16)).decode()}\r\nSec-WebSocket-Version: 13\r\n\r\n'.encode())
        b=b''
        while b'\r\n\r\n' not in b: b+=s.s.recv(1)
    def rd(s,n):
        b=b''
        while len(b)<n:
            c=s.s.recv(n-len(b))
            if not c: raise EOFError
            b+=c
        return b
    def recv(s):
        out=b''
        while True:
            a,l=s.rd(2); l&=127
            if l==126: l=struct.unpack('>H',s.rd(2))[0]
            elif l==127: l=struct.unpack('>Q',s.rd(8))[0]
            out+=s.rd(l)
            if a&0x80: return json.loads(out)
    def do(s,method,**p):
        s.n+=1; d=json.dumps({'id':s.n,'method':method,'params':p}).encode(); m=os.urandom(4); l=len(d)
        head=b'\x81'+(bytes([0x80|l]) if l<126 else b'\xfe'+struct.pack('>H',l) if l<65536 else b'\xff'+struct.pack('>Q',l))
        s.s.sendall(head+m+bytes(c^m[i&3] for i,c in enumerate(d)))
        while True:
            r=s.recv()
            if r.get('id')==s.n: return r.get('result') or r
def targets(): return json.load(urllib.request.urlopen('http://127.0.0.1:9333/json',timeout=10))
_c=None
def page(match='tauri.localhost'):
    for t in targets():
        if t['type']=='page' and match in t['url'] and 'webSocketDebuggerUrl' in t: return CDP(t['webSocketDebuggerUrl'])
def js(code):
    """앱의 창 화면에서 돌림. 약속(Promise)은 기다림"""
    global _c
    for again in (0,1):
        try:
            if not _c: _c=page()
            r=_c.do('Runtime.evaluate',expression=code,awaitPromise=True,returnByValue=True,userGesture=True)
            if 'exceptionDetails' in r: return '예외 '+r['exceptionDetails'].get('exception',{}).get('description',str(r))[:300]
            return r.get('result',{}).get('value')
        except (OSError,EOFError,AttributeError):
            _c=None
            if again: raise


import ctypes; U=ctypes.windll.user32
def powershell(c): return subprocess.run(['powershell','-c',c],capture_output=True,text=True,errors='replace').stdout.strip()
def shot(n): powershell("Add-Type -A System.Windows.Forms,System.Drawing; $b=New-Object Drawing.Bitmap 1024,768; [Drawing.Graphics]::FromImage($b).CopyFromScreen(0,0,0,0,$b.Size); $b.Save('"+os.path.join(HERE,'shot-'+n+'.png')+"')")
def window(pid):
    got=[]
    @ctypes.WINFUNCTYPE(ctypes.c_int,ctypes.c_void_p,ctypes.c_void_p)
    def each(h,_):
        q=ctypes.c_ulong(); U.GetWindowThreadProcessId(ctypes.c_void_p(h),ctypes.byref(q))
        if q.value==pid and U.IsWindowVisible(ctypes.c_void_p(h)): got.append(h)
        return 1
    U.EnumWindows(each,0); return got[0] if got else None
def front(pid):
    h=window(pid); r=(ctypes.c_long*4)(); U.GetWindowRect(ctypes.c_void_p(h),r); click((r[0]+r[2])/2,r[1]+8); time.sleep(1); return U.GetForegroundWindow()==(h&0xffffffff) or U.GetForegroundWindow()
def key(*ks):
    for k in ks: U.keybd_event(k,U.MapVirtualKeyW(k,0),0,0)
    for k in reversed(ks): U.keybd_event(k,U.MapVirtualKeyW(k,0),2,0)
    time.sleep(.6)
def click(x,y):
    U.SetCursorPos(int(x),int(y)); U.mouse_event(2,0,0,0,0); U.mouse_event(4,0,0,0,0); time.sleep(.8)
def middle(pid):
    r=(ctypes.c_long*4)(); U.GetWindowRect(ctypes.c_void_p(window(pid)),r); click((r[0]+r[2])/2,r[1]+(r[3]-r[1])*.7)
def start(*files):
    global _c; _c=None
    p=subprocess.Popen([EXE,*[os.path.join(HERE,f) for f in files]])
    for _ in range(60):
        try:
            if page() and js("document.readyState")=='complete': break
        except Exception: _c=None
        time.sleep(1)
    time.sleep(6); log('--- 켬',files,'앞으로',front(p.pid)); return p
def end(p): subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)],capture_output=True); time.sleep(3)
S="JSON.stringify({mark:window.__mark||0,frames:[...document.querySelectorAll('#frames iframe')].map(f=>f.src.split('/').pop()+' | '+(f.contentDocument?.title||'')),at:(e=>e.tagName+'#'+e.id)(document.activeElement)})"
F="[...document.querySelectorAll('#frames iframe')].find(f=>f.checkVisibility({visibilityProperty:true}))"
def part(name,f):
    try: log('######',name); f()
    except Exception as e: log('오류',repr(e)); shot('err')
def f5():
    for name,keys in (('F5',(0x74,)),('Ctrl+R',(0x11,0x52)),('Ctrl+Shift+R',(0x11,0x10,0x52))):
        p=start('a.md'); js('window.__mark=1'); log('앞',js(S)); middle(p.pid); key(*keys); time.sleep(5); log(name,'뒤',js(S)); shot(name.replace('+','')); end(p)
def find():
    p=start('p.pdf'); middle(p.pid); at="JSON.stringify([document.hasFocus(),(e=>e?.tagName+'#'+e?.id)("+F+".contentDocument.activeElement),"+F+".contentDocument.querySelector('#find-box, [type=search], .inp input')?.checkVisibility({visibilityProperty:true,opacityProperty:true})])"
    log('처음',js(at)); key(0x11,0x46); log('Ctrl+F',js(at)); key(0x1B); middle(p.pid); log('Esc 뒤',js(at)); key(0x14); key(0x11,0x46); log('Caps Lock과 Ctrl+F',js(at)); shot('caps'); key(0x14); end(p)
def focus():
    p=start('a.md')
    who="JSON.stringify([(e=>e.tagName+'#'+e.id)(document.activeElement),document.querySelector('#__i')?.value,window.__hit])"
    js("(()=>{window.__hit=[];const d=document.createElement('dialog');d.innerHTML='<input id=__i><button id=__b>b</button><button id=__c>c</button>';document.body.append(d);d.showModal();d.querySelector('input').focus();d.querySelector('#__b').onclick=()=>__hit.push('dialog b')})()")
    time.sleep(1); log('대화 상자 처음',js(who)); key(0x41); key(0x42); log('a, b',js(who)); key(0x09); log('Tab',js(who)); key(0x20); log('Space',js(who)); key(0x0D); log('Enter',js(who)); shot('dialog')
    js("(()=>{document.querySelector('dialog').remove();const d=document.createElement('div');d.style='position:fixed;right:9px;bottom:9px;z-index:99';d.innerHTML='<button id=__p>p</button><button id=__q>q</button>';document.body.append(d);__hit.length=0;for(const b of d.children)b.onclick=()=>__hit.push(b.id);d.firstChild.focus()})()")
    time.sleep(1); log('패널 처음',js(who)); key(0x20); log('Space',js(who)); js("document.querySelector('#__p').focus()"); key(0x0D); log('Enter',js(who)); js("document.querySelector('#__p').focus()"); key(0x09); log('Tab',js(who))
    js("window.hvShell.openSettings()"); time.sleep(4); log('설정',js(who)); seen=[]
    for _ in range(6): key(0x10,0x09); seen.append(js("(e=>e.tagName+'#'+e.id+(e.tagName=='IFRAME'?' > '+(i=>i?.tagName+'#'+i?.id)(e.contentDocument?.activeElement):''))(document.activeElement)"))
    log('설정에서 Shift+Tab',seen); shot('settings'); end(p)
def windows(pid):
    got=[]
    @ctypes.WINFUNCTYPE(ctypes.c_int,ctypes.c_void_p,ctypes.c_void_p)
    def each(h,_):
        q=ctypes.c_ulong(); U.GetWindowThreadProcessId(ctypes.c_void_p(h),ctypes.byref(q))
        if q.value==pid and U.IsWindowVisible(ctypes.c_void_p(h)):
            c=ctypes.create_unicode_buffer(99); U.GetClassNameW(ctypes.c_void_p(h),c,99); got.append((c.value,h))
        return 1
    U.EnumWindows(each,0); return got
T="JSON.stringify(window.hvShell?.tabs().map(t=>[t.name,t.shown]))"
def letgo(pid):
    for c,h in windows(pid):
        if c=='#32770': U.PostMessageW(ctypes.c_void_p(h),0x111,2,0); U.PostMessageW(ctypes.c_void_p(h),0x10,0,0)
    time.sleep(2)
def kill():
    global _c
    p=start('a.md','p.pdf'); q="Get-CimInstance Win32_Process | ? {$_.Name -match 'msedgewebview2' -and $_.CommandLine -match 'type=renderer'} | % {$_.ProcessId}"
    log('탭',js(T))
    for turn in ('처음','곧바로 다시'):
        ids=powershell(q).split(); log(turn,'화면 프로세스',ids)
        for i in ids: subprocess.run(['taskkill','/F','/PID',i],capture_output=True)
        _c=None; time.sleep(9); shot('killed-'+turn[:1]); log('뒤',windows(p.pid),js(T)); letgo(p.pid); log('알림을 닫은 뒤',windows(p.pid),js(T))
    log('errors.log',powershell("gc -Tail 9 (gci -r -fi errors.log $env:APPDATA,$env:LOCALAPPDATA,'"+os.path.dirname(EXE)+"' -ea 0 | select -First 1).FullName"))
    main=[h for c,h in windows(p.pid) if c!='#32770'][0]
    U.PostMessageW(ctypes.c_void_p(main),0x10,0,0); time.sleep(10); log('X를 누르고 10초 뒤 앱',('살아 있음' if p.poll() is None else f'끝남 {p.poll()}')); end(p)
def logoff():
    p=start('a.md'); main=[h for c,h in windows(p.pid) if c!='#32770'][0]
    def ask():
        out=ctypes.c_size_t(99); ok=U.SendMessageTimeoutW(ctypes.c_void_p(main),0x11,0,ctypes.c_ssize_t(-0x80000000),2,8000,ctypes.byref(out)); return ok,out.value
    log('변경이 없을 때(1이어야 함)',ask())
    log(js("window.__TAURI_INTERNALS__.invoke('tabs_changed',{tabs:[],shown:null,dirty:true}).then(()=>'dirty',e=>String(e))"))
    log('변경이 있을 때(0이어야 함)',ask()); time.sleep(6); log('앱',p.poll()); end(p)
def plainclose():
    p=start('a.md'); U.PostMessageW(ctypes.c_void_p(window(p.pid)),0x10,0,0); time.sleep(8); log('견줄 것: 멀쩡할 때 X',p.poll()); end(p)
def video():
    p=start('v.html'); time.sleep(3); c=page(); c.s.settimeout(3); ids=[]
    c.n+=1
    import struct as st
    # 모든 틀의 문맥
    d=json.dumps({'id':c.n,'method':'Runtime.enable'}).encode(); m=os.urandom(4); c.s.sendall(b'\x81'+bytes([0x80|len(d)])+m+bytes(b^m[i&3] for i,b in enumerate(d)))
    try:
        while True:
            r=c.recv()
            if r.get('method')=='Runtime.executionContextCreated': ids.append(r['params']['context'])
    except (OSError,EOFError): pass
    c.s.settimeout(60); log([(i['id'],i['origin']) for i in ids])
    code="(async()=>{const v=document.querySelector('video');if(!v)return 'none';const w=ms=>new Promise(f=>setTimeout(f,ms));const s=()=>[v.readyState,v.duration,v.currentTime,v.seekable.length?v.seekable.end(0):null,v.error?.message];const o=[s()];await v.play().catch(e=>o.push(String(e)));await w(1500);o.push(s());v.currentTime=30;await w(2000);o.push(s());v.currentTime=3;await w(2000);o.push(s());return JSON.stringify(o)})()"
    for i in ids: log(i['origin'],c.do('Runtime.evaluate',expression=code,contextId=i['id'],awaitPromise=True,returnByValue=True).get('result',{}).get('value'))
    for t in targets():
        if t['type']=='iframe': log('틀',t['url'][:80],CDP(t['webSocketDebuggerUrl']).do('Runtime.evaluate',expression=code,awaitPromise=True,returnByValue=True).get('result',{}).get('value'))
    shot('video'); end(p)
only=sys.argv[2:]
for n,f in (('새로 고침',f5),('찾기',find),('초점',focus),('html 동영상',video),('멀쩡한 닫기',plainclose),('화면 프로세스 종료',kill),('로그오프',logoff)): 
    if not only or f.__name__ in only: part(n,f)
