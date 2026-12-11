package tech.kayys.wayang.worker.process.session;

/** Observable lifecycle states for a supervised local worker process. */
public enum WorkerProcessSessionState {
    STARTING,
    READY,
    DRAINING,
    UNHEALTHY,
    STOPPED
}
