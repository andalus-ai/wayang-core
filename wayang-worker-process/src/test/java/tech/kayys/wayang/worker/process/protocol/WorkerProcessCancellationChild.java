package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Child fixture for cooperative cancellation tests. */
public final class WorkerProcessCancellationChild {
    private WorkerProcessCancellationChild() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "ack" : args[0];
        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String hello = reader.readLine();
            if (hello == null || !hello.contains("\\"HELLO\\"")) {
                return;
            }
            System.out.println("""
                    {"type":"READY","description":{"protocolVersions":["1.0"],"workerId":"cancel-worker","capabilities":[{"capabilityId":"math.solve","versions":["1.0.0"],"implementationId":"impl.test","inputSchemaRef":"https://example.test/in.json","outputSchemaRef":"https://example.test/out.json","idempotent":true,"cancellationSupported":%s}],"features":[],"limits":{"maxRequestBytes":4096,"maxResponseBytes":4096,"maxConcurrency":1}}}
                    """.formatted(!"unsupported".equals(mode)).strip());
            System.out.flush();
            String invoke = reader.readLine();
            if (invoke == null || !invoke.contains("\\"INVOKE\\"")) {
                return;
            }
            if ("ignore".equals(mode)) {
                reader.readLine();
                Thread.sleep(10_000);
                return;
            }
            if ("slow-success".equals(mode)) {
                Thread.sleep(350);
                System.out.println("{\\"type\\":\\"RESULT\\",\\"response\\":{\\"protocolVersion\\":\\"1.0\\",\\"invocationId\\":\\"inv-1\\",\\"status\\":\\"SUCCEEDED\\",\\"outputs\\":{}}}");
                System.out.flush();
                while (reader.readLine() != null) {
                    // Keep the process alive until the host closes stdin.
                }
                return;
            }
            String cancel = reader.readLine();
            if (cancel == null || !cancel.contains("\\"CANCEL\\"")) {
                return;
            }
            if ("success".equals(mode)) {
                System.out.println("{\\"type\\":\\"RESULT\\",\\"response\\":{\\"protocolVersion\\":\\"1.0\\",\\"invocationId\\":\\"inv-1\\",\\"status\\":\\"SUCCEEDED\\",\\"outputs\\":{}}}");
            } else if ("failure".equals(mode)) {
                System.out.println("{\\"type\\":\\"RESULT\\",\\"response\\":{\\"protocolVersion\\":\\"1.0\\",\\"invocationId\\":\\"inv-1\\",\\"status\\":\\"FAILED\\",\\"error\\":{\\"code\\":\\"IMPLEMENTATION_FAILED\\",\\"message\\":\\"operation failed before cancellation\\",\\"retryable\\":false}}}");
            } else {
                System.out.println("{\\"type\\":\\"RESULT\\",\\"response\\":{\\"protocolVersion\\":\\"1.0\\",\\"invocationId\\":\\"inv-1\\",\\"status\\":\\"FAILED\\",\\"error\\":{\\"code\\":\\"CANCELLED\\",\\"message\\":\\"cancelled cooperatively\\",\\"retryable\\":false}}}");
            }
            System.out.flush();
            while (reader.readLine() != null) {
                // Keep the process alive until the host closes stdin.
            }
        }
    }
}
