# Worker process transport v1 — design

> Status: proposed and experimental. This specifies the first local-process transport binding. It is not an implemented supervisor, released protocol, or security sandbox.

## 1. Scope and invariants

The binding lets a Wayang host invoke a separately installed worker process over UTF-8 JSON Lines (JSONL), initially bridging the Java 21 Wayang runtime and a JDK 25 Aljabr worker.

- Reuse the logical request, response and worker-description objects in schemas/worker-protocol/v1/.
- The host selects and authorizes the exact capability and implementation before dispatch. A worker cannot substitute another implementation.
- One process session supports one in-flight invocation in v1. Requests are sequential; pipelining and multiplexing are deferred.
- Start only an administrator-configured absolute executable path and explicit argument vector. Never invoke a shell or construct a shell command.
- The process boundary provides JDK/dependency separation, not hostile-code isolation. Apply OS/container sandboxing separately where required.
- Gamelan remains the durable workflow/retry owner. A lost process does not prove that side effects did not occur.

## 2. Framing

Each frame is exactly one UTF-8 JSON object followed by one LF byte (0x0A). Readers may accept CRLF for interoperability; writers emit LF only.

- No byte-order mark, blank lines, pretty-printed multi-line JSON, or non-JSON stdout output.
- A frame is complete only after LF. EOF before LF is a truncated frame and fails the session.
- Enforce byte limits before JSON parsing. Initial defaults: 64 KiB maximum host request, worker response and worker-description frames. Effective limits are the minimum of host policy and worker-advertised limits. These defaults do not imply that large arrays belong in JSON.
- Reject malformed UTF-8, invalid JSON, unknown frame types, duplicate or unsolicited terminal responses, and oversized frames. A framing violation poisons and terminates the session; do not scan arbitrary output to resynchronize.
- The transport envelope is defined by [process-frame.schema.json](../../schemas/worker-protocol/v1/process-frame.schema.json), with positive and negative examples under [process-frames](../../schemas/worker-protocol/v1/process-frames/). CI validates each frame envelope and separately validates the embedded READY description, INVOKE request and RESULT response against the canonical worker-description and invocation schemas. The envelope does not redefine the logical schemas.

### 2.1 Startup handshake

1. Host starts the allowlisted executable with configured argv and sanitized environment.
2. Host writes this HELLO frame to stdin:

    {"type":"HELLO","protocolVersion":"1.0","hostId":"wayang-runtime"}

3. Worker responds on stdout with one READY frame:

    {"type":"READY","description":{"protocolVersions":["1.0"],"workerId":"aljabr-local","capabilities":[],"features":[],"limits":{"maxRequestBytes":65536,"maxResponseBytes":65536,"maxConcurrency":1}}}

4. Host validates the worker-description schema, protocol compatibility, configured worker identity/allowlist, exact capability and implementation binding, required features, and limits. Only then is the session READY.
5. If the worker exits, emits invalid output, or misses the startup deadline, startup fails and the process is terminated.

A valid READY frame is a claim, not authentication or authorization. Trust comes from host-side executable allowlisting, deployment policy, filesystem ownership/provenance and (where needed) OS isolation.

### 2.2 Invocation

Host sends one INVOKE frame containing the existing logical request:

    {"type":"INVOKE","request":{"protocolVersion":"1.0","invocationId":"inv-001","capabilityId":"andalus:numerics.vector-norm","capabilityVersion":"0.1.0","implementationId":"aljabr:numerics.vector-norm.cpu","inputs":{},"deadline":"2026-12-10T10:00:00Z","cancellationToken":"cancel-001","context":{"tenantId":"tenant-demo"}}}

Worker returns exactly one terminal RESULT frame:

    {"type":"RESULT","response":{"protocolVersion":"1.0","invocationId":"inv-001","status":"SUCCEEDED","outputs":{}}}

The host verifies the returned invocation ID matches the active request and validates the embedded response schema. A mismatched ID, second result, unsolicited frame, or unexpected frame type is a protocol violation. v1 does not support partial results, streaming, callbacks, or workflow suspension.

### 2.3 Cancellation and deadline

When the caller cancels or the absolute request deadline expires:

1. Host sends a CANCEL frame with the active invocation identity:

    {"type":"CANCEL","invocationId":"inv-001","cancellationToken":"cancel-001"}

2. If the worker declared cancellation support, it should stop work cooperatively and return one terminal RESULT whose logical response is CANCELLED (or DEADLINE_EXCEEDED when the deadline elapsed).
3. Host waits only for a configured cancellation grace period. If no terminal result arrives, host terminates the process; after a short termination grace, it forcibly kills it.
4. Forced termination or a lost response is an unknown outcome unless the host can prove execution never began. Preserve invocation/idempotency identity for reconciliation; do not silently classify it as safe to retry.

The host never extends the request deadline. A worker must check the deadline and must not report success after it has expired.

### 2.4 Drain and shutdown

Host sends DRAIN when it will accept no more work:

    {"type":"DRAIN"}

The worker stops admission, completes or cancels any active invocation according to host policy, emits DRAINED, closes stdout, and exits with status 0. Host waits for the configured drain deadline, then requests normal termination and finally force-kills if necessary. Since v1 is single-flight, the host normally sends DRAIN only between invocations; shutdown during active work follows cancellation rules.

## 3. Process and stream supervision

- Drain stdout and stderr concurrently from process start. Never merge stderr into stdout.
- A dedicated stdout reader owns framing and enforces byte limits while reading; it must not use an unbounded line-reading API.
- A dedicated stderr reader retains only a bounded ring buffer (default 64 KiB); discard older bytes. Diagnostics are local operational data, not protocol responses.
- Do not return raw stderr, stack traces, environment values, request bodies or secret-bearing arguments to callers. Restrict diagnostic access and redact before logs.
- Bound startup, invocation, cancellation, drain and process-exit waits independently. The request deadline is authoritative for invocation.
- Bound stdin writes and handle broken pipes. A write failure, stdout EOF, unexpected process exit or framing error fails the active call as unknown when execution may have started.
- Limit process count and per-worker concurrency at the host. v1 worker-advertised maxConcurrency must be at least 1; the host still caps this binding at 1.
- Close stdin on final shutdown. Reap every child process and stop stream readers; do not leave orphan processes or reader threads.
- The host owns process lifecycle. The worker must not daemonize, spawn detached children, or replace itself with an unrelated process.

## 4. Executable and environment policy

Executable path, arguments, working directory, environment allowlist, startup timeout, frame limits, cancellation grace and drain timeout are operator configuration, not values supplied by a package manifest or invocation.

- Resolve and validate the executable path at deployment/activation time. Reject relative paths, unexpected symlinks where policy disallows them, non-regular files, and files not owned/readable according to deployment policy.
- Start with a minimal environment. Pass only explicitly configured variables; never inherit the complete host environment by default.
- Do not pass secrets in argv or environment. Use a narrow secret broker/credential handle if a worker genuinely needs external credentials.
- Do not download, install, or execute arbitrary package archives as part of worker startup. Executable provenance and package signing are separate release/deployment gates.

## 5. Failure mapping

| Condition | Host behavior |
|---|---|
| Invalid/missing READY or incompatible protocol | Fail startup; terminate process. |
| Worker returns a valid logical error | Return structured error after schema and identity validation. |
| Malformed/oversized frame or unexpected frame | Fail session; terminate process; active outcome may be unknown. |
| Worker exits before invocation starts | Report dependency unavailable / startup failure. |
| Worker exits after invocation may have started | Unknown outcome; preserve idempotency identity. |
| Deadline expires | Send CANCEL, wait grace, terminate if needed; report deadline/unknown outcome according to whether a valid terminal response arrived. |
| Cancellation requested | Same cooperative-then-forced sequence; do not claim cancellation succeeded without a terminal result or confirmed process termination. |
| DRAIN timeout | Terminate, then force-kill; mark session unhealthy. |

A transport failure must not be converted to a worker-generated IMPLEMENTATION_FAILED response. Record transport failure separately and map it to the existing runtime result/error model.

## 6. Explicit v1 exclusions

No multiplexing, streaming, callbacks, interactive prompts, suspended workflow results, binary tensor codec, shared memory, payload-reference broker, automatic worker download/activation, remote network transport, or security-sandbox guarantee. Add these only with a concrete use case and separate compatibility/security review.

## 7. Conformance scenarios

The process binding testkit must cover successful handshake and invocation; incompatible protocol; invalid worker description; malformed UTF-8/JSON; blank and unterminated lines; exact-limit and over-limit frames; stdout noise; stderr flood with bounded retention; startup timeout; response timeout; cancellation success and cancellation grace expiry; mismatched invocation ID; duplicate result; early exit before/after invocation; broken stdin; graceful drain; drain timeout; forced kill; and child-process reaping.

Schema fixtures validate logical payloads. These transport scenarios require executable test workers and are not satisfied by schema validation alone.
