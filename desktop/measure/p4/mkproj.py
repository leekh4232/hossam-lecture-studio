# python mkproj.py <folder> <folder of lectures>: a project with its own Slidev, a deck it built, and lectures of an html page and of that deck
import os,sys,json,shutil,subprocess,wave
P,L=map(os.path.abspath,sys.argv[1:3]); WIN=sys.platform=='win32'; w=lambda p,s: (os.makedirs(os.path.dirname(p),exist_ok=True),open(p,'w',encoding='utf-8',newline='\n').write(s))
w(os.path.join(P,'package.json'),json.dumps({'private':True,'dependencies':{'@slidev/cli':'53.5.2','@slidev/theme-default':'0.25.0','vue':'3.5.48'}}))
if not os.path.exists(os.path.join(P,'node_modules','@slidev','cli')): subprocess.run('npm install --no-audit --no-fund --loglevel=error',shell=True,cwd=P,check=True)
w(os.path.join(P,'deck-built','slides.md'),"---\ntheme: default\ntitle: 빌드한 덱\n---\n\n# 하나\n\n첫쪽의 글\n\n<v-click>가</v-click>\n\n<v-click>나</v-click>\n\n---\n\n# 둘\n\n<v-click>다</v-click>\n")
subprocess.run(['node',os.path.join(P,'node_modules','@slidev','cli','bin','slidev.mjs'),'build','slides.md','--out',os.path.join(P,'built')],cwd=os.path.join(P,'deck-built'),check=True,stdin=subprocess.DEVNULL,stdout=subprocess.DEVNULL)
def lecture(name,document,scenes):
    top=os.path.join(L,name); w(os.path.join(top,'lesson.json'),json.dumps({'format':'hossam-lecture','version':1,'title':'시험 '+name,'document':document,'video':{'width':640,'height':360,'fps':10},'scenes':scenes},ensure_ascii=False)); os.makedirs(os.path.join(top,'audio'),exist_ok=True)
    for i in (1,2):
        with wave.open(os.path.join(top,'audio',f'{i}.wav'),'wb') as v: v.setnchannels(1); v.setsampwidth(2); v.setframerate(24000); v.writeframes(b'\0\0'*36000)
at=lambda do,text: [{'do':do,'target':{'text':text},'start_ms':100,'duration_ms':400}]
scene=lambda i,**more: {'id':f's{i}','audio':f'audio/{i}.wav','text':'시험 장면입니다.',**more}
shutil.rmtree(L,ignore_errors=True); shutil.copytree(os.path.join(P,'built'),os.path.join(L,'강의-덱')); lecture('강의-덱','index.html',[scene(1,page=1,steps=at('highlight','첫쪽의 글')),scene(2,page=2,click=1)])
lecture('강의-html','문서.html',[scene(1,show={'text':'분산'},steps=at('highlight','분산')),scene(2,show={'text':'표준편차'},steps=at('circle','표준편차'))]); w(os.path.join(L,'강의-html','문서.html'),'<!doctype html><meta charset="utf-8"><h1>강의 문서</h1><p>첫 줄의 분산 설명</p>'+'<p>채움 글</p>'*60+'<p>둘째 줄의 표준편차 설명</p>')
