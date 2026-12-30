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

import org.apache.commons.compress.archivers.zip.Zip64Mode;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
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
    void acceptsSignedDataDescriptorWhenMetadataMatchesCentralDirectory() throws Exception {
        byte[] data = INDEX_BYTES;
        long crc = crc(data);
        var result = validate(zipWithDataDescriptor(true, crc, data.length, data.length));
        assertArchiveStructureValid(result);
        assertFalse(result.isValid()); // the minimal index is intentionally not a valid package index
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_INVALID"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_CRC_MISMATCH"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void acceptsUnsignedDataDescriptorWhenMetadataMatchesCentralDirectory() throws Exception {
        byte[] data = INDEX_BYTES;
        long crc = crc(data);
        var result = validate(zipWithDataDescriptor(false, crc, data.length, data.length));
        assertArchiveStructureValid(result);
        assertFalse(result.isValid());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_INVALID"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_CRC_MISMATCH"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsDataDescriptorCrcMismatch() throws Exception {
        byte[] data = INDEX_BYTES;
        long crc = crc(data);
        var result = validate(zipWithDataDescriptor(true, crc ^ 1L, data.length, data.length));
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DATA_DESCRIPTOR_CRC_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsDataDescriptorSizeMismatch() throws Exception {
        byte[] data = INDEX_BYTES;
        long crc = crc(data);
        var result = validate(zipWithDataDescriptor(true, crc, data.length + 1L, data.length));
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DATA_DESCRIPTOR_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void acceptsZip64DataDescriptorWhenMetadataMatchesCentralDirectory() throws Exception {
        var result = validate(zip64DataDescriptorArchive());
        assertArchiveStructureValid(result);
        assertFalse(result.isValid());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_INVALID"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_CRC_MISMATCH"), result.diagnostics().toString());
        assertFalse(hasCode(result, "DATA_DESCRIPTOR_SIZE_MISMATCH"), result.diagnostics().toString());
        assertFalse(hasCode(result, "LOCAL_ZIP64_SIZES_INVALID"), result.diagnostics().toString());
        assertFalse(hasCode(result, "LOCAL_CENTRAL_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsZip64DataDescriptorCrcMismatch() throws Exception {
        byte[] archive = zip64DataDescriptorArchive();
        int descriptor = findSignature(archive, 0x08074b50L);
        archive[descriptor + 4] ^= 0x01;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DATA_DESCRIPTOR_CRC_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsZip64DataDescriptorSizeMismatch() throws Exception {
        byte[] archive = zip64DataDescriptorArchive();
        int descriptor = findSignature(archive, 0x08074b50L);
        archive[descriptor + 8] ^= 0x01;
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DATA_DESCRIPTOR_SIZE_MISMATCH"), result.diagnostics().toString());
    }

    @Test
    void rejectsTruncatedLocalZip64ExtraField() throws Exception {
        byte[] archive = zip64DataDescriptorArchive();
        int extra = findLocalExtraField(archive, 0x0001);
        writeShortAt(archive, extra + 2, 8); // ZIP64 needs both 64-bit sizes in this fixture.
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_ZIP64_SIZES_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsDuplicateLocalZip64ExtraFields() throws Exception {
        byte[] archive = zip64DataDescriptorArchive();
        int extra = findLocalExtraField(archive, 0x0001);
        int localHeader = findSignature(archive, 0x04034b50L);
        int nameLength = readShort(archive, localHeader + 26);
        int extraLength = readShort(archive, localHeader + 28);
        int fieldLength = readShort(archive, extra + 2);
        int fieldBytes = 4 + fieldLength;
        int insertAt = extra + fieldBytes;
        byte[] duplicated = new byte[archive.length + fieldBytes];
        System.arraycopy(archive, 0, duplicated, 0, insertAt);
        System.arraycopy(archive, extra, duplicated, insertAt, fieldBytes);
        System.arraycopy(archive, insertAt, duplicated, insertAt + fieldBytes, archive.length - insertAt);
        writeShortAt(duplicated, localHeader + 28, extraLength + fieldBytes);
        int zip64End = findSignature(duplicated, 0x06064b50L);
        writeLongAt(duplicated, zip64End + 48, readLong(duplicated, zip64End + 48) + fieldBytes);
        int zip64Locator = findSignature(duplicated, 0x07064b50L);
        writeLongAt(duplicated, zip64Locator + 8, readLong(duplicated, zip64Locator + 8) + fieldBytes);
        int endRecord = findSignature(duplicated, 0x06054b50L);
        long classicOffset = Integer.toUnsignedLong(readShort(duplicated, endRecord + 16))
                | (Integer.toUnsignedLong(readShort(duplicated, endRecord + 18)) << 16);
        writeIntAt(duplicated, endRecord + 16, classicOffset + fieldBytes);
        var result = validate(duplicated);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_ZIP64_SIZES_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsMissingLocalZip64ExtraField() throws Exception {
        byte[] archive = zip64DataDescriptorArchive();
        int extra = findLocalExtraField(archive, 0x0001);
        writeShortAt(archive, extra, 0x000a);
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_ZIP64_SIZES_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsTrailingBytesAfterEndOfCentralDirectory() throws Exception {
        byte[] complete = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        byte[] trailing = java.util.Arrays.copyOf(complete, complete.length + 1);
        trailing[trailing.length - 1] = 0x55;
        var result = validate(trailing);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsArchivePreamble() throws Exception {
        byte[] complete = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        byte[] prefixed = new byte[complete.length + 4];
        prefixed[0] = 'S';
        prefixed[1] = 'F';
        prefixed[2] = 'X';
        prefixed[3] = '!';
        System.arraycopy(complete, 0, prefixed, 4, complete.length);
        var result = validate(prefixed);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_CENTRAL_DIRECTORY_OFFSET_INVALID")
                || hasCode(result, "ARCHIVE_PREAMBLE_UNSUPPORTED")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsTruncatedDataDescriptorAtCentralDirectoryBoundary() throws Exception {
        byte[] complete = zipWithDataDescriptor(true, crc(INDEX_BYTES), INDEX_BYTES.length, INDEX_BYTES.length);
        int centralOffset = findSignature(complete, 0x02014b50L);
        byte[] truncated = new byte[complete.length - 4];
        System.arraycopy(complete, 0, truncated, 0, centralOffset - 4);
        System.arraycopy(complete, centralOffset, truncated, centralOffset - 4,
                complete.length - centralOffset);
        int endRecord = findSignature(truncated, 0x06054b50L);
        writeIntAt(truncated, endRecord + 16, centralOffset - 4L);

        var result = validate(truncated);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "DATA_DESCRIPTOR_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsZip64CentralDirectoryOffsetMismatch() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        long centralOffset = readLong(archive, zip64End + 48);
        writeLongAt(archive, zip64End + 48, centralOffset + 1);
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_CENTRAL_DIRECTORY_OFFSET_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsMalformedCentralZip64ExtraField() throws Exception {
        byte[] archive = zip64Archive();
        int extra = findCentralExtraField(archive, 0x0001);
        writeShortAt(archive, extra + 2, 8);
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CENTRAL_ZIP64_EXTRA_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsNegativeZip64CentralLocalHeaderOffset() throws Exception {
        byte[] archive = zip64Archive();
        int extra = findCentralExtraField(archive, 0x0001);
        writeLongAt(archive, extra + 4 + 16, Long.MIN_VALUE);
        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CENTRAL_ZIP64_EXTRA_INVALID")
                || hasCode(result, "CENTRAL_DIRECTORY_ENTRY_MISMATCH")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64EndRecordEntryCount() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 24, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64EndRecordCentralDirectorySize() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 40, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64EndRecordCentralDirectoryOffset() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 48, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64CentralUncompressedSize() throws Exception {
        byte[] archive = zip64Archive();
        int extra = findCentralExtraField(archive, 0x0001);
        writeLongAt(archive, extra + 4, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CENTRAL_ZIP64_EXTRA_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64CentralCompressedSize() throws Exception {
        byte[] archive = zip64Archive();
        int extra = findCentralExtraField(archive, 0x0001);
        writeLongAt(archive, extra + 12, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CENTRAL_ZIP64_EXTRA_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsHighBitZip64CentralLocalHeaderOffset() throws Exception {
        byte[] archive = zip64Archive();
        int extra = findCentralExtraField(archive, 0x0001);
        writeLongAt(archive, extra + 20, Long.MIN_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "CENTRAL_ZIP64_EXTRA_INVALID")
                || hasCode(result, "CENTRAL_DIRECTORY_ENTRY_MISMATCH")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void acceptsZip64EndRecordWithExtensibleDataSector() throws Exception {
        byte[] original = zip64Archive();
        int zip64End = findSignature(original, 0x06064b50L);
        byte[] extended = new byte[original.length + 8];
        int insertion = zip64End + 56;
        System.arraycopy(original, 0, extended, 0, insertion);
        extended[insertion] = 0x11;
        extended[insertion + 1] = 0x22;
        extended[insertion + 2] = 0x33;
        extended[insertion + 3] = 0x44;
        extended[insertion + 4] = 0x55;
        extended[insertion + 5] = 0x66;
        extended[insertion + 6] = 0x77;
        extended[insertion + 7] = (byte) 0x88;
        System.arraycopy(original, insertion, extended, insertion + 8, original.length - insertion);
        writeLongAt(extended, zip64End + 4, 52);

        var result = validate(extended);
        assertArchiveStructureValid(result);
        assertFalse(result.isValid()); // the minimal index is intentionally not a valid package index
    }

    @Test
    void rejectsZip64EndRecordShorterThanFixedBody() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 4, 43);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsZip64EndRecordExtensibleSectorCrossingLocator() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 4, 53);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsOverflowingZip64EndRecordLength() throws Exception {
        byte[] archive = zip64Archive();
        int zip64End = findSignature(archive, 0x06064b50L);
        writeLongAt(archive, zip64End + 4, Long.MAX_VALUE);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_ZIP64_END_RECORD_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsArchiveExtraDataRecordBeforeCentralDirectory() throws Exception {
        byte[] original = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        int centralOffset = findSignature(original, 0x02014b50L);
        byte[] extraRecord = new byte[] {
                0x50, 0x4b, 0x06, 0x08, // archive extra data record signature
                0x02, 0x00,             // data size
                0x11, 0x22              // opaque data
        };
        byte[] archive = new byte[original.length + extraRecord.length];
        System.arraycopy(original, 0, archive, 0, centralOffset);
        System.arraycopy(extraRecord, 0, archive, centralOffset, extraRecord.length);
        System.arraycopy(original, centralOffset, archive, centralOffset + extraRecord.length,
                original.length - centralOffset);
        int endRecord = findSignature(archive, 0x06054b50L);
        writeIntAt(archive, endRecord + 16, centralOffset + extraRecord.length);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_REGION_GAP_UNSUPPORTED")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsUnreferencedPaddingBetweenLocalEntries() throws Exception {
        byte[] original = zip(List.of(
                Entry.regular(INDEX, INDEX_BYTES),
                Entry.regular("payload.bin", bytes("payload"))));
        int firstCentral = findSignature(original, 0x02014b50L);
        int firstNameLength = readShort(original, firstCentral + 28);
        int firstExtraLength = readShort(original, firstCentral + 30);
        int firstCommentLength = readShort(original, firstCentral + 32);
        int secondCentral = firstCentral + 46 + firstNameLength + firstExtraLength + firstCommentLength;
        long secondLocalOffset = (original[secondCentral + 42] & 0xffL)
                | ((original[secondCentral + 43] & 0xffL) << 8)
                | ((original[secondCentral + 44] & 0xffL) << 16)
                | ((original[secondCentral + 45] & 0xffL) << 24);
        byte[] archive = new byte[original.length + 2];
        System.arraycopy(original, 0, archive, 0, (int) secondLocalOffset);
        archive[(int) secondLocalOffset] = 0x55;
        archive[(int) secondLocalOffset + 1] = 0x66;
        System.arraycopy(original, (int) secondLocalOffset, archive, (int) secondLocalOffset + 2,
                original.length - (int) secondLocalOffset);
        int shiftedSecondCentral = secondCentral + 2;
        writeIntAt(archive, shiftedSecondCentral + 42, secondLocalOffset + 2);
        int endRecord = findSignature(archive, 0x06054b50L);
        int centralOffset = findSignature(archive, 0x02014b50L);
        writeIntAt(archive, endRecord + 16, centralOffset);

        var result = validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "LOCAL_REGION_GAP_UNSUPPORTED")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void rejectsCentralDirectoryDigitalSignatureRecord() throws Exception {
        byte[] original = zip(List.of(Entry.regular(INDEX, INDEX_BYTES)));
        int endRecord = findSignature(original, 0x06054b50L);
        byte[] signed = new byte[original.length + 8];
        System.arraycopy(original, 0, signed, 0, endRecord);
        writeIntAt(signed, endRecord, 0x05054b50L);
        writeShortAt(signed, endRecord + 4, 2);
        signed[endRecord + 6] = 0x41;
        signed[endRecord + 7] = 0x42;
        System.arraycopy(original, endRecord, signed, endRecord + 8, original.length - endRecord);

        var result = validate(signed);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_CENTRAL_DIRECTORY_OFFSET_INVALID")
                || hasCode(result, "ARCHIVE_CENTRAL_DIRECTORY_INVALID")
                || hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    @Test
    void acceptsZip64EndRecordsForSmallPackageArchives() throws Exception {
        byte[] zip64 = zip64Archive();
        var result = validate(zip64);
        assertArchiveStructureValid(result);
        assertFalse(result.isValid()); // the minimal index is intentionally not a valid package index
        assertFalse(hasCode(result, "ARCHIVE_INVALID"), result.diagnostics().toString());
    }

    private PackageValidationResult validate(byte[] bytes) throws Exception {
        Path archive = Files.createTempFile(temporaryDirectory, "raw-zip-", ".zip");
        Files.write(archive, bytes);
        return new PluginPackageValidator().validate(archive);
    }

    private static void assertArchiveStructureValid(PackageValidationResult result) {
        String[] structuralErrors = {
                "ARCHIVE_END_RECORD_INVALID",
                "ARCHIVE_ZIP64_END_RECORD_INVALID",
                "ARCHIVE_CENTRAL_DIRECTORY_INVALID",
                "ARCHIVE_CENTRAL_DIRECTORY_OFFSET_INVALID",
                "ARCHIVE_ENTRY_COUNT_MISMATCH",
                "ARCHIVE_MULTIDISK_UNSUPPORTED",
                "ARCHIVE_PREAMBLE_UNSUPPORTED",
                "LOCAL_HEADER_INVALID",
                "LOCAL_ENTRY_OVERLAP"
        };
        for (String code : structuralErrors) {
            assertFalse(hasCode(result, code), result.diagnostics().toString());
        }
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


    private static int findCentralExtraField(byte[] archive, int expectedId) {
        int central = findSignature(archive, 0x02014b50L);
        int nameLength = readShort(archive, central + 28);
        int extraLength = readShort(archive, central + 30);
        int offset = central + 46 + nameLength;
        int end = offset + extraLength;
        while (offset + 4 <= end) {
            int id = readShort(archive, offset);
            int length = readShort(archive, offset + 2);
            if (id == expectedId) return offset;
            if (length > end - offset - 4) break;
            offset += 4 + length;
        }
        throw new IllegalArgumentException("ZIP central extra field not found: " + expectedId);
    }

    private static long readLong(byte[] archive, int offset) {
        long value = 0;
        for (int i = 0; i < 8; i++) value |= (long) (archive[offset + i] & 0xff) << (8 * i);
        return value;
    }

    private static void writeLongAt(byte[] archive, int offset, long value) {
        for (int i = 0; i < 8; i++) archive[offset + i] = (byte) (value >>> (8 * i));
    }

    private static int findLocalExtraField(byte[] archive, int expectedId) {
        int nameLength = readShort(archive, 26);
        int extraLength = readShort(archive, 28);
        int offset = 30 + nameLength;
        int end = offset + extraLength;
        while (offset + 4 <= end) {
            int id = readShort(archive, offset);
            int length = readShort(archive, offset + 2);
            if (id == expectedId) return offset;
            if (length > end - offset - 4) break;
            offset += 4 + length;
        }
        throw new IllegalArgumentException("ZIP local extra field not found: " + expectedId);
    }

    private static void writeShortAt(byte[] archive, int offset, int value) {
        archive[offset] = (byte) value;
        archive[offset + 1] = (byte) (value >>> 8);
    }

    private static byte[] zip64DataDescriptorArchive() throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(output)) {
            zip.setUseZip64(Zip64Mode.Always);
            ZipArchiveEntry entry = new ZipArchiveEntry(INDEX);
            zip.putArchiveEntry(entry);
            zip.write(INDEX_BYTES);
            zip.closeArchiveEntry();
            zip.finish();
        }
        return output.toByteArray();
    }

    private static byte[] zipWithDataDescriptor(boolean signature, long descriptorCrc,
                                                 long descriptorCompressedSize, long descriptorSize)
            throws Exception {
        byte[] name = INDEX.getBytes(StandardCharsets.UTF_8);
        byte[] data = INDEX_BYTES;
        long actualCrc = crc(data);
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        writeInt(output, 0x04034b50L);
        writeShort(output, 20);
        writeShort(output, 0x0008);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 0);
        writeInt(output, 0);
        writeInt(output, 0);
        writeInt(output, 0);
        writeShort(output, name.length);
        writeShort(output, 0);
        output.write(name);
        output.write(data);

        if (signature) writeInt(output, 0x08074b50L);
        writeInt(output, descriptorCrc);
        writeInt(output, descriptorCompressedSize);
        writeInt(output, descriptorSize);

        int centralOffset = output.size();
        writeInt(output, 0x02014b50L);
        writeShort(output, (3 << 8) | 20);
        writeShort(output, 20);
        writeShort(output, 0x0008);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 0);
        writeInt(output, actualCrc);
        writeInt(output, data.length);
        writeInt(output, data.length);
        writeShort(output, name.length);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 0);
        writeInt(output, ((long) 0100644) << 16);
        writeInt(output, 0);
        output.write(name);

        int centralSize = output.size() - centralOffset;
        writeInt(output, 0x06054b50L);
        writeShort(output, 0);
        writeShort(output, 0);
        writeShort(output, 1);
        writeShort(output, 1);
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

    private byte[] zip64Archive() throws Exception {
        Path archive = Files.createTempFile(temporaryDirectory, "zip64-", ".zip");
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(archive.toFile())) {
            zip.setUseZip64(Zip64Mode.Always);
            ZipArchiveEntry entry = new ZipArchiveEntry(INDEX);
            zip.putArchiveEntry(entry);
            zip.write(INDEX_BYTES);
            zip.closeArchiveEntry();
            zip.finish();
        }
        return Files.readAllBytes(archive);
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
