package tech.kayys.wayang.worker.process.session;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class WorkerProcessSessionLifecycleTest {
    @Test
    void followsStartupReadyDrainAndStop() {
        var lifecycle = new WorkerProcessSessionLifecycle();
        assertEquals(WorkerProcessSessionState.STARTING, lifecycle.state());
        lifecycle.transitionTo(WorkerProcessSessionState.READY);
        lifecycle.transitionTo(WorkerProcessSessionState.DRAINING);
        lifecycle.transitionTo(WorkerProcessSessionState.STOPPED);
        assertEquals(WorkerProcessSessionState.STOPPED, lifecycle.state());
    }

    @Test
    void unhealthySessionCanOnlyStop() {
        var lifecycle = new WorkerProcessSessionLifecycle();
        lifecycle.transitionTo(WorkerProcessSessionState.UNHEALTHY);
        assertThrows(IllegalStateException.class,
                () -> lifecycle.transitionTo(WorkerProcessSessionState.READY));
        lifecycle.transitionTo(WorkerProcessSessionState.STOPPED);
        assertThrows(IllegalStateException.class,
                () -> lifecycle.transitionTo(WorkerProcessSessionState.READY));
    }
}
