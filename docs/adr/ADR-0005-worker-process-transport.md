# ADR-0005: Local worker process transport framing and supervision

- Status: Proposed
- Date: 2026-12-10
- Decision owners: Wayang Core and Wayang maintainers

## Context

ADR-0004 and the experimental worker protocol v1 schemas establish a transport-neutral logical invocation contract and select a supervised local child process for the first JDK 21 host to JDK 25 worker proof. Exact framing and lifecycle behavior must be specified before implementation so worker implementations do not invent incompatible pipe protocols.

## Decision

Adopt the experimental JSON Lines process binding documented in Worker process transport v1:

1. UTF-8, one JSON object per LF-terminated line; stdout is protocol-only and stderr is diagnostics-only.
2. HELLO / READY handshake validates the existing worker-description schema before dispatch.
3. Host sends INVOKE frames containing the existing logical request and receives one RESULT frame containing the existing logical response.
4. v1 is single-flight and sequential. Multiplexing, streaming and suspension are out of scope.
5. Cancellation uses a CANCEL control frame followed by a bounded cooperative grace period and process termination if needed.
6. Shutdown uses DRAIN / DRAINED, followed by bounded process exit and forced termination if required.
7. Enforce byte limits before parsing, bounded stderr retention, independent lifecycle timeouts, executable allowlisting and a minimal environment.
8. Process exit or transport loss after invocation may have started is an unknown outcome, not proof that the operation failed without side effects.

Initial proof defaults are 64 KiB for each request, response and worker-description frame, 64 KiB retained stderr, and one in-flight invocation. Host policy may impose smaller limits. Worker-advertised limits never override host limits.

## Consequences

- Logical schemas can be reused by a future transport without importing process concerns into Core model types.
- A persistent process can serve sequential requests, avoiding mandatory startup for every invocation.
- Single-flight v1 keeps cancellation, correlation and failure handling simple; concurrency can initially use multiple supervised processes.
- The binding is not a malicious-code sandbox. OS/container controls, executable provenance and secret brokering remain deployment responsibilities.
- The frame envelope is experimental and requires review before implementation or release.

## Rejected alternatives

- One process per invocation: simpler cleanup but incurs repeated startup cost; persistent single-flight sessions are the initial default.
- Multiplexed requests: adds pending-call, ordering, cancellation and failure complexity before a concrete concurrency requirement exists.
- Native gRPC now: premature for the first local JDK boundary and adds service/network/authentication concerns not needed for the proof.
- Shell command strings: rejected because of command-injection and quoting hazards; use an explicit executable and argv.

## Implementation gates

- Add machine-readable frame schemas and golden frame fixtures.
- Implement a process adapter outside the neutral Java 17 model artifact.
- Test bounded framing, handshake, deadlines, cancellation, stderr, drain and process reaping with real child processes.
- Verify host JDK 21 / worker JDK 25 end-to-end before claiming support.
- Keep the in-process executor path and default deployment profile unchanged.
