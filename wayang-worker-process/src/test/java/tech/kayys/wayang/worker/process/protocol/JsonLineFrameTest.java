package tech.kayys.wayang.worker.process.protocol;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

class JsonLineFrameTest {
    @Test
    void readsLfAndCrLfFramesAndCleanEof() throws Exception {
        var input = new ByteArrayInputStream("{\"type\":\"HELLO\"}\r\n{\"type\":\"DRAIN\"}\n"
                .getBytes(StandardCharsets.UTF_8));
        var reader = new JsonLineFrameReader(input, 128);

        assertEquals("{\"type\":\"HELLO\"}", reader.readFrame());
        assertEquals("{\"type\":\"DRAIN\"}", reader.readFrame());
        assertNull(reader.readFrame());
    }

    @Test
    void rejectsBlankAndUnterminatedFrames() {
        assertThrows(WorkerFrameException.class,
                () -> new JsonLineFrameReader(new ByteArrayInputStream("\n".getBytes(StandardCharsets.UTF_8)), 8)
                        .readFrame());
        assertThrows(WorkerFrameException.class,
                () -> new JsonLineFrameReader(new ByteArrayInputStream("{\"x\":1}".getBytes(StandardCharsets.UTF_8)), 8)
                        .readFrame());
    }

    @Test
    void rejectsOversizedFramesBeforeDecoding() {
        var input = new ByteArrayInputStream("{\"x\":12345}\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(WorkerFrameException.class, () -> new JsonLineFrameReader(input, 8).readFrame());
    }

    @Test
    void rejectsMalformedUtf8AndBom() {
        byte[] malformed = {(byte) 0xc3, (byte) 0x28, '\n'};
        assertThrows(WorkerFrameException.class,
                () -> new JsonLineFrameReader(new ByteArrayInputStream(malformed), 16).readFrame());
        byte[] bom = {(byte) 0xef, (byte) 0xbb, (byte) 0xbf, '{', '}', '\n'};
        assertThrows(WorkerFrameException.class,
                () -> new JsonLineFrameReader(new ByteArrayInputStream(bom), 16).readFrame());
    }

    @Test
    void writerEmitsUtf8AndLfAndEnforcesSingleLine() throws Exception {
        var output = new ByteArrayOutputStream();
        var writer = new JsonLineFrameWriter(output, 64);
        writer.writeFrame("{\"message\":\"café\"}");

        assertEquals("{\"message\":\"café\"}\n", output.toString(StandardCharsets.UTF_8));
        assertThrows(WorkerFrameException.class, () -> writer.writeFrame("{\"x\":1}\n"));
    }

    @Test
    void writerRejectsOversizedFrames() {
        var writer = new JsonLineFrameWriter(new ByteArrayOutputStream(), 8);
        assertThrows(WorkerFrameException.class, () -> writer.writeFrame("{\"long\":123}"));
    }
}
