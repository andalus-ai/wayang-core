package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import tech.kayys.wayang.worker.process.session.WorkerProcessSession;

/**
 * Strict JSON codec backed by the canonical v1 JSON Schemas packaged from the
 * repository schema directory. This class does not define a second schema.
 */
public final class WorkerProcessProtocolCodec {
    private static final String PROCESS_SCHEMA = "/schemas/worker-protocol/v1/process-frame.schema.json";
    private static final String DESCRIPTION_SCHEMA = "/schemas/worker-protocol/v1/worker-description.schema.json";
    private final ObjectMapper mapper;
    private final JsonSchema processSchema;
    private final JsonSchema descriptionSchema;

    public WorkerProcessProtocolCodec() throws WorkerProcessProtocolException {
        this.mapper = new ObjectMapper();
        this.processSchema = loadSchema(PROCESS_SCHEMA);
        this.descriptionSchema = loadSchema(DESCRIPTION_SCHEMA);
    }

    private static JsonSchema loadSchema(String resource) throws WorkerProcessProtocolException {
        try (InputStream stream = WorkerProcessProtocolCodec.class.getResourceAsStream(resource)) {
            if (stream == null) {
                throw new WorkerProcessProtocolException("Canonical worker schema resource is missing: " + resource);
            }
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(stream);
        } catch (IOException | RuntimeException failure) {
            throw new WorkerProcessProtocolException("Unable to load canonical worker schema: " + resource, failure);
        }
    }

    public String encodeHello(String hostId) throws WorkerProcessProtocolException {
        ObjectNode hello = mapper.createObjectNode();
        hello.put("type", "HELLO");
        hello.put("protocolVersion", "1.0");
        hello.put("hostId", hostId);
        validate(processSchema, hello, "HELLO frame");
        try {
            return mapper.writeValueAsString(hello);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Unable to encode HELLO frame", failure);
        }
    }

    public WorkerProcessDescription decodeReady(String frame) throws WorkerProcessProtocolException {
        final JsonNode root;
        try {
            root = mapper.readTree(frame);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Worker emitted malformed JSON", failure);
        }
        validate(processSchema, root, "process frame");
        if (!"READY".equals(root.path("type").asText())) {
            throw new WorkerProcessProtocolException("Expected READY as the first worker response");
        }
        JsonNode description = root.path("description");
        validate(descriptionSchema, description, "worker description");
        return toDescription(description);
    }

    private WorkerProcessDescription toDescription(JsonNode node) throws WorkerProcessProtocolException {
        try {
            List<WorkerProcessCapability> capabilities = new ArrayList<>();
            for (JsonNode item : node.path("capabilities")) {
                List<String> versions = strings(item.path("versions"));
                capabilities.add(new WorkerProcessCapability(
                        item.path("capabilityId").asText(), versions,
                        item.path("implementationId").asText(), item.path("inputSchemaRef").asText(),
                        item.path("outputSchemaRef").asText(), item.path("idempotent").asBoolean(false),
                        item.path("cancellationSupported").asBoolean(false)));
            }
            JsonNode limits = node.path("limits");
            return new WorkerProcessDescription(node.path("workerId").asText(),
                    strings(node.path("protocolVersions")), capabilities, strings(node.path("features")),
                    new WorkerProcessDescription.Limits(limits.path("maxRequestBytes").asInt(),
                            limits.path("maxResponseBytes").asInt(), limits.path("maxConcurrency").asInt()));
        } catch (RuntimeException failure) {
            throw new WorkerProcessProtocolException("Worker description could not be decoded", failure);
        }
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asText()));
        return List.copyOf(values);
    }

    private static void validate(JsonSchema schema, JsonNode value, String label)
            throws WorkerProcessProtocolException {
        if (value == null) {
            throw new WorkerProcessProtocolException("Missing " + label);
        }
        Set<String> errors = schema.validate(value).stream()
                .map(message -> message.getMessage())
                .collect(Collectors.toSet());
        if (!errors.isEmpty()) {
            throw new WorkerProcessProtocolException("Invalid " + label + ": " + String.join("; ", errors));
        }
    }
}
