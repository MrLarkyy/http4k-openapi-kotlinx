# http4k-openapi-kotlinx

Generates OpenAPI documents for [http4k](https://www.http4k.org/) contracts from
[kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) descriptors.

## Status

Pre-alpha. `KotlinxApiRenderer` builds the schemas of `@Serializable` classes for http4k contracts; see
[what is supported](#what-is-supported).

## Quick start

Pass the renderer to `OpenApi3` and give every body an example. http4k only asks for a schema of the example of a
body, so a body needs an example.

```kotlin
@Serializable
data class Inner(val id: String)

@Serializable
data class Item(val name: String, val count: Int, val inner: Inner)

val item = Item("pen", 3, Inner("i-1"))
val lens = Body.auto<Item>().toLens()   // org.http4k.format.KotlinxSerialization.auto

val handler =
    contract {
        renderer = OpenApi3(apiInfo, KotlinxSerialization, apiRenderer = KotlinxApiRenderer(KotlinxSerialization))
        descriptionPath = "/openapi.json"
        routes +=
            "/items" meta {
                receiving(lens to item)
                returning(OK, lens to item)
            } bindContract POST to { _: Request -> Response(OK) }
    }
```

The document then holds one schema for each type under `components/schemas`, named after the serial name without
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
- A property of type `Result<Int?>` has the schema of `Result<Int>`, with a non-null value, because kotlinx.serialization
  can neither write nor read a `null` there. Only the serializer of `Result<Int?>` itself, as a whole body, can write
  one.
- Limitation: a type argument that the Kotlin compiler drops is the schema `{}`, which accepts any JSON. Some versions
  (2.4.21, but not 2.5.0) describe `T` as `kotlin.Unit` in a `Result<T>` inside another generic class, such as
  `Envelope<T>(val result: Result<T>)`, and below the first level of a recursive `Tree<T>`. The schemas of
  `Envelope<Int>` and `Envelope<String>` are then one. An example with such a value has no `default`s, as
  kotlinx.serialization cannot read it back. A property that really is a `Unit` is `{}` too.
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

The library is compiled against the lowest supported versions and every test suite also runs against the
current and newest ones.

http4k changed the `ApiInfo` constructor in 6.54.0.0, so code compiled against an earlier version does not link
against a later one. Construct `ApiInfo` in your own code against the http4k version you use; the library never
constructs it. A linkage test checks the http4k and kotlinx.serialization references of the `http4k` module
against the lowest, current and newest versions.

http4k 6.54.0.0 and newer pull in kotlin-stdlib 2.4.0 and kotlinx-serialization 1.11.0, so projects that stay on
Kotlin 2.2 need an older http4k.

## Modules

| Module  | Artifact                                                  | Contents                          |
|---------|-----------------------------------------------------------|-----------------------------------|
| `core`  | `io.github.mrlarkyy:http4k-openapi-kotlinx-core`          | descriptor handling, free of http4k |
| `http4k`| `io.github.mrlarkyy:http4k-openapi-kotlinx`               | http4k contract integration       |

The `tests` module holds cross-module tests and is not published.

## Build

```bash
./gradlew build          # compile, ktlint, tests on all version entries, API check (Kotlin ABI validation)
./gradlew ktlintFormat   # fix formatting
./gradlew testCurrent   # one matrix entry (testNewest likewise)
./gradlew apiCheck       # checkKotlinAbi: verify the public API against the committed dumps
./gradlew apiDump        # updateKotlinAbi: update the dumps, only for a deliberate API change
./gradlew :tests:check -PapproveGolden=true   # rewrite approved golden files (refused on CI)
```

## License

Apache License 2.0, see [LICENSE](LICENSE).
