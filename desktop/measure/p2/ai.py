from lib import *
REAL=os.path.expanduser('~') if WIN else ''
def fake(d,name,win=False):
    os.makedirs(d,exist_ok=True); p=os.path.join(d,name+('.cmd' if WIN else ''))
    open(p,'w').write('@echo off\r\necho %CD%>"%~dp0'+name+'.ran"\r\necho %*>>"%~dp0'+name+'.ran"\r\n' if WIN else f'#!/bin/sh\npwd > "{p}.ran"\n')
    if not WIN: os.chmod(p,0o755)
    return p
def t_pick(a):
    """291 292"""
    home=a.home or os.environ['USERPROFILE']; bins=os.path.join(os.environ['APPDATA'],'npm') if WIN else os.path.join(home,'.local/bin')
    for n in ('claude','codex','gemini','copilot') if WIN else ('gemini','copilot'): fake(bins,n)
    cop=os.path.join(home,'.copilot'); os.makedirs(cop,exist_ok=True); open(os.path.join(cop,'mcp-config.json'),'w').write('{"mcpServers":{"남의것":{"command":"x"}},"other":1}')
    cod=os.path.join(home,'.codex'); os.makedirs(cod,exist_ok=True); open(os.path.join(cod,'config.toml'),'w',encoding='utf-8').write('# 주석\nmodel = "a"\n\n[mcp_servers.other]\ncommand = "y"\n')
    ge=os.path.join(home,'.gemini'); os.makedirs(ge,exist_ok=True); open(os.path.join(ge,'settings.json'),'w').write('{깨진')
    a.start(); a.put('app','mcpPort',a.port); a.open(a.f('웹','가.html')); f=a.invoke('ai_find'); ok(292,'설치된 AI 찾기',{'gemini','copilot'}<={x['id'] for x in f},f)
    def talk(id=None):
        a.js("(P.unanswer(),P.answer('message','Ok'),P.said.length=0,P.click([...P.d().querySelectorAll('button')].find(b=>/AI와 대화/.test(b.title+b.ariaLabel+b.textContent))),1)")
        d=a.js("P.wait(()=>{const d=document.querySelector('.hv-pick[open]');return d&&d.querySelector('.list')&&d.textContent.replace(/\\s+/g,' ')},25000)")
        if id is None: a.js("(document.querySelector('.hv-pick [value=cancel]').click(),1)"); return d
        i=[x['id'] for x in f].index(id); a.js(f"(document.querySelectorAll('.hv-pick input')[{i}].checked=true,document.querySelector('.hv-pick [value=start]').click(),1)"); a.js("P.wait(()=>P.said.length||!document.querySelector('.hv-pick'),30000)"); time.sleep(2.5); return a.js("P.said")
    d=talk(); ok(291,'AI 고르기 창과 취소',d and 'Gemini' in d and a.js("!document.querySelector('.hv-pick')"),d); s=a.invoke('mcp_state'); ok(291,'누르면 AI 연결이 켜짐',s['on'])
    r=talk('copilot'); j=json.load(open(os.path.join(cop,'mcp-config.json'),encoding='utf-8')); e=j['mcpServers'].get('hossam-lecture-studio') or {}; ok(292,'Copilot 설정에 넣고 남의 것은 둠',e.get('type')=='local' and e.get('tools')==['*'] and e['args'][0]=='--mcp-stdio' and '남의것' in j['mcpServers'] and j['other']==1,{k:v for k,v in e.items() if k!='env'},r)
    if WIN: x=until(lambda: open(os.path.join(bins,'copilot.ran'),encoding='mbcs').read(),25); ok(292,'npm의 .cmd CLI가 문서 폴더에서 시작(67)',x and x.splitlines()[0].strip().endswith(('웹','?\\?')),x)
    else:
        c=os.path.join(a.top,'last.command'); x=until(lambda: os.path.exists(c) and open(c).read(),8); os.system(f'env -i HOME="{a.home}" PATH=/usr/bin:/bin sh "{c}"'); y=open(os.path.join(bins,'copilot.ran')).read().strip(); ok(292,'CLI가 터미널에서 문서 폴더로 시작',y.endswith('/웹'),y,a.opened()[-1:])
    r=talk('gemini'); ok(292,'읽을 수 없는 설정은 그대로 두고 알림',open(os.path.join(ge,'settings.json')).read()=='{깨진' and any('고치지 않았' in x[1] for x in r),r)
    r=talk('codex') if 'codex' in [x['id'] for x in f] else None
    if r is not None: t=open(os.path.join(cod,'config.toml'),encoding='utf-8').read(); ok(292,'Codex 설정에 넣고 주석과 남의 것은 둠','# 주석' in t and '[mcp_servers.other]' in t and '[mcp_servers.hossam-lecture-studio]' in t,r)
    r=talk('claude') if 'claude' in [x['id'] for x in f] else None
    if r is not None:
        p=os.path.join(home,'.claude.json') if WIN else os.path.join(home,'Library/Application Support/Claude/claude_desktop_config.json'); j=json.load(open(p,encoding='utf-8')); e=j['mcpServers']['hossam-lecture-studio']; ok(292,'Claude 설정에 넣음',e['args'][1]==str(a.port),{k:v for k,v in e.items() if k!='env'},r)
        env={**a.env,**e['env'],'HV_TEST_EVAL':''}; p=subprocess.run([e['command'],*e['args']],input=json.dumps({'jsonrpc':'2.0','id':3,'method':'tools/call','params':{'name':'viewer_tabs','arguments':{}}})+'\n',capture_output=True,text=True,encoding='utf-8',env=env,timeout=30); ok(292,'적은 설정 그대로 켜면 앱에 닿음','가.html' in p.stdout,p.stdout[:200])
    if not WIN: log('연 것',a.opened())
