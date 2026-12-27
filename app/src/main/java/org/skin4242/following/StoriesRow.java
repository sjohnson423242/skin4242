package org.skin4242.following;

/** What the stories page says about its row, parsed strictly because a web page wrote it. */
final class StoriesRow {

    static final StoriesRow NONE = new StoriesRow(false, 0, 0);
    static final StoriesRow DIALOG = new StoriesRow(true, 0, 0);

    private static final int MIN_HEIGHT = 48;
    private static final int MAX_HEIGHT = 170;
    private static final int MAX_TOP = 400;

    final boolean dialogOpen;
    /** Distance from the top of the page, in CSS pixels. */
    final int top;
    /** Height in CSS pixels, or 0 when there is no row. */
    final int height;

    private StoriesRow(boolean dialogOpen, int top, int height) {
        this.dialogOpen = dialogOpen;
        this.top = top;
        this.height = height;
    }

    boolean isPresent() {
        return height > 0;
    }

    static StoriesRow parse(String value) {
        if ("dialog".equals(value)) return DIALOG;
        if (value == null || !value.matches("\\d{1,3},\\d{1,3}")) return NONE;
        int comma = value.indexOf(',');
        int top = Integer.parseInt(value.substring(0, comma));
        int height = Integer.parseInt(value.substring(comma + 1));
        if (top > MAX_TOP || height < MIN_HEIGHT || height > MAX_HEIGHT) return NONE;
        return new StoriesRow(false, top, height);
    }
}
