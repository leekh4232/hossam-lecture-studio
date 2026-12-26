# 맥과 윈도우의 앱을 같은 말로 부리는 도구. 맥: 시험판의 HV_TEST_EVAL 폴더, 윈도우: WebView2 디버그 포트
import unicodedata,sys,os,json,time,socket,struct,base64,subprocess,urllib.request,urllib.error,threading,shutil,tempfile
try: sys.stdout.reconfigure(encoding='utf-8',errors='replace')
except Exception: pass
WIN=os.name=='nt'
HERE=os.path.abspath(os.path.dirname(__file__))
T0=time.time()
def log(*a): print(f'{time.time()-T0:6.1f}',*[x if isinstance(x,str) else json.dumps(x,ensure_ascii=False,default=str) for x in a],flush=True)
RESULTS=[]
def ok(no,what,cond,*more):
    RESULTS.append((no,what,bool(cond))); log(('통과 ' if cond else '★에러 ')+str(no),what,*more); return cond
def until(f,sec=20,every=.25):
    end=time.time()+sec; v=None
    while time.time()<end:
        try: v=f()
        except Exception as e: v=None; last=e
        if v: return v
        time.sleep(every)
    return v
class CDP:
    def __init__(s,url):
        host,path=url[5:].split('/',1); h,p=host.split(':'); s.s=socket.create_connection((h,int(p)),20); s.s.settimeout(60); s.n=0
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
HELP=open(os.path.join(HERE,'help.js'),encoding='utf-8').read()
class App:
    port=47700+os.getpid()%200
    dbg=9333
    def __init__(s,exe,data,env=None,home=None):
        s.exe=os.path.abspath(exe); s.data=data; s.env={**os.environ,**(env or {})}; s.home=home; s.p=None; s.n=0; s.c={}
        s.evald=tempfile.mkdtemp(prefix='p2-eval-')
        if not WIN: s.env.update(HV_TEST_HIDDEN='1',HV_TEST_EVAL=s.evald)
        if home: s.env['HOME' if not WIN else 'USERPROFILE']=home
    # ---- 자료 폴더의 설정
    def store(s,name):
        try: return json.load(open(os.path.join(s.data,'store',name+'.json'),encoding='utf-8'))
        except Exception: return None
    def start(s,*files,args=()):
        s.c={}; s.err=open(os.path.join(s.evald,'stderr.txt'),'a+',encoding='utf-8',errors='replace')
        s.p=subprocess.Popen([s.exe,*args,*files],env=s.env,stdout=s.err,stderr=s.err,cwd=os.path.dirname(s.exe))
        if not until(lambda: s._raw("document.readyState==='complete' && !!window.hvShell",'main',2),60): raise RuntimeError('앱이 켜지지 않음')
        s.js(HELP+';1',raw=True); time.sleep(.6); s.put('app','maxTabs',20); log('--- 켬'); return s
    def open(s,path,wait=True):
        t=time.time(); subprocess.run([s.exe,path],env={**s.env,'HV_TEST_EVAL':''},timeout=60,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        name=os.path.basename(path); t2=time.time()-t
        if t2>5: log('둘째 실행이 오래 걸림',round(t2,1))
        if wait and not until(lambda: s.js("P.name()")==name and s.js("(hvShell.tabs().find(t=>t.shown).path||\"\").normalize().split(/[\\\\/]/).at(-2)")==unicodedata.normalize("NFC",os.path.basename(os.path.dirname(path))),40): log('열리지 않음',name,s.js("P.tabs()"))
        time.sleep(.3); s.js('(P.v(),1)'); time.sleep(.3)
    def stop(s,kill=False):
        if not s.p: return None
        if not kill:
            try:
                s.js("P.answer('.*',true)",raw=True)
                if WIN: subprocess.run(['taskkill','/PID',str(s.p.pid)],capture_output=True)
                else: s.js("setTimeout(()=>__TAURI_INTERNALS__.invoke('test_menu_click',{id:'quit'}),50),1",raw=True)
            except Exception as e: log('닫기',repr(e))
            try: s.p.wait(15)
            except subprocess.TimeoutExpired: kill=True; log('닫기로 끝나지 않음')
        if kill:
            if WIN: subprocess.run(['taskkill','/F','/T','/PID',str(s.p.pid)],capture_output=True)
            else: s.p.kill()
            s.p.wait(10)
        r=s.p.returncode; s.p=None; time.sleep(1); return r
    # ---- 화면
    def _raw(s,code,win,sec=30):
        if WIN:
            for again in (0,1):
                try:
                    if win not in s.c:
                        ts=json.load(urllib.request.urlopen(f'http://127.0.0.1:{s.dbg}/json',timeout=10))
                        want={'main':lambda u:u.rstrip('/').endswith('tauri.localhost') or u.endswith('/index.html'),}.get(win,lambda u:('/'+win+'.html') in u)
                        t=[t for t in ts if t['type']=='page' and want(t['url'])]
                        if not t: return None
                        s.c[win]=CDP(t[0]['webSocketDebuggerUrl'])
                    r=s.c[win].do('Runtime.evaluate',expression=code,returnByValue=True,userGesture=True)
                    if 'exceptionDetails' in r: raise RuntimeError(r['exceptionDetails'].get('exception',{}).get('description',str(r))[:400])
                    return r.get('result',{}).get('value')
                except (OSError,EOFError):
                    s.c.pop(win,None)
                    if again: raise
        s.n+=1; base=os.path.join(s.evald,str(s.n))
        open(base+'.part0','w',encoding='utf-8').write(f'//{win}\n'+code); os.rename(base+'.part0',base+'.js')
        end=time.time()+sec
        while time.time()<end:
            if os.path.exists(base+'.out'):
                v=open(base+'.out',encoding='utf-8').read(); os.remove(base+'.out')
                try: return json.loads(v) if v else None
                except ValueError: return v
            if s.p and s.p.poll() is not None: raise RuntimeError(f'앱이 끝남 {s.p.returncode}')
            time.sleep(.02)
        raise RuntimeError('앱이 답하지 않음')
    def js(s,code,raw=False,win='main',sec=30):
        """식 하나의 값. 약속은 기다림"""
        if raw: return s._raw(code,win)
        s.n+=1; k=f'r{s.n}'
        s._raw(f"window.__r??={{}};(async()=>({code}))().then(v=>__r.{k}={{v:v===undefined?null:v}},e=>__r.{k}={{e:String(e&&e.stack||e)}});1",win)
        end=time.time()+sec
        while time.time()<end:
            r=s._raw(f"window.__r&&__r.{k}?JSON.stringify(__r.{k}):null",win)
            if r:
                r=json.loads(r)
                if 'e' in r: raise RuntimeError('화면 오류 '+r['e'][:500])
                return r['v']
            time.sleep(.05)
        raise RuntimeError('화면이 제때 답하지 않음: '+code[:120])
    def windows(s):
        if not WIN: return s._raw('','?')
        return [t['url'] for t in json.load(urllib.request.urlopen(f'http://127.0.0.1:{s.dbg}/json',timeout=10)) if t['type']=='page']
    def invoke(s,cmd,**args): return s.js(f"__TAURI_INTERNALS__.invoke({json.dumps(cmd)},{json.dumps(args)})")
    def put(s,name,id,value): return s.invoke('store_put',name=name,value={'id':id,'value':value})
    def snap(s,to):
        if WIN:
            r=s.c.get('main') or (s._raw('1','main') and s.c['main']); d=r.do('Page.captureScreenshot',format='png'); open(to,'wb').write(base64.b64decode(d['data']))
        else: s.js(f"__TAURI_INTERNALS__.invoke('test_snap',{{path:{json.dumps(to)},size:[innerWidth,innerHeight]}})")
    # ---- MCP
    def mcp_on(s,draw=True,lesson=True):
        s.put('app','mcpPort',s.port); s.put('app','mcpDraw',draw); s.put('app','mcpLesson',lesson)
        s.state=s.invoke('mcp_set',on=True); log('--- MCP'); return s.state
    def post(s,body,headers=None,method='POST',path='/mcp',key=None):
        h={'Content-Type':'application/json','Authorization':'Bearer '+(key or s.state['key']),**(headers or {})}
        h={k:v for k,v in h.items() if v}
        q=urllib.request.Request(f'http://127.0.0.1:{s.port}{path}',data=body if isinstance(body,bytes) or body is None else json.dumps(body).encode(),headers=h,method=method)
        try:
            with urllib.request.urlopen(q,timeout=200) as r: return r.status,r.read().decode()
        except urllib.error.HTTPError as e: return e.code,e.read().decode()
    def tool(s,name,**args):
        st,b=s.post({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':name,'arguments':args}})
        r=json.loads(b)['result']
        r['ok']=not r.get('isError'); r['data']=r.get('structuredContent'); r['text']='\n'.join(c.get('text','') for c in r['content'])
        return r
def powershell(c): return subprocess.run(['powershell','-NoProfile','-c',c],capture_output=True,text=True,encoding='utf-8',errors='replace').stdout.strip()
def summary(name):
    bad=[r for r in RESULTS if not r[2]]
    log(f'== {name}: {len(RESULTS)}가지 봄, 에러 {len(bad)}'); [log('  ★',*b[:2]) for b in bad]
