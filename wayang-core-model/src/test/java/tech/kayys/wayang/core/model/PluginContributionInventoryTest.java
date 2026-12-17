package tech.kayys.wayang.core.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class PluginContributionInventoryTest {

    @Test
    void classifiesUiOnlyBackendOnlyAndFullStackPackagesFromTypedSurfaces() {
        var editor = PluginContribution.of("acme.studio.editor", "1.0.0",
                PluginContributionKind.STUDIO_EDITOR);
        var connector = PluginContribution.of("acme.runtime.csv", "1.0.0",
                PluginContributionKind.CONNECTOR);

        assertEquals(PluginPackageProfile.UI_ONLY,
                new PluginContributionInventory(List.of(editor)).packageProfile());
        assertEquals(PluginPackageProfile.BACKEND_ONLY,
                new PluginContributionInventory(List.of(connector)).packageProfile());
        assertEquals(PluginPackageProfile.FULL_STACK,
                new PluginContributionInventory(List.of(editor, connector)).packageProfile());
    }

    @Test
    void supportsOpenContributionKindsAndTargetReferences() {
        var customKind = new PluginContributionKind("acme.studio.custom-panel",
                PluginContributionSurface.STUDIO);
        var contribution = new PluginContribution(NamespacedId.of("acme:panel"),
                SemanticVersion.parse("2.1.0"), customKind, NamespacedId.of("acme:agent"),
                Map.of("acme:slot", "right-inspector"));

        var inventory = new PluginContributionInventory(List.of(contribution));

        assertEquals("acme:panel", inventory.contributions().get(0).id().toString());
        assertEquals("acme:agent", inventory.contributions().get(0).targetId().toString());
        assertEquals(List.of(contribution), inventory.byKind(customKind));
    }

    @Test
    void rejectsEmptyInventoriesDuplicateIdsAndInvalidKinds() {
        assertThrows(IllegalArgumentException.class, () -> new PluginContributionInventory(List.of()));
        var contribution = PluginContribution.of("acme.runtime.csv", "1.0.0",
                PluginContributionKind.CONNECTOR);
        assertThrows(IllegalArgumentException.class,
                () -> new PluginContributionInventory(List.of(contribution, contribution)));
        assertThrows(IllegalArgumentException.class,
                () -> new PluginContributionKind("Invalid Kind", PluginContributionSurface.RUNTIME));
    }

    @Test
    void rejectsKnownKindsOnTheWrongSurfaceAndMalformedMetadataKeys() {
        assertThrows(IllegalArgumentException.class,
                () -> new PluginContributionKind("studio.editor", PluginContributionSurface.RUNTIME));
        assertThrows(IllegalArgumentException.class, () -> new PluginContribution(
                NamespacedId.of("acme:editor"), SemanticVersion.parse("1.0.0"),
                PluginContributionKind.STUDIO_EDITOR, null, Map.of("not-namespaced", "value")));
    }

    @Test
    void snapshotsContributionsAndMetadataDefensively() {
        var metadata = new java.util.LinkedHashMap<String, String>();
        metadata.put("acme:slot", "toolbar");
        var contribution = new PluginContribution(NamespacedId.of("acme:toolbar"),
                SemanticVersion.parse("1.0.0"), PluginContributionKind.STUDIO_NAVIGATION,
                null, metadata);
        var source = new ArrayList<>(List.of(contribution));
        var inventory = new PluginContributionInventory(source);
        source.clear();
        metadata.put("acme:slot", "changed");

        assertEquals(1, inventory.contributions().size());
        assertEquals("toolbar", inventory.contributions().get(0).metadata().get("acme:slot"));
        assertThrows(UnsupportedOperationException.class,
                () -> inventory.contributions().clear());
    }
}
