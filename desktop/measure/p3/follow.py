from tabs import *
SECS.clear()
def mcp(k):
    def ask(name,args={}):
        q=urllib.request.Request('http://127.0.0.1:47615/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':name,'arguments':args}}).encode(),{'Authorization':'Bearer '+k,'Content-Type':'application/json','Accept':'application/json, text/event-stream'}); t=time.time(); r=urllib.request.urlopen(q,timeout=30).read().decode()
        j=json.loads(r)['result']; return round(time.time()-t,1),bool(j.get('isError')),j['content'][0]['text']
    return ask
def on():
    A.settings('창과 탭'); A.js("row('AI 연결(MCP)').querySelector('.tog').click()"); time.sleep(1.5); A.unsettle(); return mcp(A.js("app()")['mcpKey'])
@section
def reads(): # 1, 3
    late=f('late.html'); open(late,'w',encoding='utf-8').write('<!doctype html><meta charset=utf-8><title>늦음</title><div id=app></div><script>setTimeout(()=>document.getElementById("app").textContent="늦게 온 글 apple",900)</script>')
    pics=f('pics.html'); open(pics,'w',encoding='utf-8').write('<!doctype html><meta charset=utf-8><title>그림</title><svg width=300 height=300><rect width=300 height=300 /></svg>')
    dk=os.path.join(F,'deck'); shutil.copytree(os.path.join(HERE,'more','deck'),dk); shutil.copy(os.path.join(HERE,'more','lock.pdf'),f('lock.pdf')); open(f('bad.pdf'),'wb').write(b'not a pdf at all'*50)
    A.start(f('b.pdf')); A.shown('b.pdf'); ask=on()
    A.drop(late,os.path.join(dk,'index.html'),pics,f('lock.pdf'),f('bad.pdf'),f('c.pdf')); A.shown('c.pdf'); t0=A.tabs(); log(t0)
    r=ask('viewer_read',{'tab':2}); ok(1,not r[1] and '늦게 온 글' in r[2],'늦게 글을 그리는 html의 첫 읽기',r)
    r=ask('viewer_read',{'tab':3}); ok(1,not r[1] and '첫 쪽 apple' in r[2],'빌드한 덱의 첫 읽기',r)
    r=ask('viewer_read',{'tab':4}); r2=ask('viewer_read',{'tab':4}); ok(1,not r[1] and r[0]<3.5 and r2[0]<.5,'그림뿐인 html은 한 번만 기다림',[r,r2])
    r=ask('viewer_read',{'tab':5}); ok(3,r[1] and '암호' in r[2] and r[0]<3,'암호 PDF는 까닭을 알림',r)
    r=ask('viewer_read',{'tab':6}); ok(3,r[1] and '열지 못' in r[2] and r[0]<3,'깨진 PDF는 까닭을 알림',r)
    ok(3,A.tabs()==t0,'보이는 탭과 탭 목록은 그대로',A.tabs())
    A.js("S.show?S.show(S.tabs()[4].id):document.querySelector('#frames iframe.shown').contentDocument.querySelectorAll('#look-tabs [data-tab]')[4].click()"); time.sleep(1); p=A.js("$('.sheet[open]')?.textContent.replace(/\\s+/g,' ').slice(0,80)"); ok(3,p and '암호' in p,'그 탭에서 암호를 묻는 중',p)
    A.js("{const i=$('.sheet[open] input');i.value='abcd';i.dispatchEvent(new Event('input',{bubbles:true}));[...$$('.sheet[open] button')].find(b=>b.textContent.trim()==='열기').click();return 1}"); time.sleep(2); r=ask('viewer_read',{'tab':5}); ok(3,not r[1] and 'Page' in r[2],'암호를 넣은 뒤에는 읽힘',r)
@section
def again(): # 5
    A.start(f('a.pdf'),f('m1.md'),f('h1.html'),f('b.pdf')); A.shown('b.pdf'); t0=A.tabs(); tog=lambda: (A.settings('창과 탭'),A.js("row('탭 사용').querySelector('.tog').click()"),time.sleep(.7),A.js("app()").get('tabs'),A.unsettle())[3]
    s=tog(); ok(5,s is False and A.tabs()==t0,'탭 사용을 끔, 열린 탭은 그대로',[s,A.tabs()])
    A.js("{window.hvAnswer=()=>true;setTimeout(()=>location.reload(),50);return 1}"); time.sleep(3); A.ready(); A.shown('b.pdf'); time.sleep(1); ok(5,A.tabs()==t0,'탭을 끈 채 화면을 다시 읽음',[t0,A.tabs()])
    A.second(f('c.pdf')); A.shown('c.pdf'); ok(5,A.tabs()==t0[:3]+['*c.pdf'],'그 뒤에 여는 문서는 설정대로 자리를 바꿈',A.tabs())
    s=tog(); A.second(f('b.pdf')); A.shown('b.pdf'); ok(5,s is True and A.tabs()==t0[:3]+['c.pdf','*b.pdf'],'다시 켜면 새 탭으로 엶',[s,A.tabs()])
@section
def unread(): # 4
    A.start(f('a.pdf')); A.shown('a.pdf'); A.settings('창과 탭'); A.unsettle(); A.js("invoke('store_put',{name:'app',value:{id:'recentCount',value:15}})"); time.sleep(.5); A.kill()
    p=[os.path.join(d,'app.json') for d,_,n in os.walk(HOME) if 'app.json' in n][0]; keep=open(p,'rb').read(); four=[f(x) for x in ('a.pdf','m1.md','b.pdf')]
    os.chmod(p,0); A.start(*four); A.shown('b.pdf'); ok(4,A.tabs()==['a.pdf','m1.md','*b.pdf'],'설정을 읽을 수 없을 때 세 문서가 탭으로 열림',A.tabs()); A.second(f('c.pdf')); A.shown('c.pdf'); ok(4,len(names())==4,'그 뒤에 연 문서도 새 탭',A.tabs()); A.kill(); os.chmod(p,0o600); ok(4,open(p,'rb').read()==keep,'설정 파일은 그대로')
    open(p,'w').write('{{{ 깨짐'); A.start(*four); A.shown('b.pdf'); ok(4,A.tabs()==['a.pdf','m1.md','*b.pdf'],'설정 파일이 깨졌을 때도 탭으로 열림',A.tabs()); ok(4,[n for n in os.listdir(os.path.dirname(p)) if 'broken' in n],'깨진 파일은 따로 보관',os.listdir(os.path.dirname(p)))
if __name__=='__main__':
    which=sys.argv[2] if len(sys.argv)>2 else 'x'
    for s in SECS:
        if which not in ('x',s.__name__): continue
        log('########',s.__name__)
        try: s()
        except Exception: log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__))
        try: A.kill()
        except Exception: pass
    log('확인',len(RES),'에러',len([r for r in RES if not r[1]])); shutil.rmtree(W,ignore_errors=True)
