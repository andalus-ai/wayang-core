package tech.kayys.wayang.core.manifest;

/** Raised when a plugin manifest cannot be interpreted without guessing. */
public final class PluginManifestParseException extends IllegalArgumentException {
    public PluginManifestParseException(String message) {
        super(message);
    }

    public PluginManifestParseException(String message, Throwable cause) {
        super(message, cause);
    }
}
