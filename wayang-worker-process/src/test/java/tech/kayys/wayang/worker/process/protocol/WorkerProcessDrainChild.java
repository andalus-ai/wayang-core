package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Child fixture for the DRAIN/DRAINED protocol exchange. */
public final class WorkerProcessDrainChild {
    private WorkerProcessDrainChild() {
    }

    public static void main(String[] args) throws Exception {
        String mode = args.length == 0 ? "drained" : args[0];
        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String hello = reader.readLine();
            if (hello == null || !hello.contains("\\"HELLO\\"")) {
                return;
            }
            System.out.println("{\\"type\\":\\"READY\\",\\"description\\":{" +
                    "\\"protocolVersions\\":[\\"1.0\\"],\\"workerId\\":\\"drain-worker\\"," +
                    "\\"capabilities\\":[{\\"capabilityId\\":\\"math.solve\\",\\"versions\\":[\\"1.0.0\\"]," +
                    "\\"implementationId\\":\\"impl.test\\",\\"inputSchemaRef\\":\\"https://example.test/in.json\\"," +
                    "\\"outputSchemaRef\\":\\"https://example.test/out.json\\",\\"idempotent\\":true," +
                    "\\"cancellationSupported\\":false}],\\"features\\":[],\\"limits\\":{" +
                    "\\"maxRequestBytes\\":4096,\\"maxResponseBytes\\":4096,\\"maxConcurrency\\":1}}}");
            System.out.flush();
            String drain = reader.readLine();
            if (drain == null || !drain.contains("\\"DRAIN\\"")) {
                return;
            }
            if ("no-ack".equals(mode)) {
                return;
            }
            System.out.println("bad-ack".equals(mode) ? "{\\"type\\":\\"READY\\"}" : "{\\"type\\":\\"DRAINED\\"}");
            System.out.flush();
            while (reader.readLine() != null) {
                // Wait for host to close stdin after accepting DRAINED.
            }
        }
    }
}
