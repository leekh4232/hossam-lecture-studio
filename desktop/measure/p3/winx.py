import json
from suite import *
SECS.clear()
def target(m,ms=10):
    for _ in range(ms*3):
        if any(m in t['url'] for t in targets()): return True
        time.sleep(.33)
    return False
RECOFF="{const r=(await app()).record??{};await invoke('store_put',{name:'app',value:{id:'record',value:{folder:"+json.dumps(os.path.join(W,'rec'))+",scope:'window',height:0,fps:30,micOn:false,micId:'',micVolume:1,denoiseOn:false,denoise:.7,systemOn:false,systemVolume:.7,...r}}});return 1}"
@section
def files():
    n0=set(os.listdir(os.path.join(os.path.expanduser('~'),'Downloads')))
    A.start(f('a.pdf')); A.shown('a.pdf'); A.menu('펜'); A.stroke(.2,.3,.6,.35); A.menu('다른 이름으로 저장…'); time.sleep(1); shot('saveas'); n=os.path.join(F,'사본 1.pdf'); A.js("{const s=$('.sheet[open]');const p=[...s.querySelectorAll('select')].find(x=>[...x.options].some(o=>o.value==='pick'));p.value='pick';p.dispatchEvent(new Event('change',{bubbles:true}));setTimeout(()=>[...s.querySelectorAll('button')].find(b=>b.textContent.trim()==='저장').click(),100);return 1}"); fd=A.file(n); time.sleep(2)
    ok(121,fd and os.path.exists(n) and not A.tabs()[0].endswith('!'),'다른 이름으로 저장',[A.tabs(),A.js("$('#toast').textContent"),os.path.exists(n)])
    A.front(); A.key('KeyS','S',ctrl=True,shift=True); time.sleep(.5); ok(121,A.js("$('.sheet[open]')?.innerText.includes('다른 이름으로 저장')"),'Ctrl+Shift+S'); A.key('Escape')
    A.second(f('m1.md')); A.shown('m1.md'); A.menu('펜'); A.stroke(.2,.4,.6,.45); A.menu('PDF로 내보내기…'); time.sleep(1.5); fd=1; n=os.path.join(os.path.expanduser('~'),'Downloads','m1.pdf'); note=A.js("d().querySelector('.hv-notice')?.textContent"); log('알림',note)
    for _ in range(40):
        if os.path.exists(n) and os.path.getsize(n)>1000: break
        time.sleep(.5)
    ok(122,fd and os.path.exists(n),'md를 PDF로 내보내기',[fd,os.path.exists(n) and os.path.getsize(n),A.js("document.body.innerText.slice(0,200)")]); time.sleep(1); shot('export')
    h=A.dialog(2)
    if h: log('내보낸 뒤 창',A.said(h)); U.PostMessageW(V(h),0x10,0,0); time.sleep(1)
    A.js("S.showTab(S.tabs()[0].id)"); A.menu('인쇄…'); time.sleep(1); b=A.js("$$('.sheet[open] button').map(b=>b.textContent.trim())"); A.js("{setTimeout(()=>[...$$('.sheet[open] button')].find(b=>/^인쇄/.test(b.textContent.trim())).click(),100);return 1}"); time.sleep(6); shot('print'); w=[(cls(h),text(h)) for h in tops(A.p.pid)]; ok(123,len(w)>1 or 'print' in str([t['url'] for t in targets()]),'인쇄 창이 열림',[b,w,[t['url'][:60] for t in targets()]]); press(0x1B); time.sleep(1.5); press(0x1B)
    A.kill()
@section
def probe():
    A.start(f('b.pdf')); A.shown('b.pdf'); p=A.js("S.tabs()[0].path"); log(p)
    W_="(h)=>window.__TAURI_INTERNALS__.invoke('write_file',new TextEncoder().encode('%PDF-x'),{headers:h}).then(r=>JSON.stringify(r),e=>'거절 '+e)"
    for nm,h in (('빈 was',"{path:encodeURIComponent(P),was:''}"),('was 없음',"{path:encodeURIComponent(P)}"),('다른 was',"{path:encodeURIComponent(P),was:'0'}")):
        log(nm,A.raw("(()=>{const P="+json.dumps(p)+";return ("+W_+")("+h+")})()"))
    A.kill()
@section
def panels():
    A.start(f('l.lecture')); A.shown('l.lecture'); A.js("{S.makeLesson(S.tabs()[0].path);return 1}"); time.sleep(1); at=A.js("document.activeElement.value"); A.front(); A.key('Tab'); a2=A.js("document.activeElement.value"); ok(72,at=='start' and a2=='cancel','영상 만들기 창에서 Tab',[at,a2])
    A.key('Tab',shift=True); A.key('Enter'); time.sleep(1); on=A.js("!document.querySelector('.hv-making').hidden"); ok(72,on,'Enter로 시작'); 
    A.js("document.querySelector('.hv-making [value=end]').focus()"); A.key('Space'); time.sleep(2); t=A.js("document.querySelector('.hv-making b').textContent"); ok(71,'취소' in t or '저장했습니다' in t,'패널 단추를 Space로 누름',t)
    A.js("document.querySelector('.hv-making [value=end]').focus()"); A.key('Enter'); time.sleep(.7); ok(71,A.js("document.querySelector('.hv-making').hidden"),'패널 「닫기」를 Enter로 누름')
    A.kill()
    A.start(f('m1.md')); A.shown('m1.md')
    for ks in ((0x74,),(0x11,0x52)): A.front(); A.js("window.__mark=1"); press(*ks); time.sleep(2); ok(144,A.js("window.__mark")==1 and A.tabs()==['*m1.md'],'새로 고침 글쇠로 탭이 사라지지 않음',ks)
    for nm,sel in (('불편한 점 보내기','feedback'),): A.menu(nm); ok(135,target('feedback.html'),'불편한 점 보내기 창'); time.sleep(1.5); shot('feedback'); r=A.raw("document.body.innerText.slice(0,200)",'feedback.html'); log(r)
    log([(cls(h),text(h)) for h in tops(A.p.pid)]); h=[h for h in tops(A.p.pid) if text(h)=='불편한 점 보내기']; [U.PostMessageW(V(x),0x10,0,0) for x in h]; time.sleep(1)
    said=A.answer(lambda:A.menu('업데이트 확인…'),'확인',True); ok(136,'업데이트' in said or '최신' in said,'업데이트 확인의 답(릴리스가 없음)',said)
    A.menu('사용법'); time.sleep(5); e=powershell("Get-CimInstance Win32_Process | ? {$_.Name -eq 'msedge.exe' -and $_.CommandLine -match 'manual'} | % {$_.Name}"); shot('manual'); ok(135,e,'사용법을 브라우저로',e); subprocess.run(['taskkill','/F','/IM','msedge.exe'],capture_output=True)
    k=r"HKCU:\Software\Microsoft\Windows\CurrentVersion\Themes\Personalize"; dark="matchMedia('(prefers-color-scheme: dark)').matches"; r=[]
    for x in (0,1):
        powershell(f"New-Item -Force '{k}' -ea 0|Out-Null; Set-ItemProperty '{k}' AppsUseLightTheme {x}"); U.SendMessageTimeoutW(V(0xffff),0x1A,0,ctypes.c_wchar_p('ImmersiveColorSet'),2,3000,None); time.sleep(2); r.append(A.js(dark))
    ok(154,r==[True,False],'윈도우의 어둡게·밝게를 따름',r)
    c=A.js("{document.querySelector('#frames iframe.shown').contentWindow.focus();return 1}"); A.menu('화면 방송'); ok(133,target('broadcast.html'),'화면 방송 시작 창'); time.sleep(2.5); shot('cast'); B=lambda c: A.raw(c,'broadcast.html')
    log(B("document.body.innerText.slice(0,500)")); B("document.getElementById('go').click()"); time.sleep(6); st=A.js("S.castState()"); shot('cast2'); ok(133,st['stage']=='on','방송 시작',[st,B("[document.getElementById('start-error').textContent,document.getElementById('live').hidden]")])
    if st['stage']=='on':
        it={T(p[-1]):i for p,i in A.items() if '방송' in p[0]}; ok(133,it['화면 방송']['checked'] and it['일시 정지']['enabled'],'메뉴에 켜짐 표시',it); b=ctypes.create_unicode_buffer(200); U.GetWindowTextW(V(A.main()),b,200); ok(133,b.value.startswith('● 방송 중'),'창 제목',b.value)
        A.front(); A.key('KeyH','H',ctrl=True,shift=True); time.sleep(1); p1=A.js("S.castState().paused"); A.menu('다시 내보내기'); time.sleep(1); ok(133,p1 and not A.js("S.castState().paused"),'일시 정지 글쇠와 다시 내보내기'); 
        said=A.answer(A.closewin,'취소',False); ok(146,'방송' in said and A.alive(),'방송 중 닫기 물음과 취소',said); A.menu('방송 제어 창 보기'); A.menu('화면 방송'); time.sleep(2.5); h=A.dialog(1); log('끄기 물음',h and A.said(h)); h and (A.push(h,'방송 끄기') or A.push(h,'끄기') or A.push(h,'확인')); time.sleep(2); ok(133,A.js("S.castState().stage")=='off','방송 끄기',A.js("S.castState().stage"))
    A.kill()
@section
def record():
    os.makedirs(os.path.join(W,'rec'),exist_ok=True); A.start(f('a.pdf')); A.shown('a.pdf'); A.js(RECOFF); req=lambda: powershell('powercfg /requests')
    A.menu('녹화 시작'); time.sleep(1); A.key('Enter'); ph=A.wait("S.recordState().phase==='recording'",12000); time.sleep(3); q=req(); shot('rec'); n=[T(p[-1]) for p,_ in A.items() if '녹화' in p[-1]]
    ok(132,ph,'녹화 시작',[A.js("S.recordState()"),A.js("document.body.innerText.slice(0,300)")]); h=None if ph else A.dialog(1); h and log(A.said(h))
    if ph:
        ok(160,'hossam' in q.lower(),'녹화 중 화면 꺼짐 막기',q); ok(132,'녹화 끝' in n,'메뉴 이름이 녹화 끝으로',n)
        A.front(); A.key('KeyK'); time.sleep(1); p=A.js("S.recordState().phase"); A.menu('녹화 다시 시작'); time.sleep(1.5); ok(132,p=='paused' and A.js("S.recordState().phase")=='recording','일시 정지와 다시 시작',p); A.menu('녹화 끝'); time.sleep(4); shot('recend'); v=os.listdir(os.path.join(W,'rec')); ok(132,v and os.path.getsize(os.path.join(W,'rec',v[0]))>5000,'녹화 파일',[v,A.js("document.querySelector('dialog[open]')?.innerText")]); h=A.dialog(1); h and log(A.said(h)); ok(160,'hossam' not in req().lower(),'끝나면 풀림')
    A.kill()
@section
def install():
    setup=os.environ['P3_SETUP']; t=time.time(); r=subprocess.run([setup,'/S'],timeout=120).returncode; q=lambda k: powershell("(Get-ItemProperty -LiteralPath '"+k+"' -ea 0) | Out-String")
    cls_=powershell(r"'pdf','md','ipynb','html' | % {(Get-ItemProperty -LiteralPath \"HKCU:\Software\Classes\HossamLectureStudio.$_\shell\open\command\" -ea 0).'(default)'}".replace('\\"','"')).splitlines(); w=powershell(r"'.pdf','.md','.ipynb','.html','.htm' | % {(Get-Item -LiteralPath ""HKCU:\Software\Classes\$_\OpenWithProgids"" -ea 0).Property -join ','}".replace('""','"')).splitlines()
    ok(159,r==0 and len(cls_)==4 and len(w)==5 and all('HossamLectureStudio' in x for x in w),'설치와 「연결 프로그램」 등록',[r,cls_,w]); 
    if not cls_: return
    exe=cls_[0].split('"')[1]; A.exe=exe; import shlex; subprocess.Popen(cls_[0].replace('%1',f('a.pdf'))); time.sleep(5)
    A.c=None; pid=int(powershell("(Get-Process hossam-lecture-studio | select -First 1).Id")); A.p=type('P',(),{'pid':pid,'poll':lambda s=None:None,'wait':lambda s=None:None})(); A.ready(); ok(159,A.shown('a.pdf'),'등록된 명령으로 열기',A.tabs()); subprocess.Popen(cls_[1].replace('%1',f('m1.md'))); ok(159,A.shown('m1.md'),'켜진 앱에 md 넘기기',A.tabs()); A.kill()
    un=os.path.join(os.path.dirname(exe),'uninstall.exe'); subprocess.run([un,'/S'],timeout=60); time.sleep(6); left=powershell(r"Get-ChildItem 'HKCU:\Software\Classes' | ? {$_.Name -match 'HossamLectureStudio'} | % {$_.Name}"); w=powershell(r"(Get-Item -LiteralPath 'HKCU:\Software\Classes\.pdf\OpenWithProgids' -ea 0).Property -join ','"); ok(159,not left and 'Hossam' not in w and not os.path.exists(exe),'제거하면 등록도 없어짐',[left,w,os.path.exists(exe)])
if __name__=='__main__':
    for s in SECS:
        if only and s.__name__ not in only: continue
        log('########',s.__name__)
        try: s()
        except Exception as e: log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__+' 중단 '+str(e))); shot('stop-'+s.__name__)
        try: A.kill()
        except Exception: pass
    bad=[r for r in RES if not r[1]]; log('확인',len(RES),'에러',len(bad)); [log('  ',b) for b in bad]
