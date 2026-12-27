package org.skin4242.following;

import android.graphics.Bitmap;
import android.net.http.SslError;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.util.Collections;

/** Keeps the WebViews on Instagram and reports page events to the activity. */
final class PageClient extends WebViewClient {

    interface Host {
        void onAddressChanged(WebView view, String url);

        void onPageReady(WebView view);

        void onLoadFailed(WebView view);

        /** A page outside Instagram got as far as opening. */
        void onLeftInstagram(WebView view);

        void onRendererGone(WebView view);

        /** A link that must not open in the app. {@code tapped} is false when the page did it by itself. */
        void onOutsideLink(WebView view, String url, boolean tapped);
    }

    private final Host host;

    PageClient(Host host) {
        this.host = host;
    }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
        String url = request.getUrl().toString();
        if (!request.isForMainFrame()) return !isPlainFrame(request.getUrl().getScheme());
        if (Urls.route(url) == Urls.Route.IN_APP) return false;
        host.onOutsideLink(view, url, request.hasGesture());
        return true;
    }

    /**
     * Second check. shouldOverrideUrlLoading is skipped for form posts, so a page outside Instagram
     * is refused here as well, before anything is sent.
     */
    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
        if (request.isForMainFrame() && Urls.route(request.getUrl().toString()) != Urls.Route.IN_APP) {
            return new WebResourceResponse("text/plain", "utf-8", 403, "Blocked", Collections.emptyMap(),
                    new ByteArrayInputStream(new byte[0]));
        }
        return PageSource.intercept(view.getContext(), request);
    }

    /** Third check, for the one case the others miss: a form post that is redirected elsewhere. */
    @Override
    public void onPageStarted(WebView view, String url, Bitmap favicon) {
        if (Urls.route(url) != Urls.Route.IN_APP && !"about:blank".equals(url)) {
            view.stopLoading();
            host.onLeftInstagram(view);
        }
    }

    @Override
    public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
        host.onAddressChanged(view, url);
    }

    @Override
    public void onPageFinished(WebView view, String url) {
        host.onPageReady(view);
    }

    @Override
    public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
        if (request.isForMainFrame()) host.onLoadFailed(view);
    }

    /** A bad certificate always ends the connection. There is no "continue anyway". */
    @Override
    public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
        handler.cancel();
        if (Urls.route(error.getUrl()) == Urls.Route.IN_APP) host.onLoadFailed(view);
    }

    @Override
    public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
        host.onRendererGone(view);
        return true;
    }

    private static boolean isPlainFrame(String scheme) {
        return "https".equalsIgnoreCase(scheme) || "about".equalsIgnoreCase(scheme)
                || "blob".equalsIgnoreCase(scheme) || "data".equalsIgnoreCase(scheme);
    }
}
