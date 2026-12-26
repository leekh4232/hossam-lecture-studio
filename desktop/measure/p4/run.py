# python run.py <exe> <part> ... : the recording, a class kept and the broadcast, each once to its end
from lib import *
import tempfile,shutil,glob
EXE=os.path.abspath(sys.argv[1]); WHAT=sys.argv[2:]
OUT=os.path.join(HERE,'videos'); os.makedirs(OUT,exist_ok=True)
DOC=os.path.join(HERE,'p4.pdf'); pdf(DOC)
MIC=os.environ.get('P4_MIC')!='none'
ENV={} if WIN else {'HV_TEST_DOCUMENTS':os.environ.get('P4_DOCS') or os.path.join(HERE,'docs'),'HV_TEST_KEPT':os.path.join(HERE,'kept')}
if not WIN: os.makedirs(ENV['HV_TEST_DOCUMENTS'],exist_ok=True)
N=[0]
def start(*files):
    N[0]+=1; mine=os.path.join(HERE,f'p4-{WHAT[0]}{N[0]}-{int(T0)%100000}.pdf'); shutil.copy(DOC,mine); files=[mine if f==DOC else f for f in files]
    a=App(EXE,*files,**({} if WIN else {'env':ENV})); until(lambda: a.js(f"!!{FR}.querySelector('#pages .page canvas')"),20)
    if WIN: log('앞으로',a.front()==a.main())
    return a
def keep(a,**more):
    v={'scope':'window','folder':OUT,'height':720,'fps':30,'micOn':True,'micId':'','micVolume':1,'denoiseOn':False,'denoise':0.5,'systemOn':True,'systemVolume':0.5,'synthetic':not WIN}; v.update(more)
    return a.js(f"{INV}('store_put',{{name:'app',value:{{id:'record',value:{json.dumps(v)}}}}}).then(()=>1)")
bar=lambda a: json.loads(a.js(f"JSON.stringify([window.hvShell.recordState().phase,...['rec-btn','rec-pause-btn','cast-btn'].map(i=>{{const b={FR}.getElementById(i);return [b.title,b.textContent.trim(),b.disabled]}})])"))
phase=lambda a: a.js("window.hvShell.recordState().phase")
press=lambda a,id: a.js(f"({FR}.getElementById('{id}').click(),1)")
pick=lambda a: a.js("!!document.querySelector('.hv-rec-pick[open]')")
def begin(a,scope='window',how=None):
    (how or (lambda: press(a,'rec-btn')))()
    ok=until(lambda: pick(a),10); a.js(f"(document.querySelector('.hv-rec-pick input[value={scope}]').click(),1)"); return ok
def go(a,secs=12):
    a.js("(window.__counts=[],window.__watch=setInterval(()=>{const t=document.querySelector('.hv-count')?.textContent;if(t&&__counts.at(-1)!==t)__counts.push(t)},50),document.querySelector('.hv-rec-pick [value=start]').click(),1)")
    a.miss=None if MIC else a.dialog(10)
    s=until(lambda: phase(a) in('recording',) or (WIN and any(c=='#32770' for _,c,_ in windows(a.p.pid))) or (not WIN and a.js('window.__said.length')),secs); a.js("(clearInterval(window.__watch),1)")
    return phase(a),a.js("JSON.stringify(window.__counts)")
def newest(): return max(glob.glob(os.path.join(OUT,'*.mp4')),key=os.path.getmtime,default=None)
def ended(a,no,name,secs,near=2.5):
    said=a.dialog(30); f=newest(); info=mp4(f) if f and os.path.getsize(f) else None
    v=info and next((t for t in info['tracks'] if t[0]=='vide'),None); s=info and next((t for t in info['tracks'] if t[0]=='soun'),None)
    check(no,name+' 저장 알림',said and '녹화를 저장했습니다' in said,said)
    check('177',name+' 파일(색인 앞, 화면과 소리)',info and info['boxes'].index('moov')<info['boxes'].index('mdat') and v and s and abs(v[1]-secs)<near and abs(v[1]-s[1])<.7,(secs,info))
    left=[x for x in os.listdir(OUT) if x.startswith('.')]; check('177',name+' 임시 사본이 남지 않음',not left,left); return f
def missing(a):
    if not MIC: d=a.miss; check('50','장치 없는 알림',d and '없이 녹화합니다' in d,d)

def record():
    a=start(DOC); keep(a); b=bar(a); check('162','시작 전 툴바',b[0]=='idle' and b[1][0]=='녹화 시작' and not b[1][2] and b[2][2],b)
    info=a.js(f"{INV}('rec_info').then(i=>JSON.stringify(i))"); log('rec_info',info[:900])
    r=json.loads(info); check('173','품질 목록과 권장값',len(r['qualities'])==6 and r['recommended']['height'] in(720,1080,1440),(r['qualities'],r['recommended']))
    check('166','범위 창이 뜸',begin(a)); time.sleep(2); m=a.js("document.querySelector('.hv-rec-pick').innerText"); shot('pick'); log('범위 창',repr(m)); press(a,'rec-btn'); time.sleep(.5)
    check('106','다시 눌러도 범위 창 하나',a.js("document.querySelectorAll('.hv-rec-pick').length")==1)
    st,c=go(a); check('167','3·2·1',c=='["3","2","1"]',c); t0=time.time(); missing(a); check('169','녹화가 시작됨',st=='recording',st)
    time.sleep(3); b=bar(a); check('162','녹화 중 툴바와 시간',b[1][0]=='녹화 끝' and re.match(r'00:0[2-9]|00:1',b[1][1]) and b[2][0]=='녹화 일시 정지' and not b[2][2],b)
    check('172','정보 창',a.has('rec-info')); i=a.js("[document.body.innerText,...[...document.querySelectorAll('.level u,.bar u,u')].map(u=>u.style.width)].join('|')",'rec-info'); check('172','정보 창의 시간과 소리',i and '녹화 중' in i,repr(i)); shot('rec')
    a.js("(document.getElementById('pause').click(),1)",'rec-info'); p0=time.time(); check('172','정보 창에서 일시 정지',until(lambda: phase(a)=='paused',4)); time.sleep(2); b=bar(a); check('162','멈춘 툴바',b[2][0]=='녹화 다시 시작',b)
    press(a,'rec-pause-btn'); check('162','툴바에서 다시 시작',until(lambda: phase(a)=='recording',4)); off=time.time()-p0
    a.js(f"({FW}.document.querySelector('#pages').parentElement.scrollBy(0,600),1)"); time.sleep(1)
    if WIN:
        h=a.main(); U.ShowWindow(vp(h),3); time.sleep(3); shot('max'); U.ShowWindow(vp(h),9); time.sleep(1); U.SetWindowPos(vp(h),0,40,40,640,700,4); time.sleep(3); shot('tall'); U.SetWindowPos(vp(h),0,20,20,1000,720,4); time.sleep(1)
        a.js("(document.getElementById('minimize').click(),1)",'rec-info'); time.sleep(1); hi=next(h for h,c,t in windows(a.p.pid) if t=='녹화'); check('172','정보 창 최소화',U.IsIconic(vp(hi))); U.ShowWindow(vp(hi),9); U.SetWindowPos(vp(hi),0,111,222,0,0,5); time.sleep(.6)
    press(a,'rec-btn'); s=time.time()-t0-off; f=ended(a,'169','창 녹화',s); check('172','끝나면 정보 창이 닫힘',not a.has('rec-info')); check('162','끝난 툴바',until(lambda: bar(a)[1][0]=='녹화 시작',5),bar(a))
    if WIN:
        kept=a.js(f"{INV}('store_all',{{name:'app'}}).then(x=>JSON.stringify(x))"); check('172','옮긴 자리 기억','111' in kept and '222' in kept,re.findall(r'.{0,30}recordInfoAt.{0,60}',kept))
    a.kill()
def keys():
    a=start(DOC); keep(a,scope='display',height=1080,fps=60)
    def k(c,vk):
        if WIN: key(vk)
        else: a.js(f"({FW}.document.body.dispatchEvent(new ({FW}.KeyboardEvent)('keydown',{{code:'Key{c}',key:'{c.lower()}',bubbles:true,cancelable:true}})),1)")
    if WIN: a.front(); r=(ctypes.c_long*4)(); U.GetWindowRect(vp(a.main()),r); a.click((r[0]+r[2])/2,r[1]+(r[3]-r[1])*.7)
    k('R',0x52); check('165','R로 범위 창',until(lambda: pick(a),6)); 
    if WIN: key(0x1B)
    else: a.js("(document.querySelector('.hv-rec-pick [value=cancel]').click(),1)")
    check('166','취소',until(lambda: not pick(a),4) and phase(a)=='idle')
    if WIN: a.click((r[0]+r[2])/2,r[1]+(r[3]-r[1])*.7)
    k('R',0x52); until(lambda: pick(a),6); a.js("(document.querySelector('.hv-rec-pick [value=start]').click(),1)"); 0 if MIC else a.dialog(8); check('167','카운트',until(lambda: a.js("!!document.querySelector('.hv-count')"),10)); 
    n=len(os.listdir(OUT))
    if WIN: key(0x1B)
    else: a.js("(document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape',bubbles:true,cancelable:true})),1)")
    check('165','카운트 중 Esc로 취소',until(lambda: phase(a)=='idle' and not a.js("!!document.querySelector('.hv-count')"),8)); time.sleep(1); d=a.dialog(1); check('165','취소 뒤 오류 없음',d is None and not a.has('rec-info') and len([x for x in os.listdir(OUT) if x.endswith('.mp4')])<=n,d)
    check('164','메뉴의 녹화 시작',begin(a,'display',lambda: a.menu('녹화 시작' if WIN else 'record'))); st,c=go(a); missing(a); check('166','모니터 전체 녹화',st=='recording',st); t0=time.time(); time.sleep(2.5)
    if WIN: a.front(); a.click((r[0]+r[2])/2,r[1]+(r[3]-r[1])*.7)
    k('K',0x4B); p0=time.time(); check('165','K로 일시 정지',until(lambda: phase(a)=='paused',4)); time.sleep(1.5); k('K',0x4B); check('165','K로 다시 시작',until(lambda: phase(a)=='recording',4)); off=time.time()-p0; time.sleep(1)
    a.menu('녹화 일시 정지' if WIN else 'pause'); p0=time.time(); check('164','메뉴의 일시 정지',until(lambda: phase(a)=='paused',4)); time.sleep(1); its=a.items(); check('164','메뉴 이름이 바뀜','녹화 다시 시작' in json.dumps(its,ensure_ascii=False) and '녹화 끝' in json.dumps(its,ensure_ascii=False)); a.menu('녹화 다시 시작' if WIN else 'pause'); until(lambda: phase(a)=='recording',4); off+=time.time()-p0; time.sleep(1.5)
    a.menu('녹화 끝' if WIN else 'record'); a.answer(WIN) ; ended(a,'164','모니터 1080p 60fps',time.time()-t0-off)
    if WIN: time.sleep(4); check('171','폴더에서 보기',powershell("(New-Object -ComObject Shell.Application).Windows() | % {$_.LocationURL}").find('videos')>=0,powershell("(New-Object -ComObject Shell.Application).Windows() | % {$_.LocationURL}")); shot('reveal')
    a.answer(False)
    # the right click's panel
    if WIN: a.front()
    def panel():
        if WIN: r=(ctypes.c_long*4)(); U.GetWindowRect(vp(a.main()),r); U.SetCursorPos(int((r[0]+r[2])/2),int(r[1]+(r[3]-r[1])*.4)); U.mouse_event(8,0,0,0,0); U.mouse_event(16,0,0,0,0)
        else: a.js(f"(()=>{{const d={FR},w={FW},p=d.querySelector('#pages .page').getBoundingClientRect(),x=p.left+p.width/2,y=Math.min(w.innerHeight-60,p.top+200);d.elementFromPoint(x,y).dispatchEvent(new w.MouseEvent('contextmenu',{{bubbles:true,cancelable:true,button:2,buttons:0,clientX:x,clientY:y}}));return 1}})()")
        time.sleep(.6); return a.js(f"(p=>p?.matches(':popover-open')?[...p.querySelectorAll('button')].map(b=>b.textContent.trim()).filter(Boolean).join('|'):'')({FR}.querySelector('.hv-panel'))")
    hit=lambda n: a.js(f"([...{FR}.querySelectorAll('.hv-panel button')].find(b=>b.textContent.trim()=='{n}').click(),1)")
    log('판',panel()); check('163','판에서 녹화 시작',begin(a,'window',lambda: hit('녹화 시작'))); st,_=go(a); missing(a); t0=time.time(); time.sleep(2); panel(); hit('녹화 일시 정지'); p0=time.time(); check('163','판에서 일시 정지',until(lambda: phase(a)=='paused',4)); time.sleep(.5); panel(); hit('녹화 다시 시작'); until(lambda: phase(a)=='recording',4); off=time.time()-p0; time.sleep(1.5); panel(); hit('녹화 끝'); ended(a,'163','판 녹화',time.time()-t0-off)
    if WIN:
        import uiautomation as A
        want=os.path.join(HERE,'골라 둔 폴더'); os.makedirs(want,exist_ok=True); a.js(f"(window.__pick=0,{INV}('rec_pick_folder',{{now:{json.dumps(OUT)}}}).then(p=>window.__pick=p,e=>window.__pick='예외 '+e),1)")
        h=until(lambda: next((h for h,c,_ in windows(a.p.pid) if c=='#32770'),None),10); time.sleep(1.5); shot('folder'); d=A.ControlFromHandle(h); U.SetForegroundWindow(vp(h)); d.EditControl(AutomationId='1152').GetValuePattern().SetValue(want); time.sleep(.5); d.ButtonControl(AutomationId='1').GetInvokePattern().Invoke()
        got=until(lambda: a.js("window.__pick"),10); check('171','저장 폴더 고르기',got==want,(got,want))
    a.kill()
def leaves():
    """closing the app while it records, and right after its end"""
    for name,secs in (('녹화 중 끝내기',6),('끝내기 직후 끝내기',6)):
        a=start(DOC); keep(a,denoiseOn=name[0]=='끝',denoise=1,micVolume=1.5); before=set(os.listdir(OUT)); begin(a); st,_=go(a); missing(a); t0=time.time(); time.sleep(secs)
        if name[0]=='끝': press(a,'rec-btn')
        s=time.time()-t0; a.answer(False) if WIN else 0
        t=time.time(); a.close(); g=a.gone(3)
        while WIN and g is None and a.dialog(3): g=a.gone(2)
        check('178',name+' 앱이 끝남',a.gone(30) is not None and a.p.poll()==0,(a.p.poll(),round(time.time()-t,1)))
        new=[f for f in os.listdir(OUT) if f not in before]; info=mp4(os.path.join(OUT,new[0])) if new else None
        check('178',name+' 파일이 온전함',len(new)==1 and 'moov' in info['boxes'] and info['boxes'].index('moov')<info['boxes'].index('mdat') and abs(info['tracks'][0][1]-s)<3,(new,s,info)); a.kill()
def disk():
    """the folder on a small disk that fills"""
    top=os.environ['P4_DISK']; fill=os.path.join(top,'fill.bin'); a=start(DOC); keep(a,folder=top); begin(a); st,_=go(a); missing(a); check('170','작은 디스크에 녹화 시작',st=='recording',st); time.sleep(3)
    free=shutil.disk_usage(top).free; f=open(fill,'wb'); f.write(b'\1'*(1<<20)*((free>>20)-450)); f.flush(); os.fsync(f.fileno()); f.close(); log('남은 공간',shutil.disk_usage(top).free>>20)
    said=a.dialog(20); m=[x for x in os.listdir(top) if x.endswith('.mp4')]; info=mp4(os.path.join(top,m[0])) if m else None; check('170','500MB 아래면 스스로 끝내고 저장',said and '500MB' in said and '저장했습니다' in said and info and 'moov' in info['boxes'],(said,info)); check('170','끝난 뒤 툴바',until(lambda: bar(a)[1][0]=='녹화 시작',5))
    begin(a); st,_=go(a,8); d=a.dialog(6); check('170','1GB보다 적으면 시작하지 않고 알림',d and '1GB' in d,d); a.kill()
exec(open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'more.py'),encoding='utf-8').read())
for w in WHAT: part(globals()[w])
finish()
