const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {chromium}=require('playwright');
const code=fs.readFileSync(__dirname+'/../app/src/main/assets/popup-palette.js','utf8')+'\n'+fs.readFileSync(__dirname+'/../app/src/main/assets/downloads.js','utf8');
let browser;
test.before(async()=>{browser=await chromium.launch({executablePath:process.env.POPUP_CHROMIUM,headless:true,args:['--no-sandbox']});});
test.after(async()=>{await browser?.close();});
async function fixture(){
 const page=await browser.newPage();page.setDefaultTimeout(5000);
 await page.route('https://silly.test/**',async route=>{
  const path=new URL(route.request().url()).pathname;
  if(path==='/image')return route.fulfill({contentType:'image/png',headers:{'content-disposition':"attachment; filename*=UTF-8''%EC%BA%90%EB%A6%AD%ED%84%B0.png"},body:Buffer.from([137,80,78,71,0,255,1,2])});
  if(path==='/fail')return route.fulfill({status:401,body:'Unauthorized'});
  if(path==='/oversize')return route.fulfill({headers:{'content-length':'70000000'},body:'x'});
  return route.fulfill({contentType:'text/html',body:'<p id="text">Select this text normally</p><textarea></textarea><img id="img" src="/image">'});
 });
 await page.goto('https://silly.test/');
 await page.evaluate(`(function(nativeToken){${code}\n})('test-token')`);
 await page.evaluate(()=>{
  window.messages=[];window.rejectNext=false;
  const channel=new MessageChannel();
  channel.port1.onmessage=e=>{
   const m=JSON.parse(e.data);messages.push(m);
   channel.port1.postMessage(JSON.stringify({req:m.req,ok:!rejectNext,error:rejectNext?'저장 창을 닫아 줘.':undefined}));
   rejectNext=false;
  };
  window.postMessage('test-token',location.origin,[channel.port2]);
 });
 return page;
}
async function finished(page){await page.waitForFunction(()=>messages.some(x=>x.kind==='end'));return page.evaluate(()=>messages);}
test('download error notice follows the same opaque theme palette',async()=>{
 const page=await fixture();
 try {
  await page.evaluate(()=>{
   document.body.style.setProperty('--SmartThemeBlurTintColor','#f8f4e8');
   document.body.style.setProperty('--SmartThemeBodyColor','#43394f');
   const a=document.createElement('a');a.href='/fail';a.download='failed.png';a.click();
  });
  const box=page.locator('#__flight_download_notice');await box.waitFor();
  assert.equal(await box.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(248, 244, 232)');
  assert.equal(await box.evaluate(e=>getComputedStyle(e).color),'rgb(67, 57, 79)');
 } finally {await page.close();}
});
function bytes(messages){return Buffer.concat(messages.filter(x=>x.kind==='chunk').map(x=>Buffer.from(x.data,'base64')));}
for (const [name,type,body] of [
 ['신 대화.jsonl','application/octet-stream','{"name":"신","mes":"안녕 💗"}\n{"mes":"다음 대화"}\n'],
 ['기억 로어북.json','application/json',JSON.stringify({entries:{0:{content:'기억 🐹',keys:['신']}}})]
]) test(`export ${name} uses the same save flow and preserves all bytes`,async()=>{
 const page=await fixture();
 await page.evaluate(({name,type,body})=>{
  const url=URL.createObjectURL(new Blob([body],{type}));
  const a=document.createElement('a');a.href=url;a.download=name;a.click();URL.revokeObjectURL(url);
 },{name,type,body});
 const messages=await finished(page);
 assert.equal(messages[0].name,name);assert.equal(messages[0].mime,type);
 assert.deepEqual(bytes(messages),Buffer.from(body));
 await page.waitForFunction(()=>!document.getElementById('__flight_download_notice'));
 assert.equal(page.url(),'https://silly.test/');await page.close();
});
test('detached blob anchor survives immediate revoke; chunked bytes and Unicode name are exact',async()=>{
 const page=await fixture();
 await page.evaluate(()=>{
  const data=Uint8Array.from({length:100000},(_,i)=>i%256);
  const url=URL.createObjectURL(new Blob([data],{type:'image/png'}));
  const a=document.createElement('a');a.href=url;a.download='그남.png';a.click();URL.revokeObjectURL(url);
 });
 const messages=await finished(page);assert.equal(messages.filter(x=>x.kind==='begin').length,1);
 assert.equal(messages[0].name,'그남.png');assert.equal(messages[0].size,100000);
 assert.deepEqual(bytes(messages),Buffer.from(Array.from({length:100000},(_,i)=>i%256)));
 assert.deepEqual(messages.filter(x=>x.kind==='chunk').map(x=>x.seq),[0,1,2]);await page.close();
});
test('visible download click uses existing page credentials and response filename without navigating',async()=>{
 const page=await fixture();
 await page.evaluate(()=>{const a=document.createElement('a');a.href='/image';a.download='';a.textContent='Save';document.body.append(a);window.fetches=[];const f=fetch;window.fetch=(...args)=>{fetches.push(args);return f(...args)};});
 await page.getByText('Save',{exact:true}).click();const messages=await finished(page);
 assert.equal(messages[0].name,'캐릭터.png');assert.equal(messages[0].mime,'image/png');
 assert.equal(await page.evaluate(()=>fetches[0][1].credentials),'same-origin');
 assert.deepEqual(bytes(messages),Buffer.from([137,80,78,71,0,255,1,2]));assert.equal(page.url(),'https://silly.test/');await page.close();
});
test('image menu passes no big data URL; original bytes save, normal text selection is unaffected',async()=>{
 const page=await fixture();
 await page.evaluate(()=>{document.querySelector('#img').src='data:image/png;base64,'+btoa('x'.repeat(90000));});
 await page.locator('#img').dispatchEvent('contextmenu');await page.waitForFunction(()=>messages.some(x=>x.kind==='image'));
 assert.ok(JSON.stringify(await page.evaluate(()=>messages[0])).length<200);
 await page.evaluate(()=>window.__sillyFlightDownloadsV1.saveSelected());const messages=await finished(page);assert.equal(bytes(messages).length,90000);
 await page.locator('#text').dblclick({position:{x:18,y:9}});assert.ok(await page.evaluate(()=>getSelection().toString().length>0));
 await page.locator('textarea').fill('still editable');assert.equal(await page.locator('textarea').inputValue(),'still editable');await page.close();
});
test('HTTP failures, oversized responses, unsupported schemes and rejected begin never finish',async()=>{
 const page=await fixture();
 for(const url of ['/fail','/oversize','javascript:alert(1)']){
  await page.evaluate(url=>window.__sillyFlightDownloadsV1.save(new URL(url,location.href).href),url);
  assert.equal(await page.evaluate(()=>messages.filter(x=>x.kind==='end').length),0);
 }
 await page.evaluate(async()=>{rejectNext=true;await window.__sillyFlightDownloadsV1.save('data:image/png;base64,YQ==')});
 assert.equal(await page.evaluate(()=>messages.filter(x=>x.kind==='chunk').length),0);
 assert.equal(await page.evaluate(()=>messages.filter(x=>x.kind==='end').length),0);await page.close();
});
test('reinject reconnect does not stack interception, non-download links keep normal events',async()=>{
 const page=await fixture();
 await page.evaluate(`(function(nativeToken){${code}\n})('next-token')`);
 await page.evaluate(()=>{
  const channel=new MessageChannel();channel.port1.onmessage=e=>{const m=JSON.parse(e.data);messages.push(m);channel.port1.postMessage(JSON.stringify({req:m.req,ok:true}));};
  window.postMessage('next-token',location.origin,[channel.port2]);
 });
 await page.evaluate(async()=>{await window.__sillyFlightDownloadsV1.save('data:image/png;base64,YQ==','a.png')});
 const messages=await finished(page);assert.equal(messages.filter(x=>x.kind==='begin').length,1);assert.ok(messages.every(x=>x.token==='next-token'));
 await page.evaluate(()=>{window.clicked=0;const a=document.createElement('a');a.href='#ok';a.onclick=e=>{e.preventDefault();clicked++};a.click()});assert.equal(await page.evaluate(()=>clicked),1);await page.close();
});
