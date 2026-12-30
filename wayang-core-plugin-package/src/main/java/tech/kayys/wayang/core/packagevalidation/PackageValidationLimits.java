package tech.kayys.wayang.core.packagevalidation;

/** Explicit resource limits applied before and during archive decompression. */
public record PackageValidationLimits(
        long maxArchiveBytes,
        int maxEntries,
        long maxEntryBytes,
        long maxTotalUncompressedBytes,
        double maxCompressionRatio,
        int maxIndexBytes,
        int maxManifestBytes) {

    public PackageValidationLimits {
        if (maxArchiveBytes <= 0 || maxEntries <= 0 || maxEntryBytes <= 0
                || maxTotalUncompressedBytes <= 0 || !Double.isFinite(maxCompressionRatio) || maxCompressionRatio < 1.0
                || maxIndexBytes <= 0 || maxManifestBytes <= 0) {
            throw new IllegalArgumentException("All package validation limits must be positive; compression ratio must be at least 1");
        }
    }

    public static PackageValidationLimits defaults() {
        return new PackageValidationLimits(
                128L * 1024 * 1024,
                10_000,
                64L * 1024 * 1024,
                256L * 1024 * 1024,
                100.0,
                1024 * 1024,
                4 * 1024 * 1024);
    }
}
