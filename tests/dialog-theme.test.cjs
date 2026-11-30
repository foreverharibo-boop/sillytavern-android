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
