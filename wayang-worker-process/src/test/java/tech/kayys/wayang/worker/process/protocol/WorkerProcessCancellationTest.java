package tech.kayys.wayang.worker.process.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;
import tech.kayys.wayang.worker.process.session.WorkerProcessSessionState;

class WorkerProcessCancellationTest {
    @Test
    void confirmsCancellationOnlyAfterValidatedCancelledResult() throws Exception {
        try (WorkerProcessSession session = ready("ack")) {
            WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());
            WorkerProcessCancellationResult outcome = handle.cancel(Duration.ofSeconds(2));
            if (outcome != WorkerProcessCancellationResult.CONFIRMED) {
                try {
                    handle.await();
                } catch (java.util.concurrent.ExecutionException failure) {
                    fail("Cancellation invocation failed: " + failure.getCause(), failure.getCause());
                }
            }
            assertEquals(WorkerProcessCancellationResult.CONFIRMED, outcome);
            assertTrue(handle.isDone());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void reportsNotCancelledWhenWorkerCompletesNormally() throws Exception {
        try (WorkerProcessSession session = ready("success")) {
            WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());
            assertEquals(WorkerProcessCancellationResult.NOT_CANCELLED, handle.cancel(Duration.ofSeconds(2)));
            assertTrue(handle.isDone());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void ordinaryWorkerFailureIsNotMisclassifiedAsCancellation() throws Exception {
        try (WorkerProcessSession session = ready("failure")) {
            WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());

            assertEquals(WorkerProcessCancellationResult.NOT_CANCELLED, handle.cancel(Duration.ofSeconds(2)));

            WorkerProcessInvocationResult result = handle.await();
            assertFalse(result.succeeded());
            assertEquals("IMPLEMENTATION_FAILED", result.errorCode());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void callerWaitTimeoutDoesNotCancelTheRunningInvocation() throws Exception {
        try (WorkerProcessSession session = ready("slow-success")) {
            WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());

            assertThrows(TimeoutException.class, () -> handle.await(Duration.ofMillis(50)));
            assertFalse(handle.isDone());

            WorkerProcessInvocationResult result = handle.await();
            assertTrue(result.succeeded());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void forcedTerminationAfterCancellationGraceIsUnknownOutcome() throws Exception {
        WorkerProcessSession session = ready("ignore");
        WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());
        assertEquals(WorkerProcessCancellationResult.OUTCOME_UNKNOWN, handle.cancel(Duration.ofMillis(100)));
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void refusesCancellationWhenSelectedImplementationDoesNotAdvertiseIt() throws Exception {
        try (WorkerProcessSession session = ready("unsupported")) {
            assertThrows(WorkerProcessProtocolException.class,
                    () -> new WorkerProcessInvoker().start(session, expected(), request()));
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    private static WorkerProcessSession ready(String mode) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessCancellationChild.class.getName(), mode),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), Duration.ofSeconds(10),
                Duration.ofMillis(200), Duration.ofMillis(100), Duration.ofSeconds(1), 4096, 128);
        WorkerProcessSession session = WorkerProcessSession.start(configuration);
        new WorkerProcessHandshake().perform(session, expected());
        return session;
    }

    private static WorkerProcessExpectation expected() {
        return new WorkerProcessExpectation("wayang-host", "cancel-worker", "math.solve",
                "1.0.0", "impl.test", List.of());
    }

    private static String request() {
        return """
                {"protocolVersion":"1.0","invocationId":"inv-1","capabilityId":"math.solve",
                 "capabilityVersion":"1.0.0","implementationId":"impl.test","inputs":{},
                 "deadline":"%s","cancellationToken":"cancel-1","context":{"tenantId":"tenant-test"}}
                """.formatted(Instant.now().plusSeconds(20)).replace("\n", "");
    }
}
