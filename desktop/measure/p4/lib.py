# Drives the built app: on Windows by WebView2's debug port and real input, on macOS by the test build's own port.
import sys,os,json,time,socket,struct,base64,subprocess,urllib.request,threading,re
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
WIN=sys.platform=='win32'
HERE=os.path.abspath(os.environ.get('P4_OUT') or os.path.dirname(__file__))
T0=time.time(); RESULTS=[]
def log(*a): print(f'{time.time()-T0:6.1f}',*a,flush=True)
def check(no,name,ok,more=''):
    RESULTS.append((no,name,bool(ok))); log('통과' if ok else '### 에러',no,name,str(more)[:700])
class CDP:
    def __init__(s,url):
        host,path=url[5:].split('/',1); h,p=host.split(':'); s.s=socket.create_connection((h,int(p)),20); s.s.settimeout(40); s.n=0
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
    def js(s,code):
        r=s.do('Runtime.evaluate',expression=code,awaitPromise=True,returnByValue=True,userGesture=True)
        if 'exceptionDetails' in r: return '예외 '+r['exceptionDetails'].get('exception',{}).get('description',str(r))[:300]
        return r.get('result',{}).get('value')
def targets(port): return json.load(urllib.request.urlopen(f'http://127.0.0.1:{port}/json',timeout=10))
def page(port,match):
    for t in targets(port):
        if t['type'] in('page','webview') and re.search(match,t['url']) and 'webSocketDebuggerUrl' in t: return CDP(t['webSocketDebuggerUrl'])
URLS={'main':r'(localhost|index\.html)/?(\?.*)?$|index\.html','rec-info':r'rec-info\.html','broadcast':r'broadcast\.html$','broadcast-badge':r'broadcast\.html\?badge'}
def until(f,secs=15,every=.25):
    end=time.time()+secs
    while True:
        try: v=f()
        except Exception as e: v=None
        if v or time.time()>end: return v
        time.sleep(every)
def tone(path,secs=600,hz=440):
    import wave,math,array
    with wave.open(path,'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(48000)
        one=array.array('h',(int(9000*math.sin(2*math.pi*hz*i/48000)) for i in range(48000)))
        for _ in range(secs): w.writeframes(one.tobytes())
def pdf(path,pages=4):
    objs=[]; kids=' '.join(f'{4+2*i} 0 R' for i in range(pages))
    objs+=['<</Type/Catalog/Pages 2 0 R>>',f'<</Type/Pages/Kids[{kids}]/Count {pages}>>','<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>']
    for i in range(pages):
        s=f'BT /F1 60 Tf 60 440 Td (Page {i+1}) Tj 0 -40 Td /F1 12 Tf ({T0}) Tj ET 200 120 200 200 re S 3 w 300 320 m 300 120 l S'
        objs+=[f'<</Type/Page/Parent 2 0 R/MediaBox[0 0 720 540]/Contents {5+2*i} 0 R/Resources<</Font<</F1 3 0 R>>>>>>',f'<</Length {len(s)}>>stream\n{s}\nendstream']
    out=b'%PDF-1.4\n'; at=[]
    for n,o in enumerate(objs,1): at.append(len(out)); out+=f'{n} 0 obj\n{o}\nendobj\n'.encode()
    x=len(out); out+=f'xref\n0 {len(objs)+1}\n0000000000 65535 f \n'.encode()+b''.join(f'{a:010} 00000 n \n'.encode() for a in at)+f'trailer<</Size {len(objs)+1}/Root 1 0 R>>\nstartxref\n{x}\n%%EOF'.encode()
    open(path,'wb').write(out)
MP=lambda path: mp4(path)
def mp4(path):
    """the boxes, and each track's kind, seconds and samples"""
    b=open(path,'rb').read(); tops=[]
    def boxes(at,end):
        while at+8<=end:
            n,k=struct.unpack('>I4s',b[at:at+8]); h=8
            if n==1: n=struct.unpack('>Q',b[at+8:at+16])[0]; h=16
            if n==0: n=end-at
            if n<8: return
            yield k.decode('latin1'),at+h,at+n; at+=n
    out={'bytes':len(b),'tracks':[]}
    def find(a,z,*names):
        for k,x,y in boxes(a,z):
            if k==names[0]: return (x,y) if len(names)==1 else find(x,y,*names[1:])
    for k,x,y in boxes(0,len(b)):
        tops.append(k)
        if k=='moov':
            for k2,p,q in boxes(x,y):
                if k2!='trak': continue
                m=find(p,q,'mdia','mdhd')[0]; v=b[m]
                scale,dur=struct.unpack('>IQ' if v else '>II',b[m+(20 if v else 12):m+(32 if v else 20)])
                kind=b[find(p,q,'mdia','hdlr')[0]+8:][:4].decode(); st=find(p,q,'mdia','minf','stbl','stsz')[0]; n=struct.unpack('>I',b[st+8:st+12])[0]
                th=find(p,q,'tkhd')[1]; w,h=struct.unpack('>II',b[th-8:th])
                out['tracks'].append((kind,round(dur/scale,2),n,w>>16,h>>16))
    out['boxes']=tops; return out
INV="window.__TAURI_INTERNALS__.invoke"
if WIN:
    import ctypes; U=ctypes.windll.user32; U.SetProcessDPIAware(); vp=ctypes.c_void_p
    def powershell(c,t=60): return subprocess.run(['powershell','-NoProfile','-c',c],capture_output=True,text=True,errors='replace',timeout=t).stdout.strip()
    def shot(n):
        from PIL import ImageGrab; ImageGrab.grab().save(os.path.join(HERE,f'shot-{n}.png'))
    def windows(pid,visible=True):
        got=[]
        @ctypes.WINFUNCTYPE(ctypes.c_int,vp,vp)
        def each(h,_):
            q=ctypes.c_ulong(); U.GetWindowThreadProcessId(vp(h),ctypes.byref(q))
            if q.value==pid and (not visible or U.IsWindowVisible(vp(h))):
                c=ctypes.create_unicode_buffer(99); U.GetClassNameW(vp(h),c,99); t=ctypes.create_unicode_buffer(200); U.GetWindowTextW(vp(h),t,200); got.append((h,c.value,t.value))
            return 1
        U.EnumWindows(each,0); return got
    def key(*ks):
        for k in ks: U.keybd_event(k,U.MapVirtualKeyW(k,0),0,0)
        for k in reversed(ks): U.keybd_event(k,U.MapVirtualKeyW(k,0),2,0)
        time.sleep(.4)
    class App:
        def __init__(s,exe,*files,env={}):
            APPS.append(s); s.exe=exe; s.yes=True; s.c={}; s.said=[]
            s.err=open(os.path.join(HERE,'stderr.txt'),'ab'); s.p=subprocess.Popen([exe,*files],stderr=s.err,env={**os.environ,**env})
            until(lambda: s.js("document.readyState=='complete'&&!!window.hvShell"),60); time.sleep(4)
        def con(s,label):
            if label not in s.c:
                c=page(9333,URLS[label])
                if not c: raise EOFError(label)
                s.c[label]=c
            return s.c[label]
        def js(s,code,label='main'):
            for again in (0,1):
                try: return s.con(label).js(code)
                except (OSError,EOFError) as e:
                    s.c.pop(label,None)
                    if again: raise
        def has(s,label):
            return any(re.search(URLS[label],t['url']) for t in targets(9333))
        def answer(s,yes): s.yes=yes
        def dialog(s,secs=15):
            """what the system's question says, answered as `answer` has it"""
            import uiautomation as A
            h=until(lambda: next((h for h,c,_ in windows(s.p.pid) if c=='#32770'),None),secs)
            if not h: return None
            time.sleep(.6); d=A.ControlFromHandle(h); texts=[];buttons=[]
            for c,_ in A.WalkControl(d,maxDepth=6):
                if c.ControlTypeName=='TextControl': texts.append(c.Name)
                if c.ControlTypeName=='ButtonControl' and c.AutomationId!='Close' and c.Name not in('Close','닫기X'): buttons.append(c)
            names=[b.Name for b in buttons]; b=buttons[0 if s.yes else -1] if buttons else None
            if b:
                try: b.GetInvokePattern().Invoke()
                except Exception: b.Click(simulateMove=False)
            until(lambda: h not in [w[0] for w in windows(s.p.pid)],5)
            return ' '.join(texts)+f' {names}'
        def main(s): return next(h for h,c,t in windows(s.p.pid) if c!='#32770' and U.GetMenu(vp(h)))
        def front(s,h=None):
            h=h or s.main(); r=(ctypes.c_long*4)(); U.GetWindowRect(vp(h),r); s.click(r[0]+(r[2]-r[0])*.5,r[1]+10); return U.GetForegroundWindow()
        def click(s,x,y): U.SetCursorPos(int(x),int(y)); U.mouse_event(2,0,0,0,0); U.mouse_event(4,0,0,0,0); time.sleep(.5)
        def items(s):
            out=[]
            def walk(m):
                for i in range(U.GetMenuItemCount(vp(m))):
                    b=ctypes.create_unicode_buffer(200); U.GetMenuStringW(vp(m),i,b,200,0x400); sub=U.GetSubMenu(vp(m),i); st=U.GetMenuState(vp(m),i,0x400)
                    out.append((b.value,U.GetMenuItemID(vp(m),i),not st&3))
                    if sub: walk(sub)
            walk(U.GetMenu(vp(s.main()))); return out
        def menu(s,text):
            it=next((i for i in s.items() if re.search(text,i[0])),None); log('메뉴',it)
            if it: U.PostMessageW(vp(s.main()),0x111,it[1],0)
            return it
        def close(s): U.PostMessageW(vp(s.main()),0x10,0,0)
        def gone(s,secs=20): return until(lambda: s.p.poll() is not None,secs)
        def kill(s): subprocess.run(['taskkill','/F','/T','/PID',str(s.p.pid)],capture_output=True); time.sleep(3)
    U.GetMenu.restype=U.GetSubMenu.restype=ctypes.c_void_p
    VIEWER=[p for p in (r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe',r'C:\Program Files\Google\Chrome\Application\chrome.exe') if os.path.exists(p)]
else:
    VIEWER=['/Applications/Google Chrome.app/Contents/MacOS/Google Chrome']
    def shot(n): pass
    class App:
        PORT=int(os.environ.get('P4_PORT','47911'))
        def __init__(s,exe,*files,env={}):
            s.err=open(os.path.join(HERE,'stderr.txt'),'ab'); s.n=0; APPS.append(s)
            s.p=subprocess.Popen([exe,*files],stderr=s.err,stdout=s.err,env={**os.environ,'HV_TEST_HIDDEN':'1','HV_TEST_CAST':'1','HV_TEST_PORT':str(s.PORT),**env})
            until(lambda: s.js("document.readyState=='complete'&&!!window.hvShell"),60); time.sleep(3)
            s.js("window.__said??=[],window.__yes=true,1")
        def raw(s,label,script=''):
            c=socket.create_connection(('127.0.0.1',s.PORT),5); c.settimeout(30); c.sendall(f'{label}\n{script}'.encode()); c.shutdown(socket.SHUT_WR); b=b''
            while True:
                d=c.recv(65536)
                if not d: break
                b+=d
            return b.decode()
        def js(s,code,label='main'):
            s.n+=1; k=f'r{s.n}'
            r=s.raw(label,f"window.__r=window.__r||{{}};Promise.resolve().then(()=>({code})).then(v=>__r.{k}=JSON.stringify({{v}}),e=>__r.{k}=JSON.stringify({{v:'예외 '+e}}));1")
            if r.startswith('"!'): raise EOFError(r)
            end=time.time()+40
            while time.time()<end:
                r=json.loads(s.raw(label,f"window.__r.{k}||null") or 'null')
                if r: return json.loads(r).get('v')
                time.sleep(.05)
            raise EOFError('no answer')
        def has(s,label): return f'"{label}"' in s.raw('!windows')
        def answer(s,yes): s.js(f"window.__yes={str(yes).lower()},1")
        def dialog(s,secs=15): return until(lambda: s.js("window.__said.shift()||null"),secs)
        def menu(s,id): return s.js(f"{INV}('test_menu_click',{{id:'{id}'}}).then(()=>1)")
        def items(s): return s.js(f"{INV}('test_menu')")
        def close(s):
            try: s.js(f"{INV}('test_menu_click',{{id:'quit'}}).then(()=>1)")
            except (OSError,EOFError,ValueError): pass  # gone before it answered
        def gone(s,secs=20): return until(lambda: s.p.poll() is not None,secs)
        def kill(s): s.p.kill(); time.sleep(1)
class Viewer:
    """a browser that watches the broadcast"""
    def __init__(s,url,port=9444):
        import tempfile; s.dir=tempfile.mkdtemp(prefix='p4-viewer'); s.port=port
        s.p=subprocess.Popen([VIEWER[0],'--headless=new','--no-first-run','--autoplay-policy=no-user-gesture-required','--mute-audio',f'--remote-debugging-port={port}',f'--user-data-dir={s.dir}','--window-size=1280,720',url],stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        s.c=until(lambda: page(port,':47800'),30); until(lambda: s.js("!!document.querySelector('#code-error')"),10)
    def js(s,code): return s.c.js(code)
    def now(s): return s.js("(()=>{const v=document.querySelector('#video'),q=v.getVideoPlaybackQuality(),m=document.querySelector('#message-layer');return JSON.stringify({w:v.videoWidth,h:v.videoHeight,frames:q.totalVideoFrames,dropped:q.droppedVideoFrames,t:v.currentTime,said:m.hidden?'':document.querySelector('#message-title').textContent,mic:document.querySelector('#mic-state').textContent,code:!document.querySelector('#code-layer').hidden,err:document.querySelector('#code-error').textContent,tracks:v.srcObject?.getTracks().map(t=>t.kind+':'+t.muted)})})()")
    def light(s): return s.js("(()=>{const v=document.querySelector('#video'),c=document.createElement('canvas');c.width=64;c.height=36;const x=c.getContext('2d');x.drawImage(v,0,0,64,36);const d=x.getImageData(0,0,64,36).data;let n=0;for(let i=0;i<d.length;i+=4)n+=d[i]+d[i+1]+d[i+2];return Math.round(n/(64*36*3))})()")
    def sound(s): return s.js("(async()=>{const v=document.querySelector('#video'),a=new AudioContext(),n=a.createAnalyser();await a.resume();a.createMediaStreamSource(v.srcObject).connect(n);let top=0,hz=0;const d=new Float32Array(n.fftSize),f=new Float32Array(n.frequencyBinCount);for(let i=0;i<15;i++){await new Promise(r=>setTimeout(r,100));n.getFloatTimeDomainData(d);const p=Math.max(...d.map(Math.abs));if(p>top){top=p;n.getFloatFrequencyData(f);hz=f.indexOf(Math.max(...f))*a.sampleRate/n.fftSize}}a.close();return JSON.stringify({peak:+top.toFixed(3),hz:Math.round(hz)})})()")
    def picture(s,name): open(os.path.join(HERE,name),'wb').write(base64.b64decode(s.c.do('Page.captureScreenshot',format='png')['data']))
    def close(s):
        try: s.js("location.href='about:blank'"); time.sleep(.5)
        except Exception: pass
        s.p.terminate(); time.sleep(1)
        if WIN: subprocess.run(['taskkill','/F','/T','/PID',str(s.p.pid)],capture_output=True)
        import shutil; shutil.rmtree(s.dir,ignore_errors=True)
FR="document.querySelector('#frames iframe.shown').contentDocument"
FW="document.querySelector('#frames iframe.shown').contentWindow"
APPS=[]
def part(f):
    try: log('######',f.__name__); f()
    except Exception as e:
        import traceback; check('-',f.__name__,False,traceback.format_exc()[-600:]); shot('err-'+f.__name__)
    for a in APPS:
        if a.p.poll() is None: a.kill()
    APPS.clear()
def finish():
    bad=[r for r in RESULTS if not r[2]]; log('=====',len(RESULTS),'가지 가운데 에러',len(bad),bad)
def mic(on):
    """the computer's sound service gone, which ends every stream, and back with the tone"""
    if on: r=powershell("Start-Service AudioEndpointBuilder; Start-Service Audiosrv; (Get-Service Audiosrv).Status"); time.sleep(2); subprocess.Popen(['powershell','-c',f"(New-Object Media.SoundPlayer '{os.path.join(HERE,'tone.wav')}').PlayLooping(); Start-Sleep 500"])
    else: r=powershell("Stop-Service Audiosrv -Force; (Get-Service Audiosrv).Status")
    time.sleep(1); return r
