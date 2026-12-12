package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent.Kind;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;

/**
 * Coordinates the protocol-level DRAIN/DRAINED exchange independently of
 * process ownership. The session remains responsible for bounded cleanup.
 */
public final class WorkerProcessDrainCoordinator {
    private final WorkerProcessProtocolCodec codec;

    public WorkerProcessDrainCoordinator() throws WorkerProcessProtocolException {
        this(new WorkerProcessProtocolCodec());
    }

    public WorkerProcessDrainCoordinator(WorkerProcessProtocolCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    /**
     * Stops admission, waits for any active invocation, requests drain, and
     * validates DRAINED before asking the session to close and reap the process.
     *
     * <p>A missing or invalid acknowledgement is not treated as graceful drain.
     * The process is still subjected to the session's bounded termination path.</p>
     */
    public WorkerProcessDrainResult drain(WorkerProcessSession session, Duration timeout)
            throws InterruptedException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("timeout must be positive");
        }

        try {
            session.beginDrain(timeout, codec.encodeDrain());
            WorkerProcessOutputEvent event = session.nextOutputEvent(timeout);
            if (event == null) {
                return terminateUnacknowledged(session, "Timed out waiting for DRAINED acknowledgement");
            }
            if (event.kind() == Kind.EOF) {
                return terminateUnacknowledged(session, "Worker exited before DRAINED acknowledgement");
            }
            if (event.kind() == Kind.FAILURE) {
                return terminateUnacknowledged(session, "Worker output failed before DRAINED acknowledgement");
            }
            codec.decodeDrained(event.frame());
            session.shutdown();
            return new WorkerProcessDrainResult(true, "Worker acknowledged DRAINED and exited cleanly");
        } catch (InterruptedException interrupted) {
            session.markUnhealthy();
            try {
                session.shutdown();
            } catch (IOException | InterruptedException cleanupFailure) {
                interrupted.addSuppressed(cleanupFailure);
            }
            Thread.currentThread().interrupt();
            throw interrupted;
        } catch (IOException | RuntimeException failure) {
            return terminateUnacknowledged(session, safeMessage(failure));
        }
    }

    private static WorkerProcessDrainResult terminateUnacknowledged(WorkerProcessSession session, String reason)
            throws InterruptedException {
        session.markUnhealthy();
        try {
            session.shutdown();
            return new WorkerProcessDrainResult(false, reason + "; worker was terminated using bounded cleanup");
        } catch (IOException cleanupFailure) {
            return new WorkerProcessDrainResult(false,
                    reason + "; bounded cleanup reported: " + safeMessage(cleanupFailure));
        }
    }

    private static String safeMessage(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }
}
