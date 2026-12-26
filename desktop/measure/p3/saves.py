import re
from suite import *
SECS.clear()
def pdf(n): return open(n,'rb').read()[:5]==b'%PDF-' if os.path.exists(n) else False
toast=lambda: A.js("$('#toast').textContent")
def sheet(**pick): # 다른 이름으로 저장 or 파일 크기 줄이기: sets its lists and presses 저장
    A.js("{const s=$('.sheet[open]');for(const v of "+json.dumps(list(pick.values()))+"){const p=[...s.querySelectorAll('select')].find(x=>[...x.options].some(o=>o.value===v));p.value=v;p.dispatchEvent(new Event('change',{bubbles:true}))}setTimeout(()=>[...s.querySelectorAll('button')].find(b=>b.textContent.trim()==='저장').click(),100);return 1}")
def big():
    body=(b'0.5 g 10 10 20 20 re f\n'*4000); o=[b'<</Type/Catalog/Pages 2 0 R>>',b'<</Type/Pages/Kids[3 0 R]/Count 1>>',b'<</Type/Page/Parent 2 0 R/MediaBox[0 0 595 842]/Contents 4 0 R>>',b'<</Length %d>>stream\n'%len(body)+body+b'endstream']
    b=b'%PDF-1.4\n'; at=[]
    for i,x in enumerate(o,1): at.append(len(b)); b+=b'%d 0 obj'%i+x+b'endobj\n'
    s=len(b); b+=b'xref\n0 5\n0000000000 65535 f \n'+b''.join(b'%010d 00000 n \n'%a for a in at)+b'trailer<</Size 5/Root 1 0 R>>\nstartxref\n%d\n%%%%EOF'%s; open(f('big.pdf'),'wb').write(b)
if WIN:
    @section
    def picked():
        A.start(f('a.pdf')); A.shown('a.pdf'); A.menu('펜'); A.stroke(.2,.3,.6,.35); orig=open(f('a.pdf'),'rb').read()
        n=f('사본 1.pdf'); A.menu('다른 이름으로 저장…'); time.sleep(.8); sheet(p='pick'); A.file(n); time.sleep(1.5); ok(121,pdf(n) and not A.tabs()[0].endswith('!') and open(f('a.pdf'),'rb').read()==orig,'다른 곳 고르기로 저장, 원본 그대로',[A.tabs(),toast()])
        for k in (1,2):
            z=os.path.getsize(n) if os.path.exists(n) else 0; A.menu('펜'); A.stroke(.2,.3+k*.1,.6,.35+k*.1); d=A.tabs(); A.menu('저장'); A.wait("!tabs()[0].endsWith('!')",6000); ok(121,d[0].endswith('!') and not A.tabs()[0].endswith('!') and os.path.getsize(n)>z,'그 사본에 이어서 저장 %d(was가 있는 길)'%k,[d,A.tabs(),z,os.path.getsize(n),toast()])
        n=f('굳힘.pdf'); A.menu('다른 이름으로 저장…'); time.sleep(.8); sheet(p='pick',n='flat'); A.file(n); time.sleep(1.5); ok(121,pdf(n) and '굳혀' in toast(),'쪽에 굳혀 저장',toast())
        A.js("{document.querySelector('[data-mode=pages]')?.click();$('[data-mode=pages]')?.click();return 1}"); time.sleep(1.5); A.js("{$('#grid .thumb').click();return 1}"); time.sleep(.6);
        n=f('추출.pdf'); A.js("{setTimeout(()=>$('#gbar [data-act=extract]').click(),50);return 1}"); r=A.file(n); time.sleep(1.5); ok(121,r and pdf(n),'새 PDF로 추출',[A.js("$('#gbar-count').textContent"),toast()]); shot('extract'); A.kill()
    @section
    def smaller():
        big(); A.start(f('big.pdf')); A.shown('big.pdf'); A.js("{setTimeout(()=>$('[data-act=compress]').click(),50);return 1}"); A.wait("$('.sheet[open]')?.innerText.includes('줄어듭니다')",15000); n=f('줄임.pdf'); sheet(p='pick'); r=A.file(n); time.sleep(1.5); ok(121,r and pdf(n) and os.path.getsize(n)<os.path.getsize(f('big.pdf')),'파일 크기 줄이기',[os.path.exists(n) and os.path.getsize(n),os.path.getsize(f('big.pdf')),toast()]); A.kill()
MARK="""{const D=d(),w=v(),t=D.createTreeWalker(D.querySelector('#v-doc')||D.body,4);let n;while((n=t.nextNode())&&!(n.data.includes(WORD)&&n.previousSibling?.nodeType===8));if(!n)return '글 없음';const i=n.data.indexOf(WORD),r=D.createRange();r.setStart(n,i);r.setEnd(n,i+WORD.length);const s=w.getSelection();s.removeAllRanges();s.addRange(r);n.parentElement.dispatchEvent(new w.MouseEvent('mouseup',{bubbles:true}));await new Promise(k=>{const c=new MessageChannel();c.port1.onmessage=k;c.port2.postMessage(0)});for(let k=0;k<40&&D.querySelector('#v-marker').hidden;k++)await new Promise(k=>setTimeout(k,50));if(D.querySelector('#v-marker').hidden)return '도구 없음';D.querySelector('#v-marker [data-tag='+TAG+']').click();return 1}"""
@section
def marks():
    for x,words in (('m1.md',('본문 문단 1','본문 문단 2')),('n.ipynb',('노트북','노트북'))):
        A.start(f(x)); A.shown(x); time.sleep(1); b=open(f(x),encoding='utf-8').read(); got=[]
        for w,tag in zip(words,('b','mark')):
            r=A.js(MARK.replace('WORD.length',str(len(w))).replace('WORD',json.dumps(w)).replace('TAG',json.dumps(tag))); time.sleep(1.5); s=open(f(x),encoding='utf-8').read(); ok(128,'<'+tag in s and s!=b,x+' 강조를 원본에 저장 '+tag,[r,A.js("d().querySelector('#v-toast:not([hidden])')?.textContent")]); b=s
        if x=='n.ipynb': json.loads(b)
        A.kill()
if __name__=='__main__':
    for s in SECS:
        log('########',s.__name__)
        try: s()
        except Exception as e: log('**중단',s.__name__,traceback.format_exc()[-900:]); RES.append((0,False,s.__name__)); WIN and shot('stop-'+s.__name__)
        try: A.kill()
        except Exception: pass
    log('확인',len(RES),'에러',len([r for r in RES if not r[1]])); shutil.rmtree(W,ignore_errors=True)
