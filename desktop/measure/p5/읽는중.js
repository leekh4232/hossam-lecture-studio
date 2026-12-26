await until(()=>now().hvDraft);await until(()=>!$('asks').hidden);$('asks').querySelector('button').click();await until(()=>!$('stage').hidden,45000);await sleep(1500);const says=()=>all('[data-key=say]',$('panel'));
say('!밖에서');let reading=false;const T=w.performance;await sleep(3900);const s0=says()[0].value;// 읽는 동안 고침: 다시 읽기 전이나 도중에 넣음
const el=says()[0];el.focus();el.value='읽는 동안 고친 글';el.dispatchEvent(new w.Event('input',{bubbles:true}));el.blur();await sleep(12000);ok('검토6','읽는 동안 고친 글이 남음',says()[0].value==='읽는 동안 고친 글',s0,'→',says()[0].value,'안내',!$('outside').hidden);
