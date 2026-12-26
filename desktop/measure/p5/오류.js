await until(()=>now().hvLesson);await sleep(1500);const li=()=>all('#failed li').map(x=>x.textContent);ok(219,'오류 목록',!$('failed').hidden&&li().length>0,li());
$('failed').querySelector('button').click();await sleep(1500);now();ok(219,'다시 검사',!$('failed').hidden&&li().length>0,li().length);
