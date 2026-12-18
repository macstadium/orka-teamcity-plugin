package com.macstadium.orka;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.concurrent.TimeUnit;

import org.testng.annotations.Test;

@Test
public class EmulatorBackoffTest {
    private static final long MINUTE = TimeUnit.MINUTES.toMillis(1);

    public void when_permanent_failures_repeat_should_double_the_wait_up_to_thirty_minutes() {
        assertWaits(true, 1, 2, 4, 8, 16, 30, 30);
    }

    public void when_transient_failures_repeat_should_double_the_wait_up_to_five_minutes() {
        assertWaits(false, 1, 2, 4, 5, 5, 5, 5);
    }

    public void when_a_transient_failure_follows_permanent_ones_should_use_the_shorter_cap() {
        long[] now = { 1000 };
        EmulatorBackoff backoff = new EmulatorBackoff(() -> now[0]);
        for (int i = 0; i < 6; i++) {
            backoff.recordFailure(now[0], "unknown config", true);
            now[0] += 30 * MINUTE;
        }

        backoff.recordFailure(now[0], "timed out", false);
        now[0] += 5 * MINUTE;

        assertFalse(backoff.isBackingOff());
    }

    private static void assertWaits(boolean permanent, long... expectedMinutes) {
        long[] now = { 1000 };
        EmulatorBackoff backoff = new EmulatorBackoff(() -> now[0]);
        assertFalse(backoff.isBackingOff());

        for (long minutes : expectedMinutes) {
            backoff.recordFailure(now[0], "failed", permanent);
            now[0] += minutes * MINUTE - 1;
            assertTrue(backoff.isBackingOff());
            now[0] += 1;
            assertFalse(backoff.isBackingOff());
        }
        assertEquals("failed", backoff.getLastFailure());
    }

    public void when_attempt_started_before_last_failure_should_not_lengthen_the_wait() {
        long[] now = { 1000 };
        EmulatorBackoff backoff = new EmulatorBackoff(() -> now[0]);

        backoff.recordFailure(500, "first", false);
        backoff.recordFailure(600, "second", false);
        now[0] += MINUTE;

        assertFalse(backoff.isBackingOff());
        assertEquals("second", backoff.getLastFailure());
    }

    public void when_success_is_recorded_should_clear_the_wait() {
        long[] now = { 1000 };
        EmulatorBackoff backoff = new EmulatorBackoff(() -> now[0]);
        backoff.recordFailure(now[0], "failed", false);

        backoff.recordSuccess();

        assertFalse(backoff.isBackingOff());
        assertNull(backoff.getLastFailure());
    }
}
