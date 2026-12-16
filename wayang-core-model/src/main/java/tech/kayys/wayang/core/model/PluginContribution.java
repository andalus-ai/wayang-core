package tech.kayys.wayang.core.model;

import java.util.Map;
import java.util.Objects;

/**
 * Immutable declaration of one typed plugin contribution.
 *
 * <p>This model contains identity and descriptive references only. It is not
 * executable code, a trust decision, an artifact locator, or a permission grant.</p>
 */
public record PluginContribution(
        NamespacedId id,
        SemanticVersion version,
        PluginContributionKind kind,
        NamespacedId targetId,
        Map<String, String> metadata) {
    public PluginContribution {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(kind, "kind");
        metadata = Map.copyOf(Objects.requireNonNull(metadata, "metadata"));
        metadata.forEach((key, value) -> {
            if (key == null || key.isBlank() || !key.contains(":")) {
                throw new IllegalArgumentException("Metadata keys must be namespaced");
            }
            if (value == null) {
                throw new IllegalArgumentException("Metadata values must not be null");
            }
        });
    }

    public static PluginContribution of(String id, String version, PluginContributionKind kind) {
        return new PluginContribution(NamespacedId.of(id), SemanticVersion.parse(version), kind, null, Map.of());
    }
}
