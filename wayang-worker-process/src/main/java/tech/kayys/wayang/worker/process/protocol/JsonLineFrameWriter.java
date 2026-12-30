package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Writes one-line UTF-8 JSON object frames using LF terminators.
 *
 * <p>This class validates framing shape only. A protocol codec must serialize
 * valid JSON and validate the corresponding logical schema before writing.</p>
 */
public final class JsonLineFrameWriter {
    private final OutputStream output;
    private final int maxFrameBytes;

    public JsonLineFrameWriter(OutputStream output, int maxFrameBytes) {
        Objects.requireNonNull(output, "output");
        if (maxFrameBytes < 2) {
            throw new IllegalArgumentException("maxFrameBytes must be at least 2");
        }
        this.output = output instanceof BufferedOutputStream ? output : new BufferedOutputStream(output);
        this.maxFrameBytes = maxFrameBytes;
    }

    /**
     * Writes and flushes exactly one frame.
     *
     * @throws WorkerFrameException if the supplied text is not a single-line
     *         JSON-object-shaped frame or exceeds the configured byte limit
     */
    public synchronized void writeFrame(String jsonObject) throws IOException {
        Objects.requireNonNull(jsonObject, "jsonObject");
        if (jsonObject.indexOf('\n') >= 0 || jsonObject.indexOf('\r') >= 0) {
            throw new WorkerFrameException("JSONL frame must not contain line breaks");
        }
        if (!jsonObject.isEmpty() && jsonObject.charAt(0) == '\ufeff') {
            throw new WorkerFrameException("UTF-8 BOM is not allowed");
        }
        String trimmed = jsonObject.trim();
        if (trimmed.length() < 2 || trimmed.charAt(0) != '{'
                || trimmed.charAt(trimmed.length() - 1) != '}') {
            throw new WorkerFrameException("Frame must be a JSON object");
        }
        byte[] bytes = jsonObject.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxFrameBytes) {
            throw new WorkerFrameException("JSONL frame exceeds " + maxFrameBytes + " bytes");
        }
        output.write(bytes);
        output.write('\n');
        output.flush();
    }
}
