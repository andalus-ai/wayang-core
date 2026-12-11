package tech.kayys.wayang.worker.process.launch;

import java.io.IOException;

/** Raised when the configured worker executable cannot be started. */
public final class WorkerProcessLaunchException extends IOException {
    public WorkerProcessLaunchException(String message, Throwable cause) {
        super(message, cause);
    }
}
