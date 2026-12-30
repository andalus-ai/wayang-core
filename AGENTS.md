# Repository Agent Instructions

These instructions apply to the entire wayang-core repository.

## Purpose and ownership
- Own stable, reusable Wayang ecosystem contracts and libraries.
- This is not an application, workflow engine, Studio, runtime distribution, Console server, or marketplace.
- Wayang owns authoring, workflow semantics, compilation, packaging, runtime integration, and local execution.
- Wayang Console owns fleet management, deployment orchestration, central plugin approval/distribution, governance, and management UI.
- Gamelan owns durable workflow execution. Andalus owns agent execution. Keep both behind adapters.
- Numou is optional and independent. Core must not depend on Numou.

## Dependency rules
- Core must never depend on Wayang, Wayang Console, Gamelan, Andalus, Numou, Quarkus, a database, or a UI framework.
- Keep domain contracts free of transport and persistence implementation types.
- Keep Java SPI separate from language-neutral schemas and wire contracts.
- Do not move application services, repositories, entities, REST resources, UI code, runtime engines, or product-specific orchestration here.
- Avoid circular dependencies and application-to-application dependencies.

## Contract design
- Use stable namespaced IDs and explicit semantic versions.
- Separate component, node, connector, plugin, extension, and worker concepts.
- Separate metadata discovery from executable code loading.
- Use immutable value types where compatible with the selected Java baseline.
- Validate untrusted manifests, package archives and protocol payloads at boundaries; bound sizes, nesting, entry counts and decompressed bytes.
- Keep package-index validation separate from plugin-manifest parsing; never extract untrusted archives or execute package contents during conformance checks.
- Validate EOCD/ZIP64 end records and physical central-directory bounds before trusting local-entry offsets; reject multi-disk archives, preambles and trailing bytes under the package archive profile.
- Parse central-directory records within their declared byte range and compare parsed metadata with the archive library view. ZIP64 extra fields must be bounded, unique, complete for every sentinel field, and reject signed-negative/out-of-range values; do not trust library parsing alone for these consistency checks.
- Treat archive-level ZIP records explicitly: validate ZIP64 EOCD extensible-sector lengths against the locator, and do not treat ZIP central-directory digital-signature records as publisher authentication.
- Test malformed ZIP64 EOCD record lengths at the package-validator boundary: undersized fixed bodies, extensible-sector/locator overlap and checked-arithmetic overflow must fail closed with stable structural diagnostics.
- Reject unreferenced byte gaps in the local-entry region, including ZIP archive extra-data records; the package profile permits only contiguous local records followed immediately by the central directory.
- Treat ZIP64 64-bit fields as unsigned on disk but accept only values representable as non-negative Java `long` file offsets, lengths and counts; reject high-bit values before arithmetic, seeking or archive-library cross-checks. Keep regression fixtures for EOCD counts/sizes/offsets and per-entry sizes/local-header offsets.
- Enforce streamed byte limits before adding each chunk: compare the chunk length with the remaining allowance to prevent signed-long counter overflow. Use remaining-capacity comparisons for bounded in-memory reads, apply compression-ratio checks consistently to the package index and payload entries, and fail closed rather than busy-looping when a positional file-channel read makes no progress.
- Open package archives once with NOFOLLOW_LINKS; pass the same opened FileChannel to Apache Commons Compress and raw ZIP-record validation so path replacement cannot make those readers inspect different file objects. Do not claim the channel prevents concurrent in-place writes; callers needing stable bytes must stage an immutable copy or enforce exclusive ownership.
- Do not treat a copy of a mutable upload, a timestamp/size/file-key check, or an advisory lock as an immutable-snapshot guarantee. A host-owned ingestion service must seal a private staged artifact before validation, validate that exact artifact, retain and hand off the same artifact identity/digest, and define access controls, re-open verification, leases, cleanup and crash recovery. Keep upload storage, ACL/object-store policy and artifact lifecycle out of neutral Core until a concrete host consumer defines them; see ADR-0008.
- Run the package validator Maven reactor on Linux, macOS and Windows when changing filesystem-open semantics. Keep symlink tests explicit and abort them only when the host cannot create symlinks; do not interpret an aborted test as proof that NOFOLLOW_LINKS works on that provider.
- Preserve checked-in sample package fixture bytes exactly across operating systems. Add Git attributes for byte-sensitive fixture trees (currently `samples/** -text`) so Windows line-ending conversion cannot silently invalidate recorded sizes and SHA-256 digests.
- Keep publisher testkit/build helpers in a separate test-oriented artifact; do not make production runtime artifacts depend on the testkit. The `wayang-core-plugin-package-testkit` reactor module must set `maven.deploy.skip=true` and must not be published with production modules.
- Publish Maven artifacts to GitHub Packages only from a published GitHub Release after the reusable full Maven/schema CI workflow succeeds. Require a non-SNAPSHOT root version, a matching `v<version>` tag, and aligned module parent versions. Keep `packages: write` scoped to the publish job and use the repository `GITHUB_TOKEN`; never publish from pull requests.
- The owner-selected target visibility for the GitHub Packages artifacts is public. After the first successful release creates the package, an owner/admin must set package visibility to Public in GitHub Packages settings and verify the public package page; do not add package-administration credentials or broad permissions to the release workflow just to automate this setting.
- Document GitHub Packages consumer authentication accurately: Maven downloads require authentication even when package visibility is public; cross-repository workflows need package access granted or a `read:packages` token. Do not present GitHub Packages as anonymous Maven Central-equivalent distribution.
- Deterministic test archives and checked-in sample packages are conformance fixtures, not publisher trust, signing, installation, activation, or production artifact guarantees.
- Do not use Java class names as public component identity.
- Do not expose Quarkus, Hibernate, Panache, Mutiny, or vendor-specific types from neutral domain APIs.
- Keep UI metadata renderer-neutral; never couple contracts to Flutter widgets.
- A manifest permission declaration is not an authorization grant.
- Do not promise safe dynamic classloader unloading or native-image hot installation without proven support.
- Remote invocation contracts must define serialization, authentication, authorization, deadlines, cancellation, idempotency, duplicate delivery, error mapping, compatibility negotiation, and resource limits.

## Compatibility and releases
- Version each independently consumable artifact and schema.
- Define compatibility policy before publishing stable APIs.
- Prefer additive evolution. Breaking changes require a major version or documented migration window.
- Maintain schema fixtures and conformance tests for every public interchange contract.
- Do not publish snapshot-only APIs as stable.
- Keep BOM and dependency versions aligned with supported Wayang and Console release trains.

## Implementation workflow
1. Inspect existing implementations in Wayang and Console before extracting or duplicating contracts.
2. Write an ADR for ownership, public API, module boundary, or compatibility decisions.
3. Implement the smallest coherent contract slice and tests.
4. Update docs, schemas, examples, and conformance fixtures together.
5. Distinguish proposed, implemented, tested, and released states.
6. Do not mark an item complete because an interface or schema exists.
7. Do not add Maven modules or dependencies without explaining why existing artifacts are insufficient.

## Verification
- Record exact build/test commands and outcomes.
- Distinguish compilation, unit tests, schema validation, compatibility tests, integration tests, and consumer verification.
- Do not claim Wayang or Console compatibility until their consumer builds/tests have actually run against candidate Core artifacts.
- If tooling or dependency resolution is unavailable, state the limitation.


## Java-first capability ecosystem

- Read [Java Capability SDK Design](docs/sdk/JAVA-CAPABILITY-SDK-DESIGN.md) and [ADR-0003](docs/adr/ADR-0003-java-capability-sdk.md) before adding capability, operator, connector, provider, composite, or Aljabr integration contracts.
- Keep package, contribution, capability contract, component, node, and implementation identities distinct.
- Use extensible contribution-kind tokens and kind-specific contracts; do not force every contribution to be an executable component or every package to be a JAR.
- Keep Core independent of Aljabr and all application/runtime projects. Core contracts remain Java 17-compatible unless a separately reviewed ADR changes the baseline.
- Aljabr owns numerical/ML computation where source-level maturity and compatibility are verified. Wayang owns workflow-facing adapters and composition; do not duplicate algorithms.
- Aljabr currently documents JDK 25 while Core targets JDK 17. Do not add a direct Aljabr dependency to Core or assume in-process compatibility. Use a compatible runtime profile or an explicit worker/service boundary.
- Treat capability catalogs and roadmap entries as planned until source, build, tests, published artifacts and consumer compatibility establish support.
- Resolve composite dependencies through the existing package/component/artifact release pipeline; do not introduce a parallel resolver or claim minimal packaging from metadata alone.
- When a host needs to bind catalog/signature metadata to an embedded plugin manifest, use the detailed validator report's exact-byte `sha256:` digest from the same validation pass; do not duplicate ZIP parsing or substitute a canonicalized JSON digest. Keep the API experimental until a versioned Core artifact and consumer compatibility tests exist.
- The repository license is Apache License 2.0; keep the canonical `LICENSE` file and root POM license metadata aligned. Do not infer or invent legal publisher identity, developer contact, or signing identity. Keep signing and Central credentials in protected release secrets, never in source. See [Maven Central publication readiness](docs/release/MAVEN-CENTRAL-PUBLICATION-READINESS.md).
