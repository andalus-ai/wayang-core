package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;

/** Raised when a worker frame violates the canonical protocol or host expectations. */
public final class WorkerProcessProtocolException extends IOException {
    public WorkerProcessProtocolException(String message) {
        super(message);
    }

    public WorkerProcessProtocolException(String message, Throwable cause) {
        super(message, cause);
    }
}
