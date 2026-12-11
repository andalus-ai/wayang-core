package tech.kayys.wayang.worker.process.protocol;

import java.io.IOException;
import java.util.Objects;

/** One ordered event emitted by the worker stdout pump. */
public record WorkerProcessOutputEvent(Kind kind, String frame, IOException failure) {
    public enum Kind { FRAME, EOF, FAILURE }

    public WorkerProcessOutputEvent {
        Objects.requireNonNull(kind, "kind");
        if (kind == Kind.FRAME && frame == null) {
            throw new IllegalArgumentException("FRAME requires a frame");
        }
        if (kind != Kind.FRAME && frame != null) {
            throw new IllegalArgumentException("Only FRAME may carry frame data");
        }
        if (kind == Kind.FAILURE && failure == null) {
            throw new IllegalArgumentException("FAILURE requires an exception");
        }
        if (kind != Kind.FAILURE && failure != null) {
            throw new IllegalArgumentException("Only FAILURE may carry an exception");
        }
    }

    public static WorkerProcessOutputEvent frame(String value) {
        return new WorkerProcessOutputEvent(Kind.FRAME, Objects.requireNonNull(value), null);
    }

    public static WorkerProcessOutputEvent eof() {
        return new WorkerProcessOutputEvent(Kind.EOF, null, null);
    }

    public static WorkerProcessOutputEvent failure(IOException cause) {
        return new WorkerProcessOutputEvent(Kind.FAILURE, null, Objects.requireNonNull(cause));
    }
}
