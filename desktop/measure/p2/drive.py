# 앱 없이: Slidev의 드라이브와 덱의 드라이브가 다를 때
import subprocess,os,shutil,time,re,threading,sys
sys.path.insert(0,os.path.dirname(__file__)); import make
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
root=os.path.abspath(os.path.join(os.path.dirname(__file__),'..','..','src-tauri')); hook=open(root+'/src/slidev-hook.cjs',encoding='utf-8').read()
fx=make.make('C:\\px\\자료')
for d in ('C:\\srt','D:\\srt'):
    os.makedirs(d,exist_ok=True); [shutil.copy(root+'\\slidev-runtime\\'+f,d) for f in ('package.json','package-lock.json')]; subprocess.run('npm ci --no-audit --no-fund',cwd=d,shell=True,capture_output=True)
shutil.copytree(fx+'\\덱','C:\\decks\\d'); shutil.copytree(fx+'\\덱','D:\\decks\\d')
open('C:\\hook.cjs','w',encoding='utf-8').write('const HV_BRIDGE = "";\n'+hook)
chrome=[p for p in (r'C:\Program Files\Google\Chrome\Application\chrome.exe',r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe') if os.path.exists(p)][0]
n=3950
for s in 'CD':
    for d in 'CD':
        for h in (0,1):
            n+=1; log=open(f'C:\\s{n}.txt','w+',encoding='utf-8'); p=subprocess.Popen(['node',*(['--require','C:\\hook.cjs'] if h else []),f'{s}:\\srt\\node_modules\\@slidev\\cli\\bin\\slidev.mjs','slides.md','--port',str(n)],cwd=f'{d}:\\decks\\d',stdin=subprocess.DEVNULL,stdout=log,stderr=log,env={**os.environ,'HV_SLIDEV_PORT':str(n),'NO_COLOR':'1'}); time.sleep(9)
            try: r=subprocess.run([chrome,'--headless=new','--disable-gpu',f'--user-data-dir=C:\\ch{n}','--enable-logging=stderr','--virtual-time-budget=25000','--dump-dom',f'http://localhost:{n}/'],capture_output=True,timeout=50); o=r.stdout.decode('utf-8','replace'); e=r.stderr.decode('utf-8','replace')
            except subprocess.TimeoutExpired: o=e='시간 초과'
            print(f'## Slidev {s}: 덱 {d}: 훅 {h} ->','보임' if '첫쪽의 글' in o else '안 보임',flush=True)
            if '첫쪽의 글' not in o: print('\n'.join(l[:400] for l in e.splitlines() if 'CONSOLE' in l and 'hot updated' not in l)[:2500])
            subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)],capture_output=True); log.seek(0); t=log.read(); print(re.sub(r'\n+','\n',t)[:1200] if '첫쪽의 글' not in o else '')
