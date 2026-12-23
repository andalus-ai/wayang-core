# Wayang Plugin Package Contract

> **Status: experimental contract and validator.** The v1 package-index schema and bounded ZIP validator are implemented in `wayang-core-plugin-package`. The validator checks archive structure, declared inventory, streamed sizes, SHA-256, CRC, compression limits and embedded manifest identity. Signing, provenance verification, dependency resolution, installation and activation remain separate and are not implemented here.

## 1. Purpose and separation

A plugin manifest describes a plugin. A plugin package is an immutable distributable container that carries that manifest and its payload files.

Keep these concepts separate:

| Concern | Contract |
|---|---|
| Plugin identity, compatibility, dependencies, permissions, contributions | Plugin manifest v1/v2 |
| Archive identity, manifest location, complete file inventory and byte digests | Plugin package index |
| Publisher authenticity and build provenance | Signature/provenance envelope, separate stage |
| Dependency closure and artifact selection | Wayang publisher/release pipeline |
| Permission approval, installation and activation | Wayang host / Console governance |

The package index MUST NOT duplicate the manifest's contribution inventory. The manifest remains authoritative for plugin semantics.

## 2. Proposed ZIP layout

The first transport profile is a ZIP archive with this layout:

```text
<archive>
├── wayang-plugin-package.json
├── plugin-manifest.json
└── payload/
    ├── studio/
    ├── runtime/
    └── resources/
```

The file names above are the proposed v1 defaults. The package index identifies the exact manifest path. The package format does not mandate a particular filename extension for the outer archive.

The package index itself is excluded from its own inventory. Every other regular file, including the plugin manifest, MUST appear exactly once in the inventory. Directory entries are implicit; producers SHOULD omit explicit directory entries.

## 3. Package index responsibilities

The package index is independently versioned and contains:

- package format API version;
- package identity and immutable package SemVer;
- relative path to the plugin manifest;
- complete regular-file inventory;
- each inventory entry's uncompressed byte length and SHA-256 digest.

The index identity and version MUST exactly match `metadata.id` and `metadata.version` in the referenced plugin manifest. The package index version is not the plugin version or plugin manifest `apiVersion`.

The index does not contain a digest of itself. A registry record or signed outer envelope binds the complete archive bytes to its immutable artifact digest and signature.

## 4. Path and entry rules

All archive entry names are UTF-8 encoded portable relative paths using `/` as the only separator. The local-header name bytes MUST exactly match the central-directory name bytes. Reject:

- absolute paths, UNC paths, drive-qualified paths and URI-like paths;
- backslashes, NUL bytes, control characters and empty segments;
- `.` or `..` segments;
- non-canonical Unicode normalization;
- duplicate names, including collisions after canonical normalization;
- file/directory prefix conflicts;
- symbolic links, hard links and non-regular entry types.

Do not silently rewrite an unsafe path into a safe one. Reject it so that producer and consumer cannot interpret the same archive differently.

The validator MUST cross-check local file headers against central-directory metadata, including signature, name bytes, flags, compression method, CRC and sizes (including local ZIP64 size fields). When general-purpose bit 3 is set, the data descriptor (with or without its optional signature) MUST also be checked against central-directory CRC and sizes, using 64-bit size fields for ZIP64 descriptors. Distinct entries MUST NOT alias the same local-header offset, and entry payload plus data-descriptor ranges MUST NOT overlap another local header. The archive MUST be single-disk, its central-directory offset and size MUST agree with the physical central-directory range, and it MUST NOT contain a self-extracting preamble or bytes after the EOCD comment. The profile accepts a ZIP64 EOCD extensible data sector when its declared record length and locator boundary agree, but rejects central-directory digital-signature records; package authenticity remains a separate signature/provenance contract. It also requires a contiguous local-record region: unreferenced gaps between local file records and the central directory are rejected, including ZIP archive extra-data records. The package profile intentionally does not support opaque archive-level records or padding in that region. The validator MUST parse each central-directory record within the declared physical range and cross-check its flags, method, CRC, sizes and resolved local-header offset against the archive library's parsed entry. ZIP64 extra fields MUST be structurally complete, unique per record, contain all sentinel-required values in specification order, and MUST NOT encode negative/out-of-range 64-bit values. Extra-field TLVs MUST consume their declared bounded region exactly; truncated headers, lengths and duplicate ZIP64 fields are rejected. The validator MUST NOT extract archive entries to a destination directory. It streams each entry for size, CRC and digest verification. If a later host needs extraction, it must implement a separate safe materialization boundary with its own containment and filesystem race protections.

## 5. Resource limits

Limits are explicit configuration, not unbounded defaults. At minimum, a validator profile bounds:

- compressed archive bytes;
- total entry count;
- per-entry uncompressed bytes;
- aggregate uncompressed bytes;
- per-entry and aggregate compression ratio;
- manifest and package-index bytes.

The validator counts actual bytes emitted by decompression. Central-directory sizes are hints and consistency checks, not the sole enforcement mechanism. Stream counters MUST check the next chunk against the remaining allowance before addition so signed-long overflow cannot wrap a counter below its limit. Bounded in-memory reads MUST compare the incoming chunk with the remaining integer capacity before writing. A zero-length file-channel read while bytes remain MUST fail rather than spin indefinitely. The package index and embedded manifest each have independent byte limits; compression-ratio enforcement also applies to the package index, including the invalid zero-compressed/non-empty-output case. Exceeding any configured limit is a conformance error.

## 5.1 File identity and concurrent mutation

The validator opens the supplied path once for reading with NOFOLLOW_LINKS, checks the size on that opened channel, and supplies the same FileChannel to Apache Commons Compress and the validator's positional ZIP-record inspections. The ZIP library and raw-header checks therefore cannot silently reopen the pathname and inspect different file objects if the path is replaced after the open. The channel-based ZipFile.Builder API is available in the pinned Apache Commons Compress 1.27.1 dependency.

The initial regular-file check is an early rejection only; the no-follow option on the actual open is the security boundary for symbolic links. If the path is replaced with another regular file before the open, the validator validates the file actually opened. It does not promise continuity with a file object observed by an earlier path lookup.

A shared open handle does not make file contents immutable. Another process with write access may still modify the underlying file while validation is in progress. Callers requiring a stable snapshot MUST validate an immutable staging copy or use an externally enforced ownership/locking policy. The validator does not claim to prevent concurrent in-place writes, identify ordinary filesystem hard links, or provide a portable inode-identity guarantee.

## 5.3 Immutable staging and concurrent mutation

The current `PluginPackageValidator.validate(Path)` API validates a caller-supplied path through one opened channel. It does not create or retain an immutable artifact. The shared channel prevents a path replacement from making Commons Compress and the raw ZIP parser inspect different file objects, but a writer with access to that file may still change bytes between reads.

A caller that needs stable bytes MUST arrange for a host-owned staged artifact whose write access is closed to untrusted principals before validation. The validator must validate that staged artifact, and the host must retain and hand off the same artifact (and its digest) to subsequent stages. Reopening by an attacker-replaceable path after validation is not a safe handoff. If a later stage must reopen the artifact, it must verify the exact digest and retain the same storage ownership controls.

Copying a mutable upload into staging does not prove the source was stable: the copy may capture bytes from different moments. The staged result can nevertheless become the artifact of record if it is sealed, independently validated, and exclusively retained for downstream use. Compute the archive digest over the exact bytes written during staging; enforce the compressed-byte limit during the copy, not only after it.

Core does not implement staging, upload sessions, filesystem ACLs, object-store immutability, artifact leases or cleanup. These require a concrete host/registry consumer and deployment-specific ownership model. Timestamps, file size, file keys and advisory locks are not substitutes for write isolation. See [ADR-0008](adr/ADR-0008-immutable-plugin-package-staging.md).

## 5.2 Filesystem-provider conformance

The validator path boundary has explicit tests for directory paths, symbolic links to regular files and dangling symbolic links. The Maven workflow runs the full Java 17 reactor on Linux, macOS and Windows. JSON Schema fixture checks remain on Linux because they use Linux shell/tooling assumptions. Symlink-specific tests abort only when the host or test process cannot create symbolic links; an aborted test is an environment limitation, not a passing no-follow assertion.

These checks characterize the supported CI runners, not every third-party filesystem provider. A provider that does not support NOFOLLOW_LINKS must fail closed rather than be treated as if the option were honored.

The checked-in sample package under `samples/plugin-packages` is a byte-level conformance fixture: recorded lengths and SHA-256 digests describe exact bytes, not normalized text. The repository's `.gitattributes` marks this tree as non-text (`-text`) so Git line-ending conversion cannot rewrite fixture payloads on Windows checkouts. If a fixture is intentionally edited, regenerate its package-index digests from the exact committed bytes.

## 6. Conformance algorithm

1. Bound and inspect the archive without extracting it.
2. Require one package index and parse it with its exact supported schema.
3. Validate every archive entry name and reject unsupported entry types. Cross-check local-header records and ensure unique, non-overlapping entry locations.
4. Require exactly one manifest at the index-declared path.
5. Require the inventory to equal the archive's regular-file set, excluding the package index itself.
6. Stream each inventoried entry; enforce limits and compare actual byte count and SHA-256 with the index.
7. Validate ZIP integrity/CRC and reject malformed, encrypted or unsupported entries.
8. Parse the plugin manifest using the existing schema-backed parser.
9. Compare index package identity/version to manifest identity/version.
10. Return deterministic structured diagnostics; do not execute or activate anything.

The implementation must defend against traversal and decompression resource exhaustion. See [OWASP Path Traversal Prevention](https://cheatsheetseries.owasp.org/cheatsheets/Path_Traversal_Prevention_Cheat_Sheet.html) and [OWASP malicious-file upload guidance](https://owasp.org/www-project-web-security-testing-guide/latest/4-Web_Application_Security_Testing/10-Business_Logic/09-Upload_of_Malicious_Files).

## 7. Diagnostics

A diagnostic has:

- stable machine-readable code;
- severity (`ERROR` or `WARNING`);
- human-readable message;
- optional archive entry path;
- optional JSON Pointer into the package index or plugin manifest.

Consumers MUST branch on diagnostic codes, not message text. Error ordering is deterministic. Messages MUST NOT include file contents or secrets.

## 8. Security boundary

A conforming package has internally consistent metadata and payload bytes. This does not establish publisher authenticity or safety.

Package conformance does NOT:

- verify signatures, certificates, publisher identity or provenance;
- resolve dependencies or fetch artifacts;
- approve permissions or authorize a tenant;
- scan or certify executable code;
- load classes, run scripts, install, or activate contributions.

These are separate stages owned by the appropriate publisher, registry, policy and host services.

## 9. Compatibility

- Plugin manifest v1 and v2 remain unchanged and independently supported.
- A v1 manifest in a package remains legacy; the validator MUST NOT synthesize typed contributions.
- Package index versioning is independent of plugin manifest API version and plugin SemVer.
- Core remains Java 17-compatible and framework-neutral.
- Package transport implementation must be isolated from the Core model and manifest parser.

## 10. Implemented validation API (experimental)

The `wayang-core-plugin-package` module exposes `PluginPackageValidator`, `PackageValidationLimits`, `PackageValidationResult`, `PackageValidationDiagnostic` and the immutable `PluginPackageIndex`. The default profile bounds compressed archive size, entry count, per-entry and aggregate decompressed bytes, compression ratio, index size and manifest size. The validator accepts a local ZIP `Path`, never extracts entries, and delegates embedded v1/v2 manifest parsing to the existing schema-backed parser.

The validator rejects non-regular files, explicit directory entries, unsafe/non-NFC paths, duplicate entry names, Unix non-regular entry types, encrypted entries, unsupported compression methods, undeclared/missing files, digest/size/CRC mismatches and package/manifest identity mismatches. Diagnostics have stable codes and deterministic ordering. The implementation is experimental and should receive adversarial review before production installation pipelines rely on it.

Not yet guaranteed: publisher authenticity, signature/provenance, vulnerability scanning, dependency closure, filesystem extraction safety, or activation.

## 11. Adversarial conformance coverage

The package module includes baseline tests for duplicate JSON keys, non-NFC Unicode paths, file/directory prefix collisions, undeclared archive entries, per-entry and aggregate decompressed-byte limits, compression-ratio limits and deterministic diagnostic ordering.

Byte-crafted ZIP tests now additionally cover:

- duplicate central-directory entry names;
- Unix symbolic-link entry metadata;
- encrypted-entry flags;
- unsupported compression methods;
- a truncated end-of-central-directory record;
- CRC corruption in the package-index entry.

The malformed-archive fixtures directly construct local file headers, central-directory records and EOCD metadata rather than relying on `ZipOutputStream`. They cover local/central name, method and CRC mismatches; truncated local and central records; multiple names aliasing one local header; signed/unsigned 32-bit data descriptors with CRC and size mismatch cases; and a truncated descriptor crossing into the central directory. Apache Commons Compress generates standards-compliant ZIP64 end-record and ZIP64 data-descriptor archives. Additional mutations verify ZIP64 descriptor CRC/size mismatch handling, missing or truncated local ZIP64 size extras, malformed central ZIP64 extra fields and ZIP64 central-directory offset mismatch. The validator also rejects a preamble, trailing bytes after the EOCD comment and central-directory offset inconsistencies. Central-directory ZIP64 extra-field truncation and negative local-header offsets are covered, as are duplicate local ZIP64 fields and strict local/central extra-field parsing. The archive-level suite also accepts a ZIP64 EOCD with a bounded extensible data sector and explicitly rejects a central-directory digital-signature record under this package profile. Boundary mutations reject ZIP64 EOCD record sizes below the fixed 44-byte body, extensible sectors that cross the locator boundary, and overflowing record-size arithmetic. High-bit 64-bit values are rejected in ZIP64 EOCD entry counts, central-directory sizes and offsets, and per-entry uncompressed sizes, compressed sizes and local-header offsets; the Java file/stream APIs use non-negative signed `long` values, so values outside that representable range cannot be accepted as usable archive coordinates or lengths. Configured package-index and manifest byte limits are also exercised independently through the public validator API. These tests exercise the public validator boundary and do not imply exhaustive ZIP-format coverage.

Still required before production reliance:

1. Integrate a host-owned immutable staging service with the actual publisher/registry/installer consumer, then verify the staged-artifact ownership, digest handoff, access controls, retention and crash-recovery behavior defined in [ADR-0008](adr/ADR-0008-immutable-plugin-package-staging.md). M1.20 cross-platform CI is complete; it does not establish concurrent in-place mutation resistance. ZIP has no portable inode identity for hard links; the validator rejects two central-directory entries that alias one local-header offset instead of claiming to detect ordinary filesystem hard links.
2. Publish a reusable publisher-facing conformance testkit and a complete sample package with reproducible inventory digests.
3. Integrate the validator into Wayang's publisher/install pipeline only after consumer mapping, compatibility tests and a separate safe materialization design.

## 12. Publisher-facing testkit and sample

The experimental `wayang-core-plugin-package-testkit` artifact is intended to be added with test scope by plugin publishers and integration-test projects. It is not a production publishing runtime dependency.

- `PluginPackageBuilder` creates a package index from the supplied plugin identity, version, manifest bytes and payload files.
- It validates portable paths and file/directory collisions before writing.
- It sorts inventory and archive entries, uses STORED ZIP entries, computes CRC32 and SHA-256 from the actual bytes, and fixes ZIP timestamps to the DOS epoch so identical inputs produce identical archive bytes.
- `PluginPackageTestkit.assertValid(Path)` delegates to the same `PluginPackageValidator` used by hosts. `assertInvalid(Path, ...)` checks expected stable diagnostic codes.
- The builder does not sign, publish, resolve dependencies, authorize permissions, install or activate a package.

A complete unpacked v1 sample is checked in at [samples/plugin-packages/acme-csv-tools](../samples/plugin-packages/acme-csv-tools/). Its package index contains the exact byte lengths and SHA-256 digests for the embedded v1 manifest and non-executable README payload. The testkit test builds a deterministic ZIP from these sample files, compares the generated index with the checked-in index and validates the archive through the host validator.

Example test usage:

```java
Path archive = PluginPackageBuilder
        .forPlugin("acme.csv-tools", "1.2.3", "plugin-manifest.json", manifestBytes)
        .addFile("payload/README.md", readmeBytes)
        .writeTo(outputPath);

PluginPackageTestkit.assertValid(archive);
```

The artifact remains experimental: its Maven reactor and schema CI passed for the implementation commit, while downstream publisher integration and consumer compatibility are not yet characterized.
## 13. Validated embedded-manifest digest API (experimental)

`PluginPackageValidator.validateDetailed(Path)` returns a `PluginPackageValidationReport` containing the compatibility `PackageValidationResult` and the digest of the embedded manifest.

- `manifestDigest` is `sha256:` plus lowercase SHA-256 of the exact embedded manifest bytes from the package; it is not a canonicalized JSON digest.
- The digest is returned only when the entire package passes validation. Invalid reports expose no manifest digest.
- The digest is captured from the existing streamed entry verification in the same archive-validation pass; consumers do not need a second ZIP parser or a second archive read.
- The existing `validate(Path)` and `PackageValidationResult` APIs remain available for source compatibility.
- The API does not authenticate a publisher, bind a catalog record automatically, stage/retain the archive, or provide immutable-file guarantees.

Console and other hosts should compare this exact-byte digest with the manifest digest in their signed/catalog envelope. They must not compare it to a digest of a separately serialized metadata projection. The API remains experimental until released in a versioned Core artifact and verified by consumer builds. See [ADR-0009](adr/ADR-0009-plugin-package-manifest-digest.md).
