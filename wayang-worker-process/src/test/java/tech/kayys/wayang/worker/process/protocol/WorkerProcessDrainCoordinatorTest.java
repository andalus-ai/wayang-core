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

class WorkerProcessDrainCoordinatorTest {
    @Test
    void completesValidatedDrainAndReapsWorker() throws Exception {
        WorkerProcessSession session = ready("drained");
        WorkerProcessDrainResult result = new WorkerProcessDrainCoordinator()
                .drain(session, Duration.ofSeconds(2));
        assertTrue(result.drained());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void rejectsNewInvocationsAfterDrainAndReapsWorkerWithoutAcknowledgement() throws Exception {
        WorkerProcessSession session = ready("no-ack");
        WorkerProcessDrainResult result = new WorkerProcessDrainCoordinator()
                .drain(session, Duration.ofSeconds(2));
        assertFalse(result.drained());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
        assertThrows(IllegalStateException.class, session::beginInvocation);
    }

    @Test
    void rejectsInvalidDrainAcknowledgement() throws Exception {
        WorkerProcessSession session = ready("bad-ack");
        WorkerProcessDrainResult result = new WorkerProcessDrainCoordinator()
                .drain(session, Duration.ofSeconds(2));
        assertFalse(result.drained());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    private static WorkerProcessSession ready(String mode) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessDrainChild.class.getName(), mode),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofSeconds(3),
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofSeconds(1), 4096, 128);
        WorkerProcessSession session = WorkerProcessSession.start(configuration);
        new WorkerProcessHandshake().perform(session, new WorkerProcessExpectation(
                "wayang-host", "drain-worker", "math.solve", "1.0.0", "impl.test", List.of()));
        return session;
    }
}
