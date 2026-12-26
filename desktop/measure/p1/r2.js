const S='/tmp/p1/doc/';
await open(S+'tagged.pdf');
await T('태그 달린 PDF 첫 쪽 지우기',async()=>{await mode('pages');await until(()=>$$('#grid .thumb').length);await zz(400);$$('#grid .thumb')[0].dispatchEvent(new (W().MouseEvent)('click',{bubbles:true,cancelable:true,detail:1}));await zz(200);$('#gbar [data-act=delete],#strip [data-act=delete]').click();await zz(900);if(sheet())await press('삭제');return[$$('#pages .page').length,dirty(),await saveNow()]});
await open(S+'signed.pdf');
const pen=async y=>{tool('pen');await zz(200);line([.1,y],[.5,y]);await zz(900)};
await T('파일이 없어진 뒤 저장',async()=>{await pen(.6);await sh('mv /tmp/p1/doc/signed.pdf /tmp/p1/doc/signed-was.pdf');return saveNow()});
await T('그대로 저장',async()=>{await press('그대로 저장');await until(()=>!dirty(),6000);await sh('ls -la /tmp/p1/doc/signed*');return[dirty(),sheet(),toast()]});
await T('그 뒤에는 묻지 않음',async()=>{await pen(.65);return saveNow()});
