# ADR-0007: Plugin package envelope and validation boundary

- Status: Proposed
- Date: 2026-12-18
- Decision owners: Wayang Core maintainers

## Context

Core now parses plugin manifest v1/v2 and validates those documents against bundled JSON Schemas. That is a document-level guarantee only. It does not establish that a distributable archive contains the manifest it claims to contain, that referenced resources exist, or that bytes match declared digests.

The repository does not yet define a plugin archive layout, package index, artifact-reference grammar, or canonical digest scope. The plugin manifest schemas intentionally do not define archive transport or package file inventory. Implementing a ZIP validator before defining those contracts would silently invent a package format and risk conflicting with Wayang's existing publisher and release pipeline.

## Decision

Define a versioned, transport-neutral package envelope before implementing archive inspection. The envelope is separate from the plugin manifest:

- The plugin manifest remains the authoritative declaration of plugin identity, compatibility, dependencies, permissions and typed contributions.
- The package index describes the immutable package container, identifies the manifest entry, and declares the complete set of regular-file payload entries with byte lengths and SHA-256 digests.
- The archive transport is ZIP for the first implementation profile, but the package envelope and validation result do not expose ZIP implementation types.
- The package index has its own schema version, independent of plugin manifest API version and plugin SemVer.
- The package index is not self-digested. A registry or signed outer envelope may bind the complete package bytes to an immutable digest and publisher signature.
- Package validation reads and inspects bytes; it never extracts to a caller-controlled filesystem path, loads classes, executes scripts, installs dependencies, grants permissions, or activates contributions.

## Package layout

The proposed ZIP layout is:

```text
<archive>
├── wayang-plugin-package.json
├── plugin-manifest.json
└── payload/
    ├── studio/
    ├── runtime/
    └── resources/
```

The index declares the manifest path and every regular file path, size in bytes, and SHA-256 digest. Directories are implicit and are not listed. The index itself is excluded from its own file inventory to avoid a self-referential digest. The manifest is included in the inventory and is validated by the existing v1/v2 parser.

No file path is interpreted as a URL, class name, Maven coordinate, shell command, or filesystem destination. Artifact resolution and activation remain host responsibilities.

## Validation requirements

The package conformance validator must:

1. Enforce configurable compressed archive, entry-count, per-entry uncompressed-size, aggregate uncompressed-size, and compression-ratio limits.
2. Reject absolute paths, drive-qualified paths, backslashes, NUL/control characters, empty path segments, dot segments, parent traversal, and non-canonical Unicode/path forms.
3. Reject duplicate raw names and collisions after canonical normalization; reject file/directory prefix conflicts.
4. Reject symbolic links and all non-regular ZIP entry types.
5. Reject encrypted entries, unsupported compression methods, malformed/truncated archives, inconsistent declared sizes, and CRC failures.
6. Require exactly one package index and exactly one referenced manifest entry.
7. Require the index inventory to match archive regular-file entries exactly, excluding only the package index itself; reject missing and undeclared files.
8. Verify actual uncompressed byte length and SHA-256 for every declared file while streaming, without materializing the full archive in memory.
9. Parse and schema-validate the referenced manifest, then compare package identity and version with the index's declared identity.
10. Return stable diagnostics with code, severity, archive entry (when applicable), and JSON Pointer (when applicable).

The validator must not rely on ZIP central-directory metadata alone for resource limits or integrity. It must count actual streamed bytes and enforce limits during decompression. It must not extract entries to disk.

## Diagnostics

Diagnostics are machine-readable and stable across releases. Human-readable messages may evolve, but consumers must key automation on diagnostic codes. Errors are fatal to conformance; warnings are reserved for non-security advisory findings. Diagnostics must not include payload contents, credentials, or other potentially sensitive bytes.

## Security and trust boundaries

Package conformance proves structural consistency and declared byte integrity only. It does not prove who published the package or whether it is safe.

Separate later stages own:

- publisher identity and signature verification;
- provenance attestations and build reproducibility;
- dependency resolution and vulnerability policy;
- license and policy review;
- permission approval and tenant authorization;
- executable loading, sandboxing, installation and activation.

A manifest permission remains a request, not a grant. A matching digest is integrity evidence, not publisher authenticity.

## Compatibility

- Existing plugin manifest v1 and v2 schemas and parser behavior remain unchanged.
- Package index schema versioning is independent of plugin manifest versions.
- Legacy manifest v1 is valid inside a package; no typed contributions are inferred.
- The existing Core Java 17 baseline is retained.
- Core remains free of Wayang, Console, Quarkus, Gamelan, Andalus and runtime implementation dependencies.
- Package validation belongs in a dedicated package-validation module or similarly isolated artifact; it must not make the host-neutral Core model depend on ZIP or filesystem APIs.

## Consequences

The package index schema, examples, validator API, diagnostics and testkit can now be implemented against a reviewed contract. Until those are implemented and tested, package conformance is proposed and no package validator is claimed to exist.
