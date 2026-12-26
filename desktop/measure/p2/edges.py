# 내보낸 PDF의 쪽 위아래 글줄과 판서 자리
from lib import *
import export,fitz
DOCS=os.path.join(HERE,'pages','')
FIND="""(async()=>{const d=P.d(),w=P.v();const it=d.createTreeWalker(d.getElementById('v-doc'),4);let n;while((n=it.nextNode())){const i=n.data.indexOf(%s);if(i>=0){(n.parentElement).scrollIntoView({block:'center'});const r=d.createRange();r.setStart(n,i);r.setEnd(n,i+%d);
const v=d.getElementById('v-viewer');v.scrollTop+=r.getBoundingClientRect().top-w.innerHeight/2;await P.sleep(250);const b=r.getBoundingClientRect();await P.stroke([b.left,b.bottom],[b.left+b.width/2,b.bottom],[b.right,b.bottom]);return [b.left,b.bottom]}}return null})()"""
MARKS={'para.md':['3번 문단','40번 문단','78번 문단'],'long-para.md':['굵게'],'mixed-para.md':['굵은 5','굵은 120','굵은 250'],'code.md':['value_x4 ','value_x100','value_x193'],'code-wrap.md':['긴줄3 ','긴줄60 ','긴줄118 '],'list.md':['항목2 ','안쪽30 ','항목58 '],'long-item.md':['안쪽 둘'],'table.md':['행3','행50','행88'],'tall-row.md':['다'],'quote.md':['2번 문단','25번 문단','39번 문단'],'pics.md':['그림 3 ','그림 9 '],'math.md':['수식 3:','수식 33:'],'html.md':['꼬리','20번 문단'],'cells.ipynb':['20번 문단','value_x120','out_x100','행45','나15-3','안쪽25'],'span.ipynb':['나4-2','다25-1'],'heads.md':['셋'],'book.md':['9번 문단']}
def inks(d): return [(p.number,g['rect']) for p in d for g in p.get_drawings() if g['type']=='s' and g['rect'].height<3 and g['rect'].width>4 and all(abs(x-y)<.02 for x,y in zip(g['color'],(.114,.114,.122)))]
def look(a,name,zoom=0):
    a.open(DOCS+name); a.js("P.sleep(700)")
    for _ in range(zoom): a.js("P.menu('zoom-in')")
    a.js("P.tool('pen')"); marks=MARKS[name]; drew=[a.js(FIND%(json.dumps(m),len(m.strip()))) for m in marks]; n=a.js("P.lines().length")
    f=export.export(a,"P.menu('export')",name,90)
    if not f: return ok(109,name,False,'PDF 없음')
    d=fitz.open(f); bad=[]; far=[]; found=0; tops=[]
    for p in d:
        L=[l['bbox'] for b in p.get_text('dict')['blocks'] if b['type']==0 for l in b['lines'] if ''.join(s['text'] for s in l['spans']).strip()]
        if not L: bad.append((p.number+1,'빈 쪽')); continue
        t,e=min(b[1] for b in L),max(b[3] for b in L); tops.append(t)
        if t<32 or e>p.rect.height-31: bad.append((p.number+1,round(t),round(e)))
    ink=inks(d)
    for m in marks:
        hit=[(pn,abs(q.y1-r.y1),abs(q.x0-r.x0)) for pn,r in ink for q in d[pn].search_for(m.strip()) if abs(q.y1-r.y1)<5 and abs(q.x0-r.x0)<6]
        if not hit: far.append(m)
    ok(109,f'{name} 확대{zoom}: {len(d)}쪽, 쪽 끝의 글줄',not bad,bad[:4]); ok(30,f'{name} 확대{zoom}: 판서 {n}개 자리',not far and n==len(marks),far,None if not far else [(pn+1,[round(v) for v in r]) for pn,r in ink][:8])
    shutil.copy(f,os.path.join(HERE,f'shot-{name}-{zoom}.pdf'))
def go(a,names,zoom=0):
    a.start()
    for n in names: look(a,n,zoom)
def t_a(a): go(a,['para.md','long-para.md','mixed-para.md','code.md','code-wrap.md'])
def t_b(a): go(a,['list.md','long-item.md','table.md','tall-row.md','quote.md'])
def t_c(a): go(a,['pics.md','math.md','html.md','heads.md','book.md'])
def t_d(a): go(a,['cells.ipynb','span.ipynb'])
def t_y(a): go(a,['code.md','table.md','para.md'],3)
def t_z(a): go(a,['cells.ipynb'],3)
def t_x(a): go(a,['mixed-para.md','list.md','tall-row.md'],3)
