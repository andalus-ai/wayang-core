package tech.kayys.wayang.worker.process.protocol;

/** Terminal observation of a cancellation request. */
public enum WorkerProcessCancellationResult {
    /** Worker returned a validated FAILED/CANCELLED result for this invocation. */
    CONFIRMED,
    /** Invocation completed with a non-cancellation result before cancellation took effect. */
    NOT_CANCELLED,
    /** Grace period elapsed or transport failed; execution outcome cannot be established. */
    OUTCOME_UNKNOWN
}
