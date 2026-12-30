# Wayang Core roadmap

> Status: proposed. Initial model and schema work exists, but phases are not complete until source inventory, code, tests and consumer verification are complete.

## C0 — Repository and architecture foundation
- [x] Establish shared Core repository and ownership boundary.
- [x] Define dependency direction and initial contract families.
- [ ] Add contribution guide and release policy. Apache License 2.0 is now selected and recorded in `LICENSE` and the root POM; repository-wide third-party notice/inbound contribution policy still needs review.
- [ ] Record ADR for artifact coordinates, Java baseline and schema tooling.

## C1 — Contract inventory and extraction plan
- [x] Start source-backed inventory of existing Wayang and Console contracts (initial, incomplete draft: [CONTRACT-INVENTORY.md](inventory/CONTRACT-INVENTORY.md)).
- [ ] Inventory component/plugin/extension contracts in Wayang.
- [ ] Inventory runtime management protobuf and Console DTOs.
- [ ] Classify each type: shared contract, Wayang implementation, Console implementation, or obsolete.
- [ ] Add serialization characterization fixtures before moving public types.
- [ ] Identify semantic duplicates; do not merge types merely because names match.

## C2 — Core model and schemas
- [x] Introduce namespaced identifiers, version types and stable component/plugin descriptors (initial Java model exists; API remains experimental).
- [x] Define plugin manifest and component descriptor schemas (manifest v1 is a compatibility copy; component schema remains proposed).
- [x] Define initial capability vocabulary, permission declarations and compatibility metadata.
- [x] Add schema validation and golden fixtures for the legacy plugin manifest and proposed component descriptor.
- [ ] Publish first explicitly experimental model/schema artifacts.
- [ ] Stabilize the Agent Package schema after consumer mapping and package-lock semantics are verified.

## C2.1 — Agent Package contract (experimental)
- [x] Define a portable Agent Package manifest schema and positive/negative fixtures.
- [x] Document package identity, agent definition, typed invocation interface, triggers, dependencies, configuration references, permissions, evaluations and package resources.
- [x] Add schema fixture validation to Core CI.
- [ ] Add a source-backed mapping/conformance test against Wayang `AgentSpec`.
- [ ] Define deterministic package lock entries and dependency-resolution behavior.
- [ ] Validate invocation input/output schemas in Wayang's agent adapters.

## C3 — Plugin API and SPI
- [x] Propose the author API versus host discovery/activation SPI boundary (see [ADR-0002](adr/ADR-0002-plugin-author-api-boundary.md) and [design](plugin-api/PLUGIN-AUTHOR-API-DESIGN.md)); implementation remains gated on the incomplete C1 source audit.
- [ ] Extract a minimal plugin author API.
- [ ] Separate author API from host-specific discovery SPI.
- [ ] Define contribution inventory and lifecycle capability declarations.
- [x] Define an experimental typed contribution inventory and plugin manifest v2 schema ([ADR-0006](adr/ADR-0006-typed-plugin-contribution-inventory.md)); package profile is derived from Studio/runtime contribution surfaces.
- [ ] Define lifecycle capability declarations and kind-specific contracts; the current inventory is descriptive metadata only.
- [x] Add a separate manifest parsing module for v1/v2; preserve v1 component references without fabricating v2 contribution semantics and adapt v2 declarations into the immutable Core inventory (experimental).
- [x] Validate v1/v2 manifests against bundled Draft 2020-12 schemas before parsing; keep bundled schema snapshots synchronized with canonical repository schemas in CI.
- [x] Add baseline and adversarial package conformance tests for duplicate JSON keys, non-NFC paths, path-prefix conflicts, undeclared entries, decompression limits, compression-ratio limits, deterministic diagnostics, duplicate ZIP central-directory names, Unix symlink metadata, encrypted entries, unsupported methods, truncated EOCD, local and central-directory records; local/central name, method, flags, CRC and size mismatches; duplicate local-header offsets; ZIP64 EOCD and data-descriptor handling; malformed local and central ZIP64 extras; central-directory offset mismatch; descriptor truncation at the central-directory boundary; preamble/trailing-data rejection; and CRC corruption.
- [x] Verify M1.12 EOCD/ZIP64 physical-offset and central-directory-boundary checks with the full Java 17 Maven reactor and schema CI (PR #35; run #50456460572).
- [x] Complete M1.13 strict ZIP64 entry metadata conformance: validate central-directory records and sentinel-ordered ZIP64 extra fields; reject malformed/duplicate/truncated fields and out-of-range offsets; full Java 17 Maven/schema CI passed (PR #39; run #50471805737).
- [x] Complete M1.14 archive-level record conformance: accept bounded ZIP64 EOCD extensible data sectors and reject central-directory digital-signature records under the package profile; full Java 17 Maven/schema CI passed (PR #40; run #50471994042).
- [x] Complete M1.15 ZIP64 EOCD boundary conformance: reject undersized fixed bodies, extensible sectors crossing the locator boundary and overflowing record-size arithmetic; full Java 17 Maven/schema CI passed (PR #41; run #50473782854).
- [x] Complete M1.16 archive extra-data policy: reject ZIP archive extra-data records and unreferenced gaps between local records and the central directory; full Java 17 Maven reactor and schema CI passed (PR #42; run #50482590354).
- [x] Publish an experimental publisher-facing conformance testkit and complete sample package; deterministic builder, host-validator assertions and sample digest checks are covered by Maven CI.
- [x] Define the plugin package envelope, archive layout, inventory/digest semantics and non-executing validation boundary ([ADR-0007](adr/ADR-0007-plugin-package-envelope.md), [contract](plugin-package-contract.md)).
- [x] Add the v1 package-index schema, bounded ZIP inspection, file inventory/digest checks and embedded manifest validation with baseline package tests (experimental; signing, provenance, installation and activation remain out of scope).
- [x] Complete M1.17 ZIP64 unsigned-value boundaries: reject high-bit 64-bit EOCD counts, central-directory sizes/offsets and per-entry sizes/local-header offsets that exceed Java's non-negative `long` range; raw archive mutation tests and documentation added; full Java 17 Maven/schema CI passed (PR #43; run #50483581078).
- [x] Complete M1.18 bounded-stream arithmetic hardening: use subtraction-based remaining-capacity checks for decompression counters and bounded index reads, fail closed on zero-progress file-channel reads, enforce index compression ratio for zero-compressed/non-empty data, and test configured index/manifest limits; full Java 17 Maven/schema CI passed (PR #44 head; run #50553959547; changes are not merged to main).
- [x] Complete M1.19 single-handle archive validation: open with NOFOLLOW_LINKS, use one FileChannel for Commons Compress and raw ZIP inspection, and document the concurrent in-place mutation limitation; PR #45 implementation plus PR #46 compilation correction passed full Java 17 Maven/schema CI (run #50599706741). PR #45 was merged before its failing CI was corrected; PR #46 supplied the corrective compile fix and is now merged.
- [x] Complete M1.20 filesystem conformance: run the Java 17 Maven reactor on Linux, macOS and Windows; cover directory, live-symlink and dangling-symlink package paths; preserve sample fixture bytes with Git attributes; symlink-specific tests abort only when the host cannot create symlinks. PR #48 is merged; all three OS jobs passed in run [#50617253965](https://github.com/andalus-ai/wayang-core/actions/runs/50617253965). Schema fixture checks are Linux-only by workflow design. This does not prevent concurrent in-place writes.
- [x] Complete M1.21 source audit and immutable-staging boundary decision ([ADR-0008](adr/ADR-0008-immutable-plugin-package-staging.md)): confirm that the current Path validator does not own or retain a staged artifact; specify host-owned staging, sealing, digest handoff, lifecycle and conformance requirements. Design/documentation only; no immutable staging implementation or mutation-resistance guarantee is claimed.
- [x] Add an additive detailed package-validation report exposing the exact embedded manifest byte digest only for fully valid archives; retain `validate(Path)` and `PackageValidationResult` compatibility. API/ADR/tests are implemented on branch `feat/plugin-package-manifest-digest-api-m1-22`; not yet released or consumer-verified (ADR-0009).
- [ ] Preserve Wayang ServiceLoader compatibility during migration.

## C4 — Management contracts
- [ ] Reconcile the implemented REST/JSON contract with the schema-only protobuf contract before extraction ([contract inventory](inventory/CONTRACT-INVENTORY.md)); current credentials, tenant binding, payload encoding and acknowledgement semantics are not wire-equivalent.
- [ ] Approve one canonical production transport (REST/JSON, or a complete five-operation REST + gRPC support matrix) and a field-level mapping for enrollment, heartbeat, inventory, commands and acknowledgements.
- [ ] Add real Wayang-client/Console-adapter conformance tests, including credential expiry/revocation, retries, additive compatibility and rollback, before moving the canonical source.
- [ ] Only then move the canonical, versioned management contract into Core and generate/consume server and client types from the same source.
- [ ] Keep Console persistence, authorization and application services local.

## C5 — Worker contracts
- [x] Record the proposed language-neutral invocation/result/error envelope, delivery semantics, security boundary and lifecycle model ([design](sdk/WORKER-CONTRACT-DESIGN.md), [ADR-0004](adr/ADR-0004-worker-invocation-contract.md)); design only, not a released or implemented protocol.
- [x] Select the first Aljabr proof transport: supervised local child process, JSON Lines control framing and JSON Schema envelopes; explicitly not a remote transport or security sandbox.
- [x] Add experimental JSON Schema request/response/worker-description envelopes and positive/negative fixtures; merged CI validation passed.
- [x] Specify experimental JSON Lines framing limits, handshake, cancellation, drain and process-supervision behavior ([transport design](sdk/WORKER-PROCESS-TRANSPORT-V1.md), [ADR-0005](adr/ADR-0005-worker-process-transport.md)); design only, not implemented.
- [x] Define experimental JSONL control-frame schema and positive/negative fixtures; CI validates both transport envelopes and their embedded logical payloads.
- [ ] Define payload-reference access only when the first bounded inline numerical proof demonstrates it is needed.
- [ ] Implement worker host/client SPI and protocol conformance testkit using real child processes.
- [ ] Verify a JDK 21 Wayang host invoking a separate JDK 25 Aljabr worker end to end.

## C6 — Consumer migration
- [ ] Migrate Wayang contracts to Core with deprecated compatibility facades where necessary.
- [ ] Migrate Console management contracts to Core without importing Wayang runtime modules.
- [ ] Add cross-repository compatibility CI.
- [ ] Publish a release matrix for Core, Wayang and Console.

## C7 — SDK and ecosystem
- [ ] Java plugin SDK and testkit.
- [ ] Python/Go worker SDKs only when concrete remote worker use cases exist.
- [x] Experimental plugin package validator and package-index schema (structural/integrity validation only).
- [ ] Signing/provenance tooling and host installation/activation integration.
- [ ] Compatibility tooling for third-party plugin authors.

## C7.1 — Java-first capability SDK architecture
- [x] Record the proposed Java-first capability taxonomy, ownership boundaries and Aljabr integration constraints (design only; no SDK implementation claimed).
- [ ] Complete source-level inventory of Aljabr modules, maturity, published artifacts, licenses and JDK requirements for selected capabilities.
- [ ] Specify extensible contribution descriptors, typed ports/data references, provider binding and dependency requirements.
- [ ] Define Java author API separately from host discovery/activation SPI and worker protocols.
- [ ] Implement a minimal Java author API and conformance testkit after contract review.
- [ ] Prove one Aljabr-backed operator and one external-system connector against supported JDK profiles.
- [ ] Prove a composite capability reuses atomic contributions through deterministic dependency resolution.
- [ ] Integrate package/contribution/artifact closure into the existing publisher and lock/provenance pipeline.

- [x] Audit Maven Central publication readiness and record source-backed blockers/owner decisions in [MAVEN-CENTRAL-PUBLICATION-READINESS.md](release/MAVEN-CENTRAL-PUBLICATION-READINESS.md).
- [x] Select Apache License 2.0, add the canonical `LICENSE` text, and declare license, project URL and SCM metadata in the parent POM.
- [x] Configure GitHub Packages as the interim Maven distribution channel, with release-tag/version validation, full Maven/schema CI as a reusable prerequisite, least-privilege `GITHUB_TOKEN` publication, and explicit exclusion of the publisher testkit. Owner-selected package visibility: public. No package has been published yet.
- [ ] Publish the first non-SNAPSHOT GitHub Release; set the created package visibility to Public in GitHub Packages settings and verify its public package page.
- [ ] Resolve the artifacts from clean Wayang and Console builds using authenticated Maven access.
- [ ] Revisit Maven Central publication after consumer compatibility and public release metadata are ready.

## Release gates
A Core release is not ready merely because code compiles. Require API/schema review; unit and schema conformance tests; compatibility fixtures against the previous supported release; consumer build/test verification in Wayang and Console; migration notes and compatibility matrix; artifact checksums, SBOM and provenance.
