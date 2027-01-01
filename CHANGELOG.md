# Changelog

All notable changes to this project are documented in this file. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Changes are listed under Unreleased until they are released, grouped as Added, Changed, Deprecated, Removed, Fixed
and Security. Entries are written for users of the library and name every breaking change.

## [Unreleased]

### Added

- Module `filters` (artifact `http4k-api-extras`) for http4k server filters, independent of the OpenAPI modules; not
  published yet.
- In `filters` (not published yet): RFC 9457 problem details. `ProblemDetailsFilter` turns unhandled exceptions into
  `application/problem+json` without internal messages (lens failures on the request into 400 or 415 naming the parameter), with
  custom `ProblemMapper`s and an `onUnhandled` hook; `ProblemErrorResponseRenderer` renders the errors and unknown
  paths of an http4k contract the same way.
- In `filters` (not published yet): `IdempotencyFilter` runs a request with an `Idempotency-Key` header once per client
  and replays the stored response to repeats; it answers conflicts, reused keys and exceeded limits with problem
  details. Responses are kept in a pluggable `IdempotencyStore`; `InMemoryIdempotencyStore` is bounded by entries and
  bytes.
- In `filters` (not published yet): `RequestIdPropagation` keeps the valid `X-Request-Id` of an incoming request or
  generates one, echoes it in the response and, with its client filter, forwards it on outgoing requests.
- In `filters` (not published yet): `ConditionalRequestFilter` answers `If-None-Match` and `If-Match` preconditions
  (RFC 9110) with 304 or 412; a write with a precondition that does not hold does not reach the handler.
- A usage guide in the README with tested code examples, and a Kotlin and a Java sample under `samples/`.
- `http4k-openapi-kotlinx` and `http4k-openapi-kotlinx-core` come with a sources jar and a Javadoc jar. The Javadoc
  jar holds the README; the KDoc is in the sources jar.
- `KotlinxApiRenderer`, an http4k `ApiRenderer` that builds the `components/schemas` of `@Serializable` request and
  response examples from their kotlinx.serialization descriptors. Use one renderer per contract.
  - Classes and objects with primitive (with `format`), enum, nested class (as `$ref`) and sealed or open polymorphic
    (`oneOf` with a `discriminator`) properties, nullable ones in the form of the document's OpenAPI version.
  - Lists and sets as `array`s, maps with primitive or enum keys as `object`s with `additionalProperties`, recursive
    types referring to their own schema.
  - Optional properties are not `required`; their constant default values, read from the body's example, are written as
    `default`. A default that may depend on another value of the object, also on one inside a value that is `null`,
    empty or left out in the example, or that differs between two objects of the example, is not written. Neither is
    that of a property without which an object of the example, keeping its other values, is rejected.
  - Instantiations of a generic class or generic sealed type get their own schemas, named after their element types
    when there are several. A type argument that the Kotlin compiler drops (described as `kotlin.Unit`) accepts any
    JSON.
  - A list, set or array of one class as a body example is an `array` of its schema, without a discriminator also when
    that class is a subtype of a sealed or open hierarchy.
  - Types that refer back to a type renamed by a definition id are called `<id>_<Name>`.
  - `SchemaLimits` (a constructor argument) bounds nesting and the number of schemas.
  - Schemas of webhook bodies that http4k 6.0.0.0 leaves out of `components/schemas` are added.
  - The `"description": null` that http4k 6.0.0.0 writes, for instance for a route without a description, is left out.
  - Several examples of one request body or response give the schema of their type when they have the same one, and
    otherwise an `anyOf` of their schemas, where http4k writes a `oneOf` that the examples can fail. Several examples of
    a form give `"type": "object"` without its fields, where http4k writes an empty `oneOf`.
  - Value classes are rendered as what they wrap, keeping nullability and defaults; `UByte`, `UShort`, `UInt` and
    `ULong` are integers with a `minimum` of 0.
  - Custom serializers that keep one serial name for a nullable and a non-null type give two schemas.
  - The empty `required` list that http4k 6.0.0.0 writes into its own object schemas, such as those of JSON element
    examples, is left out.
  - `SchemaOverrides`, passed to the renderer, gives the schema of a class or serial name, for instance of a contextual
    serializer, a custom serializer or a `JsonElement` type. It can also leave out the `default` of a property, with
    every `default` that holds, or may hold, a value of its class or shows, or may show, the omitted text, or all of
    them.
  - An example whose JSON types contradict its schema, as written by a serializer that differs from its descriptor,
    fails with an `IllegalArgumentException` naming the path instead of giving a wrong schema.
  - Other constructs (`JsonElement` types and contextual serializers without an override, and so on) and polymorphism
    that cannot be described fail with an `IllegalArgumentException` naming the path to the property. A `Json` with a naming strategy or
    `classDiscriminatorMode = ALL_JSON_OBJECTS` is rejected.
  - Two different schemas with one name fail with an `IllegalStateException` when at least one of them comes from this
    renderer. Examples without a class or object descriptor, such as JSON elements, are rendered by http4k.
- Gradle build skeleton with the `core` and `http4k` library modules and a `tests` module, published as
  `io.github.mrlarkyy:http4k-openapi-kotlinx-core` and `io.github.mrlarkyy:http4k-openapi-kotlinx`.
- Supported ranges: Kotlin 2.2+, JVM 21, http4k 6.0.0.0 to 6.61.0.0, kotlinx.serialization 1.8.0 to 1.13.0,
  tested against the lowest, current and newest versions.
- Gradle plugin `io.github.mrlarkyy.http4k-openapi` (Gradle 9.0 and newer, not published yet): the `generateOpenApi`
  task writes the OpenAPI document of the contract that the function named in `http4kOpenApi.contractProvider` returns.
  The function runs in a separate JVM on the project's runtime classpath and in the project directory. The task is
  cacheable; declare files that the function reads as inputs of the task (`inputs.file`).
- The plugin's `checkOpenApi` task, run by `check`: it compares the generated document with the approved one in
  `openapi/baseline.json` (`http4kOpenApi.baselineFile`), lists the changes (at most 1000 of each kind) and fails on
  those that can break a client of the baseline, such as a removed operation, server URL, request property or response
  property or a new required request property. A removed request property counts because a strict server rejects it and
  a lenient one drops it; accept it by updating the baseline. Limitation: while either document holds a reference that
  the check does not follow, such as a `$ref` to another document, a `$dynamicRef` or a `discriminator` without `oneOf`
  or `anyOf`, any change of the document outside `info` fails until the baseline is updated. The comparison runs in a
  separate JVM limited to 2 GiB of heap and 2 minutes. A missing, malformed or oversized baseline, or one that needs
  more than that, fails the task; nothing is read from the network.
- Public API validation with the built-in ABI validation of the Kotlin Gradle plugin (`apiCheck` and `apiDump`,
  aliases of `checkKotlinAbi` and `updateKotlinAbi`), ktlint and a check that `core` stays free of http4k.
- Supported http4k range confirmed as 6.0.0.0 to 6.61.0.0 (the `ApiInfo` constructor changed in 6.54.0.0; the
  library never constructs it); a linkage test checks the http4k and kotlinx.serialization references of the
  `http4k` module against every tested version.
- The linkage test also covers the `core` module and reports members that are no longer accessible.
- Continuous integration on Linux and Windows.
- Golden-file tests that render real http4k contracts, validate them against the OpenAPI 3.0 / 3.1 schemas and
  compare them with approved documents.
- Generated documents are also checked against the OpenAPI 3.2 schema on http4k 6.61.0.0.

[Unreleased]: https://github.com/MrLarkyy/http4k-openapi-kotlinx/commits/main
