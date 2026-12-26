from tabs import *
def go(kind,x,pause):
    A.start(f(x)); A.shown(x); time.sleep(1)
    A.js("{window.__ev=[];const w=v();for(const t of ['dragenter','dragover','drop'])w.addEventListener(t,e=>window.__ev.push(t+':'+(e.target.id||e.target.tagName)),true);w.addEventListener('message',e=>{if(e.data?.kind==='drag')window.__ev.push('bridge')});return 1}")
    c=A.page(); data={'items':[],'files':[f('c.pdf')],'dragOperationsMask':1}; pe=[]
    for t in ['dragEnter']+['dragOver']*6+['drop']: c.do('Input.dispatchDragEvent',type=t,x=400+len(pe),y=350,data=data); time.sleep(pause); pe.append(A.js("$('#doc')?.style.pointerEvents??null"))
    time.sleep(2.5); log(kind,x,pause,A.tabs(),A.js('window.__ev'),pe); A.kill()

# a real drag by the mouse, from a folder's window
def real(x):
    A.start(f(x)); A.shown(x); g=os.path.join(W,'one'); os.makedirs(g,exist_ok=True); shutil.copy(f('c.pdf'),g); h=A.main(); U.SetWindowPos(V(h),0,500,0,520,700,4); subprocess.Popen(['explorer',g]); time.sleep(4)
    at=powershell("Add-Type -A UIAutomationClient,UIAutomationTypes; $r=[Windows.Automation.AutomationElement]::RootElement; $w=$r.FindAll('Children',[Windows.Automation.Condition]::TrueCondition)|?{$_.Current.ClassName -eq 'CabinetWClass'}|select -First 1; $w.Current.NativeWindowHandle; $w.GetCurrentPattern([Windows.Automation.WindowPattern]::Pattern).SetWindowVisualState('Normal'); $w.GetCurrentPattern([Windows.Automation.TransformPattern]::Pattern).Move(0,0); $w.GetCurrentPattern([Windows.Automation.TransformPattern]::Pattern).Resize(480,600); sleep 1; $w.FindAll('Descendants',(New-Object Windows.Automation.PropertyCondition([Windows.Automation.AutomationElement]::ControlTypeProperty,[Windows.Automation.ControlType]::ListItem)))|?{$_.Current.Name -like 'c*'}|select -First 1|%{$b=$_.Current.BoundingRectangle; [int]($b.X+30); [int]($b.Y+$b.Height/2)}").split()
    log('탐색기',at); shot('explorer-'+x)
    if len(at)<3: return ok(143,False,'탐색기에서 파일을 찾지 못함 '+x,at)
    X,Y=int(at[1]),int(at[2]); U.SetCursorPos(X,Y); time.sleep(.3); U.mouse_event(2,0,0,0,0); time.sleep(.3)
    for i in range(1,41): U.SetCursorPos(X+(760-X)*i//40,Y+(420-Y)*i//40); U.mouse_event(1,0,0,0,0); time.sleep(.03)
    for i in range(20): U.SetCursorPos(760+i%3,420+i%3); time.sleep(.05)
    shot('over-'+x); U.mouse_event(4,0,0,0,0); time.sleep(3); shot('dropped-'+x); ok(143,A.tabs()==[x,'*c.pdf'],'탐색기에서 마우스로 끌어 놓기 '+x,A.tabs()); A.kill(); U.PostMessageW(V(int(at[0])),0x10,0,0); time.sleep(1)
for x in ('a.pdf','h1.html'):
    try: real(x)
    except Exception as e: log('**중단',x,traceback.format_exc()[-500:]); A.kill()

A.start(f('a.pdf')); A.shown('a.pdf'); A.settings('창과 탭'); A.js("row('AI 연결(MCP)').querySelector('.tog').click()"); time.sleep(1.5); A.unsettle(); k=A.js("app()")['mcpKey']; A.drop(*[f(x) for x in ('c.pdf','h1.html','m1.md','b.pdf')]); time.sleep(1); n0=loaded(); t0=A.tabs()
def ask(name,args={}):
    q=urllib.request.Request('http://127.0.0.1:47615/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':name,'arguments':args}}).encode(),{'Authorization':'Bearer '+k,'Content-Type':'application/json','Accept':'application/json, text/event-stream'}); return urllib.request.urlopen(q,timeout=30).read().decode()
l=ask('viewer_tabs'); r=[ask('viewer_read',{'tab':i})for i in (2,3,4)]; ok(303,'c.pdf' in l and 'Page' in r[0] and 'apple' in r[1] and 'apple' in r[2] and not any('isError":true' in x for x in r) and A.tabs()==t0,'AI가 잠든 탭 셋(pdf, html, md)을 읽음, 보이는 탭은 그대로',[n0,loaded(),t0,[x[:110] for x in r]]); A.kill()
log('확인',len(RES),'에러',len([r for r in RES if not r[1]]))
