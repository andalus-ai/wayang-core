package tech.kayys.wayang.worker.process.session;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.protocol.WorkerProcessOutputEvent;

class WorkerProcessSessionTest {
    @Test
    void ownsStreamsAndPerformsBoundedGracefulShutdown() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        var configuration = new WorkerProcessConfiguration(
                java,
                List.of("-cp", System.getProperty("java.class.path"), WorkerProcessSessionChild.class.getName()),
                null,
                Map.of("LANG", "C"),
                Duration.ofSeconds(5),
                Duration.ofSeconds(10),
                Duration.ofMillis(200),
                Duration.ofSeconds(2),
                Duration.ofSeconds(2),
                4096,
                128);

        try (var session = WorkerProcessSession.start(configuration)) {
            var hello = session.nextOutputEvent(Duration.ofSeconds(5));
            assertNotNull(hello);
            assertEquals(WorkerProcessOutputEvent.Kind.FRAME, hello.kind());
            assertTrue(hello.frame().contains("\"test-worker\""));
            session.markReady();
            assertEquals(WorkerProcessSessionState.READY, session.state());
            session.shutdown();
            assertEquals(16L * 8192L, session.diagnosticBytesReceived());
            assertEquals(WorkerProcessSessionState.STOPPED, session.state());
            assertFalse(session.isAlive());
            assertThrows(IllegalStateException.class, () -> session.sendFrame("{}"));
        }
    }

    @Test
    void unexpectedExitMarksSessionUnhealthy() throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        var configuration = new WorkerProcessConfiguration(
                java,
                List.of("-version"),
                null,
                Map.of("LANG", "C"),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofMillis(100),
                Duration.ofMillis(200),
                Duration.ofSeconds(1),
                4096,
                32);

        try (var session = WorkerProcessSession.start(configuration)) {
            assertTrue(session.awaitExit(Duration.ofSeconds(5)));
            assertEquals(WorkerProcessSessionState.UNHEALTHY, session.state());
            session.shutdown();
            assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        }
    }
}
