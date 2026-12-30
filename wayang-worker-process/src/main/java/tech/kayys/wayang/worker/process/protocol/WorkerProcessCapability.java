package tech.kayys.wayang.worker.process.protocol;

import java.util.List;
import java.util.Objects;

/** One exact capability implementation advertised by a worker. */
public record WorkerProcessCapability(String capabilityId, List<String> versions, String implementationId,
                                      String inputSchemaRef, String outputSchemaRef,
                                      boolean idempotent, boolean cancellationSupported) {
    public WorkerProcessCapability {
        Objects.requireNonNull(capabilityId, "capabilityId");
        versions = List.copyOf(Objects.requireNonNull(versions, "versions"));
        Objects.requireNonNull(implementationId, "implementationId");
        Objects.requireNonNull(inputSchemaRef, "inputSchemaRef");
        Objects.requireNonNull(outputSchemaRef, "outputSchemaRef");
    }
}
