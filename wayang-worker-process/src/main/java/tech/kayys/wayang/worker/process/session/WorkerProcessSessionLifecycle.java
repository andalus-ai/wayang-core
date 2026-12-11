package tech.kayys.wayang.worker.process.session;

import java.util.Objects;

/**
 * Small, thread-safe lifecycle state machine; it does not own or terminate a process.
 * Process supervision and protocol handshake remain responsibilities of the session host.
 */
public final class WorkerProcessSessionLifecycle {
    private WorkerProcessSessionState state = WorkerProcessSessionState.STARTING;

    public synchronized WorkerProcessSessionState state() {
        return state;
    }

    public synchronized void transitionTo(WorkerProcessSessionState next) {
        Objects.requireNonNull(next, "next");
        if (!allowed(state, next)) {
            throw new IllegalStateException("Invalid worker session transition: " + state + " -> " + next);
        }
        state = next;
    }

    private static boolean allowed(WorkerProcessSessionState current, WorkerProcessSessionState next) {
        return switch (current) {
            case STARTING -> next == WorkerProcessSessionState.READY
                    || next == WorkerProcessSessionState.UNHEALTHY
                    || next == WorkerProcessSessionState.STOPPED;
            case READY -> next == WorkerProcessSessionState.DRAINING
                    || next == WorkerProcessSessionState.UNHEALTHY
                    || next == WorkerProcessSessionState.STOPPED;
            case DRAINING -> next == WorkerProcessSessionState.UNHEALTHY
                    || next == WorkerProcessSessionState.STOPPED;
            case UNHEALTHY -> next == WorkerProcessSessionState.STOPPED;
            case STOPPED -> false;
        };
    }
}
