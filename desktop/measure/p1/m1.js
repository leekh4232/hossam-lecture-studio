// 판서와 양식을 하고 세 갈래로 저장
await open('/tmp/p1/doc/m1.pdf');
await T('열기',()=>[name(),$$('#pages .page').length,$('#doc-sub').textContent]);
await T('펜',async()=>{tool('pen');await zz(300);line([.1,.75],[.5,.75]);line([.1,.78],[.5,.78]);line([.1,.81],[.5,.81]);await zz(900);return kinds(0)});
await T('형광펜(자유)',async()=>{tool('marker');await zz(200);$('[data-free="true"]')?.click();line([.1,.85],[.5,.85]);await zz(700);return kinds(0)});
await T('형광펜(글)',async()=>{$('[data-free="false"]').click();await zz(200);mdrag([.13,.173],[.6,.173]);mdrag([.13,.192],[.6,.192]);await zz(900);return kinds(0)});
await T('도구',()=>$$('#strip button').map(b=>[b.id,b.dataset.tool,b.dataset.kind,b.dataset.free,b.getAttribute('aria-label')||b.title].filter(Boolean).join('/')));
await T('저장1',async()=>[await saveNow()]);
await T('파일 창',()=>inv('test_log',{path:'/tmp/p1/out/m1.step1',text:'x'}));
// 덧붙인 저장 뒤 사본
await zz(200);
await T('지우개',async()=>{tool('eraser');await zz(300);line([.3,.74],[.3,.76]);await zz(900);return kinds(0)});
await T('저장2(전체)',async()=>[await saveNow()]);
await T('실행 취소',async()=>{M('undo');await zz(800);const a=[kinds(0),dirty()];M('redo');await zz(800);return[a,kinds(0),dirty()]});
await T('메모',async()=>{tool('note');await zz(300);mclick([.8,.3]);await zz(800);const t=D().activeElement;const was=t.tagName+'.'+t.className;D().execCommand('insertText',false,'메모 글');t.blur();await zz(800);return[was,kinds(0)]});
await T('글 상자',async()=>{tool('text');await zz(300);mclick([.55,.75]);await zz(800);const t=D().activeElement;D().execCommand('insertText',false,'글 상자 글');await zz(100);t.blur();await zz(900);return[t.tagName+'.'+t.className,kinds(0)]});
await T('저장3',async()=>[await saveNow()]);
