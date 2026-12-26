# 시험용 가짜 구글(이 컴퓨터 안에서만): python google.py <포트> <비밀 폴더>
import sys,os,json,re,time,threading,base64,hashlib,urllib.parse,urllib.request
from http.server import ThreadingHTTPServer,BaseHTTPRequestHandler
port,kept=int(sys.argv[1]),sys.argv[2]; S={'videos':[],'log':[],'slow':1,'cover':2,'chal':None,'expired':1}
def say(*a): print(*a,flush=True)
class H(BaseHTTPRequestHandler):
    protocol_version='HTTP/1.1'
    def log_message(s,*a): pass
    def out(s,code,v=None,**h):
        b=json.dumps(v).encode() if v is not None else b''
        s.send_response(code); [s.send_header(k.replace('_','-'),x) for k,x in h.items()]; s.send_header('Content-Length',str(len(b))); s.end_headers(); s.wfile.write(b)
    def go(s):
        body=s.rfile.read(int(s.headers.get('Content-Length') or 0)); p=s.path; say(s.command,p.split('?')[0],s.headers.get('Content-Range',''),len(body))
        if '/token' in p:
            f=dict(urllib.parse.parse_qsl(body.decode()))
            if f['grant_type']=='authorization_code': say('PKCE',base64.urlsafe_b64encode(hashlib.sha256(f['code_verifier'].encode()).digest()).decode().rstrip('=')==S['chal'])
            return s.out(200,{'access_token':'a','expires_in':3599,'refresh_token':'r','scope':S.get('scope','')})
        if '/revoke' in p: return s.out(200,{})
        if s.headers.get('Authorization')!='Bearer a': return s.out(401,{'error':{'errors':[{'reason':'authError'}]}})
        if '/channels' in p:
            if S['expired']: S['expired']=0; say('401을 한 번 줌'); return s.out(401,{'error':{'errors':[{'reason':'authError'}]}})
            return s.out(200,{'items':[{'id':'UC1','snippet':{'title':'시험 채널'}}]})
        if s.command=='POST' and p.startswith('/upload/youtube/v3/videos'):
            S['about']=json.loads(body); say('소개',json.dumps(S['about'],ensure_ascii=False)); return s.out(200,None,Location='https://youtube.googleapis.com/upload/youtube/v3/videos?upload_id=x')
        if s.command=='PUT' and p.startswith('/upload/'):
            r=s.headers['Content-Range']
            if r.startswith('bytes */'): return s.out(308)
            if S['slow']: S['slow']=0; time.sleep(6); return s.close_connection
            S['videos'].append({'id':'video0','status':{**S['about']['status'],'uploadStatus':'uploaded','embeddable':True}}); return s.out(201,S['videos'][-1])
        if s.command=='GET' and p.startswith('/youtube/v3/videos'): return s.out(200,{'items':S['videos']})
        if s.command=='PUT' and p.startswith('/youtube/v3/videos'): S['videos'][0]['status']['privacyStatus']=json.loads(body)['status']['privacyStatus']; say('공개 상태',S['videos'][0]['status']); return s.out(200,{})
        if '/thumbnails/set' in p:
            if S['cover']: S['cover']-=1; return s.out(403,{'error':{'errors':[{'reason':'forbidden'}]}})
            return s.out(200,{})
        if '/captions' in p: return s.out(200,{})
        s.out(404,{})
    do_GET=do_POST=do_PUT=go
def browser():
    f=os.path.join(kept,'browse')
    while True:
        time.sleep(.2)
        if os.path.exists(f):
            u=open(f).read(); os.remove(f); q=dict(urllib.parse.parse_qsl(urllib.parse.urlparse(u).query)); say('브라우저',u.split('?')[0],sorted(q))
            if 'state' in q:
                S['chal']=q['code_challenge']; S['scope']=q['scope']
                try: say('틀린 state',urllib.request.urlopen(q['redirect_uri']+'/?code=x&state=wrong',timeout=3).status)
                except Exception as e: say('틀린 state',repr(e))
                say('돌아옴',urllib.request.urlopen(q['redirect_uri']+'/?'+urllib.parse.urlencode({'code':'c','state':q['state']})).status)
threading.Thread(target=browser,daemon=True).start(); ThreadingHTTPServer(('127.0.0.1',port),H).serve_forever()
