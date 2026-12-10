# ADR-0004: Language-neutral worker invocation contract

- **Status:** Proposed
- **Date:** 2026-12-10
- **Decision owners:** Wayang Core and Wayang maintainers

## Context

Wayang's runtime currently targets Java 21, Wayang Core's shared model targets Java 17, and Aljabr documents JDK 25 as its supported build/runtime baseline. An in-process Aljabr dependency would therefore impose an incompatible class-file/runtime requirement on the current Wayang runtime. Core must remain portable and independent of Aljabr.

The Java-first capability SDK also needs an isolation boundary for trusted-but-separately-packaged implementations, remote workers, and future language interoperability. Gamelan already owns durable workflow lifecycle and retries; the worker protocol must not introduce a competing execution engine.

## Decision

1. Define a transport-neutral, language-neutral logical invocation/result/error contract in Core.
2. Separate invocation identity from idempotency identity. The protocol does not promise exactly-once delivery and does not implement retries.
3. Make deadlines, cancellation, typed input/output, bounded payloads, capability identity/version, implementation identity, trace/correlation and structured errors first-class.
4. Use opaque payload references and negotiated binary codecs for large data; prohibit Java serialization and implicit JVM object graphs across the boundary.
5. Define worker registration, capability negotiation, readiness, health and graceful drain.
6. Keep authentication and tenant authorization at trusted host/worker boundaries. Do not put raw credentials or bearer tokens in invocation context.
7. Let Wayang select and authorize the implementation and enforce placement policy. Let workers execute only the selected capability. Keep durable retries and run lifecycle in Gamelan.
8. For the first Aljabr proof, use a **local child-process transport** with a versioned JSON Lines control envelope over stdin/stdout and JSON Schema as the canonical wire-schema source. This is a proof-slice decision, not the production remote-worker transport. Keep Core's logical contract transport-neutral and defer native gRPC until a remote deployment use case and its authentication, discovery and payload-transfer requirements are specified.

The normative proposed design is [Worker invocation contract](../sdk/WORKER-CONTRACT-DESIGN.md).

The transport choice is deliberately narrow: Wayang already has a REST/JSON Console management client, but that API is for enrollment, inventory and deployment commands, not synchronous capability execution. The existing `wayang-connectors` `Grpc` connector speaks Connect/JSON over HTTP and explicitly is not native gRPC. The Gamelan SDK's remote client is for durable workflow execution, not a generic capability-worker RPC. A local process boundary is therefore the smallest honest proof of the JDK 21-to-JDK 25 boundary without adding a service dependency or misusing a management/workflow API.

## Consequences

### Positive
- A Java 21 Wayang host can invoke a separate JDK 25 Aljabr worker without loading JDK 25 classes in-process.
- Core remains Java 17-compatible and does not depend on Aljabr, Quarkus, gRPC or a specific transport.
- The same logical contract can support isolated JVM and future non-Java workers.
- Retry ownership, payload transfer, cancellation and security responsibilities are explicit.

### Trade-offs
- Process isolation adds serialization, deployment, observability and operational overhead.
- Large numerical payloads need a negotiated binary/reference path; JSON-only invocation is insufficient.
- The local-process proof still needs a bounded framing implementation, machine-readable JSON Schemas, process supervision and conformance tests.
- JSON Lines is not the production remote transport; large payload transfer and remote-worker authentication remain open.
- This ADR does not establish production support or release readiness.

## Implementation plan

1. Review existing Wayang worker, artifact storage, transport and security contracts. (Completed in the source review recorded in the design.)
2. Implement the local child-process proof transport using JSON Lines control messages and JSON Schema validation, without changing logical semantics.
3. Add machine-readable schemas and positive/negative protocol fixtures.
4. Implement a minimal worker host/client SPI and conformance testkit in Core.
5. Implement a JDK 25 Aljabr worker for one numerical operator.
6. Integrate the worker through a Wayang runtime adapter and verify clean JDK 21 consumer execution.
7. Add package provenance, dependency closure and deployment profile support.

## Acceptance criteria

- Core compiles on Java 17 and contains no Aljabr or application/runtime dependency.
- A Java 21 Wayang runtime can invoke a JDK 25 Aljabr worker without loading Aljabr classes.
- Tests cover compatibility, schema validation, cancellation, deadlines, duplicate delivery, unknown outcomes, payload bounds, tenancy and graceful drain.
- Gamelan remains the only durable workflow retry/run-lifecycle owner.
- A clean consumer build and end-to-end worker test pass before the integration is marked supported.
