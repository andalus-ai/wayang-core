package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Small child-process fixture for positive and negative startup handshakes. */
public final class WorkerProcessHandshakeChild {
    private WorkerProcessHandshakeChild() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "valid" : args[0];
        if (!"silent".equals(mode)) {
            if ("malformed".equals(mode)) {
                System.out.println("{not-json}");
            } else {
                String implementation = "wrong-implementation".equals(mode) ? "impl.other" : "impl.test";
                System.out.println("""
                        {"type":"READY","description":{
                          "protocolVersions":["1.0"],
                          "workerId":"test-worker",
                          "capabilities":[{
                            "capabilityId":"math.solve",
                            "versions":["1.0.0"],
                            "implementationId":"%s",
                            "inputSchemaRef":"https://example.test/schemas/input.json",
                            "outputSchemaRef":"https://example.test/schemas/output.json",
                            "idempotent":true,
                            "cancellationSupported":false
                          }],
                          "features":["cancel.v1"],
                          "limits":{"maxRequestBytes":4096,"maxResponseBytes":4096,"maxConcurrency":1}
                        }}
                        """.formatted(implementation).replace("\n", ""));
            }
            System.out.flush();
        }
        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (reader.readLine() != null) {
                // Keep the child alive until the host closes its input stream.
            }
        }
    }
}
