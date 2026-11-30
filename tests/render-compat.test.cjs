const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const { chromium } = require('playwright');
const code = fs.readFileSync(__dirname + '/../app/src/main/assets/render-compat.js', 'utf8');
let browser;
test.before(async () => {
  browser = await chromium.launch({executablePath: process.env.POPUP_CHROMIUM || undefined, args: ['--no-sandbox']});
});
test.after(async () => { await browser?.close(); });
const install = (page, enabled = true) => page.evaluate(`(function(nativeEnabled){${code}\n})(${enabled})`);
async function fixture(width = 411, dark = false) {
  const context = await browser.newContext({viewport: {width, height: 850}});
  const page = await context.newPage();
  await page.setContent(`<style>
    :root { --SmartThemeBlurTintColor: ${dark ? 'rgba(32, 35, 42, .6)' : 'rgba(240, 238, 235, .6)'}; }
    .drawer-content { background-color: var(--SmartThemeBlurTintColor); backdrop-filter: blur(16px);
      transition: height .2s; display:none; max-height:70vh; overflow:auto; }
    .drawer-content.openDrawer { display:block; }
    #completion_prompt_manager_popup { position:fixed; inset:40px 8px auto; }
    textarea { width:90%; height:400px; }
    </style><div id="left-nav-panel" class="drawer-content openDrawer">Preset list</div>
    <div id="completion_prompt_manager_popup" class="drawer-content"><textarea>Keep my draft {{user}}</textarea><button>Save</button></div>`);
  await install(page);
  return {context, page};
}
async function paint(page, id = 'completion_prompt_manager_popup') {
  return page.locator('#' + id).evaluate(el => {
    const s = getComputedStyle(el);
    return {blur:s.backdropFilter, color:s.backgroundColor, transition:s.transitionDuration, display:s.display};
  });
}
test('prompt editor uses opaque theme color and no backdrop pass at phone/tablet widths; other drawers retain effects', async () => {
  for (const width of [360, 411, 768]) for (const dark of [false, true]) {
    const {context, page} = await fixture(width, dark);
    assert.equal((await paint(page)).display, 'none');
    await page.locator('#completion_prompt_manager_popup').evaluate(el => el.classList.add('openDrawer'));
    const actual = await paint(page);
    assert.equal(actual.blur, 'none');
    assert.equal(actual.transition, '0s');
    // Relative colors serialize to color(srgb...), so use a canvas to inspect alpha.
    const rgba = await page.evaluate(() => {
      const canvas = document.createElement('canvas'), ctx = canvas.getContext('2d');
      ctx.fillStyle = getComputedStyle(document.querySelector('#completion_prompt_manager_popup')).backgroundColor;
      ctx.fillRect(0, 0, 1, 1); return [...ctx.getImageData(0,0,1,1).data];
    });
    assert.deepEqual(rgba, dark ? [32,35,42,255] : [240,238,235,255]);
    assert.equal((await paint(page, 'left-nav-panel')).blur, 'blur(16px)');
    const bounds = await page.locator('#completion_prompt_manager_popup').boundingBox();
    assert.ok(bounds.x >= 0 && bounds.x + bounds.width <= width);
    await context.close();
  }
});
test('switching off restores original styles immediately; toggles, reopening and theme changes preserve draft and scroll', async () => {
  const {context, page} = await fixture();
  await page.locator('#completion_prompt_manager_popup').evaluate(el => el.classList.add('openDrawer'));
  await page.locator('textarea').fill('수정 중인 프롬프트 {{char}}');
  await page.locator('textarea').evaluate(el => el.style.height = '1200px');
  await page.locator('#completion_prompt_manager_popup').evaluate(el => el.scrollTop = 250);
  await page.evaluate(() => {
    document.documentElement.style.setProperty('--SmartThemeBlurTintColor', 'rgba(18, 25, 30, .4)');
    window.__sillyFlightRenderCompatV1.setEnabled(false);
  });
  assert.equal((await paint(page)).blur, 'blur(16px)');
  assert.equal((await paint(page)).color, 'rgba(18, 25, 30, 0.4)');
  assert.equal(await page.locator('#completion_prompt_manager_popup').evaluate(el => el.scrollTop), 250);
  await install(page, true);
  assert.equal(await page.locator('#completion_prompt_manager_popup').evaluate(el => el.scrollTop), 250);
  for (let i = 0; i < 12; i++) await page.evaluate(() => {
    const el = document.querySelector('#completion_prompt_manager_popup');
    el.classList.remove('openDrawer'); el.classList.add('openDrawer');
  });
  assert.equal((await paint(page)).blur, 'none');
  assert.equal(await page.locator('textarea').inputValue(), '수정 중인 프롬프트 {{char}}');
  assert.equal(await page.locator('#silly-flight-render-compat').count(), 1);
  assert.equal(await page.evaluate(() => window.__sillyFlightRenderCompatV1.enabled), true);
  await context.close();
});
test('late-created prompt editor is covered without observers, timers or idle DOM mutations', async () => {
  const page = await browser.newPage();
  await page.setContent('<head></head><body></body>');
  await install(page, false);
  await page.evaluate(() => {
    const el = document.createElement('div'); el.id = 'completion_prompt_manager_popup';
    el.style.backdropFilter = 'blur(12px)'; document.body.append(el);
  });
  assert.equal((await paint(page)).blur, 'blur(12px)');
  await install(page, true);
  assert.equal((await paint(page)).blur, 'none');
  const mutations = await page.evaluate(() => new Promise(resolve => {
    let count = 0;
    const observer = new MutationObserver(records => count += records.length);
    observer.observe(document, {subtree:true, childList:true, attributes:true, characterData:true});
    setTimeout(() => { observer.disconnect(); resolve(count); }, 300);
  }));
  assert.equal(mutations, 0);
  await page.close();
});
