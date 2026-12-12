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

## Session responsibilities and boundaries

The session supervisor owns process and stream lifecycle only. It does not yet
interpret HELLO/READY or INVOKE/RESULT messages, validate worker identity or
capabilities, or implement cancellation and DRAIN/DRAINED protocol semantics.
The caller must validate the startup handshake before calling `markReady()`.
The JSONL frame reader/writer enforce framing shape and byte limits, not JSON
syntax or canonical JSON Schema validity.

The launcher does not invoke a shell, download artifacts, or execute package
archives. The process boundary is not a malicious-code sandbox. The host must
supply an operator-approved executable and apply OS/container isolation where
untrusted code is involved.

The stderr buffer is sensitive operator diagnostics. Never forward snapshots
to workflow callers or include them in protocol error messages. Process waits,
graceful termination, forced termination, and pump joins are bounded by the
operator-supplied configuration.
