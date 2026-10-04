package com.ccs.statisticstudio.ui;

import android.os.Handler;
import android.os.Looper;

import com.ccs.statisticstudio.commands.CommandDispatcher;
import com.ccs.statisticstudio.commands.ExecutionContext;
import com.ccs.statisticstudio.commands.Interrupt;
import com.ccs.statisticstudio.commands.ScriptRunner;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs commands off the main thread.
 *
 * <p>Everything used to execute inline from the input field. That is fine for the seventy
 * five rows of the bundled example and not fine for anything real: importing a few hundred
 * thousand observations, bootstrapping, or fitting a model on a large sample would block
 * the interface past the five seconds at which Android declares the app unresponsive.
 *
 * <p>One command runs at a time. Queueing them would let a script started by accident
 * stack up behind the one being watched, and there is no useful concurrency to win here —
 * every command reads and writes the same dataset.
 */
public class CommandRunner {

    /** How the runner reports progress; all callbacks arrive on the main thread. */
    public interface Callbacks {
        /** A command has begun. Used to show the busy state and offer a stop. */
        void onCommandStarted(String command);

        /**
         * The command has finished.
         *
         * @param interrupted true when it stopped because the user asked it to
         */
        void onCommandFinished(String command, boolean interrupted);
    }

    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread t = new Thread(runnable, "stata-command");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);

    private final ExecutionContext context;
    private final Callbacks callbacks;

    public CommandRunner(ExecutionContext context, Callbacks callbacks) {
        this.context = context;
        this.callbacks = callbacks;
    }

    public boolean isBusy() {
        return busy.get();
    }

    /**
     * Runs one command line.
     *
     * @return false when another command is still running, so the caller can say so
     */
    public boolean submit(String commandLine) {
        return start(commandLine, () -> CommandDispatcher.execute(commandLine, context));
    }

    /**
     * Runs a whole do-file.
     *
     * <p>Through {@link ScriptRunner} rather than line by line, so that loops and
     * {@code program} bodies survive — splitting a script on newlines and dispatching each
     * line separately breaks every multi-line construct in it.
     */
    public boolean submitScript(String script, String label) {
        return start(label, () -> ScriptRunner.run(script, context));
    }

    private boolean start(String label, Runnable work) {
        if (!busy.compareAndSet(false, true)) {
            return false;
        }
        context.getInterrupt().clear();
        callbacks.onCommandStarted(label);

        executor.execute(() -> {
            boolean interrupted = false;
            try {
                work.run();
            } catch (Interrupt.Cancelled cancelled) {
                interrupted = true;
                context.error(cancelled.getMessage());
            } catch (Throwable t) {
                // A crash in a command must not take the process down; the console is
                // where the user finds out what happened.
                context.error(t.getMessage() != null ? t.getMessage() : t.toString());
            } finally {
                busy.set(false);
                final boolean wasInterrupted = interrupted;
                main.post(() -> callbacks.onCommandFinished(label, wasInterrupted));
            }
        });
        return true;
    }

    /** Asks the running command to stop at its next safe point. */
    public void interrupt() {
        context.getInterrupt().request();
    }

    /** Releases the worker thread; call from the activity's teardown. */
    public void shutdown() {
        executor.shutdownNow();
    }
}
