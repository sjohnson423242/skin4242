/*
 * The page half of the app. It runs inside instagram.com, in its own JavaScript
 * world, and only ever hides things.
 *
 * Rules this file keeps:
 *  - It makes no network requests, clicks nothing, scrolls nothing, and never
 *    reads cookies, messages or form fields.
 *  - It cannot talk to the Android side. It leaves small facts in data-skin-*
 *    attributes on <html>, and the app reads and validates them.
 *  - It fails open: when something looks wrong it stops hiding, so the worst
 *    case is the ordinary Instagram page.
 *
 * The app calls the function below with {view: "feed"} or {view: "stories"}.
 */
(function (config) {
  'use strict';

  if (window.top !== window || window.__followingSkin) return;
  window.__followingSkin = true;

  const VIEW = config.view === 'stories' ? 'stories' : 'feed';
  const PASS_DELAY_MS = 150;
  const TAP_WINDOW_MS = 3000;
  const MAX_ROW_HEIGHT = 170;
  const MIN_ROW_HEIGHT = 48;

  // Links that only advertisements carry, whatever language the page is in.
  const AD_LINK = 'a[href*="enable_persistent_cta="], a[href*="/ads/ig_redirect"]';
  const FILTERED = 'html:not([data-skin-filters="off"])';

  const CSS = `
    ${FILTERED}[data-skin="feed"][data-skin-page="home"] main article:has(${AD_LINK}),
    ${FILTERED}[data-skin="feed"][data-skin-page="home"] main article[data-skin-suggested] {
      height: 0 !important;
      min-height: 0 !important;
      margin: 0 !important;
      padding: 0 !important;
      border: 0 !important;
      overflow: hidden !important;
      opacity: 0 !important;
      pointer-events: none !important;
    }
    ${FILTERED}[data-skin="feed"][data-skin-page="explore"] main a:is([href*="/p/"], [href*="/reel/"]) {
      visibility: hidden !important;
      pointer-events: none !important;
    }
    html[data-skin="feed"]:not([data-skin-sitenav]) [data-skin-nav],
    html[data-skin="feed"] [data-skin-banner] {
      display: none !important;
    }
    html[data-skin="stories"][data-skin-isolate] [data-skin-aside] {
      display: none !important;
    }
    html[data-skin="stories"][data-skin-page="home"] main article {
      visibility: hidden !important;
    }
  `;

  const NOT_USERNAMES = new Set([
    'about', 'accounts', 'api', 'archive', 'challenge', 'create', 'developer', 'direct',
    'directory', 'emails', 'explore', 'legal', 'notifications', 'p', 'privacy', 'reel',
    'reels', 'stories', 'terms', 'tv', 'web', 'your_activity',
  ]);
  const APP_PROMPTS = new Set(['use the app', 'open app', 'open in app', 'open instagram', 'get the app']);
  const SECTIONS = ['a[href="/"]', 'a[href^="/explore"]', 'a[href^="/reels"]', 'a[href^="/direct"]'];
  const SUGGESTION_LABELS = new Set(['suggested for you', 'suggested posts']);
  const FOLLOW_LABELS = new Set(['follow']);

  const root = () => document.documentElement;
  const report = { v: 1, view: VIEW, page: '', articles: 0, ads: 0, suggested: 0, tray: 'none', nav: false, banner: false, errors: 0 };
  let sheet = null;
  let lastTap = 0;
  let filtersOff = false;
  let scheduled = false;
  let lastAddress = location.href;

  function setAttr(element, name, value) {
    if (value === null) {
      if (element.hasAttribute(name)) element.removeAttribute(name);
    } else if (element.getAttribute(name) !== value) {
      element.setAttribute(name, value);
    }
  }

  function textOf(element) {
    return (element.textContent || '').trim().toLowerCase();
  }

  /** Which kind of page the address names. Unknown pages are left alone. */
  function pageKind() {
    const path = location.pathname;
    if (path === '/') return 'home';
    if (/^\/stories\/(?!highlights\/)/.test(path)) return 'story';
    if (path === '/explore/' || path === '/explore' || path === '/explore/search/') return 'explore';
    return 'other';
  }

  // A constructed stylesheet is used because Instagram's content security
  // policy may reject a <style> element. The page can replace the list, so
  // every pass checks that ours is still in it.
  function ensureStyles() {
    if (!sheet) {
      sheet = new CSSStyleSheet();
      sheet.replaceSync(CSS);
    }
    if (!Array.from(document.adoptedStyleSheets).includes(sheet)) {
      document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
    }
  }

  // ---- Feed view -----------------------------------------------------------

  function isSuggested(article) {
    const labels = article.querySelectorAll('span, h2, h3, h4');
    for (let i = 0; i < labels.length && i < 40; i++) {
      if (labels[i].childElementCount === 0 && SUGGESTION_LABELS.has(textOf(labels[i]))) return true;
    }
    // A Follow button beside the author's name: an account not followed yet.
    const header = article.querySelector('header');
    if (header) {
      for (const button of header.querySelectorAll('button, [role="button"]')) {
        if (FOLLOW_LABELS.has(textOf(button))) return true;
      }
    }
    return false;
  }

  function filterPosts() {
    const articles = document.querySelectorAll('main article');
    let ads = 0;
    let suggested = 0;
    for (const article of articles) {
      // Instagram reuses these elements for other posts, so decide every time.
      const isAd = article.querySelector(AD_LINK) !== null;
      const unwanted = !isAd && isSuggested(article);
      setAttr(article, 'data-skin-suggested', unwanted ? '' : null);
      if (isAd) ads++;
      if (unwanted) suggested++;
      if ((isAd || unwanted) && !filtersOff) {
        for (const video of article.querySelectorAll('video')) {
          if (!video.paused) video.pause();
        }
      }
    }
    report.articles = articles.length;
    report.ads = ads;
    report.suggested = suggested;
    // Hiding nearly everything means a rule has gone wrong, not that every
    // post is an advert. Show the page as it is.
    if (articles.length >= 6 && (ads + suggested) / articles.length > 0.7) filtersOff = true;
    setAttr(root(), 'data-skin-filters', filtersOff ? 'off' : 'on');
  }

  function touchesBottom(box, maxHeight) {
    return Math.abs(box.bottom - window.innerHeight) <= 40 && box.height > 0 && box.height <= maxHeight;
  }

  function fixedBottomAncestor(element, maxHeight) {
    for (let node = element; node && node !== document.body; node = node.parentElement) {
      const position = getComputedStyle(node).position;
      if (position !== 'fixed' && position !== 'sticky') continue;
      return touchesBottom(node.getBoundingClientRect(), maxHeight) ? node : null;
    }
    return null;
  }

  function usernameFrom(href) {
    const match = /^\/([A-Za-z0-9._]{1,30})\/?$/.exec(href || '');
    return match && !NOT_USERNAMES.has(match[1].toLowerCase()) ? match[1] : null;
  }

  /** The full-width strip at the bottom that links to at least two of Instagram's main sections. */
  function siteNavAround(link) {
    let bar = null;
    for (let node = link.parentElement; node && node !== document.body; node = node.parentElement) {
      const box = node.getBoundingClientRect();
      if (box.height > 100) break;
      if (!touchesBottom(box, 100) || box.width < window.innerWidth * 0.9) continue;
      if (SECTIONS.filter((section) => node.querySelector(section)).length >= 2) bar = node;
    }
    return bar;
  }

  function findSiteNav() {
    let nav = document.querySelector('[data-skin-nav]');
    if (!nav) {
      for (const link of document.querySelectorAll(SECTIONS.join())) {
        nav = siteNavAround(link);
        if (!nav) continue;
        setAttr(nav, 'data-skin-nav', '');
        break;
      }
    }
    report.nav = nav !== null;
    if (!nav) return;
    for (const link of nav.querySelectorAll('a[href]')) {
      const username = usernameFrom(link.getAttribute('href'));
      if (username && link.querySelector('img')) setAttr(root(), 'data-skin-profile', username);
    }
  }

  function hideAppBanner() {
    // This looks at the words on buttons, so it stays out of conversations.
    if (location.pathname.startsWith('/direct/')) return;
    let found = document.querySelector('[data-skin-banner]') !== null;
    if (!found) {
      for (const control of document.querySelectorAll('button, a, [role="button"]')) {
        if (!APP_PROMPTS.has(textOf(control))) continue;
        const banner = fixedBottomAncestor(control, 160);
        if (banner && !banner.querySelector('a[href="/"]')) {
          setAttr(banner, 'data-skin-banner', '');
          found = true;
        }
      }
    }
    report.banner = found;
  }

  /** Notes whether the feed has moved from its top. Listens to boxes inside the page as well. */
  function onScroll(event) {
    const box = event.target === document ? document.scrollingElement : event.target;
    if (!box || box.clientHeight < window.innerHeight * 0.6 || box.clientWidth < window.innerWidth * 0.8) return;
    const scrolled = root().hasAttribute('data-skin-scrolled');
    setAttr(root(), 'data-skin-scrolled', box.scrollTop > (scrolled ? 8 : 80) ? 'yes' : null);
  }

  // ---- Stories view --------------------------------------------------------

  const outsidePosts = (element) => !element.closest('article, header, nav, [role="dialog"]');

  /** Finds one tile of the stories row. Several methods, most specific first. */
  function findStoryTile() {
    const pagelet = document.querySelector('[data-pagelet="story_tray"]');
    if (pagelet) return ['pagelet', pagelet];
    for (const tile of document.querySelectorAll('main [role="button"][aria-label^="Story by"]')) {
      if (outsidePosts(tile)) return ['label', tile];
    }
    // Any language: the coloured ring around a story picture is a <canvas>.
    for (const ring of document.querySelectorAll('main canvas')) {
      if (outsidePosts(ring) && ring.parentElement.querySelector('img')) return ['ring', ring];
    }
    return ['none', null];
  }

  /** From one tile, climbs to the whole row: the tallest ancestor still row-sized. */
  function rowAround(tile) {
    let row = null;
    for (let node = tile; node && node !== document.body && node.tagName !== 'MAIN'; node = node.parentElement) {
      if (node.querySelector('article')) break;
      const box = node.getBoundingClientRect();
      if (box.height > MAX_ROW_HEIGHT) break;
      if (box.height >= MIN_ROW_HEIGHT && box.width >= window.innerWidth * 0.6) row = node;
    }
    return row;
  }

  /** Marks everything that is not the row, its ancestors or its contents. */
  function isolate(row) {
    const keep = new Set();
    for (let node = row; node && node !== root(); node = node.parentElement) keep.add(node);
    for (const old of document.querySelectorAll('[data-skin-aside]')) {
      if (keep.has(old)) old.removeAttribute('data-skin-aside');
    }
    for (const node of keep) {
      if (node === document.body || !node.parentElement) continue;
      for (const sibling of node.parentElement.children) {
        if (!keep.has(sibling)) setAttr(sibling, 'data-skin-aside', '');
      }
    }
  }

  function showStoriesRow() {
    // A tile such as "Your story" can open a dialog. Show it, but only right
    // after a tap, so an unprompted dialog does not take over the screen.
    const dialog = document.querySelector('[role="dialog"]');
    if (dialog && (root().dataset.skinTray === 'dialog' || Date.now() - lastTap < TAP_WINDOW_MS)) {
      setAttr(root(), 'data-skin-isolate', null);
      setAttr(root(), 'data-skin-tray', 'dialog');
      return;
    }
    const [method, tile] = findStoryTile();
    const row = tile && rowAround(tile);
    report.tray = row ? method : 'none';
    if (!row) {
      setAttr(root(), 'data-skin-isolate', null);
      setAttr(root(), 'data-skin-tray', null);
      return;
    }
    isolate(row);
    setAttr(root(), 'data-skin-isolate', '');
    const box = row.getBoundingClientRect();
    setAttr(root(), 'data-skin-tray', Math.round(box.top) + ',' + Math.round(box.height));
  }

  // ---- Running it ----------------------------------------------------------

  function attempt(step) {
    try {
      step();
    } catch (error) {
      report.errors++;
    }
  }

  function pass() {
    scheduled = false;
    if (!root()) return;
    const page = pageKind();
    // A new page starts at its top, and may not say so with a scroll event.
    if (location.href !== lastAddress) setAttr(root(), 'data-skin-scrolled', null);
    lastAddress = location.href;
    report.page = page;
    attempt(ensureStyles);
    setAttr(root(), 'data-skin', VIEW);
    setAttr(root(), 'data-skin-page', page);
    if (VIEW === 'feed') {
      if (page === 'home') attempt(filterPosts);
      attempt(findSiteNav);
      attempt(hideAppBanner);
    } else if (page === 'home') {
      attempt(showStoriesRow);
    } else {
      setAttr(root(), 'data-skin-isolate', null);
      setAttr(root(), 'data-skin-tray', null);
    }
    setAttr(root(), 'data-skin-report', JSON.stringify(report));
  }

  function schedule() {
    if (scheduled) return;
    scheduled = true;
    setTimeout(pass, PASS_DELAY_MS);
  }

  pass();
  new MutationObserver(schedule).observe(document, { childList: true, subtree: true });
  window.addEventListener('pointerdown', () => { lastTap = Date.now(); }, { capture: true, passive: true });
  if (VIEW === 'feed') document.addEventListener('scroll', onScroll, { capture: true, passive: true });
  window.addEventListener('resize', schedule, { passive: true });
  window.addEventListener('popstate', schedule);
  if (window.navigation) window.navigation.addEventListener('currententrychange', () => { pass(); schedule(); });
  document.addEventListener('DOMContentLoaded', schedule);
})
