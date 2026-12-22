package tech.kayys.wayang.core.packagevalidation;

/**
 * Detailed, non-executing package validation outcome.
 *
 * @param validation the compatibility validation result
 * @param manifestDigest SHA-256 of the exact embedded manifest bytes, prefixed
 *                       with {@code sha256:}; null unless the package is valid
 */
public record PluginPackageValidationReport(
        PackageValidationResult validation,
        String manifestDigest) {

    public PluginPackageValidationReport {
        java.util.Objects.requireNonNull(validation, "validation");
        if (validation.isValid()
                && (manifestDigest == null || !manifestDigest.matches("(?i)sha256:[0-9a-f]{64}"))) {
            throw new IllegalArgumentException("A valid package report requires the embedded manifest digest");
        }
        if (!validation.isValid() && manifestDigest != null) {
            throw new IllegalArgumentException("An invalid package report must not expose a manifest digest");
        }
    }

    public boolean isValid() {
        return validation.isValid();
    }

    public PluginPackageIndex index() {
        return validation.index();
    }

    public java.util.List<PackageValidationDiagnostic> diagnostics() {
        return validation.diagnostics();
    }
}
