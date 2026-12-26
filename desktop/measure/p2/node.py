# 윈도우: Slidev가 없는 컴퓨터에서 설치하고, 띄우고, 끄기(43·105·106)
from lib import *
import export
def srv(): return powershell("(Get-CimInstance Win32_Process -Filter \"name='node.exe'\" | ? CommandLine -match 'slidev-hook' | measure).Count")
def t_install(a):
    """104 105 106"""
    a.start(); a.open(a.f('덱','slides.md')); f=a.invoke('slidev_find',path=a.js("hvShell.tabs().find(t=>t.shown).path")); log(f); ok(104,'Slidev가 없음을 알아봄',f['cli'] is None,f)
    a.js("([...P.d().querySelectorAll('#tools button')].find(b=>b.textContent.includes('Slidev로 보기')).click(),1)"); time.sleep(1); a.js("(P.unanswer(),P.answer('message.*설치할까요','설치'),1)"); a.js("P.wait(()=>P.q('#asks')&&!P.q('#asks').hidden).then(()=>P.click('#asks button'))"); t0=time.time(); seen=[]
    def go():
        w=a.js("P.q('#wait')?.textContent||''"); f=a.js("P.q('#failed')?.textContent||''")
        if w and w not in seen: seen.append(w)
        return f and ('실패',f) or a.js("P.d().body.dataset.slide")=='1'
    r=until(go,300); ok(105,'물은 뒤 앱 전용 폴더에 설치하고 슬라이드가 보임',r is True,round(time.time()-t0),seen,r,a.js("P.said")); ok(106,'서버 하나',srv()=='1',srv())
    export.slides(a,a.f('덱2','slides.md')); ok(106,'덱 둘을 따로 띄움',srv()=='2',srv(),a.js("P.q('#doc').src")); a.js("P.close()"); time.sleep(1.5); ok(106,'닫은 덱의 서버만 끝남',srv()=='1',srv())
    a.stop(); time.sleep(1.5); ok(106,'앱을 끝내면 서버도 끝남',srv()=='0',srv()); a.start(); a.open(a.f('덱','slides.md')); ok(103,'다시 켜면 묻지 않고 뜸',until(lambda: a.js("P.d().body.dataset.slide")=='1',90)); a.stop(kill=False) if False else subprocess.run(['taskkill','/F','/PID',str(a.p.pid)],capture_output=True); a.p.wait(10); a.p=None; time.sleep(2); ok(106,'강제로 끝나도 서버가 함께 끝남',srv()=='0',srv())
