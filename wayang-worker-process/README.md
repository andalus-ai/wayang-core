# Worker process transport module

This module contains the first implementation slice of the experimental local
worker-process transport. It is intentionally independent of Quarkus, Jackson,
and the core model.

## Current scope

- Bounded UTF-8 JSONL frame reading with LF and interoperable CRLF input.
- LF-only frame writing with bounded UTF-8 output.
- Strict rejection of blank, unterminated, malformed UTF-8, BOM, multiline,
  non-object-shaped, and oversized frames.
- No JSON parsing, schema validation, process launch, lifecycle management,
  retry policy, or sandboxing yet.

The protocol codec is a later layer. It must parse and validate the canonical
worker protocol schemas; these framing primitives must not become a second
logical protocol model.
