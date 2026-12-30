package tech.kayys.wayang.worker.process.protocol;

import java.util.Objects;

/** A validated terminal result. A FAILED result is a known worker outcome, not a transport failure. */
public record WorkerProcessInvocationResult(String invocationId, boolean succeeded, String responseJson,
                                            String errorCode, String errorMessage, boolean retryable) {
    public WorkerProcessInvocationResult {
        Objects.requireNonNull(invocationId, "invocationId");
        Objects.requireNonNull(responseJson, "responseJson");
        if (succeeded && (errorCode != null || errorMessage != null || retryable)) {
            throw new IllegalArgumentException("Successful result cannot contain failure metadata");
        }
        if (!succeeded && (errorCode == null || errorMessage == null)) {
            throw new IllegalArgumentException("Failed result must contain structured error metadata");
        }
    }
}
