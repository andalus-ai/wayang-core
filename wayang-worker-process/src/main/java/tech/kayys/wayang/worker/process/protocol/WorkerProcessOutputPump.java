package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;

/** Drains stdout into a bounded queue of ordered frame and terminal events. */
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
        long nanos;
        try {
            nanos = timeout.toNanos();
        } catch (ArithmeticException overflow) {
            nanos = Long.MAX_VALUE;
        }
        return events.poll(nanos, TimeUnit.NANOSECONDS);
    }

    public boolean await(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        thread.join(Math.max(1L, timeout.toMillis()));
        return !thread.isAlive();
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
