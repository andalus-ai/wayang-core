package tech.kayys.wayang.worker.process.protocol;

import java.util.List;
import java.util.Objects;

/** Validated, immutable worker description returned during startup. */
public record WorkerProcessDescription(String workerId, List<String> protocolVersions,
                                       List<WorkerProcessCapability> capabilities,
                                       List<String> features, Limits limits) {
    public WorkerProcessDescription {
        Objects.requireNonNull(workerId, "workerId");
        protocolVersions = List.copyOf(Objects.requireNonNull(protocolVersions, "protocolVersions"));
        capabilities = List.copyOf(Objects.requireNonNull(capabilities, "capabilities"));
        features = List.copyOf(Objects.requireNonNull(features, "features"));
        Objects.requireNonNull(limits, "limits");
    }

    public record Limits(int maxRequestBytes, int maxResponseBytes, int maxConcurrency) {
        public Limits {
            if (maxRequestBytes < 1024 || maxResponseBytes < 1024 || maxConcurrency < 1) {
                throw new IllegalArgumentException("Worker limits are outside protocol bounds");
            }
        }
    }
}
