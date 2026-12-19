# ADR-0006: Typed plugin contribution inventory

- Status: Proposed / experimental contract
- Date: 2026-12-17
- Decision owners: Wayang Core contract maintainers

## Context

The legacy Wayang plugin manifest v1 requires a non-empty list of runtime components. That shape cannot accurately describe UI-only editor contributions, backend-only services that are not components, or a full-stack package that combines Studio and runtime capabilities. Existing Wayang also has distinct trusted JVM SPIs for runtime extensions and authoring node descriptors; a package declaration must not collapse those host mechanisms.

Core must remain host-neutral, Java 17-compatible, and independent of Wayang runtime, Studio, Console, and marketplace services.

## Decision

1. Preserve plugin manifest v1 and its legacy identifier grammar unchanged.
2. Add an experimental v2 manifest schema with an explicit contribution inventory.
3. Model each contribution with a stable ID, independent SemVer, open-vocabulary kind token, declared consumer surface (`studio` or `runtime`), optional target ID, and namespaced descriptive metadata.
4. Keep contribution kinds open so new kinds can be introduced without enum ABI changes. A kind's surface is explicit and validated; hosts must not infer execution behavior from a string.
5. Derive `UI_ONLY`, `BACKEND_ONLY`, and `FULL_STACK` package profiles from the inventory's declared surfaces. These profiles describe package shape only; they are not deployment profiles.
6. Keep kind-specific contracts separate. The inventory is a package-level index, not a generic replacement for component, node, connector, validator, migration, editor, or deployment-artifact descriptors.
7. Treat declarations as metadata only. Trust, signatures, artifact provenance, permission grants, activation, class loading, lifecycle, and rollback remain separate contracts.

## Consequences

- UI-only and backend-only packages no longer need to fabricate runtime components to satisfy the manifest shape.
- A full-stack package can declare both Studio and runtime contributions while consumers resolve only the contribution families they support.
- Existing v1 manifests and consumers remain unchanged.
- The Core `PluginDescriptor` record is not widened in this slice, avoiding a source-breaking record-constructor change. A parser/adapter and Wayang consumer integration are subsequent work.
- The current model is experimental until schema validation, package parsing, consumer mapping, compatibility fixtures, and release pipeline integration are complete.

## Deferred

- Kind-specific descriptor contracts and author SDK.
- Artifact references, digests, signatures, provenance, and dependency closure.
- Lifecycle capabilities (install, configure, start, stop, upgrade, rollback).
- Permission request/grant and policy evaluation.
- Host-specific discovery/activation adapters and marketplace workflows.
