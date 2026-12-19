package tech.kayys.wayang.core.model;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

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
    private static final Pattern METADATA_KEY = Pattern.compile("[a-z][a-z0-9]*(?:[.-][a-z0-9]+)*:[A-Za-z0-9._-]+");

    public PluginContribution {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(kind, "kind");
        metadata = Map.copyOf(Objects.requireNonNull(metadata, "metadata"));
        metadata.forEach((key, value) -> {
            if (key == null || !METADATA_KEY.matcher(key).matches()) {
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
