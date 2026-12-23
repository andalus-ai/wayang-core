# ADR-0009: Expose the validated embedded manifest digest

- Status: Proposed
- Date: 2026-12-23
- Decision owners: Wayang Core maintainers

## Context

Wayang Console's artifact registry binds an uploaded artifact digest and a caller-supplied manifest digest to a publisher signature. The Core plugin-package validator already reads the embedded manifest, validates it, and verifies its bytes against the package index, but its compatibility result exposes only the package index and diagnostics. A host therefore cannot obtain the exact validated embedded-manifest digest from the same validation pass without reopening/parsing the archive or duplicating ZIP logic.

A digest is required to bind catalog publication and publisher trust to the manifest actually contained in the validated package. It must not be inferred from an independently supplied catalog JSON projection.

## Decision

Add an additive `PluginPackageValidator.validateDetailed(Path)` API returning `PluginPackageValidationReport`.

- The existing `validate(Path)` method and `PackageValidationResult` remain source-compatible.
- The report contains the existing validation result and `manifestDigest`.
- `manifestDigest` is `sha256:` followed by lowercase hexadecimal SHA-256 of the exact embedded manifest bytes as stored in the package (not canonicalized or reserialized JSON).
- The digest is exposed only when the entire package is valid. Invalid reports must carry a null digest.
- The digest is captured from the validator's existing streamed SHA-256 calculation; the archive is not reopened and the manifest is not parsed a second time.
- The API remains framework-neutral and Java 17-compatible.

## Consequences

A host can compare the validated package's embedded-manifest digest with its catalog/signature envelope while preserving one validation pass. Consumers must use the exact-byte digest semantics and must not substitute a canonical JSON digest. The API does not stage or retain files, verify publisher signatures, authorize publishers, or make the source immutable; hosts still own those boundaries.

The API is experimental until published in a versioned Core artifact and verified by actual Wayang and Console consumer builds. No consumer dependency should target a snapshot-only version.