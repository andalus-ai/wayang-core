# Worker process transport module

This module contains the experimental local worker-process transport.

## Implemented slices

- Bounded UTF-8 JSONL frame reading and writing.
- Explicit executable/argument launch with an absolute executable path and a
  clean, operator-configured child environment.
- Fixed-capacity stderr diagnostic ring buffer retaining the newest bytes.
- Concurrent stdout frame pump with ordered frame/EOF/failure events and a
  bounded queue; framing failures terminate the stream rather than attempting
  resynchronization.
- Concurrent stderr pump that continuously drains bytes into the bounded
  diagnostic ring.
- A small thread-safe lifecycle state machine for STARTING, READY, DRAINING,
  UNHEALTHY and STOPPED.

## Boundaries

The launcher does not invoke a shell, download artifacts, or execute package
archives. The process boundary is not a malicious-code sandbox. The host must
supply an operator-approved executable and apply OS/container isolation where
untrusted code is involved.

The stderr buffer is intended for bounded operator diagnostics only. Snapshots
may contain sensitive data and must never be copied into workflow outputs or
protocol error messages. The stdout pump only handles transport framing; JSON
parsing and canonical JSON Schema validation belong to a later protocol codec.

The lifecycle state machine records legal state transitions but does not own,
start, terminate, or supervise a process. Startup handshake, invocation
correlation, cancellation, drain protocol, process reaping, retry and remote
transport remain future slices.
