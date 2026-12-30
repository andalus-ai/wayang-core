package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Child fixture that follows HELLO/READY then accepts one INVOKE. */
public final class WorkerProcessInvocationChild {
    private WorkerProcessInvocationChild() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "success" : args[0];
        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String hello = reader.readLine();
            if (hello == null || !hello.contains("\"HELLO\"")) {
                return;
            }
            System.out.println("""
                    {"type":"READY","description":{
                      "protocolVersions":["1.0"],"workerId":"test-worker",
                      "capabilities":[{"capabilityId":"math.solve","versions":["1.0.0"],
                        "implementationId":"impl.test","inputSchemaRef":"https://example.test/in.json",
                        "outputSchemaRef":"https://example.test/out.json","idempotent":true,
                        "cancellationSupported":false}],
                      "features":[],"limits":{"maxRequestBytes":4096,"maxResponseBytes":%s,"maxConcurrency":1}
                    }}
                    """.formatted("response-limit".equals(mode) ? "1024" : "4096").replace("\n", ""));
            System.out.flush();
            String invoke = reader.readLine();
            if (invoke == null || !invoke.contains("\"INVOKE\"")) {
                return;
            }
            if ("silent".equals(mode)) {
                Thread.sleep(10_000);
                return;
            }
            if ("deadline".equals(mode) || "delayed-success".equals(mode)) {
                Thread.sleep(350);
                System.out.println("{\"type\":\"RESULT\",\"response\":{\"protocolVersion\":\"1.0\",\"invocationId\":\"inv-1\",\"status\":\"SUCCEEDED\",\"outputs\":{\"answer\":{\"type\":\"integer\",\"schemaVersion\":\"1.0\",\"value\":42}}}}");
            } else if ("exit".equals(mode)) {
                return;
            } else if ("malformed".equals(mode)) {
                System.out.println("{broken-result}");
            } else if ("wrong-id".equals(mode)) {
                System.out.println("{\"type\":\"RESULT\",\"response\":{\"protocolVersion\":\"1.0\",\"invocationId\":\"other-id\",\"status\":\"SUCCEEDED\",\"outputs\":{}}}");
            } else if ("failure".equals(mode)) {
                System.out.println("{\"type\":\"RESULT\",\"response\":{\"protocolVersion\":\"1.0\",\"invocationId\":\"inv-1\",\"status\":\"FAILED\",\"error\":{\"code\":\"IMPLEMENTATION_FAILED\",\"message\":\"calculation failed\",\"retryable\":false}}}");
            } else if ("response-limit".equals(mode)) {
                String payload = "x".repeat(1500);
                System.out.println("{\"type\":\"RESULT\",\"response\":{\"protocolVersion\":\"1.0\",\"invocationId\":\"inv-1\",\"status\":\"SUCCEEDED\",\"outputs\":{\"payload\":{\"type\":\"string\",\"schemaVersion\":\"1.0\",\"value\":\"" + payload + "\"}}}}");
            } else {
                System.out.println("{\"type\":\"RESULT\",\"response\":{\"protocolVersion\":\"1.0\",\"invocationId\":\"inv-1\",\"status\":\"SUCCEEDED\",\"outputs\":{\"answer\":{\"type\":\"integer\",\"schemaVersion\":\"1.0\",\"value\":42}}}}");
            }
            System.out.flush();
            // Keep the process alive for the next sequential invocation or graceful shutdown.
            while (reader.readLine() != null) {
                // This fixture intentionally supports only one invocation.
            }
        }
    }
}
