import glob
from suite import *
R=lambda: A.js("invoke('store_all',{name:'recent'}).then(l=>l.map(e=>e.path.split(/[\\\\/]/).pop()))")
M=lambda: [T(p[-1]) for p,i in A.items() if len(p)>2 and '최근 문서' in p[:-1]]
setn=lambda n: (A.js("invoke('store_put',{name:'app',value:{id:'recentCount',value:%d}})"%n),time.sleep(.8))
A.start(f('a.pdf')); A.shown('a.pdf'); A.second(f('b.pdf')); A.shown('b.pdf'); time.sleep(1); log('처음',R(),M())
A.js("S.tabs().forEach(()=>0)"); A.menu('문서 닫기'); time.sleep(1); setn(0); log('0개',R(),M())
A.second(f('b.pdf')); A.shown('b.pdf'); time.sleep(1.5); setn(20); r,m=R(),M(); ok(119,sorted(r)==['a.pdf','b.pdf'] and sorted(m)==['a.pdf','b.pdf'],'개수를 0에서 늘려도 한 파일에 한 줄(P3-1)',[r,m])
A.second(f('m1.md')); A.shown('m1.md'); time.sleep(1); m=M(); ok(119,sorted(m)==['a.pdf','b.pdf','m1.md'],'그 뒤 새로 채움',m); A.kill(); time.sleep(1)
if not WIN:
    p=glob.glob(HOME+'/**/store/recent.json',recursive=True)[0]; l=json.load(open(p)); d=dict(l[0],id='dup-0001'); json.dump(l+[d],open(p,'w')); log('겹친 목록을 넣음',len(l)+1)
    A.start(f('a.pdf')); A.shown('a.pdf'); time.sleep(1); m=M(); A.second(f('n.ipynb')); A.shown('n.ipynb'); time.sleep(1.5); m2=M(); ok(119,'n.ipynb' in m2 and {'a.pdf','b.pdf','m1.md'}<=set(m2),'이미 겹친 목록도 메뉴가 끝까지 채워짐',[m,m2]); n=open(OUT+'/app.log',errors='replace').read().count('cannot update the menu'); ok(119,n==0,'메뉴 갱신 오류 없음',n); A.kill()
log('확인',len(RES),'에러',len([r for r in RES if not r[1]])); shutil.rmtree(W,ignore_errors=True)
