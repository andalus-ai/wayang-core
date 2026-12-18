package tech.kayys.wayang.core.packagevalidation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Adversarial package conformance cases. These tests exercise the public
 * validator boundary using byte-level archives; they do not rely on extraction.
 */
class PluginPackageAdversarialConformanceTest {
    private static final byte[] MANIFEST = """
            {
              "apiVersion": "1.0",
              "kind": "Plugin",
              "metadata": {"id": "acme.csv-tools", "version": "1.2.3", "publisher": "Acme"},
              "spec": {
                "runtimeCompatibility": ">=0.0.1 <1.0.0",
                "provides": {"components": [{"id": "acme.csv-reader", "version": "1.0.0"}]},
                "dependencies": [],
                "permissions": []
              }
            }
            """.getBytes(StandardCharsets.UTF_8);

    @TempDir
    Path temporaryDirectory;

    @Test
    void rejectsDuplicateJsonKeysBeforeSchemaAdaptation() throws Exception {
        Path archive = archive("payload/readme.txt", bytes("ok"),
                indexWithDuplicateMetadataKey());
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "PACKAGE_INDEX_INVALID_JSON"));
    }

    @Test
    void rejectsNonNfcUnicodeArchiveNames() throws Exception {
        String decomposed = "payload/cafe\u0301.txt";
        Path archive = archive(decomposed, bytes("x"), null);
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "ARCHIVE_PATH_INVALID"));
    }

    @Test
    void rejectsFileDirectoryPrefixCollisionsInIndex() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put("payload", bytes("file"));
        entries.put("payload/readme.txt", bytes("child"));
        String prefixCollisionIndex = ("""
                {"apiVersion":"1.0","kind":"PluginPackage",
                 "metadata":{"id":"acme.csv-tools","version":"1.2.3","manifestPath":"plugin-manifest.json"},
                 "files":[
                   {"path":"plugin-manifest.json","size":%d,"sha256":"%s"},
                   {"path":"payload","size":4,"sha256":"%s"},
                   {"path":"payload/readme.txt","size":5,"sha256":"%s"}]}
                """).formatted(MANIFEST.length, sha256(MANIFEST), sha256(bytes("file")),
                sha256(bytes("child"))).getBytes(StandardCharsets.UTF_8);
        entries.put(PluginPackageValidator.INDEX_PATH, prefixCollisionIndex);
        Path archive = writeZip(entries);
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "FILE_DIRECTORY_PREFIX_CONFLICT"));
    }

    @Test
    void rejectsUndeclaredArchiveFiles() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put("payload/readme.txt", bytes("declared"));
        entries.put("payload/hidden.txt", bytes("not declared"));
        entries.put(PluginPackageValidator.INDEX_PATH,
                index(entries, "payload/readme.txt", false));
        var result = new PluginPackageValidator().validate(writeZip(entries));
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "UNDECLARED_ARCHIVE_FILE"));
    }

    @Test
    void enforcesPerEntryAndAggregateDecompressedByteLimits() throws Exception {
        byte[] payload = new byte[2_048];
        Map<String, byte[]> entries = standardEntries("payload/large.bin", payload);
        Path archive = writeZip(withIndex(entries, "payload/large.bin"));
        var perEntry = new PluginPackageValidator(new PackageValidationLimits(
                1_000_000, 100, 1_024, 10_000, 1_000, 64_000, 4_096)).validate(archive);
        assertFalse(perEntry.isValid());
        assertTrue(hasCode(perEntry, "ENTRY_SIZE_LIMIT_EXCEEDED"));

        Map<String, byte[]> smaller = standardEntries("payload/medium.bin", new byte[700]);
        Path aggregateArchive = writeZip(withIndex(smaller, "payload/medium.bin"));
        var aggregate = new PluginPackageValidator(new PackageValidationLimits(
                1_000_000, 100, 2_000, 900, 1_000, 64_000, 4_096)).validate(aggregateArchive);
        assertFalse(aggregate.isValid());
        assertTrue(hasCode(aggregate, "STREAM_SIZE_LIMIT_EXCEEDED")
                || hasCode(aggregate, "TOTAL_SIZE_LIMIT_EXCEEDED"));
    }

    @Test
    void enforcesCompressionRatioDuringPackageValidation() throws Exception {
        byte[] payload = new byte[8_192];
        Map<String, byte[]> entries = standardEntries("payload/repetitive.bin", payload);
        Path archive = writeZip(withIndex(entries, "payload/repetitive.bin"));
        var result = new PluginPackageValidator(new PackageValidationLimits(
                1_000_000, 100, 16_000, 32_000, 2.0, 64_000, 4_096)).validate(archive);
        assertFalse(result.isValid());
        assertTrue(hasCode(result, "COMPRESSION_RATIO_LIMIT_EXCEEDED"));
    }

    @Test
    void returnsDiagnosticsInStableOrderAcrossRepeatedRuns() throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put("../escape.txt", bytes("x"));
        entries.put("payload/undeclared.txt", bytes("y"));
        entries.put(PluginPackageValidator.INDEX_PATH,
                index(entries, "payload/undeclared.txt", false));
        Path archive = writeZip(entries);
        var first = new PluginPackageValidator().validate(archive);
        var second = new PluginPackageValidator().validate(archive);
        assertFalse(first.isValid());
        assertEquals(first.diagnostics(), second.diagnostics());
        assertTrue(first.diagnostics().stream().map(PackageValidationDiagnostic::code)
                .toList().equals(first.diagnostics().stream()
                        .map(PackageValidationDiagnostic::code).sorted().toList()));
    }

    private Map<String, byte[]> standardEntries(String payloadPath, byte[] payload) {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put(payloadPath, payload);
        return entries;
    }

    private Map<String, byte[]> withIndex(Map<String, byte[]> files, String payloadPath) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>(files);
        entries.put(PluginPackageValidator.INDEX_PATH, index(files, payloadPath, false));
        return entries;
    }

    private Path archive(String payloadPath, byte[] payload, byte[] customIndex) throws Exception {
        Map<String, byte[]> entries = standardEntries(payloadPath, payload);
        entries.put(PluginPackageValidator.INDEX_PATH,
                customIndex == null ? index(entries, payloadPath, false) : customIndex);
        return writeZip(entries);
    }

    private byte[] indexWithDuplicateMetadataKey() throws Exception {
        String json = """
                {"apiVersion":"1.0","kind":"PluginPackage",
                 "metadata":{"id":"acme.csv-tools","id":"acme.csv-tools",
                 "version":"1.2.3","manifestPath":"plugin-manifest.json"},
                 "files":[{"path":"plugin-manifest.json","size":%d,"sha256":"%s"},
                 {"path":"payload/readme.txt","size":2,"sha256":"%s"}]}
                """.formatted(MANIFEST.length, sha256(MANIFEST), sha256(bytes("ok")));
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private byte[] index(Map<String, byte[]> files, String payloadPath, boolean badDigest) throws Exception {
        byte[] payload = files.get(payloadPath);
        String payloadDigest = badDigest ? "0".repeat(64) : sha256(payload);
        return ("""
                {"apiVersion":"1.0","kind":"PluginPackage",
                 "metadata":{"id":"acme.csv-tools","version":"1.2.3","manifestPath":"plugin-manifest.json"},
                 "files":[
                   {"path":"plugin-manifest.json","size":%d,"sha256":"%s"},
                   {"path":"%s","size":%d,"sha256":"%s"}]}
                """).formatted(MANIFEST.length, sha256(MANIFEST), payloadPath,
                payload.length, payloadDigest).getBytes(StandardCharsets.UTF_8);
    }

    private Path writeZip(Map<String, byte[]> entries) throws Exception {
        Path archive = Files.createTempFile(temporaryDirectory, "adversarial-plugin-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                output.putNextEntry(new ZipEntry(entry.getKey()));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
        return archive;
    }

    private static boolean hasCode(PackageValidationResult result, String code) {
        return result.diagnostics().stream().anyMatch(d -> d.code().equals(code));
    }

    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    private static String sha256(byte[] value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }
}
