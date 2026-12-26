from lib import *
import export,glob
def t_class(a):
    """107 Slidev 덱 수업 저장"""
    a.start(); 
    if not WIN or os.environ.get('P2_TEST'): a.put('app','record',{'synthetic':True,'micOn':True,'micVolume':1,'denoiseOn':False})
    export.slides(a,a.f('덱','slides.md'))
    def menu():
        if WIN: a.js("(__TAURI_INTERNALS__.invoke('plugin:event|emit_to',{target:{kind:'WebviewWindow',label:'main'},event:'menu',payload:'class'}),1)")
        else: a.invoke('test_menu_click',id='class')
    a.js("(P.unanswer(),P.answer('message.*끝내고 강의','끝내고 저장'),P.answer('message.*강의로 저장했','닫기'),P.said.length=0,1)")
    menu(); r=a.js("P.wait(()=>document.querySelector('.hv-rec-pick')?.textContent||P.said.length&&JSON.stringify(P.said),20000)"); ok(107,'마이크를 고르는 창과 복사 안내',r and '폴더' in r,(r or '')[:400])
    a.js("(document.querySelector('.hv-rec-pick [value=start]').click(),1)"); r=until(lambda: a.js("document.querySelector('.hv-class')?.checkVisibility()&&document.querySelector('.hv-class .time').textContent"),20); ok(107,'수업 저장이 시작됨',r,r,a.js("P.said"))
    time.sleep(1.2); a.js("P.tool('pen')"); a.js("P.stroke([400,300],[600,300])"); time.sleep(.5); a.js("P.menu('next')"); time.sleep(.8); a.js("P.menu('next')"); time.sleep(.8); a.js("P.stroke([400,350],[600,350])"); time.sleep(.5)
    a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); time.sleep(.8); a.js("(document.querySelector('.hv-class [value=pause]').click(),1)"); time.sleep(.8); a.js("P.menu('page:4')"); time.sleep(1)
    a.js("(document.querySelector('.hv-class [value=end]').click(),1)"); r=until(lambda: [x for x in a.js("P.said") if '강의로 저장했' in x[1]],40); ok(107,'강의로 저장',r,a.js("P.said"))
    if r:
        import re; p=r[0][1].split('\n\n')[-1].strip(); L=json.load(open(p,encoding='utf-8')); s=[(x.get('page'),x.get('click'),len(x.get('steps') or [])) for x in L['scenes']]; log(p,s); ok(107,'쪽과 클릭과 판서가 장면에 있음',[x[0] for x in s][:1]==[1] and any(x[0]==2 and (x[1] or 0)>=1 for x in s) and s[-1][0]==4 and sum(x[2] for x in s)==2,L['document'],s)
        a.mcp_on(); c=a.tool('lesson_check',path=p); ok(107,'만든 강의가 검사를 통과',c['ok'] and c['data']['ok'] or 'asks' in c['text'] or '허락' in c['text'],c['text'][:300])
def t_install(a):
    """105 Slidev 설치: 빈 앱 폴더에"""
    if not a.p: a.start()
    t0=time.time(); r=a.js("(async()=>{const s=[];const L=await __TAURI_INTERNALS__.invoke('plugin:event|listen',{event:'slidev-install',target:{kind:'Any'},handler:__TAURI_INTERNALS__.transformCallback(e=>s.push(e.payload))});try{await __TAURI_INTERNALS__.invoke('slidev_install');return ['ok',s]}catch(e){return [String(e),s]}})()",sec=170)
    cli=os.path.join(a.data,'store','..','slidev','node_modules','@slidev','cli','bin','slidev.mjs'); cli2=os.path.join(a.data,'store','slidev','node_modules','@slidev','cli','bin','slidev.mjs')
    ok(105,'앱 전용 폴더에 설치',r[0]=='ok' and (os.path.exists(cli) or os.path.exists(cli2)),round(time.time()-t0),r); ok(105,'설치 찌꺼기 없음',not any(os.path.exists(os.path.join(a.data,x,'slidev-install')) for x in ('','store')))
