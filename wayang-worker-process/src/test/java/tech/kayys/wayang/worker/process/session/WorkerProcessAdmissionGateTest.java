package tech.kayys.wayang.worker.process.session;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class WorkerProcessAdmissionGateTest {
    @Test
    void closesAdmissionAndWaitsForActiveInvocationLease() throws Exception {
        WorkerProcessAdmissionGate gate = new WorkerProcessAdmissionGate();
        gate.enter();
        Thread releaser = new Thread(() -> {
            try {
                Thread.sleep(50);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            gate.leave();
        });
        releaser.start();

        assertTrue(gate.closeAndAwaitIdle(Duration.ofSeconds(1)));
        releaser.join();
        assertEquals(0, gate.activeInvocations());
        assertFalse(gate.accepting());
        assertThrows(IllegalStateException.class, gate::enter);
    }

    @Test
    void rejectsConcurrentInvocationForSingleFlightSession() {
        WorkerProcessAdmissionGate gate = new WorkerProcessAdmissionGate();
        gate.enter();
        assertThrows(IllegalStateException.class, gate::enter);
        assertEquals(1, gate.activeInvocations());
        gate.leave();
    }

    @Test
    void timesOutWaitingForActiveInvocation() throws Exception {
        WorkerProcessAdmissionGate gate = new WorkerProcessAdmissionGate();
        gate.enter();
        assertFalse(gate.closeAndAwaitIdle(Duration.ofMillis(10)));
        gate.leave();
        assertFalse(gate.accepting());
    }
}
