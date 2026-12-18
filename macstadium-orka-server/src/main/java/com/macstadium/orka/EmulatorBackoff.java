package com.macstadium.orka;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Tracks consecutive emulator failures and how long to wait before the next instance is started. The wait doubles
 * with each failure from one minute, and a success clears it. Without it TeamCity, which asks for a new instance
 * whenever a queued build needs one, would deploy and delete a VM on every pass.
 *
 * <p>How far the wait grows depends on the last failure. One that can pass by itself, such as a timeout or a full
 * node, is capped at five minutes, so builds do not wait long after capacity is back. One that needs someone to
 * change something, such as an unknown emulator config, is capped at thirty.
 */
public class EmulatorBackoff {
    private static final long INITIAL_DELAY_MINUTES = 1;
    static final long MAX_TRANSIENT_DELAY_MINUTES = 5;
    static final long MAX_PERMANENT_DELAY_MINUTES = 30;

    private final LongSupplier clock;

    private int failures;
    private long lastFailureAt;
    private long nextAttemptAt;
    private String lastFailure;

    public EmulatorBackoff() {
        this(System::currentTimeMillis);
    }

    public EmulatorBackoff(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * Records a failed attempt. Attempts that started before the last recorded failure belong to the same batch
     * and do not lengthen the wait again.
     */
    public synchronized void recordFailure(long attemptStartedAt, String message, boolean permanent) {
        this.lastFailure = message;
        if (this.failures > 0 && attemptStartedAt <= this.lastFailureAt) {
            return;
        }

        long now = this.clock.getAsLong();
        long cap = permanent ? MAX_PERMANENT_DELAY_MINUTES : MAX_TRANSIENT_DELAY_MINUTES;
        long delayMinutes = cap;
        // 1 << 5 is already past both caps, so larger shifts are never computed.
        if (this.failures < 5) {
            delayMinutes = Math.min(INITIAL_DELAY_MINUTES << this.failures, cap);
        }
        this.failures++;
        this.lastFailureAt = now;
        this.nextAttemptAt = now + TimeUnit.MINUTES.toMillis(delayMinutes);
    }

    public synchronized void recordSuccess() {
        this.failures = 0;
        this.lastFailureAt = 0;
        this.nextAttemptAt = 0;
        this.lastFailure = null;
    }

    public synchronized boolean isBackingOff() {
        return this.failures > 0 && this.clock.getAsLong() < this.nextAttemptAt;
    }

    public synchronized String getLastFailure() {
        return this.lastFailure;
    }
}
