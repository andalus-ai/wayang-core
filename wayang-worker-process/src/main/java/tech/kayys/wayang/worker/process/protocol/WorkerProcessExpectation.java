package tech.kayys.wayang.worker.process.protocol;

import java.util.List;
import java.util.Objects;

/** Host-side allowlist for the worker identity and implementation selected by the package resolver. */
public record WorkerProcessExpectation(String hostId, String workerId, String capabilityId,
                                        String capabilityVersion, String implementationId,
                                        List<String> requiredFeatures) {
    public WorkerProcessExpectation {
        requireText(hostId, "hostId");
        requireText(workerId, "workerId");
        requireText(capabilityId, "capabilityId");
        requireText(capabilityVersion, "capabilityVersion");
        requireText(implementationId, "implementationId");
        requiredFeatures = List.copyOf(Objects.requireNonNull(requiredFeatures, "requiredFeatures"));
        requiredFeatures.forEach(feature -> requireText(feature, "requiredFeature"));
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank() || value.length() > 256) {
            throw new IllegalArgumentException(name + " must be non-blank and at most 256 characters");
        }
    }
}
