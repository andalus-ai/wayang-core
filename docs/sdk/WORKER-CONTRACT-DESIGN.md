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

The first implementation should choose one transport for the Aljabr worker vertical slice, while keeping message semantics independent of it. A local process transport is suitable for a single-node proof; gRPC is suitable for a remote worker when the repository's existing transport conventions and security model are reviewed. The transport choice is not made by this document.

V1 should include unary request/result/error, capability registration, health/readiness and graceful drain. Streaming, callbacks, worker-initiated events, checkpointing and distributed shared memory are out of scope until a concrete use case and backpressure semantics are specified.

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

## 10. Open decisions before implementation

1. Select the first transport binding (local process or gRPC) based on Wayang's current worker/runtime integration.
2. Select a schema encoding and generated-code strategy compatible with Core's Java 17 baseline.
3. Define payload-reference issuance and scoped access using Wayang's existing artifact/storage pipeline.
4. Decide whether the first numerical operator uses inline small arrays or a binary payload codec; large matrices must not be forced through JSON.
5. Define worker package provenance and signing integration with the existing release lock pipeline.

These decisions must be resolved before claiming a production-ready worker SDK.
