# http4k-openapi-kotlinx

Generates OpenAPI documents for [http4k](https://www.http4k.org/) contracts from
[kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) descriptors.

## Status

Pre-alpha, version `0.1.0-SNAPSHOT`. **No artifact is on Maven Central yet.** See
[What is supported](#what-is-supported) for what the renderer handles.

## Install

You need JDK 21, Kotlin 2.2 or newer and the serialization compiler plugin
(`org.jetbrains.kotlin.plugin.serialization`) in the Kotlin version of your project.

Until the first release, clone this repository, run `./gradlew publishToMavenLocal` in it and add `mavenLocal()` next
to `mavenCentral()` in the repositories of your project. Then add the dependency:

<!-- snippet: samples/kotlin/build.gradle.kts#install -->
```kotlin
dependencies {
    implementation("io.github.mrlarkyy:http4k-openapi-kotlinx:0.1.0-SNAPSHOT")
}
```

It brings the lowest supported http4k and kotlinx.serialization. To use newer ones, declare them yourself, see
[Supported versions](#supported-versions).

## Quick start

Pass the renderer to `OpenApi3` and give every body an example. http4k only asks for a schema of the example of a
body, so a body needs an example. Pass the OpenAPI version too: a newer http4k may default to a version that this
library does not check.

<!-- snippet: samples/kotlin/src/main/kotlin/io/github/mrlarkyy/http4k/openapi/samples/quickstart/QuickStart.kt#quick-start -->
```kotlin
import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import kotlinx.serialization.Serializable
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto

/** A part of an [Item]. */
@Serializable
data class Inner(
    val id: String,
)

/** The body of the example route. */
@Serializable
data class Item(
    val name: String,
    val count: Int,
    val inner: Inner,
)

/** A contract with one route, which serves its OpenAPI document at `/openapi.json`. */
fun itemsApi(): HttpHandler {
    val item = Item("pen", 3, Inner("i-1"))
    val lens = Body.auto<Item>().toLens()

    return contract {
        renderer =
            OpenApi3(
                ApiInfo("Items API", "1.0.0"),
                KotlinxSerialization,
                apiRenderer = KotlinxApiRenderer(KotlinxSerialization),
                version = OpenApiVersion._3_1_0,
            )
        descriptionPath = "/openapi.json"
        routes +=
            "/items" meta {
                summary = "Create an item"
                description = "Creates an item from the request body."
                receiving(lens to item)
                returning(OK, lens to item)
            } bindContract POST to { _: Request -> Response(OK) }
    }
}

/** Prints the OpenAPI document; no server is needed. */
fun main() {
    println(itemsApi()(Request(GET, "/openapi.json")).bodyString())
}
```

Run `main` to print the document. Its `components/schemas` is:

<!-- snippet: samples/kotlin/src/test/resources/quick-start-schemas.json -->
```json
{
  "Inner": {
    "type": "object",
    "properties": {
      "id": {
        "type": "string"
      }
    },
    "required": [
      "id"
    ]
  },
  "Item": {
    "type": "object",
    "properties": {
      "name": {
        "type": "string"
      },
      "count": {
        "type": "integer",
        "format": "int32"
      },
      "inner": {
        "$ref": "#/components/schemas/Inner"
      }
    },
    "required": [
      "name",
      "count",
      "inner"
    ]
  }
}
```

The document holds one schema for each type under `components/schemas`, named after the serial name without
its package (`Item` and `Inner` above), and the bodies refer to it with a `$ref`. A type used by several routes is
defined once. `required` lists the properties in declaration order.

### What is supported

- Classes and objects whose properties are primitives, enums, further such classes (rendered as `$ref`), lists, sets
  and maps of these, each nullable or not.
- Lists and sets are an `array` with `items`, maps an `object` with `additionalProperties`. Map keys are primitives or
  enums. A recursive type refers to its own schema.
- `KotlinxApiRenderer(format, SchemaLimits(maxDepth, maxDefinitions))` bounds the nesting of classes, lists and maps
  (default 32, at most 256) and the number of schemas (default 4096). Going beyond fails with the path to the type.
- `Byte`, `Short` and `Int` are `integer`/`int32`, `Long` is `integer`/`int64`, `Float` is `number`/`float`, `Double`
  is `number`/`double`, `Char` is a `string` of length 1. Enums list their serial names.
- Nullable properties use `nullable: true` in OpenAPI 3.0 and a `null` type from 3.1 on.
- A property with a default is not `required`, and neither is a nullable one when the `Json` has
  `explicitNulls = false`.
- Default values are written as `default`. They come from the example of the body: it is encoded and decoded again
  without the optional properties and with changed values, whatever `encodeDefaults` says, so the constructors and
  serializers of your classes run several times, also with values that are not in your example.
- There is no `default` when the class does not occur in any example, when decoding fails, when the value is longer
  than 4096 characters of JSON or is no finite number, or when it is not constant: random, clock, copied from another
  property, or different in two examples or two classes with one serial name. It is also left out while another value
  of the object accepts no change, such as a checked plan name, because the default may be computed from it. A class
  with more than 256 different examples, or with examples that together are too large to be read that often, has no
  defaults.
- What no run shows passes as constant: a condition on a value that neither an example nor a changed value has, such as
  `if (country == "CZ")` without a Czech example, a condition on a combination of values that was not tried, random
  values with few outcomes, a coarse clock such as the current date, and anything read from the environment. The
  document then shows the value of that moment, so keep secrets out of default arguments.
- Sealed and open polymorphic properties are a `oneOf` with a `discriminator` and its `mapping`, one schema
  `<Base>_<Subclass>` per concrete subclass, which adds the discriminator property to the subclass schema. The
  discriminator is named by `JsonClassDiscriminator`, else by the `classDiscriminator` of the `Json`. Open subclasses
  are the ones registered in its `serializersModule`.
- An example of a subtype of a sealed or open hierarchy is rendered as that concrete class, without a discriminator.
  The same holds for a list, set or array body: a `List<Payment>` example that holds only `Cash` values is an array of
  `Cash` without a discriminator, because http4k hands the renderer the objects and not the declared type.
- Instantiations of one generic class are separate schemas: `Box` when the document has one, otherwise each named after
  its element types, such as `Box_Int` and `Box_String`, with a digest where those are equal.
- Instantiations of one generic sealed type, such as `Result<Int>` and `Result<String>`, are separate schemas too,
  named `Result_Int` and `Result_String` after the element types of their subclasses, each with its own variants such
  as `Result_Int_Err`. A generic base of open polymorphism carries no type argument and is one schema.
- A property declared as `Result<Int?>` has the schema of `Result<Int>`, with a non-null value, because
  kotlinx.serialization can neither write nor read a `null` there. The serializer of `Result<Int?>` itself, as in a
  `List<Result<Int?>>` or an `Envelope<Int?>(val result: Result<T>)`, can write one.
- Limitation: a type argument that the Kotlin compiler drops is the schema `{}`, which accepts any JSON. Some versions
  (2.4.21, but not 2.5.0) describe `T` as `kotlin.Unit` in a `Result<T>` inside another generic class, such as
  `Envelope<T>(val result: Result<T>)`, and below the first level of a recursive `Tree<T>`. The schemas of
  `Envelope<Int>` and `Envelope<String>` are then one. An example with such a value has no `default`s, as
  kotlinx.serialization cannot read it back. A property that really is a `Unit` is `{}` too. On Kotlin 2.2.0, a
  `List`, `Map` or generic class of `Result<T>` inside a generic class, and a recursive `Tree<T>`, do not work:
  kotlinx.serialization itself fails to encode them.
- A name you give as definition id stays. Types that refer back to the type you renamed refer to that name and are
  called `<id>_<Name>`, such as `First_Pong` for a `Pong` that refers to a `Ping` with the id `First`; elsewhere they
  keep their names. An id that equals the name of another schema, such as a serial name that several classes share,
  fails in every route order.
- A non-empty list, set or object array of one `@Serializable` class as the example of a body is an `array` of it.
- Examples that are JSON elements, strings, numbers, generic classes or anything else without a class or object
  descriptor are rendered by http4k itself, as without this renderer.

Everything else throws an `IllegalArgumentException` that names the path to the property:

- maps with other keys, `JsonElement` types, value classes (as a property, item or example) and contextual serializers,
  all of which are planned;
- a polymorphic property without registered subclasses, with a subclass that is no class or object or has a property
  named like the discriminator, or with `useArrayPolymorphism` or `classDiscriminatorMode = NONE`.

A `Json` with a naming strategy or `classDiscriminatorMode = ALL_JSON_OBJECTS` is rejected too. Two different schemas
that would get one name throw an `IllegalStateException` instead of overwriting each other when at least one of them
comes from this renderer, also if the other was rendered by http4k. Two different schemas that http4k rendered alone
keep http4k's behaviour (the last one wins).

Use one `KotlinxApiRenderer` per contract: the instance remembers the schema names it has handed out.

## Supported versions

| Component               | Supported range                | Tested against            |
|-------------------------|--------------------------------|---------------------------|
| Kotlin (consumers)      | 2.2 and newer                  | 2.4.21 (build)            |
| JVM                     | 21                             | 21                        |
| http4k                  | 6.0.0.0 to 6.61.0.0            | lowest, current and newest |
| kotlinx.serialization   | 1.8.0 to 1.13.0                | lowest, current and newest |

The library is compiled against the lowest supported versions and its test suites also run against the current and
newest ones. The [samples](samples) are the exception: they are compiled and tested against the lowest supported
versions only.

http4k changed the `ApiInfo` constructor in 6.54.0.0, so code compiled against an earlier version does not link
against a later one. Construct `ApiInfo` in your own code against the http4k version you use; the library never
constructs it. A linkage test checks the kotlinx.serialization references of the `core` module and the http4k and
kotlinx.serialization references of the `http4k` module against the lowest, current and newest versions.

http4k 6.54.0.0 and newer pull in kotlin-stdlib 2.4.0 and kotlinx-serialization 1.11.0, so projects that stay on
Kotlin 2.2 need an older http4k.

## Use from Java

The library can be used from a contract written in Java. This is the quick start contract; the full file with its
imports is in [`samples/java`](samples/java).

<!-- snippet: samples/java/src/main/java/io/github/mrlarkyy/http4k/openapi/samples/javausage/ItemsContract.java#java-contract -->
```java
KotlinxSerialization json = KotlinxSerialization.INSTANCE;
BiDiBodyLens<Item> lens = AutoMarshallingJsonKt
        .httpBodyLens(null, ContentNegotiation.Companion.getNone(), json.getDefaultContentType())
        .map(text -> json.asA(text, JvmClassMappingKt.getKotlinClass(Item.class)), json::asFormatString)
        .toLens();
Item item = new Item("pen", 3, new Inner("i-1"));

ContractRoute route = ExtensionsKt.meta("/items", meta -> {
            meta.setSummary("Create an item");
            meta.setDescription("Creates an item from the request body.");
            meta.receiving(new Pair<>(lens, item), null, null);
            meta.returningStatus(Status.OK, new Pair<>(lens, item), null, null, null);
            return Unit.INSTANCE;
        })
        .bindContract(Method.POST)
        .to(request -> Response.create(Status.OK));

return ExtensionsKt.contract(contract -> {
    contract.setRenderer(new OpenApi3<>(
            new ApiInfo("Items API", "1.0.0", null),
            json,
            List.of(),
            new KotlinxApiRenderer(json),
            OpenApi3SecurityRendererKt.getOpenApi3SecurityRenderer(),
            new JsonErrorResponseRenderer<>(json),
            List.of(),
            OpenApiVersion._3_1_0));
    contract.setDescriptionPath("/openapi.json");
    contract.getRoutes().plusAssign(route);
    return Unit.INSTANCE;
});
```

Java has to spell out what Kotlin leaves implicit:

- The models are `@Serializable` Kotlin classes (`Item` and `Inner` here).
- There are no default arguments, so every argument of `OpenApi3` is passed.
- Lambdas that configure a route or a contract return `Unit.INSTANCE`.
- Companion objects are reached through `Companion`, as in `ContentNegotiation.Companion`.
- A Kotlin `object` is reached through `INSTANCE`, as in `KotlinxSerialization.INSTANCE`.
- Top-level and extension functions and properties are static members of `...Kt` classes: `ExtensionsKt.meta` and
  `ExtensionsKt.contract`, `AutoMarshallingJsonKt.httpBodyLens` and
  `OpenApi3SecurityRendererKt.getOpenApi3SecurityRenderer()`.
- A `KClass` is obtained with `JvmClassMappingKt.getKotlinClass(Item.class)`.
- `routes += route` is written `getRoutes().plusAssign(route)`.
- Infix functions are ordinary method calls, as `bindContract` and `to`.
- Properties are read and written through getters and setters, such as `setSummary`.
- Some functions have another name in Java: `returning` with an example is `returningStatus`, and `Response(OK)` is
  `Response.create(Status.OK)`.
- Examples are `kotlin.Pair` values of a lens and an object.
- There is no `auto`; the body lens is built from the format.
- From http4k 6.54.0.0 the `ApiInfo` constructor needs two more `null` arguments.

## Gradle plugin

The plugin `io.github.mrlarkyy.http4k-openapi` writes the OpenAPI document of an http4k contract during the build and
fails `check` on changes that can break a client. It works with any http4k contract, with or without this library.

It is not published yet. Until then, run `./gradlew publishToMavenLocal` in a clone of this repository and add
`mavenLocal()` and `gradlePluginPortal()` to `pluginManagement.repositories` in your `settings.gradle.kts`. The build
of [`samples/gradle-plugin`](samples/gradle-plugin):

<!-- snippet: samples/gradle-plugin/build.gradle.kts#plugin -->
```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
    id("io.github.mrlarkyy.http4k-openapi") version "0.1.0-SNAPSHOT"
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.http4k:http4k-api-openapi:6.61.0.0")
    implementation("org.http4k:http4k-format-jackson:6.61.0.0")
}

kotlin {
    jvmToolchain(21)
}

http4kOpenApi {
    // The public function without parameters that returns the contract's HttpHandler: api() in Api.kt.
    contractProvider.set("com.example.ApiKt.api")
}
```

| `http4kOpenApi` property | Meaning                                              | Default                             |
|--------------------------|------------------------------------------------------|-------------------------------------|
| `contractProvider`       | public function without parameters returning the `HttpHandler` | none, required             |
| `documentPath`           | path the handler serves the document at              | `/openapi.json`                     |
| `runtimeClasspath`       | classpath of the contract                            | main source set, with `java`        |
| `outputFile`             | the generated document                               | `build/openapi/openapi.json`        |
| `baselineFile`           | the approved document, committed                     | `openapi/baseline.json`             |
| `reportFile`             | the change report                                    | `build/reports/openapi/changes.txt` |

- `generateOpenApi` writes the document. It runs the provider in a separate JVM in the project directory; declare files
  or environment variables that the provider reads as inputs of the task.
- `checkOpenApi`, part of `check`, compares the document with the baseline. It fails on changes that can break a client
  of the baseline, such as a removed operation or response property, and when there is no baseline.
- `updateOpenApiBaseline` replaces the baseline with the generated document, only when you ask for it. Run it once to
  create the baseline and again to accept a change, then commit the file.

http4k's `Jackson` writes null members that OpenAPI does not allow; the
[example contract](samples/gradle-plugin/src/main/kotlin/com/example/Api.kt) configures Jackson to leave them out.

The report lists every difference from the baseline with its JSON pointer, in the sections `Breaking`, `Not compared`
and `Compatible`. It is written whether the check passes or fails. Each change is listed once, in the strictest class
that the comparison finds for it; a change that is compatible where the comparison reads it is under `Not compared` when
a part that is not compared refers to its place, such as a callback, a response header or the `operationRef` of a link.

Not every change of the contract is judged. Changes of callbacks, webhooks, response headers and links, server variables,
security scheme flows, `operationId` and members that the comparison does not know are only listed under `Not compared`:
the check passes, although such a change can break a client, for example one generated from the `operationId`s. Look
through that section when you review a change.

Besides removals, the check fails on changes that only look harmless: a schema that no longer accepts null, 3.0 keywords
left in a document that moves to 3.1, keywords beside a `$ref` that conflict with its target, a changed `xml` object, a
property added where `additionalProperties` gives it another meaning, an `allOf` member that declares a property removed
from a request, an `allOf` member that names an XML element removed from a request or added to a response, a property
that moves from one part of an `allOf`, `oneOf` or `anyOf` to another, any change in or below a schema that uses
keywords such as `patternProperties`, `unevaluatedProperties` or `not` or describes one property, the items of a list or the values of a
map in several parts of an `allOf`, a `oneOf` branch added to a request or removed from a response that may share values
with another, a status, media type or path that contradicts the range, default, template or media type without parameters
which covered it, a changed `encoding`, and a changed list that holds a parameter or a server URL twice. See the
[changelog](CHANGELOG.md) for all of them and for what the comparison does not follow. One limit to know: a change inside
a branch of a `oneOf` without a `discriminator` keeps its class although it can alter which branch a value matches.

The plugin needs Gradle 9.0 or newer (tested with 9.0.0 and 9.9.2) and JVM 21. The supported http4k and
kotlinx.serialization versions are those of [Supported versions](#supported-versions).

## Known limitations

- Only the constructs listed in [What is supported](#what-is-supported) are rendered.
- Only the versions listed in [Supported versions](#supported-versions) are supported.
- A body without an example gets no schema.
- Give every route a `description`. Without one, http4k 6.0.0.0 writes `null`, which is not valid OpenAPI
  (6.61.0.0 omits it).
- Declare a response on every route. Without one, http4k writes `"responses": {}`, which is not valid OpenAPI.
- Declare one example per status and per request body. Several become a `oneOf` that the examples themselves can fail,
  also with `KotlinxApiRenderer`.
- Give each tag name one description. With two, http4k lists the tag twice, and tag names must be unique.
- Examples that http4k renders itself (every example without `KotlinxApiRenderer`, and for instance a JSON element
  with it) have these defects: an empty list in one makes rendering the document fail; on http4k 6.0.0.0 an object
  schema gets `"required": []`, which is not valid OpenAPI 3.0; a decimal such as `1.5` gives `"example": "1.5"` on a
  `number` property.
- Contracts are checked against the official OpenAPI schemas for 3.0 and 3.1 on http4k 6.0.0.0 and 6.61.0.0, and for
  3.2.0, which 6.61.0.0 writes unless you choose a version, on 6.61.0.0; 6.0.0.0 cannot write 3.2.

## Modules

| Module  | Artifact                                                  | Contents                          |
|---------|-----------------------------------------------------------|-----------------------------------|
| `core`  | `io.github.mrlarkyy:http4k-openapi-kotlinx-core`          | descriptor handling, free of http4k |
| `http4k`| `io.github.mrlarkyy:http4k-openapi-kotlinx`               | http4k contract integration       |
| `filters` | not published yet                                       | http4k server and client filters, independent of the OpenAPI modules |
| `gradle-plugin` | `io.github.mrlarkyy:http4k-openapi-gradle-plugin`, not published yet | Gradle plugin, Gradle 9.0 and newer |

The `linkage-check` module holds the checks behind the linkage tests and is not published.

The `tests` module holds cross-module tests and is not published. The modules under [`samples`](samples) hold the
examples of this file; they are compiled and tested, not published.
The modules under [`reference-service/`](reference-service/README.md) are an example service, not published either.

## Build

- `./gradlew build`: compile, ktlint, tests on all version entries (samples on the lowest only, the Gradle plugin and `linkage-check` in one test run each), API check (Kotlin ABI validation).
- `./gradlew ktlintFormat`: fix formatting.
- `./gradlew testCurrent`: one version matrix entry (`testNewest` likewise).
- `./gradlew apiCheck`: verify the public API against the committed dumps.
- `./gradlew apiDump`: update the dumps, only for a deliberate API change.
- `./gradlew :tests:check -PapproveGolden=true`: rewrite approved golden files (refused on CI).

A test compares every code block of this file with its source. Change a code block in `samples/` first, then copy it
here. See [CONTRIBUTING.md](CONTRIBUTING.md) for more.

## License

Apache License 2.0, see [LICENSE](LICENSE).
