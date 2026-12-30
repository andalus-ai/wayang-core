# Maven Central publication readiness audit

> Status: Apache License 2.0 is selected. GitHub Packages is the interim Maven distribution channel; Maven Central publication is deferred until public release metadata and consumer verification are ready.

## Executive finding

Wayang Core is not currently ready for Maven Central. The root POM remains `tech.kayys.wayang:wayang-core-parent:0.1.0-SNAPSHOT`. Apache License 2.0, project URL, SCM metadata and the canonical `LICENSE` are now present. The immediate delivery path is GitHub Packages, configured at `https://maven.pkg.github.com/andalus-ai/wayang-core`; a published GitHub Release will be the only publication trigger after the full reusable Maven/schema CI workflow succeeds. No artifact has been published yet.

The repository README explicitly says the Maven artifacts are not yet released. Do not let Wayang or Console consume a snapshot as if it were a stable published contract.

## Source-backed findings

| Area | Current state | Consequence |
|---|---|---|
| Coordinates/version | `tech.kayys.wayang:wayang-core-parent:0.1.0-SNAPSHOT` | No immutable release coordinate exists yet. |
| Modules | Parent reactor contains model, plugin-manifest, plugin-package, plugin-package-testkit, and worker-process modules. The testkit now sets `maven.deploy.skip=true`. | Four production modules are configured for deployment; the publisher testkit remains buildable/testable but is excluded. |
| License | Apache License 2.0 selected; canonical `LICENSE` text added and parent POM declares the license. No `NOTICE` file is currently present. | License decision is recorded; review third-party attribution obligations before adding a NOTICE file. |
| POM metadata | Parent POM now includes project URL, Apache-2.0 license metadata and SCM connection/developer-connection/URL. Developer identity metadata is still absent. | Add a developer block only after the owner confirms the exact legal/project identity and contact details. |
| Release plugins | Maven Deploy Plugin 3.1.3 is configured with `deployAtEnd=true`; GitHub Packages is declared in `distributionManagement`. No Central Publisher plugin or signing profile is configured. | GitHub Packages publication is configured; Maven Central signing and publication remain deferred. |
| Workflow | `.github/workflows/maven.yml` is reusable and continues to run the full Maven reactor/schema checks on three operating systems. `.github/workflows/publish-github-packages.yml` runs only for published GitHub Releases and requires CI success, a non-SNAPSHOT version, matching `v<version>` tag and aligned module parent versions. | PR CI never publishes; only the separate least-privilege release job has `packages: write`. |
| GitHub Releases | No published release was available when this implementation was prepared. | The workflow is configured but remains unexercised until a versioned release is created. |
| Consumer proof | No published Core artifact or Wayang/Console consumer build against one was found in this audit. | A publication alone is not consumer compatibility evidence. |

## Required owner decisions before implementation

1. **Release versioning:** choose the first non-SNAPSHOT release version, update the root and every module parent version together, and create a matching `v<version>` GitHub Release. The workflow fails closed on a mismatch.
2. **Package visibility (decision recorded):** the owner selected public visibility. After the first successful release creates the package, an owner/admin must set it to Public in GitHub Packages settings and verify the public package page. The release workflow intentionally does not request package-administration permissions.
3. **Consumer verification:** configure Wayang and Console with authenticated GitHub Packages Maven access, then run clean builds against the exact published coordinates. Do not claim compatibility before those builds pass.
4. **Future Maven Central metadata:** before a Central release, confirm the exact publisher/developer identity and contact metadata; do not invent a personal or corporate identity.

## Interim GitHub Packages implementation

- The root POM declares the GitHub Packages Maven repository with server ID `github`; the workflow uses `actions/setup-java` to create matching Maven credentials from `GITHUB_ACTOR` and the repository-scoped `GITHUB_TOKEN`.
- The publication workflow is triggered only by a published GitHub Release. It calls the existing full Maven/schema workflow as a reusable prerequisite, then validates that the release tag is exactly `v<root-POM-version>`, that the version is non-SNAPSHOT, and that all module parent versions match.
- The workflow grants `packages: write` only to the publish job. It does not run for pull requests and stores no long-lived publish token.
- The testkit module remains in the reactor but is excluded from deployment through `maven.deploy.skip=true`. The production artifacts are model, plugin-manifest, plugin-package and worker-process.
- GitHub Packages supports Maven SNAPSHOT versions, but this workflow intentionally publishes only immutable non-SNAPSHOT release versions. Do not create a release until the POM version/tag are aligned.
- The owner-selected target visibility is public. GitHub Packages visibility must be changed to Public in package settings after the first successful publication creates the package; this is an owner/admin action and is not part of the least-privilege release workflow.
- Maven consumers must still authenticate to GitHub Packages, even for a public package. For local/cross-repository use, a personal access token (classic) with `read:packages` is required unless the consuming repository has been granted package access and can use its own workflow token.
- The GitHub Packages workflow is configured but not yet exercised; no package publication or Wayang/Console consumer compatibility is claimed.
- Keep Maven Central as a later distribution option. Add developer metadata, source/Javadoc attachments, release-only signing and Sonatype Central Publisher configuration only when the project owner approves a public Central release.

## Validation boundary

This audit does not publish any artifact, prove package visibility/access settings, or claim Wayang/Console consumer compatibility. GitHub Packages publication requires a published non-SNAPSHOT release whose tag and all module parent versions match. Maven Central remains deferred; no Sonatype credentials or signing material have been configured.

## References

- [Sonatype: Publishing by using the Maven plugin](https://central.sonatype.org/publish/publish-portal-maven/) — current Central Publisher Maven plugin, credentials, staging, validation and optional auto-publish.
- [Sonatype: Central Publisher Portal guide](https://central.sonatype.org/publish/publish-portal-guide/) — namespace verification and publication lifecycle.
- [GitHub: Working with the Apache Maven registry](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-apache-maven-registry) — authentication, repository URL and SNAPSHOT support.
- [GitHub: Publishing Java packages with Maven](https://docs.github.com/en/actions/tutorials/publish-packages/publish-java-packages-with-maven) — GitHub Actions permissions and `GITHUB_TOKEN` publication pattern.

## Acceptance criteria

- [x] Project owner selects Apache License 2.0; canonical license text and parent POM declaration are committed.
- [x] Apache License 2.0, project URL, SCM metadata and GitHub Packages distribution URL are declared.
- [x] Production module set is explicit; publisher testkit is excluded from deployment.
- [x] PR CI and release publication are separate; release publication depends on full reusable Maven/schema CI and has narrowly scoped `packages: write`.
- [ ] First non-SNAPSHOT release is published to GitHub Packages with a matching `v<version>` tag.
- [ ] Wayang and Console resolve and build/test against the exact published GitHub Packages artifacts.
- [x] Owner selects public package visibility; set it to Public after first publication and verify the package page.
- [ ] Grant cross-repository package read access and verify authenticated Maven resolution.
- [ ] Revisit Maven Central after publisher identity, source/Javadoc, signing and Central Portal setup are approved.