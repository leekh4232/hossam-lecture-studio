# the class kept as a lecture, and the broadcast
def docs(a): return ENV['HV_TEST_DOCUMENTS'] if not WIN else a.js(f"{INV}('plugin:path|resolve_directory',{{directory:6}})")
panelnow=lambda a: a.js("(p=>p&&p.checkVisibility()?p.innerText:null)(document.querySelector('.hv-class'))")
def classgo(a,more=''):
    a.menu('수업을 강의로 저장' if WIN else 'class'); ok=until(lambda: pick(a),15); time.sleep(1.5); t=a.js("document.querySelector('.hv-rec-pick')?.innerText"); log('수업 창',repr(t)); shot('class-ask')
    a.js("(document.querySelector('.hv-rec-pick [value=start]').click(),1)"); s=until(lambda: '수업 저장 중' in (panelnow(a) or ''),20); return ok and s,t
def stroke(a,deck=False,y=.5,mid=False):
    """a pen line as the pointer makes it"""
    sel="'.hv-ink'" if deck else "'#pages .page'"
    return a.js(f"(async()=>{{const d={FR},w={FW},n={'0' if deck else 'w.hvRead.where().page-1'},p=d.querySelectorAll({sel})[n],r=p.getBoundingClientRect(),W=r.width,H=r.height;const cap=w.Element.prototype.setPointerCapture;w.Element.prototype.setPointerCapture=()=>{{}};const Y=Math.max(40,Math.min(w.innerHeight-30,r.top+H*{y}));for(let i=0;i<=20;i++){{const x=r.left+W*(.3+.02*i),t=d.elementFromPoint(x,Y)||p;t.dispatchEvent(new w.PointerEvent(i==0?'pointerdown':i==20?'pointerup':'pointermove',{{bubbles:true,cancelable:true,pointerId:7,pointerType:'pen',isPrimary:true,button:i==0||i==20?0:-1,buttons:i==20?0:1,pressure:.5,clientX:x,clientY:Y+i%5}}));await new Promise(f=>setTimeout(f,20))}}w.Element.prototype.setPointerCapture=cap;return 1}})()")
def lesson(path):
    j=json.load(open(path,encoding='utf-8')); f=os.path.dirname(path); log('강의',json.dumps(j,ensure_ascii=False)[:1200]); log('파일',[(x,os.path.getsize(os.path.join(f,x))) for x in sorted(os.listdir(f)) if os.path.isfile(os.path.join(f,x))]); return j,f
def made(a,secs=40):
    said=a.dialog(secs); m=re.search(r'\n\n(.*?lesson\.json)',said or '') or re.search(r'([A-Za-z]:\\.*?lesson\.json|/.*?lesson\.json)',said or ''); return said,(m.group(1) if m else None)
def wavs(f): return [x for r,_,n in os.walk(f) for x in n if x.lower().endswith(('.wav','.m4a','.mp3'))]
def klass():
    a=start(DOC); keep(a); d=docs(a); log('문서 폴더',d); ok,t=classgo(a); check('179','PDF 수업 시작',ok,panelnow(a)); check('179','마이크 고르기 창',t and '마이크' in t and '학생' in t,t)
    time.sleep(2); w=a.js("document.querySelector('.hv-class u').style.width"); p=panelnow(a); check('180','판의 시간과 소리 크기',re.search(r'00:0[1-9]',p or '') and float((w or '0%')[:-1] or 0)>5,(p,w))
    a.js(f"({FW}.viewerMenu.tool('pen'),1)"); time.sleep(.5); stroke(a); time.sleep(1); a.js(f"({FW}.viewerMenu.next?.(),1)"); log('쪽',a.js(f"JSON.stringify({FW}.hvRead.where())"),a.js(f"Object.keys({FW}.viewerMenu).join()"))
    a.js(f"({FR}.querySelectorAll('#pages .page')[2].scrollIntoView(),1)"); time.sleep(2.5); w3=a.js(f"JSON.stringify({FW}.hvRead.where())"); stroke(a); time.sleep(1)
    a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); check('180','일시 정지',until(lambda: '멈춤' in (panelnow(a) or ''),5),panelnow(a)); stroke(a,y=.7); t1=panelnow(a); time.sleep(2); check('180','멈춘 동안 시간이 섬',panelnow(a)==t1,(t1,panelnow(a)))
    a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); check('180','계속',until(lambda: '저장 중' in (panelnow(a) or ''),5)); time.sleep(3)
    a.answer(False); a.js("(document.querySelector('.hv-class [value=end]').click(),1)"); q=a.dialog(6); time.sleep(.5); check('179','끝내기 물음에서 계속 수업',q and '끝내고' in q and '저장 중' in (panelnow(a) or ''),q)
    a.answer(True); a.js("(document.querySelector('.hv-class [value=end]').click(),1)"); a.dialog(6); said,path=made(a); check('185','강의로 저장',path and os.path.exists(path),said)
    j,f=lesson(path); sc=j['scenes']; pages=[s.get('page') for s in sc]; check('181','쪽이 장면이 됨',len(sc)>=2 and 1 in pages and json.loads(w3)['page'] in pages,(pages,w3)); marks=json.dumps(sc).count('"points"'); check('181','획 2개(멈춘 동안의 것은 빠짐)',marks==2,marks)
    check('183','소리 조각',len(wavs(f))>=len(sc) and not os.path.exists(os.path.join(f,'.parts')),(wavs(f),os.listdir(f))); check('179','끝난 뒤 강의가 열림',until(lambda: len(a.js("JSON.stringify(window.hvShell.tabs())") and json.loads(a.js("JSON.stringify(window.hvShell.tabs().map(t=>t.name))")))>=2,15),a.js("JSON.stringify(window.hvShell.tabs().map(t=>t.name))")); time.sleep(3); shot('lesson'); check('185','만든 강의가 오류 없이 열림',not (a.dialog(1)),a.js(f"{FR}.body.innerText.slice(0,300)")); a.kill()
def classleft():
    """the app killed in a class, and a microphone gone in one"""
    a=start(DOC); keep(a); classgo(a); time.sleep(2); a.js(f"({FW}.viewerMenu.tool('pen'),1)"); time.sleep(.3); stroke(a); time.sleep(3); d=docs(a); kept=[r for r,_,n in os.walk(d) if 'sound.pcm' in n]; check('183','녹음과 알림이 쓰이고 있음',kept and os.path.getsize(os.path.join(kept[0],'sound.pcm'))>48000*2*3 and '"points"' in open(os.path.join(kept[0],'notes.jsonl'),encoding='utf-8').read(),kept); a.kill()
    b=App(EXE,DOC,**({} if WIN else {'env':ENV})) if WIN else start(DOC); b.answer(False); said,path=made(b,30); check('186','다음에 켤 때 마무리',said and '지난번에 끝내지 못한' in said and path and os.path.exists(path),said)
    if path: j,_=lesson(path); check('186','마무리한 강의에 획이 있음','points' in json.dumps(j))
    left=[r for r,_,n in os.walk(d) if 'sound.pcm' in n]; check('186','남은 조각이 없음',not left,left); b.kill()
def classmic():
    a=start(DOC); keep(a); classgo(a); time.sleep(3)
    if WIN: log('마이크 끊기',mic(False))
    else: a.raw('!mic','off')
    said=a.dialog(12); check('184','마이크가 끊기면 멈추고 알림',said and '마이크 소리가 끊겨' in said and '멈춤' in (panelnow(a) or ''),(said,panelnow(a)))
    if WIN:
        a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); d=a.dialog(8); check('184','마이크 없이 계속을 누르면 까닭을 알림',d and '이어 가지 못했습니다' in d,d); log('마이크 다시',mic(True)); time.sleep(3)
    else: a.raw('!mic','on')
    a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); check('184','다시 이어 감',until(lambda: '저장 중' in (panelnow(a) or ''),8),panelnow(a)); time.sleep(3); a.answer(True); a.js("(document.querySelector('.hv-class [value=end]').click(),1)"); a.dialog(6); a.answer(False); said,path=made(a); check('184','끊겼던 수업이 강의가 됨',path,said); a.kill()
def classdisk():
    top=os.environ['P4_DISK']; fill=os.path.join(top,'fill2.bin'); a=start(DOC); keep(a); d=docs(a); log('문서',d); ok,_=classgo(a); check('184','작은 디스크에서 시작',ok); time.sleep(4); free=shutil.disk_usage(top).free
    with open(fill,'wb') as f: f.write(b'\1'*(1<<20)*max(0,(free>>20)-450)); f.flush(); os.fsync(f.fileno())
    a.answer(False); said,path=made(a,30); check('184','디스크가 모자라면 끝내고 저장',said and '디스크 공간이 모자라' in said and path and os.path.exists(path),said); a.kill()
def classclose():
    a=start(DOC); keep(a); classgo(a); time.sleep(3); a.answer(False); a.close(); q=a.dialog(8); check('179','수업 중 닫기 물음에서 계속 수업',q and '수업을 저장하고 있습니다' in q and a.p.poll() is None,q); time.sleep(1); check('179','수업이 이어짐','저장 중' in (panelnow(a) or ''),panelnow(a)); d=docs(a); n=len(glob.glob(os.path.join(d,'**','lesson.json'),recursive=True)); a.answer(True); a.close(); a.dialog(8) if WIN else 0; check('179','끝내고 닫기',a.gone(25) is not None); check('185','닫으면서 강의를 만듦',len(glob.glob(os.path.join(d,'**','lesson.json'),recursive=True))==n+1); a.kill()
def deckwhy(a):
    """why a deck's page stays empty"""
    log('대상',[(t['type'],t['url'][:150]) for t in targets(9333)]); u=a.js(f"{FR}.querySelector('iframe').src"); log('주소',u); base=re.match(r'https?://[^/]+',u)[0]
    def get(x):
        try: r=urllib.request.urlopen(base+x,timeout=40); b=r.read(); return r.status,len(b),b[:300]
        except Exception as e: return repr(e),getattr(e,'read',lambda: b'')()[:800]
    for x in ('/','/@vite/client','/@slidev/slides'): log(x,get(x))
    html=urllib.request.urlopen(base+'/',timeout=40).read().decode('utf8','replace'); log('쪽 끝',html[-900:])
    for x in re.findall(r'src="(/[^"]+)"',html): log(x,get(x))
    t=next((t for t in targets(9333) if base.split('//')[1] in t['url'] and t['type']=='iframe'),None) or next(t for t in targets(9333) if t['type']=='page' and 'broadcast' not in t['url']); log('붙음',t['type'],t['url'][:100]); c=CDP(t['webSocketDebuggerUrl']); c.do('Runtime.enable'); c.do('Log.enable'); c.do('Network.enable')
    main=re.search(r'src="(/@fs/[^"]+/@slidev/client/)main.ts"',html)[1]
    log('길',c.js("(()=>{const r=document.querySelector('#app').__vue_app__.config.globalProperties.$router;return JSON.stringify([r.currentRoute.value.fullPath,r.currentRoute.value.matched.length,r.getRoutes().map(x=>x.path)])})()"))
    log('쪽 불러오기',c.js(f"import('{main}pages/play.vue').then(()=>'됨',e=>String(e?.stack||e).slice(0,900))")); log('가 보기',c.js("Promise.race([document.querySelector('#app').__vue_app__.config.globalProperties.$router.push('/1').then(x=>'됨 '+String(x),e=>String(e?.stack||e).slice(0,900)),new Promise(r=>setTimeout(()=>r('멈춤'),8000))])"))
    bad=c.js("(async()=>{const out=[];for(const e of performance.getEntriesByType('resource')){if(e.responseStatus>=400||!e.responseStatus)out.push(e.name+' '+e.responseStatus)}return JSON.stringify(out.slice(0,20))})()"); log('실패한 자료',bad)
    for u2 in json.loads(bad or '[]')[:4]: log('받아 보기',u2,get(u2.split(' ')[0].replace(base,'')))
    if t['type']=='iframe': log('본문',c.js("document.documentElement.outerHTML.slice(0,200)+' ... '+document.body.innerHTML.slice(0,800)")); c.do('Page.reload')
    else: a.js(f"({FR}.querySelector('iframe').src+='',1)")
    end=time.time()+25; seen=[]; asked={}
    while time.time()<end:
        try: m=c.recv()
        except Exception as e: log('끝',repr(e)); break
        k=m.get('method',''); q=m.get('params',{})
        if k=='Network.requestWillBeSent': asked[q['requestId']]=q['request']['url']
        if k in('Network.loadingFinished','Network.loadingFailed'): asked.pop(q['requestId'],None)
        if k in('Runtime.exceptionThrown','Log.entryAdded','Runtime.consoleAPICalled','Network.loadingFailed') or k=='Network.responseReceived' and q['response']['status']>=400: seen.append(json.dumps(q,ensure_ascii=False)[:600])
    for x in seen[:25]: log('본 것',x)
    log('답이 없는 요청',list(asked.values())[:20])
    log('화면',c.do('Runtime.evaluate',expression="JSON.stringify([location.href,document.visibilityState,innerWidth,innerHeight,performance.getEntriesByType('resource').length,performance.getEntriesByType('resource').slice(-6).map(e=>e.name.slice(-90)+' '+e.responseStatus+' '+Math.round(e.startTime))])",returnByValue=True))
    c2=CDP(t['webSocketDebuggerUrl']); log('다시 연 뒤',c2.js("document.body.innerHTML.slice(0,600)"),a.js(f"JSON.stringify({FW}.hvRead?.where())"))
def deck():
    """a Slidev deck, run by the app"""
    top=os.path.join(HERE,'deck'); os.makedirs(top,exist_ok=True); md=os.path.join(top,'slides.md'); open(md,'w',encoding='utf-8').write("---\ntheme: none\ntitle: 시험 덱\n---\n\n# 하나\n\n<v-click>가</v-click>\n\n<v-click>나</v-click>\n\n---\n\n# 둘\n\n---\n\n# 셋\n")
    a=App(EXE,md,**({} if WIN else {'env':ENV})); keep(a)
    ready=f"!!{FW}.hvClass&&!!{FR}.querySelector('.hv-ink')&&!!{FR}.querySelector('iframe')"; asked=0
    for _ in range(70):
        if a.js(ready): break
        q=a.js(f"[...{FR}.querySelectorAll('button')].filter(b=>b.checkVisibility()&&/설치|Slidev로 보기|슬라이드로|허락|실행/.test(b.textContent)).map(b=>b.textContent.trim()).join('|')"); 
        if q and asked<8: asked+=1; log('단추',q); a.js(f"([...{FR}.querySelectorAll('button')].find(b=>b.checkVisibility()&&/설치|Slidev로 보기|슬라이드로|허락|실행/.test(b.textContent)).click(),1)")
        d=a.dialog(1); log('물음',d) if d else 0; time.sleep(2)
    slide=until(lambda: a.js(f"{FW}.hvRead?.where().page"),60); log('첫 슬라이드',slide); 0 if slide or not WIN else deckwhy(a); shot('deck'); check('182','덱이 열림',a.js(ready),a.js(f"{FR}.body.innerText.slice(0,300)")); ok,t=classgo(a); check('182','덱 수업 시작',ok and '복사' in t,(t,panelnow(a))); time.sleep(1.5)
    menu=a.js(f"Object.keys({FW}.viewerMenu||{{}}).join()"); log('메뉴',menu); a.js(f"({FW}.viewerMenu.tool?.('pen'),1)"); time.sleep(.5); stroke(a,True); time.sleep(1); nx=f"({FW}.document.body.dispatchEvent(new ({FW}.KeyboardEvent)('keydown',{{key:'ArrowRight',code:'ArrowRight',bubbles:true,cancelable:true}})),1)"
    for _ in range(3): a.js(nx); time.sleep(1.5)
    log('자리',a.js(f"JSON.stringify({FW}.hvRead?.where())")); stroke(a,True,.6); time.sleep(1.5); a.answer(True); a.js("(document.querySelector('.hv-class [value=end]').click(),1)"); a.dialog(6); a.answer(False); said,path=made(a); check('182','덱 수업이 강의가 됨',path,said)
    j,f=lesson(path); s=json.dumps(j['scenes']); check('182','쪽, 클릭, 획','points' in json.dumps(j['scenes'][0]) and 'points' in json.dumps([x for x in j['scenes'] if x.get('page')==2]) and {x.get('page') for x in j['scenes']}>={1,2} and re.search(r'"clicks?": [12]',s),[(x.get('page'),x.get('click'),x.get('clicks')) for x in j['scenes']]); a.kill()

# ---------- the broadcast ----------
cast=lambda a: json.loads(a.js("JSON.stringify(window.hvShell.castState())"))
P='broadcast'
def pjs(a,c): return a.js(c,P)
def open_cast(a,how=None):
    (how or (lambda: press(a,'cast-btn')))(); until(lambda: a.has(P),10); return until(lambda: pjs(a,"!document.getElementById('start').hidden&&document.getElementById('quality').options.length>0"),10)
def on_air(a,secs=14):
    pjs(a,"(document.getElementById('go').click(),1)"); t=time.time(); ok=until(lambda: cast(a)['stage']=='on' or cast(a)['error'],secs); s=cast(a); log('시작',s['stage'],round(time.time()-t,1),'초',s['error'],s['mic'],s['address']); return s
def off_air(a): a.js(f"{INV}('broadcast_stop').then(()=>1)"); return until(lambda: cast(a)['stage']=='off',8)
V=lambda v: json.loads(v.now())
def castmain():
    a=start(DOC); keep(a); check('187','메뉴로 시작 창',open_cast(a,lambda: a.menu('화면 방송' if WIN else 'cast'))); c=pjs(a,f"{INV}('broadcast_choices').then(c=>JSON.stringify(c))"); log(c); time.sleep(2)
    pv=lambda: pjs(a,"JSON.stringify([!document.getElementById('preview').hidden,document.getElementById('preview-note').textContent,(c=>{const d=c.getContext('2d').getImageData(0,0,320,180).data;let n=0;for(let i=0;i<d.length;i+=4)n+=d[i];return Math.round(n/57600)})(document.getElementById('preview'))])"); w=pv(); shot('cast-start'); check('194','미리보기' if WIN else '미리보기 없는 까닭',(json.loads(w)[0] and json.loads(w)[2]>20) if WIN else '미리보기 없음' in w,w)
    if WIN: pjs(a,"(document.querySelector('input[name=scope][value=display]').click(),1)"); time.sleep(2); w=pv(); check('193','모니터 전체를 고름',pjs(a,"!document.getElementById('monitor-row').hidden&&document.getElementById('monitor').options.length>0"),w); check('194','모니터 미리보기',json.loads(w)[0],w)
    pjs(a,"(document.querySelector('input[name=scope][value=window]').click(),(q=>{q.selectedIndex=q.options.length-1;q.dispatchEvent(new Event('change'))})(document.getElementById('quality')),1)"); q=pjs(a,"document.getElementById('quality').value")
    if WIN: log('네트워크',pjs(a,"[...document.getElementById('adapter').options].map(o=>o.text).join('|')"))
    s=on_air(a); check('196','방송 시작',s['stage']=='on' and ':47800/' in s['address'] and re.match(r'^\d{6}$',s['code']) and s['qr'].startswith('<svg'),{k:v for k,v in s.items() if k!='qr'}); 
    if s['stage']!='on': a.kill(); return
    b=bar(a); check('191','툴바',b[3][1]=='방송 중 0',b[3]); check('192','제어 창과 상태',pjs(a,"document.getElementById('live-title').textContent+document.getElementById('code').textContent")=='방송 중'+s['code'])
    v=Viewer(s['url']); g=until(lambda: (lambda n: n['frames']>8 and n['said']=='' and n)(V(v)),20) or V(v); check('206','시청자에게 그림이 나감',g['w']>0 and g['frames']>8,g); check('195','고른 화질로 나감',str(g['h'])==q.split('/')[0],(q,g)); f0=V(v)['frames']; time.sleep(3); f1=V(v); log('3초 프레임',f1['frames']-f0,'버림',f1['dropped']); v.picture('viewer.png'); check('207' if WIN else '206','그림이 검지 않음',v.light(),v.light())
    snd=json.loads(v.sound()); check('200','마이크 소리',(snd['peak']>.02 and abs(snd['hz']-440)<30) if MIC else s['mic']=='none',(snd,s['mic'])); 
    s=cast(a); check('201','시청자 목록',len(s['viewers'])==1 and s['viewers'][0]['watching'] and bar(a)[3][1]=='방송 중 1',(s['viewers'],bar(a)[3])); check('201','제어 창 목록','시청자 1명' in pjs(a,"document.getElementById('viewers-title').textContent")); shot('cast-live')
    if MIC:
        pjs(a,"(document.getElementById('mic').click(),1)"); check('200','마이크 끄기',until(lambda: V(v)['mic']=='마이크 꺼짐',6)); time.sleep(1.2); snd=json.loads(v.sound()); check('200','끈 뒤 무음',snd['peak']<.01,snd); pjs(a,"(document.getElementById('mic').click(),1)"); check('200','마이크 켜기',until(lambda: V(v)['mic']=='마이크 켜짐',6)); time.sleep(1); snd=json.loads(v.sound()); check('200','다시 켠 소리',snd['peak']>.02,snd)
    a.menu('^일시 정지' if WIN else 'cast-pause'); check('189','메뉴의 일시 정지',until(lambda: V(v)['said']=='일시 정지',6),V(v)); time.sleep(1.2); check('189','멈춘 그림은 검음',v.light()<25,v.light()); check('189','툴바',bar(a)[3][1]=='일시 정지',bar(a)[3]); log('멈춘 소리',v.sound())
    if WIN:
        a.front(); r=(ctypes.c_long*4)(); U.GetWindowRect(vp(a.main()),r); a.click((r[0]+r[2])/2,r[1]+(r[3]-r[1])*.7); key(0x11,0x10,0x48); check('190','문서에서 Ctrl+Shift+H',until(lambda: not cast(a)['paused'],5)); hp=next(h for h,c,t in windows(a.p.pid) if t=='화면 방송'); U.SetWindowPos(vp(hp),0,0,0,0,0,5); a.front(hp); key(0x11,0x10,0x48); check('190','제어 창에서 Ctrl+Shift+H',until(lambda: cast(a)['paused'],5)); key(0x11,0x10,0x48)
    else: a.menu('cast-pause')
    check('189','다시 내보내기',until(lambda: V(v)['said']=='' and not cast(a)['paused'],6)); time.sleep(1.5); check('189','그림이 돌아옴',v.light()>25 or not WIN and v.light()>5,v.light())
    w=Viewer(s['address'],9445); check('205','주소만 열면 코드를 물음',V(w)['code']); code=lambda c: w.js(f"(document.getElementById('code').value='{c}',document.getElementById('code-form').requestSubmit(),1)"); wrong='000000' if s['code']!='000000' else '111111'
    code(wrong); check('204','틀린 코드',until(lambda: '맞지 않습니다' in V(w)['err'],5),V(w)); code(s['code']); check('204','맞는 코드로 봄',until(lambda: V(w)['frames']>10,15),V(w)); check('201','시청자 2명',until(lambda: bar(a)[3][1]=='방송 중 2',5))
    pjs(a,"([...document.querySelectorAll('[data-kick]')].at(-1).click(),1)"); check('201','끊기',until(lambda: V(w)['said']=='연결이 끊겼습니다' and len(cast(a)['viewers'])==1,8),(V(w),cast(a)['viewers'])); w.close()
    x=Viewer(s['address'],9446); code2=lambda: x.js(f"(document.getElementById('code').value='{wrong}',document.getElementById('code-form').requestSubmit(),1)"); 
    for _ in range(5): code2(); time.sleep(.4)
    check('204','5번 틀리면 막음',until(lambda: '더 넣을 수 없습니다' in V(x)['err'],4),V(x)); x.close()
    import http.client
    h=s['address'].split('/')[2].split(':')[0]; k=http.client.HTTPConnection(h,47800,timeout=5); k.request('POST','/whep?k=no','v=0'); r1=k.getresponse(); r1.read(); k=http.client.HTTPConnection(h,47800,timeout=5); k.request('GET','/nothing'); r2=k.getresponse(); check('205','틀린 열쇠 403, 없는 주소 404',(r1.status,r2.status)==(403,404),(r1.status,r2.status))
    if not WIN or os.environ.get('P4_MANY'): 
        n=v.js("(async()=>{window.__pcs=[];const k=new URLSearchParams(location.search).get('k'),got=[];for(let i=0;i<30;i++){const p=new RTCPeerConnection();p.addTransceiver('video',{direction:'recvonly'});p.addTransceiver('audio',{direction:'recvonly'});p.createDataChannel('state');await p.setLocalDescription(await p.createOffer());const r=await fetch('/whep?k='+k,{method:'POST',headers:{'Content-Type':'application/sdp'},body:p.localDescription.sdp});got.push(r.status);if(r.status==201)await p.setRemoteDescription({type:'answer',sdp:await r.text()});__pcs.push(p)}await new Promise(f=>setTimeout(f,4000));return JSON.stringify([got.join(),__pcs.filter(p=>p.connectionState=='connected').length])})()"); check('204','30명까지',json.loads(n)==[','.join(['201']*29+['503']),29],n); f0=V(v)['frames']; time.sleep(3); log('30명일 때 3초 프레임',V(v)['frames']-f0); v.js("(__pcs.forEach(p=>p.close()),1)")
    # what is broadcast goes away
    if WIN: pass
    else:
        a.raw('!lost'); check('199','화면이 사라짐',until(lambda: cast(a)['lost'] and V(v)['said']=='일시 정지' and pjs(a,"!document.getElementById('lost').hidden"),6),V(v)); time.sleep(1); check('199','사라지면 검은 그림',v.light()<5,v.light()); pjs(a,"(document.getElementById('retarget').click(),1)"); check('199','다시 내보내기',until(lambda: not cast(a)['lost'] and V(v)['said']=='',10)); time.sleep(1); check('199','그림이 돌아옴',v.light()>5,v.light())
        a.raw('!mic','off'); check('200','마이크가 끊기면 알림',until(lambda: cast(a)['mic']=='none' and '끊겨' in cast(a)['notice'],25),cast(a)['notice']); pjs(a,"(document.getElementById('mic').click(),1)"); check('200','없는 마이크 켜기는 까닭을 알림',until(lambda: '켜지 못했습니다' in cast(a)['notice'],8),cast(a)['notice']); a.raw('!mic','on'); pjs(a,"(document.getElementById('mic').click(),1)"); check('200','다시 연결한 마이크',until(lambda: cast(a)['mic']=='on' and not cast(a)['notice'],8)); time.sleep(1); check('200','소리가 돌아옴',json.loads(v.sound())['peak']>.02)
    U.PostMessageW(vp(next(h for h,c,t in windows(a.p.pid) if t=='화면 방송')),0x10,0,0) if WIN else pjs(a,"(setTimeout(()=>window.__TAURI_INTERNALS__.invoke('plugin:window|close',{label:'broadcast'}),300),1)"); until(lambda: not a.has(P),5); a.c.pop(P,None) if WIN else 0; check('188','제어 창을 닫아도 방송은 이어짐',cast(a)['stage']=='on'); a.menu('방송 제어 창' if WIN else 'cast-panel'); check('188','메뉴로 제어 창 보기',until(lambda: a.has(P) and '방송 중' in (pjs(a,"document.getElementById('live-title').textContent") or ''),10))
    pjs(a,"(document.getElementById('stop').click(),1)"); check('197','방송 끄기',until(lambda: cast(a)['stage']=='off',8)); check('197','시청자에게 끝을 알림',until(lambda: V(v)['said']=='방송이 끝났습니다',6),V(v)); check('197','제어 창이 닫힘',until(lambda: not a.has(P),5)); a.c.pop(P,None) if WIN else 0; v.close()
    check('195','다시 열면 고른 화질',open_cast(a) and pjs(a,"document.getElementById('quality').value")==q,(q,pjs(a,"document.getElementById('quality').value"))); s2=on_air(a); check('204','방송마다 새 코드와 주소',s2['stage']=='on' and s2['url']!=s['url'],s2['error']); u=Viewer(s2['url']); until(lambda: V(u)['frames']>10,15)
    a.answer(False); a.close(); d=a.dialog(8); time.sleep(.5); check('209','닫기 물음에서 취소',d and '방송 중입니다' in d and cast(a)['stage']=='on',d); a.answer(True); a.close(); a.dialog(8) if WIN else 0; check('209','방송 끄고 닫기',a.gone(20) is not None); check('209','닫아도 시청자에게 끝을 알림',V(u)['said']=='방송이 끝났습니다',V(u)); u.close(); a.kill()
def castodd():
    """a start cancelled, a port taken, no one come, a network gone, the badge"""
    a=start(DOC); keep(a); open_cast(a); h=json.loads(pjs(a,f"{INV}('broadcast_choices').then(c=>JSON.stringify(c))"))['adapters'][0]['address']
    k=socket.socket(); 0 if WIN else k.setsockopt(socket.SOL_SOCKET,socket.SO_REUSEADDR,1); k.bind((h,47800)); k.listen(); s=on_air(a); check('196','포트가 쓰이면 까닭을 알림',s['stage']=='off' and '47800' in s['error'],s['error']); check('191','툴바의 오류 표시','47800' in bar(a)[3][0],bar(a)[3]); k.close()
    pjs(a,"(document.getElementById('go').click(),1)"); a.js(f"{INV}('broadcast_toggle').then(()=>1)"); time.sleep(.3); st=cast(a)['stage']; ok=until(lambda: cast(a)['stage'] in('off',),10); log('취소 때 상태',st,cast(a)['stage'],cast(a)['error']); check('187','시작 취소 뒤 오류 없음',(ok and not cast(a)['error']) or st=='on',(st,cast(a)['error']))
    if cast(a)['stage']!='off': off_air(a)
    time.sleep(1); 
    if not a.has(P): a.c.pop(P,None) if WIN else 0; open_cast(a)
    s=on_air(a); check('196','취소한 뒤 다시 시작',s['stage']=='on',s['error']); t=time.time()
    if WIN:
        a.front(); a.js(f"({FR}.getElementById('full-btn').click(),1)"); check('203','전체 화면의 표시 창',until(lambda: a.has('broadcast-badge'),8)); time.sleep(1.5); shot('badge'); a.js(f"({FR}.getElementById('full-btn').click(),1)"); check('203','전체 화면을 끝내면 닫힘',until(lambda: not a.has('broadcast-badge'),8)); a.c.pop('broadcast-badge',None)
        r=pjs(a,"window.__TAURI_INTERNALS__.invoke('broadcast_open_settings',{what:'network'}).then(()=>'ok',String)"); time.sleep(4); check('202','네트워크 설정 열기',r=='ok' and powershell("(Get-Process SystemSettings,ApplicationFrameHost -ea 0).Name"),(r,powershell("(Get-Process SystemSettings,ApplicationFrameHost -ea 0).Name"))); shot('settings'); powershell("Stop-Process -Name SystemSettings -Force -ea 0")
        h=a.main(); U.ShowWindow(vp(h),6); check('193','최소화 안내',until(lambda: cast(a)['minimized'],8)); U.ShowWindow(vp(h),9); check('193','다시 띄우면 안내가 사라짐',until(lambda: not cast(a)['minimized'],8))
    check('198','1분 동안 접속 없음 안내',until(lambda: cast(a)['nobody'] and '1분 동안' in pjs(a,"document.getElementById('notes').textContent"),75),round(time.time()-t))
    if WIN:
        a.js(f"({FR}.getElementById('full-btn').click(),1)"); until(lambda: a.has('broadcast-badge'),8); time.sleep(1); a.js("(document.getElementById('badge-stop').click(),1)",'broadcast-badge'); check('203','표시 창의 끄기',until(lambda: cast(a)['stage']=='off' and not a.has('broadcast-badge'),8))
    else:
        a.raw('!net','off'); check('198','네트워크가 바뀌면 끝내고 까닭을 보임',until(lambda: cast(a)['stage']=='off' and '네트워크 연결이 바뀌어' in cast(a)['error'],10),cast(a)['error']); check('202','제어 창에 까닭','네트워크' in pjs(a,"document.getElementById('start-error').textContent")); pjs(a,f"{INV}('broadcast_dismiss').then(()=>1)"); check('202','알림 닫기',until(lambda: not cast(a)['error'],4)); a.raw('!net','on')
    a.kill()
def micgone():
    """the microphone gone in a recording, and in a broadcast"""
    off=lambda: log('마이크 끊기',mic(False)) if WIN else a.raw('!mic','off'); on=lambda: log('마이크 다시',mic(True)) if WIN else a.raw('!mic','on')
    a=start(DOC); keep(a,systemOn=False); begin(a); st,_=go(a); t0=time.time(); time.sleep(3); off(); said=a.dialog(15); check('176','녹화 중 마이크가 끊기면 알림',said and '마이크 소리가 끊겼습니다' in said and phase(a)=='recording',said); loud=lambda: a.js(f"{INV}('rec_levels').then(l=>(l.mic??0)*100)"); time.sleep(1); l0=loud(); on(); ok=until(lambda: (loud() or 0)>5,15); check('176','다시 연결하면 소리가 들어감',ok and (l0 or 0)<5,(l0,loud())); time.sleep(2); press(a,'rec-btn'); ended(a,'176','끊겼던 녹화',time.time()-t0)
    if WIN:
        open_cast(a); s=on_air(a); v=Viewer(s['url']); until(lambda: V(v)['frames']>3,15); check('200','방송 소리',json.loads(v.sound())['peak']>.02); off(); check('200','마이크가 끊기면 알림',until(lambda: cast(a)['mic']=='none' and '끊겨' in cast(a)['notice'],25),cast(a)['notice']); pjs(a,"(document.getElementById('mic').click(),1)"); check('200','없는 마이크 켜기는 까닭을 알림',until(lambda: '켜지 못했습니다' in cast(a)['notice'],10),cast(a)['notice']); on(); time.sleep(3); pjs(a,"(document.getElementById('mic').click(),1)"); check('200','다시 연결한 마이크',until(lambda: cast(a)['mic']=='on' and not cast(a)['notice'],10),cast(a)['notice']); time.sleep(1.5); p=json.loads(v.sound()); check('200','소리가 돌아옴',p['peak']>.02,p); v.close()
    a.kill()
def ls(d): return sorted((os.path.relpath(os.path.join(r,x),d),os.path.getsize(os.path.join(r,x))) for r,_,n in os.walk(d) for x in n)
def plays(f):
    if WIN: return None
    r=subprocess.run(['ffmpeg','-v','error','-i',f,'-f','null','-','-progress','-','-nostats'],capture_output=True,text=True); t=re.findall(r'out_time=(\S+)',r.stdout); return (t[-1] if t else None),r.stderr[-300:]
def killed():
    """the app killed in a recording, in a class and in a video of a lecture"""
    global OUT
    a=start(DOC); keep(a); begin(a); st,_=go(a); t0=time.time(); time.sleep(33); s=time.time()-t0; a.kill(); left=ls(OUT); log('녹화',round(s,1),'초에 강제 종료',left); f=newest(); p=plays(f) if f and os.path.getsize(f) else None
    if WIN: log('윈도우는 끝날 때 색인을 씀',MP(f)['boxes'] if f and os.path.getsize(f) else None)
    else: check('178','강제로 끝난 녹화가 마지막 조각까지 재생됨',p and p[0]>='00:00:2' and not p[1],(p,s)); check('178','파일 하나만 남음',len(left)==1,left)
    a=start(DOC); keep(a); d=docs(a); classgo(a); time.sleep(6); a.kill(); log('수업 중 강제 종료 뒤',ls(d)); b=start(DOC); b.answer(False); said,path=made(b,30); left=ls(d); check('186','강제로 끝난 수업이 강의가 되고 조각이 없음',path and not [x for x,_ in left if 'pcm' in x or 'jsonl' in x or '.parts' in x],left)
    for x,_ in ls(OUT): os.remove(os.path.join(OUT,x))
    keep(b); asked=b.js(f"(window.hvShell.makeLesson({json.dumps(path)}),1)"); ok=until(lambda: b.js("!!document.querySelector('.hv-pick [value=start]')"),8); b.js("(document.querySelector('.hv-pick [value=start]').click(),1)"); part=until(lambda: ls(OUT),20); b.kill(); left=ls(OUT); log('영상 만들기 중 강제 종료',part,'->',left); check('178','영상의 조각은 하나뿐',len(left)<=1 and all(x.startswith('.hv-lesson-') for x,_ in left),left)
    for x,_ in left: os.utime(os.path.join(OUT,x),(time.time()-7200,)*2)
    c=App(EXE,path,**({} if WIN else {'env':ENV})); keep(c); c.js(f"(window.hvShell.makeLesson({json.dumps(path)}),1)"); until(lambda: c.js("!!document.querySelector('.hv-pick [value=start]')"),8); c.js("(document.querySelector('.hv-pick [value=start]').click(),1)"); done=until(lambda: '저장' in (c.js("document.querySelector('.hv-making:not([hidden])')?.innerText") or '') and [x for x,_ in ls(OUT) if x.endswith('.mp4') and not x.startswith('.')],60); left=ls(OUT); log('판',c.js("document.querySelector('.hv-making').innerText"),c.dialog(1)); check('178','다음 영상은 끝까지 만들어지고 앞의 조각이 지워짐',done and not [x for x,_ in left if x.startswith('.')],left); v=[x for x,_ in left if x.endswith('.mp4')]; info=MP(os.path.join(OUT,v[0])) if v else None; check('177','강의 영상의 색인 앞',info and info['boxes'].index('moov')<info['boxes'].index('mdat'),info); c.kill()
def decks():
    """a deck on the drive of the app, and on another"""
    import pathlib
    for name,top in (('같은 드라이브',os.path.join(str(pathlib.Path(EXE).parent.parent),'deck-here')),('다른 드라이브',os.path.join(HERE,'deck'))):
        os.makedirs(top,exist_ok=True); md=os.path.join(top,'slides.md'); open(md,'w',encoding='utf-8').write("---\ntheme: none\ntitle: 시험 덱\n---\n\n# 하나\n\n<v-click>가</v-click>\n\n<v-click>나</v-click>\n\n---\n\n# 둘\n"); log('####',name,md)
        a=App(EXE,md); asked=0; end=time.time()+100
        while time.time()<end and not a.js(f"{FW}.hvRead?.where().page"):
            q=a.js(f"[...{FR}.querySelectorAll('button')].filter(b=>b.checkVisibility()&&/Slidev로 보기|허락/.test(b.textContent)).map(b=>b.textContent.trim()).join('|')")
            if q and asked<4: asked+=1; a.js(f"([...{FR}.querySelectorAll('button')].find(b=>b.checkVisibility()&&/Slidev로 보기|허락/.test(b.textContent)).click(),1)")
            a.dialog(1); time.sleep(1)
        p=a.js(f"{FW}.hvRead?.where().page"); check('182',name+'의 덱',p==1,p); shot('decks-'+name[:2]);
        t=next((t for t in targets(9333) if t['type']=='iframe'),None); c=t and CDP(t['webSocketDebuggerUrl']); time.sleep(2); log('v-click',c and c.js("JSON.stringify([document.querySelectorAll('v-click').length,document.querySelectorAll('.slidev-vclick-target').length,document.querySelector('.slidev-page-1')?.innerHTML.slice(0,700)])")); check('182',name+'의 v-click',c and c.js("document.querySelectorAll('.slidev-vclick-target').length")==2)
         0 if p else deckwhy(a); a.kill()
