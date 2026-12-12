package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent.Kind;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;

/** Performs the bounded HELLO/READY handshake and verifies the selected worker binding. */
public final class WorkerProcessHandshake {
    private final WorkerProcessProtocolCodec codec;

    public WorkerProcessHandshake() throws WorkerProcessProtocolException {
        this(new WorkerProcessProtocolCodec());
    }

    public WorkerProcessHandshake(WorkerProcessProtocolCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    /**
     * Completes startup or marks the process unhealthy and reaps it before returning failure.
     * The expected implementation is supplied by the host's already-resolved component binding.
     */
    public WorkerProcessDescription perform(WorkerProcessSession session, WorkerProcessExpectation expected)
            throws IOException, InterruptedException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(expected, "expected");
        long deadline = System.nanoTime() + toNanos(session.startupTimeout());
        try {
            session.sendFrame(codec.encodeHello(expected.hostId()));
            Duration remaining = remaining(deadline);
            WorkerProcessOutputEvent event = session.nextOutputEvent(remaining);
            if (event == null) {
                throw new WorkerProcessProtocolException("Worker did not become READY before startup deadline");
            }
            if (event.kind() == Kind.EOF) {
                throw new WorkerProcessProtocolException("Worker exited before completing startup handshake");
            }
            if (event.kind() == Kind.FAILURE) {
                throw new WorkerProcessProtocolException("Worker stdout framing failed during startup");
            }
            WorkerProcessDescription description = codec.decodeReady(event.frame());
            verify(description, expected);
            if (System.nanoTime() >= deadline) {
                throw new WorkerProcessProtocolException("Worker startup deadline expired during handshake");
            }
            session.markReady();
            return description;
        } catch (IOException | RuntimeException failure) {
            session.markUnhealthy();
            try {
                session.shutdown();
            } catch (IOException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                failure.addSuppressed(interrupted);
            }
            if (failure instanceof WorkerProcessProtocolException protocolFailure) {
                throw protocolFailure;
            }
            throw new WorkerProcessProtocolException("Worker startup handshake failed", failure);
        }
    }

    private static void verify(WorkerProcessDescription description, WorkerProcessExpectation expected)
            throws WorkerProcessProtocolException {
        if (!description.workerId().equals(expected.workerId())) {
            throw new WorkerProcessProtocolException("Worker identity does not match configured worker");
        }
        if (!description.protocolVersions().contains("1.0")) {
            throw new WorkerProcessProtocolException("Worker does not support protocol 1.0");
        }
        boolean implementationFound = description.capabilities().stream().anyMatch(capability ->
                capability.capabilityId().equals(expected.capabilityId())
                        && capability.versions().contains(expected.capabilityVersion())
                        && capability.implementationId().equals(expected.implementationId()));
        if (!implementationFound) {
            throw new WorkerProcessProtocolException("Worker does not advertise the exact selected implementation");
        }
        for (String feature : expected.requiredFeatures()) {
            if (!description.features().contains(feature)) {
                throw new WorkerProcessProtocolException("Worker is missing a required protocol feature");
            }
        }
    }

    private static Duration remaining(long deadline) throws WorkerProcessProtocolException {
        long nanos = deadline - System.nanoTime();
        if (nanos <= 0) {
            throw new WorkerProcessProtocolException("Worker startup deadline expired");
        }
        return Duration.ofNanos(nanos);
    }

    private static long toNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }
}
