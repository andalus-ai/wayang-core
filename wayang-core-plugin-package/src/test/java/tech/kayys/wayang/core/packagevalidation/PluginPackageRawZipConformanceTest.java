package tech.kayys.wayang.core.packagevalidation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Byte-crafted ZIP conformance cases that cannot be expressed with the JDK
 * ZipOutputStream API. These fixtures deliberately control local headers,
 * central-directory metadata and end-of-central-directory records.
 */
class PluginPackageRawZipConformanceTest {
    private static final String INDEX = PluginPackageValidator.INDEX_PATH;
    private static final byte[] INDEX_BYTES = "{}".getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path temporaryDirectory;

    @Test
    void rejectsDuplicateCentralDirectoryNames() throws Exception {
        byte[] archive = zip(List.of(
                Entry.regular(INDEX, bytes("first")),
                Entry.regular(INDEX, bytes("second"))));
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DUPLICATE_ARCHIVE_ENTRY"), result.diagnostics().toString());
    }

    @Test
    void rejectsUnixSymbolicLinkEntryMetadata() throws Exception {
        byte[] archive = zip(List.of(new Entry(INDEX, bytes("target"), 0, 0, 0120777, null)));
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "NON_REGULAR_ARCHIVE_ENTRY"), result.diagnostics().toString());
    }

    @Test
    void rejectsEncryptedEntryFlagBeforeReadingPayload() throws Exception {
        byte[] archive = zip(List.of(new Entry(INDEX, INDEX_BYTES, 0x0001, 0, 0100644, null)));
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ENCRYPTED_ARCHIVE_ENTRY"), result.diagnostics().toString());
    }

    @Test
    void rejectsUnsupportedCompressionMethod() throws Exception {
        byte[] archive = zip(List.of(new Entry(INDEX, INDEX_BYTES, 0, 99, 0100644, null)));
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "UNSUPPORTED_COMPRESSION_METHOD"), result.diagnostics().toString());
    }

    @Test
    void rejectsTruncatedEndOfCentralDirectoryRecord() throws Exception {
        byte[] complete = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        byte[] truncated = java.util.Arrays.copyOf(complete, complete.length - 8);
        var result = validate(truncated);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsCrcMismatchInPackageIndexBytes() throws Exception {
        long actualCrc = crc(INDEX_BYTES);
        byte[] archive = zip(List.of(
                new Entry(INDEX, INDEX_BYTES, 0, 0, 0100644, actualCrc ^ 0x01L)));
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CRC_MISMATCH"), result.diagnostics().toString());
    }

    private PackageValidationResult validate(byte[] bytes) throws Exception {
        Path archive = Files.createTempFile(temporaryDirectory, "raw-zip-", ".zip");
        Files.write(archive, bytes);
        return new PluginPackageValidator().validate(archive);
    }

    private static boolean hasCode(PackageValidationResult result, String code) {
        return result.diagnostics().stream().anyMatch(d -> d.code().equals(code));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private static long crc(byte[] bytes) {
        CRC32 crc = new CRC32();
        crc.update(bytes);
        return crc.getValue();
    }

    private static byte[] zip(List<Entry> entries) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        List<Integer> localOffsets = new ArrayList<>(entries.size());

        for (Entry entry : entries) {
            byte[] name = entry.name().getBytes(StandardCharsets.UTF_8);
            long crc = entry.crcOverride() == null ? crc(entry.data()) : entry.crcOverride();
            int offset = output.size();
            localOffsets.add(offset);

            writeInt(output, 0x04034b50L);
            writeShort(output, 20);
            writeShort(output, entry.flags());
            writeShort(output, entry.method());
            writeShort(output, 0);
            writeShort(output, 0);
            writeInt(output, crc);
            writeInt(output, entry.data().length);
            writeInt(output, entry.data().length);
            writeShort(output, name.length);
            writeShort(output, 0);
            output.write(name);
            output.write(entry.data());
        }

        int centralOffset = output.size();
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            byte[] name = entry.name().getBytes(StandardCharsets.UTF_8);
            long crc = entry.crcOverride() == null ? crc(entry.data()) : entry.crcOverride();

            writeInt(output, 0x02014b50L);
            writeShort(output, (3 << 8) | 20);
            writeShort(output, 20);
            writeShort(output, entry.flags());
            writeShort(output, entry.method());
            writeShort(output, 0);
            writeShort(output, 0);
            writeInt(output, crc);
            writeInt(output, entry.data().length);
            writeInt(output, entry.data().length);
            writeShort(output, name.length);
            writeShort(output, 0);
            writeShort(output, 0);
            writeShort(output, 0);
            writeShort(output, 0);
            writeInt(output, ((long) entry.unixMode()) << 16);
            writeInt(output, localOffsets.get(i));
            output.write(name);
        }

        int centralSize = output.size() - centralOffset;
        writeInt(output, 0x06054b50L);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, entries.size());
        writeShort(output, entries.size());
        writeInt(output, centralSize);
        writeInt(output, centralOffset);
        writeShort(output, 0);
        return output.toByteArray();
    }

    private static void writeShort(ByteArrayOutputStream output, int value) {
        output.write(value & 0xff);
        output.write((value >>> 8) & 0xff);
    }

    private static void writeInt(ByteArrayOutputStream output, long value) {
        output.write((int) value & 0xff);
        output.write((int) (value >>> 8) & 0xff);
        output.write((int) (value >>> 16) & 0xff);
        output.write((int) (value >>> 24) & 0xff);
    }

    private record Entry(String name, byte[] data, int flags, int method,
                         int unixMode, Long crcOverride) {
        private static Entry regular(String name, byte[] data) {
            return new Entry(name, data, 0, 0, 0100644, null);
        }
    }
}
