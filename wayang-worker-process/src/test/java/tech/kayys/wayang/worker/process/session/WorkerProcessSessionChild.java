package tech.kayys.wayang.worker.process.session;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/** Child process fixture that emits a frame and exits after host stdin closes. */
public final class WorkerProcessSessionChild {
    private WorkerProcessSessionChild() {
    }

    public static void main(String[] args) throws Exception {
        byte[] noise = new byte[8192];
        for (int i = 0; i < 16; i++) {
            System.err.write(noise);
        }
        System.err.flush();
        System.out.println("{\"type\":\"HELLO\",\"workerId\":\"test-worker\"}");
        System.out.flush();

        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            while (reader.readLine() != null) {
                // This fixture only needs to remain alive until the host closes stdin.
            }
        }
    }
}
