# 윈도우: 검토 6 다른 컴퓨터의 경로를 글자로 거절, 네트워크 폴더의 문서는 열림
from lib import *
def t_unc(a):
    """검토 6"""
    a.start(); p=a.f('웹','가.html'); a.open(p)
    code=r"""(async()=>{const o=[];for(const n of ['\\\\p2-none.example\\share\\a.png','//p2-none.example/share/a.png','\\\\localhost\\C$\\Windows\\win.ini','C:\\Windows\\win.ini','D:\\a.png']){const t=performance.now();let s;try{s=(await fetch(encodeURIComponent(n))).status}catch(e){s='x'}o.push([n,s,Math.round(performance.now()-t)])}return o})()"""
    r=a.js(f"P.page({json.dumps(code)})",sec=60); ok('검토6','html이 부른 다른 컴퓨터의 경로를 바로 거절',all(x[1]!=200 and x[2]<400 for x in r),r)
    r=a.js(r"""(async()=>{const o=[];const doc=hvShell.tabs().find(t=>t.shown).path;for(const n of ['\\\\p2-none.example\\share\\a.png','//p2-none.example/share/a.png','\\\\?\\UNC\\p2-none.example\\share\\a.png']){const t=performance.now();let s;try{await __TAURI_INTERNALS__.invoke('read_near',{doc,path:n});s='됨'}catch(e){s=String(e).slice(0,80)}o.push([n,s,Math.round(performance.now()-t)])}return o})()""",sec=60); ok('검토6','md 그림의 길도 바로 거절',all('not a picture' in x[1] and x[2]<400 for x in r),r)
    u='\\\\localhost\\'+p[0]+'$'+p[2:]; ok('검토6','공유로 문서가 보임(조건)',os.path.exists(u),u); a.stop(); a.start(); a.open(u); w=a.js("P.page(`(async()=>{await new Promise(r=>setTimeout(r,900));return ['a','b'].map(i=>document.getElementById(i).naturalWidth)})()`)"); ok('검토6','네트워크 폴더의 html과 옆 그림이 보임',w==[120,90],w,a.js("hvShell.tabs().map(t=>t.path)"))
    m='\\\\localhost\\'+p[0]+'$'+a.f('문서','가.md')[2:] if os.path.exists(a.f('문서','가.md')) else None
    if m: a.open(m); time.sleep(1); r=a.js("[...P.d().querySelectorAll('#v-doc img')].map(i=>i.naturalWidth)"); ok('검토6','네트워크 폴더의 md와 옆 그림이 보임',r and r[0]>0,r)
