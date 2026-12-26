# Not for merge: runs the P1 checks in the built app on Windows: python win.py <exe> <name>...
import sys,os,json,time,subprocess,threading,shutil,glob,ctypes,queue
sys.path.insert(0,os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','audit'))
HERE=os.path.dirname(os.path.abspath(__file__)); names=sys.argv[2:]; sys.argv=[*sys.argv[:2],'none']
import app; from app import log,U,js,CDP
R='C:\\p1'; OUT=R+'\\out'; DL=os.path.expandvars('%USERPROFILE%\\Downloads'); os.makedirs(OUT,exist_ok=True); os.makedirs(R+'\\doc',exist_ok=True); shutil.copytree(HERE+'\\src',R+'\\src',dirs_exist_ok=True); shutil.copy(HERE+'\\mc.py',R)
app.HERE=OUT; OWN={'form':'form','a1':'form','lock':'lock','perm':'perm','damaged':'damaged','not':'not','signed':'signed','tagged':'tagged','pens':'pens','u1':'odd','u2':'odd','sel1':'marks','sel2':'marks'}
P=ctypes.c_void_p
def fresh():
    for n in ('s1 m1 p1 h5 f1 bm n1 n3 h1 h3 h4 v1 w1 k1 g1 g2 m9 esc real sys '+' '.join(OWN)).split():
        if not (n in('n1',) and os.path.exists(R+f'\\doc\\{n}.pdf')): shutil.copy(R+f'\\src\\{OWN.get(n,"book")}.pdf',R+f'\\doc\\{n}.pdf')
picks=queue.Queue(); asked=[]
def kids(h):
    got=[]
    @ctypes.WINFUNCTYPE(ctypes.c_int,P,P)
    def each(c,_):
        b=ctypes.create_unicode_buffer(99); U.GetClassNameW(P(c),b,99); got.append((b.value,c,U.IsWindowVisible(P(c)))); return 1
    U.EnumChildWindows(P(h),each,0); return got
def title(h): b=ctypes.create_unicode_buffer(300); U.GetWindowTextW(P(h),b,300); return b.value
U.SendMessageTimeoutW.argtypes=[P,ctypes.c_uint,P,P,ctypes.c_uint,ctypes.c_uint,P]
def send(h,m,w,l): return U.SendMessageTimeoutW(P(h),m,P(w),l,2,3000,None)
def dialogs(pid):
    while not over.is_set():
        time.sleep(.3)
        try:
            for c,h in app.windows(pid):
                if c!='#32770': continue
                edit=[k for n,k,v in kids(h) if n=='Edit' and v]
                if not edit: log('작은 창',title(h)); send(h,0x466,6,None); time.sleep(.8); continue
                time.sleep(.8); f=picks.get_nowait() if not picks.empty() else '-'; asked.append(f); log('파일 창',title(h),f)
                if f=='-': U.PostMessageW(P(h),0x111,P(2),P(0))
                else: send(edit[0],0xC,0,ctypes.cast(ctypes.c_wchar_p(f),P)); U.GetParent.restype=P; send(U.GetParent(P(edit[0])),0x111,0x03000000|U.GetDlgCtrlID(P(edit[0])),P(edit[0])); time.sleep(.4); U.PostMessageW(P(h),0x111,P(1),P(0))
                time.sleep(1.5)
        except Exception as e: log('창 오류',repr(e))
def w(p): return p.replace('/tmp/p1/home/Downloads',DL).replace('/tmp/p1',R).replace('/','\\')
def sh(c):
    app_=glob.glob(os.path.expandvars('%APPDATA%\\*hossam*'))+glob.glob(os.path.expandvars('%LOCALAPPDATA%\\*hossam*')); u=lambda q:'/'+q[0].lower()+q[2:].replace('\\','/')
    c=c.replace('/tmp/p1/home/Library/Application Support/kr.hossam.lecturestudio.p1',u(app_[0]) if app_ else '/none').replace('/tmp/p1/home/Downloads',u(DL)).replace('/tmp/p1/asked',u(OUT)+'/asked').replace('/tmp/p1',u(R)).replace('python3','python')
    open(OUT+'\\asked','w',encoding='utf-8').write('\n'.join(asked)); open(OUT+'\\cmd.sh','w',encoding='utf-8',newline='\n').write(c)
    r=subprocess.run([r'C:\Program Files\Git\bin\bash.exe',OUT+'\\cmd.sh'],capture_output=True,timeout=60); t=(r.stdout+r.stderr).decode('utf-8','replace').strip(); log('$',c[:90],'→',t[:1500]); return t[:1500]
def menus(m=None):
    m=m if m is not None else U.GetMenu(P(hwnd())); o=[]
    for i in range(max(0,U.GetMenuItemCount(P(m)))):
        b=ctypes.create_unicode_buffer(200); U.GetMenuStringW(P(m),i,b,200,0x400); s=U.GetSubMenu(P(m),i); n=U.GetMenuItemID(P(m),i)
        o.append({'id':b.value.split('\t')[0].replace('&',''),'text':b.value,'enabled':not U.GetMenuState(P(m),i,0x400)&3,'n':n&0xffffffff,'items':menus(s) if s else []})
    return o
for f in ('GetMenu','GetSubMenu'): getattr(U,f).restype=P
def hwnd(): return max((h for c,h in app.windows(proc.pid) if c!='#32770'),key=lambda h:area(h))
def area(h): r=(ctypes.c_long*4)(); U.GetWindowRect(P(h),r); return (r[2]-r[0])*(r[3]-r[1])
TEXT={'last':'마지막 쪽','first':'첫 쪽','next':'다음 쪽','prev':'이전 쪽','zoom-in':'확대','zoom-reset':'원래 크기','fit-page':'쪽 맞춤','sidebar':'사이드바','find':'찾기…','save-as':'다른 이름으로 저장…'}
def press_menu(i):
    def look(l):
        for x in l:
            if x['id'].startswith(TEXT.get(i,i).rstrip('…')) and not x['items']: return x['n']
            n=look(x['items'])
            if n: return n
    n=look(menus()); U.PostMessageW(P(hwnd()),0x111,P(n or 0),P(0)); return n
VK={'Enter':13,'Escape':27,'F4':115,'f':70,'c':67}
def keys(l):
    for k in l:
        *m,k=k.split('+'); mod=2 if m else 0
        for t in ('rawKeyDown','keyUp'): app._c.do('Input.dispatchKeyEvent',type=t,key=k,code=('Key'+k.upper()) if len(k)==1 else k,windowsVirtualKeyCode=VK[k],modifiers=mod,**({'commands':['copy']} if k=='c' and t!='keyUp' else {}))
def mouse(t,x,y,n=1,b=1): app._c.do('Input.dispatchMouseEvent',type=t,x=x,y=y,button='left',buttons=b,clickCount=n)
def drags(l):
    for x,y,p,q in l:
        mouse('mouseMoved',x,y,0,0); mouse('mousePressed',x,y)
        for i in range(1,6): mouse('mouseMoved',x+(p-x)*i/5,y+(q-y)*i/5,0)
        mouse('mouseReleased',p,q,1,0)
def clicks(a):
    x,y,n,*gap=a
    for i in range(1,n+1): mouse('mousePressed',x,y,i); mouse('mouseReleased',x,y,i,0); time.sleep(gap[0]/1000 if gap and i<n else 0)
def later(n):
    def go():
        time.sleep(9); app.shot(n); app.key(27); time.sleep(2); app.shot(n+'2')
    threading.Thread(target=go,daemon=True).start()
def do(k,a):
    if k=='test_log':
        if a['path'].endswith('/next'):
            for p in a['text'].split('\n'):
                if p: picks.put(p if p=='-' else w(p))
        return
    if k in('test_pick','test_second_run','test_drop'):
        f=[a['path']] if k=='test_pick' else a.get('args') or a['paths']; return subprocess.run([app.EXE,*map(w,f)],timeout=30).returncode
    if k=='test_menu': return menus()
    if k=='test_menu_click': return press_menu(a['id'])
    if k=='shot': return app.shot(a)
    if k=='browser': return app.powershell("(Get-Process msedge -ErrorAction SilentlyContinue | ? {$_.MainWindowTitle}).MainWindowTitle")
    if k=='clip': return app.powershell("Add-Type -A System.Windows.Forms,System.Drawing; $i=[Windows.Forms.Clipboard]::GetImage(); if($i){\"$($i.Width)x$($i.Height)\"}else{'없음'}")
    if k=='cliptext': return app.powershell('Get-Clipboard -Raw').strip()
    return {'sh':sh,'keys':keys,'drags':drags,'clicks':clicks,'later':later,'type':lambda t:app._c.do('Input.insertText',text=t)}[k](a)
def noise():
    import zlib,struct; ch=lambda t,d:struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    open(R+'\\src\\noise.png','wb').write(b'\x89PNG\r\n\x1a\n'+ch(b'IHDR',struct.pack('>IIBBBBB',900,600,8,2,0,0,0))+ch(b'IDAT',zlib.compress(b''.join(b'\0'+os.urandom(2700) for _ in range(600))))+ch(b'IEND',b''))
noise()
proc=None
for n in names:
    keep=n.endswith('+'); n=n.rstrip('+')
    if n not in('k2','n2'): fresh()
    if n=='b1':
        subprocess.run([sys.executable,'-m','pip','install','-q','pymupdf']); import fitz
        d=fitz.open()
        for i in range(14): p=d.new_page(); p.insert_text((72,60),f'Big {i}'); p.insert_image(fitz.Rect(72,90,500,520),pixmap=fitz.Pixmap(fitz.csRGB,2890,2890,os.urandom(2890*2890*3),False))
        d.save(R+'\\doc\\big.pdf'); d.close()
    log('########',n); over=threading.Event(); proc=app.start(); threading.Thread(target=dialogs,args=(proc.pid,),daemon=True).start()
    code=open(HERE+'\\lib.js',encoding='utf-8').read().replace('NAME',n).replace("return inv('test_log',{path:'/tmp/p1/out/"+n+".out',text:out.map(x=>JSON.stringify(x)).join('\\n')})","(window.__out??=[]).push(JSON.stringify([k,v===undefined?null:v]));return Promise.resolve()")
    code='(async()=>{'+code+';(async()=>{try{hear(window);await until(()=>fr()&&$("#empty"));hear(W());setup();'+open(HERE+f'\\{n}.js',encoding='utf-8').read()+'\n}catch(e){await say("ERR",String(e)+" "+(e.stack||"").slice(0,300))}await say("END",errs.length)})()})();0'
    try:
        r=js(code)
        app._c.s.settimeout(60)
        if r!=0: log('넣지 못함',r)
        t=time.time(); done=False
        with open(OUT+f'\\{n}.out','w',encoding='utf-8') as f:
            while not done and time.time()-t<{'b1':150,'sel1':200,'sel2':150,'q1':150}.get(n,110) and proc.poll() is None:
                time.sleep(.08); got=js("JSON.stringify([(window.__out||[]).splice(0),(window.__req||[]).splice(0)])")
                if not got or got.startswith('예외'): log(got); time.sleep(1); continue
                o,q=json.loads(got)
                for x in o: print('   ',x[:1500],flush=True); f.write(x+'\n'); done|=x.startswith('["END"')
                for x in q:
                    try: v=do(x['kind'],x.get('arg'))
                    except Exception as e: v='오류 '+repr(e); log(x['kind'],v)
                    js(f"window.__ans[{x['id']}]({json.dumps(v)});0")
        if not done: log('!!!! 끝나지 않음',n,'앱',proc.poll()); app.shot('stuck-'+n)
    except Exception as e: log('오류',repr(e)); app.shot('err-'+n)
    over.set(); app.end(proc)
    shutil.copytree(R+'\\doc',OUT+'\\doc-'+n,dirs_exist_ok=True,ignore=shutil.ignore_patterns('big.pdf'))
    if n in('k1','k2'): shutil.copy(OUT+f'\\{n}.out',OUT+f'\\{n}.copy')
    if n!='k1':
        for g in glob.glob(os.path.expandvars('%APPDATA%\\*hossam*\\**\\kept*'),recursive=True)+glob.glob(os.path.expandvars('%LOCALAPPDATA%\\*hossam*\\kept*')): shutil.rmtree(g,ignore_errors=True)
if os.path.exists(R+'\\doc\\big.pdf'): os.remove(R+'\\doc\\big.pdf')
for g in glob.glob(DL+'\\*.pdf')+glob.glob(DL+'\\..\\Documents\\*.pdf'): shutil.copy(g,R+'\\doc\\dl-'+os.path.basename(g))
