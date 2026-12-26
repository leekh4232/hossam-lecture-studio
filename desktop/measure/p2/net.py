# 윈도우: 문서를 열기만 해도 다른 컴퓨터에 닿지 않는지. 자리마다 다른 이름을 넣고, 윈도우가 그 이름을 찾았는지를 DNS 기록으로 봄
from lib import *
import re
LOG='Microsoft-Windows-DNS-Client/Operational'
def asked(): return set(re.findall(r'p2-[a-z0-9-]+(?=\.example)',powershell(f"Get-WinEvent -LogName '{LOG}' -ErrorAction SilentlyContinue | % {{ $_.Message }} | Select-String 'p2-' | Out-String -Width 4000")))
def ways(k):
    """다른 컴퓨터를 가리키는 글: 이름과 주소"""
    h=lambda n: f'p2-{k}-{n}.example'
    return {'file':f'file://{h("file")}/share/a.png','file4':f'file:////{h("file4")}/share/a.png','file5':f'file://///{h("file5")}/share/a.png','unc':f'\\\\{h("unc")}\\share\\a.png','verb':f'\\\\?\\UNC\\{h("verb")}\\share\\a.png','dev':f'\\\\.\\UNC\\{h("dev")}\\share\\a.png','root':f'\\\\?\\GLOBALROOT\\Device\\Mup\\{h("root")}\\share\\a.png','enc':f'%5C%5C{h("enc")}%5Cshare%5Ca.png','encs':f'%2F%2F{h("encs")}%2Fshare%2Fa.png','encv':f'%5C%5C%3F%5CUNC%5C{h("encv")}%5Cshare%5Ca.png','sub':f'x/%5C%5C{h("sub")}%5Cshare%5Ca.png','fenc':f'file:///%5C%5C{h("fenc")}%5Cshare%5Ca.png','fver':f'file:///%5C%5C%3F%5CUNC%5C{h("fver")}%5Cshare%5Ca.png'}
def tags(k):
    o=[]
    for n,u in ways(k).items(): o.append(f'<img src="{u}">')
    for t,s in (('link','<link rel="stylesheet" href="%s">'),('script','<script src="%s"></script>'),('iframe','<iframe src="%s"></iframe>'),('video','<video src="%s" autoplay></video>'),('object','<object data="%s"></object>'),('css','<p style="background:url(\'%s\')">글</p>'),('srcset','<img srcset="%s 2x">'),('poster','<video poster="%s"></video>'),('svg','<svg><image href="%s"/></svg>'),('a','<a href="%s">링크</a>')):
        for f in ('file','enc'): o.append(s%ways(f'{k}-{t}')[f])
    return '\n\n'.join(o)
def put(a,name,text):
    p=a.f('닿음',name); os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'w',encoding='utf-8').write(text); return p
def look(a,p,what,k,sec=5):
    """연 뒤 기다렸다가 그 문서의 이름을 찾은 것이 있는지"""
    a.open(p,wait=False); time.sleep(sec); shown=a.js("P.name()"); hit=sorted(x for x in asked() if x.startswith(f'p2-{k}-'))
    ok('접속',what+'를 열어도 다른 컴퓨터를 찾지 않음',not hit and shown==os.path.basename(p),shown,hit)
def t_net(a):
    """문서를 열기만 해도 다른 컴퓨터에 닿지 않음"""
    powershell(f"wevtutil sl '{LOG}' /ms:52428800; wevtutil sl '{LOG}' /e:true"); os.path.exists('\\\\p2-control-a.example\\share\\a.png')
    if not ok('접속','도구: 다른 컴퓨터의 경로를 보면 기록에 남음(조건)',until(lambda: 'p2-control-a' in asked(),20,1)): return
    a.start(); md='# 닿음\n\n'+'\n\n'.join(f'![그림]({u})' for u in ways('md').values() if '\\' not in u)+'\n\n'+'\n\n'.join('![그림]('+u.replace('\\','\\\\')+')' for u in ways('mde').values())+'\n\n'+tags('mdh')
    look(a,put(a,'닿음.md',md),'md','md')
    hit=sorted(x for x in asked() if x.startswith('p2-md')); ok('접속','md의 태그와 역슬래시 그림도',not hit,hit)
    nb={'cells':[{'cell_type':'markdown','metadata':{},'source':md.replace('p2-md','p2-nb')},{'cell_type':'code','execution_count':1,'metadata':{},'source':'x','outputs':[{'output_type':'execute_result','execution_count':1,'metadata':{},'data':{'text/html':tags('nbo')}}]}],'metadata':{},'nbformat':4,'nbformat_minor':5}
    look(a,put(a,'닿음.ipynb',json.dumps(nb,ensure_ascii=False)),'ipynb','nb'); hit=sorted(x for x in asked() if x.startswith('p2-nb')); ok('접속','ipynb의 태그와 출력도',not hit,hit)
    f=ways('html-js'); go='<script>for(const u of '+json.dumps(list(f.values()))+'){fetch(u).catch(()=>{});new Image().src=u;try{new Worker(u)}catch{}}</script>'
    look(a,put(a,'닿음.html','<!doctype html><meta charset="utf-8"><h1>닿음</h1>'+tags('html')+go),'html','html')
    for n in ('meta','loc'):
        u=ways('html'+n)['file']; look(a,put(a,f'닿음-{n}.html','<!doctype html><meta charset="utf-8"><h1>닿음</h1>'+(f'<meta http-equiv="refresh" content="0;url={u}">' if n=='meta' else f'<script>location={json.dumps(u)}</script>')),'스스로 옮겨 가는 html('+n+')','html'+n)
    look(a,put(a,'덱/slides.md','---\ntheme: default\nbackground: '+ways('deck')['file']+'\n---\n\n# 가\n\n---\nsrc: '+ways('decksrc')['unc']+'\n---\n\n---\nlayout: image\nimage: '+ways('deckimg')['file']+'\n---\n'),'허락하지 않은 덱','deck')
    # 강의와 초안: 문서와 음성의 이름
    for i,(n,u) in enumerate(ways('les').items()):
        if n in ('file','file4','unc','verb','dev','root','enc'):
            put(a,f'강의{i}/lesson.json',json.dumps({'format':'hossam-lecture','version':1,'title':'닿음','document':u.replace('a.png','a.html'),'video':{'width':640,'height':360,'fps':10},'scenes':[{'id':'s1','audio':u.replace('a.png','a.wav'),'text':'가'}]})); a.open(a.f('닿음',f'강의{i}','lesson.json'),wait=False); time.sleep(1.2)
            put(a,f'강의{i}/draft.json',json.dumps({'format':'hossam-lecture-draft','version':1,'title':'닿음','document':u.replace('a.png','a.md').replace('p2-les','p2-dra'),'about':{'topic':'가','audience':'나','minutes':1,'request':'다'},'scenes':[]})); a.open(a.f('닿음',f'강의{i}','draft.json'),wait=False); time.sleep(1.2)
    time.sleep(3); all_=asked(); hit=sorted(x for x in all_ if x.startswith(('p2-les','p2-dra'))); ok('접속','강의와 초안을 열어도 찾지 않음',not hit,hit,a.js("P.tabs()"))
    os.path.exists('\\\\p2-control-b.example\\share\\a.png'); ok('접속','도구: 끝에도 기록이 남고 있음(조건)',until(lambda: 'p2-control-b' in asked(),20,1)); log('찾은 이름 모두',sorted(asked()),'앱이 살아 있음',a.p.poll() is None)
