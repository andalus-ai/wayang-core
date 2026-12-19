package tech.kayys.wayang.core.model;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Open vocabulary for typed plugin contributions. The surface identifies which
 * host-facing contract family consumes the declaration; it does not activate it.
 */
public record PluginContributionKind(String value, PluginContributionSurface surface) {
    private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9]*(?:[._-][a-z0-9]+)*");

    public PluginContributionKind {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(surface, "surface");
        value = value.trim();
        if (!FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("Invalid plugin contribution kind: " + value);
        }
        PluginContributionSurface expected = expectedSurface(value);
        if (expected != null && expected != surface) {
            throw new IllegalArgumentException("Contribution kind '" + value + "' requires surface " + expected);
        }
    }

    public static final PluginContributionKind RUNTIME_COMPONENT =
            new PluginContributionKind("runtime.component", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind EXECUTOR =
            new PluginContributionKind("runtime.executor", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind CAPABILITY_PACK =
            new PluginContributionKind("authoring.capability-pack", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind NODE_DESCRIPTOR =
            new PluginContributionKind("authoring.node-descriptor", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind STUDIO_EDITOR =
            new PluginContributionKind("studio.editor", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind STUDIO_INSPECTOR =
            new PluginContributionKind("studio.inspector", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind STUDIO_NAVIGATION =
            new PluginContributionKind("studio.navigation", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind TEMPLATE =
            new PluginContributionKind("studio.template", PluginContributionSurface.STUDIO);
    public static final PluginContributionKind CONNECTOR =
            new PluginContributionKind("runtime.connector", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind CONNECTOR_COLLECTION =
            new PluginContributionKind("runtime.connector-collection", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind VALIDATOR =
            new PluginContributionKind("runtime.validator", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind MIGRATION =
            new PluginContributionKind("runtime.migration", PluginContributionSurface.RUNTIME);
    public static final PluginContributionKind DEPLOYMENT_ARTIFACT =
            new PluginContributionKind("runtime.deployment-artifact", PluginContributionSurface.RUNTIME);

    private static PluginContributionSurface expectedSurface(String value) {
        return switch (value) {
            case "runtime.component", "runtime.executor", "runtime.connector", "runtime.connector-collection",
                    "runtime.validator", "runtime.migration", "runtime.deployment-artifact" -> PluginContributionSurface.RUNTIME;
            case "authoring.capability-pack", "authoring.node-descriptor", "studio.editor",
                    "studio.inspector", "studio.navigation", "studio.template" -> PluginContributionSurface.STUDIO;
            default -> null;
        };
    }

    @Override
    public String toString() {
        return value;
    }
}
