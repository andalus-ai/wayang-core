package tech.kayys.wayang.worker.process.diagnostics;

import java.io.IOException;
import java.io.OutputStream;
import java.util.Objects;

/**
 * A fixed-capacity byte ring for draining a worker's stderr without allowing
 * diagnostics to consume unbounded memory.
 *
 * <p>The buffer retains the newest bytes. Callers must treat snapshots as
 * sensitive operator diagnostics and must not forward them to workflow users
 * or include them in protocol responses.</p>
 */
public final class BoundedDiagnosticBuffer extends OutputStream {
    private final byte[] ring;
    private int next;
    private int retained;
    private long totalWritten;

    public BoundedDiagnosticBuffer(int capacity) {
        if (capacity < 0) {
            throw new IllegalArgumentException("capacity must not be negative");
        }
        this.ring = new byte[capacity];
    }

    @Override
    public synchronized void write(int value) {
        totalWritten++;
        if (ring.length == 0) {
            return;
        }
        ring[next] = (byte) value;
        next = (next + 1) % ring.length;
        retained = Math.min(retained + 1, ring.length);
    }

    @Override
    public synchronized void write(byte[] bytes, int offset, int length) throws IOException {
        Objects.requireNonNull(bytes, "bytes");
        Objects.checkFromIndexSize(offset, length, bytes.length);
        for (int i = 0; i < length; i++) {
            write(bytes[offset + i]);
        }
    }

    /** Returns a copy of retained bytes, oldest first. */
    public synchronized byte[] snapshot() {
        byte[] result = new byte[retained];
        if (retained == 0) {
            return result;
        }
        int start = retained == ring.length ? next : 0;
        for (int i = 0; i < retained; i++) {
            result[i] = ring[(start + i) % ring.length];
        }
        return result;
    }

    public synchronized long totalWritten() {
        return totalWritten;
    }

    public int capacity() {
        return ring.length;
    }
}
