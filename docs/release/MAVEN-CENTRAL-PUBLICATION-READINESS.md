# Maven Central publication readiness audit

> Status: partially unblocked; Apache License 2.0 is selected and recorded. Maven Central publication remains blocked pending publisher metadata, artifact scope, release automation and protected credentials.

## Executive finding

Wayang Core is not currently ready to publish a Maven Central release. The root POM is `tech.kayys.wayang:wayang-core-parent:0.1.0-SNAPSHOT`; the repository has no `LICENSE` or `NOTICE` file in its tracked root, no release/publishing workflow, no Central Publisher Maven plugin configuration, and no GitHub release. The POM also lacks the project metadata required for a credible public release: project URL, license declaration, developer identity, and SCM connection/developer-connection/tag.

The repository README explicitly says the Maven artifacts are not yet released. Do not let Wayang or Console consume a snapshot as if it were a stable published contract.

## Source-backed findings

| Area | Current state | Consequence |
|---|---|---|
| Coordinates/version | `tech.kayys.wayang:wayang-core-parent:0.1.0-SNAPSHOT` | No immutable release coordinate exists yet. |
| Modules | Parent reactor contains model, plugin-manifest, plugin-package, plugin-package-testkit, and worker-process modules. | Decide which modules are public runtime artifacts and which are test-only before publishing the reactor. |
| License | Apache License 2.0 selected; canonical `LICENSE` text added and parent POM declares the license. No `NOTICE` file is currently present. | License decision is recorded; review third-party attribution obligations before adding a NOTICE file. |
| POM metadata | Parent POM now includes project URL, Apache-2.0 license metadata and SCM connection/developer-connection/URL. Developer identity metadata is still absent. | Add a developer block only after the owner confirms the exact legal/project identity and contact details. |
| Release plugins | No `central-publishing-maven-plugin`, sources/javadoc attachment, or signing configuration found in the root POM. | A release profile and repeatable publication workflow still need design and verification. |
| Workflow | `.github/workflows/maven.yml` verifies the Maven reactor and schemas on pushes/PRs; it does not publish. | Publication should be a separate protected release workflow, not part of ordinary CI. |
| GitHub Releases | The repository's releases endpoint returned an empty list during this audit. | No existing release/tag process was available to reuse. |
| Consumer proof | No published Core artifact or Wayang/Console consumer build against one was found in this audit. | A publication alone is not consumer compatibility evidence. |

## Required owner decisions before implementation

1. **License:** choose the project license and add the full corresponding `LICENSE` text. Do not infer Apache-2.0 or another license from dependency choices or ecosystem convention.
2. **Publisher identity:** confirm the legal/project developer name, organization URL, and contact metadata appropriate for the public POM. Do not invent a personal or corporate identity.
3. **Artifact publication scope:** decide whether `wayang-core-plugin-package-testkit` is published to Central or remains test-only; review all transitive dependency scopes and API surfaces for every published module.
4. **Release versioning:** choose the first release version and tag convention; preserve a single aligned reactor version and ensure the tag's POMs are non-SNAPSHOT.
5. **Credentials and signing:** provision Sonatype Central Portal user-token secrets and a signing key/passphrase in the repository's protected release environment. Never put credentials or private keys in repository files.

## Recommended implementation once decisions are confirmed

- Keep parent POM metadata complete: project URL, Apache-2.0 license and SCM are now recorded; add developer metadata only after owner confirmation. Preserve the current Java 17 baseline.
- Attach source and Javadoc JARs for every published module; make Javadoc generation part of release verification so missing public API documentation is fixed before deployment.
- Configure artifact signing only in an explicit release profile, not ordinary `mvn verify`.
- Use Sonatype's current `central-publishing-maven-plugin` with a server ID mapped to protected GitHub Actions secrets. Do not use the retired OSSRH deployment flow.
- Keep ordinary PR CI non-publishing. A protected release workflow should require a version/tag match, run the full reactor and schema checks, stage/sign artifacts, upload to Central, and wait for Central validation/publication as explicitly approved by maintainers.
- Produce a release manifest containing module coordinates, checksums, source revision, JDK/Maven versions, SBOM/provenance references, and supported consumer matrix.
- Verify the published artifact can be resolved from Maven Central in clean Wayang and Console builds. Record exact artifact versions and test results before marking Core consumable.

## Validation boundary

This audit does not change the POM, choose a license, create signing material, configure repository secrets, publish any artifact, or claim that Maven Central has approved the namespace. Those require explicit project-owner decisions and repository/account setup.

## References

- [Sonatype: Publishing by using the Maven plugin](https://central.sonatype.org/publish/publish-portal-maven/) — current Central Publisher Maven plugin, credentials, staging, validation and optional auto-publish.
- [Sonatype: Central Publisher Portal guide](https://central.sonatype.org/publish/publish-portal-guide/) — namespace verification and publication lifecycle.
- [GitHub: Publishing Java packages with Maven](https://docs.github.com/en/actions/tutorials/publish-packages/publish-java-packages-with-maven) — release-triggered CI and secrets patterns; use current Sonatype Portal instructions rather than legacy OSSRH examples.

## Acceptance criteria

- [x] Project owner selects Apache License 2.0; canonical license text and parent POM declaration are committed.
- [ ] Project owner confirms publisher/developer metadata and release coordinates.
- [ ] Public artifact set and testkit publication policy are approved.
- [ ] POM metadata, source/Javadoc attachments and release-only signing are verified locally.
- [ ] Protected release workflow is tested without exposing secrets and does not publish from pull requests.
- [ ] First release is validated in Central Portal and resolves from Maven Central.
- [ ] Wayang and Console build/test against the exact published release.