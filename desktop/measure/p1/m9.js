await inv('store_put',{name:'app',value:{id:'mcpPort',value:47711}});await inv('store_put',{name:'app',value:{id:'mcpKey',value:'hlstest'}});
await inv('store_put',{name:'app',value:{id:'mcpDraw',value:true}});await open('/tmp/p1/doc/m9.pdf');await T('켜기',async()=>{const s=await inv('mcp_set',{on:true});return[s.on,s.url,s.error]});
const c=(t,a={})=>sh(`python3 /tmp/p1/mc.py ${t} '${JSON.stringify(a)}'`);
await c('viewer_now');await c('viewer_read',{pages:'2-3',limit:200});mdrag([.13,.173],[.4,.173]);await zz(700);await c('viewer_selection');await c('viewer_tabs');await c('viewer_go',{page:3});await say('쪽',$('#doc-sub').textContent);await c('viewer_go',{to:'first'});
const marks=()=>$$('.layer.ai path').length;
await c('viewer_draw',{page:1,steps:[{do:'highlight',target:{text:'A single planter box',nth:1},id:'a'},{do:'underline',target:{text:'four hours',nth:1}},{do:'circle',target:{text:'Urban Garden Guide'}},{do:'box',target:{area:[.1,.6,.3,.1]}},{do:'arrow',target:{area:[.6,.6,.1,.1]}}]});await zz(6500);await say('그림',[marks(),dirty()]);
await c('viewer_erase',{ids:['a']});await say('하나 지움',marks());await c('viewer_picture');
await c('viewer_draw',{page:1,steps:[{do:'highlight',target:{text:'compost',nth:1},duration_ms:300},{do:'circle',target:{text:'Urban Garden Guide'},start_ms:9000}]});await c('viewer_draw_stop');await say('멈춤',marks());await c('viewer_erase');await say('모두 지움',marks());await c('viewer_draw',{page:1,steps:[{do:'circle',target:{text:'없는 글'}}]});
await T('끄기',async()=>(await inv('mcp_set',{on:false})).on);
