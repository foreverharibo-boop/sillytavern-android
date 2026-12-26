const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {chromium} = require('playwright');
const code = fs.readFileSync(__dirname + '/../app/src/main/assets/dialog-theme.js', 'utf8');
let browser;
test.before(async () => { browser = await chromium.launch({executablePath:process.env.POPUP_CHROMIUM, args:['--no-sandbox']}); });
test.after(async () => { await browser?.close(); });
test('reads live theme colors without changing prompt styles, draft, or DOM', async () => {
  const page = await browser.newPage();
  await page.setContent('<style>body{--SmartThemeBlurTintColor:rgba(39,56,42,.5);--SmartThemeBodyColor:#fafaf8}#completion_prompt_manager_popup{backdrop-filter:blur(12px);opacity:.8}</style><div id="completion_prompt_manager_popup"><textarea>편집 중 {{char}}</textarea></div>');
  const before = await page.content();
  const colors = await page.evaluate(code);
  assert.ok(colors.background.every((v, i) => Math.abs(v - [39,56,42,128][i]) <= 1));
  assert.deepEqual(colors.foreground, [250,250,248,255]);
  assert.equal(await page.content(), before);
  await page.evaluate(() => document.body.style.setProperty('--SmartThemeBlurTintColor', '#f4f3ef'));
  assert.deepEqual((await page.evaluate(code)).background, [244,243,239,255]);
  assert.equal(await page.locator('textarea').inputValue(), '편집 중 {{char}}');
  assert.equal(await page.locator('#completion_prompt_manager_popup').evaluate(el => getComputedStyle(el).backdropFilter), 'blur(12px)');
  await page.close();
});
test('missing or invalid theme colors return null for native fallback', async () => {
  const page = await browser.newPage();
  await page.setContent('<body style="--SmartThemeBodyColor:invalid"><p>Server unavailable</p></body>');
  assert.deepEqual(await page.evaluate(code), {background:null,foreground:null});
  await page.close();
});

test('unchanged theme polling reuses the canvas and avoids repeated pixel readback',async()=>{
 const page=await browser.newPage();
 try {
  await page.setContent('<body style="--SmartThemeBlurTintColor:#123456;--SmartThemeBodyColor:#abcdef"></body>');
  await page.evaluate(()=>{
   window.canvases=0;window.readbacks=0;
   const create=document.createElement.bind(document);document.createElement=(name,...args)=>{if(name==='canvas')canvases++;return create(name,...args);};
   const read=CanvasRenderingContext2D.prototype.getImageData;
   CanvasRenderingContext2D.prototype.getImageData=function(...args){readbacks++;return read.apply(this,args);};
  });
  for(let i=0;i<100;i++)await page.evaluate(code);
  assert.deepEqual(await page.evaluate(()=>[canvases,readbacks]),[1,2]);
  await page.evaluate(()=>document.body.style.setProperty('--SmartThemeBodyColor','#ffffff'));
  assert.deepEqual((await page.evaluate(code)).foreground,[255,255,255,255]);
  assert.deepEqual(await page.evaluate(()=>[canvases,readbacks]),[1,3]);
 }finally{await page.close();}
});

test('theme reads yield during interaction without forcing style or pixel work',async()=>{
 const page=await browser.newPage();
 try{
  await page.setContent('<body style="--SmartThemeBodyColor:#abcdef"></body>');
  await page.evaluate(()=>{window.__sillyFlightKeyboardV1={interactionBusy:()=>true};window.styleReads=0;const read=window.getComputedStyle;window.getComputedStyle=(...a)=>{styleReads++;return read(...a);};});
  assert.equal(await page.evaluate(code),null);assert.equal(await page.evaluate(()=>styleReads),0);
  await page.evaluate(()=>window.__sillyFlightKeyboardV1.interactionBusy=()=>false);
  assert.deepEqual((await page.evaluate(code)).foreground,[171,205,239,255]);
 }finally{await page.close();}
});

test('app popup palette reuses unchanged color pixels and resumes after scrolling',async()=>{
 const page=await browser.newPage();
 try{
  await page.setContent('<body style="--SmartThemeBlurTintColor:#123456;--SmartThemeBodyColor:#ffffff"></body>');
  await page.evaluate(()=>{window.readbacks=0;const read=CanvasRenderingContext2D.prototype.getImageData;CanvasRenderingContext2D.prototype.getImageData=function(...a){readbacks++;return read.apply(this,a)};});
  await page.evaluate(fs.readFileSync(__dirname+'/../app/src/main/assets/popup-palette.js','utf8'));
  await page.evaluate(()=>{for(let i=0;i<100;i++)window.__sillyFlightPaletteV1.read()});
  assert.equal(await page.evaluate(()=>readbacks),2);
  await page.evaluate(()=>{window.__sillyFlightKeyboardV1={interactionBusy:()=>true};document.body.style.setProperty('--SmartThemeBlurTintColor','#ffffff');window.__sillyFlightPaletteV1.read()});
  assert.equal(await page.evaluate(()=>readbacks),2);
  await page.evaluate(()=>{window.__sillyFlightKeyboardV1.interactionBusy=()=>false;window.__sillyFlightPaletteV1.read()});
  assert.equal(await page.evaluate(()=>readbacks),3);
 }finally{await page.close();}
});
