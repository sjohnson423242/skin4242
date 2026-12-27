package org.skin4242.following;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.List;

/**
 * Choosing photos to post, and full-screen video.
 *
 * <p>Camera, microphone and location requests are not handled here, which means they are refused: the
 * app does not hold those permissions.
 */
final class PageChrome extends WebChromeClient {

    interface Host {
        void showFullScreen(View content, CustomViewCallback callback);

        void hideFullScreen();
    }

    static final int PICK_FILES = 1;

    private final Activity activity;
    private final Host host;
    private ValueCallback<Uri[]> waiting;

    PageChrome(Activity activity, Host host) {
        this.activity = activity;
        this.host = host;
    }

    @Override
    public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
        answer(null);
        waiting = callback;
        Intent picker = params.createIntent();
        picker.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
        try {
            activity.startActivityForResult(picker, PICK_FILES);
        } catch (ActivityNotFoundException e) {
            answer(null);
        }
        return true;
    }

    void onFilesPicked(int resultCode, Intent data) {
        answer(resultCode == Activity.RESULT_OK && data != null ? pickedFiles(data) : null);
    }

    /** The page waits for exactly one answer. Null means "nothing chosen". */
    private void answer(Uri[] files) {
        ValueCallback<Uri[]> callback = waiting;
        waiting = null;
        if (callback != null) callback.onReceiveValue(files);
    }

    private Uri[] pickedFiles(Intent data) {
        List<Uri> files = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) addIfShared(files, clip.getItemAt(i).getUri());
        } else {
            addIfShared(files, data.getData());
        }
        return files.isEmpty() ? null : files.toArray(new Uri[0]);
    }

    /** Accepts only content another app shared. A file:// address could name our own private files. */
    private void addIfShared(List<Uri> files, Uri file) {
        if (file == null || !ContentResolver.SCHEME_CONTENT.equals(file.getScheme())) return;
        String authority = file.getAuthority();
        if (authority == null || authority.startsWith(activity.getPackageName())) return;
        files.add(file);
    }

    @Override
    public void onShowCustomView(View content, CustomViewCallback callback) {
        host.showFullScreen(content, callback);
    }

    @Override
    public void onHideCustomView() {
        host.hideFullScreen();
    }
}
