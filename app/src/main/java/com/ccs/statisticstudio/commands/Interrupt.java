package com.ccs.statisticstudio.commands;

/**
 * Cooperative cancellation for a running command.
 *
 * <p>A thread cannot be stopped safely from outside — killing one mid-computation would
 * leave the dataset half-written — so the running command is asked to stop and checks at
 * points where abandoning the work is harmless: between statements of a script, between
 * groups of a {@code by:} prefix, and every few thousand observations of a row loop.
 *
 * <p>The consequence is worth stating plainly: a single long matrix operation inside one
 * estimator is not interruptible. What the user can always stop is a loop, a do-file, or
 * a pass over a large dataset, which is where the waiting actually happens.
 */
public final class Interrupt {

    /** How often a row loop checks; often enough to feel immediate, rare enough to be free. */
    public static final int ROW_CHECK_INTERVAL = 4096;

    private volatile boolean requested;

    /** Asks the running command to stop. Safe to call from any thread. */
    public void request() {
        requested = true;
    }

    /** Clears the request, before starting the next command. */
    public void clear() {
        requested = false;
    }

    public boolean isRequested() {
        return requested;
    }

    /** Throws {@link Cancelled} when a stop has been asked for. */
    public void check() {
        if (requested) {
            throw new Cancelled();
        }
    }

    /**
     * Checks only on interval boundaries, for use inside a per-observation loop where
     * reading a volatile field on every row would show up in the profile.
     */
    public void checkEvery(int index) {
        if ((index & (ROW_CHECK_INTERVAL - 1)) == 0) {
            check();
        }
    }

    /** Raised when the user stopped the command; carries Stata's break return code. */
    public static class Cancelled extends RuntimeException {
        public Cancelled() {
            super("command interrupted\nr(1);");
        }
    }
}
