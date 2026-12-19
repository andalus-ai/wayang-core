package tech.kayys.wayang.core.packagevalidation.testkit;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import tech.kayys.wayang.core.packagevalidation.PackageValidationResult;
import tech.kayys.wayang.core.packagevalidation.PluginPackageValidator;

/** Publisher-facing helpers that exercise the same validator used by hosts. */
public final class PluginPackageTestkit {
    public static final String INDEX_PATH = "wayang-plugin-package.json";

    private PluginPackageTestkit() {
    }

    public static PackageValidationResult validate(Path archive) {
        return new PluginPackageValidator().validate(Objects.requireNonNull(archive, "archive"));
    }

    public static PackageValidationResult assertValid(Path archive) {
        PackageValidationResult result = validate(archive);
        if (!result.isValid()) {
            throw new AssertionError("Plugin package is not conformant: " + result.diagnostics());
        }
        return result;
    }

    public static PackageValidationResult assertInvalid(Path archive, String... expectedDiagnosticCodes) {
        PackageValidationResult result = validate(archive);
        if (result.isValid()) {
            throw new AssertionError("Expected invalid plugin package, but validation succeeded");
        }
        for (String expected : expectedDiagnosticCodes) {
            boolean found = result.diagnostics().stream().anyMatch(diagnostic -> diagnostic.code().equals(expected));
            if (!found) {
                throw new AssertionError("Expected diagnostic " + expected + " but got " + result.diagnostics());
            }
        }
        return result;
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", ex);
        }
    }

    static byte[] utf8(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
