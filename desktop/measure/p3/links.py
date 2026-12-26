from follow import *
import threading
SECS.clear()
D=os.path.join(F,'l'); os.makedirs(D+'/lec'); g=lambda n: os.path.join(D,n)
JS='''<script>const own=()=>{let w=window;try{while(w.parent.document)w=w.parent}catch{}return w};const find=(w,id)=>{const e=w.document.getElementById(id);if(e)return e;for(let i=0;i<w.length;i++){const x=find(w[i],id);if(x)return x}};
if(own()===window)addEventListener('message',e=>{if(!e.data?.act)return;const t=find(window,e.data.id);t.dispatchEvent(new (t.ownerDocument.defaultView.MouseEvent)(e.data.act,{bubbles:true,cancelable:true,clientX:30,clientY:40}))});
addEventListener('load',()=>own().parent.postMessage({loaded:location.pathname.split('/').pop(),frame:window===own()?'':window.name},'*'))</script>'''
def page(n,body,head=''): open(g(n),'w',encoding='utf-8').write('<!doctype html><html><head><meta charset=utf-8>'+head+JS+'</head><body>'+body+'</body></html>')
WEB='https://nowhere.invalid/'
page('c.html','<p>여기는 씨 쪽</p>')
page('base.html','<a id=o href="c.html">옆</a> <a id=w href="%s">웹</a>'%WEB,'<base target="_blank">')
page('area.html','<img width=99 height=99 usemap="#m"><map name=m><area id=o shape=rect coords="0,0,50,50" href="c.html" target="_blank"><area id=w shape=rect coords="50,0,99,50" href="%s" target="_blank"></map>'%WEB)
page('svg.html','<svg width=300 height=99 xmlns:xlink="http://www.w3.org/1999/xlink"><a id=w xlink:href="%s"><text y=20>웹</text></a><a id=o href="c.html" target="_blank"><text y=60>옆</text></a></svg>'%WEB)
page('toc.html','<p>차례 글 <a id=o href="c.html" target="_TOP">맨 위</a> <a id=m href="c.html" target="main">본문에</a> <b id=x>빈 곳</b></p>'); page('body.html','<p>본문 글 apple</p>')
open(g('set.html'),'w',encoding='utf-8').write('<!doctype html><html><head><meta charset=utf-8>'+JS+'</head><frameset cols="200,*"><frame name=toc src="toc.html"><frame name=main src="body.html"></frameset></html>')
page('src.html','<p>겉</p><iframe width=400 height=200 srcdoc="<p>속 글 <a id=w href=\'%s\'>웹</a> <a id=o href=\'c.html\' target=\'_blank\'>옆</a> <a id=t href=\'c.html\' target=\'_top\'>위</a> <b id=x>빈</b></p>"></iframe>'%WEB)
def watch(): A.js("{const w=v();if(!w.__got){w.__got=[];w.addEventListener('message',e=>{const s=e.data;if(s?.loaded)w.__got.push(['열림',s.loaded,s.frame]);if(s?.kind==='link')w.__got.push(['웹',s.href]);if(s?.kind==='menu')w.__got.push(['메뉴',Math.round(s.x),Math.round(s.y)])})}w.__got.length=0;return 1}")
def act(id,what='click'): watch(); A.js("{$('#doc').contentWindow.postMessage({act:%s,id:%s},'*');return 1}"%(json.dumps(what),json.dumps(id))); time.sleep(1); return A.js("v().__got")
def at(n): A.start(g(n)); A.shown(n); time.sleep(1)
@section
def link():
    for n in ('base','area','svg','src'):
        at(n+'.html'); r=act('w'); ok(6,r==[['웹',WEB]],n+': 웹 링크는 브라우저로',r); A.kill(); at(n+'.html'); r=act('o'); ok(6,['열림','c.html'] in [x[:2] for x in r],n+': 옆 문서 링크',r); A.kill()
    at('src.html'); r=act('t'); ok(6,r==[['열림','c.html','']],'srcdoc: _top은 문서 자리에',r); A.kill()
    at('set.html'); r=act('m'); ok(6,r==[['열림','c.html','main']],'틀 이름을 적은 링크는 그대로',r); r=act('o'); ok(6,r==[['열림','c.html','']],'_TOP은 문서 자리에',r); A.kill()
@section
def frames():
    at('set.html'); ask=on(); r=ask('viewer_read'); ok(8,'차례 글' in r[2] and '본문 글' in r[2],'frameset의 글 읽기',r); r=ask('viewer_now'); ok(8,'본문 글' in r[2],'frameset의 보이는 글',r)
    r=act('x','contextmenu'); p=A.js("!!$('.hv-pop:popover-open, [data-panel]:not([hidden]), .hv-panel:not([hidden])')||[...$$('*')].filter(e=>e.matches(':popover-open')).map(e=>e.className+'#'+e.id)"); ok(8,r==[['메뉴',30,40]],'틀 안 오른쪽 클릭',[r,p])
    A.drop(g('c.html'),g('set.html'),f('b.pdf')); A.kill(); A.start(g('set.html'),f('b.pdf')); A.shown('b.pdf'); r=ask('viewer_read',{'tab':1}); ok(8,'차례 글' in r[2] and '본문 글' in r[2],'잠든 frameset의 첫 읽기',r); A.kill(); at('src.html'); r=ask('viewer_read'); ok(8,'겉' in r[2] and '속 글' in r[2],'srcdoc 틀의 글',r); r=act('x','contextmenu'); ok(8,len(r)==1 and r[0][0]=='메뉴','srcdoc 안 오른쪽 클릭',r)
@section
def slow(): # a server that never answers
    port=[0]
    def serve(): # hangs what asks for 6 seconds from the first, then is gone
        s=socket.socket(); s.bind(('127.0.0.1',0)); s.listen(20); held=[]; s.settimeout(60)
        def go():
            try:
                held.append(s.accept()[0]); end=time.time()+6
                while time.time()<end:
                    s.settimeout(max(.05,end-time.time())); held.append(s.accept()[0])
            except OSError: pass
            s.close(); [c.close() for c in held]
        threading.Thread(target=go,daemon=True).start(); return '<script src="https://127.0.0.1:%d/x.js"></script>'%s.getsockname()[1]
    two=lambda: (page('slow.html','<p>이미 보이는 글</p>'+serve()+'<p>늦은 글</p>'),page('head.html','<p>머리 뒤의 글</p>',serve()))
    two()
    A.start(f('b.pdf')); A.shown('b.pdf'); ask=on(); A.kill()
    A.start(g('slow.html'),f('b.pdf')); A.shown('b.pdf'); r=ask('viewer_read',{'tab':1}); ok(2,not r[1] and '이미 보이는 글' in r[2] and r[0]<3,'잠든 html의 첫 읽기(느린 스크립트)',r); r=ask('viewer_read',{'tab':1}); ok(2,not r[1] and '이미 보이는 글' in r[2],'다시 읽기',r); time.sleep(8); r=ask('viewer_read',{'tab':1}); ok(2,'늦은 글' in r[2] and r[0]<.5,'다 온 뒤',r); A.kill()
    two(); A.start(g('slow.html')); time.sleep(1); r=ask('viewer_now'); ok(2,not r[1] and '이미 보이는 글' in r[2],'보이는 html의 지금 화면',r); A.kill()
    A.start(g('head.html')); time.sleep(1); r=ask('viewer_read'); ok(2,r[1] and '열리는 중' in r[2],'글이 아직 없으면 여는 중이라고 답함',r); time.sleep(8); r=ask('viewer_read'); ok(2,'머리 뒤의 글' in r[2],'다 온 뒤',r)
@section
def lesson():
    d=g('lec'); subprocess.run(['unzip','-qo','/tmp/p3/l.zip','-d',d]); j=json.load(open(d+'/lesson.json')); log(j)
    dr=g('dr'); shutil.copytree(os.path.expanduser('~/orca/lecture-check/PC판-시험판7/연습-강의'),dr)
    A.start(f('b.pdf')); A.shown('b.pdf'); ask=on(); log(A.js("{const t=window.__TAURI_INTERNALS__;return [Object.getOwnPropertyDescriptor(window,'__TAURI_INTERNALS__')?.writable,JSON.stringify(Object.getOwnPropertyDescriptor(t,'invoke'))]}"))
    # the page of each tab made from now on reads the lecture's files late
    log(A.js("{window.__c=[];const send=XMLHttpRequest.prototype.send,was=window.fetch;window.fetch=async(u,...a)=>{if(/lesson_|draft_/.test(String(u.url??u))){window.__c.push(String(u.url??u).split('/').pop());await sleep(window.__slow)}return was(u,...a)};window.__slow=1500;return 1}"))
    for n,p in (('강의',f('l.lecture')),('초안',os.path.join(dr,'draft.json'))):
        A.second(p); r=None; seen=[]
        t=time.time(); bad=[]
        while time.time()-t<25:
            r=ask('viewer_read'); n_=ask('viewer_now'); x='여는 중' if r[1] and '열리는 중' in r[2] else r[2] if r[1] else ('글 %d자'%len(json.loads(r[2])['text'])); seen.append(x) if not seen or seen[-1]!=x else None
            if not r[1] and json.loads(r[2])['text'] and json.loads(r[2])['path'].endswith(os.path.basename(p)): break
            time.sleep(.2)
        ok(4,'여는 중' in seen and '글 0자' not in seen and not r[1],n+': 여는 동안과 연 뒤의 답',[seen,round(time.time()-t,1),A.js("window.__c")])
        if n=='강의': ok(4,not n_[1] or '열리는' in n_[2],'지금 화면',n_)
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
