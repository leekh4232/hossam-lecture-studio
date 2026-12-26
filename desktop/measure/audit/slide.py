import re,sys
src=open(__file__.replace('slide.py','app.py'),encoding='utf-8').read(); src=src[:src.rindex("for n,f in (")]
exec(compile(src,'app.py','exec'))
def inv(what,args='{}',wait=170):
    js(f"(()=>{{window.__r=null;window.__TAURI_INTERNALS__.invoke('{what}',{args}).then(v=>window.__r='됨 '+JSON.stringify(v),e=>window.__r='오류 '+String(e))}})()")
    t=time.time()
    while time.time()-t<wait:
        r=js('window.__r')
        if r: return round(time.time()-t),r[:1200]
        time.sleep(1)
    return '답 없음'
D=json.dumps(os.path.join(HERE,'deck','slides.md'))
log('PATH의 node',subprocess.run('where node & node -v',shell=True,capture_output=True,text=True).stdout.split())
p=start(r'deck\slides.md'); log(js(S))
log('1. 아무것도 없을 때 찾기',inv('slidev_find','{path:%s}'%D)); log('2. 설치',inv('slidev_install')); log('3. 설치 뒤 찾기',inv('slidev_find','{path:%s}'%D))
log('4. npm -g 설치',subprocess.run('npm install -g @slidev/cli@53.5.1 @slidev/theme-default@0.25.0 --no-audit --no-fund',shell=True,capture_output=True,text=True,errors='replace').stdout[-200:])
log('5. -g 뒤 찾기',inv('slidev_find','{path:%s}'%D)); log('6. 띄우기',inv('slidev_start','{path:%s,id:"a1",allowed:true}'%D)); shot('slidev'); end(p)
