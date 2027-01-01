# Changelog

All notable changes to this project are documented in this file. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

Changes are listed under Unreleased until they are released, grouped as Added, Changed, Deprecated, Removed, Fixed
and Security. Entries are written for users of the library and name every breaking change.

## [Unreleased]

### Added

- Module `filters`, published as `io.github.mrlarkyy:http4k-api-extras`, for http4k server and client filters, independent of the
  OpenAPI modules.
- In `filters`: RFC 9457 problem details. `ProblemDetailsFilter` turns unhandled exceptions into
  `application/problem+json` without internal messages (lens failures on the request into 400 or 415 naming the parameter), with
  custom `ProblemMapper`s and an `onUnhandled` hook; `ProblemErrorResponseRenderer` renders the errors and unknown
  paths of an http4k contract the same way.
- In `filters`: `IdempotencyFilter` runs a request with an `Idempotency-Key` header once per client
  and replays the stored response to repeats; it answers conflicts, reused keys and exceeded limits with problem
  details. A failed request, by default also one answered with 5xx, 408, 425 or 429, frees its key, so a retry runs it
  again. Responses are kept in a pluggable `IdempotencyStore`; `InMemoryIdempotencyStore` is bounded by entries and
  bytes.
- In `filters`: `RequestIdPropagation` keeps the valid `X-Request-Id` of an incoming request or
  generates one, echoes it in the response and, with its client filter, forwards it on outgoing requests.
- In `filters`: `ConditionalRequestFilter` answers `If-None-Match` and `If-Match` preconditions
  (RFC 9110) with 304 or 412; a write with a precondition that does not hold does not reach the handler.
- A usage guide in the README with tested code examples, and a Kotlin and a Java sample under `samples/`.
- `http4k-openapi-kotlinx` comes with a sources jar and a Javadoc jar. The Javadoc jar holds the README; the KDoc is
  in the sources jar.
- `KotlinxApiRenderer`, an http4k `ApiRenderer` that builds the `components/schemas` of `@Serializable` request and
  response examples from their kotlinx.serialization descriptors. Use one renderer per contract.
  - Classes and objects with primitive (with `format`), enum, nested class (as `$ref`) and sealed or open polymorphic
    (`oneOf` with a `discriminator`) properties, nullable ones in the form of the document's OpenAPI version.
  - Lists and sets as `array`s, maps with primitive or enum keys as `object`s with `additionalProperties`, recursive
    types referring to their own schema.
  - Optional properties are not `required`; their constant default values, read from the body's example, are written as
    `default`. A default that may depend on another value of the object, also on one inside a value that is `null`,
    empty or left out in the example, or that differs between two objects of the example, is not written. Neither is
    that of a property without which an object of the example, keeping its other values, is rejected. Beside a
    collection of which no larger size is accepted, the defaults are not written either. Beside a required, non-null
    contextual property of the class itself, written as a JSON string, number or boolean, the defaults are kept when
    that scalar can be changed in every character, plain separators apart, without moving them, and when no trial
    decoding shows that they or the class read the value. A default that reads it only under a condition that no
    decoding with `null` in its place meets is still written; the README lists what is not noticed, and
    `withoutDefault` leaves out such a `default`.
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
- Gradle build skeleton with the `http4k` library module and a `tests` module, published as
  `io.github.mrlarkyy:http4k-openapi-kotlinx`.
- Supported ranges: Kotlin 2.2+, JVM 21, http4k 6.0.0.0 to 6.61.0.0, kotlinx.serialization 1.8.0 to 1.13.0,
  tested against the lowest, current and newest versions.
- Gradle plugin `io.github.mrlarkyy.http4k-openapi` (artifact `http4k-openapi-gradle-plugin`, Gradle 9.0 and newer, not
  published yet) with a usage guide in the README and an example build under `samples/gradle-plugin`: the
  `generateOpenApi` task writes the OpenAPI document of the contract that the function named in `http4kOpenApi.contractProvider` returns.
  The function runs in a separate JVM on the project's runtime classpath and in the project directory. The task is
  cacheable; declare files that the function reads as inputs of the task (`inputs.file`).
- The plugin's `checkOpenApi` task, run by `check`: it compares the generated document with the approved one in
  `openapi/baseline.json` (`http4kOpenApi.baselineFile`), lists the changes (at most 1000 of each kind) and fails on
  those that can break a client of the baseline, such as a removed operation, server URL, request property or response
  property or a new required request property. A removed request property counts because a strict server rejects it and
  a lenient one drops it; accept it by updating the baseline. Schemas are read by the document's OpenAPI version, so
  these fail as well: a schema that no longer accepts null through its `type`, `enum`, `allOf`, union or a reference in
  them, or whose `oneOf` accepts it in two branches, also nested ones, and so rejects it; `nullable` or a boolean
  exclusive bound left in when a document moves from 3.0 to 3.1; keywords next to a `$ref` that 3.0 ignores or that
  conflict with the referenced schema; a changed `xml` object. So do: a property added where `additionalProperties`
  gave it another schema or, in a response, allowed none; a request property given a schema that restricts it where any
  value was allowed, because `additionalProperties` was `true` or `{}` or the property was required without a schema; an
  `allOf` member removed from a request when it, or a schema it refers to, declares a property; an `allOf` member removed
  from a request or added to a response when it, or a schema it refers to, does something else than declare properties,
  restrict values or annotate them, such as name an XML element; a property that moves from
  one `allOf` member or union branch to another part of the schema; a required response property that had no schema
  declared becoming optional; any change, also an added property, in or
  below a schema with a keyword that the comparison does not model, such as `patternProperties`,
  `unevaluatedProperties`, `if` or `not`, or whose own keywords, `$ref`, `allOf` members and unions describe one property,
  the items of a list or the values of a map twice or restrict each other's properties by `additionalProperties`; and a
  `oneOf` branch added to a request or removed from a response that may share values with another, unless their JSON
  types, a required `enum` or `const` property or a discriminator tell them apart. And so do: a status, media type, path
  or operation of one added with a contract that contradicts the range, default, media type without parameters or less
  concrete path template which covered it before, such as `application/json;v=2` beside `application/json` or
  `/u/{id}/p/latest` beside `/u/{id}/p/{pid}`, where what the added one lacks is listed at the one that
  covered it; a `3XX` or default response removed where the baseline declares no `2XX`; a changed member that OpenAPI ignores beside a `$ref`, or a conflict between a path item and the members beside its `$ref`; a
  changed `encoding`, also behind a `$ref`; and a changed list that holds a parameter or a server URL twice.
  Limitation: a change inside a branch of a `oneOf` without a `discriminator` keeps its class although it can alter
  which branch a value matches, so a branch widened until it overlaps another one can be listed as compatible.
  Limitation: in a union of several schemas, any change of what a branch without a `$ref` accepts or declares fails,
  also a harmless one such as an added optional property, because it is read as one branch removed and another added.
  Limitation: while either document holds a reference that
  the check does not follow, such as a `$ref` to another document, a `$dynamicRef` or a `discriminator` without `oneOf`
  or `anyOf`, where OpenAPI gives it a meaning (not in example, default or extension data), any change of the document
  fails until the baseline is updated, other than one of the texts of `info` (title, summary, description, terms of
  service, version). The comparison runs in a separate JVM limited to 2 GiB of heap and 2 minutes. A missing, malformed
  or oversized baseline, or one that needs more than that, fails the task; nothing is read from the network. Every
  difference from the baseline, with its JSON pointer and whether it is breaking, not compared or compatible, is written
  to `build/reports/openapi/changes.txt` (`http4kOpenApi.reportFile`); a difference is listed as compatible only where
  the comparison knows that no reference leads to it that the comparison does not read there as what it is by its place.
  A change is listed once, in the log and in the report: one that is found in more than one way, for a request and a
  response that use one schema or through two references to it (by a pointer, also percent-encoded, an `$id`, an anchor
  or a schema that only refers on), is in the strictest class found for it. A change that is compatible where the
  comparison reads it is listed as not compared when a part that is not compared refers to its place, such as a
  callback, a response header, the `operationRef` of a link or a changed schema keyword that the comparison does not
  model, and while a reference is not followed. The
  `operationRef` of a link to another document counts as such a reference in the lists but does not fail the task.
- The plugin's `updateOpenApiBaseline` task replaces the baseline with the generated document. It runs only when asked
  for, never as part of `check`. A baseline that is a symbolic link stays one, also when its target does not exist yet.
- Public API validation with the built-in ABI validation of the Kotlin Gradle plugin (`apiCheck` and `apiDump`,
  aliases of `checkKotlinAbi` and `updateKotlinAbi`) and ktlint.
- Supported http4k range confirmed as 6.0.0.0 to 6.61.0.0 (the `ApiInfo` constructor changed in 6.54.0.0; the
  library never constructs it); a linkage test checks the http4k and kotlinx.serialization references of the
  `http4k` module against every tested version.
- The linkage test reports members that are no longer accessible.
- Continuous integration on Linux and Windows.
- Golden-file tests that render real http4k contracts, validate them against the OpenAPI 3.0 / 3.1 schemas and
  compare them with approved documents.
- Generated documents are also checked against the OpenAPI 3.2 schema on http4k 6.61.0.0.

### Fixed

- A `$ref` inside the value of an `x-` extension is no longer rewritten when `KotlinxApiRenderer` renames the schema
  that it names.

[Unreleased]: https://github.com/MrLarkyy/http4k-openapi-kotlinx/commits/main
