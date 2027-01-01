# Releasing

A release publishes `http4k-openapi-kotlinx` (module `http4k`), `http4k-openapi-kotlinx-core` (module `core`) and
`http4k-api-extras` (module `filters`) to Maven Central, and nothing else. `linkage-check` is never published. The steps
use `0.1.0` as the version and a Unix shell (Git Bash on Windows) with `gpg` and the `jar` tool of JDK 21 on the path.

## Prerequisites

- The `io.github.mrlarkyy` namespace is verified in the [Central Portal](https://central.sonatype.com/).
- A PGP key whose public part is on a key server that Central reads, such as `keyserver.ubuntu.com`.
- Before the first publish, the content of the `core` artifact is settled. The module has no classes yet, so it would
  ship as an empty jar, and a published version cannot be replaced.

## Steps

1. Open the release pull request and set `version` in `gradle.properties` to `0.1.0`. The status and install text of
   the README, `samples/kotlin` and `release-check` still name the previous version: `0.1.0-SNAPSHOT` before the first
   release, afterwards the version of the last `v*` tag. Find these places with
   `git grep -nF <previous version> -- README.md samples release-check` and set them to `0.1.0` too. For the first
   release, also remove from the README that no artifact is on Maven Central and the paragraph about
   `publishToMavenLocal`, also the sentence under Filters that points to it.
2. In the same pull request, turn Unreleased in `CHANGELOG.md` into `## [0.1.0] - <date of publishing>` and add a new
   Unreleased section above it. Entries about modules that are not published (the Gradle plugin, marked
   "not published yet") stay in the new Unreleased section. Update the links at the end:

   ```markdown
   [Unreleased]: https://github.com/MrLarkyy/http4k-openapi-kotlinx/compare/v0.1.0...HEAD
   [0.1.0]: https://github.com/MrLarkyy/http4k-openapi-kotlinx/releases/tag/v0.1.0
   ```

3. Check the API baseline: `./gradlew apiCheck` must be green. The files in `core/api`, `http4k/api` and `filters/api`
   of the tagged commit are the baseline of this version. For later releases, choose the version from
   `git diff v<previous> -- core/api http4k/api filters/api`.
4. Merge the pull request. Build the merged commit from a clean checkout:

   ```bash
   ./gradlew build
   ```

5. Export the signing key in this shell only. The key comes from `gpg` and the password from a silent prompt, so
   that neither is typed on a command line or written to a file:

   ```bash
   export SIGNING_KEY="$(gpg --armor --export-secret-keys <key-id>)"
   read -rs SIGNING_PASSWORD && export SIGNING_PASSWORD
   ```

6. Publish the libraries to `build/release-repository`. Name their modules, so that no other module is published;
   `--no-daemon` keeps the key out of a Gradle process that outlives the command:

   ```bash
   rm -rf build/release-repository
   ./gradlew --no-daemon --no-configuration-cache \
       :core:publishAllPublicationsToReleaseRepository \
       :http4k:publishAllPublicationsToReleaseRepository \
       :filters:publishAllPublicationsToReleaseRepository
   unset SIGNING_KEY SIGNING_PASSWORD
   ```

7. Test the published artifacts as a user gets them:

   ```bash
   ./gradlew -p release-check test
   ```

8. Every `.jar`, `.pom` and `.module` file needs a signature; the first command must print nothing. Then remove the
   repository metadata and zip the directory:

   ```bash
   find build/release-repository \( -name '*.jar' -o -name '*.pom' -o -name '*.module' \) |
       while read -r file; do [ -f "$file.asc" ] || echo "unsigned: $file"; done
   find build/release-repository -name 'maven-metadata.xml*' -delete
   jar --create --no-manifest --file build/release-bundle.zip -C build/release-repository .
   ```

9. Upload `build/release-bundle.zip` in the Central Portal and wait for the state `VALIDATED`. Then, in this order:
   tag the commit `v0.1.0` and push the tag, press Publish in the Portal, and create the GitHub release from the
   changelog entry. A published version cannot be replaced or removed; a mistake needs a new version.
10. Open a follow-up pull request that sets `version` in `gradle.properties` to the next `-SNAPSHOT`, and change
    nothing else: the README, `samples/kotlin` and `release-check` keep naming the released version. The samples in
    this build use the working tree whatever version they name.
