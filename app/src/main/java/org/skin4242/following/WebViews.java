package org.skin4242.following;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;

/**
 * Builds the WebViews. Every setting that matters for safety is stated here, including the ones
 * that are already the default, so that a change of default cannot loosen the app.
 */
final class WebViews {

    /** The only pages our script is ever placed in. */
    private static final Set<String> SCRIPT_ORIGINS = Collections.singleton(Urls.ORIGIN);

    private static final String WORLD = "following";

    private WebViews() {}

    @SuppressLint("SetJavaScriptEnabled") // Instagram's site does not work without it.
    static WebView create(Activity activity) {
        WebView view = new WebView(activity);
        WebSettings settings = view.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        // Stories advance by themselves, muted, only when playback may start without a tap.
        settings.setMediaPlaybackRequiresUserGesture(false);

        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setSafeBrowsingEnabled(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        // Links that ask for a new window open in place, where the address rules see them.
        settings.setSupportMultipleWindows(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false);

        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_BOUND, true);
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);
        view.setBackgroundColor(activity.getColor(R.color.background));
        return view;
    }

    /**
     * Places the page script in instagram.com pages, before their own code runs. The script gets its
     * own JavaScript world where the phone's WebView offers one, so the page cannot reach into it.
     */
    static void addSkin(WebView view, String kind) {
        String script = readAsset(view.getContext(), "skin/skin.js") + "({\"view\":\"" + kind + "\"});";
        if (WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)) {
            WebViewCompat.addJavaScriptOnEvent(view, script,
                    WebViewCompat.INJECTION_EVENT_DOCUMENT_START, SCRIPT_ORIGINS,
                    WebViewCompat.getExecutionWorld(view, WORLD));
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, script, SCRIPT_ORIGINS);
        }
    }

    /** How the script is placed, for the layout report. */
    static String injectionMode() {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)) return "isolated";
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return "page";
        return "unsupported";
    }

    static boolean canSkin() {
        return !"unsupported".equals(injectionMode());
    }

    private static String readAsset(Context context, String name) {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read = in.read(buffer); read != -1; read = in.read(buffer)) out.write(buffer, 0, read);
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            throw new IllegalStateException("missing asset " + name, e);
        }
    }
}
