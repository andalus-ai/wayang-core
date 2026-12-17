# Plugin manifest parsing

The `wayang-core-plugin-manifest` module parses supported JSON manifest versions into immutable, version-aware declarations.

## Version behavior

- **v1** parses legacy component references as `LegacyComponentReference`. It does not fabricate typed contribution kinds or surfaces from legacy component IDs.
- **v2** parses the explicit contribution inventory and adapts each entry to the Core `PluginContribution` model. Package profile is derived by `PluginContributionInventory`.
- Unknown API versions and unsupported manifest kinds fail closed.
- Known contribution kinds must use their declared Studio/runtime surface. Unknown kinds remain open vocabulary and retain their explicitly declared surface.

## Validation boundary

`PluginManifestParser` performs structural and value validation needed to create the immutable model. It is not a replacement for JSON Schema validation: callers should validate against the published schema before parsing. It does not verify signatures, artifact digests, dependency availability, compatibility ranges, permissions, tenant authorization, or activation safety.

## Compatibility boundary

The parser returns `PluginManifestDocument`, not the existing `PluginDescriptor`. This is intentional: the v1 manifest contains only component IDs and versions, while `PluginDescriptor` requires richer `ComponentDescriptor` values. Inventing missing component semantics would create false metadata and a misleading migration. A later consumer adapter can map only fields for which a lossless contract exists.
