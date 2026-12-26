const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const {chromium} = require('playwright');
const script = fs.readFileSync(__dirname + '/../app/src/main/assets/toast-layer.js', 'utf8');
const keyboard = fs.readFileSync(__dirname + '/../app/src/main/assets/keyboard-guard.js', 'utf8');
let browser;
test.before(async () => { browser = await chromium.launch({executablePath: process.env.POPUP_CHROMIUM || undefined, args: ['--no-sandbox']}); });
test.after(async () => { await browser?.close(); });
async function fixture({install = true, fallback = false} = {}) {
  const context = await browser.newContext({viewport: {width: 390, height: 844}, hasTouch: true, isMobile: true});
  const page = await context.newPage();
  page.setDefaultTimeout(2500);
  await page.setContent(`<meta name="viewport" content="width=device-width,initial-scale=1"><style>
    body{font:16px sans-serif}dialog{width:280px;height:280px;overflow:hidden;transform:translateY(8px)}
    dialog::backdrop{background:#0008}#toast-container{position:fixed;z-index:999999;pointer-events:none}
    #toast-container>div{pointer-events:auto;background:rgb(47,150,180);color:white;padding:12px;width:240px;margin:0 0 6px}
    .toast-top-center{top:12px;left:50%;transform:translateX(-50%)}.toast-bottom-center{bottom:12px;left:50%;transform:translateX(-50%)}
    .toast-top-left{top:12px;left:12px}.toast-top-right{top:12px;right:12px}
    .toast-bottom-left{bottom:12px;left:12px}.toast-bottom-right{bottom:12px;right:12px}
  </style><button id="pageButton">Page action</button><dialog id="b"><input id="search"><button id="bButton">Second action</button></dialog><dialog id="a"><button id="aButton">Extension action</button></dialog>`);
  await page.evaluate(() => {
    window.clicks = [];
    for (const id of ['pageButton', 'aButton', 'bButton']) document.getElementById(id).onclick = () => clicks.push(id);
    window.notify = (position = 'toast-top-center') => {
      let container = document.getElementById('toast-container');
      if (!container) {
        container = document.createElement('div'); container.id = 'toast-container'; container.className = position;
        document.body.append(container);
      }
      const toast = document.createElement('div'); toast.className = 'toast toast-info';
      toast.innerHTML = '확장 설정 변경 · 새로고침 필요 <button class="reload">새로고침</button><button class="dismiss">닫기</button>';
      toast.querySelector('.reload').onclick = () => clicks.push('reload');
      toast.querySelector('.dismiss').onclick = () => { toast.remove(); if (!container.children.length) container.remove(); };
      container.append(toast);
      window.originalToast = toast;
    };
  });
  await page.evaluate(keyboard);
  if (fallback) await page.evaluate(() => { HTMLElement.prototype.showPopover = undefined; });
  if (install) await page.evaluate(script);
  return {context, page};
}
async function open(page, id) { await page.evaluate(id => document.getElementById(id).showModal(), id); }
async function settle(page) { await page.evaluate(() => new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))); }
async function hitToast(page) {
  return page.locator('.reload').evaluate(el => { const r = el.getBoundingClientRect(); return el.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2)); });
}
test('reproduces body-level toast hidden/inert behind a modal, then fixes the same live toast', async () => {
  const {context, page} = await fixture({install:false});
  try {
    await open(page, 'a'); await page.evaluate(() => notify());
    assert.equal(await hitToast(page), false, 'large z-index alone does not beat a modal');
    await page.evaluate(script); await settle(page);
    assert.equal(await hitToast(page), true);
    assert.equal(await page.locator('.toast').evaluate(el => el === originalToast), true, 'preserves original node/listeners');
    await page.locator('.reload').tap();
    await page.locator('#aButton').tap();
    assert.deepEqual(await page.evaluate(() => clicks), ['reload', 'aButton'], 'transparent area does not block modal buttons');
    assert.equal(await page.locator('.toast').evaluate(el => getComputedStyle(el).backgroundColor), 'rgb(47, 150, 180)');
  } finally { await context.close(); }
});
test('nested/reused modals follow opening order, closing and removal rescue live notifications', async () => {
  const {context, page} = await fixture();
  try {
    await open(page, 'a'); await page.evaluate(() => notify()); await settle(page);
    await open(page, 'b'); await settle(page);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.closest('dialog').id), 'b', 'last opened differs from DOM order');
    await page.locator('.reload').tap();
    await page.locator('#search').tap(); await page.keyboard.insertText('검색');
    assert.equal(await page.locator('#search').inputValue(), '검색');
    await page.evaluate(() => document.getElementById('b').close()); await settle(page);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.closest('dialog').id), 'a');
    await open(page, 'b'); await settle(page);
    await page.evaluate(() => document.getElementById('b').remove()); await settle(page);
    assert.equal(await hitToast(page), true);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.closest('dialog').id), 'a');
    await page.evaluate(() => document.getElementById('a').close()); await settle(page);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.parentElement === document.body), true);
    await page.locator('.reload').tap(); await page.locator('.dismiss').tap();
    await page.locator('#pageButton').tap();
    assert.equal(await page.locator('#silly-flight-toast-layer').count(), 0);
  } finally { await context.close(); }
});
test('toastr container recreation, host relocation, repeated injection, and empty notifications stay stable', async () => {
  const {context, page} = await fixture();
  try {
    await open(page, 'a');
    for (let i = 0; i < 3; i++) {
      await page.evaluate(() => notify()); await settle(page);
      await page.evaluate(script);
      await page.evaluate(() => document.getElementById('a').append(document.getElementById('toast-container')));
      await settle(page);
      assert.equal(await hitToast(page), true);
      assert.equal(await page.locator('#toast-container').count(), 1);
      await page.locator('.dismiss').tap(); await settle(page);
      assert.equal(await page.locator('#silly-flight-toast-layer').count(), 0);
      await page.locator('#aButton').tap();
    }
  } finally { await context.close(); }
});
for (const position of ['top-center','top-left','top-right','bottom-center','bottom-left','bottom-right']) {
  test(`preserves viewport placement for ${position} outside a transformed/clipped modal`, async () => {
    const {context, page} = await fixture();
    try {
      await page.evaluate(position => notify('toast-' + position), position); await settle(page);
      const before = await page.locator('.toast').boundingBox();
      await open(page, 'a'); await settle(page);
      const after = await page.locator('.toast').boundingBox();
      assert.ok(Math.abs(before.x - after.x) <= 1 && Math.abs(before.y - after.y) <= 1, JSON.stringify({before,after}));
      assert.equal(await hitToast(page), true);
      await page.locator('.reload').tap();
    } finally { await context.close(); }
  });
}
test('nonmodal dialogs stay untouched and older engines retain modal ownership without popover', async () => {
  const {context, page} = await fixture({fallback:true});
  try {
    await page.evaluate(() => { document.getElementById('a').show(); notify(); }); await settle(page);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.parentElement === document.body), true);
    await page.evaluate(() => { document.getElementById('a').close(); document.getElementById('a').style.transform = 'none'; });
    await open(page, 'a'); await settle(page);
    assert.equal(await page.locator('#toast-container').evaluate(el => el.closest('dialog').id), 'a');
    await page.locator('.reload').tap();
  } finally { await context.close(); }
});

test('discarded and overlapping menu trees are not recursively scanned once per mutation',async()=>{
 const {context,page}=await fixture();
 try {
  const scans=await page.evaluate(async()=>{
   let count=0;const query=Element.prototype.querySelectorAll;
   Element.prototype.querySelectorAll=function(selector){if(selector==='dialog, #toast-container')count++;return query.call(this,selector);};
   const discarded=document.createElement('section');document.body.append(discarded);
   for(let i=0;i<1000;i++){const row=document.createElement('div');row.innerHTML='<span>menu row</span>';discarded.append(row);}
   discarded.remove();
   const live=document.createElement('section');document.body.append(live);
   for(let i=0;i<1000;i++){const row=document.createElement('div');row.innerHTML='<span>menu row</span>';live.append(row);}
   await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
   Element.prototype.querySelectorAll=query;return count;
  });
  assert.ok(scans<=1,`expected one connected root scan, got ${scans}`);
  await open(page,'a');await page.evaluate(()=>notify());await settle(page);
  assert.equal(await hitToast(page),true);
 }finally{await context.close();}
});

test('ordinary menu and chat mutations do no subtree scanning when no toast is visible', async()=>{
 const {context,page}=await fixture();
 try {
  const counts=await page.evaluate(async()=>{
   let scans=0;const query=Element.prototype.querySelectorAll;
   Element.prototype.querySelectorAll=function(s){if(s==='dialog, #toast-container')scans++;return query.call(this,s);};
   for(let batch=0;batch<30;batch++){
    const menu=document.createElement('section');menu.innerHTML='<div><span>row</span></div>'.repeat(100);
    document.body.append(menu);await new Promise(resolve=>requestAnimationFrame(resolve));menu.remove();
   }
   return scans;
  });
  assert.equal(counts,0);
  await open(page,'a');await page.evaluate(()=>notify());await settle(page);
  assert.equal(await hitToast(page),true,'toast still works after idle mutations');
 }finally{await context.close();}
});

test('detached modal subtrees are released even when there are no toasts', async () => {
  const {context,page}=await fixture({install:false});
  try {
    await page.evaluate(script.replace('const dialogs = new Set()', 'const dialogs = window.trackedDialogs = new Set()'));
    const sizes=await page.evaluate(async()=>{
      let peak=0;
      for(let i=0;i<100;i++){
        const shell=document.createElement('div'),modal=document.createElement('dialog');
        shell.append(modal); document.body.append(shell);modal.showModal();await Promise.resolve();
        peak=Math.max(peak,trackedDialogs.size);
        shell.remove();await Promise.resolve();
      }
      return [peak,trackedDialogs.size];
    });
    assert.deepEqual(sizes,[1,0]);
  }finally{await context.close();}
});
