from lib import *
def t_narrow(a):
    """90 좁은 창의 미니맵과 북마크"""
    a.start(); a.open(a.f('문서','가.md'))
    r=a.js("""(async()=>{const f=P.frame();f.style.width='1000px';await P.sleep(300);const w=P.v(),q=P.q;const see=s=>{const b=q(s).getBoundingClientRect();const e=P.d().elementFromPoint(b.x+b.width/2,b.y+b.height/2);return b.width>50&&!!e&&q('#v-right').contains(e)};
     const before=see('#v-right');await P.item('#view-menu','미니맵');await P.sleep(700);const map=see('#v-minimap');q('#v-right [data-tab=bookmarks]').click();await P.sleep(300);const marks=see('#v-bookmarks');q('#v-right [data-tab=minimap]').click();await P.item('#view-menu','미니맵');await P.sleep(500);const r=q('#v-right').getBoundingClientRect();return {w:w.innerWidth,before,map,marks,after:r.x>=w.innerWidth}})()""")
    ok(90,'좁은 창에서도 미니맵과 북마크가 뜨고 닫힘',r['w']<=1000 and not r['before'] and r['map'] and r['marks'] and r['after'],r)
