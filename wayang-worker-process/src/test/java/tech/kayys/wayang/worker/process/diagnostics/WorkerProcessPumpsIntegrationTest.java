package tech.kayys.wayang.worker.process.diagnostics;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.launch.WorkerProcessLauncher;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputPump;

class WorkerProcessPumpsIntegrationTest {
    @Test
    void concurrentlyDrainsBothChildPipesWithoutDeadlock() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        var configuration = new WorkerProcessConfiguration(
                java,
                List.of("-cp", System.getProperty("java.class.path"), WorkerProcessPumpChild.class.getName()),
                null,
                Map.of("LANG", "C"),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofMillis(200),
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                4096,
                64);

        Process process = new WorkerProcessLauncher().launch(configuration);
        var diagnostics = new BoundedDiagnosticBuffer(64);
        try (var stdout = new WorkerProcessOutputPump(process.getInputStream(), 4096, 4, "worker-stdout-test");
                var stderr = new WorkerProcessErrorPump(process.getErrorStream(), diagnostics, "worker-stderr-test")) {
            assertEquals("{\"type\":\"READY\"}", stdout.nextEvent(Duration.ofSeconds(5)).frame());
            assertEquals("{\"type\":\"RESULT\"}", stdout.nextEvent(Duration.ofSeconds(5)).frame());
            assertEquals(WorkerProcessOutputEvent.Kind.EOF,
                    stdout.nextEvent(Duration.ofSeconds(5)).kind());
            assertTrue(process.waitFor(10, TimeUnit.SECONDS), "worker process should exit");
            assertEquals(0, process.exitValue());
            assertTrue(stderr.await(Duration.ofSeconds(2)), "stderr pump should reach EOF");
            assertEquals(128L * 8192L, diagnostics.totalWritten());
            assertEquals(64, diagnostics.snapshot().length);
            assertNull(stderr.failure());
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                assertTrue(process.waitFor(5, TimeUnit.SECONDS));
            }
        }
    }
}
