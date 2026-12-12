package tech.kayys.wayang.worker.process.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;
import tech.kayys.wayang.worker.process.session.WorkerProcessSessionState;

class WorkerProcessHandshakeTest {
    @Test
    void completesHandshakeForExactAdvertisedImplementation() throws Exception {
        try (WorkerProcessSession session = start("valid", Duration.ofSeconds(5))) {
            WorkerProcessDescription description = new WorkerProcessHandshake().perform(session, expected());
            assertEquals("test-worker", description.workerId());
            assertEquals(WorkerProcessSessionState.READY, session.state());
            assertEquals("impl.test", description.capabilities().get(0).implementationId());
        }
    }

    @Test
    void rejectsWrongImplementationAndReapsWorker() throws Exception {
        WorkerProcessSession session = start("wrong-implementation", Duration.ofSeconds(5));
        assertThrows(WorkerProcessProtocolException.class,
                () -> new WorkerProcessHandshake().perform(session, expected()));
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void rejectsMalformedJsonAndReapsWorker() throws Exception {
        WorkerProcessSession session = start("malformed", Duration.ofSeconds(5));
        assertThrows(WorkerProcessProtocolException.class,
                () -> new WorkerProcessHandshake().perform(session, expected()));
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void enforcesStartupDeadlineAndReapsSilentWorker() throws Exception {
        WorkerProcessSession session = start("silent", Duration.ofMillis(250));
        assertThrows(WorkerProcessProtocolException.class,
                () -> new WorkerProcessHandshake().perform(session, expected()));
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void rejectsMissingRequiredFeature() throws Exception {
        try (WorkerProcessSession session = start("valid", Duration.ofSeconds(5))) {
            WorkerProcessExpectation missingFeature = new WorkerProcessExpectation(
                    "wayang-host", "test-worker", "math.solve", "1.0.0", "impl.test", List.of("stream.v1"));
            assertThrows(WorkerProcessProtocolException.class,
                    () -> new WorkerProcessHandshake().perform(session, missingFeature));
            assertEquals(WorkerProcessSessionState.STOPPED, session.state());
            assertFalse(session.isAlive());
        }
    }

    private static WorkerProcessExpectation expected() {
        return new WorkerProcessExpectation("wayang-host", "test-worker", "math.solve",
                "1.0.0", "impl.test", List.of("cancel.v1"));
    }

    private static WorkerProcessSession start(String mode, Duration startupTimeout) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java")
                .toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(
                java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessHandshakeChild.class.getName(), mode),
                null,
                Map.of("LANG", "C"),
                startupTimeout,
                Duration.ofSeconds(5),
                Duration.ofMillis(100),
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                4096,
                128);
        return WorkerProcessSession.start(configuration);
    }
}
