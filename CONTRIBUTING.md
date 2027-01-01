# Contributing

## Build

Use the Gradle wrapper with JDK 21 (a toolchain is resolved automatically if missing):

```bash
./gradlew build
```

`build` compiles, runs ktlint, runs the library tests against the lowest, current and newest http4k and
kotlinx.serialization versions, and checks the public API.

## Style

Formatting is enforced by ktlint (`ktlint_official`). Run `./gradlew ktlintFormat` before committing.

## Versions

All versions live in `gradle/libs.versions.toml`. Raising a `-lowest` entry is a breaking change for
consumers and needs a changelog entry. Library code may only use http4k and kotlinx.serialization API that is
present across the whole supported range; `Http4kLinkageTest` and `FiltersLinkageTest` fail for a member that is
missing or inaccessible. They scan the main classes of `http4k` and, for http4k members, of `filters`; the check lives
in the unpublished `linkage-check` module.

## Public API

The Kotlin Gradle plugin ABI validation guards the public API of `http4k`, `filters` and `gradle-plugin`; the dumps
live in `<module>/api`. `apiCheck` (alias of `checkKotlinAbi`) must stay green and runs as part of `check`. Run
`./gradlew apiDump` (alias of `updateKotlinAbi`) only for a deliberate API change and commit the updated dump
together with a changelog entry.

## Tests

Every change needs tests. Run `./gradlew build` before opening a pull request.

## Speed

Generation has budgets for the reference contract in `http4k/src/test`. Neither check runs as part of `build`:

```bash
./gradlew :http4k:benchmarkTest                 # the time budgets, the tests tagged benchmark
./gradlew :http4k:jmh                           # throughput and allocation, results in http4k/build/reports/jmh
./gradlew :http4k:jmh -PjmhIncludes=firstSchema # only the benchmarks matching a regular expression
```

Compare the JMH results with `http4k/src/jmh/budgets.json`. Numbers from different machines are not comparable.

## Golden files

Generated OpenAPI documents are checked against approved JSON files in `tests/src/test/resources/golden`. A
golden test renders a real http4k `contract { }`, validates the document against the bundled official OpenAPI
3.0, 3.1 or 3.2 schema (nothing is fetched from the network), and compares its canonical form (sorted keys, 2-space
indent, LF) with the approved file.

If a document changes on purpose, rewrite the approved files locally and review the diff like code:

```bash
./gradlew :tests:check -PapproveGolden=true
```

Approving is refused when the `CI` environment variable is set, and it never writes a document that is invalid
or renders differently on a second run. Never edit an approved file by hand. A failing run writes the actual
output to `tests/build/golden-received`. When a version entry legitimately renders differently, approval
writes `<name>.current.json` or `<name>.newest.json` next to the shared file, only while that entry differs.
If the lowest version cannot render a document (OpenAPI 3.2), `<name>.current.json` has no shared file.

### Known http4k rendering defects

`Http4kRenderingDefectsTest` pins these; it fails when an http4k version in the matrix changes one of them, and
this list changes with it.

| Defect | http4k | OpenAPI | Effect | Avoid it in a fixture |
| --- | --- | --- | --- | --- |
| Object schemas built by http4k carry `"required": []` | 6.0.0.0 | 3.0 | invalid document | `KotlinxApiRenderer`, or a body without an example |
| A route without `description` renders `"description": null` | 6.0.0.0 | 3.0, 3.1 | invalid document | `KotlinxApiRenderer`, or set `description` |
| A route without `returning` renders `"responses": {}` | 6.0.0.0, 6.61.0.0 | 3.0, 3.1, 3.2 | invalid document | declare a response |
| One tag name with two descriptions is listed twice | 6.0.0.0, 6.61.0.0 | 3.0, 3.1, 3.2 | tag names must be unique; the schema does not check it | one description per tag name |
| An example holding an empty list fails with `Cannot use an empty list to generate a schema!` | 6.0.0.0, 6.61.0.0 | 3.0, 3.1, 3.2 | no document | non-empty lists in examples |
| Several examples for one status, or for the request body, render a `oneOf` with one branch per example; http4k's branches require nothing, so they can accept the same value, for one type or different types | 6.0.0.0, 6.61.0.0 | 3.0, 3.1, 3.2 | `oneOf` needs exactly one match, so the examples can fail their own schema; the OpenAPI schema does not check it | `KotlinxApiRenderer`, or one example per status and per request body |
| The example of a number property is rendered as a string (`"1.5"`) | 6.0.0.0, 6.61.0.0 | 3.0, 3.1, 3.2 | example contradicts its schema | `KotlinxApiRenderer`, or a body without an example |

The OpenAPI column lists every affected version; only 6.61.0.0 renders 3.2.

`KotlinxApiRenderer` repairs the document http4k assembles: it leaves out a `description` without a value and empty
`required` lists, and replaces the `oneOf` of several examples of one body with their schema when they share one, and
with an `anyOf` of their schemas otherwise. It rewrites only a union that http4k built from several examples
(`BodyContent.OneOfSchemaContent`); the `oneOf` in the schema of a single example stays. Several web or multipart form
examples of one body are an exception: http4k writes an empty `oneOf` and keeps the forms only in a private member, so
the renderer writes `{"type":"object"}` without fields, which `SeveralFormExamplesTest` pins.

Every golden document is validated, so an invalid rendering cannot be approved. `KotlinxApiRenderer` builds
schemas only for examples it can read a class or object descriptor from; all other examples are delegated to http4k
and keep its behaviour.

Fixtures must link on every matrix entry: create tags with `RouteTags.of` (the constructor of http4k's `Tag`
changed between 6.0.0.0 and 6.61.0.0) and declare bodies with `Body.auto` lenses.

## Releasing

To publish a version to Maven Central, follow [RELEASING.md](RELEASING.md).
