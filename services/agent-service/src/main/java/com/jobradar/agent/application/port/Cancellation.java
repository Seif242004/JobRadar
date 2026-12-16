package com.jobradar.agent.application.port;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A cancellation signal for one run. Long blocking work (a model stream, a tool's HTTP call) registers a
 * callback that unblocks it, typically by closing the response stream; cheap loops just poll
 * {@link #cancelled()}. Callbacks registered after cancellation run at once.
 */
public final class Cancellation {

    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final List<Runnable> callbacks = new CopyOnWriteArrayList<>();

    public static Cancellation none() {
        return new Cancellation();
    }

    public boolean cancelled() {
        return cancelled.get();
    }

    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            callbacks.forEach(Cancellation::runQuietly);
        }
    }

    /** Registers {@code callback}; returns a handle that unregisters it when the work is done. */
    public Registration onCancel(Runnable callback) {
        callbacks.add(callback);
        if (cancelled.get() && callbacks.remove(callback)) {
            runQuietly(callback);
        }
        return () -> callbacks.remove(callback);
    }

    public void throwIfCancelled() {
        if (cancelled()) {
            throw new RunCancelledException();
        }
    }

    private static void runQuietly(Runnable callback) {
        try {
            callback.run();
        } catch (RuntimeException ignored) {
            // A failing closer must not stop the others.
        }
    }

    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        @Override
        void close();
    }
}
