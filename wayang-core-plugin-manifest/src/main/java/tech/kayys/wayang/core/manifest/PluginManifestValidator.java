package tech.kayys.wayang.core.manifest;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;

/** Validates manifests against the versioned schemas bundled with this module. */
public final class PluginManifestValidator {
    private static final String V1_SCHEMA = "/schemas/plugin-manifest/v1/schema.json";
    private static final String V2_SCHEMA = "/schemas/plugin-manifest/v2/schema.json";

    private final ObjectMapper mapper;
    private final JsonSchema v1;
    private final JsonSchema v2;

    private PluginManifestValidator(ObjectMapper mapper, JsonSchema v1, JsonSchema v2) {
        this.mapper = mapper;
        this.v1 = v1;
        this.v2 = v2;
    }

    public static PluginManifestValidator fromClasspath() {
        ObjectMapper mapper = new ObjectMapper();
        JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
        try (InputStream v1Stream = requiredResource(V1_SCHEMA);
             InputStream v2Stream = requiredResource(V2_SCHEMA)) {
            return new PluginManifestValidator(mapper, factory.getSchema(v1Stream), factory.getSchema(v2Stream));
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to load bundled plugin manifest schemas", ex);
        }
    }

    public List<String> validate(String json) {
        if (json == null || json.isBlank()) return List.of("Manifest JSON must not be blank");
        final JsonNode instance;
        try {
            instance = mapper.readTree(json);
        } catch (IOException ex) {
            return List.of("Manifest is not valid JSON: " + ex.getMessage());
        }
        if (instance == null || !instance.isObject()) return List.of("Manifest root must be an object");
        JsonNode apiVersion = instance.get("apiVersion");
        if (apiVersion == null || !apiVersion.isTextual()) return List.of("manifest.apiVersion must be a string");
        JsonSchema schema = switch (apiVersion.asText()) {
            case "1.0" -> v1;
            case "2.0" -> v2;
            default -> null;
        };
        if (schema == null) return List.of("Unsupported plugin manifest apiVersion: " + apiVersion.asText());
        Set<ValidationMessage> errors = schema.validate(instance);
        return errors.stream().map(ValidationMessage::getMessage).sorted().collect(Collectors.toUnmodifiableList());
    }

    public void validateOrThrow(String json) {
        List<String> errors = validate(json);
        if (!errors.isEmpty()) throw new PluginManifestValidationException(errors);
    }

    private static InputStream requiredResource(String path) {
        InputStream stream = PluginManifestValidator.class.getResourceAsStream(path);
        if (stream == null) throw new IllegalStateException("Missing bundled schema resource: " + path);
        return stream;
    }
}
