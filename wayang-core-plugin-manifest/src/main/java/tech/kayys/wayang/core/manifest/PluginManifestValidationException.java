package tech.kayys.wayang.core.manifest;

import java.util.List;

/** Raised when a manifest violates its published versioned JSON Schema. */
public final class PluginManifestValidationException extends IllegalArgumentException {
    private final List<String> violations;

    public PluginManifestValidationException(List<String> violations) {
        super("Plugin manifest schema validation failed: " + String.join("; ", violations));
        this.violations = List.copyOf(violations);
    }

    public List<String> violations() {
        return violations;
    }
}
