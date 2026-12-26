# 시험 자료를 만듦: python make.py <폴더>
import os,sys,json,struct,zlib,base64,math,shutil,wave,unicodedata
def png(w,h,rgb,text=None):
    raw=b''.join(b'\0'+bytes(rgb)*w for _ in range(h))
    c=lambda t,d: struct.pack('>I',len(d))+t+d+struct.pack('>I',zlib.crc32(t+d))
    return b'\x89PNG\r\n\x1a\n'+c(b'IHDR',struct.pack('>IIBBBBB',w,h,8,2,0,0,0))+c(b'IDAT',zlib.compress(raw))+c(b'IEND',b'')
AGENT="if(document.hidden&&navigator.userAgent.includes('Macintosh')){window.requestAnimationFrame=f=>setTimeout(()=>f(performance.now()),16);window.cancelAnimationFrame=clearTimeout}addEventListener('message',async e=>{if(!e.data||!e.data.p2)return;let v,x;try{v=await (0,eval)(e.data.code)}catch(y){x=String(y&&y.stack||y)}parent.postMessage({p2out:e.data.p2,v,e:x},'*')});"
def make(top):
    os.makedirs(top,exist_ok=True)
    def w(name,data,enc='utf-8'):
        p=os.path.join(top,name); os.makedirs(os.path.dirname(p),exist_ok=True)
        open(p,'wb').write(data if isinstance(data,bytes) else data.encode(enc)); return p
    here=os.path.dirname(os.path.abspath(__file__))
    w('그림/빨강.png',png(120,60,(220,30,30))); w('100%.png',png(80,40,(30,160,60)))
    w(unicodedata.normalize('NFD','나뉜그림.png'),png(90,45,(30,60,200)))
    if os.path.exists(os.path.join(here,'ocr.png')): shutil.copy(os.path.join(here,'ocr.png'),os.path.join(top,'글자그림.png'))
    w('그림/원.svg','<svg xmlns="http://www.w3.org/2000/svg" width="60" height="60"><circle cx="30" cy="30" r="28" fill="orange"/></svg>')
    w('밖/비밀.png',png(10,10,(0,0,0)))
    long='\n\n'.join(f'## {i}번째 절\n\n여기는 {i}번째 절의 본문입니다. 표본 평균과 표준편차를 차례로 살펴봅니다. '+'긴 글이 줄을 바꾸며 이어집니다. '*8+f'\n\n### {i}-1 작은 절\n\n작은 절의 글 {i}.' for i in range(1,21))
    w('문서/가.md',f'''# 시험 문서

첫 문단입니다. **굵은 글**과 *기울인 글*, `코드`가 있습니다. 강조할 낱말은 고유어휘입니다.

[둘째 문서](나.md) · [웹](https://example.com/a?b=1,2) · [절로](#개요--목표) · [메일](mailto:a@example.com) · [없는 문서](없음.md) · [노트북](노트.ipynb)

## 개요 & 목표

- 하나
- 둘
  - 안쪽
- [x] 한 일
- [ ] 할 일

| 이름 | 값 |
| --- | ---: |
| 평균 | 3.5 |
| 분산 | 2.9 |

```python
def f(x):
    return x + 1  # 더하기
```

![빨강](그림/빨강.png)

![퍼센트](100%.png)

![나뉜](나뉜그림.png)

![원](그림/원.svg)

![밖](../밖/비밀.png)

![없음](그림/없음.png)

> 인용문입니다.

글 속 수식 $\\bar{{x}} = \\frac{{1}}{{n}}\\sum x_i$ 와 따로 선 수식

$$
s^2 = \\frac{{1}}{{n-1}}\\sum (x_i - \\bar{{x}})^2
$$

{long}
''')
    for n in ('그림/빨강.png','그림/원.svg','100%.png',unicodedata.normalize('NFD','나뉜그림.png')):
        os.makedirs(os.path.join(top,'문서','그림'),exist_ok=True); shutil.copy(os.path.join(top,n),os.path.join(top,'문서',n))
    w('문서/나.md','# 둘째 문서\n\n링크로 열린 문서입니다.\n')
    w('문서/씨피.md','# 옛 파일\n\n한글과 english word 입니다.\n','cp949')
    w('문서/강조.md','# 강조 시험\n\n첫째 고유하나 글과 둘째 고유두울 글.\n\n- 목록 속 고유세엣 글\n\n| 가 | 나 |\n| - | - |\n| 고유네엣 | 1 |\n\n$x^2$ 뒤의 고유다섯 글\n')
    w('문서/읽기만.md','# 읽기만\n\n바꿀수없는 글\n')
    shutil.copy(os.path.join(here,'sample.md'),os.path.join(top,'문서','수식.md')); shutil.copy(os.path.join(here,'sample.ipynb'),os.path.join(top,'문서','수식.ipynb'))
    b=base64.b64encode(png(64,32,(200,0,200))).decode()
    cells=[{'cell_type':'markdown','metadata':{},'source':['# 노트북\n','\n','글과 $a^2$ 수식\n','\n','![붙인](attachment:p.png)'],'attachments':{'p.png':{'image/png':b}}},
      {'cell_type':'code','execution_count':1,'metadata':{},'source':['import math\n','print("안녕", math.pi)'],'outputs':[{'output_type':'stream','name':'stdout','text':['안녕 3.14\n']}]},
      {'cell_type':'code','execution_count':2,'metadata':{},'source':'df','outputs':[{'output_type':'execute_result','execution_count':2,'metadata':{},'data':{'text/plain':'x','text/html':'<table><tr><th>열</th></tr><tr><td>값</td></tr></table>'}}]},
      {'cell_type':'code','execution_count':3,'metadata':{},'source':'plot()','outputs':[{'output_type':'display_data','metadata':{},'data':{'image/png':base64.b64encode(png(70,40,(0,120,200))).decode(),'text/plain':'<Figure>'}}]},
      {'cell_type':'code','execution_count':4,'metadata':{},'source':'1/0','outputs':[{'output_type':'error','ename':'ZeroDivisionError','evalue':'division by zero','traceback':['\x1b[0;31mZeroDivisionError\x1b[0m: division by zero']}]},
      {'cell_type':'raw','metadata':{},'source':'날것'}]
    nb={'cells':cells,'metadata':{'kernelspec':{'name':'python3','display_name':'Python 3','language':'python'},'language_info':{'name':'python'}},'nbformat':4,'nbformat_minor':5}
    w('문서/노트.ipynb',json.dumps(nb,ensure_ascii=False,indent=1))
    # html
    para=''.join(f'<h2 id="h{i}">{i}절</h2><p>본문 {i} 가나다라 마바사.</p>'*1+'<p>'+'채우는 글 '*60+'</p>' for i in range(1,16))
    w('웹/가.html',f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><title>가</title><script>{AGENT}</script><link rel="stylesheet" href="s.css"></head><body><h1>HTML 문서</h1><p id="t">찾을글 하나입니다.</p><img id="a" src="그림/빨강.png"><img id="b" src="나뉜그림.png"><img id="z" src="../밖/비밀.png"><a id="l" href="https://example.com/x">웹 링크</a>{para}</body></html>')
    w('웹/s.css','h1{color:rgb(1,2,3)}'); w('웹/data.json','{"a":1}')
    w('웹/그림/빨강.png',png(120,60,(220,30,30))); w('웹/'+unicodedata.normalize('NFD','나뉜그림.png'),png(90,45,(30,60,200)))
    w('웹/상자.html',f'<!doctype html><html><head><meta charset="utf-8"><script>{AGENT}</script><style>html,body{{height:100%;margin:0;overflow:hidden}}#box{{height:100%;overflow:auto}}</style></head><body><div id="box"><h1>상자</h1>{para}</div></body></html>')
    w('웹/유티.html',b'\xff\xfe'+f'<!doctype html><html><head><meta charset="utf-16"><script>{AGENT}</script></head><body><p id="t">열여섯비트 글</p></body></html>'.encode('utf-16-le'))
    w('웹/영상.html',f'<!doctype html><html><head><meta charset="utf-8"><script>{AGENT}</script></head><body><video id="v" src="v.mp4" controls muted width="320"></video></body></html>')
    shutil.copy(os.path.join(here,'v.mp4'),os.path.join(top,'웹','v.mp4'))
    # 고친 것을 보는 자료
    w('웹/긴길.html',f'<!doctype html><meta charset="utf-8"><script>{AGENT}</script><p>긴길</p><script>new Image().src="a/".repeat(30000);new Image().src="../".repeat(9000)+"x.png"</script>')
    w('웹/차례.html',f'<!doctype html><meta charset="utf-8"><script>{AGENT}</script><a id="in" href="안.html" target="body">안</a> <a id="new" href="안.html" target="_blank">새 창</a><iframe name="body" src="s.css"></iframe>')
    w('웹/안.html','<!doctype html><meta charset="utf-8"><p>안쪽쪽</p><a id="top" href="가.html" target="_top">위로</a>')
    w('웹/옛틀.html',f'<!doctype html><html><head><meta charset="utf-8"><script>{AGENT}</script></head><frameset cols="200,*"><frame name="menu" src="옛차례.html"><frame name="main" src="s.css"></frameset></html>')
    w('웹/옛차례.html','<!doctype html><meta charset="utf-8"><a id="m" href="안.html" target="main">안</a>')
    # slidev
    deck='''---
theme: default
title: 시험 덱
transition: none
---

# 첫 슬라이드

첫쪽의 글

---

# 둘째 슬라이드

<v-clicks>

- 하나째
- 두울째

</v-clicks>

---

# 셋째 슬라이드

```ts
const a = 1
```

---

# 넷째 슬라이드

마지막쪽의 글
'''
    for n in ('덱','덱2','해시덱'):
        w(n+'/slides.md',deck.replace('transition: none','transition: none\nrouterMode: hash') if n=='해시덱' else deck); w(n+'/setup/main.ts',"export default () => {\n  if ((window as any).__p2) return; (window as any).__p2 = 1\n  "+AGENT.replace('e=>','(e:any)=>').replace('let v,x;','let v:any,x:any;').replace('catch(y)','catch(y:any)')+"\n}\n")
    if os.path.isdir(os.path.join(here,'built')): shutil.copytree(os.path.join(here,'built'),os.path.join(top,'빌드덱'),dirs_exist_ok=True)
    # 강의: md 문서와 시험음
    def tone(name,sec,f):
        p=os.path.join(top,name); os.makedirs(os.path.dirname(p),exist_ok=True)
        with wave.open(p,'wb') as o:
            o.setnchannels(1); o.setsampwidth(2); o.setframerate(24000)
            o.writeframes(b''.join(struct.pack('<h',int(6000*math.sin(2*math.pi*f*i/24000))) for i in range(int(24000*sec))))
    for kind,docf in (('md','문서.md'),('html','문서.html'),('덱','deck.html')):
        L='강의-'+kind
        tone(L+'/audio/1.wav',1.5,330); tone(L+'/audio/2.wav',1.2,440)
        if kind=='md': w(L+'/문서.md','# 강의 문서\n\n첫 줄의 분산 설명\n\n$x^2$\n\n'+'채움 글 '*200+'\n\n## 뒤\n\n둘째 줄의 표준편차 설명\n')
        if kind=='html': w(L+'/문서.html','<!doctype html><meta charset="utf-8"><h1>강의 문서</h1><p>첫 줄의 분산 설명</p>'+'<p>채움 글</p>'*60+'<p>둘째 줄의 표준편차 설명</p>')
        if kind=='덱':
            if not os.path.isdir(os.path.join(here,'built')): continue
            shutil.copytree(os.path.join(here,'built'),os.path.join(top,L),dirs_exist_ok=True); docf='index.html'
        sc=[{'id':'s1','audio':'audio/1.wav','text':'첫 장면입니다.','chapter':'처음'},{'id':'s2','audio':'audio/2.wav','text':'둘째 장면입니다.'}]
        if kind=='덱': sc[0].update(page=1,steps=[{'do':'highlight','target':{'text':'첫쪽의 글'}}]); sc[1].update(page=2,click=1)
        else: sc[0].update(show={'text':'분산'},steps=[{'do':'highlight','target':{'text':'분산'},'start_ms':100,'duration_ms':400}]); sc[1].update(show={'text':'표준편차'},steps=[{'do':'circle','target':{'text':'표준편차'},'start_ms':100,'duration_ms':400}])
        w(L+'/lesson.json',json.dumps({'format':'hossam-lecture','version':1,'title':'시험 강의 '+kind,'document':docf,'video':{'width':640,'height':360,'fps':10},'scenes':sc},ensure_ascii=False,indent=2))
    w('초안/slides.md','# 분산\n\n자료가 평균에서 얼마나 흩어져 있는지 재는 값\n\n## 구하기\n\n차이를 제곱해 평균을 냄\n')
    w('초안/draft.json',json.dumps({'format':'hossam-lecture-draft','version':1,'title':'시험 초안','document':'slides.md','about':{'topic':'분산','audience':'처음','minutes':1,'request':'쉽게'},'scenes':[{'id':'s1','show':{'text':'흩어져'},'chapter':'무엇','note':'더 짧게','say':['오늘은 분산을 배웁니다.','흩어진 정도를 하나의 수로 나타냅니다.'],'steps':[{'do':'underline','target':{'text':'흩어져'},'on':'흩어진 정도'}]},{'id':'s2','show':{'text':'구하기'},'say':['차이를 제곱해 평균을 냅니다.']}]},ensure_ascii=False,indent=2))
    return top
if __name__=='__main__': make(sys.argv[1]); print('ok')
