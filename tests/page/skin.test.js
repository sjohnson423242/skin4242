// Runs app/src/main/assets/skin/skin.js in a real browser against the made-up test site.
// The script is placed the way the app places it: at document start, in its own JavaScript world.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { after, before, describe, test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { chromium } from 'playwright-core';

const file = (path) => readFileSync(fileURLToPath(new URL(path, import.meta.url)), 'utf8');
const SKIN = file('../../app/src/main/assets/skin/skin.js');
const SITE = file('../../app/src/debug/assets/fixtures/site.html');
const ORIGIN = 'https://www.instagram.com';

// Forbids inline styles and foreign scripts, as a strict site would. The hash-free
// 'unsafe-inline' for scripts is only there for the test site's own code.
const POLICY = "default-src 'none'; img-src data:; script-src 'unsafe-inline'; style-src 'sha256-unused' 'nonce-site'";

let browser;
before(async () => {
  const path = process.env.CHROME_PATH;
  // No name resolves, so nothing here can reach the real site even by accident.
  const args = ['--host-resolver-rules=MAP * ~NOTFOUND'];
  browser = await chromium.launch(path ? { executablePath: path, args } : { channel: 'chrome', args });
});
after(() => browser?.close());

async function open(view, path, { edit = (html) => html } = {}) {
  const context = await browser.newContext({ viewport: { width: 390, height: 740 }, deviceScaleFactor: 1, hasTouch: true, isMobile: true });
  const page = await context.newPage();
  const requests = [];
  await context.route('**/*', (route) => {
    requests.push(route.request().url());
    return route.fulfill({
      contentType: 'text/html',
      headers: { 'content-security-policy': POLICY },
      body: edit(SITE).replace('<style>', '<style nonce="site">'),
    });
  });
  const session = await context.newCDPSession(page);
  await session.send('Page.enable');
  await session.send('Page.addScriptToEvaluateOnNewDocument', { source: `${SKIN}({"view":"${view}"});`, worldName: 'following' });
  await page.goto(ORIGIN + path);
  await page.waitForFunction(() => document.documentElement.dataset.skinReport);
  await page.waitForTimeout(400);
  const root = (name) => page.evaluate((key) => document.documentElement.getAttribute(key), name);
  const height = (id) => page.locator(`[data-test="${id}"]`).evaluate((node) => node.getBoundingClientRect().height);
  return { page, root, height, requests, close: () => context.close() };
}

describe('skin.js', { concurrency: 4 }, () => {
test('the Following feed keeps followed posts and collapses the rest', async () => {
  const { height, root, close } = await open('feed', '/?variant=following');
  for (const id of ['followed-1', 'followed-2', 'followed-3', 'followed-4', 'followed-5']) assert.ok((await height(id)) > 300, id);
  for (const id of ['ad', 'unfollowed', 'suggested']) assert.equal(await height(id), 0, id);
  const report = JSON.parse(await root('data-skin-report'));
  assert.deepEqual([report.articles, report.ads, report.suggested, report.errors], [8, 1, 2, 0]);
  await close();
});

test('a post element that Instagram reuses is judged again', async () => {
  const { page, height, close } = await open('feed', '/?variant=following');
  await page.evaluate(() => { document.querySelector('[data-test="unfollowed"] button').remove(); });
  await page.waitForTimeout(400);
  assert.ok((await height('unfollowed')) > 300);
  await close();
});

test('when nearly every post would be hidden, nothing is', async () => {
  const everyPostAnAd = (html) => html.replaceAll('<p>Post', '<a href="https://x.example/?enable_persistent_cta=1">x</a><p>Post');
  const { height, root, close } = await open('feed', '/?variant=following', { edit: everyPostAnAd });
  assert.equal(await root('data-skin-filters'), 'off');
  assert.ok((await height('ad')) > 300);
  await close();
});

test("Instagram's bottom bar and app prompt are hidden, and the bar can be brought back", async () => {
  const { page, root, close } = await open('feed', '/?variant=following');
  assert.equal(await page.locator('nav.bottom').isVisible(), false);
  assert.equal(await page.locator('.promo').isVisible(), false);
  assert.equal(await root('data-skin-profile'), 'test.person');
  await page.evaluate(() => document.documentElement.toggleAttribute('data-skin-sitenav', true));
  assert.equal(await page.locator('nav.bottom').isVisible(), true);
  await close();
});

test("Instagram's bottom bar is found when the page scrolls in a box above it", async () => {
  const boxed = (html) => html.replace('</style>', `
    #app { display: flex; flex-direction: column; height: 100vh; }
    main { flex: 1; overflow-y: auto; }
    nav.bottom { position: static !important; flex: 0 0 48px; }
  </style>`);
  const { page, root, close } = await open('feed', '/?variant=following', { edit: boxed });
  assert.equal(await page.locator('nav.bottom').isVisible(), false);
  assert.equal(await root('data-skin-scrolled'), null);
  await page.evaluate(() => { document.querySelector('main').scrollTop = 500; });
  await page.waitForTimeout(200);
  assert.equal(await root('data-skin-scrolled'), 'yes');
  await page.evaluate(() => { document.querySelector('main').scrollTop = 0; });
  await page.waitForTimeout(200);
  assert.equal(await root('data-skin-scrolled'), null);
  await close();
});

test('links near the bottom that are not the bar stay visible', async () => {
  const footer = (html) => html.replace('<div class="promo">', '<div id="footer" style="position:fixed;bottom:0;left:0;right:0;height:50px"><a href="/explore/">More</a><a href="/about/">About</a></div><div class="promo">').replaceAll('+ bottomNav()', '');
  const { page, close } = await open('feed', '/?variant=following', { edit: footer });
  assert.equal(await page.locator('#footer').isVisible(), true);
  await close();
});

test('search keeps the search box and hides the suggested grid without changing its size', async () => {
  const { page, close } = await open('feed', '/explore/');
  assert.equal(await page.getByPlaceholder('Search').isVisible(), true);
  const tile = page.locator('.grid a').first();
  assert.equal(await tile.isVisible(), false);
  assert.ok((await tile.evaluate((node) => node.getBoundingClientRect().height)) > 100);
  await close();
});

test('sign-in and messages are left alone', async () => {
  for (const path of ['/accounts/login/', '/direct/inbox/']) {
    const { page, close } = await open('feed', path);
    assert.equal(await page.locator('[data-skin-nav], [data-skin-banner], [data-skin-aside], [data-skin-suggested]').count(), 0, path);
    assert.equal(await page.locator('main').isVisible(), true, path);
    await close();
  }
});

test('the stories page shows only the row and reports where it is', async () => {
  const { page, root, close } = await open('stories', '/');
  const [top, height] = (await root('data-skin-tray')).split(',').map(Number);
  assert.equal(top, 0);
  assert.equal(height, 104);
  assert.equal(await page.locator('.tray').isVisible(), true);
  for (const hidden of ['header.top', '.posts', '.loader', 'nav.bottom']) assert.equal(await page.locator(hidden).isVisible(), false, hidden);
  await close();
});

test('the row is found in another language', async () => {
  const german = (html) => html.replace('Story by ${name}, not seen', 'Story von ${name}');
  const { root, close } = await open('stories', '/', { edit: german });
  assert.equal(await root('data-skin-tray'), '0,104');
  assert.equal(JSON.parse(await root('data-skin-report')).tray, 'ring');
  await close();
});

test('without a row, the page is not taken apart', async () => {
  const noRow = (html) => html.replace(/\$\{tile\('\w+'\)\}/g, '');
  const { page, root, close } = await open('stories', '/', { edit: noRow });
  assert.equal(await root('data-skin-tray'), null);
  assert.equal(await page.locator('header.top').isVisible(), true);
  await close();
});

test('opening a story shows it whole, and closing it brings the row back', async () => {
  const { page, root, close } = await open('stories', '/');
  await page.locator('[data-story="ben"]').tap();
  await page.waitForTimeout(400);
  assert.equal(await page.locator('.story').isVisible(), true);
  assert.equal(await root('data-skin-tray'), null);
  await page.locator('[data-close]').tap();
  await page.waitForTimeout(400);
  assert.equal(await root('data-skin-tray'), '0,104');
  await close();
});

test('a dialog takes over only after a tap', async () => {
  const { page, root, close } = await open('stories', '/');
  await page.evaluate(() => {
    const dialog = document.createElement('div');
    dialog.setAttribute('role', 'dialog');
    dialog.id = 'uninvited';
    document.body.append(dialog);
  });
  await page.waitForTimeout(400);
  assert.equal(await root('data-skin-tray'), '0,104');
  await page.evaluate(() => document.getElementById('uninvited').remove());
  await page.locator('[data-dialog]').tap();
  await page.waitForTimeout(400);
  assert.equal(await root('data-skin-tray'), 'dialog');
  assert.equal(await page.locator('[role="dialog"]').isVisible(), true);
  await close();
});

test('the page cannot remove the styles for good, and cannot see the script', async () => {
  const { page, height, close } = await open('feed', '/?variant=following');
  assert.equal(await page.evaluate(() => window.__followingSkin), undefined);
  await page.evaluate(() => { document.adoptedStyleSheets = []; document.querySelector('.posts').append(document.createElement('i')); });
  await page.waitForTimeout(400);
  assert.equal(await height('ad'), 0);
  await close();
});

test('the script makes no requests of its own', async () => {
  const { page, requests, close } = await open('feed', '/?variant=following');
  await page.waitForTimeout(1000);
  assert.deepEqual(requests.filter((url) => !url.endsWith('/favicon.ico')), [`${ORIGIN}/?variant=following`]);
  assert.doesNotMatch(SKIN, /\bfetch\(|XMLHttpRequest|sendBeacon|WebSocket|document\.cookie|\.click\(|scrollTo\(|scrollTop\s*=|innerHTML|eval\(/);
  await close();
});
});
