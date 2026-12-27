package org.skin4242.following;

import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Collections;

/**
 * Test build only. Answers every request with a made-up page from src/debug/assets, so tests never
 * contact Instagram and never need an account.
 */
final class PageSource {

    private PageSource() {}

    static WebResourceResponse intercept(Context context, WebResourceRequest request) {
        String url = request.getUrl().toString();
        if (request.isForMainFrame() && Urls.isInstagramPage(url)) {
            try {
                return new WebResourceResponse("text/html", "utf-8", 200, "OK", Collections.emptyMap(),
                        context.getAssets().open("fixtures/site.html"));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not in the test site",
                Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }
}
