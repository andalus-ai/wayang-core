package tech.kayys.wayang.core.manifest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import tech.kayys.wayang.core.model.NamespacedId;
import tech.kayys.wayang.core.model.PluginContribution;
import tech.kayys.wayang.core.model.PluginContributionInventory;
import tech.kayys.wayang.core.model.PluginContributionKind;
import tech.kayys.wayang.core.model.PluginContributionSurface;
import tech.kayys.wayang.core.model.PluginDependency;
import tech.kayys.wayang.core.model.PluginId;
import tech.kayys.wayang.core.model.SemanticVersion;

/**
 * Parses supported plugin manifest versions into immutable Core declarations.
 *
 * <p>This parser performs structural and value validation. Hosts must still
 * validate documents against the published JSON Schema and apply independent
 * trust, signature, permission, compatibility and activation policies.</p>
 */
public final class PluginManifestParser {
    private static final String V2 = "2.0";
    private final ObjectMapper mapper;
    private final PluginManifestValidator validator;

    public PluginManifestParser() {
        this(new ObjectMapper(), PluginManifestValidator.fromClasspath());
    }

    public PluginManifestParser(ObjectMapper mapper) {
        this(mapper, PluginManifestValidator.fromClasspath());
    }

    public PluginManifestParser(ObjectMapper mapper, PluginManifestValidator validator) {
        this.mapper = java.util.Objects.requireNonNull(mapper, "mapper").copy();
        this.validator = java.util.Objects.requireNonNull(validator, "validator");
    }

    public PluginManifestDocument parse(String json) {
        if (json == null || json.isBlank()) throw new PluginManifestParseException("Manifest JSON must not be blank");
        validator.validateOrThrow(json);
        try {
            JsonNode root = mapper.readTree(json);
            requireObject(root, "manifest");
            String apiVersion = requiredText(root, "apiVersion", "manifest");
            String kind = requiredText(root, "kind", "manifest");
            if (!"Plugin".equals(kind)) throw new PluginManifestParseException("Unsupported manifest kind: " + kind);
            if (apiVersion.startsWith("1.")) return parseV1(apiVersion, root);
            if (V2.equals(apiVersion)) return parseV2(root);
            throw new PluginManifestParseException("Unsupported plugin manifest apiVersion: " + apiVersion);
        } catch (IOException ex) {
            throw new PluginManifestParseException("Invalid plugin manifest JSON", ex);
        } catch (IllegalArgumentException ex) {
            if (ex instanceof PluginManifestParseException parseException) throw parseException;
            throw new PluginManifestParseException("Invalid plugin manifest: " + ex.getMessage(), ex);
        }
    }

    private PluginManifestDocument parseV1(String apiVersion, JsonNode root) {
        JsonNode metadata = requiredObject(root, "metadata", "manifest");
        JsonNode spec = requiredObject(root, "spec", "manifest");
        JsonNode provides = requiredObject(spec, "provides", "spec");
        JsonNode components = requiredArray(provides, "components", "spec.provides");
        List<PluginManifestDocument.LegacyComponentReference> legacy = new ArrayList<>();
        for (JsonNode component : components) {
            requireObject(component, "legacy component");
            legacy.add(new PluginManifestDocument.LegacyComponentReference(
                    pluginId(requiredText(component, "id", "component")),
                    SemanticVersion.parse(requiredText(component, "version", "component"))));
        }
        List<PluginDependency> dependencies = parseDependencies(spec.path("dependencies"));
        Set<String> permissions = parsePermissions(spec.path("permissions"));
        String runtimeRange = requiredText(spec, "runtimeCompatibility", "spec");
        return new PluginManifestDocument(apiVersion,
                pluginId(requiredText(metadata, "id", "metadata")),
                SemanticVersion.parse(requiredText(metadata, "version", "metadata")),
                requiredText(metadata, "publisher", "metadata"),
                optionalText(metadata, "displayName"), optionalText(metadata, "description"),
                optionalText(metadata, "license"), null, runtimeRange, legacy,
                dependencies, permissions, null, Map.of());
    }

    private PluginManifestDocument parseV2(JsonNode root) {
        JsonNode metadata = requiredObject(root, "metadata", "manifest");
        JsonNode spec = requiredObject(root, "spec", "manifest");
        JsonNode contributions = requiredArray(spec, "contributions", "spec");
        List<PluginContribution> parsed = new ArrayList<>();
        for (JsonNode contribution : contributions) {
            requireObject(contribution, "contribution");
            String kindValue = requiredText(contribution, "kind", "contribution");
            String surfaceValue = requiredText(contribution, "surface", "contribution");
            PluginContributionSurface surface = switch (surfaceValue) {
                case "studio" -> PluginContributionSurface.STUDIO;
                case "runtime" -> PluginContributionSurface.RUNTIME;
                default -> throw new PluginManifestParseException("Unsupported contribution surface: " + surfaceValue);
            };
            validateKnownKindSurface(kindValue, surface);
            Map<String, String> contributionMetadata = parseStringMap(contribution.path("metadata"), "contribution.metadata");
            JsonNode target = contribution.get("target");
            parsed.add(new PluginContribution(
                    NamespacedId.of(requiredText(contribution, "id", "contribution")),
                    SemanticVersion.parse(requiredText(contribution, "version", "contribution")),
                    new PluginContributionKind(kindValue, surface),
                    target == null || target.isNull() ? null : NamespacedId.of(requireText(target, "contribution.target")),
                    contributionMetadata));
        }
        String pluginApiCompatibility = requiredText(spec, "pluginApiCompatibility", "spec");
        return new PluginManifestDocument(V2,
                pluginId(requiredText(metadata, "id", "metadata")),
                SemanticVersion.parse(requiredText(metadata, "version", "metadata")),
                requiredText(metadata, "publisher", "metadata"),
                optionalText(metadata, "displayName"), optionalText(metadata, "description"),
                optionalText(metadata, "license"), pluginApiCompatibility,
                optionalText(spec, "runtimeCompatibility"), List.of(),
                parseDependencies(spec.path("dependencies")), parsePermissions(spec.path("permissions")),
                new PluginContributionInventory(parsed), Map.of());
    }

    private static void validateKnownKindSurface(String kind, PluginContributionSurface surface) {
        PluginContributionSurface expected = switch (kind) {
            case "runtime.component", "runtime.executor", "runtime.connector", "runtime.connector-collection",
                    "runtime.validator", "runtime.migration", "runtime.deployment-artifact" -> PluginContributionSurface.RUNTIME;
            case "authoring.capability-pack", "authoring.node-descriptor", "studio.editor",
                    "studio.inspector", "studio.navigation", "studio.template" -> PluginContributionSurface.STUDIO;
            default -> null;
        };
        if (expected != null && expected != surface) {
            throw new PluginManifestParseException("Contribution kind '" + kind + "' must use surface '" +
                    (expected == PluginContributionSurface.STUDIO ? "studio" : "runtime") + "'");
        }
    }

    private static List<PluginDependency> parseDependencies(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return List.of();
        if (!node.isArray()) throw new PluginManifestParseException("spec.dependencies must be an array");
        List<PluginDependency> result = new ArrayList<>();
        for (JsonNode dependency : node) {
            requireObject(dependency, "dependency");
            boolean optional = dependency.path("optional").asBoolean(false);
            result.add(new PluginDependency(pluginId(requiredText(dependency, "id", "dependency")),
                    requiredText(dependency, "versionRange", "dependency"), optional));
        }
        return List.copyOf(result);
    }

    private static Set<String> parsePermissions(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) return Set.of();
        if (!node.isArray()) throw new PluginManifestParseException("spec.permissions must be an array");
        Set<String> result = new LinkedHashSet<>();
        for (JsonNode permission : node) {
            String value = requireText(permission, "permission");
            if (!result.add(value)) throw new PluginManifestParseException("Duplicate permission: " + value);
        }
        return Set.copyOf(result);
    }

    private static Map<String, String> parseStringMap(JsonNode node, String path) {
        if (node == null || node.isMissingNode() || node.isNull()) return Map.of();
        requireObject(node, path);
        Map<String, String> result = new LinkedHashMap<>();
        node.fields().forEachRemaining(entry -> {
            if (!entry.getValue().isTextual()) throw new PluginManifestParseException(path + " values must be strings");
            result.put(entry.getKey(), entry.getValue().asText());
        });
        return Map.copyOf(result);
    }

    private static PluginId pluginId(String value) { return PluginId.of(value); }

    private static JsonNode requiredObject(JsonNode parent, String field, String path) {
        JsonNode value = parent.get(field);
        requireObject(value, path + "." + field);
        return value;
    }

    private static JsonNode requiredArray(JsonNode parent, String field, String path) {
        JsonNode value = parent.get(field);
        if (value == null || !value.isArray() || value.isEmpty())
            throw new PluginManifestParseException(path + "." + field + " must be a non-empty array");
        return value;
    }

    private static void requireObject(JsonNode value, String path) {
        if (value == null || !value.isObject()) throw new PluginManifestParseException(path + " must be an object");
    }

    private static String requiredText(JsonNode parent, String field, String path) {
        return requireText(parent.get(field), path + "." + field);
    }

    private static String requireText(JsonNode value, String path) {
        if (value == null || !value.isTextual() || value.asText().isBlank())
            throw new PluginManifestParseException(path + " must be a non-blank string");
        return value.asText();
    }

    private static String optionalText(JsonNode parent, String field) {
        JsonNode value = parent.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isTextual()) throw new PluginManifestParseException(field + " must be a string when present");
        return value.asText();
    }
}
