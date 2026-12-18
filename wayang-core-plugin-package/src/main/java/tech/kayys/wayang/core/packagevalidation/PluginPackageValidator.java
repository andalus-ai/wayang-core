package tech.kayys.wayang.core.packagevalidation;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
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
        List<PackageValidationDiagnostic> diagnostics = new ArrayList<>();
        if (archive == null) {
            add(diagnostics, "PACKAGE_PATH_REQUIRED", "Package archive path is required", null, null);
            return new PackageValidationResult(null, diagnostics);
        }
        try {
            if (Files.isSymbolicLink(archive) || !Files.isRegularFile(archive, LinkOption.NOFOLLOW_LINKS)) {
                add(diagnostics, "PACKAGE_NOT_REGULAR_FILE", "Package must be a regular, non-symbolic-link file", null, null);
                return new PackageValidationResult(null, diagnostics);
            }
            long archiveBytes = Files.size(archive);
            if (archiveBytes > limits.maxArchiveBytes()) {
                add(diagnostics, "ARCHIVE_SIZE_LIMIT_EXCEEDED", "Compressed archive exceeds the configured byte limit", null, null);
                return new PackageValidationResult(null, diagnostics);
            }
            return validateZip(archive, diagnostics);
        } catch (IOException | RuntimeException ex) {
            add(diagnostics, "ARCHIVE_INVALID", "Archive could not be safely inspected: " + safeMessage(ex), null, null);
            return new PackageValidationResult(null, diagnostics);
        }
    }

    private PackageValidationResult validateZip(Path archive, List<PackageValidationDiagnostic> diagnostics) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            List<ZipArchiveEntry> entries = new ArrayList<>();
            Map<String, ZipArchiveEntry> byName = new HashMap<>();
            Enumeration<ZipArchiveEntry> enumeration = zip.getEntries();
            while (enumeration.hasMoreElements()) {
                ZipArchiveEntry entry = enumeration.nextElement();
                if (entries.size() >= limits.maxEntries()) {
                    add(diagnostics, "ENTRY_COUNT_LIMIT_EXCEEDED", "Archive contains more entries than the configured limit", null, null);
                    return new PackageValidationResult(null, diagnostics);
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
            if (hasErrors(diagnostics)) return new PackageValidationResult(null, diagnostics);

            ZipArchiveEntry indexEntry = byName.get(INDEX_PATH);
            if (indexEntry == null) {
                add(diagnostics, "PACKAGE_INDEX_MISSING", "Archive must contain " + INDEX_PATH, INDEX_PATH, null);
                return new PackageValidationResult(null, diagnostics);
            }
            byte[] indexBytes = readBounded(zip, indexEntry, limits.maxIndexBytes(), "INDEX_SIZE_LIMIT_EXCEEDED", diagnostics);
            if (indexBytes == null) return new PackageValidationResult(null, diagnostics);
            JsonNode indexJson;
            try {
                indexJson = mapper.readTree(indexBytes);
            } catch (IOException ex) {
                add(diagnostics, "PACKAGE_INDEX_INVALID_JSON", "Package index is not valid JSON", INDEX_PATH, null);
                return new PackageValidationResult(null, diagnostics);
            }
            List<Error> schemaErrors = indexSchema.validate(indexJson, InputFormat.JSON);
            for (Error error : schemaErrors) {
                add(diagnostics, "PACKAGE_INDEX_SCHEMA_VIOLATION", "Package index does not match the v1 schema: " + error.getMessage(), INDEX_PATH, error.getInstanceLocation().toString());
            }
            if (!schemaErrors.isEmpty()) return new PackageValidationResult(null, diagnostics);

            PluginPackageIndex index = toIndex(indexJson, diagnostics);
            if (index == null) return new PackageValidationResult(null, diagnostics);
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
            if (hasErrors(diagnostics)) return new PackageValidationResult(index, diagnostics);

            long totalBytes = 0;
            byte[] manifestBytes = null;
            Map<String, PluginPackageIndex.FileEntry> fileByPath = new HashMap<>();
            for (PluginPackageIndex.FileEntry file : index.files()) fileByPath.put(file.path(), file);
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
                if (file.path().equals(index.manifestPath())) manifestBytes = streamed.captured();
            }
            if (manifestBytes != null && !hasErrors(diagnostics)) {
                try {
                    PluginManifestDocument manifest = manifestParser.parse(new String(manifestBytes, StandardCharsets.UTF_8));
                    if (!manifest.id().toString().equals(index.pluginId())) {
                        add(diagnostics, "PACKAGE_PLUGIN_ID_MISMATCH", "Package index plugin ID does not match the embedded manifest", index.manifestPath(), "/metadata/id");
                    }
                    if (!manifest.version().toString().equals(index.pluginVersion())) {
                        add(diagnostics, "PACKAGE_PLUGIN_VERSION_MISMATCH", "Package index version does not match the embedded manifest", index.manifestPath(), "/metadata/version");
                    }
                } catch (RuntimeException ex) {
                    add(diagnostics, "EMBEDDED_MANIFEST_INVALID", "Embedded plugin manifest failed schema or semantic validation: " + safeMessage(ex), index.manifestPath(), null);
                }
            }
            return new PackageValidationResult(index, diagnostics);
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
        for (String path : paths) {
            for (String other : paths) {
                if (!path.equals(other) && other.startsWith(path + "/")) {
                    add(diagnostics, "FILE_DIRECTORY_PREFIX_CONFLICT", "A file path cannot also be a parent directory", path, null);
                }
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
                if (output.size() + read > maxBytes) {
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
            if (compressed > 0 && (double) output.size() / compressed > limits.maxCompressionRatio()) {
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
                    count += read;
                    if (count > limits.maxEntryBytes() || count > remainingTotal) {
                        add(diagnostics, "STREAM_SIZE_LIMIT_EXCEEDED", "Actual decompressed bytes exceed a configured limit", entry.getName(), null);
                        return null;
                    }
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
    private static final class BoundedReadException extends IOException {
        private final String code;
        private BoundedReadException(String code) { this.code = code; }
    }
}
