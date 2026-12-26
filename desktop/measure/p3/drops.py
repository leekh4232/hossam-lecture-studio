from tabs import *
def go(kind,x,pause):
    A.start(f(x)); A.shown(x); time.sleep(1)
    A.js("{window.__ev=[];const w=v();for(const t of ['dragenter','dragover','drop'])w.addEventListener(t,e=>window.__ev.push(t+':'+(e.target.id||e.target.tagName)),true);w.addEventListener('message',e=>{if(e.data?.kind==='drag')window.__ev.push('bridge')});return 1}")
    c=A.page(); data={'items':[],'files':[f('c.pdf')],'dragOperationsMask':1}; pe=[]
    for t in ['dragEnter']+['dragOver']*6+['drop']: c.do('Input.dispatchDragEvent',type=t,x=400+len(pe),y=350,data=data); time.sleep(pause); pe.append(A.js("$('#doc')?.style.pointerEvents??null"))
    time.sleep(2.5); log(kind,x,pause,A.tabs(),A.js('window.__ev'),pe); A.kill()
go('끌기','h1.html',.3); go('끌기','h1.html',.08); go('끌기','a.pdf',.3)
A.start(f('a.pdf')); A.shown('a.pdf'); A.settings('창과 탭'); A.js("row('AI 연결(MCP)').querySelector('.tog').click()"); time.sleep(1.5); A.unsettle(); k=A.js("app()")['mcpKey']; A.drop(*[f(x) for x in ('c.pdf','h1.html','m1.md','b.pdf')]); time.sleep(1); n0=loaded(); t0=A.tabs()
def ask(name,args={}):
    q=urllib.request.Request('http://127.0.0.1:47615/mcp',json.dumps({'jsonrpc':'2.0','id':1,'method':'tools/call','params':{'name':name,'arguments':args}}).encode(),{'Authorization':'Bearer '+k,'Content-Type':'application/json','Accept':'application/json, text/event-stream'}); return urllib.request.urlopen(q,timeout=30).read().decode()
l=ask('viewer_tabs'); r=[ask('viewer_read',{'tab':i})[:160] for i in (2,3,4)]; ok(303,'c.pdf' in l and 'Page' in r[0] and not any('isError":true' in x for x in r) and A.tabs()==t0,'AI가 잠든 탭 셋(pdf, html, md)을 읽음, 보이는 탭은 그대로',[n0,loaded(),t0,r]); A.kill()
log('확인',len(RES),'에러',len([r for r in RES if not r[1]]))
