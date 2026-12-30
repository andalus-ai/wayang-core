package tech.kayys.wayang.core.packagevalidation;

/** Stable machine-readable package conformance finding. */
public record PackageValidationDiagnostic(
        String code,
        Severity severity,
        String message,
        String entryPath,
        String jsonPointer) implements Comparable<PackageValidationDiagnostic> {

    public enum Severity { ERROR, WARNING }

    public PackageValidationDiagnostic {
        if (code == null || code.isBlank()) throw new IllegalArgumentException("code is required");
        if (severity == null) throw new NullPointerException("severity");
        if (message == null || message.isBlank()) throw new IllegalArgumentException("message is required");
    }

    @Override
    public int compareTo(PackageValidationDiagnostic other) {
        int result = code.compareTo(other.code);
        if (result == 0) result = nullSafe(entryPath).compareTo(nullSafe(other.entryPath));
        if (result == 0) result = nullSafe(jsonPointer).compareTo(nullSafe(other.jsonPointer));
        if (result == 0) result = message.compareTo(other.message);
        return result;
    }

    private static String nullSafe(String value) { return value == null ? "" : value; }
}
