package tech.kayys.wayang.worker.process.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import tech.kayys.wayang.worker.process.launch.WorkerProcessConfiguration;
import tech.kayys.wayang.worker.process.session.WorkerProcessSession;
import tech.kayys.wayang.worker.process.session.WorkerProcessSessionState;

class WorkerProcessInvokerTest {
    @Test
    void returnsValidatedSuccessAndLeavesSessionReady() throws Exception {
        try (WorkerProcessSession session = ready("success", Duration.ofSeconds(3))) {
            WorkerProcessInvocationResult result = new WorkerProcessInvoker().invoke(session, expected(), request());
            assertTrue(result.succeeded());
            assertEquals("inv-1", result.invocationId());
            assertTrue(result.responseJson().contains("\"value\":42"));
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void returnsStructuredFailureAsKnownOutcome() throws Exception {
        try (WorkerProcessSession session = ready("failure", Duration.ofSeconds(3))) {
            WorkerProcessInvocationResult result = new WorkerProcessInvoker().invoke(session, expected(), request());
            assertFalse(result.succeeded());
            assertEquals("IMPLEMENTATION_FAILED", result.errorCode());
            assertFalse(result.retryable());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void mismatchedInvocationIdIsUnknownAndReapsWorker() throws Exception {
        WorkerProcessSession session = ready("wrong-id", Duration.ofSeconds(3));
        WorkerProcessInvocationException failure = assertThrows(WorkerProcessInvocationException.class,
                () -> new WorkerProcessInvoker().invoke(session, expected(), request()));
        assertTrue(failure.outcomeUnknown());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void malformedResultIsUnknownAndReapsWorker() throws Exception {
        WorkerProcessSession session = ready("malformed", Duration.ofSeconds(3));
        WorkerProcessInvocationException failure = assertThrows(WorkerProcessInvocationException.class,
                () -> new WorkerProcessInvoker().invoke(session, expected(), request()));
        assertTrue(failure.outcomeUnknown());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void timeoutIsUnknownAndReapsWorker() throws Exception {
        WorkerProcessSession session = ready("silent", Duration.ofMillis(250));
        WorkerProcessInvocationException failure = assertThrows(WorkerProcessInvocationException.class,
                () -> new WorkerProcessInvoker().invoke(session, expected(), request()));
        assertTrue(failure.outcomeUnknown());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void requestDeadlineExpiryAfterDispatchIsUnknownAndReapsWorker() throws Exception {
        WorkerProcessSession session = ready("deadline", Duration.ofSeconds(3));
        WorkerProcessInvocationException failure = assertThrows(WorkerProcessInvocationException.class,
                () -> new WorkerProcessInvoker().invoke(session, expected(), request(Duration.ofMillis(100))));
        assertTrue(failure.outcomeUnknown());
        assertTrue(failure.getMessage().contains("deadline expired"));
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void interruptedSynchronousInvocationIsUnknownAndRestoresInterruptFlag() throws Exception {
        WorkerProcessSession session = ready("silent", Duration.ofSeconds(10));
        CountDownLatch invoking = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Boolean> interruptRestored = new AtomicReference<>(false);
        Thread caller = new Thread(() -> {
            invoking.countDown();
            try {
                new WorkerProcessInvoker().invoke(session, expected(), request());
            } catch (Throwable thrown) {
                failure.set(thrown);
                interruptRestored.set(Thread.currentThread().isInterrupted());
            }
        });

        caller.start();
        assertTrue(invoking.await(1, java.util.concurrent.TimeUnit.SECONDS));
        Thread.sleep(100);
        caller.interrupt();
        caller.join(3_000);

        assertFalse(caller.isAlive(), "interrupted invocation caller should finish promptly");
        assertInstanceOf(WorkerProcessInvocationException.class, failure.get());
        WorkerProcessInvocationException invocationFailure = (WorkerProcessInvocationException) failure.get();
        assertTrue(invocationFailure.outcomeUnknown());
        assertInstanceOf(InterruptedException.class, invocationFailure.getCause());
        assertTrue(interruptRestored.get());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    @Test
    void interruptingHandleWaitDoesNotInterruptOrCancelInvocation() throws Exception {
        try (WorkerProcessSession session = ready("delayed-success", Duration.ofSeconds(3))) {
            WorkerProcessInvocationHandle handle = new WorkerProcessInvoker().start(session, expected(), request());
            CountDownLatch waiting = new CountDownLatch(1);
            AtomicReference<Throwable> waitFailure = new AtomicReference<>();
            Thread waiter = new Thread(() -> {
                waiting.countDown();
                try {
                    handle.await();
                } catch (Throwable thrown) {
                    waitFailure.set(thrown);
                }
            });

            waiter.start();
            assertTrue(waiting.await(1, java.util.concurrent.TimeUnit.SECONDS));
            Thread.sleep(50);
            waiter.interrupt();
            waiter.join(1_000);

            assertFalse(waiter.isAlive(), "interrupted waiter should finish promptly");
            assertInstanceOf(InterruptedException.class, waitFailure.get());
            assertFalse(handle.isDone(), "waiter interruption must not cancel worker execution");

            WorkerProcessInvocationResult result = handle.await(Duration.ofSeconds(3));
            assertTrue(result.succeeded());
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void invocationCannotChangeResolvedImplementation() throws Exception {
        try (WorkerProcessSession session = ready("success", Duration.ofSeconds(3))) {
            String mismatched = request().replace("impl.test", "impl.other");
            assertThrows(WorkerProcessProtocolException.class,
                    () -> new WorkerProcessInvoker().invoke(session, expected(), mismatched));
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void rejectsRequestLargerThanWorkerAdvertisedLimitBeforeSending() throws Exception {
        try (WorkerProcessSession session = ready("success", Duration.ofSeconds(3))) {
            String oversized = request().replace("\"inputs\":{}",
                    "\"inputs\":{\"payload\":{\"type\":\"string\",\"schemaVersion\":\"1.0\",\"value\":\""
                            + "x".repeat(5000) + "\"}}");
            assertThrows(WorkerProcessProtocolException.class,
                    () -> new WorkerProcessInvoker().invoke(session, expected(), oversized));
            assertEquals(WorkerProcessSessionState.READY, session.state());
        }
    }

    @Test
    void rejectsResponseLargerThanWorkerAdvertisedLimitAsUnknownOutcome() throws Exception {
        WorkerProcessSession session = ready("response-limit", Duration.ofSeconds(3));
        WorkerProcessInvocationException failure = assertThrows(WorkerProcessInvocationException.class,
                () -> new WorkerProcessInvoker().invoke(session, expected(), request()));
        assertTrue(failure.outcomeUnknown());
        assertEquals(WorkerProcessSessionState.STOPPED, session.state());
        assertFalse(session.isAlive());
    }

    private static WorkerProcessSession ready(String mode, Duration invocationTimeout) throws Exception {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        Path java = Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toAbsolutePath();
        WorkerProcessConfiguration configuration = new WorkerProcessConfiguration(java,
                List.of("-cp", System.getProperty("java.class.path"),
                        WorkerProcessInvocationChild.class.getName(), mode),
                null, Map.of("LANG", "C"), Duration.ofSeconds(3), invocationTimeout,
                Duration.ofMillis(100), Duration.ofMillis(100), Duration.ofSeconds(1), 4096, 128);
        WorkerProcessSession session = WorkerProcessSession.start(configuration);
        new WorkerProcessHandshake().perform(session, expected());
        return session;
    }

    private static WorkerProcessExpectation expected() {
        return new WorkerProcessExpectation("wayang-host", "test-worker", "math.solve",
                "1.0.0", "impl.test", List.of());
    }

    private static String request() {
        return request(Duration.ofSeconds(10));
    }

    private static String request(Duration deadlineFromNow) {
        return """
                {"protocolVersion":"1.0","invocationId":"inv-1","capabilityId":"math.solve",
                 "capabilityVersion":"1.0.0","implementationId":"impl.test","inputs":{},
                 "deadline":"%s","cancellationToken":"cancel-1","context":{"tenantId":"tenant-test"}}
                """.formatted(Instant.now().plus(deadlineFromNow)).replace("\n", "");
    }
}
