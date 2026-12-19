package tech.kayys.wayang.core.packagevalidation.testkit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginPackageBuilderTest {
    private static final byte[] MANIFEST = PluginPackageTestkit.utf8("""
            {
              "apiVersion": "1.0",
              "kind": "Plugin",
              "metadata": {
                "id": "acme.csv-tools",
                "version": "1.2.3",
                "publisher": "Acme",
                "license": "Apache-2.0"
              },
              "spec": {
                "runtimeCompatibility": ">=0.0.1 <1.0.0",
                "provides": {
                  "components": [
                    { "id": "acme.csv-reader", "version": "1.0.0" },
                    { "id": "acme.csv-writer", "version": "1.1.0" }
                  ]
                },
                "dependencies": [],
                "permissions": ["filesystem:read"]
              }
            }
            """);

    @TempDir
    Path temporaryDirectory;

    @Test
    void buildsDeterministicPackageAcceptedByHostValidator() throws Exception {
        Path first = temporaryDirectory.resolve("first.wayang-plugin.zip");
        Path second = temporaryDirectory.resolve("second.wayang-plugin.zip");

        PluginPackageBuilder.forPlugin("acme.csv-tools", "1.2.3", "plugin-manifest.json", MANIFEST)
                .addFile("payload/README.md", PluginPackageTestkit.utf8("Example package payload.\n"))
                .writeTo(first);
        PluginPackageBuilder.forPlugin("acme.csv-tools", "1.2.3", "plugin-manifest.json", MANIFEST)
                .addFile("payload/README.md", PluginPackageTestkit.utf8("Example package payload.\n"))
                .writeTo(second);

        assertArrayEquals(Files.readAllBytes(first), Files.readAllBytes(second));
        assertTrue(PluginPackageTestkit.assertValid(first).isValid());
    }

    @Test
    void rejectsUnsafeAndDuplicatePathsBeforeWriting() {
        PluginPackageBuilder builder = PluginPackageBuilder.forPlugin(
                "acme.csv-tools", "1.2.3", "plugin-manifest.json", MANIFEST);
        assertThrows(IllegalArgumentException.class,
                () -> builder.addFile("../escape.txt", PluginPackageTestkit.utf8("no")));
        assertThrows(IllegalArgumentException.class,
                () -> builder.addFile("payload\\escape.txt", PluginPackageTestkit.utf8("no")));
        assertThrows(IllegalArgumentException.class,
                () -> builder.addFile("plugin-manifest.json", PluginPackageTestkit.utf8("duplicate")));
    }

    @Test
    void rejectsFileDirectoryPrefixConflicts() {
        PluginPackageBuilder builder = PluginPackageBuilder.forPlugin(
                "acme.csv-tools", "1.2.3", "plugin-manifest.json", MANIFEST);
        builder.addFile("payload", PluginPackageTestkit.utf8("file"));
        assertThrows(IllegalArgumentException.class,
                () -> builder.addFile("payload/readme.txt", PluginPackageTestkit.utf8("child")));
    }
    @Test
    void detectsPrefixConflictsEvenWhenAnotherPathSortsBetweenThem() {
        PluginPackageBuilder builder = PluginPackageBuilder.forPlugin(
                "acme.csv-tools", "1.2.3", "plugin-manifest.json", MANIFEST);
        builder.addFile("a-b.txt", PluginPackageTestkit.utf8("sibling"));
        builder.addFile("a", PluginPackageTestkit.utf8("file"));
        assertThrows(IllegalArgumentException.class,
                () -> builder.addFile("a/child.txt", PluginPackageTestkit.utf8("child")));
    }

    @Test
    void checkedInSamplePackageMatchesBuilderOutputAndHostValidator() throws Exception {
        byte[] manifest = sampleResource("plugin-manifest.json");
        byte[] payload = sampleResource("payload/README.md");
        Path archive = temporaryDirectory.resolve("sample.wayang-plugin.zip");
        PluginPackageBuilder.forPlugin("acme.csv-tools", "1.2.3", "plugin-manifest.json", manifest)
                .addFile("payload/README.md", payload)
                .writeTo(archive);

        assertTrue(PluginPackageTestkit.assertValid(archive).isValid());
        ObjectMapper mapper = new ObjectMapper();
        JsonNode expectedIndex = mapper.readTree(sampleResource("wayang-plugin-package.json"));
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry indexEntry = zip.getEntry(PluginPackageTestkit.INDEX_PATH);
            try (InputStream input = zip.getInputStream(indexEntry)) {
                assertEquals(expectedIndex, mapper.readTree(input));
            }
        }
    }

    private static byte[] sampleResource(String name) throws IOException {
        try (InputStream input = PluginPackageBuilderTest.class.getResourceAsStream("/sample/" + name)) {
            if (input == null) throw new IOException("Missing sample package resource: " + name);
            return input.readAllBytes();
        }
    }

}
