package com.ccs.statisticstudio;

import androidx.test.platform.app.InstrumentationRegistry;

/**
 * Waits for a condition instead of sleeping for a guessed interval.
 *
 * <p>Commands run on a background thread and their output reaches the console through a
 * queue that drains on a delay, so Espresso's own idea of idleness — the main looper being
 * empty — says nothing about whether a result has arrived. A fixed sleep would either be
 * slower than it needs to be or fail on a loaded device.
 */
final class Await {

    private static final long TIMEOUT_MS = 15_000;
    private static final long POLL_MS = 50;

    interface Condition {
        boolean isMet();
    }

    private Await() {}

    static void until(String description, Condition condition) {
        until(description, TIMEOUT_MS, condition);
    }

    static void until(String description, long timeoutMs, Condition condition) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            if (condition.isMet()) {
                return;
            }
            try {
                Thread.sleep(POLL_MS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted while waiting for " + description);
            }
        }
        throw new AssertionError("timed out after " + timeoutMs + " ms waiting for " + description);
    }
}
