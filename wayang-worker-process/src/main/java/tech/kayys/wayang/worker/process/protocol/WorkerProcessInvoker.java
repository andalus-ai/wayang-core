package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeParseException;
import java.util.Objects;

import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent.Kind;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;

/** Executes one schema-validated invocation at a time on a READY worker session. */
public final class WorkerProcessInvoker {
    private final WorkerProcessProtocolCodec codec;

    public WorkerProcessInvoker() throws WorkerProcessProtocolException {
        this(new WorkerProcessProtocolCodec());
    }

    public WorkerProcessInvoker(WorkerProcessProtocolCodec codec) {
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    /**
     * Dispatches INVOKE before returning the caller-visible handle. This ordering
     * guarantees a subsequent CANCEL frame cannot overtake its invocation.
     */
    public WorkerProcessInvocationHandle start(WorkerProcessSession session,
            WorkerProcessExpectation expected, String requestJson) throws IOException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(expected, "expected");
        EncodedInvocation invocation = codec.encodeInvocation(requestJson);
        verifyBinding(invocation, expected);
        WorkerProcessDescription worker = session.workerDescription();
        WorkerProcessCapability selected = worker.capabilities().stream()
                .filter(capability -> capability.capabilityId().equals(expected.capabilityId())
                        && capability.versions().contains(expected.capabilityVersion())
                        && capability.implementationId().equals(expected.implementationId()))
                .findFirst()
                .orElseThrow(() -> new WorkerProcessProtocolException(
                        "Selected implementation is not advertised by the READY worker"));
        if (!selected.cancellationSupported()) {
            throw new WorkerProcessProtocolException(
                    "Selected worker implementation does not advertise cancellation support");
        }
        if (invocation.frameJson().getBytes(StandardCharsets.UTF_8).length > worker.limits().maxRequestBytes()) {
            throw new WorkerProcessProtocolException("Invocation exceeds the worker's advertised request-size limit");
        }
        Duration wait = effectiveTimeout(session.invocationTimeout(), invocation.deadline());
        if (wait.isZero() || wait.isNegative()) {
            throw new WorkerProcessProtocolException("Invocation deadline has already expired");
        }
        String cancellationToken = codec.cancellationToken(requestJson);

        session.beginInvocation();
        try {
            session.sendFrame(invocation.frameJson());
        } catch (IOException failure) {
            session.endInvocation();
            WorkerProcessInvocationException unknown = new WorkerProcessInvocationException(
                    "Unable to deliver invocation to worker; delivery outcome is unknown", failure, true);
            shutdownAfterUnknownOutcome(session, unknown);
            throw unknown;
        }

        try {
            return new WorkerProcessInvocationHandle(session, codec, invocation.invocationId(),
                    cancellationToken, () -> awaitDispatchedInvocation(session, worker, invocation, wait));
        } catch (RuntimeException failure) {
            session.endInvocation();
            throw failure;
        }
    }

    /**
     * Sends exactly one INVOKE and waits for its matching RESULT.
     * A schema-valid FAILED response is a known execution outcome. After dispatch,
     * transport/protocol failures are unknown and cause bounded worker cleanup.
     */
    public WorkerProcessInvocationResult invoke(WorkerProcessSession session,
            WorkerProcessExpectation expected, String requestJson) throws IOException {
        Objects.requireNonNull(session, "session");
        Objects.requireNonNull(expected, "expected");
        session.beginInvocation();
        try {
            return invokeAdmitted(session, expected, requestJson);
        } finally {
            session.endInvocation();
        }
    }

    private WorkerProcessInvocationResult invokeAdmitted(WorkerProcessSession session,
            WorkerProcessExpectation expected, String requestJson) throws IOException {
        EncodedInvocation invocation = codec.encodeInvocation(requestJson);
        verifyBinding(invocation, expected);
        WorkerProcessDescription worker = session.workerDescription();
        if (invocation.frameJson().getBytes(StandardCharsets.UTF_8).length > worker.limits().maxRequestBytes()) {
            throw new WorkerProcessProtocolException("Invocation exceeds the worker's advertised request-size limit");
        }
        Duration wait = effectiveTimeout(session.invocationTimeout(), invocation.deadline());
        if (wait.isZero() || wait.isNegative()) {
            throw new WorkerProcessProtocolException("Invocation deadline has already expired");
        }
        try {
            session.sendFrame(invocation.frameJson());
        } catch (IOException failure) {
            WorkerProcessInvocationException unknown = new WorkerProcessInvocationException(
                    "Unable to deliver invocation to worker; delivery outcome is unknown", failure, true);
            shutdownAfterUnknownOutcome(session, unknown);
            throw unknown;
        }
        return awaitDispatchedInvocation(session, worker, invocation, wait);
    }

    private WorkerProcessInvocationResult awaitDispatchedInvocation(WorkerProcessSession session,
            WorkerProcessDescription worker, EncodedInvocation invocation, Duration wait) throws IOException {
        try {
            WorkerProcessOutputEvent event = session.nextOutputEvent(wait);
            if (event == null) {
                throw new WorkerProcessInvocationException(
                        "Worker invocation deadline expired; execution outcome is unknown", true);
            }
            if (event.kind() == Kind.EOF) {
                throw new WorkerProcessInvocationException(
                        "Worker exited before returning a result; execution outcome is unknown", true);
            }
            if (event.kind() == Kind.FAILURE) {
                throw new WorkerProcessInvocationException(
                        "Worker output framing failed; execution outcome is unknown", event.failure(), true);
            }
            if (event.frame().getBytes(StandardCharsets.UTF_8).length > worker.limits().maxResponseBytes()) {
                throw new WorkerProcessInvocationException(
                        "Worker result exceeds its advertised response-size limit; execution outcome is unknown", true);
            }
            return codec.decodeResult(event.frame(), invocation.invocationId());
        } catch (InterruptedException interrupted) {
            WorkerProcessInvocationException unknown = new WorkerProcessInvocationException(
                    "Invocation wait was interrupted; execution outcome is unknown", interrupted, true);
            shutdownAfterUnknownOutcome(session, unknown);
            Thread.currentThread().interrupt();
            throw unknown;
        } catch (WorkerProcessProtocolException protocolFailure) {
            WorkerProcessInvocationException unknown = new WorkerProcessInvocationException(
                    "Worker returned an invalid or mismatched result; execution outcome is unknown",
                    protocolFailure, true);
            shutdownAfterUnknownOutcome(session, unknown);
            throw unknown;
        } catch (WorkerProcessInvocationException unknown) {
            shutdownAfterUnknownOutcome(session, unknown);
            throw unknown;
        }
    }

    private static void shutdownAfterUnknownOutcome(WorkerProcessSession session,
            WorkerProcessInvocationException failure) {
        session.markUnhealthy();
        try {
            session.shutdown();
        } catch (IOException | InterruptedException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
            if (cleanupFailure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void verifyBinding(EncodedInvocation invocation, WorkerProcessExpectation expected)
            throws WorkerProcessProtocolException {
        if (!expected.capabilityId().equals(invocation.capabilityId())
                || !expected.capabilityVersion().equals(invocation.capabilityVersion())
                || !expected.implementationId().equals(invocation.implementationId())) {
            throw new WorkerProcessProtocolException(
                    "Invocation does not match the host-selected capability implementation");
        }
    }

    private static Duration effectiveTimeout(Duration configured, String deadline)
            throws WorkerProcessProtocolException {
        final OffsetDateTime requestedDeadline;
        try {
            requestedDeadline = OffsetDateTime.parse(deadline);
        } catch (DateTimeParseException failure) {
            throw new WorkerProcessProtocolException("Invocation deadline is not a valid date-time", failure);
        }
        Duration remaining = Duration.between(OffsetDateTime.now(), requestedDeadline);
        if (remaining.isNegative() || remaining.isZero()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(configured) < 0 ? remaining : configured;
    }
}
