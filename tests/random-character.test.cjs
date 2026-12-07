const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {chromium}=require('playwright');
const assets=__dirname+'/../app/src/main/assets/';
const code=fs.readFileSync(assets+'popup-palette.js','utf8')+'\n'+fs.readFileSync(assets+'random-character.js','utf8');
let browser;
test.before(async()=>{browser=await chromium.launch({executablePath:process.env.POPUP_CHROMIUM,args:['--no-sandbox']});});
test.after(async()=>{await browser?.close();});
async function fixture(histories={}, chars=['A','B','C']) {
 const page=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});page.setDefaultTimeout(7000);
 const calls=[];
 await page.route('http://silly.test/**',async route=>{
  const url=new URL(route.request().url());
  if(url.pathname==='/script.js')return route.fulfill({contentType:'text/javascript',body:'export const isGenerating=()=>window.generating; export const isChatSaving=false;'});
  if(url.pathname.startsWith('/api/')){
   const body=route.request().postDataJSON();calls.push({path:url.pathname,body});
   if(url.pathname==='/api/characters/get')return route.fulfill({json:{avatar:body.avatar_url,chat_size:0}});
   const history=histories[body.avatar_url]??[];
   if(history==='fail')return route.fulfill({status:500,body:'error'});
   if(history==='slow'){await new Promise(r=>setTimeout(r,500));}
   return route.fulfill({json:history==='slow'?[{chat_items:1}]:history});
  }
  if(url.pathname==='/thumbnail')return route.fulfill({status:404,body:''});
  return route.fulfill({contentType:'text/html',body:'<meta name="viewport" content="width=device-width,initial-scale=1"><style>body{--SmartThemeBlurTintColor:#f8f4e8;--SmartThemeBodyColor:#43394f}</style><textarea id="send_textarea"></textarea><div id="chat">Original chat</div>'});
 });
 await page.goto('http://silly.test/');
 await page.evaluate(chars=>{
  window.characters=chars.map(name=>({name,avatar:name+'.png'}));window.chosen=[];window.generating=false;
  window.ctx={characters:window.characters,characterId:undefined,groupId:null,chat:[],getRequestHeaders:()=>({'Content-Type':'application/json'}),
   selectCharacterById:async(id)=>{window.chosen.push(id);window.ctx.characterId=id;}};
  window.SillyTavern={getContext:()=>window.ctx};
 },chars);
 await page.evaluate(code);await page.evaluate(()=>window.__sillyFlightRandomCharacterV1.open());
 return {page,calls};
}
const name=page=>page.locator('.name').textContent();
test('all draws preview only, do not read history or mutate chat, avoid immediate repeats, and escape names',async()=>{
 const {page,calls}=await fixture({},['<img src=x onerror=alert(1)>','B']);
 try {
  await page.locator('.draw').click();const first=await name(page);
  await page.locator('.draw').click();assert.notEqual(await name(page),first);
  assert.equal(calls.length,0);assert.deepEqual(await page.evaluate(()=>chosen),[]);
  assert.equal(await page.locator('#chat').textContent(),'Original chat');
  assert.equal(await page.locator('.name img').count(),0);
  assert.equal(await page.locator('dialog').evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(248, 244, 232)');
 } finally {await page.close();}
});
test('all stored sessions determine played status; greeting-only and no directory are new; filters reuse one scan',async()=>{
 const {page,calls}=await fixture({'A.png':[{chat_items:1},{chat_items:3}],'B.png':[{chat_items:1},{chat_items:1}],'C.png':{error:true}});
 try {
  await page.locator('[data-mode=played]').click();await page.locator('.draw').waitFor({state:'visible'});
  await page.getByText('1명 중에서 뽑을 수 있어요.').waitFor();
  await page.locator('.draw').click();assert.equal(await name(page),'A');
  const requests=calls.length;
  await page.locator('[data-mode=new]').click();await page.locator('.draw').click();const first=await name(page);
  assert.ok(['B','C'].includes(first));await page.locator('.draw').click();assert.notEqual(await name(page),first);
  assert.equal(calls.length,requests);assert.equal(requests,4);
  assert.ok(calls.every(c=>['/api/characters/chats','/api/characters/get'].includes(c.path)));
 } finally {await page.close();}
});
test('failed and malformed history stay unverified and are never guessed to be new',async()=>{
 const {page,calls}=await fixture({'A.png':'fail','B.png':[{file_name:'bad'}],'C.png':[]});
 try {
  await page.locator('[data-mode=new]').click();await page.getByText(/확인하지 못한 2명/).waitFor();
  await page.locator('.draw').click();assert.equal(await name(page),'C');
  assert.equal(calls.filter(c=>c.path.endsWith('/get')).length,0);
 } finally {await page.close();}
});
test('current unsaved conversation counts as played; a group conversation does not count',async()=>{
 const {page,calls}=await fixture({},['A']);
 try {
  await page.evaluate(()=>{ctx.characterId=0;ctx.chat=[{mes:'Greeting'},{mes:'Reply'}];});
  await page.locator('[data-mode=played]').click();await page.locator('.draw').click();assert.equal(await name(page),'A');
  assert.equal(calls.length,0);
  await page.evaluate(()=>{ctx.groupId='group';});await page.locator('.refresh').click();
  await page.getByText('0명 중에서 뽑을 수 있어요.').waitFor();assert.equal(await page.locator('.draw').isDisabled(),true);
 } finally {await page.close();}
});
test('opening uses current avatar index only after explicit action and protects draft and generation',async()=>{
 const {page}=await fixture({},['A','B']);
 try {
  await page.locator('.draw').click();const selected=await name(page);
  await page.evaluate(()=>{ctx.characters.reverse();window.generating=true;});
  await page.locator('.open').click();await page.getByText(/생성이나 저장이 끝난/).waitFor();assert.deepEqual(await page.evaluate(()=>chosen),[]);
  await page.evaluate(()=>{generating=false;document.querySelector('#send_textarea').value='Keep this draft';});
  await page.locator('.open').click();await page.getByText(/작성하거나 수정 중인/).waitFor();assert.deepEqual(await page.evaluate(()=>chosen),[]);
  await page.evaluate(()=>document.querySelector('#send_textarea').value='');await page.locator('.open').click();
  await page.locator('dialog').waitFor({state:'hidden'});
  assert.deepEqual(await page.evaluate(()=>chosen),[selected==='A'?1:0]);
  assert.equal(await page.locator('#chat').textContent(),'Original chat');
 } finally {await page.close();}
});
test('empty library, deleted preview and repeated injection are handled without switching',async()=>{
 const {page}=await fixture({},[]);
 try {
  assert.equal(await page.locator('.draw').isDisabled(),true);
  await page.evaluate(code);assert.equal(await page.locator('dialog').count(),1);
  await page.evaluate(()=>ctx.characters.push({name:'Added',avatar:'new.png'}));await page.locator('.refresh').click();
  await page.locator('.draw').click();await page.evaluate(()=>ctx.characters=[]);await page.locator('.open').click();
  await page.getByText(/목록에서 사라졌어요/).waitFor();assert.deepEqual(await page.evaluate(()=>chosen),[]);
 } finally {await page.close();}
});
test('closing aborts the bounded scan and reopening ignores obsolete results',async()=>{
 const {page,calls}=await fixture(Object.fromEntries(Array.from({length:12},(_,i)=>['C'+i+'.png','slow'])),Array.from({length:12},(_,i)=>'C'+i));
 try {
  await page.locator('[data-mode=new]').click();
  await page.waitForTimeout(70);assert.ok(calls.length<=3);
  assert.equal(await page.evaluate(()=>window.__sillyFlightRandomCharacterV1.closeIfOpen()),true);
  const count=calls.length;
  await page.evaluate(()=>window.__sillyFlightRandomCharacterV1.open());await page.locator('.draw').click();const selected=await name(page);
  await page.waitForTimeout(600);
  assert.equal(calls.length,count);assert.equal(await name(page),selected);
  assert.equal(await page.locator('[data-mode=all]').getAttribute('aria-pressed'),'true');
 } finally {await page.close();}
});
test('small phone layout keeps the preview and actions inside the viewport',async()=>{
 const {page}=await fixture({},['긴 이름의 캐릭터 · 별빛 아래에서']);
 try {
  await page.locator('.draw').click();
  const bounds=await page.locator('dialog').boundingBox();
  assert.ok(bounds.x>=0 && bounds.x+bounds.width<=390 && bounds.y>=0 && bounds.y+bounds.height<=844);
  const button=await page.locator('.open').boundingBox();assert.ok(button.y+button.height<=bounds.y+bounds.height);
  if(process.env.PICKER_SCREENSHOT)await page.screenshot({path:process.env.PICKER_SCREENSHOT});
  await page.setViewportSize({width:640,height:360});
  await page.locator('.open').scrollIntoViewIfNeeded();
  const small=await page.locator('.open').boundingBox();assert.ok(small.y>=0&&small.y+small.height<=360);
 } finally {await page.close();}
});
