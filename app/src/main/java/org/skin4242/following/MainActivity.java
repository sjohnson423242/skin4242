package org.skin4242.following;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.webkit.CookieManager;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONException;
import org.json.JSONTokener;

import java.util.function.Consumer;

/**
 * The one screen of the app.
 *
 * <p>Two pages of Instagram's own site are stacked in {@code stage}. In front is the feed, which also
 * shows search, messages and everything else. Behind it is a second page that shows only the stories
 * row. Moving the feed down by the height of the row uncovers it; hiding the feed shows an opened
 * story full screen. Neither page is ever resized, which keeps both stable.
 *
 * <p>If the row cannot be found, the feed simply stays where it is.
 */
public final class MainActivity extends Activity implements PageClient.Host, PageChrome.Host {

    private static final String STATE_URL = "url";
    private static final long STALE_AFTER_MILLIS = 30 * 60 * 1000;
    private static final int FAST_CHECKS = 40;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable rowCheck = this::checkStoriesRow;
    private final AttemptLimit redirects = new AttemptLimit(3, 10_000);
    private final AttemptLimit storiesStarts = new AttemptLimit(3, 60_000);
    private final AttemptLimit rebuilds = new AttemptLimit(3, 60_000);

    private Settings settings;
    private PageClient client;
    private PageChrome chrome;

    private View root;
    private FrameLayout stage;
    private View bar;
    private View problem;

    private WebView feed;
    private String feedUrl = Urls.HOME;
    private boolean forgetHistory;
    private long feedLoadedAt;

    /** Null while signed out, switched off, or not started yet. */
    private WebView stories;
    private String storiesUrl = Urls.HOME;
    private StoriesRow row = StoriesRow.NONE;
    /** The user asked for the stories page itself, because no row was found. */
    private boolean storiesOpened;
    private int rowChecks;

    private boolean feedScrolled;
    /** The same, but for a box that scrolls inside the page, as the page itself reports it. */
    private boolean pageScrolled;
    private boolean keyboardOpen;
    private boolean resumed;

    private View fullScreen;
    private WebChromeClient.CustomViewCallback fullScreenCallback;

    // ---- Lifecycle -----------------------------------------------------------

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        settings = new Settings(this);
        client = new PageClient(this);
        chrome = new PageChrome(this, this);

        setContentView(R.layout.main);
        root = findViewById(R.id.root);
        stage = findViewById(R.id.stage);
        bar = findViewById(R.id.bar);
        problem = findViewById(R.id.problem);
        setUpButtons();
        setUpInsets();
        setUpBack();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Keeps messages out of the recent-apps preview.
            setRecentsScreenshotEnabled(false);
        }

        String saved = state == null ? null : state.getString(STATE_URL);
        buildPages(saved != null && Urls.isInstagramPage(saved) ? saved : homeUrl());
        if (!WebViews.canSkin()) toast(R.string.webview_outdated);
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(STATE_URL, feedUrl);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        boolean stale = SystemClock.elapsedRealtime() - feedLoadedAt > STALE_AFTER_MILLIS;
        if (feedLoadedAt != 0 && stale && atHome() && !feedScrolled && !pageScrolled && !storiesInFront()) refresh();
        render();
        scheduleRowCheck(0);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(rowCheck);
        feed.onPause();
        if (stories != null) stories.onPause();
        super.onPause();
    }

    @Override
    protected void onStop() {
        // Writes the sign-in to disk, so it survives the system closing the app.
        CookieManager.getInstance().flush();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        hideFullScreen();
        handler.removeCallbacksAndMessages(null);
        dropStories();
        discard(feed);
        super.onDestroy();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PageChrome.PICK_FILES) chrome.onFilesPicked(result, data);
    }

    // ---- Pages ---------------------------------------------------------------

    private void buildPages(String url) {
        dropStories();
        discard(feed);
        problem.setVisibility(View.GONE);
        feedScrolled = false;
        feed = newPage("feed");
        feed.setOnScrollChangeListener((view, x, y, oldX, oldY) -> onFeedScrolled(y));
        stage.addView(feed);
        feedUrl = url;
        feed.loadUrl(url);
        render();
    }

    private WebView newPage(String kind) {
        WebView view = WebViews.create(this);
        view.setWebViewClient(client);
        view.setWebChromeClient(chrome);
        if (settings.skinOn()) WebViews.addSkin(view, kind);
        return view;
    }

    private void leaveOnlyAnEmptyPage() {
        dropStories();
        discard(feed);
        feed = newPage("feed");
        stage.addView(feed);
    }

    private static void discard(WebView view) {
        if (view == null) return;
        ViewGroup parent = (ViewGroup) view.getParent();
        if (parent != null) parent.removeView(view);
        view.destroy();
    }

    private void startStories() {
        if (stories != null || !settings.skinOn() || !settings.storiesRowOn() || !WebViews.canSkin()) return;
        if (!signedIn() || !storiesStarts.tryAcquire(SystemClock.elapsedRealtime())) return;
        stories = newPage("stories");
        stage.addView(stories, 0);
        storiesUrl = Urls.HOME;
        stories.loadUrl(Urls.HOME);
        rowChecks = 0;
        scheduleRowCheck(500);
    }

    private void dropStories() {
        handler.removeCallbacks(rowCheck);
        discard(stories);
        stories = null;
        row = StoriesRow.NONE;
        storiesOpened = false;
    }

    /** Only whether the sign-in cookie exists. Its value is not kept, logged or sent anywhere. */
    private static boolean signedIn() {
        String cookies = CookieManager.getInstance().getCookie(Urls.ORIGIN);
        return cookies != null && cookies.contains("ds_user_id=");
    }

    private String homeUrl() {
        return settings.skinOn() && signedIn() ? Urls.FOLLOWING : Urls.HOME;
    }

    private boolean atHome() {
        return Urls.isFollowingHome(feedUrl);
    }

    private void open(String url) {
        // Loads started by the app skip the first check in PageClient, so check here too.
        if (Urls.route(url) != Urls.Route.IN_APP) return;
        problem.setVisibility(View.GONE);
        closeStories();
        feed.loadUrl(url);
    }

    private void goHome() {
        closeStories();
        if (atHome() && feed.getScrollY() > 0) {
            feed.scrollTo(0, 0);
            return;
        }
        problem.setVisibility(View.GONE);
        forgetHistory = true;
        feed.loadUrl(homeUrl());
    }

    private void refresh() {
        feed.reload();
        if (stories != null) stories.loadUrl(Urls.HOME);
    }

    // ---- Events from the pages -----------------------------------------------

    @Override
    public void onAddressChanged(WebView view, String url) {
        if (view == feed) {
            if (!url.equals(feedUrl)) feedScrolled = false;
            feedUrl = url;
            sortHome();
        } else if (view == stories) {
            storiesUrl = url;
            handOverFromStories();
        }
        render();
    }

    /** Instagram returns to the mixed feed in many ways. Each time, ask for the Following feed. */
    private void sortHome() {
        if (!settings.skinOn() || !Urls.isUnsortedHome(feedUrl) || !signedIn()) return;
        if (!redirects.tryAcquire(SystemClock.elapsedRealtime())) return;
        // replace() leaves no extra step in the history, so Back keeps working.
        feed.evaluateJavascript("if(location.origin==='" + Urls.ORIGIN + "'&&location.pathname==='/')"
                + "location.replace('/?variant=following')", null);
    }

    /** The stories page shows stories only. Anything else opened from it belongs in the main page. */
    private void handOverFromStories() {
        if (Urls.isStory(storiesUrl) || Urls.isCreate(storiesUrl)) return;
        if (Urls.isInstagramPage(storiesUrl) && "/".equals(Urls.path(storiesUrl))) return;
        String url = storiesUrl;
        if (Urls.isSignIn(url)) {
            // The sign-in ended. The main page will ask for it; one login form is enough.
            handler.post(this::dropStoriesAndRender);
            return;
        }
        leaveStory(stories);
        open(url);
    }

    private void dropStoriesAndRender() {
        dropStories();
        render();
    }

    @Override
    public void onPageReady(WebView view) {
        if (view != feed) return;
        feedLoadedAt = SystemClock.elapsedRealtime();
        if (forgetHistory) {
            forgetHistory = false;
            feed.clearHistory();
        }
        applySiteBar();
        // Instagram fills in its bottom bar, which names the account, a moment after the page loads.
        handler.postDelayed(this::rememberUsername, 1500);
        if (atHome()) startStories();
        render();
    }

    @Override
    public void onLoadFailed(WebView view) {
        if (view == feed) {
            showProblem(R.string.problem_offline);
        } else if (view == stories) {
            handler.post(this::dropStoriesAndRender);
        }
    }

    /** Throws the page away, rather than hiding it, and starts again at home. */
    @Override
    public void onLeftInstagram(WebView view) {
        handler.post(() -> {
            if (view == feed) rebuildPages(homeUrl());
            else if (view == stories) dropStoriesAndRender();
        });
    }

    /** The system or a crash ended the page's process. The app itself carries on. */
    @Override
    public void onRendererGone(WebView view) {
        if (view != feed && view != stories) return;
        hideFullScreen();
        rebuildPages(Urls.isInstagramPage(feedUrl) ? feedUrl : homeUrl());
    }

    /** Replaces both pages. When that keeps happening, stops and shows a message instead. */
    private void rebuildPages(String url) {
        if (rebuilds.tryAcquire(SystemClock.elapsedRealtime())) {
            buildPages(url);
        } else {
            leaveOnlyAnEmptyPage();
            showProblem(R.string.problem_crashing);
        }
    }

    @Override
    public void onOutsideLink(WebView view, String url, boolean tapped) {
        String target = Urls.unwrap(url);
        switch (Urls.route(target)) {
            case IN_APP:
                open(target);
                break;
            case BROWSER:
                if (tapped) openBrowser(target);
                else toast(R.string.outside_blocked);
                break;
            default:
                break;
        }
    }

    private void openBrowser(String url) {
        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        intent.addCategory(Intent.CATEGORY_BROWSABLE);
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException e) {
            toast(R.string.no_browser);
        }
    }

    // ---- Stories row ---------------------------------------------------------

    private boolean storyOpen() {
        return stories != null
                && (row.dialogOpen || Urls.isStory(storiesUrl) || Urls.isCreate(storiesUrl));
    }

    private boolean storiesInFront() {
        return stories != null && (storiesOpened || storyOpen());
    }

    private void scheduleRowCheck(long delay) {
        handler.removeCallbacks(rowCheck);
        if (stories != null && resumed) handler.postDelayed(rowCheck, delay);
    }

    private void checkStoriesRow() {
        WebView asked = stories;
        if (asked == null || !resumed) return;
        readFact(asked, "data-skin-tray", value -> {
            if (asked != stories) return;
            row = StoriesRow.parse(value);
            render();
        });
        readFact(feed, "data-skin-scrolled", value -> {
            if (pageScrolled == "yes".equals(value)) return;
            pageScrolled = "yes".equals(value);
            render();
        });
        rememberUsername();
        // Often while the row is on screen or still expected, seldom otherwise.
        rowChecks = row.isPresent() ? 0 : rowChecks + 1;
        scheduleRowCheck(atHome() && rowChecks < FAST_CHECKS ? 400 : 2000);
    }

    private void closeStories() {
        if (stories == null) return;
        storiesOpened = false;
        if (row.dialogOpen) {
            row = StoriesRow.NONE;
            stories.loadUrl(Urls.HOME);
        } else if (storyOpen()) {
            leaveStory(stories);
        }
        render();
    }

    /**
     * Closes a story. Each story watched may add a step to the history, so this goes back to the page
     * the story was opened from rather than one step.
     */
    private void leaveStory(WebView view) {
        WebBackForwardList history = view.copyBackForwardList();
        int current = history.getCurrentIndex();
        for (int i = current - 1; i >= 0; i--) {
            String url = history.getItemAtIndex(i).getUrl();
            boolean wanted = view == stories
                    ? Urls.isInstagramPage(url) && "/".equals(Urls.path(url))
                    : !Urls.isStory(url);
            if (wanted) {
                view.goBackOrForward(i - current);
                return;
            }
        }
        view.loadUrl(view == stories ? Urls.HOME : homeUrl());
    }

    private void onFeedScrolled(int y) {
        float density = getResources().getDisplayMetrics().density;
        boolean scrolled = feedScrolled ? y > 8 * density : y > 80 * density;
        if (scrolled == feedScrolled) return;
        feedScrolled = scrolled;
        render();
    }

    // ---- Layout --------------------------------------------------------------

    /** Puts every view where the current state says it belongs. Safe to call at any time. */
    private void render() {
        if (feed == null) return;
        float density = getResources().getDisplayMetrics().density;
        boolean inFront = storiesInFront();
        boolean rowShown = !inFront && row.isPresent() && atHome() && !feedScrolled && !pageScrolled && !keyboardOpen;

        if (stories != null) {
            stories.setTranslationY(row.isPresent() && !inFront ? -row.top * density : 0);
            boolean storiesNeeded = resumed && (inFront || atHome());
            if (storiesNeeded) stories.onResume();
            else stories.onPause();
        }
        feed.setVisibility(inFront ? View.INVISIBLE : View.VISIBLE);
        if (resumed && !inFront) feed.onResume();
        else feed.onPause();

        float target = rowShown ? row.height * density : 0;
        if (feed.getTranslationY() != target) feed.animate().translationY(target).setDuration(180).start();

        boolean wholeScreen = storyOpen() || Urls.isStory(feedUrl) || Urls.isCreate(feedUrl)
                || Urls.isSignIn(feedUrl) || keyboardOpen;
        bar.setVisibility(wholeScreen ? View.GONE : View.VISIBLE);
    }

    private void setUpInsets() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return; // The system pads the window itself.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int types = WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                    | WindowInsets.Type.ime();
            Insets edges = insets.getInsets(types);
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            keyboardOpen = insets.isVisible(WindowInsets.Type.ime());
            render();
            // The padding covers these, so the pages must not add them a second time.
            return new WindowInsets.Builder(insets).setInsets(types, Insets.NONE).build();
        });
    }

    @Override
    public void showFullScreen(View content, WebChromeClient.CustomViewCallback callback) {
        if (fullScreen != null) {
            callback.onCustomViewHidden();
            return;
        }
        fullScreen = content;
        fullScreenCallback = callback;
        content.setBackgroundColor(getColor(android.R.color.black));
        ((ViewGroup) getWindow().getDecorView()).addView(content);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) bars.hide(WindowInsets.Type.systemBars());
        }
    }

    @Override
    public void hideFullScreen() {
        if (fullScreen == null) return;
        ((ViewGroup) getWindow().getDecorView()).removeView(fullScreen);
        fullScreen = null;
        fullScreenCallback.onCustomViewHidden();
        fullScreenCallback = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController bars = getWindow().getInsetsController();
            if (bars != null) bars.show(WindowInsets.Type.systemBars());
        }
    }

    private void showProblem(int message) {
        ((TextView) findViewById(R.id.problem_text)).setText(message);
        problem.setVisibility(View.VISIBLE);
    }

    private void retry() {
        problem.setVisibility(View.GONE);
        rebuilds.reset();
        buildPages(Urls.isInstagramPage(feedUrl) ? feedUrl : homeUrl());
    }

    // ---- Back ----------------------------------------------------------------

    private void setUpBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
    }

    /** Used before Android 13. Later versions use the callback above. */
    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (fullScreen != null) {
            hideFullScreen();
        } else if (storiesInFront()) {
            closeStories();
        } else if (Urls.isStory(feedUrl)) {
            leaveStory(feed);
        } else if (feed.canGoBack()) {
            problem.setVisibility(View.GONE);
            feed.goBack();
        } else {
            moveTaskToBack(true);
        }
    }

    // ---- Buttons and menu ----------------------------------------------------

    private void setUpButtons() {
        findViewById(R.id.button_home).setOnClickListener(view -> goHome());
        findViewById(R.id.button_search).setOnClickListener(view -> open(Urls.SEARCH));
        findViewById(R.id.button_messages).setOnClickListener(view -> open(Urls.INBOX));
        findViewById(R.id.button_profile).setOnClickListener(view -> openOwn(false));
        findViewById(R.id.button_more).setOnClickListener(this::showMenu);
        findViewById(R.id.problem_retry).setOnClickListener(view -> retry());
    }

    private void showMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.inflate(R.menu.more);
        menu.getMenu().findItem(R.id.menu_site_bar).setChecked(settings.siteBarOn());
        menu.getMenu().findItem(R.id.menu_stories_row).setChecked(settings.storiesRowOn());
        menu.getMenu().findItem(R.id.menu_skin).setChecked(settings.skinOn());
        menu.getMenu().findItem(R.id.menu_stories).setVisible(settings.skinOn() && settings.storiesRowOn());
        menu.setOnMenuItemClickListener(this::onMenuItem);
        menu.show();
    }

    private boolean onMenuItem(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.menu_stories) {
            openStories();
        } else if (id == R.id.menu_activity) {
            open(Urls.ACTIVITY);
        } else if (id == R.id.menu_create) {
            showSiteBar(true);
            toast(R.string.create_hint);
        } else if (id == R.id.menu_saved) {
            openOwn(true);
        } else if (id == R.id.menu_favorites) {
            open(Urls.FAVORITES);
        } else if (id == R.id.menu_settings) {
            open(Urls.SETTINGS);
        } else if (id == R.id.menu_refresh) {
            refresh();
        } else if (id == R.id.menu_site_bar) {
            showSiteBar(!settings.siteBarOn());
        } else if (id == R.id.menu_stories_row) {
            settings.setStoriesRowOn(!settings.storiesRowOn());
            if (settings.storiesRowOn()) startStories();
            else dropStories();
            render();
        } else if (id == R.id.menu_skin) {
            settings.setSkinOn(!settings.skinOn());
            forgetHistory = true;
            buildPages(homeUrl());
        } else if (id == R.id.menu_report) {
            showLayoutReport();
        } else if (id == R.id.menu_erase) {
            confirmErase();
        } else {
            return false;
        }
        return true;
    }

    private void openStories() {
        if (stories == null) {
            storiesStarts.reset();
            startStories();
        }
        if (stories == null) {
            toast(R.string.stories_sign_in);
            return;
        }
        storiesOpened = true;
        render();
        scheduleRowCheck(0);
    }

    /** Opens the signed-in account's profile, or its saved posts. */
    private void openOwn(boolean saved) {
        readFact(feed, "data-skin-profile", live -> {
            settings.setUsername(live);
            String name = settings.username();
            if (name != null) {
                open(saved ? Urls.saved(name) : Urls.profile(name));
            } else {
                showSiteBar(true);
                toast(R.string.profile_hint);
            }
        });
    }

    private void rememberUsername() {
        readFact(feed, "data-skin-profile", name -> {
            if (name != null && !name.equals(settings.username())) settings.setUsername(name);
        });
    }

    private void showSiteBar(boolean on) {
        settings.setSiteBarOn(on);
        applySiteBar();
    }

    private void applySiteBar() {
        if (!Urls.isInstagramPage(feed.getUrl())) return;
        feed.evaluateJavascript("document.documentElement.toggleAttribute('data-skin-sitenav',"
                + settings.siteBarOn() + ")", null);
    }

    private void confirmErase() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.erase_title)
                .setMessage(R.string.erase_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.erase_confirm, (dialog, which) -> erase())
                .show();
    }

    /** Has Android wipe everything the app ever stored, as "Clear storage" in Settings does. */
    private void erase() {
        // Android closes the app when it is done. Until then no page may write anything new.
        leaveOnlyAnEmptyPage();
        if (!getSystemService(ActivityManager.class).clearApplicationUserData()) {
            buildPages(homeUrl());
            toast(R.string.erase_failed);
        }
    }

    // ---- Reading facts from a page -------------------------------------------

    /**
     * Reads one attribute that our script left on the page. The page could write it too, so callers
     * must validate the value.
     */
    private static void readFact(WebView view, String attribute, Consumer<String> answer) {
        if (view == null || !Urls.isInstagramPage(view.getUrl())) {
            answer.accept(null);
            return;
        }
        view.evaluateJavascript("document.documentElement.getAttribute('" + attribute + "')", json -> {
            String value = null;
            try {
                Object parsed = new JSONTokener(json == null ? "null" : json).nextValue();
                if (parsed instanceof String) value = (String) parsed;
            } catch (JSONException e) {
                // Not something our script wrote. Treat it as no answer.
            }
            answer.accept(value);
        });
    }

    /**
     * Counts of what the script found, with no names, messages or addresses. It is shown first and
     * leaves the phone only if the user copies it.
     */
    private void showLayoutReport() {
        readFact(feed, "data-skin-report", feedReport -> readFact(stories, "data-skin-report", storiesReport -> {
            if (isDestroyed()) return;
            PackageInfo engine = WebView.getCurrentWebViewPackage();
            String text = "app " + BuildConfig.VERSION_NAME
                    + "\nandroid " + Build.VERSION.SDK_INT
                    + "\nwebview " + (engine == null ? "none" : engine.versionName)
                    + "\nscript " + WebViews.injectionMode()
                    + "\nrow " + row.top + "," + row.height
                    + "\nfeed " + shorten(feedReport)
                    + "\nstories " + shorten(storiesReport);
            new AlertDialog.Builder(this)
                    .setTitle(R.string.report_title)
                    .setMessage(text)
                    .setNegativeButton(R.string.close, null)
                    .setPositiveButton(R.string.copy, (dialog, which) -> getSystemService(ClipboardManager.class)
                            .setPrimaryClip(ClipData.newPlainText(getString(R.string.report_title), text)))
                    .show();
        }));
    }

    private static String shorten(String value) {
        if (value == null) return "none";
        return value.length() > 400 ? value.substring(0, 400) : value;
    }

    private void toast(int message) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
