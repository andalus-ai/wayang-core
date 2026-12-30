# ADR-0003: Java-first capability SDK and computational ecosystem boundary

- **Status:** Proposed
- **Date:** 2026-12-09
- **Decision owners:** Wayang Core, Wayang and Aljabr maintainers

## Context

Wayang is intended to be a Java-first composable low-code platform for enterprise integration, data engineering, analytics, AI/ML and business automation. The ecosystem must support many atomic connectors and computational capabilities, plus reusable composite capabilities assembled from them.

Aljabr is the Java-native computational framework for numerical computing, linear algebra, tensor operations, scientific computing and machine learning. AQLI owns inference serving, Tafkir owns training/adaptation workflows, Andalus owns agent execution, and Gamelan owns durable workflow execution.

The existing Wayang Core repository is the shared contract boundary. It currently has a Java 17 model artifact. Aljabr's current README documents Java 25 as its baseline. These projects therefore cannot be assumed to share an in-process classpath.

The existing plugin manifest and Wayang runtime SPI are compatibility baselines. This ADR must not imply that a new SDK replaces them before characterization and migration.

## Decision

1. Define a Java-first, capability-oriented authoring SDK with portable contracts in Wayang Core.
2. Keep Core contracts independent of Aljabr, Wayang, Andalus, AQLI, Tafkir, Gamelan, Quarkus and vendor libraries.
3. Model a distributable package separately from its individual contributions, semantic capability contracts, workflow components, nodes and concrete implementations.
4. Use extensible contribution-kind tokens and kind-specific contracts. Do not require a Core release for every new capability family.
5. Treat connectors, operators, providers, schemas, formats, triggers, policies, UI metadata, workers, composites and modes/solutions as contribution families.
6. Let a package contain multiple contributions. Composite contributions declare versioned dependencies and reuse atomic implementations; they do not copy them.
7. Keep the Java author API separate from host discovery/activation SPI and language-neutral schemas/worker protocols.
8. Keep Aljabr as the preferred owner of numerical and ML computation where its implementation maturity is verified. Wayang contributes workflow-facing adapters and composition, not duplicate algorithms.
9. Keep Core Java 17-compatible for now. Direct Aljabr in-process adapters require a runtime profile satisfying Aljabr's documented JDK 25 baseline. Otherwise integrate through a separately packaged worker or versioned service.
10. Preserve existing manifest v1, Wayang ServiceLoader behavior, component IDs and release lock semantics until additive compatibility tests and consumer migration are complete.
11. Compile a release from the selected workflow roots and target profile, including only the required package/contribution/provider/artifact closure.

## Consequences

### Positive
- One Java authoring model can cover connectors and computational operators without conflating their execution semantics.
- Aljabr and third-party Java libraries can be reused without becoming dependencies of the portable Core contracts.
- Atomic capabilities can be independently selected and reused in composite packages.
- The ecosystem can grow by adding contribution implementations rather than modifying a central registry for every new family.
- Java-first support does not require Python workers or a monolithic runtime.

### Trade-offs
- The API must distinguish metadata, semantic capability, implementation binding and runtime activation.
- Cross-JDK direct integration needs explicit compatibility profiles or worker boundaries.
- Some data payloads require typed binary/reference transport rather than JSON-only serialization.
- Minimal packaging depends on publisher/resolver integration and cannot be claimed from descriptors alone.

## Rejected alternatives

### Put all capabilities in Wayang runtime
Rejected because it couples reusable algorithms and connector libraries to application/runtime implementation, expands runtime dependencies and makes independent reuse difficult.

### Make Wayang Core depend on Aljabr
Rejected because Core is a shared portable contract foundation and must not depend on a computational implementation framework. It would also impose Aljabr's JDK baseline on all Core consumers.

### Treat every contribution as a component/connector
Rejected because an operator, a connector, a schema, a provider and a UI metadata contribution have different semantics and lifecycle requirements.

### Implement every algorithm and driver in-house
Rejected because it duplicates mature Java libraries and creates unnecessary maintenance, compatibility and performance burden.

### Make Python a mandatory execution substrate
Rejected because the intended ecosystem is Java-first and Aljabr already provides a Java computational foundation. Remote interoperability remains possible through explicit worker/service contracts.

## Implementation plan

1. Complete source-level inventory of Core, Wayang and Aljabr contracts and artifacts.
2. Specify contribution descriptors, typed ports/data references, dependency requirements and provider binding.
3. Add a minimal author API and conformance testkit without changing the existing Wayang runtime SPI.
4. Prove the model with one Aljabr-backed computational operator and one external-system connector.
5. Add one composite fixture that reuses those atomics through explicit versioned dependencies.
6. Integrate package/contribution resolution into the existing publisher and release lock pipeline.
7. Migrate legacy Wayang manifests and SPI only through compatibility facades and consumer tests.

## Acceptance criteria

- Core remains free of application, framework, Aljabr and vendor dependencies.
- Existing manifest v1 and current consumers remain compatible.
- A package can declare multiple contributions without requiring every contribution to be a component.
- A composite can reuse an atomic capability owned by another package without duplicating its implementation.
- Unsupported capability, JDK or provider combinations fail with actionable diagnostics.
- The selected release excludes unrelated modules and records exact dependency/artifact digests.
- Tests cover descriptor validation, dependency cycles/conflicts, cancellation, lifecycle, errors and compatibility.
