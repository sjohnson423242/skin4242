package org.skin4242.following;

import android.content.Context;
import android.content.SharedPreferences;

/** The few choices the app remembers. Nothing here is secret. */
final class Settings {

    private final SharedPreferences store;

    Settings(Context context) {
        store = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** False shows Instagram's site exactly as it is. */
    boolean skinOn() {
        return store.getBoolean("skin", true);
    }

    void setSkinOn(boolean on) {
        store.edit().putBoolean("skin", on).apply();
    }

    boolean storiesRowOn() {
        return store.getBoolean("stories_row", true);
    }

    void setStoriesRowOn(boolean on) {
        store.edit().putBoolean("stories_row", on).apply();
    }

    boolean siteBarOn() {
        return store.getBoolean("site_bar", false);
    }

    void setSiteBarOn(boolean on) {
        store.edit().putBoolean("site_bar", on).apply();
    }

    /** The signed-in account's name, for the profile button. Null until a page has shown it. */
    String username() {
        String name = store.getString("username", null);
        return Urls.isUsername(name) ? name : null;
    }

    void setUsername(String name) {
        if (Urls.isUsername(name)) store.edit().putString("username", name).apply();
    }

    void clear() {
        store.edit().clear().apply();
    }
}
