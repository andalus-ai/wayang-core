package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;

/**
 * Transport/protocol failure after INVOKE was sent. The worker may have executed
 * the request, so callers must treat the outcome as unknown and must not infer
 * that automatic redelivery is safe.
 */
public final class WorkerProcessInvocationException extends IOException {
    private final boolean outcomeUnknown;

    public WorkerProcessInvocationException(String message, boolean outcomeUnknown) {
        super(message);
        this.outcomeUnknown = outcomeUnknown;
    }

    public WorkerProcessInvocationException(String message, Throwable cause, boolean outcomeUnknown) {
        super(message, cause);
        this.outcomeUnknown = outcomeUnknown;
    }

    public boolean outcomeUnknown() {
        return outcomeUnknown;
    }
}
