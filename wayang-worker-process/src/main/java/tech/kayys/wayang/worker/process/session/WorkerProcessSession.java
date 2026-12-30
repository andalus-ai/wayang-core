package tech.kayys.wayang.worker.process.session;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import tech.kayys.wayang.worker.process.diagnostics.BoundedDiagnosticBuffer;
import tech.kayys.wayang.worker.process.diagnostics.WorkerProcessErrorPump;
import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.launch.WorkerProcessLaunchException;
import tech.kayys.wayang.worker.process.launch.WorkerProcessLauncher;
import tech.kayys.wayang.worker.process.protocol.JsonLineFrameWriter;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputPump;

/**
 * Owns one supervised local worker process and all three standard streams.
 *
 * <p>This class provides transport ownership and bounded process cleanup only.
 * The caller remains responsible for the HELLO/READY handshake and for
 * validating logical protocol frames against the canonical schemas.</p>
 */
public final class WorkerProcessSession implements AutoCloseable {
    private final Process process;
    private final WorkerProcessConfiguration configuration;
    private final JsonLineFrameWriter input;
    private final WorkerProcessOutputPump stdout;
    private final WorkerProcessErrorPump stderr;
    private final BoundedDiagnosticBuffer diagnostics;
    private final WorkerProcessSessionLifecycle lifecycle = new WorkerProcessSessionLifecycle();
    private final WorkerProcessAdmissionGate admission = new WorkerProcessAdmissionGate();
    private final AtomicBoolean closing = new AtomicBoolean();
    private volatile tech.kayys.wayang.worker.process.protocol.WorkerProcessDescription workerDescription;

    private WorkerProcessSession(Process process, WorkerProcessConfiguration configuration) {
        this.process = process;
        this.configuration = configuration;
        this.input = new JsonLineFrameWriter(process.getOutputStream(), configuration.maxFrameBytes());
        this.diagnostics = new BoundedDiagnosticBuffer(configuration.maxStderrBytes());
        this.stdout = new WorkerProcessOutputPump(process.getInputStream(),
                configuration.maxFrameBytes(), 16, "wayang-worker-stdout-" + process.pid());
        this.stderr = new WorkerProcessErrorPump(process.getErrorStream(), diagnostics,
                "wayang-worker-stderr-" + process.pid());
    }

    /** Starts the configured executable and immediately begins draining both output pipes. */
    public static WorkerProcessSession start(WorkerProcessConfiguration configuration)
            throws WorkerProcessLaunchException {
        Objects.requireNonNull(configuration, "configuration");
        Process process = new WorkerProcessLauncher().launch(configuration);
        try {
            return new WorkerProcessSession(process, configuration);
        } catch (RuntimeException failure) {
            process.destroyForcibly();
            throw failure;
        }
    }

    /** Acquires the single-flight invocation lease unless draining has closed admission. */
    public void beginInvocation() {
        if (lifecycle.state() != WorkerProcessSessionState.READY) {
            throw new IllegalStateException("Worker session must be READY before invocation");
        }
        admission.enter();
        if (lifecycle.state() != WorkerProcessSessionState.READY) {
            admission.leave();
            throw new IllegalStateException("Worker session stopped accepting invocations");
        }
    }

    /** Releases the invocation lease and wakes a waiting drain coordinator. */
    public void endInvocation() {
        admission.leave();
    }

    /**
     * Atomically closes invocation admission, waits for the active invocation,
     * transitions to DRAINING, and sends the DRAIN frame.
     */
    public void beginDrain(Duration idleTimeout, String drainFrame)
            throws IOException, InterruptedException {
        Objects.requireNonNull(drainFrame, "drainFrame");
        if (!admission.closeAndAwaitIdle(idleTimeout)) {
            markUnhealthy();
            throw new IOException("Timed out waiting for the active invocation before draining");
        }
        synchronized (this) {
            if (lifecycle.state() != WorkerProcessSessionState.READY) {
                throw new IllegalStateException("Only a READY worker can begin draining");
            }
            if (!process.isAlive()) {
                markUnhealthy();
                throw new IOException("Worker process exited before drain");
            }
            lifecycle.transitionTo(WorkerProcessSessionState.DRAINING);
            try {
                input.writeFrame(drainFrame);
            } catch (IOException failure) {
                markUnhealthy();
                throw failure;
            }
        }
    }

    /** Returns the configured bound for graceful process shutdown. */
    public Duration drainTimeout() {
        return configuration.drainTimeout();
    }

    /** Sends one already-serialized JSON object frame to the worker. */
    public synchronized void sendFrame(String jsonObject) throws IOException {
        WorkerProcessSessionState current = lifecycle.state();
        if (current != WorkerProcessSessionState.STARTING && current != WorkerProcessSessionState.READY) {
            throw new IllegalStateException("Cannot send frames while worker session is " + current);
        }
        if (!process.isAlive()) {
            markUnhealthy();
            throw new IOException("Worker process is not running");
        }
        try {
            input.writeFrame(jsonObject);
        } catch (IOException failure) {
            markUnhealthy();
            throw failure;
        }
    }

    /** Returns the next stdout frame, EOF, or terminal framing failure. */
    public WorkerProcessOutputEvent nextOutputEvent(Duration timeout) throws InterruptedException {
        WorkerProcessOutputEvent event = stdout.nextEvent(timeout);
        WorkerProcessSessionState current = lifecycle.state();
        if (event != null && (event.kind() == WorkerProcessOutputEvent.Kind.EOF
                || event.kind() == WorkerProcessOutputEvent.Kind.FAILURE)
                && (current == WorkerProcessSessionState.STARTING || current == WorkerProcessSessionState.READY)) {
            markUnhealthy();
        }
        return event;
    }

    /** Marks the session READY after the caller has validated the HELLO/READY handshake. */
    public void markReady() {
        if (!process.isAlive()) {
            markUnhealthy();
            throw new IllegalStateException("Cannot mark an exited worker READY");
        }
        lifecycle.transitionTo(WorkerProcessSessionState.READY);
    }

    /** Stores the validated worker limits and description before admitting invocations. */
    public void markReady(tech.kayys.wayang.worker.process.protocol.WorkerProcessDescription description) {
        Objects.requireNonNull(description, "description");
        if (!process.isAlive()) {
            markUnhealthy();
            throw new IllegalStateException("Cannot mark an exited worker READY");
        }
        this.workerDescription = description;
        lifecycle.transitionTo(WorkerProcessSessionState.READY);
    }

    /** Returns the description accepted by the startup handshake. */
    public tech.kayys.wayang.worker.process.protocol.WorkerProcessDescription workerDescription() {
        tech.kayys.wayang.worker.process.protocol.WorkerProcessDescription description = workerDescription;
        if (description == null || lifecycle.state() != WorkerProcessSessionState.READY) {
            throw new IllegalStateException("Worker description is available only for a READY session");
        }
        return description;
    }

    /** Marks a non-terminal session unhealthy after protocol or process failure. */
    public void markUnhealthy() {
        WorkerProcessSessionState current = lifecycle.state();
        if (current == WorkerProcessSessionState.STARTING || current == WorkerProcessSessionState.READY
                || current == WorkerProcessSessionState.DRAINING) {
            lifecycle.transitionTo(WorkerProcessSessionState.UNHEALTHY);
        }
    }

    /** Waits for process exit; unexpected exit marks a live session unhealthy. */
    public boolean awaitExit(Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative");
        }
        boolean exited = process.waitFor(toNanos(timeout), TimeUnit.NANOSECONDS);
        if (exited) {
            WorkerProcessSessionState current = lifecycle.state();
            if (current == WorkerProcessSessionState.STARTING || current == WorkerProcessSessionState.READY) {
                markUnhealthy();
            }
        }
        return exited;
    }

    /** Startup deadline configured for this worker process. */
    public Duration startupTimeout() {
        return configuration.startupTimeout();
    }

    /** Invocation deadline configured for this worker process. */
    public Duration invocationTimeout() {
        return configuration.invocationTimeout();
    }

    /** Cooperative cancellation grace configured for this worker process. */
    public Duration cancellationGracePeriod() {
        return configuration.cancellationGracePeriod();
    }

    public WorkerProcessSessionState state() {
        return lifecycle.state();
    }

    public boolean isAlive() {
        return process.isAlive();
    }

    public long processId() {
        return process.pid();
    }

    /** Sensitive operator-only diagnostics; never forward this snapshot to workflow callers. */
    public byte[] diagnosticSnapshot() {
        return diagnostics.snapshot();
    }

    public long diagnosticBytesReceived() {
        return diagnostics.totalWritten();
    }

    /**
     * Closes stdin, waits for the configured drain interval, then terminates
     * and finally force-kills the process if it does not exit. All waits are bounded.
     */
    public void shutdown() throws IOException, InterruptedException {
        if (!closing.compareAndSet(false, true)) {
            return;
        }

        try {
            WorkerProcessSessionState beforeShutdown = lifecycle.state();
            if (beforeShutdown == WorkerProcessSessionState.READY
                    && !admission.closeAndAwaitIdle(configuration.drainTimeout())) {
                markUnhealthy();
            } else if (beforeShutdown != WorkerProcessSessionState.READY) {
                admission.closeAndAwaitIdle(Duration.ZERO);
            }
            shutdownOwnedProcess();
        } catch (InterruptedException interrupted) {
            closing.set(false);
            throw interrupted;
        }
    }

    private void shutdownOwnedProcess() throws IOException, InterruptedException {
        WorkerProcessSessionState current = lifecycle.state();
        if (current == WorkerProcessSessionState.STARTING || current == WorkerProcessSessionState.READY) {
            lifecycle.transitionTo(WorkerProcessSessionState.DRAINING);
        }

        IOException cleanupFailure = null;
        try {
            process.getOutputStream().close();
        } catch (IOException failure) {
            cleanupFailure = failure;
        }

        boolean exited = process.waitFor(toNanos(configuration.drainTimeout()), TimeUnit.NANOSECONDS);
        if (!exited) {
            process.destroy();
            exited = process.waitFor(toNanos(configuration.terminationTimeout()), TimeUnit.NANOSECONDS);
        }
        if (!exited) {
            process.destroyForcibly();
            exited = process.waitFor(toNanos(configuration.terminationTimeout()), TimeUnit.NANOSECONDS);
        }

        if (!exited) {
            markUnhealthy();
            closing.set(false);
            throw new IOException("Worker process did not exit after bounded graceful and forced termination");
        }

        stdout.await(configuration.terminationTimeout());
        stderr.await(configuration.terminationTimeout());
        try {
            stdout.close(configuration.terminationTimeout());
        } catch (IOException failure) {
            cleanupFailure = combine(cleanupFailure, failure);
        }
        try {
            stderr.close(configuration.terminationTimeout());
        } catch (IOException failure) {
            cleanupFailure = combine(cleanupFailure, failure);
        }

        current = lifecycle.state();
        if (current != WorkerProcessSessionState.STOPPED) {
            lifecycle.transitionTo(WorkerProcessSessionState.STOPPED);
        }
        if (cleanupFailure != null) {
            throw cleanupFailure;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            shutdown();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while shutting down worker process", interrupted);
        }
    }

    private static IOException combine(IOException existing, IOException next) {
        if (existing == null) {
            return next;
        }
        existing.addSuppressed(next);
        return existing;
    }

    private static long toNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
