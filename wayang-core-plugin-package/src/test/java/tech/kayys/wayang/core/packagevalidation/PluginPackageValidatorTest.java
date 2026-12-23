package tech.kayys.wayang.core.packagevalidation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.HexFormat;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginPackageValidatorTest {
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
    void acceptsManifestV1PackageWithExactInventoryAndDigests() throws Exception {
        Path archive = packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", false);
        var result = new PluginPackageValidator().validate(archive);
        assertTrue(result.isValid(), result.diagnostics().toString());
        assertTrue(result.index().files().size() == 2);
    }

    @Test
    void detailedValidationExposesExactEmbeddedManifestDigestOnlyForValidPackages() throws Exception {
        PluginPackageValidator validator = new PluginPackageValidator();
        var valid = validator.validateDetailed(
                packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", false));

        assertTrue(valid.isValid(), valid.diagnostics().toString());
        assertEquals("sha256:" + sha256(MANIFEST), valid.manifestDigest());
        assertEquals("acme.csv-tools", valid.index().pluginId());

        var invalid = validator.validateDetailed(
                packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", true));
        assertFalse(invalid.isValid());
        assertNull(invalid.manifestDigest());
    }

    @Test
    void rejectsSymbolicLinkPackagePath() throws Exception {
        Path target = packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", false);
        Path symbolicLink = temporaryDirectory.resolve("plugin-link.zip");
        try {
            Files.createSymbolicLink(symbolicLink, target);
        } catch (java.io.IOException | UnsupportedOperationException | SecurityException ex) {
            Assumptions.abort("Symbolic links are unavailable to this test process: " + ex.getClass().getSimpleName());
        }

        var result = new PluginPackageValidator().validate(symbolicLink);

        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code().equals("PACKAGE_NOT_REGULAR_FILE")),
                result.diagnostics().toString());
    }

    @Test
    void rejectsDirectoryPackagePath() throws Exception {
        var result = new PluginPackageValidator().validate(temporaryDirectory);

        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code().equals("PACKAGE_NOT_REGULAR_FILE")),
                result.diagnostics().toString());
    }

    @Test
    void rejectsDanglingSymbolicLinkPackagePath() throws Exception {
        Path symbolicLink = temporaryDirectory.resolve("dangling-plugin-link.zip");
        try {
            Files.createSymbolicLink(symbolicLink, temporaryDirectory.resolve("missing-target.zip"));
        } catch (java.io.IOException | UnsupportedOperationException | SecurityException ex) {
            Assumptions.abort("Symbolic links are unavailable to this test process: " + ex.getClass().getSimpleName());
        }

        var result = new PluginPackageValidator().validate(symbolicLink);

        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code().equals("PACKAGE_NOT_REGULAR_FILE")),
                result.diagnostics().toString());
    }

    @Test
    void rejectsDigestMismatch() throws Exception {
        Path archive = packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", true);
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("SHA256_MISMATCH")));
    }

    @Test
    void rejectsPackageIndexBeyondConfiguredByteLimit() throws Exception {
        Path archive = packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", false);
        PackageValidationLimits defaults = PackageValidationLimits.defaults();
        PackageValidationLimits limits = new PackageValidationLimits(
                defaults.maxArchiveBytes(),
                defaults.maxEntries(),
                defaults.maxEntryBytes(),
                defaults.maxTotalUncompressedBytes(),
                defaults.maxCompressionRatio(),
                64,
                defaults.maxManifestBytes());

        var result = new PluginPackageValidator(limits).validate(archive);

        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code().equals("INDEX_SIZE_LIMIT_EXCEEDED")), result.diagnostics().toString());
    }

    @Test
    void rejectsManifestBeyondConfiguredCaptureLimit() throws Exception {
        Path archive = packageArchive("acme.csv-tools", "1.2.3", "payload/readme.txt", false);
        PackageValidationLimits defaults = PackageValidationLimits.defaults();
        PackageValidationLimits limits = new PackageValidationLimits(
                defaults.maxArchiveBytes(),
                defaults.maxEntries(),
                defaults.maxEntryBytes(),
                defaults.maxTotalUncompressedBytes(),
                defaults.maxCompressionRatio(),
                defaults.maxIndexBytes(),
                64);

        var result = new PluginPackageValidator(limits).validate(archive);

        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream()
                .anyMatch(d -> d.code().equals("MANIFEST_SIZE_LIMIT_EXCEEDED")), result.diagnostics().toString());
    }

    @Test
    void rejectsTraversalEntryEvenWhenItIsDeclared() throws Exception {
        byte[] payload = "unsafe".getBytes(StandardCharsets.UTF_8);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put("../outside.txt", payload);
        entries.put(PluginPackageValidator.INDEX_PATH,
                index("acme.csv-tools", "1.2.3", "../outside.txt", payload, false));
        Path archive = writeZip(entries);
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("ARCHIVE_PATH_INVALID")));
    }

    @Test
    void rejectsPackageIdentityMismatch() throws Exception {
        Path archive = packageArchive("acme.other", "1.2.3", "payload/readme.txt", false);
        var result = new PluginPackageValidator().validate(archive);
        assertFalse(result.isValid());
        assertTrue(result.diagnostics().stream().anyMatch(d -> d.code().equals("PACKAGE_PLUGIN_ID_MISMATCH")));
    }

    private Path packageArchive(String id, String version, String payloadPath, boolean badDigest) throws Exception {
        byte[] payload = "package documentation".getBytes(StandardCharsets.UTF_8);
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("plugin-manifest.json", MANIFEST);
        entries.put(payloadPath, payload);
        entries.put(PluginPackageValidator.INDEX_PATH,
                index(id, version, payloadPath, payload, badDigest));
        return writeZip(entries);
    }

    private byte[] index(String id, String version, String payloadPath, byte[] payload, boolean badDigest) throws Exception {
        String manifestDigest = sha256(MANIFEST);
        String payloadDigest = badDigest ? "0".repeat(64) : sha256(payload);
        String json = """
                {
                  "apiVersion": "1.0",
                  "kind": "PluginPackage",
                  "metadata": {
                    "id": "%s",
                    "version": "%s",
                    "manifestPath": "plugin-manifest.json"
                  },
                  "files": [
                    {"path": "plugin-manifest.json", "size": %d, "sha256": "%s"},
                    {"path": "%s", "size": %d, "sha256": "%s"}
                  ]
                }
                """.formatted(id, version, MANIFEST.length, manifestDigest,
                payloadPath, payload.length, payloadDigest);
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private Path writeZip(Map<String, byte[]> entries) throws Exception {
        Path archive = Files.createTempFile(temporaryDirectory, "plugin-", ".zip");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                output.putNextEntry(new ZipEntry(entry.getKey()));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }
        return archive;
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
