# Worker process transport module

This module contains the experimental local worker-process transport.

## Implemented slices

- Bounded UTF-8 JSONL frame reading and writing.
- Explicit executable/argument launch with an absolute executable path and an
  operator-configured child environment.
- Fixed-capacity stderr diagnostic ring buffer retaining the newest bytes.
- Concurrent stdout and stderr pumps. Stdout uses a bounded event queue and
  treats malformed framing as terminal; stderr is continuously drained into
  the bounded diagnostic ring.
- A thread-safe worker lifecycle state machine.
- `WorkerProcessSession`, which owns the child process and all standard
  streams, sends and receives transport frames, waits for process exit, and
  performs bounded graceful/forced termination and stream cleanup.
- A canonical-schema-backed JSON codec for HELLO/READY frames and worker
  descriptions. The module packages the repository's v1 schemas as resources;
  it does not maintain a second copy of those schemas.
- A bounded startup handshake that verifies protocol compatibility, configured
  worker identity, exact capability/version/implementation binding, and
  required features before the session can transition to READY.
- Sequential INVOKE/RESULT support with canonical request/response schema
  validation, exact invocation-ID correlation, request-deadline enforcement,
  and enforcement of the worker-advertised request/response frame-size limits.
- Structured success and failure results. A valid worker FAILED response is a
  known terminal outcome; transport/protocol failure after sending INVOKE is
  surfaced as an unknown outcome and the process is reaped to prevent late
  frames from contaminating a subsequent invocation.

## Session responsibilities and boundaries

The session supervisor continues to own process and stream lifecycle only.
`WorkerProcessHandshake` performs the startup protocol separately: it sends
HELLO, waits within the configured startup deadline, validates READY and the
worker description against the canonical v1 JSON Schemas, checks the exact
host-selected implementation binding and required features, then calls
`markReady()`. Any failed handshake marks the session unhealthy and performs
bounded shutdown before returning the error. The frame reader/writer still
only enforce JSONL framing, UTF-8 validity, and byte limits; JSON syntax and
schema validation belong to the protocol codec.

`WorkerProcessInvoker` supports one in-flight invocation per READY session.
It does not retry. After a request is sent, timeout, EOF, malformed framing,
invalid response, or invocation-ID mismatch is reported with
`outcomeUnknown=true`; the session is shut down because the worker may have
executed the request and a late response must not be mistaken for a later
invocation. A schema-valid FAILED response is returned as a known result with
its stable error code and retryable flag; retry policy remains with the caller.

`WorkerProcessDrainCoordinator` coordinates the canonical DRAIN/DRAINED
exchange. It closes invocation admission before waiting for the active
single-flight invocation, transitions the session to DRAINING, sends DRAIN,
and accepts only a schema-valid DRAINED acknowledgement. Missing, malformed,
or late acknowledgements trigger the session's bounded termination path.
Direct session shutdown also closes admission and waits a bounded interval
before closing stdin. The coordinator does not claim a graceful drain when
the acknowledgement is absent.

Cooperative cancellation is exposed through
`WorkerProcessInvoker.start(...)`, which returns a caller-visible
`WorkerProcessInvocationHandle` while the invocation runs on a dedicated
daemon thread. The handle sends a schema-validated CANCEL frame containing the
exact invocation ID and request cancellation token, then waits for a caller-supplied grace period (or the configured
`cancellationGracePeriod` when using the no-argument `cancel()` overload). Cancellation is confirmed only by a schema-valid
FAILED/CANCELLED result. A normal success/failure result means the invocation
completed without confirmed cancellation. If no terminal result arrives within
the grace period, the host marks the session unhealthy and performs bounded
termination; the handle reports `OUTCOME_UNKNOWN`, never success and never a
retry. Cancellation is rejected unless the exact host-selected worker
implementation advertised `cancellationSupported=true`. The synchronous
`invoke(...)` API remains available for non-cancellable work.

Cancellation remains cooperative, not preemptive: a worker may ignore CANCEL.
The host does not claim that killing the process proves the operation did not
run or roll back external side effects. Multiplexing, remote transport, and
package activation remain out of scope.

The launcher does not invoke a shell, download artifacts, or execute package
archives. The process boundary is not a malicious-code sandbox. The host must
supply an operator-approved executable and apply OS/container isolation where
untrusted code is involved.

The stderr buffer is sensitive operator diagnostics. Never forward snapshots
to workflow callers or include them in protocol error messages. Process waits,
graceful termination, forced termination, and pump joins are bounded by the
operator-supplied configuration.
