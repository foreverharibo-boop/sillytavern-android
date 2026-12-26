const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { chromium } = require('playwright');
const code = fs.readFileSync(__dirname + '/../app/src/main/assets/keyboard-guard.js', 'utf8');
let browser;
test.before(async () => { browser = await chromium.launch({ executablePath: process.env.POPUP_CHROMIUM || undefined, args: ['--no-sandbox'] }); });
test.after(async () => { await browser?.close(); });
async function fixture() {
  const context = await browser.newContext({ hasTouch: true });
  const page = await context.newPage();
  await page.setContent(`<textarea id="reply"></textarea><input id="search" type="search"><label for="named">Label</label><input id="named"><div id="edit" contenteditable="true">Editable</div><button id="send">Send</button><button id="open">Open</button><dialog><input id="popup" autofocus><button id="close">Close</button></dialog>`);
  await page.evaluate(code);
  await page.evaluate(() => {
    document.querySelector('#send').onclick = () => document.querySelector('#reply').focus();
    document.querySelector('#open').onclick = () => document.querySelector('dialog').showModal();
    document.querySelector('#close').onclick = () => document.querySelector('dialog').close();
  });
  return { context, page };
}
async function active(page) { return page.evaluate(() => document.activeElement?.id); }
async function dismissRequested(page) {
  return page.evaluate(() => window.__sillyFlightKeyboardV1.shouldDismissKeyboard());
}
test('outside taps request native IME dismissal, while editing and re-entry do not', async () => {
  const {context,page} = await fixture();
  await page.locator('#reply').tap();
  await page.keyboard.insertText('작성 중인 한글');
  assert.equal(await dismissRequested(page), false);
  await page.locator('#send').tap();
  assert.equal(await dismissRequested(page), true);
  assert.notEqual(await active(page), 'reply');
  assert.equal(await page.locator('#reply').inputValue(), '작성 중인 한글');
  for (const selector of ['#reply', '#search', 'label', '#edit']) {
    await page.locator(selector).tap();
    assert.equal(await dismissRequested(page), false);
  }
  await page.mouse.click(800, 600);
  assert.equal(await dismissRequested(page), true);
  await page.locator('#reply').click();
  await page.keyboard.type('abc');
  await page.setViewportSize({width: 900, height: 700});
  assert.equal(await dismissRequested(page), false);
  assert.equal(await active(page), 'reply');
  await context.close();
});
test('startup/programmatic focus, send completion and modal autofocus cannot open an editor', async () => {
  const {context,page} = await fixture();
  await page.evaluate(() => document.querySelector('#reply').focus()); assert.notEqual(await active(page), 'reply');
  await page.locator('#reply').tap(); await page.keyboard.type('Keep my draft'); assert.equal(await active(page), 'reply');
  await page.locator('#send').tap(); assert.notEqual(await active(page), 'reply');
  assert.equal(await page.locator('#reply').inputValue(), 'Keep my draft');
  await page.locator('#open').tap(); assert.notEqual(await active(page), 'popup');
  await page.locator('#popup').tap(); assert.equal(await active(page), 'popup');
  await page.locator('#close').tap(); assert.notEqual(await active(page), 'reply');
  await context.close();
});
test('direct chat/search/label/contenteditable taps and Korean text entry keep working', async () => {
  const {context,page} = await fixture();
  for (const id of ['reply','search','edit']) {
    await page.locator('#'+id).tap(); assert.equal(await active(page),id);
    await page.keyboard.insertText('한글 입력');
  }
  await page.locator('label').tap(); assert.equal(await active(page),'named');
  await page.keyboard.type('value'); assert.equal(await page.locator('#named').inputValue(),'value');
  await context.close();
});
test('return/reset, stolen focus and synthetic clicks cannot reopen keyboard; repeated install is safe', async () => {
  const {context,page} = await fixture();
  await page.locator('#reply').tap(); await page.evaluate(code);
  await page.evaluate(() => document.querySelector('#search').focus()); assert.equal(await active(page),'reply');
  await page.evaluate(() => window.__sillyFlightKeyboardV1.reset());
  await page.evaluate(() => { document.querySelector('#reply').click(); document.querySelector('#reply').focus(); });
  assert.notEqual(await active(page),'reply');
  await page.locator('#reply').tap(); assert.equal(await active(page),'reply');
  await context.close();
});
test('mouse-selected editor accepts consecutive typing when the keyboard area disappears', async () => {
  const {context,page} = await fixture();
  await page.setViewportSize({width: 900, height: 400});
  await page.locator('#reply').click();
  await page.keyboard.type('a');
  await page.setViewportSize({width: 900, height: 700});
  await page.keyboard.type('bc');
  await page.keyboard.insertText(' 한글 입력');
  assert.equal(await active(page), 'reply');
  assert.equal(await page.locator('#reply').inputValue(), 'abc 한글 입력');
  await context.close();
});

test('starting a drag outside the editor does not immediately request keyboard dismissal',async()=>{
 const {context,page}=await fixture();
 try{
  await page.locator('#reply').click();await page.keyboard.insertText('그대로 유지');
  await page.mouse.move(600,300);await page.mouse.down();
  assert.equal(await dismissRequested(page),false);
  await page.mouse.move(600,500,{steps:5});
  assert.equal(await dismissRequested(page),false);
  assert.equal(await page.locator('#reply').inputValue(),'그대로 유지');
 }finally{await context.close();}
});
