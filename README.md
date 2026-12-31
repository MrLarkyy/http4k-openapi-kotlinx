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
        "type": "integer"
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

- Classes and objects whose properties are non-null, non-optional `String`, `Boolean`, `Int`, `Long` or `Double`, or
  further such classes (rendered as `$ref`).
- An example of a subtype of a sealed or open hierarchy is rendered as that concrete class, without a discriminator.
- Examples that are JSON elements, strings, numbers, generic classes or anything else without a class or object
  descriptor are rendered by http4k itself, as without this renderer.

Everything else throws an `IllegalArgumentException` that names the serial name and the property: nullable and
optional properties (so a class that refers to itself fails too), enums, collections, maps, floats, polymorphic
properties, value classes (as a property or as the example) and contextual serializers. These are planned. A `Json`
with a naming strategy is rejected too. Two different schemas that would get one name throw an
`IllegalStateException` instead of overwriting each other when at least one of them comes from this renderer, also if
the other was rendered by http4k. Two different schemas that http4k rendered alone keep http4k's behaviour (the last
one wins).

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
constructs it. A linkage test checks the http4k and kotlinx.serialization references of the `http4k` module
against the lowest, current and newest versions.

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
| `gradle-plugin` | not published yet                                 | Gradle plugin, Gradle 9.0 and newer |

The `tests` module holds cross-module tests and is not published. The modules under [`samples`](samples) hold the
examples of this file; they are compiled and tested, not published.
The modules under [`reference-service/`](reference-service/README.md) are an example service, not published either.

## Build

- `./gradlew build`: compile, ktlint, tests on all version entries (samples on the lowest only, the Gradle plugin in one test run), API check (Kotlin ABI validation).
- `./gradlew ktlintFormat`: fix formatting.
- `./gradlew testCurrent`: one version matrix entry (`testNewest` likewise).
- `./gradlew apiCheck`: verify the public API against the committed dumps.
- `./gradlew apiDump`: update the dumps, only for a deliberate API change.
- `./gradlew :tests:check -PapproveGolden=true`: rewrite approved golden files (refused on CI).

A test compares every code block of this file with its source. Change a code block in `samples/` first, then copy it
here. See [CONTRIBUTING.md](CONTRIBUTING.md) for more.

## License

Apache License 2.0, see [LICENSE](LICENSE).
