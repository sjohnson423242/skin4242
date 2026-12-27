package org.skin4242.following;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides where an address may open. Plain Java with no Android types, so every rule here is
 * covered by ordinary unit tests.
 */
final class Urls {

    enum Route {
        /** Opens inside the app. */
        IN_APP,
        /** Handed to the phone's browser. */
        BROWSER,
        /** Dropped. */
        BLOCKED
    }

    static final String ORIGIN = "https://www.instagram.com";
    static final String HOME = ORIGIN + "/";
    static final String FOLLOWING = ORIGIN + "/?variant=following";
    static final String FAVORITES = ORIGIN + "/?variant=favorites";
    static final String SEARCH = ORIGIN + "/explore/";
    static final String INBOX = ORIGIN + "/direct/inbox/";
    static final String ACTIVITY = ORIGIN + "/accounts/activity/";
    static final String SETTINGS = ORIGIN + "/accounts/edit/";

    /** Exact hosts, never suffixes: "evilinstagram.com" and new subdomains must not match. */
    private static final Set<String> APP_HOSTS =
            Set.of("www.instagram.com", "instagram.com", "i.instagram.com", "accountscenter.instagram.com");

    private static final Set<String> LINK_SHIMS = Set.of("l.instagram.com", "lm.instagram.com");

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._]{1,30}");

    private Urls() {}

    static Route route(String url) {
        URI uri = parse(url);
        if (uri == null) return Route.BLOCKED;
        if (isHttps(uri) && APP_HOSTS.contains(host(uri))) return Route.IN_APP;
        return Route.BROWSER;
    }

    /**
     * Instagram sends outside links through l.instagram.com with the real address in "u". Opening
     * the real address directly skips that tracking hop. Returns the input when there is none.
     */
    static String unwrap(String url) {
        URI uri = parse(url);
        if (uri == null || !LINK_SHIMS.contains(host(uri))) return url;
        String query = afterFirst(beforeFirst(url, '#'), '?');
        for (String pair : query.split("&")) {
            if (!pair.startsWith("u=")) continue;
            try {
                String target = URLDecoder.decode(pair.substring(2), StandardCharsets.UTF_8.name());
                if (parse(target) != null) return target;
            } catch (java.io.UnsupportedEncodingException | IllegalArgumentException e) {
                return url;
            }
        }
        return url;
    }

    /** True for the page on which our script runs, and the only one the app reads facts from. */
    static boolean isInstagramPage(String url) {
        URI uri = parse(url);
        return uri != null && isHttps(uri) && "www.instagram.com".equals(host(uri));
    }

    /** The mixed "For you" home page: "/" without a chosen feed. */
    static boolean isUnsortedHome(String url) {
        return isInstagramPage(url) && "/".equals(path(url)) && !hasVariant(url);
    }

    static boolean isFollowingHome(String url) {
        return isInstagramPage(url) && "/".equals(path(url))
                && hasQueryPair(url, "variant=following");
    }

    static boolean isStory(String url) {
        return isInstagramPage(url) && path(url).startsWith("/stories/");
    }

    static boolean isCreate(String url) {
        return isInstagramPage(url) && path(url).startsWith("/create/");
    }

    /** Sign-in and identity checks. The app adds nothing of its own on top of these. */
    static boolean isSignIn(String url) {
        if (!isInstagramPage(url)) return false;
        String path = path(url);
        for (String prefix : new String[] {"/accounts/login", "/accounts/emailsignup", "/accounts/password",
                "/accounts/onetap", "/accounts/suspended", "/challenge", "/auth_platform", "/two_factor",
                "/oauth", "/consent"}) {
            if (path.startsWith(prefix)) return true;
        }
        return false;
    }

    static boolean isUsername(String value) {
        return value != null && USERNAME.matcher(value).matches();
    }

    static String profile(String username) {
        if (!isUsername(username)) throw new IllegalArgumentException("not a username");
        return ORIGIN + "/" + username + "/";
    }

    static String saved(String username) {
        return profile(username) + "saved/";
    }

    /** The path only, for on-screen checks and the layout report. */
    static String path(String url) {
        URI uri = parse(url);
        String path = uri == null ? null : uri.getRawPath();
        return path == null || path.isEmpty() ? "/" : path;
    }

    private static boolean hasVariant(String url) {
        for (String pair : afterFirst(beforeFirst(url, '#'), '?').split("&")) {
            if (pair.startsWith("variant=")) return true;
        }
        return false;
    }

    private static boolean hasQueryPair(String url, String wanted) {
        for (String pair : afterFirst(beforeFirst(url, '#'), '?').split("&")) {
            if (pair.equals(wanted)) return true;
        }
        return false;
    }

    /**
     * Parses the part that decides trust: scheme, host, port and path. The query is left out because
     * real pages use characters there that java.net.URI rejects. Anything odd gives null.
     */
    private static URI parse(String url) {
        if (url == null) return null;
        try {
            URI uri = new URI(beforeFirst(beforeFirst(url, '#'), '?'));
            String scheme = uri.getScheme();
            if (scheme == null || uri.getHost() == null || uri.getRawUserInfo() != null) return null;
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) return null;
            int port = uri.getPort();
            if (port != -1 && port != (scheme.equals("https") ? 443 : 80)) return null;
            return uri;
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static boolean isHttps(URI uri) {
        return "https".equalsIgnoreCase(uri.getScheme());
    }

    private static String host(URI uri) {
        return uri.getHost().toLowerCase(Locale.ROOT);
    }

    private static String beforeFirst(String value, char mark) {
        int at = value.indexOf(mark);
        return at < 0 ? value : value.substring(0, at);
    }

    private static String afterFirst(String value, char mark) {
        int at = value.indexOf(mark);
        return at < 0 ? "" : value.substring(at + 1);
    }
}
