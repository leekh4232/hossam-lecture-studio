import sys
if hasattr(sys.stdout,'reconfigure'): sys.stdout.reconfigure(encoding='utf-8',errors='replace')
# 시험 자료: 모두 만들어 낸 것(시험음, 글). python make.py <폴더>
import sys,os,json,wave,struct,math,zipfile,shutil
T=os.path.abspath(sys.argv[1]); shutil.rmtree(T,ignore_errors=True)
def put(p,b):
    p=os.path.join(T,p); os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'wb').write(b if isinstance(b,bytes) else b.encode())
def js(p,v): put(p,json.dumps(v,ensure_ascii=False,indent=2)+'\n')
def pdf(*pages):
    o=['<</Type/Catalog/Pages 2 0 R>>','<</Type/Pages/Count %d/Kids[%s]>>'%(len(pages),' '.join(f'{4+2*i} 0 R' for i in range(len(pages)))),'<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>']
    for i,lines in enumerate(pages):
        s=''.join(f'BT /F1 36 Tf 80 {420-70*n} Td ({l}) Tj ET\n' for n,l in enumerate(lines))
        o+=[f'<</Type/Page/Parent 2 0 R/MediaBox[0 0 960 540]/Resources<</Font<</F1 3 0 R>>>>/Contents {5+2*i} 0 R>>',f'<</Length {len(s)}>>stream\n{s}endstream']
    b='%PDF-1.4\n'; at=[]
    for n,x in enumerate(o,1): at.append(len(b)); b+=f'{n} 0 obj\n{x}\nendobj\n'
    x=len(b); b+=f'xref\n0 {len(o)+1}\n0000000000 65535 f \n'+''.join(f'{a:010} 00000 n \n' for a in at)+f'trailer<</Size {len(o)+1}/Root 1 0 R>>\nstartxref\n{x}\n%%EOF\n'
    return b.encode()
def tone(p,sec,hz):
    p=os.path.join(T,p); os.makedirs(os.path.dirname(p),exist_ok=True)
    with wave.open(p,'wb') as w: w.setparams((1,2,24000,0,'NONE','')); w.writeframes(b''.join(struct.pack('<h',int(6000*math.sin(2*math.pi*hz*i/24000))) for i in range(int(sec*24000))))
PDF=pdf(['Alpha beta gamma','Second line here'],['Page two words','Beta again'],['Page three'])
def scenes(place):
    return [{"id":"s1","chapter":"처음","audio":"audio/s1.wav","text":"첫 장면의 대본입니다","captions":[{"start_ms":0,"end_ms":900,"text":"첫 자막"},{"start_ms":900,"end_ms":1900,"text":"둘째 자막"}],"steps":[{"do":"box","target":{"text":"Alpha beta"},"start_ms":200}],**place(1)},
     {"id":"q1","text":"","duration_ms":0,"quiz":{"question":"무엇일까요?","choices":["하나","둘","셋"],"answer":2},**place(1)},
     {"id":"s2","chapter":"가운데","audio":"audio/s2.wav","text":"둘째 장면의 대본입니다","steps":[{"do":"underline","target":{"text":"two"},"start_ms":300}],**place(2)},
     {"id":"s3","chapter":"끝","duration_ms":1500,"text":"소리 없는 장면",**place(3)}]
def lecture(at,doc,body,place):
    put(f'{at}/{doc}',body); tone(f'{at}/audio/s1.wav',2,440); tone(f'{at}/audio/s2.wav',2,330)
    js(f'{at}/lesson.json',{"format":"hossam-lecture","version":1,"title":"시험 "+doc,"document":doc,"scenes":scenes(place)})
paged=lambda n:{"page":n}
lecture('강의 폴더 #1','교안 100%.pdf',PDF,paged)
with zipfile.ZipFile(os.path.join(T,'묶음 강의.lecture'),'w') as z:
    b=os.path.join(T,'강의 폴더 #1')
    for r,_,fs in os.walk(b):
        for f in fs: z.write(os.path.join(r,f),os.path.relpath(os.path.join(r,f),b).replace(os.sep,'/'))
body='# Alpha beta gamma\n\nSecond line here\n\n## Page two words\n\n'+'문단입니다\n\n'*30+'## Page three\n\n끝\n'
flow=lambda n:{"show":{"text":{1:'Alpha beta',2:'Page two',3:'Page three'}[n]}}
def flowed(at,doc,b):
    lecture(at,doc,b,flow)
flowed('md 강의','a.md',body)
flowed('ipynb 강의','a.ipynb',json.dumps({"cells":[{"cell_type":"markdown","metadata":{},"source":body.splitlines(True)},{"cell_type":"code","metadata":{},"execution_count":1,"source":["print('x')"],"outputs":[]}],"metadata":{},"nbformat":4,"nbformat_minor":5}))
flowed('html 강의','a.html','<!doctype html><meta charset=utf-8><title>시험</title><h1>Alpha beta gamma</h1><p>Second line here</p><h2>Page two words</h2>'+'<p>문단</p>'*30+'<h2>Page three</h2>')
js('틀린 강의/lesson.json',{"format":"hossam-lecture","version":1,"title":"틀린 강의","document":"없음.pdf","scenes":[{"id":"a","page":1,"captions":[None],"audio":"audio/없음.wav"},{"id":"a","page":1}]})
put('깨진 강의/lesson.json','{"format": "hossam-lecture", ')
D=lambda n:{"format":"hossam-lecture-draft","version":1,"title":f"초안 {n}","document":"a.pdf","about":{"topic":"주제"},"sources":[{"id":"k","title":"근거","url":"https://example.com/a","read":"2026-12-01"}],
 "scenes":[{"id":"d1","page":1,"chapter":"처음","say":[{"say":"첫 문장입니다","sources":["k"],"unsure":"숫자 확인"},"둘째 문장입니다"],"steps":[{"do":"box","target":{"text":"Alpha beta"},"on":"첫"}]},{"id":"d2","page":2,"say":["셋째 문장입니다"]}]}
for n in ('하나','둘'): put(f'초안 {n}/a.pdf',PDF); js(f'초안 {n}/draft.json',D(n))
put('교안.pdf',PDF)
print(T)
# 문장마다의 음성: 직접 읽은 것으로 보이는 시험음(48kHz)
import hashlib
def says(n,at,sec=1.2):
    seen={}
    for sc in D(n)['scenes']:
        for s in sc['say']:
            s=s if isinstance(s,str) else s['say']; k=seen.get(s,0); seen[s]=k+1
            p=os.path.join(T,at,'audio/.parts',hashlib.sha256(s.encode()).hexdigest()[:16]+f'-{k}.mic.wav'); os.makedirs(os.path.dirname(p),exist_ok=True)
            with wave.open(p,'wb') as w: w.setparams((1,2,48000,0,'NONE','')); w.writeframes(b''.join(struct.pack('<h',int(4000*math.sin(2*math.pi*300*i/48000))) for i in range(4800))*int(sec*10))
says('둘','초안 둘',40)
# 음성 형식과 Slidev(도구가 있을 때)
import subprocess
if shutil.which('ffmpeg'):
    lecture('소리 강의','a.pdf',PDF,paged); F=os.path.join(T,'소리 강의')
    for n,e,c in (('s1','mp3',['-c:a','libmp3lame','-b:a','96k']),('s2','m4a',['-c:a','aac'])):
        subprocess.run(['ffmpeg','-v','error','-y','-i',f'{F}/audio/{n}.wav',*c,f'{F}/audio/{n}.{e}'],check=True); os.remove(f'{F}/audio/{n}.wav')
    p=f'{F}/lesson.json'; v=json.load(open(p,encoding='utf-8')); v['scenes'][0]['audio']='audio/s1.mp3'; v['scenes'][2]['audio']='audio/s2.m4a'; js('소리 강의/lesson.json',v)
elif os.path.isdir(os.path.join(os.path.dirname(os.path.abspath(__file__)),'소리')): shutil.copytree(os.path.join(os.path.dirname(os.path.abspath(__file__)),'소리'),os.path.join(T,'소리 강의'))
DECK='---\ntheme: default\n---\n\n# Alpha beta gamma\n\nSecond line here\n\n---\n\n# Page two words\n\n---\n\n# Page three\n'
lecture('slidev 강의','slides.md',DECK,paged)
put('slidev 초안/slides.md',DECK); js('slidev 초안/draft.json',{**D(3),"document":"slides.md"})
put('client.json',json.dumps({'installed':{'client_id':'made-up.apps.googleusercontent.com','client_secret':'made-up','redirect_uris':['http://localhost']}}))
V=D(4); V['scenes'][0]['say']=['안녕하세요. 오늘은 평균과 표준편차가 무엇인지, 그리고 둘을 함께 보면 무엇을 알 수 있는지 차근차근 살펴보겠습니다.','쀍쁿 큐엑스제트 뷁훑 싸똘똘 쿼럴럴 읊조릶 삵괭흙']; V['scenes'][0].pop('steps',None); put('초안 목소리/a.pdf',PDF); js('초안 목소리/draft.json',V)
