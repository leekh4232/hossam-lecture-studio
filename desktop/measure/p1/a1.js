await open('/tmp/p1/doc/a1.pdf');
await T('양식 칸 위에서 펜',async()=>{tool('pen');await zz(300);line([.2,.2],[.45,.2]);await zz(1200);return[kinds(),D().activeElement.tagName]});
await T('보기에서 칸 누르기',async()=>{await mode('view');return D().elementFromPoint(center($('.field')).clientX,center($('.field')).clientY).className});
