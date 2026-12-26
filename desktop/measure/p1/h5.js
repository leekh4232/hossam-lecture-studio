// 겹치지 않는 줄마다 한 번씩, 회차마다 되돌림. 끝의 기울기와 사이 시간을 바꿈
await open('/tmp/p1/doc/h5.pdf');tool('marker');await zz(300);$('[data-free="false"]').click();await zz(300);
const count=async()=>{let l=-1;await until(async()=>{const v=kinds(0).length;if(v===l)return true;l=v;await zz(500);return false},9000);return l};
const q=globalThis.Q??{};const N=30,res=[];
for(let r=0;r<8;r++){const w=[0,2,-2,4,-4,6,1,-6][r],gap=[0,0,5,16,40,0,16,5][r];for(let i=0;i<N;i++){const y=141+16*i;mdrag([.17,y/842],[.36+.01*(i%8),(y+w)/842]);await zz(gap)}
 res.push([w,gap,await count()]);for(let i=0;i<N&&kinds(0).length;i++){M('undo');await until(()=>!$('#undo-btn').disabled||!kinds(0).length,500);await zz(60)}await zz(300);if(kinds(0).length)res.push(['남음',kinds(0).length])}
await say('형광펜 30줄씩 여덟 번',res);
