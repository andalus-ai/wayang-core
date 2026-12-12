package tech.kayys.wayang.worker.process.protocol;

import java.util.Objects;

/** Schema-validated invocation envelope ready for transport. */
public record EncodedInvocation(String invocationId, String capabilityId, String capabilityVersion,
                                String implementationId, String deadline, String frameJson) {
    public EncodedInvocation {
        require(invocationId, "invocationId");
        require(capabilityId, "capabilityId");
        require(capabilityVersion, "capabilityVersion");
        require(implementationId, "implementationId");
        require(deadline, "deadline");
        require(frameJson, "frameJson");
    }

    private static void require(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
