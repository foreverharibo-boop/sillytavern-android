const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const {chromium}=require('playwright');
const code=fs.readFileSync(__dirname+'/../app/src/main/assets/popup-palette.js','utf8')+'\n'+fs.readFileSync(__dirname+'/../app/src/main/assets/select-popup.js','utf8');
let browser;
test.before(async()=>{browser=await chromium.launch({executablePath:process.env.POPUP_CHROMIUM || undefined,headless:true,args:['--no-sandbox']});});
test.after(async()=>{await browser?.close();});
async function fixture(content, dark=false, mobile=true){
 const context=await browser.newContext({viewport:{width:390,height:844},hasTouch:mobile,isMobile:mobile});
 const page=await context.newPage();page.setDefaultTimeout(5000);
 await page.setContent(`<meta name="viewport" content="width=device-width,initial-scale=1"><style>:root{--SmartThemeBlurTintColor:${dark?'#18201a':'#eaf0e4'};--SmartThemeBodyColor:${dark?'rgb(238,238,238)':'rgb(30,40,30)'}}body{font:16px sans-serif;padding:20px;background:${dark?'#18201a':'#eaf0e4'}}select{width:300px;height:42px}textarea{display:block;height:100px;width:300px}</style>${content}`);
 await page.evaluate(code);return {context,page};
}
test('compact mobile layout, filtering preserves original option index and emits input/change once',async()=>{
 const {context,page}=await fixture(`<label for="s">시뮬레이션</label><select id="s">${Array.from({length:25},(_,i)=>`<option value="v${i}">${i===0?'{{user}}가 {{char}}를 화나게 한 횟수와 예시':i===9?'인스타 라이브 켜놓고 잠깐 애 좀 봐주세요 하고 사라지기':'시뮬레이션 '+i}</option>`).join('')}</select>`);
 await page.evaluate(()=>{window.events=[];for(const type of ['input','change'])document.querySelector('select').addEventListener(type,e=>events.push(e.type));});
 await page.locator('#s').tap();await page.locator('dialog').waitFor({state:'visible'});
 const box=await page.locator('dialog').boundingBox();assert.ok(box.width<=358.5);assert.ok(box.height<=844*.69);
 assert.equal(await page.locator('.option').first().evaluate(e=>getComputedStyle(e).fontSize),'14px');
 if(process.env.POPUP_SCREENSHOT_DIR) await page.screenshot({path:process.env.POPUP_SCREENSHOT_DIR+'/select-popup-light.png'});
 await page.locator('input[type=search]').fill('라이브');assert.equal(await page.locator('.option').count(),1);
 await page.locator('.option').click();assert.equal(await page.locator('#s').inputValue(),'v9');
 assert.deepEqual(await page.evaluate(()=>events),['input','change']);await context.close();
});
test('disabled options/groups, duplicate values, and literal markup labels are safe',async()=>{
 const {context,page}=await fixture('<select id="s"><option>A</option><optgroup label="잠김" disabled><option>disabled group</option></optgroup><option disabled>disabled item</option><option value="same">first</option><option value="same">&lt;img src=x onerror=alert(1)&gt;</option></select>');
 await page.locator('#s').tap();assert.equal(await page.locator('.option:disabled').count(),2);
 assert.equal(await page.locator('dialog img').count(),0);
 await page.locator('dialog').getByRole('option',{name:'<img src=x onerror=alert(1)>'}).click();
 assert.equal(await page.locator('#s').evaluate(e=>e.selectedIndex),4);await context.close();
});
test('cancel/back leaves value unchanged, repeated injection and reopen work',async()=>{
 const {context,page}=await fixture('<select id="s"><option>A</option><option>B</option></select>');
 await page.evaluate(code);await page.locator('#s').tap();
 assert.equal(await page.locator('dialog').count(),1);
 assert.equal(await page.evaluate(()=>window.__sillyFlightSelectPopupV1.closeIfOpen()),true);
 assert.equal(await page.locator('#s').inputValue(),'A');await page.locator('#s').tap();
 await page.keyboard.press('Escape');await page.locator('dialog').waitFor({state:'hidden'});
 await page.locator('#s').tap();await page.locator('dialog').getByRole('option',{name:'B',exact:true}).click();
 assert.equal(await page.locator('#s').inputValue(),'B');await context.close();
});
test('multi-select and listboxes stay native; text selection and text editing remain available',async()=>{
 const {context,page}=await fixture('<p id="text">Select this text normally</p><textarea>Editable words</textarea><select multiple id="m"><option>A</option><option>B</option></select><select size="3" id="l"><option>A</option><option>B</option></select>',false,false);
 await page.locator('#text').dblclick({position:{x:18,y:9}});assert.ok(await page.evaluate(()=>getSelection().toString().length>0));
 await page.locator('textarea').fill('New input');assert.equal(await page.locator('textarea').inputValue(),'New input');
 await page.locator('#m').click();await page.locator('#l').click();assert.equal(await page.locator('dialog[open]').count(),0);await context.close();
});
test('dark mode, live option changes and keyboard choice remain usable',async()=>{
 const {context,page}=await fixture('<label for="s">선택</label><select id="s"><option>A</option><option>B</option></select>',true);
 await page.locator('#s').focus();await page.keyboard.press('ArrowDown');await page.locator('dialog').waitFor({state:'visible'});
 assert.equal(await page.locator('dialog').evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(24, 32, 26)');
 if(process.env.POPUP_SCREENSHOT_DIR) await page.screenshot({path:process.env.POPUP_SCREENSHOT_DIR+'/select-popup-dark.png'});
 await page.evaluate(()=>document.querySelector('#s').add(new Option('C','c')));
 await page.locator('dialog').getByRole('option',{name:'C',exact:true}).waitFor();
 await page.locator('dialog').getByRole('option',{name:'B',exact:true}).focus();await page.keyboard.press('ArrowDown');await page.keyboard.press('Enter');
 assert.equal(await page.locator('#s').inputValue(),'c');await context.close();
});

test('picker uses body theme colors, stays opaque, and recolors without resetting a filtered choice', async () => {
 const {context,page}=await fixture(`<select id="s">${Array.from({length:20},(_,i)=>`<option value="${i}">Book ${i}</option>`).join('')}</select>`);
 try {
  await page.evaluate(()=>{
   document.body.style.setProperty('--SmartThemeBlurTintColor','rgba(248,244,232,.7)');
   document.body.style.setProperty('--SmartThemeBodyColor','#43394f');
  });
  await page.locator('#s').tap();
  const background=()=>page.locator('dialog').evaluate(e=>getComputedStyle(e).backgroundColor);
  // Canvas conversion of transparent theme colors may round a channel by one.
  const bg=(await background()).match(/\d+/g).map(Number);
  assert.equal(bg.length,3);bg.forEach((v,i)=>assert.ok(Math.abs(v-[248,244,232][i])<=1));
  assert.equal(await page.locator('dialog').evaluate(e=>getComputedStyle(e).color),'rgb(67, 57, 79)');
  await page.locator('input[type=search]').fill('Book 19');
  await page.evaluate(()=>{
   document.body.style.setProperty('--SmartThemeBlurTintColor','#20202c');
   document.body.style.setProperty('--SmartThemeBodyColor','#eee6fb');
  });
  await page.waitForFunction(()=>Array.from(document.querySelectorAll('div')).some(host=>{
   const dialog=host.shadowRoot?.querySelector('dialog');
   return dialog && getComputedStyle(dialog).backgroundColor==='rgb(32, 32, 44)';
  }));
  assert.equal(await page.locator('input[type=search]').inputValue(),'Book 19');
  assert.equal(await page.locator('.option').count(),1);
  assert.equal(await page.locator('#s').inputValue(),'0');
  await page.locator('.option').click();assert.equal(await page.locator('#s').inputValue(),'19');
 } finally {await context.close();}
});

test('palette matches native fallback and pauses all polling while hidden or unused', async () => {
 const {context,page}=await fixture('<select><option>A</option></select>');
 try {
  const result=await page.evaluate(()=>{
   document.body.style.setProperty('--SmartThemeBlurTintColor','transparent');
   document.body.style.setProperty('--SmartThemeBodyColor','invalid');
   const fallback=window.__sillyFlightPaletteV1.read();
   const realSet=window.setInterval, realClear=window.clearInterval, timers=new Set();
   window.setInterval=(...args)=>{const id=realSet(...args);timers.add(id);return id;};
   window.clearInterval=id=>{timers.delete(id);realClear(id);};
   const stop=window.__sillyFlightPaletteV1.subscribe(()=>{}), open=timers.size;
   Object.defineProperty(document,'hidden',{configurable:true,value:true});document.dispatchEvent(new Event('visibilitychange'));
   const hidden=timers.size;
   Object.defineProperty(document,'hidden',{configurable:true,value:false});document.dispatchEvent(new Event('visibilitychange'));
   const resumed=timers.size;stop();
   return {fallback,open,hidden,resumed,closed:timers.size};
  });
  assert.equal(result.fallback.surface,'rgb(248, 248, 246)');
  assert.equal(result.fallback.ink,'rgb(32, 34, 36)');
  assert.deepEqual([result.open,result.hidden,result.resumed,result.closed],[1,0,1,0]);
 } finally {await context.close();}
});

// SillyTavern closes unpinned drawers from html's bubbling touchstart/mousedown
// handler (public/script.js). The app picker is a separate body-level shadow
// host, so an uncontained picker gesture otherwise looks like an outside tap.
for (const mobile of [true, false]) {
 test(`picker gestures keep the parent lorebook drawer open (${mobile ? 'touch' : 'mouse'})`, async () => {
  const {context,page}=await fixture(`<section class="openDrawer" id="lorebook"><label for="s">로어북</label><select id="s">${Array.from({length:12},(_,i)=>`<option value="v${i}">Book ${i}</option>`).join('')}</select><textarea id="draft">Keep this lore entry</textarea></section><button id="outside">Outside</button>`,false,mobile);
  try {
   await page.evaluate(fs.readFileSync(__dirname+'/../app/src/main/assets/keyboard-guard.js','utf8'));
   await page.evaluate(()=>{
    window.changes=[];window.outsideGestures=[];
    const drawer=document.querySelector('#lorebook');
    for(const type of ['input','change']) document.querySelector('#s').addEventListener(type,event=>changes.push(event.type));
    for(const type of ['touchstart','mousedown']) document.documentElement.addEventListener(type,event=>{
     if(event.target.closest('#world_popup,.popup,.text_pole,.select2-results'))return;
     if(!event.target.closest('.openDrawer') && !event.target.classList.contains('drawer-icon')){
      outsideGestures.push(event.type);drawer.classList.remove('openDrawer');drawer.hidden=true;
     }
    });
    document.addEventListener('click',event=>{
     if(!event.target.closest('#lorebook'))outsideGestures.push('click');
    });
   });
   const activate=locator=>mobile?locator.tap():locator.click();
   const assertParent=async()=>{
    assert.equal(await page.locator('#lorebook').evaluate(el=>!el.hidden&&el.classList.contains('openDrawer')),true,'lorebook editor stays open');
    assert.equal(await page.locator('#draft').inputValue(),'Keep this lore entry');
    assert.deepEqual(await page.evaluate(()=>outsideGestures),[],'picker gesture must not reach page outside-click handlers');
   };
   await activate(page.locator('#s'));
   await activate(page.locator('input[type=search]'));
   await page.locator('input[type=search]').fill('Book 9');
   await assertParent();
   await activate(page.locator('dialog').getByRole('option',{name:'Book 9',exact:true}));
   await assertParent();
   assert.equal(await page.locator('#s').inputValue(),'v9');
   assert.deepEqual(await page.evaluate(()=>changes),['input','change']);
   await activate(page.locator('#s'));
   await activate(page.locator('.close'));
   await assertParent();
   await activate(page.locator('#s'));
   if(mobile)await page.touchscreen.tap(3,3);else await page.mouse.click(3,3);
   await assertParent();
   assert.equal(await page.locator('dialog').evaluate(el=>el.open),false);
   await activate(page.locator('#outside'));
   assert.equal(await page.locator('#lorebook').evaluate(el=>el.hidden),true,'real outside gestures still close the editor');
  } finally {await context.close();}
 });
}

test('large menus yield, reach the selected row and cancel obsolete search chunks',async()=>{
 const {context,page}=await fixture(`<select id="s">${Array.from({length:2500},(_,i)=>`<option value="v${i}" ${i===2499?'selected':''}>Book ${i}</option>`).join('')}</select>`);
 try {
  const first=await page.evaluate(()=>{
   document.querySelector('#s').dispatchEvent(new MouseEvent('click',{bubbles:true}));
   const root=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot)?.shadowRoot;
   return {count:root.querySelectorAll('.option').length,busy:root.querySelector('.list').getAttribute('aria-busy')};
  });
  assert.ok(first.count>0&&first.count<=80);assert.equal(first.busy,'true');
  await page.locator('.list[aria-busy]').waitFor({state:'detached'});
  assert.equal(await page.locator('.option').count(),2500);
  assert.equal(await page.locator('.option[aria-selected=true]').evaluate(e=>e.getRootNode().activeElement===e),true);
  await page.evaluate(()=>{
   const root=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot)?.shadowRoot;
   const field=root.querySelector('input');
   for(const term of ['Book','Book 2499']){field.value=term;field.dispatchEvent(new Event('input',{bubbles:true}));}
  });
  await page.locator('.list[aria-busy]').waitFor({state:'detached'});
  assert.equal(await page.locator('.option').count(),1);
  assert.equal(await page.locator('.option .label').textContent(),'Book 2499');
  await page.locator('.option').click();assert.equal(await page.locator('#s').inputValue(),'v2499');
 }finally{await context.close();}
});

test('search reuses option buttons and irrelevant select style changes do not rebuild the menu',async()=>{
 const {context,page}=await fixture(`<select id="s">${Array.from({length:160},(_,i)=>`<option value="${i}">Book ${i}</option>`).join('')}</select>`);
 try {
  await page.locator('#s').tap();await page.locator('.list[aria-busy]').waitFor({state:'detached'});
  await page.evaluate(()=>{
   window.createdButtons=0;
   const create=document.createElement.bind(document);document.createElement=(name,...args)=>{if(name==='button')createdButtons++;return create(name,...args);};
   const root=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot)?.shadowRoot;
   window.firstMenuRow=root.querySelector('.option');
  });
  await page.locator('input[type=search]').fill('Book 159');await page.locator('.list[aria-busy]').waitFor({state:'detached'});
  await page.locator('input[type=search]').fill('');await page.locator('.list[aria-busy]').waitFor({state:'detached'});
  assert.equal(await page.evaluate(()=>createdButtons),0);
  assert.equal(await page.locator('.option').first().evaluate(e=>e===firstMenuRow),true);
  await page.evaluate(()=>{
   window.menuReplacements=0;
   const root=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot)?.shadowRoot;
   const list=root.querySelector('.list'), replace=list.replaceChildren.bind(list);
   list.replaceChildren=(...args)=>{menuReplacements++;return replace(...args);};
   for(let i=0;i<100;i++)document.querySelector('#s').style.width=(200+i)+'px';
  });
  await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
  assert.equal(await page.evaluate(()=>menuReplacements),0);
  await page.locator('input[type=search]').fill('Book');
  await page.locator('.close').click();
  await page.evaluate(()=>new Promise(resolve=>setTimeout(resolve,60)));
  assert.equal(await page.locator('dialog').evaluate(e=>e.open),false);
 }finally{await context.close();}
});

test('closing releases large picker rows and cancels pending batches',async()=>{
 const {context,page}=await fixture('<select>'+Array.from({length:2500},(_,i)=>'<option>'+i+'</option>').join('')+'</select>');
 try {
  await page.evaluate(()=>{for(let i=0;i<30;i++){document.querySelector('select').click();window.__sillyFlightSelectPopupV1.closeIfOpen();}});
  await page.waitForTimeout(120);
  assert.equal(await page.locator('.option').count(),0);
  await page.locator('select').tap();
  await page.locator('input[type=search]').fill('2499');
  await page.locator('.option').click();
  assert.equal(await page.locator('select').inputValue(),'2499');
  assert.equal(await page.locator('.option').count(),0);
 }finally{await context.close();}
});
