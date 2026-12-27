package org.skin4242.following;

import android.content.Context;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

/** The real app loads every page from the network. The test build has its own version of this class. */
final class PageSource {

    private PageSource() {}

    static WebResourceResponse intercept(Context context, WebResourceRequest request) {
        return null;
    }
}
