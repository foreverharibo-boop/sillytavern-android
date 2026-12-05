const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { chromium } = require('playwright');
const code = fs.readFileSync(__dirname + '/../app/src/main/assets/reply-alerts.js', 'utf8');
let browser;
test.before(async()=>{ browser=await chromium.launch({executablePath:process.env.POPUP_CHROMIUM||undefined,args:['--no-sandbox']}); });
test.after(async()=>{await browser?.close();});
async function fixture(fail=false) {
 const context=await browser.newContext();const page=await context.newPage();const requests=[];
 const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aN1cAAAAASUVORK5CYII=','base64');
 await page.route('http://silly.test/**',route=>{
  const url=new URL(route.request().url());
  if(url.pathname==='/thumbnail'){requests.push(url.searchParams.get('file'));return route.fulfill({status:fail?404:200,contentType:'image/png',body:fail?'':png});}
  return route.fulfill({contentType:'text/html',body:'<!doctype html><body>Chat</body>'});
 });
 await page.goto('http://silly.test/');
 await page.evaluate(()=>{
  window.events={};window.notices=[];window.ctx={chat:[],groupId:'group',characterId:0,characters:[{name:'A',avatar:'A.png'},{name:'B',avatar:'B.png'}],eventTypes:{MESSAGE_RECEIVED:'received',CHARACTER_MESSAGE_RENDERED:'rendered',CHAT_CHANGED:'changed'},eventSource:{on(name,fn){window.events[name]=fn;}}};
  window.SillyTavern={getContext:()=>window.ctx};
 });
 await page.evaluate(`(function(nativeToken){${code}})('token')`);
 await page.evaluate(()=>{const pair=new MessageChannel();pair.port1.onmessage=e=>window.notices.push(JSON.parse(e.data));window.postMessage('token',location.origin,[pair.port2]);});
 await page.waitForFunction(()=>window.notices.some(e=>e.kind==='ready'));
 return {context,page,requests};
}
test('group reply uses actual speaker thumbnail and sends only a bounded raster',async()=>{
 const {context,page,requests}=await fixture();
 await page.evaluate(()=>{ctx.chat.push({name:'B',mes:'private reply',original_avatar:'B.png'});events.received(0,'normal');});
 await page.waitForFunction(()=>notices.some(e=>e.kind==='reply'));
 const notice=await page.evaluate(()=>notices.find(e=>e.kind==='reply'));
 assert.equal(notice.name,'B');assert.deepEqual(requests,['B.png']);
 assert.ok(notice.avatar.startsWith('data:image/png;base64,'));assert.ok(notice.avatar.length<100000);
 assert.ok(!JSON.stringify(notice).includes('private reply'));
 await context.close();
});
test('missing avatars do not suppress reply notifications',async()=>{
 const {context,page}=await fixture(true);
 await page.evaluate(()=>{ctx.chat.push({name:'B',mes:'reply',original_avatar:'missing.png'});events.received(0,'normal');});
 await page.waitForFunction(()=>notices.some(e=>e.kind==='reply'));
 assert.equal(await page.evaluate(()=>notices.find(e=>e.kind==='reply').avatar),undefined);
 await context.close();
});
test('external avatar URLs are not fetched and still get a reply notification',async()=>{
 const {context,page,requests}=await fixture();
 await page.evaluate(()=>{ctx.chat.push({name:'B',mes:'reply',force_avatar:'https://external.invalid/private.png'});events.received(0,'normal');});
 await page.waitForFunction(()=>notices.some(e=>e.kind==='reply'));
 assert.deepEqual(requests,[]);assert.equal(await page.evaluate(()=>notices.find(e=>e.kind==='reply').avatar),undefined);
 await context.close();
});
test('chat changes before avatar completion discard obsolete notifications',async()=>{
 const {context,page}=await fixture();
 await page.evaluate(()=>{ctx.chat.push({name:'B',mes:'reply',original_avatar:'B.png'});events.received(0,'normal');ctx.chat=[];events.changed();});
 await page.waitForTimeout(950);
 assert.equal(await page.evaluate(()=>notices.filter(e=>e.kind==='reply').length),0);
 await context.close();
});

test('new swipe uses its speaker portrait and never also emits a normal reply',async()=>{
 const {context,page,requests}=await fixture();
 await page.evaluate(()=>{
  ctx.chat.push({name:'B',mes:'new swipe',original_avatar:'B.png',swipe_id:1,swipes:['old','new swipe']});
  events.received(0,'swipe');
 });
 await page.waitForFunction(()=>notices.some(e=>e.kind==='swipe'));
 const notices=await page.evaluate(()=>window.notices.filter(e=>e.kind!=='ready'));
 assert.equal(notices.length,1);assert.equal(notices[0].kind,'swipe');assert.equal(notices[0].name,'B');
 assert.ok(notices[0].avatar.startsWith('data:image/png;base64,'));assert.deepEqual(requests,['B.png']);
 await context.close();
});
test('simulation captures its own portrait before switching rooms and survives that switch',async()=>{
 const {context,page,requests}=await fixture();
 await page.evaluate(()=>{
  window.dispatchEvent(new CustomEvent('simulation-manager:response-completed',{detail:{
   source:'SimulationManager-Haribo',version:1,id:'run-multi',operation:'multi-send',name:'B',avatar:'B.png',avatarKind:'file'
  }}));
  ctx.chat=[];ctx.characterId=0;events.changed();
 });
 await page.waitForFunction(()=>notices.some(e=>e.kind==='simulation'));
 const notice=await page.evaluate(()=>notices.find(e=>e.kind==='simulation'));
 assert.equal(notice.name,'B');assert.deepEqual(requests,['B.png']);assert.ok(notice.avatar.startsWith('data:image/png;base64,'));
 await context.close();
});
