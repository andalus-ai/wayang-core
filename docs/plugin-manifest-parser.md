# Plugin manifest parsing

The `wayang-core-plugin-manifest` module parses supported JSON manifest versions into immutable, version-aware declarations.

## Version behavior

- **v1** parses legacy component references as `LegacyComponentReference`. It does not fabricate typed contribution kinds or surfaces from legacy component IDs.
- **v2** parses the explicit contribution inventory and adapts each entry to the Core `PluginContribution` model. Package profile is derived by `PluginContributionInventory`.
- Unknown API versions and unsupported manifest kinds fail closed.
- Known contribution kinds must use their declared Studio/runtime surface. Unknown kinds remain open vocabulary and retain their explicitly declared surface.

## Validation boundary

`PluginManifestParser` validates against the bundled versioned JSON Schema before creating the immutable model, then applies semantic model checks. The bundled schema snapshots are synchronized against the canonical repository schemas in CI. It does not verify signatures, artifact digests, dependency availability, compatibility ranges, permissions, tenant authorization, or activation safety.

## Compatibility boundary

The parser returns `PluginManifestDocument`, not the existing `PluginDescriptor`. This is intentional: the v1 manifest contains only component IDs and versions, while `PluginDescriptor` requires richer `ComponentDescriptor` values. Inventing missing component semantics would create false metadata and a misleading migration. A later consumer adapter can map only fields for which a lossless contract exists.

## Schema-backed parsing

The parser validates each input against its exact supported schema version before constructing a document. The module bundles schema snapshots so validation works without filesystem paths or network access at runtime. CI compares those snapshots byte-for-byte with the canonical schemas under `schemas/plugin-manifest`.

The validator returns stable, sorted violation messages and exposes them through `PluginManifestValidationException.violations()`. The parser continues to perform semantic model checks after schema validation, including duplicate contribution IDs and known-kind/surface consistency.

The JSON Schema validator uses the Draft 2020-12 dialect. This remains a declaration-validation boundary only; it does not perform signature, provenance, dependency, authorization, permission-grant, or activation checks.
