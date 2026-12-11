# Worker process transport module

This module contains the experimental local worker-process transport.

## Implemented slices

- Bounded UTF-8 JSONL frame reading and writing.
- Explicit executable/argument launch with an absolute executable path.
- Clean environment construction: inherited environment variables are removed;
  only operator-configured entries are passed to the child.
- Fixed-capacity stderr diagnostic ring buffer retaining the newest bytes.

## Boundaries

The launcher does not invoke a shell, download artifacts, or execute package
archives. The process boundary is not a malicious-code sandbox. The host must
supply an operator-approved executable and apply OS/container isolation where
untrusted code is involved.

The stderr buffer is intended for bounded operator diagnostics only. Snapshots
may contain sensitive data and must never be copied into workflow outputs or
protocol error messages.

The module still does not implement JSON parsing/schema validation, startup
handshake, invocation correlation, cancellation, drain, process supervision,
retry, or remote transport.
