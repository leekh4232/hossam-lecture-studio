# 97 강의용 md 화면: 옛 글자(CP949), 있는 그림과 없는 그림
from lib import *
from make import png
def t_lost(a):
    a.start(); a.mcp_on()
    for name,doc,enc,lost in (('그림',"# 강의 문서\n\n첫 줄의 분산 설명\n\n![](있음.png)\n\n![](없음.png)\n\n![](attachment:x.png)\n\n둘째 줄의 표준편차 설명\n",'utf-8',True),('옛글','# 강의 문서\n\n첫 줄의 분산 설명\n\n![](있음.png)\n\n$a_i$\n\n둘째 줄의 표준편차 설명\n','cp949',False)):
        d=a.f('강의-'+name); shutil.copytree(a.f('강의-md'),d); open(os.path.join(d,'문서.md'),'wb').write(doc.encode(enc)); open(os.path.join(d,'있음.png'),'wb').write(png(60,40,(9,99,9)))
        t=time.time(); r=a.tool('lesson_check',path=d); sec=time.time()-t; text=json.dumps(r.get('data') or r['text'],ensure_ascii=False)
        if lost: ok(97,'없는 그림을 기다리지 않고 알림',sec<9 and '없음.png' in text and '있음.png' not in text,round(sec,1),text[:700])
        else: ok(97,'CP949로 적은 문서의 강의',r['ok'] and r['data']['ok'],round(sec,1),text[:500])
