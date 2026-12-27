package org.skin4242.following;

/** Allows a few attempts in a time window, so an automatic action can never loop. */
final class AttemptLimit {

    private final long[] recent;
    private final long windowMillis;
    private int next;

    AttemptLimit(int attempts, long windowMillis) {
        this.recent = new long[attempts];
        this.windowMillis = windowMillis;
        reset();
    }

    boolean tryAcquire(long nowMillis) {
        long oldest = recent[next];
        if (oldest != Long.MIN_VALUE && nowMillis - oldest < windowMillis) return false;
        recent[next] = nowMillis;
        next = (next + 1) % recent.length;
        return true;
    }

    void reset() {
        java.util.Arrays.fill(recent, Long.MIN_VALUE);
        next = 0;
    }
}
