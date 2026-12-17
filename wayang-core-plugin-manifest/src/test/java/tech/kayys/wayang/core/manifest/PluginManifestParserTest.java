package tech.kayys.wayang.core.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PluginManifestParserTest {
    private final PluginManifestParser parser = new PluginManifestParser();

    @Test
    void parsesLegacyV1WithoutInventingTypedContributions() {
        String json = """
                {
                  "apiVersion":"1.0",
                  "kind":"Plugin",
                  "metadata":{"id":"acme.csv-plugin","version":"1.2.0","publisher":"Acme","license":"Apache-2.0"},
                  "spec":{
                    "runtimeCompatibility":">=1.0 <2.0",
                    "provides":{"components":[{"id":"acme.csv-reader","version":"1.0.0"}]},
                    "dependencies":[{"id":"acme.shared","versionRange":"^1.0.0","optional":true}],
                    "permissions":["filesystem:read"]
                  }
                }
                """;

        var manifest = parser.parse(json);

        assertTrue(manifest.isLegacyV1());
        assertFalse(manifest.hasTypedContributions());
        assertEquals("acme.csv-plugin", manifest.id().toString());
        assertEquals("1.2.0", manifest.version().toString());
        assertEquals("acme.csv-reader", manifest.legacyComponents().get(0).id().toString());
        assertEquals("^1.0.0", manifest.dependencies().get(0).versionRange());
        assertTrue(manifest.dependencies().get(0).optional());
        assertEquals("filesystem:read", manifest.requestedPermissions().iterator().next());
    }

    @Test
    void parsesV2AndDerivesFullStackInventory() {
        String json = """
                {
                  "apiVersion":"2.0",
                  "kind":"Plugin",
                  "metadata":{"id":"acme:csv-studio","version":"2.0.0","publisher":"Acme"},
                  "spec":{
                    "pluginApiCompatibility":">=2.0 <3.0",
                    "contributions":[
                      {"id":"acme:csv-editor","version":"1.0.0","kind":"studio.editor","surface":"studio","target":"acme:csv-reader","metadata":{"acme:slot":"config"}},
                      {"id":"acme:csv-reader","version":"1.0.0","kind":"runtime.component","surface":"runtime"}
                    ]
                  }
                }
                """;

        var manifest = parser.parse(json);

        assertFalse(manifest.isLegacyV1());
        assertTrue(manifest.hasTypedContributions());
        assertEquals(">=2.0 <3.0", manifest.pluginApiCompatibility());
        assertEquals("FULL_STACK", manifest.contributionInventory().packageProfile().name());
        assertEquals("acme:csv-reader",
                manifest.contributionInventory().contributions().get(0).targetId().toString());
    }

    @Test
    void rejectsKnownKindWithContradictorySurface() {
        String json = """
                {"apiVersion":"2.0","kind":"Plugin",
                 "metadata":{"id":"acme:bad","version":"1.0.0","publisher":"Acme"},
                 "spec":{"pluginApiCompatibility":">=2.0","contributions":[
                   {"id":"acme:editor","version":"1.0.0","kind":"studio.editor","surface":"runtime"}
                 ]}}
                """;
        assertThrows(PluginManifestValidationException.class, () -> parser.parse(json));
    }

    @Test
    void rejectsUnsupportedVersionsMalformedJsonAndDuplicateContributionIds() {
        assertThrows(PluginManifestValidationException.class, () -> parser.parse("{"));
        assertThrows(PluginManifestValidationException.class, () -> parser.parse("""
                {"apiVersion":"3.0","kind":"Plugin","metadata":{},"spec":{}}
                """));
        String duplicate = """
                {"apiVersion":"2.0","kind":"Plugin",
                 "metadata":{"id":"acme:bad","version":"1.0.0","publisher":"Acme"},
                 "spec":{"pluginApiCompatibility":">=2.0","contributions":[
                   {"id":"acme:dup","version":"1.0.0","kind":"studio.editor","surface":"studio"},
                   {"id":"acme:dup","version":"1.0.0","kind":"runtime.connector","surface":"runtime"}
                 ]}}
                """;
        assertThrows(PluginManifestParseException.class, () -> parser.parse(duplicate));
    }
    @Test
    void preservesUnknownContributionKindsAsOpenVocabulary() {
        String json = """
                {"apiVersion":"2.0","kind":"Plugin",
                 "metadata":{"id":"acme:custom","version":"1.0.0","publisher":"Acme"},
                 "spec":{"pluginApiCompatibility":">=2.0","contributions":[
                   {"id":"acme:custom-panel","version":"1.0.0","kind":"acme.studio.custom-panel","surface":"studio"}
                 ]}}
                """;
        var manifest = parser.parse(json);
        assertEquals("acme.studio.custom-panel",
                manifest.contributionInventory().contributions().get(0).kind().value());
    }

    @Test
    void exposesDeterministicSchemaViolations() {
        String invalid = """
                {"apiVersion":"2.0","kind":"Plugin","metadata":{"id":"bad id","version":"1.0","publisher":""},"spec":{}}
                """;
        var violations = new PluginManifestValidatorTestAccess().validate(invalid);
        assertFalse(violations.isEmpty());
        assertEquals(violations.stream().sorted().toList(), violations);
    }

    @Test
    void parsesPublishedGoldenFixturesForBothSupportedVersions() throws Exception {
        var v1Minimal = parseFixture("/fixtures/plugin-manifest/v1/valid-minimal.json");
        var v1Dependencies = parseFixture("/fixtures/plugin-manifest/v1/valid-with-dependency.json");
        var v2FullStack = parseFixture("/fixtures/plugin-manifest/v2/valid-full-stack.json");

        assertTrue(v1Minimal.isLegacyV1());
        assertEquals(2, v1Minimal.legacyComponents().size());
        assertTrue(v1Dependencies.dependencies().get(0).optional());
        assertEquals("FULL_STACK", v2FullStack.contributionInventory().packageProfile().name());
        assertEquals(3, v2FullStack.contributionInventory().contributions().size());
    }

    private PluginManifestDocument parseFixture(String resource) throws Exception {
        try (var stream = PluginManifestParserTest.class.getResourceAsStream(resource)) {
            if (stream == null) throw new IllegalStateException("Missing test fixture " + resource);
            return parser.parse(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private static final class PluginManifestValidatorTestAccess {
        private java.util.List<String> validate(String json) {
            return PluginManifestValidator.fromClasspath().validate(json);
        }
    }

}
