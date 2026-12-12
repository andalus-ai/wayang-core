package tech.kayys.wayang.worker.process.diagnostics;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class BoundedDiagnosticBufferTest {
    @Test
    void retainsNewestBytesInOrderAndTracksTotal() throws Exception {
        var buffer = new BoundedDiagnosticBuffer(5);
        buffer.write("abc".getBytes(StandardCharsets.UTF_8));
        buffer.write("defg".getBytes(StandardCharsets.UTF_8));

        assertEquals("cdefg", new String(buffer.snapshot(), StandardCharsets.UTF_8));
        assertEquals(7, buffer.totalWritten());
        assertEquals(5, buffer.capacity());
    }

    @Test
    void zeroCapacityStillDrainsAndCounts() throws Exception {
        var buffer = new BoundedDiagnosticBuffer(0);
        buffer.write("diagnostic".getBytes(StandardCharsets.UTF_8));

        assertEquals(0, buffer.snapshot().length);
        assertEquals(10, buffer.totalWritten());
    }

    @Test
    void rejectsInvalidRanges() {
        var buffer = new BoundedDiagnosticBuffer(4);
        assertThrows(IndexOutOfBoundsException.class, () -> buffer.write(new byte[2], 1, 2));
    }
}
