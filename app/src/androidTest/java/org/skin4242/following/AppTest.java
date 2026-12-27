package org.skin4242.following;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.FrameLayout;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.UiDevice;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Drives the whole app on a phone or emulator. The test build answers every request with the made-up
 * site in src/debug/assets, so nothing here needs an account or reaches Instagram.
 */
@RunWith(AndroidJUnit4.class)
public class AppTest {

    private static final long TIMEOUT = 20_000;

    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final UiDevice device = UiDevice.getInstance(instrumentation);
    private MainActivity activity;

    @Before
    public void startSignedOut() throws Exception {
        instrumentation.getTargetContext().getSharedPreferences("settings", 0).edit().clear().commit();
        CountDownLatch cleared = new CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            WebStorage.getInstance().deleteAllData();
            CookieManager.getInstance().removeAllCookies(done -> cleared.countDown());
        });
        assertTrue(cleared.await(10, TimeUnit.SECONDS));
    }

    @After
    public void stop() {
        if (activity != null) instrumentation.runOnMainSync(activity::finish);
        instrumentation.waitForIdleSync();
    }

    // ---- Tests ---------------------------------------------------------------

    @Test
    public void homeShowsTheFollowingFeedUnderTheStoriesRow() throws Exception {
        launchSignedIn();
        Log.i("AppTest", "script placement: " + WebViews.injectionMode());
        assertEquals(Urls.FOLLOWING, feedUrl());
        assertTrue(shift() > 0);
        assertEquals("0", js(feed(), "document.querySelector('[data-test=ad]').getBoundingClientRect().height"));
        assertEquals("0", js(feed(), "document.querySelector('[data-test=unfollowed]').getBoundingClientRect().height"));
        assertTrue(Float.parseFloat(js(feed(),
                "document.querySelector('[data-test=followed-1]').getBoundingClientRect().height")) > 300);
        assertTrue(isShown(R.id.bar));
        photograph("1-home");
    }

    @Test
    public void aStoryOpensFullScreenAndBackReturnsToTheFeed() throws Exception {
        launchSignedIn();
        tapStory();
        waitFor("story open", () -> feed().getVisibility() == View.INVISIBLE);
        assertFalse(isShown(R.id.bar));
        photograph("2-story");
        device.pressBack();
        waitFor("feed back", () -> feed().getVisibility() == View.VISIBLE && shift() > 0);
        assertTrue(isShown(R.id.bar));
        assertEquals(Urls.FOLLOWING, feedUrl());
    }

    @Test
    public void aProfileOpenedFromAStoryMovesToTheMainPage() throws Exception {
        launchSignedIn();
        tapStory();
        waitFor("story open", () -> feed().getVisibility() == View.INVISIBLE);
        js(stories(), "document.querySelector('.story a').click()");
        waitFor("profile in main page", () -> feedUrl().equals("https://www.instagram.com/ana/")
                && feed().getVisibility() == View.VISIBLE);
        waitFor("stories page back at its row", () -> onMain(() -> Urls.HOME.equals(stories().getUrl())));
    }

    @Test
    public void scrollingDownCoversTheRowAndTheTopBringsItBack() throws Exception {
        launchSignedIn();
        onMain(() -> feed().scrollTo(0, 900));
        waitFor("row covered", () -> shift() == 0);
        photograph("3-scrolled");
        onMain(() -> feed().scrollTo(0, 0));
        waitFor("row back", () -> shift() > 0);
    }

    /** Some layouts scroll a box inside the page, which Android's own scroll events do not report. */
    @Test
    public void scrollingInsideThePageAlsoCoversTheRow() throws Exception {
        launchSignedIn();
        js(feed(), "document.querySelector('#app').style.cssText='height:100vh;overflow-y:auto'");
        js(feed(), "document.querySelector('#app').scrollTop=900");
        waitFor("row covered", () -> shift() == 0);
        js(feed(), "document.querySelector('#app').scrollTop=0");
        waitFor("row back", () -> shift() > 0);
    }

    @Test
    public void buttonsOpenTheirPages() throws Exception {
        launchSignedIn();
        press(R.id.button_search);
        waitFor("search", () -> feedUrl().equals(Urls.SEARCH) && shift() == 0);
        photograph("4-search");
        press(R.id.button_messages);
        waitFor("messages", () -> feedUrl().equals(Urls.INBOX));
        press(R.id.button_profile);
        waitFor("profile", () -> feedUrl().equals("https://www.instagram.com/test.person/"));
        device.pressBack();
        waitFor("back to messages", () -> feedUrl().equals(Urls.INBOX));
        press(R.id.button_home);
        waitFor("home", () -> feedUrl().equals(Urls.FOLLOWING) && shift() > 0);
    }

    @Test
    public void instagramsOwnHomeLinkLeadsToTheFollowingFeed() throws Exception {
        instrumentation.getTargetContext().getSharedPreferences("settings", 0).edit()
                .putBoolean("site_bar", true).commit();
        launchSignedIn();
        press(R.id.button_search);
        waitFor("search", () -> feedUrl().equals(Urls.SEARCH));
        waitForPage(feed(), "nav.bottom a");
        waitFor("Instagram's bar", () -> "\"flex\"".equals(
                js(feed(), "getComputedStyle(document.querySelector('nav.bottom')).display")));
        SystemClock.sleep(500);
        // A real tap: Chromium's Back skips pages that were left without one.
        Rect at = onScreen(feed());
        device.click(at.left + Math.round(at.width() * 0.09f), at.bottom - Math.round(24 * density()));
        waitFor("sorted home", () -> feedUrl().equals(Urls.FOLLOWING));
        device.pressBack();
        waitFor("back leaves home", () -> feedUrl().equals(Urls.SEARCH));
    }

    @Test
    public void aTappedOutsideLinkOpensInTheBrowser() throws Exception {
        launchSignedIn();
        IntentFilter links = new IntentFilter(Intent.ACTION_VIEW);
        links.addCategory(Intent.CATEGORY_BROWSABLE);
        links.addDataScheme("https");
        Instrumentation.ActivityMonitor browser = instrumentation.addMonitor(links,
                new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
        js(feed(), "document.querySelector('.posts').prepend(document.querySelector('#outside'))");
        js(feed(), "document.querySelector('#outside').style.cssText='display:block;height:200px;background:#dfd'");
        SystemClock.sleep(500);
        Rect at = onScreen(feed());
        device.click(at.centerX(), at.top + Math.round(120 * density()));
        waitFor("browser asked", () -> browser.getHits() == 1);
        assertEquals(Urls.FOLLOWING, feedUrl());
        instrumentation.removeMonitor(browser);
    }

    @Test
    public void aPageCannotLeaveInstagramByItself() throws Exception {
        launchSignedIn();
        js(feed(), "location.href='https://evil.example/'");
        SystemClock.sleep(1500);
        assertEquals(Urls.FOLLOWING, onMain(() -> feed().getUrl()));
        js(feed(), "location.href='intent://evil/#Intent;scheme=https;package=com.android.settings;end'");
        SystemClock.sleep(1500);
        assertEquals(Urls.FOLLOWING, onMain(() -> feed().getUrl()));
    }

    @Test
    public void aFormCannotPostOutsideInstagram() throws Exception {
        launchSignedIn();
        js(feed(), "(()=>{const f=document.createElement('form');f.method='post';f.action='https://evil.example/';"
                + "document.body.append(f);f.submit()})()");
        SystemClock.sleep(2500);
        String url = onMain(() -> feed().getUrl());
        assertTrue(url, url == null || !Urls.isInstagramPage(url) || url.equals(Urls.FOLLOWING));
        String body = js(feed(), "document.body.innerText.length");
        assertTrue("page content " + body, isShown(R.id.problem) || url.equals(Urls.FOLLOWING));
    }

    @Test
    public void aCrashedPageIsRebuilt() throws Exception {
        launchSignedIn();
        WebView before = feed();
        onMain(() -> before.loadUrl("chrome://crash"));
        waitFor("new page", () -> feed() != before);
        waitFor("home again", () -> feedUrl().equals(Urls.FOLLOWING) && shift() > 0);
        assertFalse(activity.isDestroyed());
    }

    @Test
    public void turningThePhoneKeepsThePage() throws Exception {
        launchSignedIn();
        WebView before = feed();
        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        waitFor("landscape", () -> activity.getResources().getConfiguration().orientation == 2);
        SystemClock.sleep(1000);
        photograph("5-landscape");
        activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        waitFor("portrait", () -> activity.getResources().getConfiguration().orientation == 1);
        assertSame(before, feed());
    }

    @Test
    public void aRestartedAppReopensTheSamePage() throws Exception {
        launchSignedIn();
        press(R.id.button_messages);
        waitFor("messages", () -> feedUrl().equals(Urls.INBOX));
        waitForPage(feed(), "textarea");
        MainActivity old = activity;
        Instrumentation.ActivityMonitor starts =
                instrumentation.addMonitor(MainActivity.class.getName(), null, false);
        instrumentation.runOnMainSync(old::recreate);
        activity = (MainActivity) starts.waitForActivityWithTimeout(TIMEOUT);
        instrumentation.removeMonitor(starts);
        assertNotNull(activity);
        assertNotSame(old, activity);
        waitFor("messages again", () -> feedUrl().equals(Urls.INBOX));
    }

    @Test
    public void theKeyboardMakesRoomForTyping() throws Exception {
        launchSignedIn();
        press(R.id.button_messages);
        waitFor("messages", () -> feedUrl().equals(Urls.INBOX));
        waitForPage(feed(), "textarea");
        js(feed(), "document.querySelector('textarea').style.cssText='position:fixed;left:0;right:0;bottom:0;height:80px;width:100%'");
        SystemClock.sleep(500);
        int full = feed().getHeight();
        Rect at = onScreen(feed());
        device.click(at.centerX(), at.bottom - Math.round(40 * density()));
        waitFor("smaller page, no bar", () -> feed().getHeight() < full * 0.8 && !isShown(R.id.bar));
        photograph("6-keyboard");
        device.pressBack();
        waitFor("bar back", () -> isShown(R.id.bar));
    }

    @Test
    public void signedOutShowsInstagramUntouched() throws Exception {
        launch();
        waitForPage(feed(), "main");
        SystemClock.sleep(1500);
        assertEquals(Urls.HOME, feedUrl());
        assertEquals(1, pages());
    }

    @Test
    public void switchingTheSkinOffShowsInstagramUntouched() throws Exception {
        instrumentation.getTargetContext().getSharedPreferences("settings", 0).edit()
                .putBoolean("skin", false).commit();
        signIn();
        launch();
        waitForPage(feed(), "article");
        SystemClock.sleep(1500);
        assertEquals(Urls.HOME, feedUrl());
        assertEquals(1, pages());
        assertEquals("null", js(feed(), "document.documentElement.getAttribute('data-skin')"));
    }

    // ---- Helpers -------------------------------------------------------------

    private void signIn() {
        instrumentation.runOnMainSync(() -> CookieManager.getInstance()
                .setCookie(Urls.ORIGIN, "ds_user_id=1; Path=/; Secure"));
    }

    private void launch() {
        Intent start = new Intent(instrumentation.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity = (MainActivity) instrumentation.startActivitySync(start);
    }

    private void launchSignedIn() throws Exception {
        signIn();
        launch();
        waitFor("stories row", () -> shift() > 0);
        waitForPage(feed(), "article");
        waitFor("everything at rest", () -> {
            float before = shift();
            SystemClock.sleep(500);
            return before > 0 && shift() == before;
        });
    }

    private FrameLayout stage() {
        return activity.findViewById(R.id.stage);
    }

    private int pages() {
        return stage().getChildCount();
    }

    private WebView feed() {
        return (WebView) stage().getChildAt(pages() - 1);
    }

    private WebView stories() {
        assertEquals(2, pages());
        return (WebView) stage().getChildAt(0);
    }

    private float shift() {
        return onMain(() -> pages() < 1 ? 0f : feed().getTranslationY());
    }

    private String feedUrl() throws Exception {
        String url = onMain(() -> feed().getUrl());
        return url == null ? "" : url;
    }

    private boolean isShown(int id) {
        return onMain(() -> activity.findViewById(id).getVisibility() == View.VISIBLE);
    }

    private float density() {
        return activity.getResources().getDisplayMetrics().density;
    }

    private void tapStory() {
        Rect at = onScreen(stories());
        // The second tile: "ana".
        device.click(at.left + Math.round(119 * density()), at.top + Math.round(45 * density()));
    }

    private static Rect onScreen(View view) {
        int[] corner = new int[2];
        view.getLocationOnScreen(corner);
        return new Rect(corner[0], corner[1], corner[0] + view.getWidth(), corner[1] + view.getHeight());
    }

    private void press(int id) {
        instrumentation.runOnMainSync(() -> activity.findViewById(id).performClick());
    }

    private void waitForPage(WebView view, String selector) throws Exception {
        waitFor(selector, () -> "true".equals(js(view, "document.querySelector('" + selector + "')!==null")));
    }

    private String js(WebView view, String code) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> result = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> view.evaluateJavascript(code, value -> {
            result.set(value);
            done.countDown();
        }));
        assertTrue("no answer to " + code, done.await(10, TimeUnit.SECONDS));
        return result.get();
    }

    private void onMain(Runnable action) {
        instrumentation.runOnMainSync(action);
    }

    private <T> T onMain(Callable<T> read) {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            try {
                result.set(read.call());
            } catch (Exception e) {
                failure.set(e);
            }
        });
        if (failure.get() != null) throw new AssertionError(failure.get());
        return result.get();
    }

    private void waitFor(String what, Callable<Boolean> condition) throws Exception {
        long end = SystemClock.uptimeMillis() + TIMEOUT;
        while (SystemClock.uptimeMillis() < end) {
            if (condition.call()) return;
            SystemClock.sleep(100);
        }
        photograph("failed-" + what.replaceAll("\\W+", "-"));
        throw new AssertionError("timed out waiting for: " + what + "; page " + feedUrl() + "; shift " + shift());
    }

    private void photograph(String name) {
        SystemClock.sleep(400);
        File folder = new File(instrumentation.getTargetContext().getExternalFilesDir(null), "screens");
        folder.mkdirs();
        device.takeScreenshot(new File(folder, name + ".png"), 0.5f, 90);
    }
}
