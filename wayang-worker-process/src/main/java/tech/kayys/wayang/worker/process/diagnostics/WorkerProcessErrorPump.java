package tech.kayys.wayang.worker.process.diagnostics;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;

/** Continuously drains worker stderr into a fixed-capacity diagnostic ring. */
public final class WorkerProcessErrorPump implements AutoCloseable {
    private final InputStream input;
    private final BoundedDiagnosticBuffer diagnostics;
    private final Thread thread;
    private volatile IOException failure;
    private volatile boolean closed;

    public WorkerProcessErrorPump(InputStream input, BoundedDiagnosticBuffer diagnostics, String threadName) {
        this.input = Objects.requireNonNull(input, "input");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.thread = new Thread(this::pump, Objects.requireNonNull(threadName, "threadName"));
        this.thread.setDaemon(true);
        this.thread.start();
    }

    private void pump() {
        byte[] buffer = new byte[8192];
        try {
            int count;
            while (!closed && (count = input.read(buffer)) != -1) {
                diagnostics.write(buffer, 0, count);
            }
        } catch (IOException readFailure) {
            if (!closed) {
                failure = readFailure;
            }
        }
    }

    public boolean await(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        thread.join(Math.max(1L, timeout.toMillis()));
        return !thread.isAlive();
    }

    public IOException failure() {
        return failure;
    }

    public boolean isAlive() {
        return thread.isAlive();
    }

    public void close(Duration joinTimeout) throws IOException, InterruptedException {
        Objects.requireNonNull(joinTimeout, "joinTimeout");
        if (joinTimeout.isNegative()) {
            throw new IllegalArgumentException("joinTimeout must not be negative");
        }
        closed = true;
        IOException closeFailure = null;
        try {
            input.close();
        } catch (IOException problem) {
            closeFailure = problem;
        }
        thread.interrupt();
        thread.join(Math.max(1L, joinTimeout.toMillis()));
        if (thread.isAlive()) {
            throw new IOException("Worker stderr pump did not stop within the close timeout");
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            close(Duration.ofSeconds(1));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while closing worker stderr pump", interrupted);
        }
    }
}
