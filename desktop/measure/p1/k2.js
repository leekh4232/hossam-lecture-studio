await inv('test_pick',{path:'/tmp/p1/src/scan.pdf'});await until(()=>sheet()||(name()==='scan.pdf'&&$('#empty').hidden),12000);hear(W());setup();
await T('되살리기 물음',()=>[name(),sheetText()]);if(sheet()){await press('되살리기');await until(()=>$('.page canvas'));await zz(1500);await T('되살림',()=>[kinds(),dirty()]);}
