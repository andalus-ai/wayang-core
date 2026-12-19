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

    @Test
    void rejectsLocalAndCentralFileNameMismatch() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        archive[30] = (byte) 'X';
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_CENTRAL_NAME_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsLocalAndCentralMethodMismatch() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        archive[8] = 8;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_CENTRAL_METHOD_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsLocalAndCentralCrcMismatch() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        archive[14] ^= 0x01;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_CENTRAL_CRC_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsLocalAndCentralGeneralPurposeFlagMismatch() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        archive[6] = 0x02;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_CENTRAL_FLAGS_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsLocalAndCentralSizeMismatch() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        archive[22] = 0x03;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_CENTRAL_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsTruncatedLocalHeader() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        byte[] truncated = java.util.Arrays.copyOf(archive, 18);
        var result = validate(truncated);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_INVALID") || hasCode(result, "LOCAL_HEADER_INVALID"),
                result.diagnostics().toString());
    }

    @Test
    void rejectsTruncatedCentralDirectoryRecord() throws Exception {
        byte[] archive = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        int centralOffset = findSignature(archive, 0x02014b50L);
        byte[] truncated = java.util.Arrays.copyOf(archive, centralOffset + 20);
        var result = validate(truncated);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsTwoNamesAliasingOneLocalHeader() throws Exception {
        byte[] archive = zip(List.of(
                Entry.regular(INDEX, INDEX_BYTES),
                Entry.regular("payload.bin", bytes("payload"))));
        int firstCentral = findSignature(archive, 0x02014b50L);
        int firstNameLength = readShort(archive, firstCentral + 28);
        int firstExtraLength = readShort(archive, firstCentral + 30);
        int firstCommentLength = readShort(archive, firstCentral + 32);
        int secondCentral = firstCentral + 46 + firstNameLength + firstExtraLength + firstCommentLength;
        writeIntAt(archive, secondCentral + 42, 0);
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DUPLICATE_LOCAL_HEADER_OFFSET"), result.diagnostics().toString());
    }

    @Test
    void acceptsZip64EndRecordsForSmallPackageArchives() throws Exception {
        byte[] ordinary = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        byte[] zip64 = withZip64EndRecords(ordinary);
        var result = validate(zip64);
        assertFalse(result.isValid()); // the minimal index is intentionally not a valid package index
        assertFalse(hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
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


    private static int findSignature(byte[] bytes, long signature) {
        for (int i = 0; i <= bytes.length - 4; i++) {
            long value = Integer.toUnsignedLong((bytes[i] & 0xff)
                    | ((bytes[i + 1] & 0xff) << 8)
                    | ((bytes[i + 2] & 0xff) << 16)
                    | ((bytes[i + 3] & 0xff) << 24));
            if (value == signature) return i;
        }
        throw new IllegalArgumentException("ZIP signature not found: " + Long.toHexString(signature));
    }

    private static int readShort(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    private static void writeIntAt(byte[] bytes, int offset, long value) {
        for (int i = 0; i < 4; i++) bytes[offset + i] = (byte) (value >>> (8 * i));
    }

    private static byte[] withZip64EndRecords(byte[] ordinary) throws Exception {
        int eocdOffset = findSignature(ordinary, 0x06054b50L);
        int centralOffset = (int) readUnsignedInt(ordinary, eocdOffset + 16);
        int centralSize = (int) readUnsignedInt(ordinary, eocdOffset + 12);
        int entries = readShort(ordinary, eocdOffset + 10);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(ordinary, 0, eocdOffset);
        long zip64Offset = output.size();

        writeInt(output, 0x06064b50L);
        writeInt(output, 44);
        writeShort(output, 45);
        writeShort(output, 45);
        writeInt(output, 0);
        writeInt(output, 0);
        writeLong(output, entries);
        writeLong(output, entries);
        writeLong(output, centralSize);
        writeLong(output, centralOffset);

        writeInt(output, 0x07064b50L);
        writeInt(output, 0);
        writeLong(output, zip64Offset);
        writeInt(output, 1);

        writeInt(output, 0x06054b50L);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 0xffff);
        writeShort(output, 0xffff);
        writeInt(output, 0xffffffffL);
        writeInt(output, 0xffffffffL);
        writeShort(output, 0);
        return output.toByteArray();
    }

    private static long readUnsignedInt(byte[] bytes, int offset) {
        return Integer.toUnsignedLong((bytes[offset] & 0xff)
                | ((bytes[offset + 1] & 0xff) << 8)
                | ((bytes[offset + 2] & 0xff) << 16)
                | ((bytes[offset + 3] & 0xff) << 24));
    }

    private static void writeLong(ByteArrayOutputStream output, long value) {
        for (int i = 0; i < 8; i++) output.write((int) (value >>> (8 * i)) & 0xff);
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
