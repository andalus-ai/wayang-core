# ADR-0008: Immutable staging boundary for plugin package ingestion

- Status: **Accepted design constraint; implementation deferred**
- Date: 2026-12-21
- Scope: plugin package validation and future publisher/registry/host ingestion

## Context

M1.19 changed `PluginPackageValidator` to open the supplied path once with `NOFOLLOW_LINKS`, check the opened channel's size, and pass that same `FileChannel` to Apache Commons Compress and the raw ZIP-record checks. M1.20 exercised the filesystem boundary on Linux, macOS and Windows.

This closes a pathname-reopen discrepancy: replacing the path after the open cannot cause the ZIP library and raw parser to independently open different file objects. It does **not** freeze the bytes behind the open channel. A process with write access can change file contents while the validator is reading central-directory records, local headers and decompressed entries. Those reads occur at different times. A single handle, a pre/post size check, timestamps, file keys, or advisory locks do not provide a portable immutable-snapshot guarantee.

The current Core API is `PluginPackageValidator.validate(Path)`. It returns a validation result and parsed package index; it does not create, own, retain or hand off a staged artifact. There is no publisher/install consumer in this module to define the lifetime and ownership of such an artifact.

## Decision

1. **Keep Core validation and host staging as separate responsibilities.** Core validates the bytes available through the opened channel. It does not claim that the source remains unchanged during validation.
2. **Do not add a copy-then-validate helper to Core as a purported security fix.** A copy made while an attacker can mutate the source may contain a mixed sequence of source bytes. That is acceptable only if the resulting staged bytes are treated as the artifact of record and independently validated; it is not proof that the source was stable.
3. **A future ingestion service must establish a private staged artifact before validation and retain that exact artifact after validation.** The service must:
   - create a unique staging object in a service-owned location with access controls that prevent untrusted writers from modifying it;
   - copy the incoming stream into that object while enforcing a compressed-byte limit and computing an archive digest over the exact bytes written;
   - close the write handle before validation and validate the staged object, not the caller-controlled source path;
   - retain ownership of the staged object and pass the same artifact identity/digest to subsequent signature, policy, dependency and installation stages;
   - prevent path replacement or mutation between validation and consumption, or verify the exact artifact digest again at each boundary that reopens it;
   - define lease/retention, cleanup after success/failure, crash recovery, quota exhaustion and abandoned-upload handling.
4. **A digest is an identity check, not a storage immutability control.** The service must still protect the staged object from writes and replacement. Recomputing a digest before a later consumer uses the artifact detects changes but does not itself prevent races during that consumer's read.
5. **Do not put filesystem ACL, temporary-directory, object-store, upload-session or lifecycle policy into the neutral Core module.** Those are host/registry concerns. Core may later expose a narrow artifact-validation abstraction only after a real consumer and lifecycle contract exist.
6. **Do not use timestamps, file size, Java `fileKey()`, or advisory locks as proof of immutable bytes.** They may be diagnostics or defense-in-depth, never the security guarantee.

## Required future conformance tests

Before a host staging implementation is considered production-ready, tests must demonstrate:

- the validator receives the staged artifact, not the mutable upload/source path;
- source mutation during upload can at most affect the bytes copied; the copied artifact is then independently validated and becomes the sole artifact of record;
- after staging is sealed, untrusted principals cannot write, truncate, replace or swap the artifact through its path;
- a failed validation never publishes or hands off the staged artifact;
- the digest recorded during staging matches the exact bytes later consumed, with digest re-verification where a later stage reopens the artifact;
- concurrent uploads cannot collide on names or overwrite one another;
- cleanup and crash-recovery behavior do not delete artifacts still held by active consumers;
- resource limits apply while copying as well as while decompressing/validating.

Race tests are useful regression coverage but are not, by themselves, proof of filesystem isolation. The implementation must also demonstrate the actual ownership and access-control mechanism on each supported deployment platform.

## Consequences

- M1.19's single-handle guarantee remains useful and unchanged: the ZIP library and raw parser inspect one opened file object.
- M1.20's cross-platform CI verifies the supported runner matrix, not all third-party filesystem providers.
- The Core validator remains a structural/integrity validator, not a secure upload store or installation pipeline.
- M1.21 records the source audit and this boundary. It does not claim an immutable staging implementation or concurrent-mutation prevention.
- Production reliance still requires a host-owned staging design integrated with the actual publisher/registry/installer consumer.
