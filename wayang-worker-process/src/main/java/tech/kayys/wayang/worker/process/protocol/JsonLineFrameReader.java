package tech.kayys.wayang.worker.process.protocol;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Reads bounded UTF-8 JSON object frames terminated by LF.
 *
 * <p>The reader enforces transport framing and UTF-8 validity, not JSON
 * syntax or JSON Schema validity. Those checks belong to the protocol codec.
 * EOF between frames returns {@code null}; EOF inside a frame is an error.</p>
 */
public final class JsonLineFrameReader {
    private final InputStream input;
    private final int maxFrameBytes;

    public JsonLineFrameReader(InputStream input, int maxFrameBytes) {
        Objects.requireNonNull(input, "input");
        if (maxFrameBytes < 2) {
            throw new IllegalArgumentException("maxFrameBytes must be at least 2");
        }
        this.input = input instanceof BufferedInputStream ? input : new BufferedInputStream(input);
        this.maxFrameBytes = maxFrameBytes;
    }

    /**
     * @return the next frame without its line terminator, or {@code null} at
     *         clean EOF between frames
     * @throws WorkerFrameException if the frame is malformed or exceeds the limit
     */
    public String readFrame() throws IOException {
        byte[] frame = new byte[maxFrameBytes];
        int length = 0;
        while (true) {
            int next = input.read();
            if (next == -1) {
                if (length == 0) {
                    return null;
                }
                throw new WorkerFrameException("EOF before JSONL frame terminator");
            }
            if (next == '\n') {
                break;
            }
            if (length == maxFrameBytes) {
                throw new WorkerFrameException("JSONL frame exceeds " + maxFrameBytes + " bytes");
            }
            frame[length++] = (byte) next;
        }

        if (length > 0 && frame[length - 1] == '\r') {
            length--;
        }
        if (length == 0) {
            throw new WorkerFrameException("Blank JSONL frames are not allowed");
        }
        if (length >= 3 && (frame[0] & 0xff) == 0xef && (frame[1] & 0xff) == 0xbb
                && (frame[2] & 0xff) == 0xbf) {
            throw new WorkerFrameException("UTF-8 BOM is not allowed");
        }
        for (int i = 0; i < length; i++) {
            if (frame[i] == '\r') {
                throw new WorkerFrameException("Carriage return is only allowed before LF");
            }
        }

        final String decoded;
        try {
            decoded = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(frame, 0, length)).toString();
        } catch (CharacterCodingException e) {
            throw new WorkerFrameException("Frame is not valid UTF-8", e);
        }

        String trimmed = decoded.trim();
        if (trimmed.length() < 2 || trimmed.charAt(0) != '{'
                || trimmed.charAt(trimmed.length() - 1) != '}') {
            throw new WorkerFrameException("Frame must be a JSON object");
        }
        return decoded;
    }
}
