from lib import *
import glob
def slides(a,path):
    a.open(path); a.js("P.answer('message.*설치할까요','설치')"); a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('Slidev로 보기')).click(),1)"); time.sleep(1)
    a.js("P.wait(()=>P.q('#asks'),8000).then(()=>P.wait(()=>!P.q('#asks').hidden,2500)).then(x=>{if(x)P.click('#asks button');return 1})")
    g=until(lambda: a.js("P.d().body.dataset.slide")=='1',120); a.js("P.sleep(600)"); return g
def pdf(path):
    import fitz
    d=fitz.open(path); return dict(n=len(d),text=[p.get_text() for p in d],size=[tuple(round(v) for v in p.rect[2:]) for p in d],colors=[sorted({tuple(round(c,2) for c in (g.get('color') or g.get('fill') or ())) for g in p.get_drawings()}) for p in d],img=[len(p.get_images()) for p in d],bytes=os.path.getsize(path))
def export(a,run,name,sec=60):
    p=os.path.join(a.down,name); t0=time.time(); before=set(glob.glob(os.path.join(a.down,'*.pdf'))); a.js("(P.said.length=0,1)"); a.js(run)
    new=until(lambda: [x for x in set(glob.glob(os.path.join(a.down,'*.pdf')))-before if os.path.getsize(x)>500],sec); time.sleep(.6)
    log('걸린 초',round(time.time()-t0,1),a.js("P.said"),a.js("P.q('.hv-notice')?.textContent??null"),new); return new[0] if new else None
RED="#ff0000"
def color(a): a.js("P.page?1:1")
def t_md(a):
    """30 108 109 111 112: md"""
    a.start(); a.open(a.f('문서','가.md')); a.js("P.sleep(1200)")
    a.js("(P.q('#v-doc blockquote').scrollIntoView({block:'center'}),1)"); a.js("P.tool('marker')"); a.js("(async()=>{const r=P.q('#v-doc blockquote').getBoundingClientRect();await P.stroke([r.x+30,r.y+10],[r.x+200,r.y+10])})()")
    y0=a.js("P.q('#v-viewer').scrollTop"); f=export(a,"P.menu('export')",'가.pdf'); ok(108,'메뉴로 내보냄',f)
    if f:
        d=pdf(f); t='\n'.join(d['text']); ok(109,'md의 쪽 나눔과 글',d['n']>=3 and '시험 문서' in t and '20번째 절' in t and '인용문입니다' in t and len(set(d['size']))==1,d['n'],d['size'][:2],d['bytes'],d['img'])
        ok(112,'글자가 그대로 복사됨','표본 평균과 표준편차를 차례로' in t.replace('\n',' '),t[:120])
        mark=[i for i,c in enumerate(d['colors']) if any(len(x)==3 and x[2]>.9 and x[0]<.6 and x[1]>.6 for x in c)]; page=[i for i,x in enumerate(d['text']) if '인용문입니다' in x]; ok(30,'판서가 그 글의 쪽에 있음',mark==page,mark,page)
        shutil.copy(f,os.path.join(HERE,'last-md.pdf'))
    ok(108,'내보낸 뒤 화면은 그대로',a.js("P.q('#v-viewer').scrollTop")==y0)
    a.js("P.answer('message.*PDF 사본','PDF로 저장')"); f=export(a,"P.click('#save-btn')",'가 (1).pdf'); ok(108,'저장 단추는 묻고 사본으로',f,a.js("P.said"))
    a.js("(P.unanswer(),P.answer('message.*PDF 사본','취소'))"); a.js("P.click('#save-btn')"); time.sleep(1); ok(108,'취소하면 만들지 않음',a.js("!P.q('.hv-notice')||!P.q('.hv-notice').textContent.includes('중')"))
    q=a.f('고른곳.pdf'); shutil.copy(os.path.join(HERE,'p.pdf'),q); a.open(q); full=a.js("hvShell.tabs().find(t=>t.shown).path"); a.js("P.show('고른곳.pdf')"); a.js("P.close()"); a.js("P.show('가.md')"); was=os.path.getsize(q)
    a.js(f"(P.unanswer(),P.answer('pick_save',{json.dumps(full)}))"); a.js("P.click('#save-as-btn')"); r=until(lambda: os.path.getsize(q)!=was,40); time.sleep(.5); ok(108,'다른 이름으로 저장',r and pdf(q)['n']>=3,a.js("P.said.slice(-2)")); a.js("P.unanswer()")
def t_ipynb(a):
    """30 109: ipynb"""
    if not a.p: a.start()
    a.open(a.f('문서','노트.ipynb')); a.js("P.sleep(800)"); f=export(a,"P.menu('export')",'노트.pdf')
    d=f and pdf(f); t=d and '\n'.join(d['text']); ok(30,'ipynb 내보내기',d and '안녕 3.14' in t and 'ZeroDivisionError' in t and sum(d['img'])>=2,d and (d['n'],d['img'],t[:200]))
def t_deck(a):
    """30 110: Slidev, 떠난 쪽의 판서도"""
    if not a.p: a.start()
    ok(110,'덱을 띄움',slides(a,a.f('덱','slides.md'))); a.js("P.tool('marker')"); a.js("P.stroke([400,400],[600,400])"); a.js("P.menu('page:3')"); time.sleep(.8); a.js("P.stroke([400,300],[600,300])")
    f=export(a,"P.menu('export')",'slides.pdf',90); d=f and pdf(f)
    if ok(110,'Slidev 쪽 배치',d and d['n']==4 and len(set(d['size']))==1,d and (d['n'],d['size'],d['bytes'])):
        t=d['text']; ok(110,'쪽마다의 글','첫쪽의 글' in t[0] and '두울째' in t[1] and 'const a' in t[2] and '마지막쪽의 글' in t[3],[x[:30] for x in t])
        has=[any(len(x)==3 and x[2]>.9 and x[0]<.6 and x[1]>.6 for x in c) for c in d['colors']]; ok(110,'쪽마다 모은 판서',has==[True,False,True,False],has); shutil.copy(f,os.path.join(HERE,'last-deck.pdf'))
    ok(110,'화면의 판서는 그대로',a.js("P.lines().length")==1)
