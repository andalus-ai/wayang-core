package tech.kayys.wayang.worker.process.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.junit.jupiter.api.Test;

class WorkerProcessOutputPumpTest {
    @Test
    void publishesFramesInOrderThenEof() throws Exception {
        var input = new ByteArrayInputStream("{\"type\":\"READY\"}\n{\"type\":\"RESULT\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        try (var pump = new WorkerProcessOutputPump(input, 128, 2, "stdout-test")) {
            assertEquals("{\"type\":\"READY\"}", pump.nextEvent(Duration.ofSeconds(1)).frame());
            assertEquals("{\"type\":\"RESULT\"}", pump.nextEvent(Duration.ofSeconds(1)).frame());
            assertEquals(WorkerProcessOutputEvent.Kind.EOF, pump.nextEvent(Duration.ofSeconds(1)).kind());
        }
    }

    @Test
    void malformedFrameIsTerminalFailure() throws Exception {
        var input = new ByteArrayInputStream("not-json\n{\"type\":\"READY\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        try (var pump = new WorkerProcessOutputPump(input, 128, 2, "stdout-failure-test")) {
            var event = pump.nextEvent(Duration.ofSeconds(1));
            assertEquals(WorkerProcessOutputEvent.Kind.FAILURE, event.kind());
            assertInstanceOf(WorkerFrameException.class, event.failure());
            assertNull(pump.nextEvent(Duration.ofMillis(50)));
        }
    }

    @Test
    void appliesQueueBackpressureWithoutLosingFrames() throws Exception {
        var input = new ByteArrayInputStream("{\"a\":1}\n{\"b\":2}\n"
                .getBytes(StandardCharsets.UTF_8));
        try (var pump = new WorkerProcessOutputPump(input, 64, 1, "stdout-bounded-test")) {
            assertEquals("{\"a\":1}", pump.nextEvent(Duration.ofSeconds(1)).frame());
            assertEquals("{\"b\":2}", pump.nextEvent(Duration.ofSeconds(1)).frame());
            assertEquals(WorkerProcessOutputEvent.Kind.EOF, pump.nextEvent(Duration.ofSeconds(1)).kind());
        }
    }
}
