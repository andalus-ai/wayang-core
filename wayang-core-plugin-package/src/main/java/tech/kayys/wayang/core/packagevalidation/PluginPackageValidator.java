package tech.kayys.wayang.core.packagevalidation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.text.Normalizer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.archivers.zip.ZipMethod;

import tech.kayys.wayang.core.manifest.PluginManifestDocument;
import tech.kayys.wayang.core.manifest.PluginManifestParser;

/**
 * Validates package structure and declared bytes without extracting or executing
 * archive contents. The caller remains responsible for publisher trust,
 * authorization, dependency resolution and activation.
 */
public final class PluginPackageValidator {
    public static final String INDEX_PATH = "wayang-plugin-package.json";

    private final PackageValidationLimits limits;
    private final ObjectMapper mapper;
    private final Schema indexSchema;
    private final PluginManifestParser manifestParser;

    public PluginPackageValidator() {
        this(PackageValidationLimits.defaults());
    }

    public PluginPackageValidator(PackageValidationLimits limits) {
        this.limits = java.util.Objects.requireNonNull(limits, "limits");
        try {
            JsonFactory factory = JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .build();
            this.mapper = new ObjectMapper(factory);
            SchemaRegistry registry = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);
            try (InputStream schemaStream = requiredSchema()) {
                this.indexSchema = registry.getSchema(mapper.readTree(schemaStream));
            }
            this.manifestParser = new PluginManifestParser();
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to initialize plugin package validator", ex);
        }
    }

    public PackageValidationResult validate(Path archive) {
        return validateDetailed(archive).validation();
    }

    /**
     * Validates the archive and returns the SHA-256 digest of the exact embedded
     * manifest bytes. The digest is available only for a fully valid package.
     */
    public PluginPackageValidationReport validateDetailed(Path archive) {
        List<PackageValidationDiagnostic> diagnostics = new ArrayList<>();
        if (archive == null) {
            add(diagnostics, "PACKAGE_PATH_REQUIRED", "Package archive path is required", null, null);
            return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
        }
        try {
            if (Files.isSymbolicLink(archive) || !Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) {
                add(diagnostics, "PACKAGE_NOT_REGULAR_FILE", "Package must be a regular, non-symbolic-link file", null, null);
                return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            }
            // NOFOLLOW_LINKS is applied to the actual open, not just the earlier path check.
            // Every subsequent ZIP-library and raw-header read uses this same file handle.
            try (FileChannel channel = FileChannel.open(
                    archive, StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS)) {
                long archiveBytes = channel.size();
                if (archiveBytes > limits.maxArchiveBytes()) {
                    add(diagnostics, "ARCHIVE_SIZE_LIMIT_EXCEEDED",
                            "Compressed archive exceeds the configured byte limit", null, null);
                    return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
                }
                return validateZip(channel, diagnostics);
            }
        } catch (IOException | RuntimeException ex) {
            add(diagnostics, "ARCHIVE_INVALID", "Archive could not be safely inspected: " + safeMessage(ex), null, null);
            return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
        }
    }

    private PluginPackageValidationReport validateZip(FileChannel channel,
                                                List<PackageValidationDiagnostic> diagnostics) throws IOException {
        try (ZipFile zip = ZipFile.builder().setSeekableByteChannel(channel).get()) {
            List<ZipArchiveEntry> entries = new ArrayList<>();
            Map<String, ZipArchiveEntry> byName = new HashMap<>();
            Enumeration<ZipArchiveEntry> enumeration = zip.getEntries();
            while (enumeration.hasMoreElements()) {
                ZipArchiveEntry entry = enumeration.nextElement();
                if (entries.size() >= limits.maxEntries()) {
                    add(diagnostics, "ENTRY_COUNT_LIMIT_EXCEEDED", "Archive contains more entries than the configured limit", null, null);
                    return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
                }
                entries.add(entry);
                String name = entry.getName();
                validateEntryName(name, diagnostics);
                if (byName.putIfAbsent(name, entry) != null) {
                    add(diagnostics, "DUPLICATE_ARCHIVE_ENTRY", "Archive contains a duplicate entry name", name, null);
                }
                if (entry.isDirectory()) {
                    add(diagnostics, "EXPLICIT_DIRECTORY_ENTRY", "Explicit directory entries are not permitted; directories are implicit", name, null);
                }
                int unixType = entry.getUnixMode() & 0170000;
                if (entry.isUnixSymlink() || (unixType != 0 && unixType != 0100000)) {
                    add(diagnostics, "NON_REGULAR_ARCHIVE_ENTRY", "Only regular files are permitted in the package archive", name, null);
                }
                if (entry.getGeneralPurposeBit() != null && entry.getGeneralPurposeBit().usesEncryption()) {
                    add(diagnostics, "ENCRYPTED_ARCHIVE_ENTRY", "Encrypted ZIP entries are not supported", name, null);
                }
                if (entry.getMethod() != ZipMethod.STORED.getCode() && entry.getMethod() != ZipMethod.DEFLATED.getCode()) {
                    add(diagnostics, "UNSUPPORTED_COMPRESSION_METHOD", "Only STORED and DEFLATED ZIP entries are supported", name, null);
                }
            }
            long centralDirectoryStart = inspectCentralDirectory(channel, entries, diagnostics);
            if (centralDirectoryStart < 0 || hasErrors(diagnostics)) {
                return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            }
            if (!entries.isEmpty()) {
                long firstLocalHeader = entries.stream().mapToLong(ZipArchiveEntry::getLocalHeaderOffset).min().orElse(-1L);
                if (firstLocalHeader != 0) {
                    add(diagnostics, "ARCHIVE_PREAMBLE_UNSUPPORTED",
                            "Plugin package archives must not contain a preamble before the first local file header",
                            null, null);
                }
            }
            validateLocalHeaders(channel, entries, centralDirectoryStart, diagnostics);
            if (hasErrors(diagnostics)) return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);

            ZipArchiveEntry indexEntry = byName.get(INDEX_PATH);
            if (indexEntry == null) {
                add(diagnostics, "PACKAGE_INDEX_MISSING", "Archive must contain " + INDEX_PATH, INDEX_PATH, null);
                return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            }
            byte[] indexBytes = readBounded(zip, indexEntry, limits.maxIndexBytes(), "INDEX_SIZE_LIMIT_EXCEEDED", diagnostics);
            if (indexBytes == null) return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            JsonNode indexJson;
            try {
                indexJson = mapper.readTree(indexBytes);
            } catch (IOException ex) {
                add(diagnostics, "PACKAGE_INDEX_INVALID_JSON", "Package index is not valid JSON", INDEX_PATH, null);
                return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            }
            List<Error> schemaErrors = indexSchema.validate(mapper.writeValueAsString(indexJson), InputFormat.JSON);
            for (Error error : schemaErrors) {
                add(diagnostics, "PACKAGE_INDEX_SCHEMA_VIOLATION", "Package index does not match the v1 schema: " + error.getMessage(), INDEX_PATH, null);
            }
            if (!schemaErrors.isEmpty()) return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);

            PluginPackageIndex index = toIndex(indexJson, diagnostics);
            if (index == null) return new PluginPackageValidationReport(new PackageValidationResult(null, diagnostics), null);
            validateIndexPaths(index, diagnostics);

            Set<String> declared = new HashSet<>();
            for (PluginPackageIndex.FileEntry file : index.files()) declared.add(file.path());
            Set<String> actual = new HashSet<>(byName.keySet());
            actual.remove(INDEX_PATH);
            for (String missing : declared) {
                if (!actual.contains(missing)) add(diagnostics, "DECLARED_FILE_MISSING", "Package index declares a file absent from the archive", missing, null);
            }
            for (String undeclared : actual) {
                if (!declared.contains(undeclared)) add(diagnostics, "UNDECLARED_ARCHIVE_FILE", "Archive contains a file not declared in the package index", undeclared, null);
            }
            if (hasErrors(diagnostics)) return new PluginPackageValidationReport(new PackageValidationResult(index, diagnostics), null);

            long totalBytes = 0;
            byte[] manifestBytes = null;
            String manifestDigest = null;
            for (PluginPackageIndex.FileEntry file : index.files()) {
                ZipArchiveEntry entry = byName.get(file.path());
                if (entry.getSize() >= 0 && entry.getSize() != file.size()) {
                    add(diagnostics, "DECLARED_SIZE_MISMATCH", "ZIP metadata size differs from the package index", file.path(), null);
                    continue;
                }
                if (file.size() > limits.maxEntryBytes()) {
                    add(diagnostics, "ENTRY_SIZE_LIMIT_EXCEEDED", "Declared file size exceeds the configured per-entry limit", file.path(), null);
                    continue;
                }
                long remainingTotal = limits.maxTotalUncompressedBytes() - totalBytes;
                StreamedFile streamed = streamAndDigest(zip, entry, file.path().equals(index.manifestPath()), remainingTotal, diagnostics);
                if (streamed == null) continue;
                totalBytes += streamed.size();
                if (totalBytes > limits.maxTotalUncompressedBytes()) {
                    add(diagnostics, "TOTAL_SIZE_LIMIT_EXCEEDED", "Archive exceeds the configured total uncompressed byte limit", file.path(), null);
                    break;
                }
                if (streamed.size() != file.size()) {
                    add(diagnostics, "ACTUAL_SIZE_MISMATCH", "Actual uncompressed byte count differs from the package index", file.path(), null);
                }
                if (!streamed.sha256().equals(file.sha256())) {
                    add(diagnostics, "SHA256_MISMATCH", "Actual file digest differs from the package index", file.path(), null);
                }
                if (entry.getCrc() >= 0 && streamed.crc32() != entry.getCrc()) {
                    add(diagnostics, "CRC_MISMATCH", "Actual file CRC differs from ZIP metadata", file.path(), null);
                }
                long compressed = entry.getCompressedSize();
                if (compressed == 0 && streamed.size() > 0
                        || compressed > 0 && (double) streamed.size() / compressed > limits.maxCompressionRatio()) {
                    add(diagnostics, "COMPRESSION_RATIO_LIMIT_EXCEEDED", "File exceeds the configured compression-ratio limit", file.path(), null);
                }
                if (file.path().equals(index.manifestPath())) {
                    manifestBytes = streamed.captured();
                    manifestDigest = "sha256:" + streamed.sha256();
                }
            }
            if (manifestBytes != null && !hasErrors(diagnostics)) {
                try {
                    mapper.readTree(manifestBytes); // strict duplicate-key detection before the compatibility parser
                    PluginManifestDocument manifest = manifestParser.parse(new String(manifestBytes, StandardCharsets.UTF_8));
                    if (!manifest.id().toString().equals(index.pluginId())) {
                        add(diagnostics, "PACKAGE_PLUGIN_ID_MISMATCH", "Package index plugin ID does not match the embedded manifest", index.manifestPath(), "/metadata/id");
                    }
                    if (!manifest.version().toString().equals(index.pluginVersion())) {
                        add(diagnostics, "PACKAGE_PLUGIN_VERSION_MISMATCH", "Package index version does not match the embedded manifest", index.manifestPath(), "/metadata/version");
                    }
                } catch (IOException | RuntimeException ex) {
                    add(diagnostics, "EMBEDDED_MANIFEST_INVALID", "Embedded plugin manifest failed JSON, schema or semantic validation: " + safeMessage(ex), index.manifestPath(), null);
                }
            }
            PackageValidationResult validation = new PackageValidationResult(index, diagnostics);
            return new PluginPackageValidationReport(validation, validation.isValid() ? manifestDigest : null);
        }
    }


    /**
     * Cross-checks the central-directory view against every local file header.
     * Commons Compress resolves local data offsets, but package validation also
     * requires the local and central names, flags, methods, CRCs and sizes to agree.
     */
    private long inspectCentralDirectory(FileChannel channel, List<ZipArchiveEntry> entries,
                                          List<PackageValidationDiagnostic> diagnostics) throws IOException {
        long archiveSize = channel.size();
            if (archiveSize < 22) {
                add(diagnostics, "ARCHIVE_END_RECORD_INVALID",
                        "ZIP archive is too short to contain an end-of-central-directory record", null, null);
                return -1;
            }

            long minimumOffset = Math.max(0, archiveSize - 22L - 0xffffL);
            long endRecordOffset = -1;
            ByteBuffer signature = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer endRecord = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN);
            for (long offset = archiveSize - 22; offset >= minimumOffset; offset--) {
                signature.clear();
                readFully(channel, signature, offset);
                signature.flip();
                if (Integer.toUnsignedLong(signature.getInt()) != 0x06054b50L) continue;

                endRecord.clear();
                readFully(channel, endRecord, offset);
                endRecord.flip();
                endRecord.position(20);
                int commentLength = Short.toUnsignedInt(endRecord.getShort());
                if (offset + 22L + commentLength == archiveSize) {
                    endRecordOffset = offset;
                    break;
                }
            }
            if (endRecordOffset < 0) {
                add(diagnostics, "ARCHIVE_END_RECORD_INVALID",
                        "ZIP end-of-central-directory record is missing or trailing bytes follow it", null, null);
                return -1;
            }

            endRecord.clear();
            readFully(channel, endRecord, endRecordOffset);
            endRecord.flip();
            endRecord.position(4);
            int diskNumber = Short.toUnsignedInt(endRecord.getShort());
            int centralDirectoryDisk = Short.toUnsignedInt(endRecord.getShort());
            long entriesOnDisk32 = Short.toUnsignedInt(endRecord.getShort());
            long entriesTotal32 = Short.toUnsignedInt(endRecord.getShort());
            long centralSize32 = Integer.toUnsignedLong(endRecord.getInt());
            long centralOffset32 = Integer.toUnsignedLong(endRecord.getInt());

            if (diskNumber != 0 || centralDirectoryDisk != 0) {
                add(diagnostics, "ARCHIVE_MULTIDISK_UNSUPPORTED",
                        "Multi-disk ZIP archives are not supported", null, null);
                return -1;
            }

            long locatorOffset = endRecordOffset - 20;
            boolean hasZip64Locator = locatorOffset >= 0
                    && readUnsignedInt(channel, locatorOffset) == 0x07064b50L;
            boolean zip64Required = entriesOnDisk32 == 0xffffL || entriesTotal32 == 0xffffL
                    || centralSize32 == 0xffffffffL || centralOffset32 == 0xffffffffL;
            long entriesOnDisk;
            long entriesTotal;
            long centralSize;
            long centralOffset;
            long centralEnd;

            if (hasZip64Locator) {
                ByteBuffer locator = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN);
                readFully(channel, locator, locatorOffset);
                locator.flip();
                locator.getInt(); // locator signature
                long locatorDisk = Integer.toUnsignedLong(locator.getInt());
                long zip64EndRecordOffset = locator.getLong();
                long totalDisks = Integer.toUnsignedLong(locator.getInt());
                if (locatorDisk != 0 || totalDisks != 1 || zip64EndRecordOffset < 0
                        || zip64EndRecordOffset > locatorOffset - 56) {
                    add(diagnostics, "ARCHIVE_ZIP64_END_RECORD_INVALID",
                            "ZIP64 end-record locator contains invalid disk or offset metadata", null, null);
                    return -1;
                }

                ByteBuffer zip64 = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN);
                readFully(channel, zip64, zip64EndRecordOffset);
                zip64.flip();
                long zip64Signature = Integer.toUnsignedLong(zip64.getInt());
                long zip64RecordSize = zip64.getLong();
                zip64.getShort(); // version made by
                int versionNeeded = Short.toUnsignedInt(zip64.getShort());
                long zip64Disk = Integer.toUnsignedLong(zip64.getInt());
                long zip64CentralDisk = Integer.toUnsignedLong(zip64.getInt());
                entriesOnDisk = zip64.getLong();
                entriesTotal = zip64.getLong();
                centralSize = zip64.getLong();
                centralOffset = zip64.getLong();
                long zip64End;
                try {
                    zip64End = Math.addExact(Math.addExact(zip64EndRecordOffset, 12L), zip64RecordSize);
                } catch (ArithmeticException ex) {
                    zip64End = -1;
                }
                if (zip64Signature != 0x06064b50L || zip64RecordSize < 44
                        || zip64End != locatorOffset || versionNeeded < 45
                        || zip64Disk != 0 || zip64CentralDisk != 0
                        || entriesOnDisk < 0 || entriesTotal < 0
                        || centralSize < 0 || centralOffset < 0 || entriesOnDisk != entriesTotal) {
                    add(diagnostics, "ARCHIVE_ZIP64_END_RECORD_INVALID",
                            "ZIP64 end-of-central-directory record is malformed or inconsistent", null, null);
                    return -1;
                }
                if ((entriesOnDisk32 != 0xffffL && entriesOnDisk32 != entriesOnDisk)
                        || (entriesTotal32 != 0xffffL && entriesTotal32 != entriesTotal)
                        || (centralSize32 != 0xffffffffL && centralSize32 != centralSize)
                        || (centralOffset32 != 0xffffffffL && centralOffset32 != centralOffset)) {
                    add(diagnostics, "ARCHIVE_ZIP64_END_RECORD_INVALID",
                            "Classic and ZIP64 end-record values disagree", null, null);
                    return -1;
                }
                centralEnd = zip64EndRecordOffset;
            } else {
                if (zip64Required) {
                    add(diagnostics, "ARCHIVE_ZIP64_END_RECORD_INVALID",
                            "ZIP64 sentinel values require a ZIP64 end-record locator", null, null);
                    return -1;
                }
                entriesOnDisk = entriesOnDisk32;
                entriesTotal = entriesTotal32;
                centralSize = centralSize32;
                centralOffset = centralOffset32;
                centralEnd = endRecordOffset;
                if (entriesOnDisk != entriesTotal) {
                    add(diagnostics, "ARCHIVE_ENTRY_COUNT_MISMATCH",
                            "End record reports inconsistent per-disk and total entry counts", null, null);
                    return -1;
                }
            }

            if (entriesTotal != entries.size() || centralSize < 0 || centralOffset < 0
                    || centralSize > centralEnd) {
                add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_INVALID",
                        "Central-directory size, offset or entry count is inconsistent", null, null);
                return -1;
            }
            long centralStart = centralEnd - centralSize;
            if (centralOffset != centralStart) {
                add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_OFFSET_INVALID",
                        "Central-directory offset does not match its physical archive position", null, null);
                return -1;
            }
        validateCentralDirectoryRecords(channel, centralStart, centralEnd, entries, diagnostics);
        return centralStart;
    }

    private void validateCentralDirectoryRecords(FileChannel channel, long centralStart, long centralEnd,
                                                  List<ZipArchiveEntry> entries,
                                                  List<PackageValidationDiagnostic> diagnostics) throws IOException {
        Map<Long, ZipArchiveEntry> entriesByOffset = new HashMap<>();
        for (ZipArchiveEntry entry : entries) {
            entriesByOffset.put(entry.getLocalHeaderOffset(), entry);
        }
        long cursor = centralStart;
        int recordCount = 0;
        while (cursor < centralEnd) {
            if (centralEnd - cursor < 46) {
                add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_RECORD_INVALID",
                        "Central-directory record is truncated", null, null);
                return;
            }
            ByteBuffer header = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN);
            readFully(channel, header, cursor);
            header.flip();
            long signature = Integer.toUnsignedLong(header.getInt());
            header.position(8);
            int flags = Short.toUnsignedInt(header.getShort());
            int method = Short.toUnsignedInt(header.getShort());
            header.position(16);
            long crc = Integer.toUnsignedLong(header.getInt());
            long compressed32 = Integer.toUnsignedLong(header.getInt());
            long uncompressed32 = Integer.toUnsignedLong(header.getInt());
            int nameLength = Short.toUnsignedInt(header.getShort());
            int extraLength = Short.toUnsignedInt(header.getShort());
            int commentLength = Short.toUnsignedInt(header.getShort());
            int diskStart16 = Short.toUnsignedInt(header.getShort());
            header.position(42);
            long localOffset32 = Integer.toUnsignedLong(header.getInt());
            if (signature != 0x02014b50L) {
                add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_RECORD_INVALID",
                        "Central-directory record signature is invalid", null, null);
                return;
            }

            long variableLength = (long) nameLength + extraLength + commentLength;
            long recordEnd;
            try {
                recordEnd = Math.addExact(Math.addExact(cursor, 46L), variableLength);
            } catch (ArithmeticException ex) {
                recordEnd = -1;
            }
            if (recordEnd < cursor || recordEnd > centralEnd) {
                add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_RECORD_INVALID",
                        "Central-directory name, extra field or comment exceeds its directory boundary", null, null);
                return;
            }

            byte[] nameBytes = new byte[nameLength];
            if (nameLength > 0) readFully(channel, ByteBuffer.wrap(nameBytes), cursor + 46);
            String name = new String(nameBytes, StandardCharsets.UTF_8);
            ByteBuffer extra = ByteBuffer.allocate(extraLength).order(ByteOrder.LITTLE_ENDIAN);
            if (extraLength > 0) readFully(channel, extra, cursor + 46L + nameLength);
            extra.flip();

            long compressed = compressed32;
            long uncompressed = uncompressed32;
            long localOffset = localOffset32;
            long diskStart = diskStart16;
            boolean needUncompressed = uncompressed32 == 0xffffffffL;
            boolean needCompressed = compressed32 == 0xffffffffL;
            boolean needOffset = localOffset32 == 0xffffffffL;
            boolean needDisk = diskStart16 == 0xffff;
            boolean zip64Seen = false;
            boolean malformedExtra = false;

            while (extra.hasRemaining()) {
                if (extra.remaining() < 4) {
                    malformedExtra = true;
                    break;
                }
                int id = Short.toUnsignedInt(extra.getShort());
                int length = Short.toUnsignedInt(extra.getShort());
                if (length > extra.remaining()) {
                    malformedExtra = true;
                    break;
                }
                int fieldEnd = extra.position() + length;
                if (id == 0x0001) {
                    if (zip64Seen) {
                        malformedExtra = true;
                        break;
                    }
                    zip64Seen = true;
                    int payloadLength = fieldEnd - extra.position();
                    int requiredLength = (needUncompressed ? 8 : 0) + (needCompressed ? 8 : 0)
                            + (needOffset ? 8 : 0) + (needDisk ? 4 : 0);
                    if (payloadLength == 28) {
                        long zip64Uncompressed = extra.getLong();
                        long zip64Compressed = extra.getLong();
                        long zip64Offset = extra.getLong();
                        long zip64Disk = Integer.toUnsignedLong(extra.getInt());
                        if ((!needUncompressed && zip64Uncompressed != uncompressed32)
                                || (!needCompressed && zip64Compressed != compressed32)
                                || (!needOffset && zip64Offset != localOffset32)
                                || (!needDisk && zip64Disk != diskStart16)) {
                            malformedExtra = true;
                            break;
                        }
                        uncompressed = zip64Uncompressed;
                        compressed = zip64Compressed;
                        localOffset = zip64Offset;
                        diskStart = zip64Disk;
                    } else if (payloadLength == requiredLength && requiredLength > 0) {
                        if (needUncompressed) uncompressed = extra.getLong();
                        if (needCompressed) compressed = extra.getLong();
                        if (needOffset) localOffset = extra.getLong();
                        if (needDisk) diskStart = Integer.toUnsignedLong(extra.getInt());
                    } else {
                        malformedExtra = true;
                        break;
                    }
                    if (extra.position() != fieldEnd) {
                        malformedExtra = true;
                        break;
                    }
                }
                extra.position(fieldEnd);
            }

            if ((needUncompressed || needCompressed || needOffset || needDisk) && !zip64Seen) {
                malformedExtra = true;
            }
            if (malformedExtra || uncompressed < 0 || compressed < 0 || localOffset < 0 || diskStart != 0) {
                add(diagnostics, "CENTRAL_ZIP64_EXTRA_INVALID",
                        "Central-directory ZIP64 extra field is missing, duplicated, malformed or out of range",
                        name, null);
                cursor = recordEnd;
                recordCount++;
                continue;
            }
            ZipArchiveEntry parsed = entriesByOffset.get(localOffset);
            int matchingOffsetCount = 0;
            for (ZipArchiveEntry candidate : entries) {
                if (candidate.getLocalHeaderOffset() == localOffset) matchingOffsetCount++;
            }
            boolean duplicateLocalOffset = matchingOffsetCount > 1;
            if (!duplicateLocalOffset && (parsed == null || parsed.getCrc() != crc || parsed.getMethod() != method
                    || parsed.getSize() != uncompressed || parsed.getCompressedSize() != compressed
                    || parsed.getRawFlag() != flags)) {
                add(diagnostics, "CENTRAL_DIRECTORY_ENTRY_MISMATCH",
                        "Central-directory metadata does not agree with the parsed ZIP entry", name, null);
            }
            if (localOffset >= centralStart) {
                add(diagnostics, "CENTRAL_LOCAL_OFFSET_INVALID",
                        "Central-directory entry points outside the local-entry region", name, null);
            }
            cursor = recordEnd;
            recordCount++;
        }
        if (cursor != centralEnd || recordCount != entries.size()) {
            add(diagnostics, "ARCHIVE_CENTRAL_DIRECTORY_RECORD_INVALID",
                    "Central-directory byte range or record count is inconsistent", null, null);
        }
    }

    private static long readUnsignedInt(FileChannel channel, long offset) throws IOException {
        ByteBuffer value = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        readFully(channel, value, offset);
        value.flip();
        return Integer.toUnsignedLong(value.getInt());
    }

    private void validateLocalHeaders(FileChannel channel, List<ZipArchiveEntry> entries, long centralDirectoryStart,
                                      List<PackageValidationDiagnostic> diagnostics) throws IOException {
        Set<Long> localOffsets = new HashSet<>();
        Map<Long, Long> entryEndOffsets = new HashMap<>();
        List<ZipArchiveEntry> ordered = new ArrayList<>(entries);
        ordered.sort(java.util.Comparator.comparingLong(ZipArchiveEntry::getLocalHeaderOffset));

        for (ZipArchiveEntry entry : ordered) {
                long offset = entry.getLocalHeaderOffset();
                if (!localOffsets.add(offset)) {
                    add(diagnostics, "DUPLICATE_LOCAL_HEADER_OFFSET",
                            "Multiple central-directory entries reference the same local file header",
                            entry.getName(), null);
                    continue;
                }
                if (offset < 0 || offset > centralDirectoryStart - 30) {
                    add(diagnostics, "LOCAL_HEADER_INVALID",
                            "Local file header is outside the local-entry region", entry.getName(), null);
                    continue;
                }

                ByteBuffer header = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN);
                readFully(channel, header, offset);
                header.flip();
                long signature = Integer.toUnsignedLong(header.getInt());
                header.getShort(); // version needed
                int flags = Short.toUnsignedInt(header.getShort());
                int method = Short.toUnsignedInt(header.getShort());
                header.position(14);
                long localCrc = Integer.toUnsignedLong(header.getInt());
                long localCompressedSize = Integer.toUnsignedLong(header.getInt());
                long localSize = Integer.toUnsignedLong(header.getInt());
                int nameLength = Short.toUnsignedInt(header.getShort());
                int extraLength = Short.toUnsignedInt(header.getShort());

                if (signature != 0x04034b50L) {
                    add(diagnostics, "LOCAL_HEADER_INVALID",
                            "Local file header signature is invalid", entry.getName(), null);
                    continue;
                }
                long variableLength = (long) nameLength + extraLength;
                long dataOffset = offset + 30L + variableLength;
                if (dataOffset < offset || dataOffset > centralDirectoryStart
                        || entry.getCompressedSize() < 0
                        || entry.getCompressedSize() > centralDirectoryStart - dataOffset) {
                    add(diagnostics, "LOCAL_HEADER_INVALID",
                            "Local file header name, extra data or payload exceeds the local-entry region",
                            entry.getName(), null);
                    continue;
                }

                byte[] localName = new byte[nameLength];
                readFully(channel, ByteBuffer.wrap(localName), offset + 30L);
                byte[] expectedName = entry.getName().getBytes(StandardCharsets.UTF_8);
                if (!java.util.Arrays.equals(localName, expectedName)) {
                    add(diagnostics, "LOCAL_CENTRAL_NAME_MISMATCH",
                            "Local file name differs from the central-directory name", entry.getName(), null);
                }
                if (flags != entry.getRawFlag()) {
                    add(diagnostics, "LOCAL_CENTRAL_FLAGS_MISMATCH",
                            "Local general-purpose flags differ from central-directory flags", entry.getName(), null);
                }
                if (method != entry.getMethod()) {
                    add(diagnostics, "LOCAL_CENTRAL_METHOD_MISMATCH",
                            "Local compression method differs from the central-directory method", entry.getName(), null);
                }

                boolean hasDataDescriptor = (flags & 0x0008) != 0;
                long[] localSizes = resolveLocalSizes(channel, offset + 30L + nameLength,
                        extraLength, localSize, localCompressedSize, entry.getName(), diagnostics);
                if (!hasDataDescriptor) {
                    if (localCrc != entry.getCrc()) {
                        add(diagnostics, "LOCAL_CENTRAL_CRC_MISMATCH",
                                "Local CRC differs from the central-directory CRC", entry.getName(), null);
                    }
                    if (localSizes != null
                            && (localSizes[0] != entry.getSize() || localSizes[1] != entry.getCompressedSize())) {
                        add(diagnostics, "LOCAL_CENTRAL_SIZE_MISMATCH",
                                "Local uncompressed or compressed size differs from central-directory metadata",
                                entry.getName(), null);
                    }
                    long dataEnd = dataOffset + entry.getCompressedSize();
                    entryEndOffsets.put(offset, dataEnd);
                } else {
                    if (localCrc != 0 && localCrc != entry.getCrc()) {
                        add(diagnostics, "LOCAL_CENTRAL_CRC_MISMATCH",
                                "Non-zero local CRC differs from the central-directory CRC", entry.getName(), null);
                    }
                    if (localSizes != null
                            && ((localSizes[0] != 0 && localSizes[0] != entry.getSize())
                            || (localSizes[1] != 0 && localSizes[1] != entry.getCompressedSize()))) {
                        add(diagnostics, "LOCAL_CENTRAL_SIZE_MISMATCH",
                                "Non-zero local sizes differ from central-directory metadata",
                                entry.getName(), null);
                    }
                    boolean zip64Descriptor = localSize == 0xffffffffL
                            || localCompressedSize == 0xffffffffL
                            || entry.getSize() > 0xffffffffL
                            || entry.getCompressedSize() > 0xffffffffL;
                    long descriptorOffset = dataOffset + entry.getCompressedSize();
                    long descriptorEnd = validateDataDescriptor(channel, descriptorOffset, entry,
                            zip64Descriptor, diagnostics);
                    if (descriptorEnd > centralDirectoryStart) {
                        add(diagnostics, "DATA_DESCRIPTOR_INVALID",
                                "Data descriptor extends into the central directory", entry.getName(), null);
                        descriptorEnd = centralDirectoryStart;
                    }
                    entryEndOffsets.put(offset, descriptorEnd >= 0 ? descriptorEnd : centralDirectoryStart);
                }
        }

        for (int i = 0; i < ordered.size(); i++) {
            ZipArchiveEntry current = ordered.get(i);
            long nextLocalHeader = i + 1 < ordered.size()
                    ? ordered.get(i + 1).getLocalHeaderOffset()
                    : centralDirectoryStart;
            long entryEnd = entryEndOffsets.getOrDefault(current.getLocalHeaderOffset(),
                    current.getDataOffset() + current.getCompressedSize());
            if (entryEnd > nextLocalHeader) {
                add(diagnostics, "LOCAL_ENTRY_OVERLAP",
                        "A ZIP entry payload or data descriptor overlaps the next local file header or central directory",
                        current.getName(), null);
            }
            if (entryEnd >= 0 && entryEnd < nextLocalHeader) {
                add(diagnostics, "LOCAL_REGION_GAP_UNSUPPORTED",
                        "Unreferenced bytes between local entries and the central directory are not permitted",
                        current.getName(), null);
            }
        }
    }

    private long validateDataDescriptor(FileChannel channel, long offset, ZipArchiveEntry entry,
                                        boolean zip64, List<PackageValidationDiagnostic> diagnostics)
            throws IOException {
        if (offset < 0 || offset > channel.size() - 4) {
            add(diagnostics, "DATA_DESCRIPTOR_INVALID",
                    "ZIP data descriptor is missing or truncated", entry.getName(), null);
            return -1;
        }
        ByteBuffer first = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN);
        readFully(channel, first, offset);
        first.flip();
        long firstValue = Integer.toUnsignedLong(first.getInt());
        boolean hasSignature = firstValue == 0x08074b50L;
        long descriptorOffset = offset + (hasSignature ? 4 : 0);
        int sizeWidth = zip64 ? 8 : 4;
        long descriptorBytes = 4L + (2L * sizeWidth);
        if (descriptorOffset > channel.size() - descriptorBytes) {
            add(diagnostics, "DATA_DESCRIPTOR_INVALID",
                    "ZIP data descriptor is missing or truncated", entry.getName(), null);
            return -1;
        }

        ByteBuffer descriptor = ByteBuffer.allocate((int) descriptorBytes).order(ByteOrder.LITTLE_ENDIAN);
        readFully(channel, descriptor, descriptorOffset);
        descriptor.flip();
        long descriptorCrc = Integer.toUnsignedLong(descriptor.getInt());
        long descriptorCompressedSize = zip64 ? descriptor.getLong()
                : Integer.toUnsignedLong(descriptor.getInt());
        long descriptorSize = zip64 ? descriptor.getLong()
                : Integer.toUnsignedLong(descriptor.getInt());

        if (descriptorCompressedSize < 0 || descriptorSize < 0) {
            add(diagnostics, "DATA_DESCRIPTOR_INVALID",
                    "ZIP data descriptor contains an out-of-range ZIP64 size", entry.getName(), null);
            return -1;
        }
        if (descriptorCrc != entry.getCrc()) {
            add(diagnostics, "DATA_DESCRIPTOR_CRC_MISMATCH",
                    "Data descriptor CRC differs from central-directory metadata", entry.getName(), null);
        }
        if (descriptorCompressedSize != entry.getCompressedSize() || descriptorSize != entry.getSize()) {
            add(diagnostics, "DATA_DESCRIPTOR_SIZE_MISMATCH",
                    "Data descriptor sizes differ from central-directory metadata", entry.getName(), null);
        }
        return descriptorOffset + descriptorBytes;
    }

    private long[] resolveLocalSizes(FileChannel channel, long extraOffset, int extraLength,
                                     long uncompressed32, long compressed32, String entryName,
                                     List<PackageValidationDiagnostic> diagnostics) throws IOException {
        long uncompressed = uncompressed32;
        long compressed = compressed32;
        boolean needsUncompressed64 = uncompressed32 == 0xffffffffL;
        boolean needsCompressed64 = compressed32 == 0xffffffffL;
        ByteBuffer extra = ByteBuffer.allocate(extraLength).order(ByteOrder.LITTLE_ENDIAN);
        if (extraLength > 0) readFully(channel, extra, extraOffset);
        extra.flip();

        boolean zip64Seen = false;
        boolean malformed = false;
        while (extra.hasRemaining()) {
            if (extra.remaining() < 4) {
                malformed = true;
                break;
            }
            int id = Short.toUnsignedInt(extra.getShort());
            int length = Short.toUnsignedInt(extra.getShort());
            if (length > extra.remaining()) {
                malformed = true;
                break;
            }
            int fieldEnd = extra.position() + length;
            if (id == 0x0001) {
                if (zip64Seen) {
                    malformed = true;
                    break;
                }
                zip64Seen = true;
                if (needsUncompressed64) {
                    if (extra.position() + 8 > fieldEnd) { malformed = true; break; }
                    uncompressed = extra.getLong();
                }
                if (needsCompressed64) {
                    if (extra.position() + 8 > fieldEnd) { malformed = true; break; }
                    compressed = extra.getLong();
                }
                if (extra.position() != fieldEnd) {
                    malformed = true;
                    break;
                }
            }
            extra.position(fieldEnd);
        }

        if ((needsUncompressed64 || needsCompressed64) && !zip64Seen) malformed = true;
        if (malformed || uncompressed < 0 || compressed < 0) {
            add(diagnostics, "LOCAL_ZIP64_SIZES_INVALID",
                    "Local ZIP64 size metadata is missing, duplicated, malformed or out of range",
                    entryName, null);
            return null;
        }
        return new long[] { uncompressed, compressed };
    }

    private static void readFully(FileChannel channel, ByteBuffer buffer, long position) throws IOException {
        while (buffer.hasRemaining()) {
            int read = channel.read(buffer, position);
            if (read < 0) throw new IOException("Unexpected end of ZIP archive");
            if (read == 0) throw new IOException("File channel made no progress while reading ZIP archive");
            position += read;
        }
    }

    private PluginPackageIndex toIndex(JsonNode root, List<PackageValidationDiagnostic> diagnostics) {
        try {
            JsonNode metadata = root.path("metadata");
            List<PluginPackageIndex.FileEntry> files = new ArrayList<>();
            for (JsonNode file : root.path("files")) {
                files.add(new PluginPackageIndex.FileEntry(
                        file.path("path").asText(),
                        file.path("size").longValue(),
                        file.path("sha256").asText()));
            }
            return new PluginPackageIndex(root.path("apiVersion").asText(), root.path("kind").asText(),
                    metadata.path("id").asText(), metadata.path("version").asText(),
                    metadata.path("manifestPath").asText(), files);
        } catch (RuntimeException ex) {
            add(diagnostics, "PACKAGE_INDEX_MODEL_INVALID", "Package index could not be represented", INDEX_PATH, null);
            return null;
        }
    }

    private void validateIndexPaths(PluginPackageIndex index, List<PackageValidationDiagnostic> diagnostics) {
        validateEntryName(index.manifestPath(), diagnostics);
        if (index.manifestPath().equals(INDEX_PATH)) {
            add(diagnostics, "MANIFEST_PATH_INVALID", "Manifest path must not refer to the package index", index.manifestPath(), "/metadata/manifestPath");
        }
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < index.files().size(); i++) {
            PluginPackageIndex.FileEntry file = index.files().get(i);
            validateEntryName(file.path(), diagnostics);
            if (!seen.add(file.path())) {
                add(diagnostics, "DUPLICATE_INDEX_PATH", "Package index contains a duplicate file path", file.path(), "/files/" + i + "/path");
            }
            if (file.path().equals(INDEX_PATH)) {
                add(diagnostics, "INDEX_SELF_REFERENCE", "Package index must not include itself in the file inventory", file.path(), "/files/" + i + "/path");
            }
            if (file.size() < 0 || file.size() > limits.maxEntryBytes()) {
                add(diagnostics, "ENTRY_SIZE_LIMIT_EXCEEDED", "Declared file size is outside the configured limit", file.path(), "/files/" + i + "/size");
            }
        }
        if (!seen.contains(index.manifestPath())) {
            add(diagnostics, "MANIFEST_NOT_IN_INVENTORY", "The referenced manifest must be included in the file inventory", index.manifestPath(), "/metadata/manifestPath");
        }
        List<String> paths = new ArrayList<>(seen);
        paths.sort(String::compareTo);
        for (int i = 0; i + 1 < paths.size(); i++) {
            String path = paths.get(i);
            if (paths.get(i + 1).startsWith(path + "/")) {
                add(diagnostics, "FILE_DIRECTORY_PREFIX_CONFLICT", "A file path cannot also be a parent directory", path, null);
            }
        }
    }

    private void validateEntryName(String name, List<PackageValidationDiagnostic> diagnostics) {
        if (name == null || name.isEmpty() || name.startsWith("/") || name.startsWith("\\")
                || name.contains("\\") || name.indexOf('\0') >= 0 || name.contains(":")
                || name.contains("?") || name.contains("#") || !Normalizer.isNormalized(name, Normalizer.Form.NFC)) {
            add(diagnostics, "ARCHIVE_PATH_INVALID", "Archive entry path is not a canonical portable relative path", name, null);
            return;
        }
        String[] segments = name.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                add(diagnostics, "ARCHIVE_PATH_INVALID", "Archive entry path contains an empty or traversal segment", name, null);
                return;
            }
            for (int offset = 0; offset < segment.length();) {
                int codePoint = segment.codePointAt(offset);
                if (Character.isISOControl(codePoint)) {
                    add(diagnostics, "ARCHIVE_PATH_INVALID", "Archive entry path contains a control character", name, null);
                    return;
                }
                offset += Character.charCount(codePoint);
            }
        }
    }

    private byte[] readBounded(ZipFile zip, ZipArchiveEntry entry, int maxBytes, String limitCode, List<PackageValidationDiagnostic> diagnostics) throws IOException {
        try (InputStream input = zip.getInputStream(entry); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (read > maxBytes - output.size()) {
                    add(diagnostics, limitCode, "Package index exceeds the configured byte limit", entry.getName(), null);
                    return null;
                }
                output.write(buffer, 0, read);
            }
            CRC32 crc = new CRC32();
            crc.update(output.toByteArray());
            if (entry.getCrc() >= 0 && crc.getValue() != entry.getCrc()) {
                add(diagnostics, "CRC_MISMATCH", "Package index CRC differs from ZIP metadata", entry.getName(), null);
                return null;
            }
            long compressed = entry.getCompressedSize();
            if (compressed == 0 && output.size() > 0
                    || compressed > 0 && (double) output.size() / compressed > limits.maxCompressionRatio()) {
                add(diagnostics, "COMPRESSION_RATIO_LIMIT_EXCEEDED", "Package index exceeds the configured compression-ratio limit", entry.getName(), null);
                return null;
            }
            return output.toByteArray();
        }
    }

    private StreamedFile streamAndDigest(ZipFile zip, ZipArchiveEntry entry, boolean capture, long remainingTotal,
                                         List<PackageValidationDiagnostic> diagnostics) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            CRC32 crc = new CRC32();
            ByteArrayOutputStream captured = capture ? new ByteArrayOutputStream() : null;
            long count = 0;
            try (InputStream input = zip.getInputStream(entry)) {
                byte[] buffer = new byte[8192];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (read > limits.maxEntryBytes() - count || read > remainingTotal - count) {
                        add(diagnostics, "STREAM_SIZE_LIMIT_EXCEEDED", "Actual decompressed bytes exceed a configured limit", entry.getName(), null);
                        return null;
                    }
                    count += read;
                    digest.update(buffer, 0, read);
                    crc.update(buffer, 0, read);
                    if (captured != null) {
                        if (count > limits.maxManifestBytes()) {
                            add(diagnostics, "MANIFEST_SIZE_LIMIT_EXCEEDED", "Embedded manifest exceeds the configured byte limit", entry.getName(), null);
                            return null;
                        }
                        captured.write(buffer, 0, read);
                    }
                }
            }
            return new StreamedFile(count, HexFormat.of().formatHex(digest.digest()), crc.getValue(),
                    captured == null ? null : captured.toByteArray());
        } catch (IOException | NoSuchAlgorithmException ex) {
            add(diagnostics, "ENTRY_READ_FAILED", "Archive entry could not be completely read and verified", entry.getName(), null);
            return null;
        }
    }

    private static InputStream requiredSchema() {
        InputStream stream = PluginPackageValidator.class.getResourceAsStream("/schemas/plugin-package/v1/schema.json");
        if (stream == null) throw new IllegalStateException("Missing bundled plugin package index schema");
        return stream;
    }

    private static void add(List<PackageValidationDiagnostic> diagnostics, String code, String message,
                            String entryPath, String pointer) {
        diagnostics.add(new PackageValidationDiagnostic(code, PackageValidationDiagnostic.Severity.ERROR,
                message, entryPath, pointer));
    }

    private static boolean hasErrors(List<PackageValidationDiagnostic> diagnostics) {
        return diagnostics.stream().anyMatch(d -> d.severity() == PackageValidationDiagnostic.Severity.ERROR);
    }

    private static String safeMessage(Exception ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) return ex.getClass().getSimpleName();
        return message.length() > 240 ? message.substring(0, 240) : message;
    }

    private record StreamedFile(long size, String sha256, long crc32, byte[] captured) { }
}
