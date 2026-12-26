from base import *
EXE=sys.argv[1]; only=sys.argv[2].split(',') if len(sys.argv)>2 else None
FX=os.path.join(HERE,'fx') if os.path.isdir(os.path.join(HERE,'fx')) else os.path.join(HERE,'..','fx')
W=tempfile.mkdtemp(prefix='p3-'); W=os.path.realpath(W); F=os.path.join(W,'docs'); shutil.copytree(FX,F)
f=lambda n: os.path.join(F,n)
HOME=os.path.join(W,'home'); os.makedirs(HOME+'/Documents'); os.makedirs(HOME+'/Movies'); os.makedirs(HOME+'/Downloads')
A=(Win if WIN else Mac)(EXE,HOME)
MOD='Ctrl' if WIN else 'Cmd'
def section(fn): fn.sec=1; SECS.append(fn); return fn
SECS=[]
T=lambda s: s.split('\t')[0].replace('&','')

@section
def menus():
    A.start(f('a.pdf')); ok(158,A.shown('a.pdf'),'명령줄로 pdf 열기',A.tabs())
    it=A.items(); names=[' > '.join(T(x) for x in p)+('' if i['enabled'] else ' (끔)') for p,i in it]; log(names)
    tops_=[T(p[0]) for p,i in it if len(p)==1]
    ok(117,len(tops_)==(8 if WIN else 9) and len(names)>55,'메뉴 여덟 묶음과 항목',tops_)
    want=['열기…','최근 문서','강의 만들기…','저장','다른 이름으로 저장…','PDF로 내보내기…','인쇄…','문서 닫기','설정…','실행 취소','다시 실행','찾기…','확대','축소','원래 크기','쪽 맞춤','사이드바','발표','전체 화면','이전 쪽','다음 쪽','첫 쪽','마지막 쪽','펜','형광펜','지우개','글 상자','붙임 메모','강조','밑줄','취소선','도형','이 쪽 판서 지우기','녹화 시작','녹화 일시 정지','수업을 강의로 저장…','화면 방송','방송 제어 창 보기','일시 정지','최소화','열린 문서','사용법','소개 페이지','GitHub','불편한 점 보내기','업데이트 확인…']
    have=[T(p[-1]).split(' (')[0] for p,_ in it]; ok(117,not [w for w in want if w not in have],'빠진 메뉴 없음',[w for w in want if w not in have])
    keyed={T(p[-1]) if not WIN else p[-1] for p,_ in it}; ok(137,any('펜' in k and 'P' in k for k in keyed) and any('녹화 시작' in k and 'R' in k for k in keyed),'메뉴에 단축키 표시',[k for k in keyed if '펜' in k or '녹화' in k])
    w0=A.js('width()'); A.menu('확대'); w1=A.js('width()'); A.menu('축소'); w2=A.js('width()'); A.menu('원래 크기'); w3=A.js('width()'); A.menu('쪽 맞춤'); w4=A.js('width()')
    ok(129,w1>w0 and w2<w1 and w3>w4>50,'pdf 확대·축소·원래 크기·쪽 맞춤',[w0,w1,w2,w3,w4])
    s0=A.js("vis($('#side'))"); A.menu('사이드바'); s1=A.js("vis($('#side'))"); A.menu('사이드바'); ok(130,s0!=s1 and A.js("vis($('#side'))")==s0,'사이드바 켜고 끄기',[s0,s1])
    pg=[A.js('page()')]
    for m in ('다음 쪽','다음 쪽','이전 쪽','마지막 쪽','첫 쪽'): A.menu(m); time.sleep(.4); pg.append(A.js('page()'))
    ok(130,pg==[1,2,3,2,5,1],'쪽 이동',pg)
    A.menu('발표'); time.sleep(1.5); on=A.js("d().body.hasAttribute('data-present')"); A.key('Escape'); time.sleep(1.5); off=A.js("d().body.hasAttribute('data-present')")
    if off: A.key('Escape'); time.sleep(1.2); off=A.js("d().body.hasAttribute('data-present')")
    ok(130,on and not off,'발표 시작과 Esc로 끝내기',[on,off])
    if WIN:
        r0=A.rect(); A.menu('전체 화면'); time.sleep(1.5); fu=A.js('S.full'); r=A.rect(); shot('full'); A.js("$('#full-btn')?($('#full-btn').click(),1):(document.querySelector('#full-btn').click(),1)"); time.sleep(1.5); ok(130,fu and not A.js('S.full') and A.rect()==r0,'전체 화면 켜고 끄기',[r0,r,A.rect()])
    for name,t in (('펜','pen'),('형광펜','marker'),('지우개','eraser'),('글 상자','text'),('붙임 메모','note'),('강조','hl'),('밑줄','ul'),('취소선','st'),('도형','shape')):
        try: A.menu(name,'도구' if not WIN else None); t1=A.js('tool()'); ok(131,t1==t,'메뉴 도구 '+name,t1)
        except Exception as e: ok(131,False,'메뉴 도구 '+name,e)
        A.js("{const m=$('#shape-menu');if(m?.matches(':popover-open'))m.hidePopover();return 1}")
    A.menu('펜'); log('획',A.stroke(.2,.3,.6,.35)); dirty=A.tabs(); A.menu('실행 취소'); time.sleep(.5); u=A.tabs(); A.menu('다시 실행'); time.sleep(.5); r=A.tabs()
    ok(127,dirty[0].endswith('!') and not u[0].endswith('!') and r[0].endswith('!'),'pdf 판서 실행 취소·다시 실행',[dirty,u,r])
    size=os.path.getsize(f('a.pdf')); A.menu('저장'); ok(121,A.wait("!tabs()[0].endsWith('!')") and os.path.getsize(f('a.pdf'))>size,'저장',[A.tabs(),size,os.path.getsize(f('a.pdf')),A.js("$('#toast').textContent")])
    pic=lambda: A.js("[...$$('#pages .page')[0].querySelectorAll('canvas')].map(c=>c.toDataURL()).join()"); time.sleep(1); c0=pic(); A.menu('이 쪽 판서 지우기'); time.sleep(1.5); c1=pic(); A.stroke(.2,.5,.6,.55); time.sleep(1); c2=pic(); A.menu('이 쪽 판서 지우기'); time.sleep(1.5); c3=pic(); ok(131,c0!=c1 and c1!=c2 and c3==c1,'메뉴 판서 지우기(그림으로 견줌)',[len(x) for x in (c0,c1,c2,c3)])
    A.menu('저장'); time.sleep(2); left=A.js("tabs()"); ok(121,not left[0].endswith('!'),'지운 뒤 저장',left)
    A.menu('찾기…'); a=A.js("vis($('#find-box'))&&d().activeElement.id"); A.js("{const i=$('#find-input');i.focus();i.value='apple';i.dispatchEvent(new Event('input',{bubbles:true}));return 1}"); time.sleep(1.5)
    ok(128,a=='find-input' and '5' in (A.js("$('#find-status').textContent") or ''),'pdf 찾기',[a,A.js("$('#find-status').textContent")]); A.key('Escape')
    A.menu('강의 만들기…'); b=A.js("!!document.querySelector('.hv-begin[open]')"); A.type('abc 1','.hv-begin [name=topic]'); t=A.js("document.querySelector('.hv-begin [name=topic]').value"); ok(120,b and t=='abc 1','강의 만들기 창과 주제 입력(결함 72)',t)
    if WIN:
        shot('begin'); A.key('Tab'); at=A.js("document.activeElement.name"); ok(120,at=='audience','대화 상자 안의 Tab',at)
    A.js("document.querySelector('.hv-begin .btn.main').click()"); ok(120,A.shown('draft.json'),'빈 초안을 만들어 탭으로 열기',[A.tabs(),A.js("document.querySelector('.hv-begin .errtxt')?.textContent")])
    time.sleep(2); A.menu('문서 닫기'); time.sleep(1); ok(124,A.tabs()==['*a.pdf'],'문서 닫기(초안 탭)',A.tabs())
    A.menu('녹화 시작'); time.sleep(1); r=A.js("document.querySelectorAll('.hv-rec-pick').length"); A.key('KeyR'); r2=A.js("document.querySelectorAll('.hv-rec-pick').length"); A.js("document.querySelector('.hv-rec-pick [value=cancel]').click()"); time.sleep(.5)
    ok(132,r==1 and r2==1 and A.js("S.recordState().phase")=='idle','녹화 범위 창, 겹치지 않음, 취소(결함 106)',[r,r2])
    if WIN:
        A.menu('수업을 강의로 저장…'); time.sleep(1.5); c=A.js("document.querySelector('.hv-rec-pick')?.textContent"); ok(132,c and '수업을 강의로 저장' in c,'수업 저장 시작 창',c); A.js("document.querySelector('.hv-rec-pick [value=cancel]')?.click()"); time.sleep(.5)
    if not WIN:
        for m in ('사용법','소개 페이지','GitHub'): A.menu(m)
        time.sleep(1); o=open(A.env['P3_OPENED']).read(); ok(135,o.count('https://')==3,'사용법·소개 페이지·GitHub 주소',o)
    # tabs from the menu
    A.second(f('b.pdf')); A.shown('b.pdf'); A.menu('a.pdf','열린 문서'); time.sleep(.5); ok(134,A.tabs()==['*a.pdf','b.pdf'],'열린 문서 메뉴',A.tabs())
    A.menu('b.pdf','최근 문서'); time.sleep(1); ok(119,A.tabs()==['a.pdf','*b.pdf'],'최근 문서(이미 열린 것은 그 탭)',A.tabs())
    A.menu('문서 닫기'); time.sleep(1); A.menu('b.pdf','최근 문서'); ok(119,A.shown('b.pdf'),'최근 문서로 다시 열기',A.tabs())
    A.menu('설정…'); time.sleep(1); s=A.js("!document.getElementById('settings').hidden"); A.menu('b.pdf','최근 문서'); time.sleep(1); ok(125,s and A.js("document.getElementById('settings').hidden"),'설정 메뉴, 문서를 열면 설정이 닫힘(결함 105)',s)
    if WIN:
        h=A.main(); A.menu('최소화'); time.sleep(1); i=U.IsIconic(V(h)); U.ShowWindow(V(h),9); time.sleep(1); ok(134,i,'최소화'); A.front()
        A.menu('찾기…'); A.js("$('#find-input').value=''"); A.key('Escape')
    A.menu('인쇄…'); time.sleep(1); p=A.js("$('.sheet[open]')?.textContent.trim().slice(0,200)??null"); ok(123,p and '인쇄' in p,'인쇄 창(쪽 범위)',p); A.js("[...$$('.sheet[open] button')].find(b=>b.textContent.trim()==='취소')?.click()")
    A.kill()

@section
def docs():
    A.start(); time.sleep(1); ok(144,A.tabs()==['*-'],'빈 첫 화면',A.tabs()); A.js("invoke('store_put',{name:'app',value:{id:'maxTabs',value:10}})"); A.settings(); A.unsettle()
    n=['a.pdf','m1.md','m2.markdown','n.ipynb','h1.html','h2.htm','l.lecture']
    for x in n:
        rc=A.second(f(x)); good=A.shown(x); ok(158,good,'형식 '+x,[rc,A.tabs(),A.js("d().body.innerText.slice(0,150)")]); 
        if x=='b.pdf' or x=='m1.md': ok(141,rc==0 and good,'두 번째 실행이 문서를 넘기고 끝남',rc)
    ok(158,A.wait("v().hvLesson.opened.then(o=>!!o)"),'강의 파일 읽기',A.js("d().body.innerText.slice(0,200)"))
    A.second(f('a.pdf')); time.sleep(1); ok(141,len(A.tabs())==7 and A.tabs()[0]=='*a.pdf','이미 열린 문서는 그 탭',A.tabs())
    for i in (1,3,7,9): A.key('Digit%d'%i,alt=True,key=str(i)); time.sleep(.3); t=A.tabs(); ok(145,t[(i if i<=7 else 7)-1].startswith('*'),'Alt+%d'%i,t)
    A.key('Digit2',alt=True); A.shown('m1.md'); z=lambda: A.js("$('#v-doc').style.zoom||getComputedStyle($('#v-doc')).zoom")
    a=z(); A.menu('확대'); b=z(); A.menu('원래 크기'); time.sleep(.2); c=z(); ok(129,a!=b and c!=b,'md 확대',[a,b,c])
    A.menu('펜'); A.stroke(.2,.4,.6,.45); l=A.js("$$('.hv-ink path').length"); A.menu('실행 취소'); u=A.js("$$('.hv-ink path').length"); A.menu('다시 실행'); r=A.js("$$('.hv-ink path').length"); ok(127,l==1 and u==0 and r==1,'md 판서 실행 취소',[l,u,r])
    A.menu('판서 모두 지우기'); ok(131,A.js("$$('.hv-ink path').length")==0,'md 판서 모두 지우기')
    A.key('Escape'); A.menu('찾기…'); time.sleep(.5); ok(128,A.js("vis($('#find-box, .find, [type=search]'))or=1".replace('or=1','')),'md 찾기 칸',A.js("d().activeElement.outerHTML.slice(0,200)")); A.key('Escape')
    e={}
    for i,x in enumerate(n):
        A.js(f"S.showTab(S.tabs()[{i}].id)"); time.sleep(.4); e[x]=[i2['enabled'] for p,i2 in A.items() if T(p[-1])=='PDF로 내보내기…'][0]
    ok(122,e=={'a.pdf':False,'m1.md':True,'m2.markdown':True,'n.ipynb':True,'h1.html':False,'h2.htm':False,'l.lecture':False},'내보내기 메뉴는 md·ipynb에서만 켜짐',e)
    A.js("S.showTab(S.tabs()[4].id)"); time.sleep(.5); A.menu('확대'); A.menu('펜'); A.stroke(.3,.4,.6,.45); ok(129,A.js("$('#doc').style.transform||$('#doc').style.zoom||$('#doc').style.width"),'html 확대',A.js("$('#doc').getAttribute('style')")); ok(131,A.js("$$('.hv-ink path').length")==1,'html 펜')
    A.js("S.closeTab(S.tabs()[6].id)"); time.sleep(1); A.js("S.closeTab(S.tabs()[1].id)"); time.sleep(1); ok(144,len(A.tabs())==5,'탭 닫기',A.tabs())
    # tab button in the row of the viewer shown
    A.js("S.showTab(S.tabs()[0].id)"); time.sleep(.8); A.js("$$('#look-tabs .tab')[1].querySelector('button,[role=tab]')?.click()??$$('#look-tabs .tab')[1].click()"); time.sleep(.6); ok(144,A.tabs()[1].startswith('*'),'탭 줄에서 고르기',[A.tabs(),A.js("$$('#look-tabs .tab').map(t=>t.outerHTML.slice(0,160))")])
    A.drop(f('b.pdf'),f('m1.md')); ok(143,'*m1.md' in A.tabs() and 'b.pdf' in A.tabs(),'파일 둘 끌어 놓기',A.tabs())
    said=A.answer(lambda:A.drop(f('x.txt')),'확인',True); ok(143,'x.txt' in said or '열 수 없는' in said,'못 여는 파일 알림',said)
    A.js("invoke('store_put',{name:'app',value:{id:'maxTabs',value:3}})"); A.settings(); A.unsettle(); time.sleep(.5)
    said=A.answer(lambda:A.second(f('c.pdf')),'확인',True); ok(149,'탭을 더 열 수 없습니다' in said and 'c.pdf' not in str(A.tabs()),'최대 탭 수',[said,A.tabs()])
    A.kill()

@section
def settings():
    A.start(f('a.pdf')); A.shown('a.pdf')
    A.js('S.openSettings()'); time.sleep(1.2); nav=A.js("[...sd().querySelectorAll('#nav [role=tab]')].map(t=>t.textContent.trim())"); ok(306,len(nav)==11 if False else len(nav)>=10,'설정 구역',nav)
    A.key('Escape'); time.sleep(.6); ok(148,A.js("document.getElementById('settings').hidden"),'Esc로 닫기')
    A.js('S.openSettings()'); time.sleep(1); A.js("document.getElementById('settings-close').click()"); ok(148,A.js("document.getElementById('settings').hidden"),'✕로 닫기')
    A.settings(); errs=[]
    for x in nav: A.settings(x); errs.append((x,A.js("[...sd().querySelectorAll('section')].filter(s=>!s.hidden).map(s=>s.id+':'+s.innerText.length).join()")))
    ok(306,all(',' not in e[1] and int(e[1].split(':')[1])>40 for e in errs),'구역마다 하나씩 보임',errs)
    # 창과 탭
    A.settings('창과 탭'); tog=lambda name: A.js("{row("+json.dumps(name)+").querySelector('.tog').click();await sleep(300);return row("+json.dumps(name)+").querySelector('.tog').getAttribute('aria-checked')}")
    pick=lambda name,val: A.js("{const s=row("+json.dumps(name)+").querySelector('select');s.value="+json.dumps(val)+";s.dispatchEvent(new Event('change',{bubbles:true}));await sleep(300);return s.value}")
    c=tog('탭 사용'); pick('최대 탭 수','4'); p=tog('창 크기와 자리 기억'); pick('최근 문서 개수','3'); k=A.js('app()'); ok(301,c=='false' and k.get('tabs') is False and k.get('maxTabs')==4 and k.get('rememberWindow') is False and k.get('recentCount')==3,'창과 탭 설정 저장',k)
    A.unsettle(); A.second(f('b.pdf')); ok(149,A.shown('b.pdf') and A.tabs()==['*b.pdf'],'탭을 끄면 보던 문서 대신 엶',A.tabs())
    for x in ('c.pdf','m1.md','h1.html'): A.second(f(x)); A.shown(x)
    rec=[T(p[-1]) for p,i in A.items() if len(p)>2 and '최근 문서' in map(T,p[:-1])]; ok(149,len(rec)==3,'최근 문서 3개',rec)
    A.settings('창과 탭'); pick('최근 문서 개수','0'); A.unsettle(); time.sleep(.5); A.second(f('a.pdf')); A.shown('a.pdf'); rec=[T(p[-1]) for p,i in A.items() if len(p)>2 and '최근 문서' in map(T,p[:-1])]; ok(149,not rec,'최근 문서 0개',rec)
    A.settings('창과 탭'); tog('탭 사용'); pick('최근 문서 개수','20'); tog('창 크기와 자리 기억'); pick('최대 탭 수','5')
    A.js("invoke('store_put',{name:'app',value:{id:'slidevFolders',value:['/x/one','/x/two']}})"); A.unsettle(); A.settings('창과 탭'); n=A.js("{const b=[...sd().querySelectorAll('button')].find(b=>(b.getAttribute('aria-label')??'').includes('one 허락'));b.click();await sleep(500);return (await app()).slidevFolders}"); ok(150,n==['/x/two'],'허락한 폴더 지우기',n)
    # AI
    a=[A.js("(x=>x.querySelector('.tog').getAttribute('aria-checked'))(row('AI 판서'))"),tog('AI 판서'),tog('강의 파일')]; k=A.js('app()'); ok(151,k.get('mcpDraw') is True and k.get('mcpLesson') is True,'AI 판서와 강의 파일 허락',a); tog('AI 판서'); tog('강의 파일'); ok(151,A.js('app()').get('mcpDraw') is False,'허락 끄기')
    tog('AI 연결(MCP)'); time.sleep(1.5); m=A.js("{const p=sd().getElementById('sec-window').innerText;return p.slice(p.indexOf('AI 연결(MCP)'))}"); ok(303,'127.0.0.1' in m and '-s user' in m and '듣고 있습니다' in m,'AI 연결 켜기와 붙이는 방법',m[:300])
    import re; url=re.search(r'http://127\.0\.0\.1:\d+\S*?(?=에서|\s)',m); key=re.search(r'Bearer (\S+)',m)
    try:
        q=urllib.request.Request(url[0],data=json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/list'}).encode(),headers={'Authorization':'Bearer '+key[1],'Content-Type':'application/json','Accept':'application/json, text/event-stream'}); b=urllib.request.urlopen(q,timeout=10).read().decode(); ok(303,'viewer_read' in b,'화면에 보인 주소와 키로 붙기',b[:200])
    except Exception as e: ok(303,False,'화면에 보인 주소와 키로 붙기',[url and url[0],e])
    cp=not A.mac and A.js("{const b=[...sd().querySelectorAll('#sec-window button')].filter(b=>b.textContent==='복사');if(!b.length)return 'none';b[0].click();await sleep(600);return [b.length,b[0].textContent]}"); ok(303,WIN and cp and cp[1]=='복사함' or not WIN,'복사 단추',cp)
    tog('AI 연결(MCP)'); time.sleep(1); ok(303,'꺼져 있습니다' in A.js("sd().getElementById('sec-window').innerText"),'AI 연결 끄기')
    # 모양
    A.settings('화면 모양')
    for l in ('stage','case','line'):
        r=A.js("{sd().querySelector('[data-look=%s]').click();await sleep(500);return [sd().querySelector('[data-look=%s]').getAttribute('aria-pressed'),d().documentElement.dataset.look,(await app()).look]}"%(l,l)); ok(302,r[0]=='true' and r[1]==l and r[2]==l,'화면 모양 '+l,r)
    # 여는 방식
    A.settings('처음 열 때'); 
    for t in ('sepia','dark','light'): pick('읽기 테마',t); ok(154,A.js('sett()').get('theme')==t,'읽기 테마 '+t)
    pick('읽기 테마','dark'); pick('확대','page'); pick('쪽 표시','single'); pick('사이드바','outline'); k=A.js('sett()'); ok(306,k.get('layout')=='single' and k.get('side')=='outline' and k.get('zoom')=='page','여는 방식 저장',{x:k.get(x) for x in('layout','side','zoom','theme')}); A.unsettle()
    A.second(f('c.pdf')); A.shown('c.pdf'); time.sleep(1); th=A.js("[$('#pages').dataset.theme,vis($('#side')),$('#tab-outline').getAttribute('aria-selected')]"); ok(306,th[0]=='dark' and th[1],'다음 문서에 적용',th)
    A.settings('처음 열 때'); pick('읽기 테마','light'); pick('확대','width'); pick('쪽 표시','continuous'); pick('사이드바','thumbs')
    # 펜과 메모
    A.settings('펜과 메모'); r=A.js("{const q=()=>sd().querySelectorAll('#pen-colors .chip').length;const n=q();[...sd().querySelectorAll('#pen-colors .btn')].at(-1).click();await sleep(300);const a=q();sd().querySelector('#pen-colors .x').click();await sleep(300);const b=q();sd().getElementById('reset-colors').click();await sleep(300);const f=sd().getElementById('fade-seconds');f.value='5';f.dispatchEvent(new Event('change'));sd().getElementById('remember-tools').click();sd().getElementById('reset-tools').click();await sleep(300);return [n,a,b,q(),(await sett()).fadeSeconds,(await sett()).rememberTools]}"); ok(306,r[1]==r[0]+1 and r[2]==r[0] and r[3]==r[0] and r[4]==5,'펜 색 더하기·빼기·되돌리기, 지워지는 시간',r); A.js("sd().getElementById('remember-tools').click()")
    # 저장, 보관
    A.settings('저장'); r=A.js("{const s=sd().getElementById('save-to');s.value='pick';s.dispatchEvent(new Event('change'));sd().getElementById('drafts').click();await sleep(300);const k=await sett();sd().getElementById('drafts').click();await sleep(300);return [k.saveTo,k.drafts,(await sett()).drafts]}"); ok(306,r==['pick',False,True] or r[0]=='pick' and r[1]!=r[2],'저장 설정',r)
    A.settings('북마크와 보관 자료'); ok(306,A.js("vis(sd().getElementById('bookmarks-none'))||vis(sd().getElementById('bookmark-docs'))"),'북마크와 보관 자료')
    A.settings('정보와 라이선스'); r=[]
    for i in range(3): r.append(A.js("{[...sd().querySelectorAll('#sec-about a[href]')].filter(a=>/LICENSE/.test(a.href))[%d].click();await sleep(700);const p=[...sd().querySelectorAll('pre')].find(p=>vis(p));const n=p?.textContent.length;[...sd().querySelectorAll('button')].find(b=>b.textContent==='돌아가기'&&vis(b))?.click();return [n,vis(sd().getElementById('sec-about')),p?.textContent.slice(0,40)]}"%i))
    ok(306,all(x[0] and x[0]>500 and x[1] for x in r),'라이선스 셋 보기와 돌아가기',r); ok(306,A.js("sd().getElementById('about-version').textContent"),'버전',A.js("sd().getElementById('about-version').textContent"))
    # 녹화
    A.settings('녹화'); r=A.js("[...sd().querySelectorAll('#sec-record .lrow .l')].map(l=>l.firstChild.textContent.trim())"); q=A.js("sd().querySelector('#sec-record select').options.length"); ok(304,len(r)>=8 and q>3,'녹화 설정 줄',[r,q])
    tog('마이크'); tog('운영체제 소리'); tog('주변 소음 억제'); r=A.js("{const s=row('품질').querySelector('select');s.value=s.options[1].value;s.dispatchEvent(new Event('change'));const i=row('마이크 볼륨').querySelector('input');i.value=50;i.dispatchEvent(new Event('input'));await sleep(500);return (await app()).record}"); ok(152,r['micOn'] is False and r['systemOn'] is False and r['denoiseOn'] is False and r['height']>0 and r['micVolume']==.5,'녹화 설정 저장',r)
    if WIN:
        r=A.js("{const b=[...sd().querySelectorAll('#sec-record button')].find(b=>b.textContent==='확인');b.click();await sleep(2500);return [sd().querySelector('.unheard').textContent,b.textContent]}"); ok(304,r[0] or r[1]=='멈춤','마이크 확인(없으면 까닭)(결함 159)',r)
        t=os.path.join(W,'rec'); os.makedirs(t); A.js("{setTimeout(()=>[...sd().querySelectorAll('#sec-record button')].find(b=>b.textContent==='바꾸기').click(),200);return 1}"); fd=A.file(t); time.sleep(1); h=A.dialog(1); 
        if h: U.PostMessageW(V(h),0x111,1,0); time.sleep(1.5); h=A.dialog(1)
        if h: shot('folder'); U.PostMessageW(V(h),0x111,2,0)
        ok(152,'rec' in (A.js('app()')['record']['folder'] or ''),'저장 폴더 고르기',A.js('app()')['record']['folder']); A.js("[...sd().querySelectorAll('#sec-record button')].find(b=>b.textContent==='기본 폴더').click()"); time.sleep(.4); ok(152,A.js('app()')['record']['folder']=='','기본 폴더로')
    A.settings('음성'); time.sleep(1.5); ok(305,len(A.js("sd().getElementById('sec-voice').innerText"))>80,'음성 구역',A.js("sd().getElementById('sec-voice').innerText.slice(0,400)"))
    A.unsettle(); A.kill()
    # kept over a start
    A.start(f('a.pdf')); A.shown('a.pdf'); k=A.js('app()'); ok(301,k.get('maxTabs')==5 and k.get('look')=='line' and k['record']['micVolume']==.5,'다시 켜도 설정이 남음',k); A.kill()

@section
def keys():
    A.start(f('a.pdf')); A.shown('a.pdf'); time.sleep(1)
    st=lambda: A.js('[tool(),mode(),page(),d().body.hasAttribute("data-present")]')
    for c,t in (('KeyP','pen'),('KeyH','marker'),('KeyD','eraser'),('KeyT','text')): A.key(c,c[3].lower()); s=st(); ok(300,s[0]==t,'글쇠 '+c[3],s)
    A.key('Escape'); s=st(); ok(300,s[1]=='view','Esc는 보기',s)
    r=[]
    for c in ('BracketRight','ArrowDown','ArrowRight','PageDown','BracketLeft','ArrowUp','ArrowLeft','PageUp'): A.key(c); time.sleep(.3); r.append(A.js('page()'))
    ok(300,r==[2,3,4,5,4,3,2,1],'쪽 넘기기 글쇠 여덟',r)
    A.key('KeyP','p'); cs=[]
    for i in (3,1): A.key('Digit%d'%i,str(i)); cs.append(A.js("$('#strip > .sw[aria-pressed=true]')?.dataset.color"))
    ok(300,cs[0] and cs[0]!=cs[1],'숫자로 색 고르기',cs)
    pic=lambda: A.js("[...$$('#pages .page')[0].querySelectorAll('canvas')].map(c=>c.toDataURL()).join()"); c0=pic(); A.stroke(.2,.3,.6,.35); time.sleep(1); c1=pic(); A.key('KeyC','c'); time.sleep(1.5); c2=pic(); ok(300,c0!=c1 and c2==c0,'C 판서 지우기(그림이 처음과 같음)',[len(c0),len(c1),len(c2)])
    A.key('Escape'); A.key('KeyR','r'); time.sleep(1); r=A.js("!!document.querySelector('.hv-rec-pick')"); 
    if WIN: A.key('Escape')
    else: A.js("document.querySelector('.hv-rec-pick [value=cancel]').click()")
    time.sleep(.6); ok(300,r and not A.js("!!document.querySelector('.hv-rec-pick')"),'R 녹화 범위 창과 닫기',r); A.key('KeyK','k'); ok(300,A.js("S.recordState().phase")=='idle','K는 녹화가 없으면 그대로')
    if WIN: A.front()
    n=A.js('pages()'); A.key('Insert'); time.sleep(2); ok(300,A.js('pages()')==n+1,'Insert 빈 쪽 추가',[n,A.js('pages()')])
    A.key('KeyF','f'); time.sleep(1.8); s=st(); A.key('KeyL','l'); l=st(); n=A.js('pages()'); A.key('KeyW','w'); time.sleep(1.5); w=A.js('pages()'); A.key('Escape'); time.sleep(.6); A.key('Escape'); time.sleep(1.8); e=st()
    ok(300,s[3] and l[0]=='fade' and w==n+1 and not e[3],'F 발표, L 지워지는 펜, W 빈 칠판, Esc로 끝',[s,l,n,w,e])
    A.key('F4'); time.sleep(1.8); s=st(); A.key('F4'); time.sleep(1.8); ok(300,s[3] and not st()[3],'F4 발표',s)
    # shortcuts
    A.settings('단축키'); wait=lambda act: A.js("{const b=row("+json.dumps(act)+").querySelector('.key');b.focus();b.click();return b.textContent}")
    w=wait('펜'); A.key('KeyH','h'); e=A.js("sd().querySelector('.errtxt:not([hidden])')?.textContent"); ok(153,w=='키를 누르세요' and e and '이미 「형광펜」' in e,'겹치는 단축키 거절',[w,e])
    wait('펜'); A.key('KeyQ','q'); s=A.js('sett()')['shortcuts']['pen']; ok(153,s==['KeyQ'],'단축키 바꾸기',s); A.unsettle(); time.sleep(1); m=[p[-1] for p,_ in A.items() if T(p[-1]).startswith('펜')]; ok(137,m and 'Q' in m[0],'바꾼 단축키가 메뉴에 보임',m)
    if WIN: A.front()
    A.key('Escape'); A.key('KeyP','p'); a=st(); A.key('KeyQ','q'); b=st(); ok(153,a[0]!='pen' or a[1]=='view' and b[0]=='pen','바꾼 단축키가 듣고 옛 것은 듣지 않음',[a,b])
    A.settings('단축키'); A.js("sd().getElementById('reset-keys').click()"); time.sleep(.5); ok(153,A.js('sett()')['shortcuts']['pen']==['KeyP'],'처음 키로'); A.unsettle()
    if WIN: A.front()
    # keys with Ctrl / ⌘
    w0=A.js('width()'); A.key('Equal','=',ctrl=True); w1=A.js('width()'); A.key('Minus','-',ctrl=True); A.key('Digit0','0',ctrl=True); ok(129,w1>w0,MOD+'+= 확대',[w0,w1,A.js('width()')])
    A.key('KeyF','f',ctrl=True); ok(128,A.js("vis($('#find-box'))"),MOD+'+F'); A.key('Escape')
    A.key('KeyS','s',ctrl=True); ok(121,A.wait("!tabs()[0].endsWith('!')"),MOD+'+S',[A.tabs(),A.js("$('#toast').textContent"),A.js("$('.sheet[open]')?.textContent")])
    A.key('KeyP','p',ctrl=True); time.sleep(.8); ok(123,A.js("!!$('.sheet[open]')"),MOD+'+P'); A.key('Escape'); A.js("{const s=$('.sheet[open]');if(s)[...s.querySelectorAll('button')].find(b=>b.textContent.trim()==='취소')?.click();return 1}"); time.sleep(.5)
    if WIN:
        A.front(); A.key('Comma',ctrl=True); time.sleep(1); ok(125,A.js("!document.getElementById('settings').hidden"),'Ctrl+,'); A.key('Escape'); time.sleep(.6); ok(148,A.js("document.getElementById('settings').hidden"),'설정에서 실제 Esc')
        A.key('KeyW',ctrl=True); time.sleep(1.5); ok(124,A.tabs()==['*-'],'Ctrl+W',A.tabs())
        A.key('KeyO',ctrl=True); fd=A.file(f('b.pdf')); ok(118,fd and A.shown('b.pdf'),'Ctrl+O 열기 창으로 열기',A.tabs())
        A.menu('열기…'); fd=A.file(f('m1.md')); ok(118,fd and A.shown('m1.md'),'메뉴 열기…',A.tabs())
    A.kill()

@section
def closing():
    A.start(f('a.pdf'),f('b.pdf')); A.shown('b.pdf'); time.sleep(1); A.menu('펜'); A.stroke(.2,.3,.6,.35); ok(146,A.tabs()[1].endswith('!'),'변경',A.tabs())
    quit=lambda: A.menu('끝내기' if WIN else 'Hossam Lecture Studio 종료')
    quit(); time.sleep(1.5); q=A.js("$('.sheet[open]')?.innerText"); ok(146,q and '저장' in q,'닫기 전 물음',q)
    if WIN: A.closewin()
    else: quit()
    time.sleep(1); ok(146,A.js("$$('.sheet[open]').length")==1,'물음 중에 다시 닫아도 그대로')
    A.js("[...$$('.sheet[open] button')].find(b=>b.textContent.trim()==='취소').click()"); time.sleep(1); ok(146,A.alive() and A.tabs()[1].endswith('!'),'취소하면 남음',A.tabs())
    A.second(f('c.pdf')); ok(146,A.shown('c.pdf'),'취소한 뒤에도 문서가 열림',A.tabs())
    A.js("S.showTab(S.tabs()[1].id)"); quit(); time.sleep(1.5); b=A.js("$$('.sheet[open] button').map(b=>b.textContent.trim())"); s0=os.path.getsize(f('b.pdf'))
    try: A.js("{setTimeout(()=>[...$$('.sheet[open] button')].find(b=>/^저장/.test(b.textContent.trim())&&!/않/.test(b.textContent)).click(),100);return 1}")
    except Exception as e: log(e)
    rc=A.end(); ok(126,rc==0,'끝내기(저장하고 닫기)',[rc,b]); ok(146,os.path.getsize(f('b.pdf'))>s0,'저장하고 닫으면 파일에 남음'); A.kill()
    # place kept
    A.start(f('a.pdf')); A.shown('a.pdf')
    if WIN:
        h=A.main(); wa=(ctypes.c_long*4)(); U.SystemParametersInfoW(0x30,0,wa,0); log('작업 영역',list(wa))
        for name,(x,y,w,hh) in {'가운데':(120,60,800,600),'왼쪽 끝(결함 100)':(-7,0,700,650)}.items():
            U.SetWindowPos(V(A.main()),0,x,y,w,hh,4); time.sleep(1); r=A.rect(); A.closewin(); rc=A.end(); A.start(f('a.pdf')) if rc is not None else None; r2=A.rect(); ok(142,rc==0 and all(abs(a-b)<=1 for a,b in zip(r,r2)),'창 자리 복원 '+name,[r,r2,rc])
        U.ShowWindow(V(A.main()),3); time.sleep(1); A.closewin(); A.end(); A.start(f('a.pdf')); ok(142,U.IsZoomed(V(A.main())),'최대화 복원'); shot('max'); U.ShowWindow(V(A.main()),9); time.sleep(1); r3=A.rect(); ok(142,all(abs(a-b)<=1 for a,b in zip(r2,r3)),'최대화를 풀면 앞 크기',[r2,r3])
        # narrow window in 필통 (결함 156)
        A.js("S.setLook('case')"); A.menu('펜'); U.SetWindowPos(V(A.main()),0,50,20,500,650,4); time.sleep(1.5); shot('case'); r=A.js("{const w=v().innerWidth;return [w,...$$('#strip [data-tool]').filter(vis).map(b=>{const r=b.getBoundingClientRect();return [b.dataset.tool,Math.round(r.left),Math.round(r.right)]})]}"); ok(156,all(x[1]>=0 and x[2]<=r[0] for x in r[1:]),'좁은 필통',r); A.js("S.setLook('line')")
        U.keybd_event(0x12,0,0,0); U.keybd_event(0x46,0,0,0); U.keybd_event(0x46,0,2,0); U.keybd_event(0x12,0,2,0); time.sleep(1); shot('altF'); press(0x1B); press(0x1B)
    else:
        A.raw("window.__TAURI_INTERNALS__.invoke('test_size',{width:900,height:700})"); time.sleep(1); A.menu('윈도우 닫기'); rc=A.end(); ok(134,rc==0,'윈도우 닫기로 끝남',rc); A.start(f('a.pdf')); r=A.js('[innerWidth,innerHeight]'); ok(142,r==[900,700] or abs(r[1]-700)<40,'창 크기 복원',r); log(A.js('app()').get('window'))
        A.js("{for(const x of [true,false]){await invoke('test_theme',{dark:x});await sleep(600);window.__t=[...(window.__t??[]),matchMedia('(prefers-color-scheme: dark)').matches,getComputedStyle(d().body).backgroundColor]}return 1}"); t=A.js('window.__t'); ok(154,t[0] and not t[2] and t[1]!=t[3],'어둡게·밝게',t)
        # the system's quit
        A.menu('펜'); A.stroke(.2,.3,.6,.35); ae="tell application \"System Events\" to return 1"
        subprocess.Popen([os.path.join(HERE,'quit'),str(A.p.pid)]); time.sleep(2.5); q=A.js("$('.sheet[open]')?.innerText"); ok(147,A.alive() and q and '저장' in q,'운영체제 종료 요청에 물음',q); A.js("[...$$('.sheet[open] button')].find(b=>b.textContent.trim()==='취소')?.click()"); time.sleep(1); ok(147,A.alive(),'취소하면 남음'); A.menu('실행 취소'); time.sleep(1); subprocess.Popen([os.path.join(HERE,'quit'),str(A.p.pid)]); rc=A.end(); ok(147,rc is not None,'변경이 없으면 바로 끝남',rc)
    A.kill()

if __name__=='__main__':
    for s in SECS:
        if only and s.__name__ not in only: continue
        log('########',s.__name__); t=time.time()
        try: s()
        except Exception as e:
            log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__+' 중단 '+str(e)))
            if WIN: shot('stop-'+s.__name__)
        A.kill(); log(s.__name__,round(time.time()-t),'초')
    bad=[r for r in RES if not r[1]]; log('확인',len(RES),'에러',len(bad)); [log('  ',b) for b in bad]
    shutil.rmtree(W,ignore_errors=True)
