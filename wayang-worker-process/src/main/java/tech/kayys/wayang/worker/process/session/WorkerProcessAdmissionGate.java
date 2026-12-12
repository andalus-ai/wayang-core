package tech.kayys.wayang.worker.process.session;

import java.time.Duration;
import java.util.Objects;

/**
 * Coordinates invocation admission with worker draining.
 *
 * <p>It deliberately tracks only the single-flight lease supported by the
 * current process transport; it is not a general-purpose concurrency pool.</p>
 */
public final class WorkerProcessAdmissionGate {
    private boolean accepting = true;
    private int activeInvocations;

    public synchronized void enter() {
        if (!accepting) {
            throw new IllegalStateException("Worker is no longer accepting invocations");
        }
        if (activeInvocations != 0) {
            throw new IllegalStateException("Worker already has an in-flight invocation");
        }
        activeInvocations = 1;
    }

    public synchronized void leave() {
        if (activeInvocations <= 0) {
            throw new IllegalStateException("No worker invocation lease is active");
        }
        activeInvocations--;
        if (activeInvocations == 0) {
            notifyAll();
        }
    }

    /** Closes admission and waits a bounded time for the current invocation to finish. */
    public synchronized boolean closeAndAwaitIdle(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        accepting = false;
        long budget = toNanos(timeout);
        long started = System.nanoTime();
        while (activeInvocations != 0) {
            long elapsed = System.nanoTime() - started;
            long remaining = budget - elapsed;
            if (remaining <= 0) {
                return false;
            }
            long millis = remaining / 1_000_000L;
            int nanos = (int) (remaining % 1_000_000L);
            wait(millis, nanos);
        }
        return true;
    }

    public synchronized int activeInvocations() {
        return activeInvocations;
    }

    public synchronized boolean accepting() {
        return accepting;
    }

    private static long toNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
