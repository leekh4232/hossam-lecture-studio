# Times the voices of the built app on this computer: python voice.py <exe> <draft folder>
import sys,os,json,time,socket,struct,base64,subprocess,urllib.request,threading
sys.stdout.reconfigure(encoding='utf-8',errors='replace')
EXE,DRAFT=map(os.path.abspath,sys.argv[1:3])
def log(*a): print(time.strftime('%H:%M:%S'),*a,flush=True)
class CDP:
    def __init__(s,url):
        host,path=url[5:].split('/',1); h,p=host.split(':'); s.s=socket.create_connection((h,int(p)),20); s.s.settimeout(60); s.n=0
        s.s.sendall(f'GET /{path} HTTP/1.1\r\nHost: {host}\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: {base64.b64encode(os.urandom(16)).decode()}\r\nSec-WebSocket-Version: 13\r\n\r\n'.encode())
        b=b''
        while b'\r\n\r\n' not in b: b+=s.s.recv(1)
    def rd(s,n):
        b=b''
        while len(b)<n:
            c=s.s.recv(n-len(b))
            if not c: raise EOFError
            b+=c
        return b
    def recv(s):
        out=b''
        while True:
            a,l=s.rd(2); l&=127
            if l==126: l=struct.unpack('>H',s.rd(2))[0]
            elif l==127: l=struct.unpack('>Q',s.rd(8))[0]
            out+=s.rd(l)
            if a&0x80: return json.loads(out)
    def do(s,method,**p):
        s.n+=1; d=json.dumps({'id':s.n,'method':method,'params':p}).encode(); m=os.urandom(4); l=len(d)
        head=b'\x81'+(bytes([0x80|l]) if l<126 else b'\xfe'+struct.pack('>H',l) if l<65536 else b'\xff'+struct.pack('>Q',l))
        s.s.sendall(head+m+bytes(c^m[i&3] for i,c in enumerate(d)))
        while True:
            r=s.recv()
            if r.get('id')==s.n: return r.get('result') or r
def targets(): return json.load(urllib.request.urlopen('http://127.0.0.1:9333/json',timeout=10))
_c=None
def page(match='tauri.localhost'):
    for t in targets():
        if t['type']=='page' and match in t['url'] and 'webSocketDebuggerUrl' in t: return CDP(t['webSocketDebuggerUrl'])
def js(code):
    """앱의 창 화면에서 돌림. 약속(Promise)은 기다림"""
    global _c
    for again in (0,1):
        try:
            if not _c: _c=page()
            r=_c.do('Runtime.evaluate',expression=code,awaitPromise=True,returnByValue=True,userGesture=True)
            if 'exceptionDetails' in r: return '예외 '+r['exceptionDetails'].get('exception',{}).get('description',str(r))[:300]
            return r.get('result',{}).get('value')
        except (OSError,EOFError,AttributeError):
            _c=None
            if again: raise

F="[...document.querySelectorAll('iframe')].find(f=>f.checkVisibility({visibilityProperty:true,opacityProperty:true})).contentWindow"
FD=F+".document"
def tap(name,where=FD,wait=2):
    r=js(f"(()=>{{const e=[...{where}.querySelectorAll('button')].find(e=>{{const c=e.cloneNode(true);c.querySelectorAll('kbd').forEach(k=>k.remove());return c.textContent.trim().startsWith({json.dumps(name)})&&e.checkVisibility()&&!e.disabled}});if(!e)return 'none';setTimeout(()=>e.click(),0);return 'ok'}})()"); time.sleep(wait); log(name,r)
def invoke(what): return js(f"window.__TAURI_INTERNALS__.invoke({what}).then(JSON.stringify,e=>JSON.stringify(String(e)))")
env={**os.environ,'WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS':'--remote-debugging-port=9333 --mute-audio'}
p=subprocess.Popen([EXE,os.path.join(DRAFT,'draft.json')],env=env); t=time.time()
while time.time()-t<60:
    try:
        if page(): break
    except OSError: pass
    time.sleep(1)
else:
    log('not up',p.poll()); print(subprocess.run(['powershell','-c',"Get-CimInstance Win32_Process | ? {$_.Name -match 'hossam|webview2'} | % { $_.Name+' '+$_.CommandLine.Substring(0,[Math]::Min(700,$_.CommandLine.Length)) }; Get-WinEvent -FilterHashtable @{LogName='Application';StartTime=(Get-Date).AddMinutes(-4)} | select -First 8 | % { $_.ProviderName+': '+$_.Message }; Add-Type -A System.Windows.Forms,System.Drawing; $b=New-Object Drawing.Bitmap 1024,768; [Drawing.Graphics]::FromImage($b).CopyFromScreen(0,0,0,0,$b.Size); $b.Save('screen.png')"],capture_output=True,text=True,errors='replace')); sys.exit(1)
time.sleep(6); log('up',js(f"{FD}.title"))
js("void window.__TAURI_INTERNALS__.invoke('voice_models_get',{ids:['preset','hear']}).catch(e=>window.__why=String(e))"); t=time.time()
while time.time()-t<1500:
    time.sleep(3); m=json.loads(invoke("'voice_models'"))
    if not m['going']: break
log('models',round(time.time()-t),'s',{x['id']:x['ready'] for x in m['models']},m['failed'],js('window.__why'))
tap('승인…'); tap('승인',FD+".querySelector('dialog')"); tap('음성 만들기…'); js(f"{FD}.querySelector('dialog input[value=preset]').click()"); time.sleep(1); log(js(f"{FD}.querySelector('dialog').innerText.match(/[0-9]+문장을.*/)?.[0]"))
tap('만들기 시작',wait=0); t0=time.time(); seen=0; parts=os.path.join(DRAFT,'audio','.parts'); had=set(); began=t0; wrote=None
while time.time()-t0<1200:
    f=os.path.join(parts,'takes'); n=sorted(os.listdir(f)) if os.path.isdir(f) else []
    if n and (n[-1],seen) not in had: had.add((n[-1],seen)); wrote=time.time(); log('  sound',n[-1],round(wrote-began,1),'s')
    st=js("(()=>{const n="+F+".hvSpeaking.now();return JSON.stringify(n&&n.making)})()"); g=json.loads(st) if st and st!='null' else None
    if g and g['done']!=seen:
        seen=g['done']; now=time.time(); log('sentence',seen,'/',g['of'],round(now-began,1),'s, heard in',round(now-wrote,1) if wrote else None,'left by the app',g['left_ms']/1000); began=now
    if not g and time.time()-t0>8: break
    time.sleep(.1)
log('all',round(time.time()-t0,1),'s',js(f"{FD}.querySelector('#summary')?.innerText"),'last',round(time.time()-began,1))
import wave
total=0
for f in os.listdir(parts):
    if f.endswith('.wav'):
        a=wave.open(os.path.join(parts,f)); total+=a.getnframes()/a.getframerate()
log('sound made',round(total,1),'s'); p.terminate()
