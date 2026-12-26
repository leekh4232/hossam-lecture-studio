from winx import *
import http.server,threading
UP=os.environ['P3_UP']; mode=sys.argv[2]
class H(http.server.SimpleHTTPRequestHandler):
    def __init__(s,*a,**k): super().__init__(*a,directory=UP,**k)
    def log_message(s,*a): log('받음',a[1:])
threading.Thread(target=http.server.ThreadingHTTPServer(('127.0.0.1',8123),H).serve_forever,daemon=True).start()
BR=None
def running():
    o=powershell("Get-Process hossam-lecture-studio -ea 0 | % {\"$($_.Id) $($_.Path)\"}").splitlines(); return [(int(x.split(' ',1)[0]),x.split(' ',1)[1]) for x in o if x.strip() and not (BR and x.startswith(str(BR.pid)+' '))]
def attach(pid): A.c=None; A.p=type('P',(),{'pid':pid,'poll':lambda s=None:None,'wait':lambda s=None:None})(); A.ready()
ver=lambda: A.js("invoke('plugin:app|version')")
try:
    if mode=='installed':
        subprocess.run([os.path.join(UP,'old-setup.exe'),'/S'],timeout=120); A.exe=os.path.join(os.environ['LOCALAPPDATA'],'Hossam Lecture Studio','hossam-lecture-studio.exe'); log(A.exe,os.path.exists(A.exe))
    subprocess.Popen([A.exe,f('a.pdf')]); time.sleep(6); attach(running()[0][0]); A.shown('a.pdf'); A.settings(); A.js("{S.setLook('case');return 1}"); log('판',ver(),'자료',A.js('app()'))
    h=A.dialog(20); shot('offer-'+mode); t=h and A.said(h); ok(138,h and '0.2.0' in t,'새 판을 물음',t); log('받기',A.push(h,'받기')); r=A.wait("document.querySelector('.hv-update')&&!document.querySelector('.hv-update').hidden&&document.querySelector('.hv-update').innerText.includes('받았습니다')",60000); shot('ready-'+mode); ok(138,r,'받고 기다림',A.js("document.querySelector('.hv-update').innerText")); ok(138,A.alive() and A.tabs()==['*a.pdf'],'받는 동안 그대로',A.tabs())
    if mode=='installed': # an AI's bridge, which stays when the app ends
        BR=subprocess.Popen([A.exe,'--mcp-stdio'],stdin=subprocess.PIPE,stdout=subprocess.PIPE); t_=time.time()
    old=running()[0][0]; A.js("{setTimeout(()=>[...document.querySelectorAll('.hv-update button')].find(b=>b.textContent==='지금 다시 시작').click(),200);return 1}"); new=None
    for _ in range(60):
        time.sleep(1); n=[x for x in running() if x[0]!=old]
        if n: new=n[0]; break
    ok(138,new,'스스로 다시 시작',running()); shot('again-'+mode)
    if new: time.sleep(5); attach(new[0]); v_=ver(); ok(138 if mode=='installed' else 139,v_=='0.2.0','새 판이 켜짐',[v_,new]); ok(138,A.js('app()').get('look')=='case','설정이 남음',A.js('app()'))
    if BR:
        BR.stdin.write(b'{"jsonrpc":"2.0","id":1,"method":"ping"}\n'); BR.stdin.flush(); r=BR.stdout.readline().decode(); ok(138,BR.poll() is None and '"id":1' in r,'업데이트 뒤에도 AI의 다리가 이어짐',[r,round(time.time()-t_)]); BR.kill(); log('치운 파일',os.listdir(os.path.join(os.environ['TEMP'],'hossam-lecture-studio-old')) if os.path.exists(os.path.join(os.environ['TEMP'],'hossam-lecture-studio-old')) else '없음')
    if mode=='portable': d=os.path.dirname(A.exe); log(os.listdir(d)); ok(139,not [x for x in os.listdir(d) if '.old' in x or x.endswith('.new')],'옛 exe 정리',os.listdir(d))
except Exception: log('**중단',traceback.format_exc()[-900:]); shot('stop'); RES.append((138,False,'중단'))
bad=[r for r in RES if not r[1]]; log('확인',len(RES),'에러',len(bad)); [log('  ',b) for b in bad]
