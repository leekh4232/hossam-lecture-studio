from lib import *
import export
def G(a): return a.js("P.d().querySelectorAll('.hv-ink > g path, .hv-ink > g > *').length")
def drawn(a,target,**k): return a.tool('viewer_draw',steps=[{'do':'highlight','target':target,'duration_ms':200,'id':'h1'},{'do':'circle','target':target,'duration_ms':200,'id':'c1'}],**k)
def settle(a,n=1): r=until(lambda: G(a)>=n and a.js(BOX),8); time.sleep(.9); return r
BOX="(()=>{const e=[...P.d().querySelectorAll('.hv-ink > g path, .hv-ink > g > *')].map(p=>p.getBoundingClientRect()).filter(r=>r.width);if(!e.length)return null;const r=e.at(-1);return [r.x,r.y,r.width,r.height].map(Math.round)})()"
def t_http(a):
    """288 289 290"""
    a.start(); a.js("(P.unanswer(),1)"); s0=a.invoke('mcp_state'); ok(288,'처음에는 꺼짐',s0['on'] is False,{k:v for k,v in s0.items() if k!='key'})
    s=a.mcp_on(draw=False,lesson=False); ok(288,'켜면 켜진 상태와 주소',s['on'] and str(a.port) in s['url'] and not s['error'])
    init={'jsonrpc':'2.0','id':1,'method':'initialize','params':{'protocolVersion':'2025-06-18'}}
    r=a.post(init); ok(289,'키가 맞으면 200',r[0]==200 and 'hossam-lecture-studio' in r[1])
    c=dict(키없음=a.post(init,{'Authorization':None})[0],틀림=a.post(init,key='x')[0],Origin=a.post(init,{'Origin':'https://example.com'})[0],널=a.post(init,{'Origin':'null'})[0],경로=a.post(init,path='/x')[0],GET=a.post(None,method='GET')[0],깨짐=a.post(b'{')[0],알림=a.post({'jsonrpc':'2.0','method':'notifications/initialized'})[0]); ok(289,'키와 Origin 검사',list(c.values())==[401,401,403,403,404,405,400,202],c)
    n=json.loads(a.post({'jsonrpc':'2.0','id':1,'method':'tools/list'})[1])['result']['tools']; ok(289,'도구 목록',len(n)==19 or len(n)>=18,[t['name'] for t in n])
    t=a.tool('viewer_draw',steps=[]); u=a.tool('lesson_status'); ok(288,'그리기와 강의는 따로 켜야 함',not t['ok'] and not u['ok'],t['text'][:80],u['text'][:80])
    def bridge(key,*m,port=a.port):
        p=subprocess.run([a.exe,'--mcp-stdio',str(port)],input='\n'.join(json.dumps(x) for x in m)+'\n',capture_output=True,text=True,encoding='utf-8',env={**a.env,'HV_TEST_EVAL':'','LECTURE_STUDIO_MCP_KEY':key},timeout=30); return [json.loads(l) for l in p.stdout.splitlines()]
    call={'jsonrpc':'2.0','id':7,'method':'tools/call','params':{'name':'viewer_tabs','arguments':{}}}
    b=bridge(s['key'],init,{'jsonrpc':'2.0','method':'notifications/initialized'},call); ok(290,'stdio 다리',len(b)==2 and b[1]['id']==7 and not b[1]['result'].get('isError'),str(b)[:300])
    b=bridge('다른키',call); ok(290,'다른 키면 까닭을 그 번호로 답함(64)',b[0]['id']==7 and b[0]['result']['isError'] and '키' in b[0]['result']['content'][0]['text'],b)
    b=bridge(s['key'],init,call,port=47999); ok(290,'앱이 꺼져 있으면 그렇게 답함',len(b)==2 and b[1]['result']['isError'],str(b[1])[:200])
    r=a.js("(async()=>{hvShell.openSettings();await P.sleep(1200);const f=[...document.querySelectorAll('iframe')].find(f=>f.contentWindow.location.pathname.endsWith('/options.html'));const d=f.contentDocument;const e=[...d.querySelectorAll('button,[role=switch]')].filter(b=>/MCP|AI 연결/.test(b.ariaLabel||b.closest('.lrow')?.textContent||''));return e.map(b=>[b.ariaLabel||b.textContent,b.getAttribute('aria-checked')])})()"); ok(288,'환경 설정의 스위치',r and any(x[1]=='true' for x in r),r)
    a.js("hvShell.closeSettings()"); o=a.invoke('mcp_set',on=False); time.sleep(.5)
    try: a.post(init); shut=False
    except Exception: shut=True
    ok(288,'끄면 포트를 닫음',shut and not o['on']); a.mcp_on()
def t_mdread(a):
    """114 115 293~296 md"""
    if not a.p: a.start(); a.mcp_on()
    p=a.f('문서','그림글.md'); shutil.copy(a.f('글자그림.png'),a.f('문서','글자그림.png')); open(p,'w',encoding='utf-8').write('# 그림 속 글자\n\n![](글자그림.png)\n\n'+'\n\n'.join(f'문단 {i}번 글입니다.' for i in range(80))); a.open(p); a.js("P.sleep(600)")
    r=a.tool('viewer_now',picture=True); d=r['data'] or {}; log({k:v for k,v in d.items() if k!='shown_text'}); ok(293,'viewer_now의 글과 그림',r['ok'] and '문단 0번' in d['shown_text'] and any(c['type']=='image' for c in r['content'])); ok(114,'화면에 보이는 글만 줌','문단 79번' not in d['shown_text'],len(d['shown_text']))
    ok(115,'그림 속 글자','2048' in json.dumps(d.get('picture_text',''),ensure_ascii=False),d.get('picture_text'),d.get('picture_text_error'))
    g=a.tool('viewer_picture'); png=base64.b64decode(g['content'][0]['data']); open(os.path.join(HERE,'pic.png'),'wb').write(png); ok(293,'viewer_picture',png[:4]==b'\x89PNG' and len(png)>5000,len(png))
    r=a.tool('viewer_read'); ok(294,'md 원문 읽기','![](글자그림.png)' in r['data']['text']); r=a.tool('viewer_read',offset=2,limit=5); ok(294,'나눠 읽기',len(r['data']['text'])==5 and r['data']['next_offset']==7,r['data'])
    a.js("(()=>{const e=P.d().querySelectorAll('#v-doc p')[2];const s=P.v().getSelection();s.selectAllChildren(e);return 1})()"); r=a.tool('viewer_selection'); ok(295,'고른 글','문단 1번' in r['data']['selected'],r['data'])
    a.open(a.f('웹','가.html')); r=a.tool('viewer_tabs'); ok(295,'탭 목록',[t['name'] for t in r['data']['tabs']]==['그림글.md','가.html'] and r['data']['tabs'][1]['shown'],r['data'])
    r=a.tool('viewer_read',tab=1); ok(294,'다른 탭 읽기','문단 79번' in r['data']['text']); r=a.tool('viewer_read',tab=9); ok(294,'없는 탭',not r['ok'],r['text']); r=a.tool('viewer_go',to='next'); ok(296,'쪽이 없는 문서는 까닭',not r['ok'],r['text'])
    r=a.tool('viewer_now'); ok(114,'html 화면 글','찾을글' in r['data']['shown_text'] and '15절' not in r['data']['shown_text']); r=a.tool('viewer_read'); ok(294,'html 본문','15절' in r['data']['text'])
def t_draw(a):
    """116 297"""
    if not a.p: a.start(); a.mcp_on(); a.open(a.f('웹','가.html'))
    r=drawn(a,{'text':'찾을글'}); ok(297,'html에 그림',r['ok'] and settle(a),r['text'][:200]); b=a.js(BOX); a.js("P.page('scrollTo(0,60)')"); time.sleep(.6); c=a.js(BOX); ok(116,'html 스크롤을 따라감',b and c and abs(b[1]-60-c[1])<=3,b,c); a.js("P.page('scrollTo(0,0)')")
    r=a.tool('viewer_erase',ids=['h1']); n=G(a); r2=a.tool('viewer_erase'); time.sleep(.3); ok(297,'골라 지우기와 모두 지우기',r['ok'] and n>0 and G(a)==0,r['text'][:100])
    r=a.tool('viewer_draw',steps=[{'do':'underline','target':{'text':'본문'},'duration_ms':100}]); ok(116,'여럿이면 자리 목록',not r['ok'] or 'nth' in r['text'],r['text'][:200]); r=drawn(a,{'text':'없는글자'}); ok(116,'없으면 까닭',not r['ok'],r['text'][:120])
    r=a.tool('viewer_draw',steps=[{'do':'box','target':{'picture':1},'duration_ms':200},{'do':'arrow','target':{'text':'찾을글'},'duration_ms':3000,'start_ms':3000}]); time.sleep(.8); r3=a.tool('viewer_draw_stop'); ok(297,'그림 둘레 네모, 멈추기',r['ok'] and r3['ok'] and r3['data']['cancelled'],r3['data']); a.tool('viewer_erase')
    p=a.f('문서','가.md'); a.open(p); a.js("P.sleep(1000)"); r=drawn(a,{'text':'고유어휘'}); ok(297,'md에 그림',r['ok'] and settle(a),r['text'][:120]); b=a.js(BOX); t=open(p,encoding='utf-8').read(); open(p,'w',encoding='utf-8').write(t.replace('첫 문단입니다.','새 문단.\n\n첫 문단입니다.')); time.sleep(2.2); c=a.js(BOX); ok(116,'md의 글이 밀리면 따라감',b and c and c[1]-b[1]>15,b,c); a.tool('viewer_erase')
    r=a.tool('viewer_draw',steps=[{'do':'highlight','target':{'text':'$\\bar{x} = \\frac{1}{n}\\sum x_i$'},'duration_ms':200}]); ok(116,'수식을 글로 찾음',r['ok'] and settle(a),r['text'][:160]); a.tool('viewer_erase')
def t_deck(a):
    """296 297 114 Slidev"""
    if not a.p: a.start(); a.mcp_on()
    export.slides(a,a.f('덱','slides.md')); S=lambda: a.js("P.d().body.dataset.slide")
    q=[a.tool('viewer_go',**k) for k in ({'to':'last'},{'to':'first'},{'page':3},{'to':'prev'},{'page':9})]; ok(296,'덱의 쪽 넘기기',[x['ok'] for x in q]==[True]*4+[False],[(x['data'] or {}).get('page') for x in q],q[4]['text'])
    a.tool('viewer_go',page=1); time.sleep(.5); r=a.tool('viewer_now'); ok(114,'덱 화면 글',r['data']['page']==1 and r['data']['pages']==4 and '첫쪽의 글' in r['data']['shown_text'],r['data']); r=a.tool('viewer_read'); ok(294,'덱의 원문','마지막쪽의 글' in r['data']['text'],r['data']['text'][:300])
    r=drawn(a,{'text':'첫쪽의 글'},page=1); ok(297,'슬라이드에 그림',r['ok'] and settle(a),r['text'][:120]); b=a.js(BOX); a.js("P.menu('next')"); time.sleep(1); ok(297,'쪽이 바뀌면 지워짐',G(a)==0)
def t_lesson(a):
    """298 97"""
    if not a.p: a.start(); a.mcp_on()
    for k in ('md','html','덱'):
        r=a.tool('lesson_check',path=a.f('강의-'+k)); ok(298,f'lesson_check {k}',r['ok'] and r['data']['ok'],r['text'][:260])
    r=a.tool('lesson_check',path=a.f('없음')); ok(298,'없는 강의',not r['ok'],r['text'][:80])
    r=a.tool('lesson_play',path=a.f('강의-md')); time.sleep(1); ok(298,'lesson_play',r['ok'],r['text'][:200]); r=a.tool('lesson_stop'); ok(298,'lesson_stop',r['ok'],r['text'][:200])
    r=a.js("(async()=>{const f=[...P.d().querySelectorAll('iframe')].map(x=>x.src.slice(-60));return f})()"); log('강의 화면의 틀',r)
    for k in ('md','덱'):
        r=a.tool('lesson_make',path=a.f('강의-'+k)); s=until(lambda: (lambda x: x if x['state']!='making' else None)(a.tool('lesson_status')['data']),60); ok(298,f'lesson_make와 lesson_status {k}',r['ok'] and s and s['state']=='done' and os.path.exists(s['video']),s or r['text'][:200])
        if s and s.get('video') and os.path.exists(s['video']): shutil.copy(s['video'],os.path.join(HERE,f'last-{"md" if k=="md" else "deck"}.mp4'))
def t_draft(a):
    """299"""
    if not a.p: a.start(); a.mcp_on()
    d=a.f('초안'); r=a.tool('draft_guide',path=d); ok(299,'draft_guide',r['ok'] and '더 짧게' in r['text']); r=a.tool('draft_check',path=d); ok(299,'draft_check',r['ok'],r['text'][:260]); r=a.tool('draft_status',path=d); ok(299,'draft_status',r['ok'] and not r['data']['approved'] and r['data']['notes'],r['text'][:300])
    r=a.tool('draft_open',path=d); ok(299,'draft_open',r['ok'] and a.js("!!P.v().hvDraft"),r['text'][:120]); r=a.tool('draft_make',path=d); ok(299,'draft_make는 승인 전이면 거절',not r['ok'] and '승인' in r['text'],r['text'][:120])
