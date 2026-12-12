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


/**
 * Strict JSON codec backed by the canonical v1 JSON Schemas packaged from the
 * repository schema directory. This class does not define a second schema.
 */
public final class WorkerProcessProtocolCodec {
    private static final String PROCESS_SCHEMA = "/schemas/worker-protocol/v1/process-frame.schema.json";
    private static final String DESCRIPTION_SCHEMA = "/schemas/worker-protocol/v1/worker-description.schema.json";
    private static final String INVOCATION_REQUEST_SCHEMA = "/schemas/worker-protocol/v1/invocation-request.schema.json";
    private static final String INVOCATION_RESPONSE_SCHEMA = "/schemas/worker-protocol/v1/invocation-response.schema.json";
    private final ObjectMapper mapper;
    private final JsonSchema processSchema;
    private final JsonSchema descriptionSchema;
    private final JsonSchema invocationRequestSchema;
    private final JsonSchema invocationResponseSchema;

    public WorkerProcessProtocolCodec() throws WorkerProcessProtocolException {
        this.mapper = new ObjectMapper();
        this.processSchema = loadSchema(PROCESS_SCHEMA);
        this.descriptionSchema = loadSchema(DESCRIPTION_SCHEMA);
        this.invocationRequestSchema = loadSchema(INVOCATION_REQUEST_SCHEMA);
        this.invocationResponseSchema = loadSchema(INVOCATION_RESPONSE_SCHEMA);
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

    /** Encodes a schema-validated cooperative cancellation request. */
    public String encodeCancel(String invocationId, String cancellationToken)
            throws WorkerProcessProtocolException {
        ObjectNode cancel = mapper.createObjectNode();
        cancel.put("type", "CANCEL");
        cancel.put("invocationId", invocationId);
        cancel.put("cancellationToken", cancellationToken);
        validate(processSchema, cancel, "CANCEL frame");
        try {
            return mapper.writeValueAsString(cancel);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Unable to encode CANCEL frame", failure);
        }
    }

    /** Extracts the opaque cancellation token from an already schema-validated request. */
    public String cancellationToken(String requestJson) throws WorkerProcessProtocolException {
        try {
            JsonNode request = mapper.readTree(requestJson);
            validate(invocationRequestSchema, request, "invocation request");
            return request.path("cancellationToken").asText();
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Invocation request is malformed JSON", failure);
        }
    }

    /** Encodes the canonical DRAIN control frame. */
    public String encodeDrain() throws WorkerProcessProtocolException {
        ObjectNode drain = mapper.createObjectNode();
        drain.put("type", "DRAIN");
        validate(processSchema, drain, "DRAIN frame");
        try {
            return mapper.writeValueAsString(drain);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Unable to encode DRAIN frame", failure);
        }
    }

    /** Validates the worker's terminal DRAINED acknowledgement. */
    public void decodeDrained(String frame) throws WorkerProcessProtocolException {
        final JsonNode root;
        try {
            root = mapper.readTree(frame);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Worker emitted malformed DRAINED JSON", failure);
        }
        validate(processSchema, root, "DRAINED frame");
        if (!"DRAINED".equals(root.path("type").asText())) {
            throw new WorkerProcessProtocolException("Expected DRAINED acknowledgement");
        }
    }

    /** Validates a logical invocation request and wraps it in an INVOKE process frame. */
    public EncodedInvocation encodeInvocation(String requestJson) throws WorkerProcessProtocolException {
        final JsonNode request;
        try {
            request = mapper.readTree(requestJson);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Invocation request is malformed JSON", failure);
        }
        validate(invocationRequestSchema, request, "invocation request");
        ObjectNode frame = mapper.createObjectNode();
        frame.put("type", "INVOKE");
        frame.set("request", request);
        validate(processSchema, frame, "INVOKE frame");
        try {
            return new EncodedInvocation(request.path("invocationId").asText(),
                    request.path("capabilityId").asText(), request.path("capabilityVersion").asText(),
                    request.path("implementationId").asText(), request.path("deadline").asText(),
                    mapper.writeValueAsString(frame));
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Unable to encode INVOKE frame", failure);
        }
    }

    /** Validates RESULT and its logical response, including invocation correlation. */
    public WorkerProcessInvocationResult decodeResult(String frame, String expectedInvocationId)
            throws WorkerProcessProtocolException {
        final JsonNode root;
        try {
            root = mapper.readTree(frame);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Worker emitted malformed RESULT JSON", failure);
        }
        validate(processSchema, root, "RESULT frame");
        if (!"RESULT".equals(root.path("type").asText())) {
            throw new WorkerProcessProtocolException("Expected RESULT frame");
        }
        JsonNode response = root.path("response");
        validate(invocationResponseSchema, response, "invocation response");
        String actualId = response.path("invocationId").asText();
        if (!expectedInvocationId.equals(actualId)) {
            throw new WorkerProcessProtocolException("RESULT invocationId does not match the outstanding invocation");
        }
        boolean succeeded = "SUCCEEDED".equals(response.path("status").asText());
        JsonNode error = response.path("error");
        return new WorkerProcessInvocationResult(actualId, succeeded, mapperValue(response),
                succeeded ? null : error.path("code").asText(),
                succeeded ? null : error.path("message").asText(),
                !succeeded && error.path("retryable").asBoolean(false));
    }

    private String mapperValue(JsonNode value) throws WorkerProcessProtocolException {
        try {
            return mapper.writeValueAsString(value);
        } catch (IOException failure) {
            throw new WorkerProcessProtocolException("Unable to serialize validated worker response", failure);
        }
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
