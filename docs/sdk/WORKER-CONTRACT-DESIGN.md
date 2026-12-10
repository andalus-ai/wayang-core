# Worker invocation contract — design

> **Status: proposed v1 contract.** This document is a design baseline for review. It is not a released protocol, generated schema, transport binding, or implemented worker SDK.

## 1. Purpose and boundary

The worker contract lets a Wayang host execute a capability outside its own process or JDK. The first motivating case is a Java 21 Wayang runtime invoking Aljabr modules that currently require JDK 25. The same contract must also support isolated JVM workers and future non-Java workers without making Python or another language mandatory.

The contract is transport-neutral. HTTP, gRPC, local process pipes, or another transport may carry the same logical messages. A transport binding must not change invocation semantics.

Ownership:
- Core defines versioned logical messages and conformance rules.
- Wayang resolves a selected component/provider, authorizes it, constructs the invocation, enforces host policy, and maps the result into workflow data.
- A worker implements declared capabilities and owns only its process-local resources.
- Gamelan remains the owner of durable workflow state, scheduling, retries and run lifecycle.
- The worker does not become a second workflow engine or package resolver.

## 2. Design requirements

1. **JDK and process isolation:** the host and worker may use different JDKs and dependency graphs.
2. **Explicit compatibility:** protocol version, capability ID/version, implementation identity and supported data schemas are negotiated before activation.
3. **Bounded execution:** every invocation has a deadline, payload limits and cancellation semantics.
4. **Retry safety:** the protocol carries idempotency identity but does not itself retry work.
5. **Typed data:** values are schema-described; large payloads use references or negotiated binary encodings rather than unbounded JSON/base64.
6. **Least privilege:** credentials are never copied into arbitrary invocation metadata. The host resolves approved connection/secret references or grants narrowly scoped handles.
7. **Observable execution:** trace/correlation identity and structured diagnostics survive the process boundary without leaking payloads or secrets.
8. **Graceful lifecycle:** registration, readiness, health and drain are explicit; process death is not interpreted as successful completion.
9. **Deterministic errors:** callers can distinguish validation, compatibility, authorization, resource, cancellation, timeout and implementation failures.
10. **Forward evolution:** unknown optional metadata can be ignored; unknown required features or major protocol versions must fail closed.

## 3. Logical message model

### 3.1 Invocation request

An invocation request contains:

| Field | Required | Meaning |
|---|---:|---|
| `protocolVersion` | yes | Major/minor contract version, e.g. `1.0`. |
| `invocationId` | yes | Unique ID for this delivery attempt. |
| `idempotencyKey` | no | Stable logical-operation key reused across safe redelivery attempts. |
| `capabilityId` | yes | Namespaced semantic capability identifier. |
| `capabilityVersion` | yes | Requested compatible capability version/range resolved by host before dispatch. |
| `implementationId` | yes | Exact selected implementation/provider identity. |
| `inputs` | yes | Named typed values or payload references. |
| `configuration` | no | Validated, non-secret configuration values. |
| `deadline` | yes | Absolute UTC deadline; worker must not extend it. |
| `cancellationToken` | yes | Opaque invocation-scoped cancellation identity. |
| `context` | yes | Tenant-scoped execution identity, trace/correlation IDs and bounded non-secret metadata. |
| `requirements` | no | Required features such as streaming, deterministic execution or binary codecs. |

The host resolves capability ranges and implementation selection before dispatch. A worker must not independently select a different provider.

### 3.2 Typed values and payload references

An input/output value is one of:
- inline scalar/object data with a stable type identifier and schema version;
- a bounded list/map of typed values;
- a payload reference containing opaque handle, media type, logical schema, byte length (when known), digest and access scope.

References are opaque. Workers must use the supplied access mechanism and must not derive storage URLs, tenant IDs or authorization from the handle. The host controls lifetime and revocation. The v1 contract should not require large tensors or files to be base64-encoded in JSON.

A binary codec is negotiated by explicit feature and media-type identifiers. It must define dtype, shape, byte order, layout, alignment, size limits, ownership and lifetime. No implicit Java serialization, class names, native pointers or JVM object graphs cross the boundary.

### 3.3 Invocation result

A successful result contains:
- `protocolVersion` and `invocationId`;
- terminal status `SUCCEEDED`;
- named typed outputs;
- bounded execution metadata (duration, worker identity and optional diagnostics);
- optional output payload references governed by the same lifetime rules.

A worker must not return success until all outputs are complete and durable enough for the declared contract. Partial output is not a successful terminal result.

### 3.4 Error result

A failed result contains a stable error code, safe human-readable message, retry classification, optional structured details and a bounded diagnostic reference. Initial error classes:

- `INVALID_REQUEST`
- `UNSUPPORTED_PROTOCOL`
- `UNSUPPORTED_CAPABILITY`
- `INCOMPATIBLE_SCHEMA`
- `UNAUTHORIZED`
- `RESOURCE_EXHAUSTED`
- `DEADLINE_EXCEEDED`
- `CANCELLED`
- `DEPENDENCY_UNAVAILABLE`
- `IMPLEMENTATION_FAILED`
- `WORKER_DRAINING`
- `INTERNAL`

Retry classification is advisory metadata, not an instruction to retry. The host/Gamelan policy decides whether another delivery is permitted. Stack traces and raw exception messages are not public protocol fields.

## 4. Delivery, cancellation and idempotency

- The transport may deliver a request more than once. The worker must not assume exactly-once delivery.
- `invocationId` identifies one delivery attempt; `idempotencyKey` identifies the logical operation across attempts.
- A worker that advertises idempotency support must persist or otherwise safely coordinate deduplication for the declared scope and retention window. Otherwise it must declare that it is not idempotent.
- A repeated key with a different capability, implementation or input digest must be rejected as a conflict.
- Deadline expiry and cancellation are terminal outcomes. Cancellation is cooperative first; the host may terminate an isolated process after a bounded grace period.
- A lost connection leaves the outcome unknown unless the transport can prove no execution began. The host must reconcile by invocation identity or rely on the workflow engine's retry policy; it must not assume failure means no side effect occurred.
- The worker must not create independent retry loops around its implementation.

## 5. Worker registration and lifecycle

A worker advertises:
- worker identity and protocol versions;
- capability IDs, supported versions and implementation IDs;
- input/output schema IDs and versions;
- optional codecs and execution features;
- resource limits and concurrency capacity;
- JDK/runtime/platform details as diagnostic/compatibility metadata, not as capability identity.

Lifecycle states are `STARTING`, `READY`, `DRAINING`, `UNHEALTHY` and `STOPPED`.

The host must dispatch only to a compatible `READY` worker. Drain stops new invocations, permits active invocations to finish within a configured deadline, then closes resources. Health reports are not a substitute for invocation deadlines or failure handling.

## 6. Security and tenancy

- Authenticate the worker channel using the deployment's approved mechanism (for example mTLS or workload identity).
- Authorize worker identity and capability claims against host-side package/provider policy.
- Tenant identity is established by the trusted host/control plane. A worker must not trust an arbitrary tenant field supplied in user input.
- Do not forward bearer tokens, database passwords, cloud keys or raw secret values in `context`.
- Resolve secret references at the host boundary and grant narrowly scoped, short-lived access only when required.
- Treat worker registration, capability claims, payload references and result metadata as untrusted input.
- Enforce payload size, output size, concurrency, CPU/memory and execution time limits.

## 7. Observability and data governance

Propagate trace context, invocation ID and workflow correlation ID. Record worker and implementation identity, capability version, status, duration and bounded error code. Do not log input/output payloads, secret values or personal data by default. Data residency and placement policy must be evaluated before dispatch; the host must not silently move data to a remote worker.

## 8. Transport binding and v1 scope

The first Aljabr proof will use a **local child process**. The Wayang host starts and supervises a separately installed worker executable; one process may serve multiple sequential unary invocations. The control channel is UTF-8 JSON Lines over stdin/stdout, with one complete request or response per line. Stdout is protocol-only; diagnostics go to stderr. The host must bound line size, startup time, response time, stderr retention and process lifetime, and must never invoke a shell to construct the worker command.

JSON Schema is the canonical schema source for the request, response, error and worker-description envelopes. The initial implementation should validate envelopes at both ends and use handwritten Java 17 DTOs/adapters only where needed; do not introduce generated transport classes into the Core API in this slice. Unknown optional fields may be ignored; unknown required features and incompatible major versions fail closed.

This process transport proves JDK/dependency separation; it is **not a malicious-code sandbox**. It does not by itself provide filesystem, network, CPU, memory or syscall isolation. Production deployment must use an operator-configured executable and OS/container sandbox policy. Do not download and execute an arbitrary package archive as a worker.

The first numerical proof may use bounded inline scalar/vector values only. It must reject inputs above explicit limits. Large matrices/tensors, binary payload codecs, shared-memory and file-reference transfer are deferred until the payload ownership, permissions, cleanup and digest semantics are specified. Do not base64 large numerical buffers into JSON.

This is not the eventual remote-worker transport decision. Native gRPC remains a candidate for a separately deployed worker after remote authentication/workload identity, discovery, mTLS, network policy and payload transfer are designed. The existing Wayang `Grpc` connector is Connect/JSON, not native gRPC; the Console management client is not an invocation API; and Gamelan remains the durable workflow engine rather than a generic worker RPC layer.

The proof includes unary request/result/error, worker startup/description, health via process state, and graceful drain/termination. Streaming, callbacks, worker-initiated events and checkpointing are out of scope until a concrete use case and backpressure semantics are specified.

## 9. Conformance and acceptance tests

A protocol testkit must cover:
- valid request/result and schema validation;
- unsupported major version, feature and capability;
- deadline propagation and expiry;
- cancellation and worker termination grace;
- duplicate delivery and idempotency-key conflicts;
- worker unavailable/draining and lost connection with unknown outcome;
- payload size, digest and reference-scope validation;
- tenant isolation and secret non-disclosure;
- graceful drain with active invocations;
- unknown optional metadata and unknown required features;
- deterministic error-code mapping and bounded diagnostics.

The Aljabr vertical slice is accepted only when a Wayang host on its supported JDK can invoke a separate JDK 25 Aljabr worker, validate typed outputs, propagate cancellation/deadlines, and pass a clean consumer build without adding Aljabr to Wayang Core or the host's compile-time classpath.

## 10. Mapping to existing Wayang contracts (source review, 2026-12-10)

The current Wayang repository already has a component dispatch boundary. The worker protocol must extend that boundary rather than create a second component registry or replace the legacy executor path.

### 10.1 Existing runtime contracts

- `ComponentExecutor` is the domain-neutral execution SPI.
- `ExecutionRequest` carries run ID, component ID/version, operation, inputs, configuration and `ExecutionMetadata`.
- `ComponentExecutionResult` distinguishes `Completed`, `Suspended`, `Rejected` and `Failed`.
- `ComponentExecutorCatalog` resolves the selected component dependency closure and validates exactly one executor binding per component/version/family.
- `NodeRunner` dispatches component-ID nodes through that catalog and maps results back into workflow node outcomes. Legacy executor-family handlers remain supported.
- `wayang-gamelan-worker` hosts Gamelan task-executor adapters. It delegates node execution to the Wayang runtime; it is not a general-purpose isolated capability worker protocol.
- `AgentPackageArtifactStore` and its filesystem/S3 adapters store publisher-verified immutable package archives addressed by SHA-256. They do not themselves install, activate or execute package code.

The remote worker client should implement `ComponentExecutor` (or a small adapter around it) for a selected component binding. It must not bypass `ComponentExecutorCatalog`, mutate the component registry, or create a competing package resolver. The host continues to own dependency closure and provider selection; the worker receives the already-selected implementation identity.

### 10.2 Mapping table

| Worker protocol concept | Existing Wayang concept | Required adapter work |
|---|---|---|
| Capability ID/version | `ExecutionRequest.componentId/componentVersion` | Preserve exact resolved identity; reject worker-side provider substitution. |
| Operation | `ExecutionRequest.operation` | Validate against the component descriptor before serialization. |
| Typed inputs | `ExecutionRequest.inputs` | Replace arbitrary Java object graphs with schema-validated values or opaque payload references. |
| Configuration | `ExecutionRequest.configuration` | Allowlist and redact; never serialize host secrets, credentials or internal plan objects by default. |
| Invocation/run correlation | `runId` plus `ExecutionMetadata` | Add invocation ID, trace context, deadline, cancellation and idempotency metadata additively. |
| Completed | `ComponentExecutionResult.Completed` | Validate output schemas and payload references before returning. |
| Suspended | `ComponentExecutionResult.Suspended` | Keep v1 unary worker execution separate from workflow suspension/HITL until resume-token ownership and callback semantics are designed. |
| Rejected | `ComponentExecutionResult.Rejected` | Map protocol/validation/admission rejection to stable codes. |
| Failed | `ComponentExecutionResult.Failed` | Preserve structured error code and retry classification; never turn unknown outcomes into retryable failures. |

### 10.3 Security and secret-handling correction

Wayang's current `NodeRunner` resolves some secret/config references before invoking a handler and redacts resolved secret values from returned errors/outputs. This is useful for in-process handlers, but a remote worker must not receive the entire resolved workflow variable map or arbitrary node configuration.

The remote adapter must construct a minimal, schema-validated request from the component's declared input/configuration contract. Secret access should use a narrowly scoped host-issued credential handle or a worker-side secret broker grant with explicit tenant, component, operation, expiry and audience. Raw bearer tokens, database passwords and unrelated workflow variables must never be copied into the worker envelope. A capability that cannot operate with scoped grants is not eligible for remote execution until its credential model is designed.

### 10.4 Existing isolation is not process isolation

The `cel-nessie` provider-execution isolation spike documents a bounded in-process thread pool and an important `Unknown` outcome when execution may continue after the caller times out. It explicitly does not establish hard resource bounds, forced termination, safe preemption or malicious-code isolation. Reuse its outcome semantics and qualification lessons, but do not treat its executor as the process boundary for an Aljabr worker.

The current Gamelan worker module is a Gamelan task-executor integration running Wayang's node runner; it is not evidence of a separate, sandboxed arbitrary-code worker. Gamelan remains responsible for durable retries and workflow recovery.

### 10.5 Compatibility and migration constraints

- Keep the existing `ComponentExecutor` API and legacy executor-family path working.
- Add the remote implementation as an opt-in executor binding selected by an explicit runtime profile/capability policy.
- Add deadline/cancellation/idempotency/trace fields to execution metadata additively, with defaults for current in-process implementations.
- Do not equate package archive verification with worker executable trust. Worker image/binary provenance, deployment authorization and runtime attestation are separate controls.
- Do not assume an Agent Package archive is directly executable as a worker. It may contain declarative definitions/resources; worker executable packaging needs its own format and provenance policy.
- The Console management REST client, Connect/JSON connector and Gamelan remote SDK have distinct existing responsibilities; none is reused as the capability-worker invocation protocol.
- `WAYANG_PROFILE` and component execution capability metadata provide the opt-in feature/placement seam. The first worker binding must be explicitly enabled and must not change the default in-process path.
- The local process transport proves runtime/JDK separation only. It is not a security sandbox, package installer or remote-worker protocol.

## 11. Open decisions before implementation

1. Add JSON Schema envelope files and positive/negative fixtures (now present under `schemas/worker-protocol/v1/`; framing is still open).
2. Define exact JSON Lines framing/error behavior and process startup configuration, executable allowlisting, environment allowlisting, graceful termination and bounded stderr diagnostics.
3. Select one small Aljabr numerical operator whose input/output fit the bounded inline-value contract.
4. Add a separate binary payload protocol only when a real matrix/tensor workload justifies its lifecycle and access-control design.
5. Define worker package provenance and signing integration with the existing release lock pipeline before any automated download/activation.

These decisions must be resolved before claiming a production-ready worker SDK.
