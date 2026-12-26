# python run.py <앱 실행 파일> <부분...>  : 시험용 홈과 자료를 새로 만들고 부분마다 앱을 켜서 봄
import sys,os,shutil,importlib,traceback,stat
from lib import *
import make
EXE=os.path.abspath(sys.argv[1]); BASE=os.environ.get('P2_BASE') or ('C:\\p2' if WIN else '/private/tmp/p2/run')
def ready(name):
    top=os.path.join(BASE,name); shutil.rmtree(top,ignore_errors=True); os.makedirs(top)
    fx=make.make(os.path.join(top,'자료')); env={}
    if WIN and os.environ.get('P2_TEST'): env['HV_TEST_KEPT']=os.path.join(top,'kept'); os.makedirs(env['HV_TEST_KEPT']); env['HV_TEST_DOCUMENTS']=os.path.join(top,'docs')
    if WIN: home=None; data=os.path.join(os.path.dirname(EXE),'data'); down=os.path.join(os.environ['USERPROFILE'],'Downloads')
    else:
        home=os.path.join(top,'home'); data=os.path.join(home,'Library/Application Support/kr.hossam.lecturestudio.p2'); down=os.path.join(home,'Downloads'); os.makedirs(down); os.symlink(os.path.expanduser('~/Library/Fonts'),os.path.join(home,'Library/Fonts')) if os.makedirs(os.path.join(home,'Library'),exist_ok=True) is None else 0
        shim=os.path.join(top,'shim'); os.makedirs(shim); p=os.path.join(shim,'open')
        open(p,'w').write(f'#!/bin/sh\nprintf "%s\\n" "$*" >> "{top}/opened.txt"\nfor a in "$@"; do case "$a" in *.command) cp "$a" "{top}/last.command";; esac; done\n'); os.chmod(p,0o755)
        env['PATH']=shim+':'+os.environ['PATH']; env['HV_TEST_KEPT']=os.path.join(top,'kept'); os.makedirs(env['HV_TEST_KEPT']); env['HV_TEST_DOCUMENTS']=os.path.join(top,'docs')
    for k in ('CODEX_HOME','CLAUDE_CONFIG_DIR','COPILOT_HOME'): os.environ.pop(k,None)
    a=App(EXE,data,env,home); a.top=top; a.fx=fx; a.down=down
    a.f=lambda *n: os.path.join(fx,*n)
    a.opened=lambda: open(os.path.join(top,'opened.txt'),encoding='utf-8').read().splitlines() if os.path.exists(os.path.join(top,'opened.txt')) else []
    a.fresh=lambda: shutil.rmtree(data,ignore_errors=True)
    return a
if __name__=='__main__':
    if not WIN:
        import fcntl; L=open('/tmp/p2/lock','w'); fcntl.flock(L,fcntl.LOCK_EX)
    for part in sys.argv[2:]:
        mod,_,fn=part.partition(':'); fn=fn.split(',') if fn else None; m=importlib.import_module(mod); a=ready(part.replace(':','-').replace(',','-'))
        for n,f in [(n,f) for n,f in vars(m).items() if n.startswith('t_') and (not fn or n[2:] in fn)]:
            log('######',mod,n,(f.__doc__ or ''))
            try: f(a)
            except Exception as e:
                ok('?',f'{mod}.{n} 이 끝까지 돌지 못함',False,traceback.format_exc()[-900:])
                try: a.snap(os.path.join(HERE,f'shot-{mod}-{n}.png'))
                except Exception: pass
        try: a.stop()
        except Exception as e: log('끄기',repr(e))
        e=os.path.join(a.evald,'stderr.txt'); t=open(e,encoding='utf-8',errors='replace').read() if os.path.exists(e) else ''
        if t.strip(): log('앱이 적은 말:\n'+t[-3000:])
        died=os.path.join(a.data,'errors.log')
        if os.path.exists(died): log('errors.log:\n'+open(died,encoding='utf-8',errors='replace').read()[-3000:])
    summary(' '.join(sys.argv[2:]))
