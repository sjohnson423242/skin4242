package org.skin4242.following;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AttemptLimitTest {

    @Test
    public void stopsAfterTheLimitAndRecovers() {
        AttemptLimit limit = new AttemptLimit(3, 10_000);
        assertTrue(limit.tryAcquire(0));
        assertTrue(limit.tryAcquire(100));
        assertTrue(limit.tryAcquire(200));
        assertFalse(limit.tryAcquire(300));
        assertFalse(limit.tryAcquire(9_999));
        assertTrue(limit.tryAcquire(10_000));
        assertFalse(limit.tryAcquire(10_001));
    }

    @Test
    public void resetAllowsAttemptsAgain() {
        AttemptLimit limit = new AttemptLimit(1, 10_000);
        assertTrue(limit.tryAcquire(5));
        assertFalse(limit.tryAcquire(6));
        limit.reset();
        assertTrue(limit.tryAcquire(7));
    }
}
