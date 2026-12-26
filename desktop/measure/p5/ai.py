# AI 도구: 맥 앱을 켜 두고 HTTP로 부름
import sys; sys.stdout.reconfigure(encoding='utf-8',errors='replace')
import subprocess,os,json,time,urllib.request,threading
H=os.path.dirname(os.path.abspath(__file__)); D=H+'/자료/'
p=subprocess.Popen([sys.executable,H+'/'+os.environ.get('RUN','mac.py'),'기다림.js','56'],stdout=open(H+'/ai-out.txt','w'))
def rpc(m,pa={}):
    r=urllib.request.Request('http://127.0.0.1:18777/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':m,'params':pa}).encode(),{'Authorization':'Bearer p5','Content-Type':'application/json'})
    return json.load(urllib.request.urlopen(r,timeout=40))['result']
def call(n,**a):
    r=rpc('tools/call',{'name':n,'arguments':a}); t=r['content'][-1].get('text',''); return (not r.get('isError'),t)
def ok(n,what,yes,*more): print('통과' if yes else '에러',n,what,*[str(m)[:260].replace('\n',' ') for m in more],flush=True)
for _ in range(150):
    try: rpc('ping'); break
    except Exception: time.sleep(.3)
time.sleep(2); L=D+'강의 폴더 #1/lesson.json'
o,t=call('lesson_check',path=L); ok(247,'lesson_check',o and json.loads(t)['ok'],t)
o,t=call('lesson_check',path=D+'틀린 강의/lesson.json'); ok(247,'lesson_check 틀린 강의',o and not json.loads(t)['ok'],t)
o,t=call('lesson_play',path=L,scene='s2'); ok(247,'lesson_play',o and json.loads(t)['scene']=='s2',t)
o,t=call('lesson_status'); ok(247,'lesson_status',o,t)
o,t=call('lesson_stop'); ok(247,'lesson_stop',o,t)
o,t=call('lesson_play',path=L,scene='없음'); ok(247,'없는 장면이면 까닭',not o,t)
o,t=call('lesson_make',path=L); ok(247,'lesson_make',o,t)
for _ in range(60):
    time.sleep(.5); s=json.loads(call('lesson_status')[1])
    if s['state']!='making': break
ok(247,'만든 영상',s['state']=='done',s)
base=s['video'].rsplit('.',1)[0] if s.get('video') else ''
base=base.replace('~',H+'/home') if os.name!='nt' else os.path.expanduser(base)
for e in ('.srt','-chapters.txt','.chapters.txt','.youtube.txt'):
    if os.path.exists(base+e): print('   ',e,open(base+e,encoding='utf-8').read()[:160].replace('\n',' / '))
print('   ',sorted(os.listdir(os.path.dirname(base))) if base else '')
o,t=call('lesson_check',path=L); ok(247,'lesson_check의 video',o and json.loads(t).get('video'),json.loads(t).get('video'))
B=D+'초안 하나/draft.json'
for n in ('draft_check','draft_status','draft_open'): o,t=call(n,path=B); ok(263,n,o,t)
o,t=call('draft_make',path=B); ok(263,'승인 전 draft_make 거절',not o,t)
o,t=call('draft_guide'); ok(263,'draft_guide',o and len(t)>500,len(t))
for a in ({'path':D+'없음/lesson.json'},{'path':D+'깨진 강의/lesson.json'}): o,t=call('lesson_check',**a); ok(247,'읽지 못하는 파일의 까닭',(not o) or not json.loads(t)['ok'],t)
p.terminate(); os.name=='nt' or subprocess.run(['pkill','-f','p5/자료|target/debug/hossam-lecture-studio$'])
