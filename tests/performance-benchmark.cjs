// Reproducible operation counts against the source of the 0.1.50 release.
// These are synthetic browser/VM workloads, not measurements of phone frame time.
const fs=require('node:fs');
const vm=require('node:vm');
const {execFileSync}=require('node:child_process');
const {chromium}=require('playwright');
const base='59a7ca1c43a28aeaa58633f11caf4a1befa83b28';
const source=(name,before)=>before?execFileSync('git',['show',`${base}:app/src/main/assets/${name}`],{encoding:'utf8'}):fs.readFileSync(`${__dirname}/../app/src/main/assets/${name}`,'utf8');
function alerts(before){
 const handlers={},intervals=[],ctx={chat:[],event_types:{MESSAGE_RECEIVED:'received'},eventSource:{on:(k,fn)=>handlers[k]=fn}};
 const window={addEventListener(){},SillyTavern:{getContext:()=>ctx}};window.top=window;
 let count=0;const math=Object.create(Math);math.imul=(a,b)=>{count++;return Math.imul(a,b);};
 vm.runInNewContext(source('reply-alerts.js',before),{window,nativeToken:'test',setInterval:fn=>intervals.push(fn),Math:math});
 for(let i=0;i<64;i++){ctx.chat.push({mes:'x'.repeat(10000),extra:{}});handlers.received(i,'normal');}
 count=0;for(let i=0;i<100;i++)intervals.forEach(fn=>fn());return count;
}
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.POPUP_CHROMIUM,args:['--no-sandbox']});
 const result={baseline:base,workloads:{}};
 try{for(const before of [true,false]){
  const label=before?'before':'after',r={};result.workloads[label]=r;
  r.idleHashCharacters=alerts(before);
  let page=await browser.newPage();
  await page.setContent('<body style="--SmartThemeBlurTintColor:#123456;--SmartThemeBodyColor:#abcdef"></body>');
  await page.evaluate(()=>{window.canvases=0;window.readbacks=0;const create=document.createElement.bind(document);document.createElement=(n,...a)=>{if(n==='canvas')canvases++;return create(n,...a);};const read=CanvasRenderingContext2D.prototype.getImageData;CanvasRenderingContext2D.prototype.getImageData=function(...a){readbacks++;return read.apply(this,a);};});
  for(let i=0;i<100;i++)await page.evaluate(source('dialog-theme.js',before));
  Object.assign(r,await page.evaluate(()=>({themeCanvases:canvases,themeReadbacks:readbacks})));await page.close();
  page=await browser.newPage();
  await page.setContent('<select id="s">'+Array.from({length:2500},(_,i)=>`<option>Book ${i}</option>`).join('')+'</select>');
  await page.evaluate(source('popup-palette.js',before)+'\n'+source('select-popup.js',before));
  r.firstMenuBatch=await page.evaluate(()=>{document.querySelector('select').dispatchEvent(new MouseEvent('click',{bubbles:true}));return Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot).shadowRoot.querySelectorAll('.option').length;});
  await page.waitForFunction(()=>{const r=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot).shadowRoot;return !r.querySelector('.list').hasAttribute('aria-busy');});
  await page.evaluate(()=>{window.buttons=0;const create=document.createElement.bind(document);document.createElement=(n,...a)=>{if(n==='button')buttons++;return create(n,...a);};});
  await page.locator('input[type=search]').fill('Book 2499');
  await page.waitForFunction(()=>{const r=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot).shadowRoot;return !r.querySelector('.list').hasAttribute('aria-busy');});
  await page.locator('input[type=search]').fill('');
  await page.waitForFunction(()=>{const r=Array.from(document.querySelectorAll('div')).find(e=>e.shadowRoot).shadowRoot;return !r.querySelector('.list').hasAttribute('aria-busy');});
  r.searchCreatedButtons=await page.evaluate(()=>buttons);await page.close();
  page=await browser.newPage();await page.setContent('<body></body>');await page.evaluate(source('toast-layer.js',before));
  r.toastSubtreeScans=await page.evaluate(async()=>{let count=0;const query=Element.prototype.querySelectorAll;Element.prototype.querySelectorAll=function(s){if(s==='dialog, #toast-container')count++;return query.call(this,s);};for(const remove of [true,false]){const root=document.createElement('section');document.body.append(root);for(let i=0;i<1000;i++){const row=document.createElement('div');row.innerHTML='<span>row</span>';root.append(row);}if(remove)root.remove();}await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));return count;});await page.close();
 }}finally{await browser.close();}
 console.log(JSON.stringify(result,null,2));
})().catch(e=>{console.error(e);process.exitCode=1;});
