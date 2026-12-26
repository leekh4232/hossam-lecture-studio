# P3: drives the real app on macOS (test-driver build, over a socket) and Windows (release build, over WebView2's debug port with real keys)
import sys,os,json,time,socket,struct,base64,subprocess,urllib.request,shutil,traceback,tempfile
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
WIN=os.name=='nt'
HERE=os.path.abspath(os.path.dirname(__file__)); OUT=os.environ.get('P3_OUT',HERE)
RES=[]
def log(*a): print(time.strftime('%H:%M:%S'),*a,flush=True)
def ok(no,cond,what,more=''):
    RES.append((no,bool(cond),what)); log('  OK ' if cond else '**에러',no,what,'' if cond and len(str(more))>200 else str(more)[:900])
PRE=r'''const S=window.hvShell,invoke=window.__TAURI_INTERNALS__.invoke;
const v=()=>document.querySelector('#frames iframe.shown').contentWindow,d=()=>v().document,$=s=>d().querySelector(s),$$=s=>[...d().querySelectorAll(s)];
const vis=e=>!!e&&e.checkVisibility({visibilityProperty:true});
const tick=()=>new Promise(r=>{const c=new MessageChannel();c.port1.onmessage=()=>r();c.port2.postMessage(0)});
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const until=async(f,ms=15000)=>{const e=Date.now()+ms;for(;;){let x;try{x=await f()}catch{}if(x)return x;if(Date.now()>e)throw new Error('시간 넘음 '+f);await sleep(60)}};
const sd=()=>document.getElementById('settings-frame').contentDocument;
const app=async()=>Object.fromEntries((await invoke('store_all',{name:'app'})).map(e=>[e.id,e.value]));
const sett=async()=>Object.fromEntries((await invoke('store_all',{name:'settings'})).map(e=>[e.id,e.value]));
const tabs=()=>S.tabs().map(t=>(t.shown?'*':'')+(t.name??'-')+(t.dirty?'!':''));
const page=()=>v().hvRead.where().page,pages=()=>v().hvRead.where().pages;
const tool=()=>$('#strip [data-tool][aria-pressed=true]')?.dataset.tool??null,mode=()=>$('#modes [aria-pressed=true]')?.dataset.mode??null;
const width=()=>Math.round($('#pages .page')?.getBoundingClientRect().width??0);
const row=(t)=>[...sd().querySelectorAll('.lrow')].find(r=>(r.querySelector('.l')?.firstChild?.textContent??'').trim()===t);
'''
def wrap(code): return '(async()=>{'+PRE+('return ('+code+')' if not code.lstrip().startswith('{') else code)+'})()'

class Common:
    # the web view of a window out of sight says it is hidden, which a user's never does
    def js(s,code): return s.raw(wrap(('{for(const f of document.querySelectorAll("iframe"))try{Object.defineProperty(f.contentDocument,"hidden",{get:()=>false,configurable:true})}catch{};'+('return ('+code+')' if not code.lstrip().startswith('{') else code)+'}') if s.mac else code))
    def wait(s,code,ms=15000):
        r=s.js('{try{return (await until(async()=>('+code+'),'+str(ms)+'))}catch{return false}}'); return r
    def tabs(s): return s.js('tabs()')
    def ready(s): 
        for _ in range(80):
            r=s.raw("typeof window.hvShell==='object'&&document.querySelector('#frames iframe.shown')!==null")
            if r is True: return True
            time.sleep(.4)
        raise RuntimeError('앱 화면이 준비되지 않음')
    def shown(s,name,ms=30000):
        return s.wait("tabs().some(t=>t.replace('!','')==='*"+name+"')&&(()=>{const w=v();return w.location.pathname.endsWith('/viewer.html')&&!w.location.pathname.includes('/md/')?!!$('#pages .page canvas'):w.location.pathname.includes('/md/')?!!$('#v-doc > *'):w.location.pathname.endsWith('html.html')?!!$('#doc')?.src&&$('#failed').hidden!==false:w.location.pathname.endsWith('lesson.html')?!!w.hvLesson:!!w.location.pathname.endsWith('draft.html')})()",ms)
    def settings(s,nav=None):
        s.js("{if(document.getElementById('settings').hidden)S.openSettings();await until(()=>sd()?.getElementById('sec-window')&&sd().getElementById('sec-voice'));return 1}")
        if nav: s.js("[...sd().querySelectorAll('#nav [role=tab]')].find(t=>t.textContent.trim()==="+json.dumps(nav)+").click()"); time.sleep(.3)
    def unsettle(s): s.js('S.closeSettings()'); time.sleep(.5)
    def second(s,*files):
        r=subprocess.run([s.exe,*files],env=s.env,timeout=40,capture_output=True); return r.returncode

class Mac(Common):
    mac=True
    def __init__(s,exe,home): s.exe=exe; s.home=home; s.port=int(os.environ.get("P3_PORT",9581)); s.p=None; s.env={**os.environ,'HOME':home,'HV_TEST_HIDDEN':'1','HV_TEST_PORT':str(s.port),'PATH':os.path.join(HERE,'fake')+':'+os.environ['PATH'],'P3_OPENED':os.path.join(home,'opened.txt')}
    def start(s,*files):
        s.p=subprocess.Popen([s.exe,*files],env=s.env,stdout=open(OUT+'/app.log','a'),stderr=subprocess.STDOUT); time.sleep(1.5); s.ready()
    def ask_(s,o):
        c=socket.create_connection(('127.0.0.1',s.port),5); c.settimeout(70); c.sendall((json.dumps(o)+'\n').encode()); b=b''
        while not b.endswith(b'\n'):
            x=c.recv(65536)
            if not x: break
            b+=x
        c.close(); return json.loads(b) if b.strip() else None
    def raw(s,code,label='main'):
        for i in range(20):
            try: return s.ask_({'script':code,'label':label})
            except ConnectionRefusedError: time.sleep(.5)
        raise RuntimeError('연결 안 됨')
    def tree(s): return s.raw("window.__TAURI_INTERNALS__.invoke('test_menu')")
    def items(s):
        def go(l,path):
            for i in l:
                yield path+[i['text']],i
                yield from go(i['items'],path+[i['text']])
        return list(go(s.tree(),[]))
    def menu(s,text,under=None):
        for path,i in s.items():
            if not i['items'] and (i['text']==text or i['text'].startswith(text+' (')) and (not under or under in path):
                if not i['enabled']: raise RuntimeError('꺼진 메뉴 '+text)
                s.ask_({'menu':i['id']}); time.sleep(.7); return
        raise RuntimeError('메뉴 없음 '+text)
    def key(s,code,key=None,ctrl=False,alt=False,shift=False):
        o={'code':code,'key':key or code,'metaKey':ctrl,'altKey':alt,'shiftKey':shift,'bubbles':True,'cancelable':True,'composed':True}
        s.js("{let w=window,e=document.querySelector('dialog[open]')?document.activeElement:!document.getElementById('settings').hidden?(w=document.getElementById('settings-frame').contentWindow,sd().activeElement):(w=v(),d().activeElement);const o="+json.dumps(o)+";(e??w.document.body).dispatchEvent(new w.KeyboardEvent('keydown',o));(e??w.document.body).dispatchEvent(new w.KeyboardEvent('keyup',o));return 1}"); time.sleep(.35)
    def answer(s,trigger,button,yes,wants=''):
        s.js("{window.__said=[];const a=q=>{window.__said.push(q);return "+('true' if yes else 'false')+"};window.hvAnswer=a;for(const f of document.querySelectorAll('iframe'))try{f.contentWindow.hvAnswer=a}catch{};return 1}")
        trigger(); time.sleep(1.5)
        try: return ' / '.join(s.js('window.__said') or [])
        except Exception: return '(닫힘)'
    def stroke(s,x0,y0,x1,y1): # fractions of the document's layer or first page in view
        return s.js("{const w=v(),t=$('.hv-ink')??$$('#pages .page').find(p=>p.getBoundingClientRect().bottom>150);const r=t.getBoundingClientRect(),h=Math.min(r.bottom,w.innerHeight)-Math.max(r.top,60),tp=Math.max(r.top,60);const P=(a,b)=>[r.left+r.width*a,tp+h*b];const pts=Array.from({length:16},(_,i)=>P(%f+(%f)*i/15,%f+(%f)*i/15));const cap=w.Element.prototype.setPointerCapture;w.Element.prototype.setPointerCapture=function(i){try{cap.call(this,i)}catch{}};const I=(p,b)=>({bubbles:true,cancelable:true,composed:true,pointerId:7,pointerType:'pen',isPrimary:true,button:0,buttons:b,clientX:p[0],clientY:p[1],pressure:b?.5:0});const e=d().elementFromPoint(...pts[0])??t;e.dispatchEvent(new w.PointerEvent('pointerdown',I(pts[0],1)));for(const p of pts.slice(1)){e.dispatchEvent(new w.PointerEvent('pointermove',I(p,1)));await tick()}e.dispatchEvent(new w.PointerEvent('pointerup',I(pts.at(-1),0)));w.Element.prototype.setPointerCapture=cap;await sleep(600);return e.tagName+'.'+(e.className?.baseVal??e.className)}"%(x0,x1-x0,y0,y1-y0))
    def drop(s,*files): s.raw("window.__TAURI_INTERNALS__.invoke('test_drop',{paths:"+json.dumps(files)+"})"); time.sleep(2.5)
    def type(s,text,sel): s.js("{const e=document.querySelector("+json.dumps(sel)+");e.focus();e.value+="+json.dumps(text)+";e.dispatchEvent(new Event('input',{bubbles:true}));return 1}")
    def end(s,wait=8):
        for _ in range(wait*4):
            if s.p.poll() is not None: return s.p.returncode
            time.sleep(.25)
        return None
    def kill(s):
        if s.p and s.p.poll() is None: s.p.kill(); s.p.wait()
    def alive(s): return s.p.poll() is None

if WIN:
    import ctypes
    from ctypes import wintypes
    U=ctypes.windll.user32; V=ctypes.c_void_p
    for f in ('GetMenu','GetSubMenu','GetForegroundWindow','GetParent','GetAncestor'): getattr(U,f).restype=V
    PROC=ctypes.WINFUNCTYPE(ctypes.c_int,V,V)
    class CDP:
        def __init__(s,url):
            host,path=url[5:].split('/',1); h,p=host.split(':'); s.s=socket.create_connection((h,int(p)),10); s.s.settimeout(70); s.n=0
            s.s.sendall(f'GET /{path} HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {base64.b64encode(os.urandom(16)).decode()}\r\nSec-WebSocket-Version: 13\r\n\r\n'.encode()); b=b''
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
            s.n+=1; x=json.dumps({'id':s.n,'method':method,'params':p}).encode(); m=os.urandom(4); l=len(x)
            head=b'\x81'+(bytes([0x80|l]) if l<126 else b'\xfe'+struct.pack('>H',l) if l<65536 else b'\xff'+struct.pack('>Q',l))
            s.s.sendall(head+m+bytes(c^m[i&3] for i,c in enumerate(x)))
            while True:
                r=s.recv()
                if r.get('id')==s.n: return r.get('result') or r
    def targets(): return json.load(urllib.request.urlopen('http://127.0.0.1:9333/json',timeout=5))
    def powershell(c): return subprocess.run(['powershell','-NoProfile','-c','[Console]::OutputEncoding=[Text.Encoding]::UTF8;'+c],capture_output=True,text=True,encoding='utf-8',errors='replace').stdout.strip()
    def shot(n): powershell("Add-Type -A System.Windows.Forms,System.Drawing; $s=[Windows.Forms.Screen]::PrimaryScreen.Bounds; $b=New-Object Drawing.Bitmap $s.Width,$s.Height; [Drawing.Graphics]::FromImage($b).CopyFromScreen(0,0,0,0,$b.Size); $b.Save('"+os.path.join(OUT,'shot-'+n+'.png')+"')")
    def text(h):
        n=U.SendMessageW(V(h),0xE,0,0); b=ctypes.create_unicode_buffer(n+2); U.SendMessageW(V(h),0xD,n+1,b); return b.value
    def cls(h): b=ctypes.create_unicode_buffer(99); U.GetClassNameW(V(h),b,99); return b.value
    def tops(pid):
        got=[]
        def each(h,_):
            q=ctypes.c_ulong(); U.GetWindowThreadProcessId(V(h),ctypes.byref(q))
            if q.value==pid and U.IsWindowVisible(V(h)) and 'Event Target' not in cls(h): got.append(h)
            return 1
        U.EnumWindows(PROC(each),0); return got
    def kids(h):
        got=[]
        def each(c,_): got.append(c); return 1
        U.EnumChildWindows(V(h),PROC(each),0); return got
    VK={**{f'Key{c}':ord(c) for c in 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'},**{f'Digit{i}':48+i for i in range(10)},'Escape':0x1B,'Tab':9,'Enter':13,'Space':32,'ArrowLeft':0x25,'ArrowUp':0x26,'ArrowRight':0x27,'ArrowDown':0x28,'PageUp':0x21,'PageDown':0x22,'Insert':0x2D,'BracketLeft':0xDB,'BracketRight':0xDD,'Equal':0xBB,'Minus':0xBD,'Comma':0xBC,'F4':0x73,'Backspace':8,'Delete':0x2E}
    EXT={0x25,0x26,0x27,0x28,0x21,0x22,0x2D,0x2E}
    def press(*ks):
        for k in ks: U.keybd_event(k,U.MapVirtualKeyW(k,0),1 if k in EXT else 0,0); time.sleep(.02)
        for k in reversed(ks): U.keybd_event(k,U.MapVirtualKeyW(k,0),2|(1 if k in EXT else 0),0); time.sleep(.02)
        time.sleep(.45)
class Win(Common):
    mac=False
    def __init__(s,exe,home=None): s.exe=os.path.abspath(exe); s.env=dict(os.environ); s.p=None; s.c=None
    def start(s,*files):
        s.c=None; s.p=subprocess.Popen([s.exe,*files]); time.sleep(3)
        s.ready(); time.sleep(1); s.front()
    def main(s):
        for h in tops(s.p.pid):
            if cls(h)!='#32770' and U.GetMenu(V(h)): s.mainh=(s.p.pid,h); return h
        if getattr(s,'mainh',(0,))[0]==s.p.pid: return s.mainh[1] # full screen has no menu bar
    def rect(s,h=None): r=(ctypes.c_long*4)(); U.GetWindowRect(V(h or s.main()),r); return list(r)
    def front(s):
        h=s.main(); r=s.rect(h)
        if U.GetForegroundWindow()!=h:
            U.SetCursorPos(int((r[0]+r[2])/2),r[1]+8); U.mouse_event(2,0,0,0,0); U.mouse_event(4,0,0,0,0); time.sleep(.5)
        s.js("{if(document.getElementById('settings').hidden&&!document.querySelector('dialog[open]')){window.focus();v().focus()}return 1}")
        return U.GetForegroundWindow()==h
    def page(s,match='tauri.localhost'):
        if match=='tauri.localhost' and s.c: return s.c
        for t in targets():
            u=t['url']
            if t['type'] in('page','webview') and match in u and (match!='tauri.localhost' or u.split('?')[0].rstrip('/').endswith(('tauri.localhost','index.html'))):
                c=CDP(t['webSocketDebuggerUrl'])
                if match=='tauri.localhost': s.c=c
                return c
        raise RuntimeError('화면 없음 '+match)
    def raw(s,code,label='main'):
        for again in (1,1,0):
            try:
                r=s.page('tauri.localhost' if label=='main' else label).do('Runtime.evaluate',expression=code,awaitPromise=True,returnByValue=True,userGesture=True)
                if 'exceptionDetails' in r: return '예외 '+str(r['exceptionDetails'].get('exception',{}).get('description',r))[:400]
                return r.get('result',{}).get('value')
            except (OSError,EOFError,RuntimeError) as e:
                s.c=None
                if not again: raise
                time.sleep(1)
    def hitems(s):
        def go(m,path):
            U.SendMessageW(V(s.main()),0x117,ctypes.c_size_t(m),0)
            for i in range(U.GetMenuItemCount(V(m))):
                b=ctypes.create_unicode_buffer(300); U.GetMenuStringW(V(m),i,b,300,0x400); sub=U.GetSubMenu(V(m),i); st=U.GetMenuState(V(m),i,0x400)
                t=b.value; yield path+[t],{'text':t,'id':U.GetMenuItemID(V(m),i),'enabled':not st&3,'checked':bool(st&8),'items':bool(sub)}
                if sub: yield from go(sub,path+[t])
        return list(go(U.GetMenu(V(s.main())),[]))
    items=hitems
    def menu(s,want,under=None):
        for path,i in s.items():
            if not i['items'] and i['text'].split('\t')[0].replace('&','')==want and (not under or under in path):
                if not i['enabled']: raise RuntimeError('꺼진 메뉴 '+want)
                U.PostMessageW(V(s.main()),0x111,ctypes.c_size_t(i['id']),0); time.sleep(.9); return
        raise RuntimeError('메뉴 없음 '+want)
    def key(s,code,key=None,ctrl=False,alt=False,shift=False): press(*([0x11] if ctrl else []),*([0x12] if alt else []),*([0x10] if shift else []),VK[code])
    def dialog(s,wait=10):
        for _ in range(int(wait*5)):
            for h in tops(s.p.pid):
                if cls(h)=='#32770': return h
            time.sleep(.2)
    def said(s,h): return powershell("Add-Type -A UIAutomationClient,UIAutomationTypes; $e=[Windows.Automation.AutomationElement]::FromHandle([IntPtr]"+str(h)+"); ($e.FindAll('Descendants',[Windows.Automation.Condition]::TrueCondition) | % {$_.Current.Name}) -join ' | '")
    def push(s,h,button):
        for k in kids(h):
            if cls(k)=='Button' and text(k).replace('&','').startswith(button): U.PostMessageW(V(k),0xF5,0,0); time.sleep(1.2); return True
        return False
    def answer(s,trigger,button,yes,wants=''):
        trigger(); h=s.dialog()
        if not h: return ''
        t=s.said(h)
        if not s.push(h,button): shot('button'); U.PostMessageW(V(h),0x10,0,0); return t+' [단추 없음 '+button+': '+str([text(k) for k in kids(h) if cls(k)=='Button'])+']'
        return t
    def file(s,path): # the system's open or save dialog
        h=s.dialog()
        if not h: return False
        time.sleep(1)
        ed=[k for k in kids(h) if cls(k)=='Edit' and U.IsWindowVisible(V(k))]
        log('저장 창',[(U.GetDlgCtrlID(V(k)),text(k)) for k in ed],[text(k) for k in kids(h) if cls(k)=='ToolbarWindow32'])
        e=([k for k in ed if '.' in text(k)] or ed)[0]
        U.SendMessageW(V(e),0xB1,0,-1); U.SendMessageW(V(e),0xC2,1,ctypes.c_wchar_p(path)); time.sleep(.5); log('적은 이름',text(e)); shot('dialog')
        b=[k for k in kids(h) if cls(k)=='Button' and U.GetDlgCtrlID(V(k))==1]
        U.PostMessageW(V(b[0]),0xF5,0,0); time.sleep(1.5); return True
    def stroke(s,x0,y0,x1,y1):
        p=s.js("{const w=v(),f=document.querySelector('#frames iframe.shown').getBoundingClientRect(),t=$('.hv-ink')??$$('#pages .page').find(p=>p.getBoundingClientRect().bottom>150);const r=t.getBoundingClientRect(),tp=Math.max(r.top,60),h=Math.min(r.bottom,w.innerHeight)-tp;return [%f,%f,%f,%f].map((a,i)=>i%%2?f.top+tp+h*a:f.left+r.left+r.width*a)}"%(x0,y0,x1,y1)); c=s.page()
        M=lambda t,x,y,b: c.do('Input.dispatchMouseEvent',type=t,x=x,y=y,button='left',buttons=b,clickCount=1)
        M('mouseMoved',p[0],p[1],0); M('mousePressed',p[0],p[1],1)
        for i in range(1,16): M('mouseMoved',p[0]+(p[2]-p[0])*i/15,p[1]+(p[3]-p[1])*i/15,1); time.sleep(.016)
        M('mouseReleased',p[2],p[3],0); time.sleep(.8)
    def drop(s,*files):
        c=s.page(); data={'items':[],'files':list(files),'dragOperationsMask':1}
        for t in ('dragEnter','dragOver','dragOver','dragOver','drop'): c.do('Input.dispatchDragEvent',type=t,x=400,y=350,data=data); time.sleep(.3)
        time.sleep(2.5)
    def type(s,t,sel):
        s.js("document.querySelector("+json.dumps(sel)+").focus()"); time.sleep(.3)
        for ch in t: press(VK['Key'+ch.upper()] if ch.isalpha() else 32 if ch==' ' else VK['Digit'+ch])
    def closewin(s): U.PostMessageW(V(s.main()),0x10,0,0)
    end=Mac.end; alive=Mac.alive
    def kill(s):
        if s.p: subprocess.run(['taskkill','/F','/T','/PID',str(s.p.pid)],capture_output=True); s.p.wait(); time.sleep(2)
