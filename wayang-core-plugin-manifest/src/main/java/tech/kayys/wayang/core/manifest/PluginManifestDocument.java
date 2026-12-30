package tech.kayys.wayang.core.manifest;

import java.util.List;
import java.util.Map;
import java.util.Set;

import tech.kayys.wayang.core.model.PluginContributionInventory;
import tech.kayys.wayang.core.model.PluginId;
import tech.kayys.wayang.core.model.PluginDependency;
import tech.kayys.wayang.core.model.SemanticVersion;

/**
 * Parsed, version-aware plugin declaration. V1 component references remain
 * distinct from v2 typed contributions; no synthetic contribution semantics
 * are inferred when reading legacy documents.
 */
public record PluginManifestDocument(
        String apiVersion,
        PluginId id,
        SemanticVersion version,
        String publisher,
        String displayName,
        String description,
        String license,
        String pluginApiCompatibility,
        String runtimeCompatibility,
        List<LegacyComponentReference> legacyComponents,
        List<PluginDependency> dependencies,
        Set<String> requestedPermissions,
        PluginContributionInventory contributionInventory,
        Map<String, String> metadata) {

    public PluginManifestDocument {
        legacyComponents = List.copyOf(legacyComponents);
        dependencies = List.copyOf(dependencies);
        requestedPermissions = Set.copyOf(requestedPermissions);
        metadata = Map.copyOf(metadata);
    }

    public boolean isLegacyV1() {
        return apiVersion.startsWith("1.");
    }

    public boolean hasTypedContributions() {
        return contributionInventory != null;
    }

    public record LegacyComponentReference(PluginId id, SemanticVersion version) {
        public LegacyComponentReference {
            if (id == null || version == null) throw new NullPointerException("Legacy component identity and version are required");
        }
    }
}
