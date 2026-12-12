package tech.kayys.wayang.worker.process.protocol;

/** Outcome of a bounded worker drain request. */
public record WorkerProcessDrainResult(boolean drained, String detail) {
    public WorkerProcessDrainResult {
        if (detail == null || detail.isBlank()) {
            throw new IllegalArgumentException("detail must not be blank");
        }
    }
}
