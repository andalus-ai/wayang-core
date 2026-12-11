package tech.kayys.wayang.worker.process.diagnostics;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.Test;

class WorkerProcessErrorPumpTest {
    @Test
    void drainsAllBytesWhileRingRetainsOnlyNewest() throws Exception {
        var diagnostics = new BoundedDiagnosticBuffer(4);
        var input = new ByteArrayInputStream("warning:worker".getBytes(StandardCharsets.UTF_8));
        try (var pump = new WorkerProcessErrorPump(input, diagnostics, "stderr-test")) {
            assertTrue(pump.await(Duration.ofSeconds(1)));
            assertEquals("rker", new String(diagnostics.snapshot(), StandardCharsets.UTF_8));
            assertEquals(14, diagnostics.totalWritten());
            assertNull(pump.failure());
        }
    }
}
