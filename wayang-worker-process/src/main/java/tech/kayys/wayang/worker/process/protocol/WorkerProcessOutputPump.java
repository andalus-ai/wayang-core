package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Continuously drains worker stdout and publishes bounded, ordered frame events.
 *
 * <p>The queue applies bounded backpressure. A framing error is terminal: the
 * pump emits FAILURE and never scans for a later frame.</p>
 */
public final class WorkerProcessOutputPump implements AutoCloseable {
    private final InputStream input;
    private final JsonLineFrameReader reader;
    private final BlockingQueue<WorkerProcessOutputEvent> events;
    private final Thread thread;
    private volatile boolean closed;

    public WorkerProcessOutputPump(InputStream input, int maxFrameBytes, int queueCapacity, String threadName) {
        this.input = Objects.requireNonNull(input, "input");
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be positive");
        }
        this.reader = new JsonLineFrameReader(input, maxFrameBytes);
        this.events = new ArrayBlockingQueue<>(queueCapacity);
        this.thread = new Thread(this::pump, Objects.requireNonNull(threadName, "threadName"));
        this.thread.setDaemon(true);
        this.thread.start();
    }

    private void pump() {
        try {
            while (!closed) {
                String frame = reader.readFrame();
                if (frame == null) {
                    publish(WorkerProcessOutputEvent.eof());
                    return;
                }
                publish(WorkerProcessOutputEvent.frame(frame));
            }
        } catch (IOException failure) {
            if (!closed) {
                publish(WorkerProcessOutputEvent.failure(failure));
            }
        }
    }

    private void publish(WorkerProcessOutputEvent event) {
        try {
            events.put(event);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** Returns the next event, or null when the timeout expires. */
    public WorkerProcessOutputEvent nextEvent(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        long nanos;\n        try {\n            nanos = timeout.toNanos();\n        } catch (ArithmeticException overflow) {\n            nanos = Long.MAX_VALUE;\n        }\n        return events.poll(nanos, TimeUnit.NANOSECONDS);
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
        events.clear();
        IOException closeFailure = null;
        try {
            input.close();
        } catch (IOException failure) {
            closeFailure = failure;
        }
        thread.interrupt();
        thread.join(Math.max(1L, joinTimeout.toMillis()));
        if (thread.isAlive()) {
            throw new IOException("Worker stdout pump did not stop within the close timeout");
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
            throw new IOException("Interrupted while closing worker stdout pump", interrupted);
        }
    }
}
