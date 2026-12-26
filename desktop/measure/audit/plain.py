import subprocess,os,shutil,time,sys,urllib.request
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
def log(*a): print(*a,flush=True)
here=os.path.abspath(os.path.dirname(__file__)); long='\\\\?\\'+here
run=lambda c,**k: (lambda r:(r.returncode,r.stdout.strip()[-600:],r.stderr.strip()[-600:]))(subprocess.run(c,capture_output=True,text=True,errors='replace',**k))
# 1. .cmd와 node를 \\?\ 폴더에서
open('w.cmd','w').write('@echo off\r\ncd\r\n')
log('cmd', run([os.path.join(here,'w.cmd')],cwd=long)); log('node', run(['node','-e','console.log(process.cwd())'],cwd=long))
# 2. 돌고 있는 exe 위로 이름 바꾸기
subprocess.run(['rustc','mv.rs'],check=True); log(run(['rustc','--version']))
shutil.copy(r'C:\Windows\System32\PING.EXE','app.exe')
p=subprocess.Popen(['app.exe','-n','60','127.0.0.1'],stdout=-3); time.sleep(1)
log('첫 업데이트', run(['mv.exe','app.exe','app.old']))
shutil.copy(r'C:\Windows\System32\PING.EXE','app.exe')
log('둘째 업데이트(.old가 돌고 있음)', run(['mv.exe','app.exe','app.old']), os.listdir('.'))
p.kill()
# 3. Slidev
rt=os.path.abspath('../../src-tauri/slidev-runtime'); log('npm',run('npm ci --no-audit --no-fund',cwd=rt,shell=True)[0])
cli=rt+r'\node_modules\@slidev\cli\bin\slidev.mjs'; deck=here+r'\deck'
def go(name,cwd,script,port):
    out=open(f's{port}.txt','w+',encoding='utf-8',errors='replace'); p=subprocess.Popen(['node',script,'slides.md','--port',str(port)],cwd=cwd,stdin=-3,stdout=out,stderr=out)
    up=False
    for _ in range(90):
        try: urllib.request.urlopen(f'http://localhost:{port}/',timeout=5); up=True; break
        except Exception: time.sleep(1)
        if p.poll() is not None: break
    log('==',name,'뜸' if up else '안 뜸','끝난 코드',p.poll())
    if up:
        edge=r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'
        for _ in range(2): r=subprocess.run([edge,'--headless=new','--disable-gpu','--user-data-dir='+here+f'\\e{port}','--virtual-time-budget=20000','--timeout=40000','--dump-dom',f'http://localhost:{port}/1'],capture_output=True,text=True,errors='replace',encoding='utf-8')
        d=r.stdout; log('  글',len(d),'제목','HELLO-DECK' in d,'컴포넌트','HELLO-COMPONENT' in d,'테마','slidev-layout' in d)
    subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)],capture_output=True); out.flush(); out.seek(0); log(out.read()[-1500:])
go('보통',deck,cli,3101); go('폴더만',"\\\\?\\"+deck,cli,3102); go('폴더와 스크립트',"\\\\?\\"+deck,"\\\\?\\"+cli,3103)
# 덱 폴더 위 node_modules의 Slidev(앱이 하는 대로)
proj=here+r'\proj'; os.makedirs(proj,exist_ok=True); shutil.move(rt+r'\node_modules',proj+r'\node_modules'); shutil.copy(rt+r'\package.json',proj); shutil.copytree(deck,proj+r'\deck')
go('프로젝트의 Slidev',"\\\\?\\"+proj+r'\deck',"\\\\?\\"+proj+r'\node_modules\@slidev\cli\bin\slidev.mjs',3104)
