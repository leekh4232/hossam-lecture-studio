# python win.py <부분.js> <초> <여는 파일>... : 윈도우의 앱에서 돌리고 결과를 보임. EXE=앱, APPSET=더할 설정
import sys,os,json,time,shutil,ctypes,subprocess
H=os.path.dirname(os.path.abspath(__file__)); EXE=os.path.abspath(os.environ['EXE']); argv=sys.argv
sys.argv=['x',EXE]; src=open(H+'/app_src.py',encoding='utf-8').read().split("S=\"JSON.stringify({mark")[0]; exec(compile(src.replace("os.path.abspath(os.path.dirname(__file__))","H"),'app','exec'),globals())
D=os.path.join(H,'자료'); U.SetProcessDPIAware()
def wins():
    got=[]
    @ctypes.WINFUNCTYPE(ctypes.c_int,ctypes.c_void_p,ctypes.c_void_p)
    def each(h,_):
        if U.IsWindowVisible(ctypes.c_void_p(h)):
            c=ctypes.create_unicode_buffer(200); t=ctypes.create_unicode_buffer(300); U.GetClassNameW(ctypes.c_void_p(h),c,200); U.GetWindowTextW(ctypes.c_void_p(h),t,300); q=ctypes.c_ulong(); U.GetWindowThreadProcessId(ctypes.c_void_p(h),ctypes.byref(q)); got.append((c.value,t.value,q.value,h))
        return 1
    U.EnumWindows(each,0); return got
class KI(ctypes.Structure): _fields_=[('vk',ctypes.c_ushort),('scan',ctypes.c_ushort),('flags',ctypes.c_ulong),('time',ctypes.c_ulong),('extra',ctypes.c_void_p),('pad',ctypes.c_ulonglong)]
class IN(ctypes.Structure): _fields_=[('type',ctypes.c_ulong),('ki',KI)]
def typ(text):
    for ch in text:
        for f in (4,6): i=IN(1,KI(0,ord(ch),f,0,None,0)); U.SendInput(1,ctypes.byref(i),ctypes.sizeof(IN))
    time.sleep(.3)
VK={'ctrl':0x11,'shift':0x10,'alt':0x12,'enter':13,'esc':27,'tab':9,'space':32,'left':37,'up':38,'right':39,'down':40}
def dialog(own,secs=8):
    for _ in range(int(secs*5)):
        d=[w for w in wins() if w[0]=='#32770' and w[2]==own]
        if d: return d[0]
        time.sleep(.2)
def pickfile(own,path):
    d=dialog(own)
    if not d: return '창이 없음'
    time.sleep(1); typ(path); key(13); time.sleep(1.2); left=dialog(own,.2); return [d[1],bool(left)]
at={}; _m=[]
def mouse():
    if not _m: _m.append(page())
    return _m[0]
def doit(what,p):
    own=p.pid; w,_,a=what.partition(' ')
    if w=='글쇠': key(*[VK.get(k) or ord(k.upper()) for k in a.split('+')]); return True
    if w=='앞으로': return bool(front(own))
    if w in ('누름','내림','올림'):
        v=[int(x) for x in a.split()]; at.update(x=v[0],y=v[1]) if v else 0
        m=lambda t: mouse().do('Input.dispatchMouseEvent',type=t,button='left',buttons=int(t!='mouseReleased'),clickCount=1,**at)
        w=='올림' or m('mousePressed'); w=='누름' and time.sleep(v[2]/1000); w=='내림' or m('mouseReleased'); return True
    if w=='파일': return pickfile(own,a.replace('/','\\'))
    if w=='알림': d=dialog(own); d and key(13); return d and d[1]
    if w=='알림예':
        d=dialog(own); texts=[]
        @ctypes.WINFUNCTYPE(ctypes.c_int,ctypes.c_void_p,ctypes.c_void_p)
        def kid(h,_): t=ctypes.create_unicode_buffer(300); U.GetWindowTextW(ctypes.c_void_p(h),t,300); texts.append((t.value,h)); return 1
        d and U.EnumChildWindows(ctypes.c_void_p(d[3]),kid,0); time.sleep(.5)
        for t,h in texts:
            if t==a: U.SendMessageW(ctypes.c_void_p(h),0xF5,0,0)
        return [t for t,_ in texts]
    if w=='클립보드': return subprocess.run(['powershell','-c','[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-Clipboard -Raw'],capture_output=True).stdout.decode('utf-8','replace').strip()
    if w=='창들': return [t['url'].split('/')[-1] for t in targets() if t['type']=='page']
    if w=='바깥창': time.sleep(3); return [w[:2] for w in wins() if w[0] in ('CabinetWClass','Chrome_WidgetWin_1') and w[2]!=own]
    if w in ('막기','풀기'):
        me=os.environ['USERNAME']; V=os.path.expanduser('~/Videos'); r=[subprocess.run(['icacls',V,*x],capture_output=True,text=True,errors='replace').stdout[-90:] for x in ([['/deny',me+':(OI)(CI)(W,D,DC)']] if w=='막기' else [['/remove:d',me,'/T']])]; return r
    if w=='주소': time.sleep(4); return subprocess.run(['powershell','-c',"(Get-CimInstance Win32_Process | ? {$_.CommandLine -match 'example.com/a' -and $_.Name -ne 'powershell.exe'} | select -First 1).Name"],capture_output=True,text=True).stdout.strip()
    if w=='음성프로세스': return int(subprocess.run(['powershell','-c',"@(Get-CimInstance Win32_Process | ? {$_.Name -eq 'hossam-lecture-studio.exe' -and $_.CommandLine -match '--voice'}).Count"],capture_output=True,text=True).stdout.strip() or -1)
    if w=='찍기': shot(a); return True
    if w=='유튜브': return youtube(own,a)
    if w=='가짜유튜브':
        c=page('youtube'); j=lambda s: c.do('Runtime.evaluate',expression=s,awaitPromise=False,returnByValue=True,userGesture=True).get('result',{}).get('value')
        j('window.__log=null;(async()=>{%s\ntry{%s}catch(e){say("에러","스크립트",String(e),e.stack??"")}say("END")})();1'%(open(H+'/common.js',encoding='utf-8').read(),open(H+'/yt.js',encoding='utf-8').read()))
        n=0
        for _ in range(250):
            time.sleep(.3); ls=json.loads(j('JSON.stringify(window.__out)') or '[]'); [print('  유튜브',l,flush=True) for l in ls[n:]]; n=len(ls)
            if ls and ls[-1]=='END': return '끝까지'
        return '시간 초과'
    if w=='끝': subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)],capture_output=True); return True
def youtube(own,a):
    c=page('youtube'); j=lambda s: c.do('Runtime.evaluate',expression=s,awaitPromise=True,returnByValue=True,userGesture=True).get('result',{}).get('value')
    first=j("document.querySelector('#setup').hidden+' '+document.querySelector('#pick').disabled"); j("document.querySelector('#pick').click()"); got=pickfile(own,a.replace('/','\\')); time.sleep(2)
    after=j("[document.querySelector('#setup').hidden,document.querySelector('#login').hidden,document.querySelector('#note').textContent].join(' | ')")
    j("document.querySelector('#disconnect').click()"); time.sleep(.5); j("document.querySelector('#leave [value=disconnect]').click()"); time.sleep(2)
    return [first,got,after,j("[document.querySelector('#setup').hidden,document.querySelector('#note').textContent].join(' | ')")]
def launch(files):
    subprocess.run('taskkill /F /T /IM hossam-lecture-studio.exe',shell=True,capture_output=True); time.sleep(1.5)
    data=os.path.join(os.path.dirname(EXE),'data')
    if not os.environ.get('KEEP'): 
        for f in os.listdir(data):
            if f!='voice-models': q=os.path.join(data,f); shutil.rmtree(q,ignore_errors=True) if os.path.isdir(q) else os.remove(q)
    os.makedirs(data+'/store',exist_ok=True); s=data+'/store/app.json'
    if not os.path.exists(s): json.dump([{'id':k,'value':v} for k,v in {'mcp':True,'mcpPort':18777,'mcpKey':'p5','mcpLesson':True,'mcpDraw':True,**json.loads(os.environ.get('SET','{}'))}.items()],open(s,'w'))
    p=subprocess.Popen([EXE,*[os.path.join(D,f).replace('/','\\') for f in files]])
    for _ in range(80):
        try:
            if page() and js("document.readyState")=='complete': break
        except Exception: globals()['_c']=None
        time.sleep(.5)
    return p
if __name__=='__main__' and len(argv)>1:
    name,secs,files=argv[1],int(argv[2]),argv[3:]; t0=time.time(); p=launch(files); time.sleep(1); front(p.pid)
    code='window.__log=null;window.__D=%s;(async()=>{%s\ntry{%s}catch(e){say("에러","스크립트",String(e),e.stack??"")}say("END")})();1'%(json.dumps(D.replace('\\','/')),open(H+'/common.js',encoding='utf-8').read(),open(f'{H}/{name}',encoding='utf-8').read())
    r=js(code); r==1 or print('스크립트',r); seen=0; done=set()
    while time.time()<t0+secs and p.poll() is None:
        time.sleep(.3)
        try: lines=json.loads(js('JSON.stringify(window.__out)'))
        except Exception as e: print('읽지 못함',repr(e)); globals()['_c']=None; continue
        for l in lines[seen:]:
            print(l,flush=True)
            if l[:1]=='!' and l[1:2].isdigit():
                n,_,what=l[1:].partition(' ')
                try: got=doit(what,p)
                except Exception as e: got='오류 '+repr(e)
                js(f'window.__got={json.dumps(got,ensure_ascii=False)};window.__did={n};1')
            for k,v in (('!밖에서','밖에서 고친 문장입니다'),('!밖에서2','두 번째로 고친 문장입니다')):
                if l==k and k not in done:
                    done.add(k); q=os.path.join(D,files[0]); d=json.load(open(q,encoding='utf-8')); d['scenes'][0]['say'][0]=v; d['scenes'][0].pop('steps',None); json.dump(d,open(q,'w',encoding='utf-8'),ensure_ascii=False)
        seen=len(lines)
        if lines and lines[-1]=='END': break
    print('걸린 초',round(time.time()-t0,1),'앱',p.poll()); shot(name.split('.')[0]) if not (seen and lines[-1]=='END') or os.environ.get('SHOT') else 0
    subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)],capture_output=True)
