package tech.kayys.wayang.core.model;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PluginDescriptorTest {
    @Test
    void recordsRequestedPermissionsWithoutGrantingThem() {
        var plugin = plugin(List.of(), List.of(), Set.of("filesystem:read"), Map.of());
        assertTrue(plugin.requestedPermissions().contains("filesystem:read"));
    }

    @Test
    void rejectsSelfDependency() {
        var id = PluginId.of("acme:csv");
        assertThrows(IllegalArgumentException.class, () -> new PluginDescriptor(id,
            SemanticVersion.parse("1.0.0"), "Acme", "CSV", null, null, "1.x", null, List.of(),
            List.of(new PluginDependency(id, "1.x", false)), Set.of(), null, Map.of()));
    }

    @Test
    void validatesArtifactDigestShape() {
        assertThrows(IllegalArgumentException.class, () -> new PluginDescriptor(PluginId.of("acme:csv"),
            SemanticVersion.parse("1.0.0"), "Acme", "CSV", null, null, "1.x", null, List.of(),
            List.of(), Set.of(), "sha256:bad", Map.of()));
    }

    @Test
    void rejectsDuplicateContributedComponentIds() {
        var component = component("acme:csv-reader");
        assertThrows(IllegalArgumentException.class, () -> plugin(
            List.of(component, component), List.of(), Set.of(), Map.of()));
    }

    @Test
    void rejectsDuplicateDependencyDeclarations() {
        var dependency = new PluginDependency(PluginId.of("acme:shared"), "^1.0", true);
        assertThrows(IllegalArgumentException.class, () -> plugin(
            List.of(), List.of(dependency, dependency), Set.of(), Map.of()));
    }

    @Test
    void rejectsUnnamespacedMetadataKeys() {
        assertThrows(IllegalArgumentException.class, () -> plugin(
            List.of(), List.of(), Set.of(), Map.of("display-color", "blue")));
    }

    @Test
    void snapshotsMutableCollectionsAtConstruction() {
        var components = new ArrayList<ComponentDescriptor>();
        var permissions = new java.util.HashSet<String>();
        var metadata = new java.util.HashMap<String, String>();
        components.add(component("acme:csv-reader"));
        permissions.add("filesystem:read");
        metadata.put("acme:category", "integration");

        var plugin = new PluginDescriptor(PluginId.of("acme:csv"), SemanticVersion.parse("1.0.0"),
            "Acme", "CSV", null, null, "^1.0", null, components, List.of(), permissions, null, metadata);

        components.clear();
        permissions.clear();
        metadata.clear();

        assertEquals(1, plugin.components().size());
        assertEquals(Set.of("filesystem:read"), plugin.requestedPermissions());
        assertEquals(Map.of("acme:category", "integration"), plugin.metadata());
        assertThrows(UnsupportedOperationException.class, () -> plugin.components().clear());
        assertThrows(UnsupportedOperationException.class, () -> plugin.requestedPermissions().clear());
    }

    private static PluginDescriptor plugin(List<ComponentDescriptor> components,
            List<PluginDependency> dependencies, Set<String> permissions, Map<String, String> metadata) {
        return new PluginDescriptor(PluginId.of("acme:csv"), SemanticVersion.parse("1.0.0"),
            "Acme", "CSV", null, "Apache-2.0", "^1.0", null, components, dependencies,
            permissions, null, metadata);
    }

    private static ComponentDescriptor component(String id) {
        return new ComponentDescriptor(ComponentId.of(id), SemanticVersion.parse("1.0.0"),
            ComponentKind.of("connector"), "CSV reader", null, List.of(), List.of(), null,
            new ComponentExecutionCapabilities(Set.of(ExecutionMode.EMBEDDED), StateModel.STATELESS,
                false, false, false), Map.of());
    }
}
