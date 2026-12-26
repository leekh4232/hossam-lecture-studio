# 「탭 사용」을 끄고 AI가 다른 강의를 여는 경우
import os,sys
os.environ['SET']='{"tabs":false}'; os.environ.setdefault('PORT','18777')
src=open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'ai.py'),encoding='utf-8').read()
head=src.split("o,t=call('lesson_check'")[0].replace("'기다림.js','56'","'끔.js','50','강의 폴더 #1/lesson.json'")
exec(compile(head,'ai','exec'),{**globals()},g:={'__file__':os.path.abspath(__file__)}) if False else exec(compile(head,'ai','exec'),globals())
time.sleep(3)
o,t=call('lesson_play',path=D+'md 강의/lesson.json'); ok('탭 끔','다른 강의를 엶',o,t)
o,t=call('draft_open',path=D+'초안 둘/draft.json'); ok('탭 끔','초안을 엶',o,t)
o,t=call('lesson_play',path=L); ok('탭 끔','다시 강의',o,t); time.sleep(12)

try: o,t=call('lesson_play',path=D+'md 강의/lesson.json'); print('저장하지 않은 편집이 있을 때',o,t[:400])
except Exception as e: print('답을 기다리다 앱이 꺼짐(시험이 끝남)',repr(e)[:80])
time.sleep(6); print(open(H+'/ai-out.txt',encoding='utf-8').read())
p.terminate(); os.name=='nt' or subprocess.run(['pkill','-f','p5/자료'])
