package org.skin4242.following;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class UrlsTest {

    private static void assertRoute(Urls.Route expected, String... urls) {
        for (String url : urls) assertEquals(url, expected, Urls.route(url));
    }

    @Test
    public void instagramOpensInTheApp() {
        assertRoute(Urls.Route.IN_APP,
                "https://www.instagram.com/",
                "https://www.instagram.com",
                "HTTPS://WWW.INSTAGRAM.COM/direct/inbox/",
                "https://www.instagram.com:443/p/abc/",
                "https://www.instagram.com/explore/search/?q=a|b{c}",
                "https://i.instagram.com/challenge/1/",
                "https://accountscenter.instagram.com/password_and_security/");
    }

    @Test
    public void lookalikesNeverOpenInTheApp() {
        assertRoute(Urls.Route.BROWSER,
                "https://evilinstagram.com/",
                "https://www.instagram.com.evil.example/",
                "https://instagram.evil.example/www.instagram.com/",
                "https://evil.example/?https://www.instagram.com/",
                "https://evil.example/#https://www.instagram.com/",
                "https://new.instagram.com/",
                "https://www.facebook.com/login");
    }

    @Test
    public void unencryptedInstagramIsNotTrusted() {
        assertRoute(Urls.Route.BROWSER, "http://www.instagram.com/");
        assertFalse(Urls.isInstagramPage("http://www.instagram.com/"));
    }

    @Test
    public void oddAddressesAreDropped() {
        assertRoute(Urls.Route.BLOCKED,
                null, "", "/direct/inbox/", "www.instagram.com",
                "javascript:alert(1)",
                "intent://www.instagram.com/#Intent;scheme=https;end",
                "instagram://user?username=a",
                "market://details?id=x",
                "file:///data/data/org.skin4242.following/app_webview/Cookies",
                "content://org.example/1",
                "data:text/html,hello",
                "https://www.instagram.com@evil.example/",
                "https://user:pass@www.instagram.com/",
                "https://evil.example\\@www.instagram.com/",
                "https://www.instagram.com:8443/",
                "https://www.instagram.com%2eevil.example/",
                "https:///www.instagram.com/");
    }

    @Test
    public void linkShimGivesTheRealAddress() {
        assertEquals("https://example.org/page?a=1&b=2",
                Urls.unwrap("https://l.instagram.com/?u=https%3A%2F%2Fexample.org%2Fpage%3Fa%3D1%26b%3D2&e=xyz"));
        assertEquals("https://example.org/", Urls.unwrap("https://lm.instagram.com/?e=1&u=https%3A%2F%2Fexample.org%2F#x"));
    }

    @Test
    public void linkShimCannotSmuggleOtherSchemes() {
        for (String target : new String[] {"javascript%3Aalert(1)", "intent%3A%2F%2Fx", "file%3A%2F%2F%2Fetc", "%zz"}) {
            String url = "https://l.instagram.com/?u=" + target;
            assertEquals(url, Urls.unwrap(url));
        }
        // Only the real shim is unwrapped.
        String other = "https://example.org/?u=https%3A%2F%2Fevil.example";
        assertEquals(other, Urls.unwrap(other));
        assertNull(Urls.unwrap(null));
    }

    @Test
    public void homePagesAreToldApart() {
        assertTrue(Urls.isUnsortedHome("https://www.instagram.com/"));
        assertTrue(Urls.isUnsortedHome("https://www.instagram.com/?hl=en"));
        assertFalse(Urls.isUnsortedHome(Urls.FOLLOWING));
        assertFalse(Urls.isUnsortedHome(Urls.FAVORITES));
        assertFalse(Urls.isUnsortedHome("https://www.instagram.com/direct/inbox/"));
        assertFalse(Urls.isUnsortedHome("https://accountscenter.instagram.com/"));
        assertTrue(Urls.isFollowingHome(Urls.FOLLOWING));
        assertTrue(Urls.isFollowingHome("https://www.instagram.com/?hl=en&variant=following"));
        assertFalse(Urls.isFollowingHome(Urls.FAVORITES));
        assertFalse(Urls.isFollowingHome("https://www.instagram.com/a/?variant=following"));
    }

    @Test
    public void signInPagesAreRecognised() {
        assertTrue(Urls.isSignIn("https://www.instagram.com/accounts/login/?next=%2F"));
        assertTrue(Urls.isSignIn("https://www.instagram.com/challenge/action/"));
        assertTrue(Urls.isSignIn("https://www.instagram.com/auth_platform/codeentry/"));
        assertFalse(Urls.isSignIn("https://www.instagram.com/accounts/edit/"));
        assertFalse(Urls.isSignIn(Urls.ACTIVITY));
    }

    @Test
    public void usernamesAreChecked() {
        assertEquals("https://www.instagram.com/a.b_1/", Urls.profile("a.b_1"));
        assertEquals("https://www.instagram.com/a.b_1/saved/", Urls.saved("a.b_1"));
        for (String bad : new String[] {null, "", "a/b", "../x", "a?b", "a b", "a#b", "x".repeat(31)}) {
            assertFalse(Urls.isUsername(bad));
            assertThrows(IllegalArgumentException.class, () -> Urls.profile(bad));
        }
    }
}
