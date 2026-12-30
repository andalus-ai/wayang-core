package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import tech.kayys.wayang.worker.process.session.WorkerProcessSession;

/**
 * Caller-visible handle for one in-flight invocation. Cancellation is cooperative:
 * a validated CANCELLED result confirms cancellation; forced termination is unknown.
 */
public final class WorkerProcessInvocationHandle {
    @FunctionalInterface
    interface InvocationTask {
        WorkerProcessInvocationResult run() throws Exception;
    }

    private final WorkerProcessSession session;
    private final WorkerProcessProtocolCodec codec;
    private final String invocationId;
    private final String cancellationToken;
    private final CompletableFuture<WorkerProcessInvocationResult> completion = new CompletableFuture<>();
    private final AtomicBoolean cancellationRequested = new AtomicBoolean();

    WorkerProcessInvocationHandle(WorkerProcessSession session, WorkerProcessProtocolCodec codec,
            String invocationId, String cancellationToken, InvocationTask task) {
        this.session = Objects.requireNonNull(session, "session");
        this.codec = Objects.requireNonNull(codec, "codec");
        this.invocationId = Objects.requireNonNull(invocationId, "invocationId");
        this.cancellationToken = Objects.requireNonNull(cancellationToken, "cancellationToken");
        Thread runner = new Thread(() -> {
            try {
                completion.complete(task.run());
            } catch (Throwable failure) {
                completion.completeExceptionally(failure);
            } finally {
                session.endInvocation();
            }
        }, "wayang-worker-invocation-" + invocationId);
        runner.setDaemon(true);
        runner.start();
    }

    public String invocationId() {
        return invocationId;
    }

    public boolean isDone() {
        return completion.isDone();
    }

    public WorkerProcessInvocationResult await() throws InterruptedException, ExecutionException {
        return completion.get();
    }

    public WorkerProcessInvocationResult await(Duration timeout)
            throws InterruptedException, ExecutionException, TimeoutException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        return completion.get(toNanos(timeout), TimeUnit.NANOSECONDS);
    }

    /** Uses the worker-process configuration's cancellation grace period. */
    public WorkerProcessCancellationResult cancel() throws IOException, InterruptedException {
        return cancel(session.cancellationGracePeriod());
    }

    /**
     * Requests cooperative cancellation and waits no longer than grace for a terminal result.
     * A timeout causes bounded worker termination and returns OUTCOME_UNKNOWN; it never retries.
     */
    public WorkerProcessCancellationResult cancel(Duration grace) throws IOException, InterruptedException {
        Objects.requireNonNull(grace, "grace");
        if (grace.isNegative() || grace.isZero()) {
            throw new IllegalArgumentException("grace must be positive");
        }
        if (completion.isDone()) {
            return classifyCompleted();
        }
        if (!cancellationRequested.compareAndSet(false, true)) {
            return awaitCancellationOutcome(grace);
        }
        try {
            session.sendFrame(codec.encodeCancel(invocationId, cancellationToken));
        } catch (IOException | RuntimeException sendFailure) {
            terminateUnknown(sendFailure);
            return WorkerProcessCancellationResult.OUTCOME_UNKNOWN;
        }
        return awaitCancellationOutcome(grace);
    }

    private WorkerProcessCancellationResult awaitCancellationOutcome(Duration grace)
            throws IOException, InterruptedException {
        try {
            WorkerProcessInvocationResult result = completion.get(toNanos(grace), TimeUnit.NANOSECONDS);
            return "CANCELLED".equals(result.errorCode())
                    ? WorkerProcessCancellationResult.CONFIRMED
                    : WorkerProcessCancellationResult.NOT_CANCELLED;
        } catch (TimeoutException timeout) {
            terminateUnknown(timeout);
            return WorkerProcessCancellationResult.OUTCOME_UNKNOWN;
        } catch (ExecutionException failure) {
            return WorkerProcessCancellationResult.OUTCOME_UNKNOWN;
        }
    }

    private WorkerProcessCancellationResult classifyCompleted() {
        try {
            WorkerProcessInvocationResult result = completion.getNow(null);
            return result != null && "CANCELLED".equals(result.errorCode())
                    ? WorkerProcessCancellationResult.CONFIRMED
                    : WorkerProcessCancellationResult.NOT_CANCELLED;
        } catch (RuntimeException failure) {
            return WorkerProcessCancellationResult.OUTCOME_UNKNOWN;
        }
    }

    private void terminateUnknown(Throwable cause) throws InterruptedException {
        session.markUnhealthy();
        try {
            session.shutdown();
        } catch (IOException cleanupFailure) {
            cause.addSuppressed(cleanupFailure);
        } catch (InterruptedException interrupted) {
            cause.addSuppressed(interrupted);
            Thread.currentThread().interrupt();
            throw interrupted;
        }
    }

    private static long toNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
