# Plugin manifest v2

Plugin manifest v2 adds an explicit, versioned contribution inventory. It is additive to the contract family: the v1 schema and its legacy identifier grammar remain unchanged.

## Contribution entry

Each contribution declares:
- `id`: stable contribution identity.
- `version`: semantic version of that contribution contract.
- `kind`: open vocabulary token (for example `runtime.component`, `runtime.executor`, `authoring.capability-pack`, `authoring.node-descriptor`, `studio.editor`, `studio.inspector`, `studio.navigation`, `studio.template`, `runtime.connector`, `runtime.connector-collection`, `runtime.validator`, `runtime.migration`, or `runtime.deployment-artifact`).
- `surface`: `studio` or `runtime`, identifying the consumer contract family.
- `target` (optional): namespaced ID of the contribution target.
- `metadata` (optional): namespaced, string-valued descriptive metadata.

The kind vocabulary is intentionally open. Hosts must ignore or report unsupported kinds according to their compatibility policy; they must not guess an implementation from a kind string.

## Package shape

The Core model derives package shape from contribution surfaces:
- Studio-only contributions → `UI_ONLY`
- Runtime-only contributions → `BACKEND_ONLY`
- Both surfaces → `FULL_STACK`

This is descriptive packaging metadata, not a runtime deployment profile and not proof that the package contains every artifact needed to execute. A plugin may be composed from UI-only, backend-only, or full-stack contributions. A host may resolve and deploy only the subset it supports.

## Security and activation boundary

A manifest is a declaration, not a trust decision. Contribution metadata does not:
- load Java classes or execute scripts;
- grant requested permissions;
- install or activate artifacts;
- authorize network, filesystem, secret, or tenant access;
- imply that an artifact is signed, verified, or compatible.

Artifact location, digest verification, signature policy, permission approval, class loading, lifecycle, and rollback remain separate contracts and must be designed explicitly.

## Compatibility

- `schemas/plugin-manifest/v1/schema.json` is unchanged.
- v2 uses `apiVersion: "2.0"` and its own schema ID.
- v2 accepts both legacy dotted/hyphenated IDs and the explicit namespace-colon form supported by Core `NamespacedId`.
- Existing v1 manifests are not silently upgraded or reinterpreted.
- The current Core `PluginDescriptor` record remains source-compatible; parsing and conversion of v2 manifests into a complete plugin descriptor is a subsequent integration slice.
