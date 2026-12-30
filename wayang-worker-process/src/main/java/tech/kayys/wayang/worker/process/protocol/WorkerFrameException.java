package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;

/**
 * Indicates that a JSONL frame violates the transport framing contract.
 *
 * <p>A framing error makes the process session unusable. Callers must not
 * attempt to resynchronize by scanning subsequent stdout bytes.</p>
 */
public final class WorkerFrameException extends IOException {
    public WorkerFrameException(String message) {
        super(message);
    }

    public WorkerFrameException(String message, Throwable cause) {
        super(message, cause);
    }
}
