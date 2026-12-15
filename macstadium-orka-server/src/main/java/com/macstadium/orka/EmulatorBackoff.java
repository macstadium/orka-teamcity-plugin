package com.macstadium.orka;

import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Tracks consecutive emulator failures and how long to wait before the next instance is started. The wait doubles
 * with each failure, from one minute up to thirty, and a success clears it. Without it TeamCity, which asks for a
 * new instance whenever a queued build needs one, would deploy and delete a VM on every pass.
 */
public class EmulatorBackoff {
    private static final long INITIAL_DELAY_MINUTES = 1;
    private static final long MAX_DELAY_MINUTES = 30;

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
    public synchronized void recordFailure(long attemptStartedAt, String message) {
        this.lastFailure = message;
        if (this.failures > 0 && attemptStartedAt <= this.lastFailureAt) {
            return;
        }

        long now = this.clock.getAsLong();
        long delayMinutes = MAX_DELAY_MINUTES;
        // 1 << 5 is already past the cap, so larger shifts are never computed.
        if (this.failures < 5) {
            delayMinutes = Math.min(INITIAL_DELAY_MINUTES << this.failures, MAX_DELAY_MINUTES);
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
