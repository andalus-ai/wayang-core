# Wayang Core

Shared, versioned contracts and reusable libraries for the Wayang ecosystem.

This repository is the dependency foundation for:

- [Wayang](https://github.com/andalus-ai/wayang): Studio-facing authoring, validation, compilation, packaging, runtime integration, and local plugin execution.
- [Wayang Console](https://github.com/andalus-ai/wayang-console): standalone management/control plane for Wayang runtime fleets, deployments, and central plugin governance.

Wayang Core is a library and contract repository. It is **not** a workflow engine, runtime distribution, Studio, Console server, plugin marketplace, or deployment control plane.

## Ownership boundaries

| Concern | Owner |
|---|---|
| Stable component, node, connector, extension, and plugin contracts | Wayang Core |
| Portable schemas, manifests, protocol definitions, compatibility rules | Wayang Core |
| Reusable SDK primitives and contract test fixtures | Wayang Core |
| Workflow authoring, BPMN/DMN/EIP/agent composition, validation and compilation | Wayang |
| Runtime execution adapters, placement decisions, embedded plugin loading, worker hosting | Wayang |
| Runtime enrollment, fleet registry, deployment orchestration, central plugin approval/distribution, audit and digital-twin projections | Wayang Console |
| Durable workflow execution and run lifecycle | Gamelan |
| Agent execution and agent lifecycle | Andalus |

## Dependency direction

Wayang Core has no dependency on Wayang, Wayang Console, Gamelan, Andalus, Numou, Quarkus, a database, or a specific transport implementation.

Wayang and Wayang Console depend on compatible published Core artifacts. Core must never depend back on either application. Runtime and Console may implement different adapters for the same contract.

## Initial contract families

1. **Component model** — stable component identity, semantic version, kind, ports, configuration schema, capabilities, dependencies, and presentation-neutral metadata.
2. **Plugin model** — plugin identity, publisher, plugin/API compatibility, contributed component inventory, dependency declarations, permissions, provenance, and lifecycle capability declarations.
3. **Extension SPI** — Java extension points for trusted in-process implementations. The SPI is not itself a sandbox or a remote execution protocol.
4. **Portable manifests and schemas** — JSON Schema and language-neutral data definitions usable by Java, Flutter, Python, Go, and external tooling.
5. **Management and worker protocol contracts** — versioned wire schemas for runtime registration/inventory/commands and component worker invocation where appropriate.
6. **Compatibility and conformance** — compatibility policy, test fixtures, and testkit utilities for implementers.

## Design rules

- Keep public contracts transport-neutral unless the artifact is explicitly a protocol module.
- Keep domain contracts free of Quarkus, persistence, UI framework, and vendor-specific types.
- Use stable namespaced IDs and explicit semantic versions; never use Java class names as public component identity.
- Separate metadata discovery from executable code loading.
- A plugin package may contribute many components, nodes, connectors, triggers, providers, schemas, and UI metadata.
- A node is a workflow-facing representation; it is not necessarily a separate executable component.
- A connector is an integration implementation; it is not synonymous with a plugin.
- Treat manifests, package contents, and remote worker responses as untrusted input.
- Keep permissions explicit and least-privilege. A manifest declaration is not an authorization grant.
- Do not imply that dynamic JVM loading works in Quarkus native images or that classloader unload is guaranteed.
- Remote execution requires language-neutral serialization, authentication, deadlines, cancellation, idempotency, bounded payloads, error mapping, and compatibility negotiation.
- Preserve engine neutrality: Gamelan and Andalus are adapters/integrations, not dependencies of the shared component model.
- Keep Community deployments complete and usable without Wayang Console or Numou.

## License

Wayang Core is licensed under the [Apache License, Version 2.0](LICENSE). The Maven parent POM declares the same license for published artifact metadata. Third-party dependency licenses and notices remain subject to their respective terms.

## Repository status

This repository has just been initialized as the shared architecture and contract boundary. The documents describe the intended target and migration plan. They do not claim that all listed APIs, Maven artifacts, protocol schemas, or SDKs have been implemented or released.

Start with [architecture](docs/ARCHITECTURE.md), [module strategy](docs/MODULE-STRATEGY.md), and [roadmap](docs/ROADMAP.md).


## First implementation slice

The initial Maven reactor contains `wayang-core-model`, a Java 17, JDK-only production artifact. It provides immutable namespaced IDs, SemVer values, open component-kind tokens, component ports and descriptors, execution capability declarations, plugin dependencies and plugin descriptors.

The model deliberately does not implement manifest parsing, JSON serialization, signature verification, permission enforcement, plugin installation, runtime discovery or execution placement. Those belong to schema/tooling or host applications. Existing Wayang and Console contracts remain authoritative until compatibility fixtures and consumer migration are complete.

Build locally with:

```bash
mvn --batch-mode verify
```

The Maven CI workflow runs the same verification on pushes and pull requests.


## Schemas and compatibility

The existing Wayang plugin manifest is preserved at [schemas/plugin-manifest/v1](schemas/plugin-manifest/v1/schema.json) as a JSON Schema 2020-12 compatibility baseline. Positive and negative golden fixtures are validated in CI. The separate [Core component descriptor schema](schemas/component-descriptor/0.1/schema.json) is experimental and is not yet the canonical JSON serialization of any existing Wayang Java class.

See [schema governance](docs/schemas/SCHEMA-GOVERNANCE.md) before changing a schema or fixture.

## Interim Maven package distribution

The selected interim artifact channel is **GitHub Packages** at
`https://maven.pkg.github.com/andalus-ai/wayang-core`. A published GitHub Release
triggers the dedicated publication workflow after the complete Maven and schema CI
workflow succeeds. Release tags must use `v<root-POM-version>`, and the root and
all module parent versions must match and be non-SNAPSHOT.

The production artifacts are:

- `tech.kayys.wayang:wayang-core-model`
- `tech.kayys.wayang:wayang-core-plugin-manifest`
- `tech.kayys.wayang:wayang-core-plugin-package`
- `tech.kayys.wayang:wayang-worker-process`

`wayang-core-plugin-package-testkit` remains in the reactor for tests and publisher
conformance, but is explicitly excluded from deployment.

### Consuming from Maven

Add the GitHub Packages repository to the consuming project's POM:

```xml
<repositories>
  <repository>
    <id>github</id>
    <url>https://maven.pkg.github.com/andalus-ai/wayang-core</url>
  </repository>
</repositories>
```

Configure matching credentials in `~/.m2/settings.xml` (never commit a token):

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>${env.GITHUB_ACTOR}</username>
      <password>${env.GITHUB_TOKEN}</password>
    </server>
  </servers>
</settings>
```

The intended package visibility is **public**. After the first successful release
creates the package, set its GitHub Packages visibility to Public in the package's
settings and verify anonymous package-page visibility. This visibility change is a
one-time owner/admin action; the release workflow deliberately does not request
organization/package administration permissions.

For local or cross-repository Maven consumption, use a GitHub personal access token
(classic) with `read:packages`, or grant the consuming repository access to the
package and use its workflow `GITHUB_TOKEN`. GitHub Packages requires authentication
for Maven downloads, including public packages; public visibility makes the package
page and metadata public, not anonymous Maven dependency resolution. The publishing workflow uses the
repository-scoped `GITHUB_TOKEN` with `packages: write`; no long-lived publish
token is stored as a secret.

GitHub Packages is an interim distribution channel, not a claim that the artifacts
are stable or that Wayang/Console compatibility has been verified. Maven Central
remains a future option without changing Maven coordinates.
