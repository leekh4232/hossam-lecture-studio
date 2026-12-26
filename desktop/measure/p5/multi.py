# 앱을 한꺼번에 여러 번 켬: 하나만 남고 네 문서가 모두 열려야 함
import os,sys; os.environ['SET']='{}'
import importlib.util as u; s=u.spec_from_file_location('win',os.path.join(os.path.dirname(os.path.abspath(__file__)),'win.py')); sys.argv=['win.py']; W=u.module_from_spec(s); s.loader.exec_module(W)
import subprocess,time,json
F=['교안.pdf','강의 폴더 #1/lesson.json','md 강의/a.md','초안 하나/draft.json']
for gap in (0,.02,.1,.3,.6,1.2):
    W.launch([]); subprocess.run('taskkill /F /T /IM hossam-lecture-studio.exe',shell=True,capture_output=True); time.sleep(2); W._c=None
    ps=[]
    for f in F: ps.append(subprocess.Popen([W.EXE,os.path.join(W.D,f).replace('/','\\')])); time.sleep(gap)
    time.sleep(9); W._c=None
    try: t=W.js("JSON.stringify(window.hvShell?.tabs().map(t=>t.name))")
    except Exception as e: t=repr(e)
    main=[w[:2] for w in W.wins() if w[2] in [p.pid for p in ps]]; n=len(json.loads(t)) if t and t[0]=='[' else 0
    print('통과' if n==4 and len([p for p in ps if p.poll() is None])==1 else '에러',141,'간격',gap,t,'남은 앱',[p.poll() for p in ps],main,flush=True)
subprocess.run('taskkill /F /T /IM hossam-lecture-studio.exe',shell=True,capture_output=True)
