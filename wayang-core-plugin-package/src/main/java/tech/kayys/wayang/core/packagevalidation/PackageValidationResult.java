package tech.kayys.wayang.core.packagevalidation;

import java.util.List;

/** Result of non-executing package conformance validation. */
public record PackageValidationResult(
        PluginPackageIndex index,
        List<PackageValidationDiagnostic> diagnostics) {

    public PackageValidationResult {
        diagnostics = diagnostics.stream().sorted().toList();
    }

    public boolean isValid() {
        return diagnostics.stream().noneMatch(d -> d.severity() == PackageValidationDiagnostic.Severity.ERROR);
    }
}
