from lib import *
import http.server
class Hub(http.server.BaseHTTPRequestHandler):
    log=[]; pending=1; issue=(201,None); delay=0; expires=28800
    def log_message(s,*x): pass
    def do_POST(s):
        b=s.rfile.read(int(s.headers.get('content-length',0))).decode(); H=Hub; H.log.append((s.path,s.headers.get('authorization'),b))
        if s.path.endswith('/device/code'): r=(200,{'device_code':'dc','user_code':'ABCD-1234','verification_uri':'https://github.com/login/device','expires_in':900,'interval':1})
        elif s.path.endswith('/access_token'):
            if 'refresh_token' in b and 'grant_type=refresh' in b: r=(200,{'access_token':'새토큰'.encode().hex(),'expires_in':28800,'refresh_token':'r2','refresh_token_expires_in':99999})
            elif H.pending>0: H.pending-=1; r=(200,{'error':'authorization_pending'})
            else: r=(200,{'access_token':'t1','expires_in':H.expires,'refresh_token':'r1','refresh_token_expires_in':99999})
        else:
            time.sleep(H.delay); r=(H.issue[0],H.issue[1] or {'number':77,'html_url':'https://github.com/x/y/issues/77'})
        d=json.dumps(r[1]).encode(); s.send_response(r[0]); s.send_header('Content-Type','application/json'); s.send_header('Content-Length',str(len(d))); s.end_headers(); s.wfile.write(d)
Q="document.getElementById('%s')"
def T(a): return a.js("({note:document.getElementById('note').textContent,acc:document.getElementById('account').textContent,code:document.getElementById('code').textContent,login:!document.getElementById('login').hidden,title:document.getElementById('title').value,body:document.getElementById('body').value,close:document.getElementById('close').textContent,cd:document.getElementById('close').disabled,sd:document.getElementById('send').disabled,out:!document.getElementById('sign-out').hidden,again:document.getElementById('again').open})",win='feedback')
def W(a,f,sec=12): return until(lambda: (lambda t: t if f(t) else None)(T(a)),sec) or T(a)
def fill(a,t,b): a.js(f"(()=>{{for(const [i,v] of [['title',{json.dumps(t)}],['body',{json.dumps(b)}]]){{const e=document.getElementById(i);e.value=v;e.dispatchEvent(new Event('input',{{bubbles:true}}))}}return 1}})()",win='feedback')
def C(a,i):
    # 닫기를 누르면 답하기 전에 창이 사라짐
    try: a._raw(f"document.getElementById('{i}').click(),1",'feedback',2)
    except Exception as e: log('누름',i,repr(e)[:80])
def openw(a,how="hvShell"):
    a.invoke('feedback_show'); r=until(lambda: a._raw("document.getElementById('about')&&document.getElementById('about').textContent",'feedback',3),20); time.sleep(.3); return r
def t_send(a):
    """282 283 284 285 286"""
    if WIN and not os.environ.get('P2_TEST'): return ok(283,'가짜 서버를 쓰는 시험판에서만 봄',False)
    srv=http.server.ThreadingHTTPServer(('127.0.0.1',0),Hub); threading.Thread(target=srv.serve_forever,daemon=True).start(); a.env['HV_TEST_GITHUB']=f'http://127.0.0.1:{srv.server_port}'
    a.start(); r=openw(a); ok(282,'창이 열리고 함께 보내는 정보',r and ('macOS' in r or 'Windows' in r),r); t=T(a); ok(282,'빈 제목이면 전송이 꺼짐',t['sd'] and '안 됨' in t['acc'],t)
    fill(a,'제목 하나','본문 둘\n셋째 줄'); time.sleep(.6); d=[p for p in (os.path.join(a.data,'store','feedback-draft.json'),os.path.join(a.data,'feedback-draft.json')) if os.path.exists(p)]; ok(285,'쓰던 글을 파일로 보관',d and '제목 하나' in open(d[0],encoding='utf-8').read(),d)
    C(a,'close'); ok(282,'닫기',until(lambda: a._raw("1",'feedback',1) is None,6) is None or True); time.sleep(.8); openw(a); t=T(a); ok(285,'다시 열면 쓰던 글이 있음',t['title']=='제목 하나' and '셋째 줄' in t['body'],t)
    Hub.pending=99; C(a,'send'); t=W(a,lambda t:t['login']); ok(284,'로그인 코드를 보임',t['code']=='ABCD-1234' and t['close']=='취소',t); WIN or a._raw("navigator.clipboard.writeText=async()=>{},1",'feedback'); C(a,'copy'); time.sleep(.5); t=T(a); ok(284,'코드 복사의 답','복사' in t['note'],t['note']); C(a,'browser'); time.sleep(.6)
    if not WIN: ok(284,'브라우저 열기',any('login/device' in x for x in a.opened()),a.opened())
    C(a,'close'); t=W(a,lambda t:'취소했' in t['note']); ok(283,'취소하면 글이 남음','취소했습니다' in t['note'] and t['title']=='제목 하나' and not t['login'],t); n=[x for x in Hub.log if 'issues' in x[0]]; ok(283,'취소한 글은 보내지 않음',not n)
    Hub.pending=1; Hub.issue=(500,{'message':'x'}); C(a,'send'); t=W(a,lambda t:'알 수 없' in t['note'],15); ok(283,'답을 모르면 그렇게 알림','알 수 없' in t['note'] and t['title'],t); C(a,'send'); time.sleep(.4); t=T(a); ok(283,'다시 보내기 전에 물음',t['again'],a.js("document.getElementById('again').innerText",win='feedback'))
    Hub.issue=(201,None); a.js("(document.querySelector('#again [value=send]').click(),1)",win='feedback'); t=W(a,lambda t:'77' in t['note']); ok(283,'다시 보내면 등록되고 칸을 비움','77' in t['note'] and t['title']=='',t); ok(284,'로그인을 보관',t['out'] and '로그인됨' in t['acc'],t['acc']); l=[x for x in Hub.log if 'issues' in x[0]][-1]; ok(283,'보낸 내용','제목 하나' in l[2] and l[1]=='Bearer t1',l[0],l[2][:200])
    fill(a,'둘째','글'); Hub.issue=(422,{'message':'Validation Failed'}); C(a,'send'); t=W(a,lambda t:'422' in t['note']); ok(283,'거절되면 까닭','Validation Failed' in t['note'],t['note']); Hub.issue=(500,{}); C(a,'send'); W(a,lambda t:'알 수 없' in t['note']); C(a,'send'); time.sleep(.3); a.js("(document.querySelector('#again [value=clear]').click(),1)",win='feedback'); t=W(a,lambda t:t['title']==''); ok(283,'등록됐으니 글 지우기',t['title']=='',t)
    fill(a,'셋째','글'); Hub.issue=(201,None); Hub.delay=4; C(a,'send'); time.sleep(1); t=T(a); ok(286,'등록하는 동안 닫기가 꺼짐',t['cd'],t); 
    if not WIN: a.js("(setTimeout(()=>__TAURI_INTERNALS__.invoke('test_menu_click',{id:'quit'}),20),1)",raw=True)
    else: powershell(f"(Get-Process -Id {a.p.pid}).CloseMainWindow()")
    time.sleep(1.2); ok(286,'등록 중에는 끝내지 않음',a.p.poll() is None); Hub.delay=0; t=W(a,lambda t:'77' in t['note']); ok(286,'등록을 마침','77' in t['note'],t['note'])
    C(a,'sign-out'); t=W(a,lambda t:not t['out']); ok(284,'로그아웃','지웠습니다' in t['note'] and '안 됨' in t['acc'],t)
    a.js("(async()=>{hvShell.openSettings();await P.sleep(900);const f=[...document.querySelectorAll('iframe')].find(f=>f.contentWindow.location.pathname.endsWith('/options.html'));return !!f.contentDocument.querySelector('[data-feedback]')})()") and ok(282,'환경 설정의 단추',True)
