from links import *
import base64
SECS.clear()
open(g('x.md'),'w').write('# 옆 문서\n\n글 apple\n'); open(g('x.py'),'w').write('print("파이썬 본문")\n'); shutil.copy(f('a.pdf'),g('x.pdf')); shutil.copy(f('n.ipynb'),g('x.ipynb')); open(g('c.txt'),'w').write('plain text\n'); open(g('x.docx'),'w').write('PK'); open(g('d.csv'),'w',encoding='utf-8').write('이름,값\n')
for n in ('1.2절','빈'): os.makedirs(g(n))
os.makedirs(g('in')); shutil.copy(f('b.pdf'),g('밖.pdf'))
open(g('big.pdf'),'wb').write(b'%PDF-1.4\n1 0 obj<</Type/Catalog>>endobj\n'+b'% AbCdEfGh\n'*18000+b'trailer<</Root 1 0 R>>\n%%EOF')
FR='width=400 height=150'
page('e1.html','<p>본문 글 apple</p>'+''.join('<iframe %s src="%s"></iframe>'%(FR,s) for s in ('','#','javascript:void(0)')))
page('e1b.html','<iframe %s src=""></iframe><iframe %s src="x.pdf"></iframe>'%(FR,FR))
page('e2.html','<p id=r>받은 것</p><iframe id=i %s></iframe><script>addEventListener("message",e=>{if(e.data?.act)return;r.textContent+=" ["+(typeof e.data==="object"?JSON.stringify(e.data).slice(0,40):e.data)+"]"});i.srcdoc="<p>속</p><script>parent.postMessage(1+2,\'*\');addEventListener(\'message\',e=>parent.postMessage(\'되받음 \'+e.data.n,\'*\'))<\\/script>";i.onload=()=>i.contentWindow.postMessage({n:7},"*")</script>'%FR)
page('편집기.html','<p id=e3>쓰는 곳</p><script>document.designMode="on"</script>')
page('e3.html','<p id=plain>보통 글</p><iframe %s srcdoc="<p id=e1>쓰는 곳 <a id=lk href=\'%s\'>웹</a></p><script>document.designMode=\'on\'</script>"></iframe><iframe %s src="편집기.html"></iframe><div id=host></div><script>host.attachShadow({mode:"open"}).innerHTML="<input>"</script>'%(FR,WEB,FR))
page('e4.html','<p>본문 글 apple</p><iframe %s src="big.pdf"></iframe><iframe %s src="c.txt"></iframe>'%(FR,FR))
page('e5.html','<p>본문 글 apple</p><a id=a href="x.py" download>받기</a> <a id=b href="x.py" target="_blank" download="y.py">받기</a>','<base target="_blank">')
page('e6.html','<p>본문 글 apple</p><iframe %s name="body" src="c.html"></iframe><div style="height:3000px">긴 글</div>'%FR)
page('in/e7.html','<p>본문 글 apple</p>'+''.join('<a id=%s href="%s">x</a> '%x for x in (('out1','..%2F밖.pdf'),('out2','../밖.pdf'),('out3','%2e%2e%2f밖.pdf'))))
page('e7.html','<p>본문 글 apple</p>'+''.join('<a id=%s href="%s" %s>x</a> '%x for x in (('pdf','x.pdf',''),('pdfb','x.pdf','target=_blank'),('md','x.md',''),('nb','x.ipynb',''),('py','x.docx',''),('no','없음.pdf',''),('txt','c.txt',''),('html','c.html',''),('hash','#z',''))))
page('1.2절/index.html','<p>절의 쪽 글</p>')
page('e8.html','<p>본문 글 apple</p><iframe %s src="x.py"></iframe><iframe %s src="d.csv"></iframe><p id=r></p><div id=sh></div><a id=dir href="1.2절/">절</a> <a id=dirb href="1.2절/" target=_blank>절</a> <a id=bare href="빈/">빈</a> <a id=csv href="d.csv">csv</a><script>addEventListener("message",e=>{if(e.data&&!e.data.act&&!e.data.loaded)r.textContent+="["+JSON.stringify(e.data)+"]"});postMessage({hv:42,volt:1});postMessage({hv:"kV"});sh.attachShadow({mode:"open"}).innerHTML="<a href=\\"x.pdf\\">pdf</a>";addEventListener("message",e=>{if(e.data?.shadow)sh.shadowRoot.querySelector("a").dispatchEvent(new MouseEvent(e.data.shadow,{bubbles:true,cancelable:true,composed:true,clientX:9,clientY:9}))})</script>'%(FR,FR))
def watch2(): A.js("{const w=v();if(!w.__m){w.__m=[];w.addEventListener('message',e=>{if(e.data?.hv===true||e.data?.loaded)w.__m.push(e.data)})}w.__m.length=0;return 1}")
def do(js): # in the page, by an act that runs there
    watch2(); return js
def doc(n): A.start(g(n)); A.shown(os.path.basename(n)); time.sleep(1); return ask_ if ask_ else first()
ask_=None
def first():
    global ask_; ask_=on(); return ask_
def click(id): watch2(); A.js("{$('#doc').contentWindow.postMessage({act:'click',id:%s},'*');return 1}"%json.dumps(id)); time.sleep(1.3)
def said(k): return [x for x in A.js("v().__m") if x.get('kind')==k]
toast=lambda: A.js("[$('#toast')?.hidden,$('#toast')?.textContent]")
opened=lambda: (lambda p: open(p).read() if os.path.exists(p) else '')(A.env.get('P3_OPENED','-'))
def picture():
    q=urllib.request.Request('http://127.0.0.1:47615/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':'viewer_picture','arguments':{}}}).encode(),{'Authorization':'Bearer '+A.js("app()")['mcpKey'],'Content-Type':'application/json','Accept':'application/json, text/event-stream'})
    j=json.loads(urllib.request.urlopen(q,timeout=30).read())['result']
    for c in j['content']:
        if c['type']=='image': open(OUT+'/pic-'+os.path.basename(APP)+'.png','wb').write(base64.b64decode(c['data']))
        else: log(c['text'][:200])
    log(str(j)[:300])
@section
def one():
    ask=doc('e1.html'); r=ask('viewer_read'); r2=ask('viewer_read'); ok(1,r2[0]<.6 and 'apple' in r2[2],'빈 틀이 있는 문서의 읽기 시간',[r[0],r2[0],r2[2][-80:]]); A.kill()
    ask=doc('e1b.html'); r=ask('viewer_read'); r2=ask('viewer_read'); n=ask('viewer_now'); ok(1,not r[1] and not r2[1] and not n[1],'글이 없고 빈 틀과 PDF 틀뿐인 문서',[r,r2,n])
@section
def two():
    ask=doc('e2.html'); r=ask('viewer_read'); r=ask('viewer_read'); ok(2,'object' not in r[2] and 'hv' not in r[2] and '[3]' in r[2],'문서의 처리기에 앱의 메시지가 섞이지 않음',r[2]); ok(2,'되받음 7' in r[2],'문서와 틀이 스스로 주고받는 메시지',r[2])
KEY='''{const w=$('#doc').contentWindow;w.postMessage({act:'x',id:'plain'},'*');return 1}'''
@section
def three():
    page('k.html',open(g('e3.html'),encoding='utf-8').read().split('<body>')[1].split('</body>')[0]+'<script>addEventListener("message",e=>{const k=e.data?.keys;if(!k)return;const t=k==="host"?host.shadowRoot.querySelector("input"):find(window,k);const W=t.ownerDocument.defaultView;for(const c of e.data.text)t.dispatchEvent(new W.KeyboardEvent("keydown",{key:c,code:"Key"+c.toUpperCase(),bubbles:true,cancelable:true,composed:true}));t.dispatchEvent(new W.MouseEvent("contextmenu",{bubbles:true,cancelable:true,composed:true,clientX:9,clientY:9}))})</script>')
    doc('k.html'); 
    def type_(id,text): watch2(); A.js("{$('#doc').contentWindow.postMessage({keys:%s,text:%s},'*');return 1}"%(json.dumps(id),json.dumps(text))); time.sleep(.8); return [x['key'] for x in said('key')],len(said('menu'))
    lines=lambda: A.js("$$('.hv-ink path').length")
    A.js("{$('#strip [data-tool]')?.click();return 1}"); A.key('KeyP','p')
    for y in (.2,.4,.6): A.stroke(.1,y,.4,y)
    n=lines(); ok(3,n>=3,'판서 3줄',n)
    for id,what in (('e1','srcdoc designMode'),('e3','src designMode'),('host','shadow DOM의 입력 칸')):
        r=type_(id,'webclass'); ok(3,r==([],0) and lines()==n,what+'에 친 글쇠와 오른쪽 클릭이 새지 않음',[r,lines()])
    b=opened(); click('lk'); ok(3,not said('link') and opened()==b,'편집기 안 링크는 브라우저로 넘기지 않음',said('link'))
    r=type_('plain','c'); ok(3,r==(['c'],1) and lines()==0,'보통 글에서는 판서 글쇠 c가 판서를 지움',[r,lines()])
@section
def four():
    ask=doc('e4.html'); time.sleep(1); r=ask('viewer_read'); log(len(r[2]),r[2][-300:]); n=ask('viewer_now'); ok(4,'apple' in r[2] and 'plain text' in r[2] and len(r[2])<600 and 'AbCdEf' not in n[2],'PDF 틀의 날 바이트가 섞이지 않고 글 파일 틀은 읽힘',[len(r[2]),len(n[2]),r[2][-200:]])
@section
def five():
    ask=doc('e5.html')
    for i in 'ab': click(i); r=ask('viewer_read'); ok(5,'본문 글' in r[2],'download 링크 '+i+'를 눌러도 문서 그대로',[r,A.tabs()])
@section
def six():
    ask=doc('e6.html'); r=ask('viewer_read'); ok(6,not r[1] and '본문 글' in r[2],'이름이 body인 틀이 있는 문서의 읽기',r); watch2(); A.js("{v().setTimeout(\"document.getElementById('doc').contentWindow.postMessage({hv:'wheel',x:0,y:300},'*')\");return 1}"); time.sleep(1); s=said('scroll'); ok(6,s and s[-1]['y']==300,'스크롤 알림',s)
@section
def seven():
    ask=doc('e7.html'); me='e7.html'; back=lambda: A.js("{S.show?.(S.tabs()[0].id);return 1}")
    for id,name in (('pdf','x.pdf'),('md','x.md'),('nb','x.ipynb')):
        click(id); time.sleep(1.5); t=A.tabs(); ok(7,'*'+name in t and me in t,id+' 링크는 새 탭',t); A.kill(); doc('e7.html')
    for id,why in (('py','이 앱에서 여는 형식이 아닙니다'),('no','파일이 없습니다')):
        time.sleep(1); click(id); t=toast(); ok(7,t==[False,'링크를 열지 못했습니다. '+why],id+' 링크의 알림',t); r=ask('viewer_read'); ok(7,'본문 글' in r[2] and A.tabs()==['*'+me],id+' 링크를 눌러도 문서 그대로',[r[2][-90:],A.tabs()])
    click('hash'); ok(7,'본문 글' in ask('viewer_read')[2],'#자리')
    click('txt'); r=ask('viewer_read'); ok(7,'답하지' in r[2] and A.tabs()==['*'+me],'글 파일은 그 자리에(다리가 없는 글이라 AI에는 답이 없음, 전과 같음)',r); A.kill()
    doc('e7.html'); click('html'); ok(7,'씨 쪽' in ask('viewer_read')[2],'옆 html은 그 자리에'); A.kill()
@section
def scroll(): # a window out of sight gets no scroll event of its own: the page says it
    b='<p>본문 글</p><iframe %s name="%s" src="c.html"></iframe><div style="height:3000px">긴 글</div><script>addEventListener("message",e=>{if(e.data?.to){scrollTo(0,e.data.to);dispatchEvent(new Event("scroll"))}})</script>'
    for n in ('body','other'):
        page('s_%s.html'%n,b%(FR,n)); A.start(g('s_%s.html'%n)); A.shown('s_%s.html'%n); time.sleep(1); watch2(); A.js("{$('#doc').contentWindow.postMessage({to:300},'*');return 1}"); time.sleep(.8); x=said('scroll'); ok(6,x and x[-1]['y']==300,'스크롤 알림, 틀 이름 '+n,x); A.kill()
@section
def built(): # a built deck turns its slides, and its files that do not show go to the app
    dk=os.path.join(F,'deck'); shutil.copytree(os.path.join(HERE,'more','deck'),dk); shutil.copy(f('a.pdf'),dk+'/x.pdf'); i=os.path.join(dk,'index.html'); h=open(i,encoding='utf-8').read(); open(i,'w',encoding='utf-8').write(h.replace('</body>','<a id=dl href="x.pdf" target="_blank">x</a>'+JS+'</body>'))
    A.start(i); A.shown('index.html'); time.sleep(2); sl=lambda: A.js("d().body.dataset.slide"); a=sl()
    turn=lambda k: (A.key(k),time.sleep(1.2),sl())[2]
    r=[a,turn('ArrowRight'),turn('ArrowRight'),turn('ArrowLeft')]; ok(0,r==['1','2','3','2'] or len(set(r))>1 and r[0]!=r[1],'빌드한 덱의 쪽 넘김',r)
    click('dl'); time.sleep(1); ok(7,'*x.pdf' in A.tabs(),'덱의 PDF 링크는 새 탭',A.tabs())
@section
def eight():
    ask=doc('e8.html'); r=ask('viewer_read'); ok(3,'파이썬 본문' in r[2] and '이름,값' in r[2],'틀에 넣은 py와 csv를 AI가 읽음',r[2][-250:]); ok(4,'volt' in r[2] and 'kV' in r[2] and '"id"' not in r[2],'문서가 스스로 쓰는 hv 메시지',r[2][-200:])
    click('bare'); t=toast(); ok(6,t==[False,'링크를 열지 못했습니다. 파일이 없습니다'] and '본문 글' in ask('viewer_read')[2],'쪽이 없는 폴더는 문서를 그대로 두고 알림',t)
    click('dir'); r=ask('viewer_read'); ok(6,'절의 쪽 글' in r[2],'폴더 링크는 그 index.html',r[2][-80:]); A.kill()
    doc('e8.html'); click('dirb'); r=ask('viewer_read'); ok(6,'절의 쪽 글' in r[2],'새 창으로 적은 폴더 링크',r[2][-80:]); A.kill()
    doc('e8.html'); click('csv'); r=ask('viewer_read'); t=toast(); ok(2,'답하지' in r[2] and t[0] and A.tabs()==['*e8.html'],'csv 링크는 그 자리에 글로(알림 없음)',[r,t]); WIN and shot('csv'); q=picture(); A.kill()
    doc('e8.html'); watch2(); sh=lambda k: (A.js("{$('#doc').contentWindow.postMessage({shadow:%s},'*');return 1}"%json.dumps(k)),time.sleep(1.5)); sh('contextmenu'); ok(5,not said('menu'),'shadow DOM 안 링크의 오른쪽 클릭은 웹뷰 메뉴',said('menu')); sh('click'); ok(5,'*x.pdf' in A.tabs(),'shadow DOM 안의 링크',A.tabs())
@section
def raw(): # what a link to each kind does to the document's frame
    ask=doc('e7.html'); A.kill()
    for id in ('pdf','pdfb','py'):
        doc('e7.html'); click(id); time.sleep(.5); r=ask('viewer_read'); log(id,A.tabs(),r[0],r[2][-90:]); A.kill()
    page('e5b.html','<p>본문 글 apple</p><a id=a href="c.txt" download>받기</a>','<base target="_blank">'); doc('e5b.html'); click('a'); r=ask('viewer_read'); ok(5,'본문 글' in r[2],'보이는 형식의 download 링크를 눌러도 문서 그대로',r)
@section
def out():
    ask=doc('in/e7.html')
    for i in ('out1','out2','out3'): time.sleep(1); click(i); t=A.tabs(); ok(7,t==['*e7.html'] and '본문 글' in ask('viewer_read')[2],i+' 폴더 밖 파일은 열리지 않음',[t,toast()])
    # posted by the page's own script with no press, and many for one
    A.kill(); page('p.html','<p>본문 글</p><script>setTimeout(()=>{for(let i=0;i<5;i++)parent.postMessage({hv:true,kind:"file",href:new URL(["x.pdf","x.md","x.ipynb"][i%3],location.href).href},"*")},3500)</script>'); A.start(g('p.html')); time.sleep(5); t=A.tabs(); ok(7,len(t)<=2,'스크립트가 보낸 여러 개는 많아야 하나',t); log('활성화',A.js("v().navigator.userActivation?.isActive"))
@section
def off_():
    ask=doc('e7.html'); A.settings('창과 탭'); A.js("row('탭 사용').querySelector('.tog').click()"); time.sleep(.7); A.unsettle(); click('pdf'); time.sleep(2); t=A.tabs(); ok(7,t==['*x.pdf'],'탭을 끈 때는 그 자리에서 엶',t)
@section
def pic():
    page('pf.html','<p>본문</p><iframe width=700 height=500 src="x.pdf"></iframe>'); ask=doc('pf.html'); time.sleep(2); WIN and shot('pdf-frame')
    picture()
APP=sys.argv[1]
if __name__=='__main__':
    which=[x for x in sys.argv[2:] if x!='x'] or [s.__name__ for s in SECS]
    for s in SECS:
        if s.__name__ not in which: continue
        log('########',s.__name__)
        try: s()
        except Exception: log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__)); WIN and shot('stop-'+s.__name__)
        try: A.kill()
        except Exception: pass
    WIN and shot('html7-end')
    log('확인',len(RES),'에러',len([r for r in RES if not r[1]])); shutil.rmtree(W,ignore_errors=True)
