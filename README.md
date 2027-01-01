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
- Values of `x-` extensions are written as given, also when a schema that they mention is renamed.
- Nullable properties use `nullable: true` in OpenAPI 3.0 and a `null` type from 3.1 on.
- A property with a default is not `required`, and neither is a nullable one when the `Json` has
  `explicitNulls = false`.
- Default values are written as `default`. They come from the example of the body: it is encoded and decoded again
  without the optional properties and with changed values, whatever `encodeDefaults` says, so the constructors and
  serializers of your classes run several times, also with values that are not in your example. When one of them calls
  the same renderer meanwhile, that call does not read the defaults of the class again and shows none that are not
  known yet.
- There is no `default` when the class does not occur in any example that can be decoded, when the value is longer
  than 4096 characters of JSON or is no finite number, or when it is not constant: random, clock, copied from another
  property, or different in two objects of an example, two examples or two classes with one serial name. Each object
  has to get the same value also while it keeps the other values that the example gives it, so a property without which
  its object is then rejected has no `default`, even when it is constant. A class has no defaults at all when one of
  its objects in an example is rejected without its optional properties, when it has more than 256 different examples,
  or when these together are too large, or have its objects too deep inside each other, to be read that often.
- A `default` is kept only when every other value of the object was seen to go away without changing it, so a value that
  accepts no change, such as a checked plan name, removes the `default` of the other properties. An optional property is
  changed from its default and from the value in your example. When a class occurs several times in an example, its
  objects change together. An object that does not come back with the values it was given counts as rejected, such as
  one that a serializer skips, replaces or corrects. When one of several is rejected, or a set drops one for another
  with different values, each of them is decoded without the others, unless there are more than 16 different ones.
- The size of a collection has to be seen to grow too: when no larger list, set or map is accepted, as with
  `require(names.size <= 1)` and one name, the other properties have no `default`. The added entry differs from the last
  one in all of its properties where that is accepted, otherwise in fewer or in none, and the entries are also tried
  with the last one in front, so that a default that compares them is left out. A collection that has every value of an
  enum or a `Boolean`, as items or as keys, needs no larger one.
- The same holds inside a value that takes the place of a `null`, an empty collection, a left out property or another
  subclass, whether it is the one of your example or a made-up one, and inside every value that is made up inside a
  made-up one: with `val coin: Coin? = null` and a `Coin` whose code is checked, the other properties have no `default`.
  Each subclass that such a value may hold is tried, and in a map each key of an enum or a `Boolean`. With more than 256
  choices of subclasses the value counts as one that accepts no change, and so does one with a subclass of which no
  value can be made up, because its required classes are nested too deeply or have an overridden type, or of which none
  is accepted. With more than eight made-up values inside each other, the properties of the object have no `default`.
- A type that contains itself has no last value to make up, so a value is made up inside one of its own type once, and
  the places inside that one stay as they are: with `val parent: Person? = null` and no parent in the example,
  `parent?.parent?.name ?: "x"` is seen to change and has no `default`, while `parent?.parent?.parent?.name ?: "x"`
  passes as constant.
- A required, non-null `@Contextual` property of the class itself, with a serializer in the `serializersModule` and a
  [schema override](#schema-overrides), that the example writes as a JSON string, number or boolean is changed as that
  scalar: a text or number keeps the other defaults only when every character of it was seen to change in a text of the
  same length in the same object, apart from spaces and `- . : _ / ,`, and from the `T` and `Z` of an ISO date or time.
  A change of the letter case alone does not count. So a check that allows only a few currencies or wants a check digit,
  as in an IBAN, still leaves them out, and so does a symbol such as `$` or `@` that no accepted change replaces. The
  minus of the first number, the letter case and the `Z` of an ISO time are changed too, and zero, midnight and
  1970-01-01 are tried, so that a default that tells them is left out where the changed value is accepted.
- kotlinx.serialization does not say what a default expression reads. Beside such a contextual value a default is
  therefore left out when a trial decoding shows that it needs the value: the object is decoded with `null` in place of
  the value, beside the other values of your example and beside each changed value that is accepted (of a text or of
  another contextual value only the first three changes), and a default that fails then, such as
  `total.amount.length`, is left out. Contextual values of one class that are equal are replaced together, for a
  default such as `if (from == to) from.decimals else 0`. When the class itself reads the value, in an `init` block or
  for a `@Transient` property, or when it is in a set that reads it for its hash code or in an outer class that reads
  it, none of the properties have a `default`. Neither have they where a serializer skips or replaces an object that is
  rejected, because that would hide a default that fails without the value.
- Such trials cannot prove that a default never reads the value. A default that reads it only under a condition is
  published as if it were constant unless a decoding with `null` in place of the value meets that condition; that the
  example itself meets it is not enough. One that reads the value inside `runCatching` or `try` is published too, as is
  one where a serializer of the object, or of what holds it, replaces a JSON `null` with a value but rejects a missing
  key. When a default of yours reads a contextual value under a condition, leave it out with `withoutDefault` of
  [`SchemaOverrides`](#schema-overrides), which is described below.
- Every other value of a type with a schema override, and one that does not look like its descriptor, counts as a value
  that accepts no change, whatever the example holds: an optional or nullable property, one of a class inside the
  property, one in a value class, a list item, a map key or value, a JSON object or array, a text without letters or
  digits or longer than 64 characters. A property that is or contains such a value therefore removes the `default` of
  every other property of its class.
- What no run shows passes as constant: a comparison of a whole value with one that neither an example nor a changed
  value has, such as `country == "CZ"` without a Czech example or a look into a fixed map, a comparison of two values
  that no run makes equal, other than contextual ones of the class itself, a condition on a combination of values that
  was not tried, where the inside of a made-up second item or entry is changed only all at once, a part of a text that a
  check keeps the same in every accepted value, what all tried texts of a contextual value have in common when a default
  reads it as a text, such as the length in `"$total".length`, a condition on another default that is computed itself,
  a size of a collection more than two entries away from the one in the example, a relation of its entries that needs
  one the class rejects, a fallback behind a place that stays as it is inside a type that contains itself, what one of
  more than 16 different objects shows only with a value that another of them rejects, random values with few outcomes,
  a coarse clock such as the current date, and anything from outside the object, such as the environment. Nor is it
  noticed when a serializer or a set replaces an object by one whose JSON does not show the difference, for example
  because the differing property is never encoded with its default, so a `default` may be written that the original
  object would have contradicted. The document then shows the value of that moment, so keep secrets out of default
  arguments, or leave their `default` out with `withoutDefault` or `withoutDefaults` of
  [`SchemaOverrides`](#schema-overrides).
- `SchemaOverrides.Builder().withoutDefault("shop.Item", "region")` leaves out the `default` of one property, named
  with the serial name of its class, and `withoutDefaults()` leaves out all of them and does not run the constructors
  again. The property stays optional. A property that the class does not have fails.
- `withoutDefault` names the concrete class; an unknown serial name, or that of a sealed or open base, has no effect.
  It also leaves out every `default` that holds a value of that class, such as that of `val item: Item = Item()`,
  also inside a list, a map, a value class or a subclass of a sealed or open hierarchy.
- `withoutDefault` also leaves out a `default` with the same text as the omitted one, or with that text in it when it
  has at least 4 characters, such as a shared constant or `Item().region`. Of an object, a list or a map, the texts are
  the values and the keys of a map, not the names of properties and subclasses. When the class rejects its objects in an
  example without the omitted property, its text is not known, so every `default` with a text in it is left out. This
  needs an example that holds both classes and does not cover numbers or a property that is never encoded with its
  default.
- Once `withoutDefault` is used, a `default` whose contents the descriptors do not tell is left out as well: one with a
  value of a contextual serializer, of an overridden type that its descriptor does not call a primitive or an enum, or
  of a type argument that the compiler drops, or with JSON that differs from its descriptor. A serializer with
  another serial name that writes the class itself, as a string, a class or a map, is not recognised: name the
  property that holds such a value too, or use `withoutDefaults()`. The example of a body is published as given, with
  every value in it.
- A contextual serializer always needs a [schema override](#schema-overrides). A custom serializer needs none when its
  descriptor says what it writes, such as `PrimitiveKind.STRING` for a string.
- The JSON that an example is written as must have the JSON types of its schema. A serializer that writes, say, a string
  where its descriptor describes an object throws an `IllegalArgumentException` that names the path; describe such a
  type with `SchemaOverrides`.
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
  `List<Result<Int?>>` body or an `Envelope<Int?>(val result: Result<T>)`, can write one.
- Limitation: a type argument that the Kotlin compiler drops is the schema `{}`, which accepts any JSON. Some versions
  (2.4.21, but not 2.5.0) describe `T` as `kotlin.Unit` in a `Result<T>` inside another generic class, such as
  `Envelope<T>(val result: Result<T>)`, and below the first level of a recursive `Tree<T>`. The schemas of
  `Envelope<Int>` and `Envelope<String>` are then one. kotlinx.serialization cannot read such a
  value back, so an example that contains one has `default`s only for a class whose optional properties hold every such
  value in it. A property that really is a `Unit` is `{}` too, and because it looks the same, the other properties of
  its class have no `default`. On Kotlin 2.2.0, a `List`, `Map` or generic class of
  `Result<T>` inside a generic class, and a recursive `Tree<T>`, do not work: kotlinx.serialization itself fails to
  encode them.
- A name you give as definition id stays. Types that refer back to the type you renamed refer to that name and are
  called `<id>_<Name>`, such as `First_Pong` for a `Pong` that refers to a `Ping` with the id `First`; elsewhere they
  keep their names. An id that equals the name of another schema, such as a serial name that several classes share,
  fails in every route order.
- A non-empty list, set or object array of one `@Serializable` class as the example of a body is an `array` of it.
- A value class is rendered as what it wraps, as a property, list item, map value, map key or body example, and `null`
  is allowed when the property or anything it wraps allows it. `UByte`, `UShort`, `UInt` and `ULong` are integers with a
  `minimum` of 0. A value class cannot be a subclass in a sealed or open hierarchy. One that wraps itself, directly or
  through lists and maps, fails at the depth limit.
- Examples that are JSON elements, strings, numbers, generic classes or anything else without a class or object
  descriptor are rendered by http4k itself, as without this renderer.

Everything else throws an `IllegalArgumentException` that names the path to the property:

- maps with other keys, and `JsonElement` types and contextual serializers that no `SchemaOverrides` passed to the
  renderer describes;
- a polymorphic property without registered subclasses, with a subclass that is no class or object or has a property
  named like the discriminator, or with `useArrayPolymorphism` or `classDiscriminatorMode = NONE`.

A `Json` with a naming strategy or `classDiscriminatorMode = ALL_JSON_OBJECTS` is rejected too. Two different schemas
that would get one name throw an `IllegalStateException` instead of overwriting each other when at least one of them
comes from this renderer, also if the other was rendered by http4k. Two different schemas that http4k rendered alone
keep http4k's behaviour (the last one wins).

Use one `KotlinxApiRenderer` per contract: the instance remembers the schema names it has handed out.

### Schema overrides

`SchemaOverrides`, the third argument of `KotlinxApiRenderer`, gives the schema of a type that its descriptor does not
describe: a contextual serializer, a custom serializer or a `JsonElement` type.

<!-- snippet: samples/kotlin/src/main/kotlin/io/github/mrlarkyy/http4k/openapi/samples/overrides/Overrides.kt#schema-overrides -->
```kotlin
import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaLimits
import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.Contextual
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization

/** An amount of money in one currency. */
data class Money(
    val cents: Long,
    val currency: String,
)

/** Writes [Money] as one string, such as `1250 EUR`. */
object MoneyAsText : KSerializer<Money> {
    override val descriptor = PrimitiveSerialDescriptor("shop.Money", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: Money,
    ) = encoder.encodeString("${value.cents} ${value.currency}")

    override fun deserialize(decoder: Decoder): Money {
        val (cents, currency) = decoder.decodeString().split(' ')
        return Money(cents.toLong(), currency)
    }
}

/** Where a price applies. */
@Serializable
@SerialName("shop.Market")
data class Market(
    val region: String = "eu-1",
    val priority: Int = 1,
)

/** The body of the example route. */
@Serializable
@SerialName("shop.Price")
data class Price(
    @Contextual val total: Money,
    val attributes: JsonObject,
    val market: Market,
)

/** The format of the contract, which knows the serializer of [Money]. */
object ShopJson : ConfigurableKotlinxSerialization({
    serializersModule = SerializersModule { contextual(Money::class, MoneyAsText) }
})

/** A contract whose renderer is told the schemas that the descriptors do not give. */
fun pricesApi(): HttpHandler {
    val overrides =
        SchemaOverrides
            .Builder()
            .type(
                Money::class.java,
                buildJsonObject {
                    put("type", "string")
                    put("pattern", "^[0-9]+ [A-Z]{3}$")
                },
            ).serialName("kotlinx.serialization.json.JsonObject", buildJsonObject { put("type", "object") })
            .withoutDefault("shop.Market", "region")
            .build()
    val price = Price(Money(1250, "EUR"), buildJsonObject { put("color", "red") }, Market())
    val lens = ShopJson.run { Body.auto<Price>().toLens() }

    return contract {
        renderer =
            OpenApi3(
                ApiInfo("Prices API", "1.0.0"),
                ShopJson,
                apiRenderer = KotlinxApiRenderer(ShopJson, SchemaLimits(), overrides),
                version = OpenApiVersion._3_1_0,
            )
        descriptionPath = "/openapi.json"
        routes +=
            "/prices" meta {
                summary = "Set a price"
                description = "Sets the price from the request body."
                receiving(lens to price)
            } bindContract POST to { _: Request -> Response(OK) }
    }
}
```

The `components/schemas` of its document is:

<!-- snippet: samples/kotlin/src/test/resources/samples/overrides/overrides-schemas.json -->
```json
{
  "Price": {
    "type": "object",
    "properties": {
      "total": {
        "type": "string",
        "pattern": "^[0-9]+ [A-Z]{3}$"
      },
      "attributes": {
        "type": "object"
      },
      "market": {
        "$ref": "#/components/schemas/Market"
      }
    },
    "required": [
      "total",
      "attributes",
      "market"
    ]
  },
  "Market": {
    "type": "object",
    "properties": {
      "region": {
        "type": "string"
      },
      "priority": {
        "type": "integer",
        "format": "int32",
        "default": 1
      }
    }
  }
}
```

- `withoutDefault("shop.Market", "region")` leaves out the `default` of `region`, while `priority` keeps its own. The
  properties of `Price` itself could not have one next to `attributes`, whose overridden JSON is an object.
- `type(Money::class.java, schema)` applies to the contextual elements of a class and to body examples of it; a
  primitive class and its boxed class are one key. `serialName("shop.Money", schema)` applies to every type with that
  serial name. A contextual element is looked up by its class first and then by the serial name of its descriptor.
  `type(Base::class.java, schema)` also replaces the choice of an open polymorphic `Base`.
- An override is written inline, wherever its type occurs, and is nullable where the property is. Nothing behind it is
  read, so it has no defaults of its own. A map key needs an override with a scalar `type`. An override of a polymorphic
  base replaces the whole `oneOf`; an override of a subclass inside one fails.
- A schema is `{}` (any JSON) or has a single string `type`, and so has every schema nested in it. An `array` needs
  `items`. The other keywords allowed are `format`, `title`, `description`, `pattern`, `minLength`, `maxLength`,
  `minimum`, `maximum`, `multipleOf`, `minItems`, `maxItems`, `uniqueItems`, `minProperties`, `maxProperties`, `enum`,
  `properties`, `required`, `additionalProperties`, `default`, `example`, `deprecated`, `readOnly` and `writeOnly`.
  `$ref`, `nullable` and composition such as `anyOf` are rejected.
- A schema is at most 4096 characters of JSON and 16 objects or arrays deep, and one builder takes at most 1024
  overrides and omitted defaults. A schema outside these rules or a repeated key throws an `IllegalArgumentException`.
- An example whose JSON type contradicts the `type` of an override fails. Nothing else about an override is checked
  against your data: not a type that no example contains, a wrong `format` or `pattern`, extra or missing keys, or an
  override that no type uses.

## Supported versions

| Component               | Supported range                | Tested against            |
|-------------------------|--------------------------------|---------------------------|
| Kotlin (consumers)      | 2.2 and newer                  | 2.4.21 (build)            |
| JVM                     | 21                             | 21                        |
| http4k                  | 6.0.0.0 to 6.61.0.0            | lowest, current and newest |
| kotlinx.serialization   | 1.8.0 to 1.13.0                | lowest, current and newest |

The library is compiled against the lowest supported versions and its test suites also run against the current and
newest ones. The Kotlin and Java [samples](samples) are the exception: they are compiled and tested against the lowest
supported versions only. The filters samples run with the tests of `filters`, on all three.

http4k changed the `ApiInfo` constructor in 6.54.0.0, so code compiled against an earlier version does not link
against a later one. Construct `ApiInfo` in your own code against the http4k version you use; the library never
constructs it. Linkage tests check the http4k and kotlinx.serialization references of the `http4k` module, and the
http4k references of `filters`, against the lowest, current and newest versions.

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
a part that is not compared refers to its place, such as a callback, a response header, the `operationRef` of a link or
a changed schema keyword that the comparison does not model.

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

## Filters

`io.github.mrlarkyy:http4k-api-extras:0.1.0-SNAPSHOT` is a library of http4k server filters, and a client filter for
request ids. It is independent of the OpenAPI modules, needs JDK 21 and brings http4k-core. Until the first release,
publish it to your local Maven repository as described under [Install](#install).

### Problem details

`ProblemDetailsFilter` turns exceptions into `application/problem+json` responses (RFC 9457). A `ProblemMapper` gives
your own exceptions a status; a failed lens on the request becomes a 400 or 415 that names the parameter. Every other
exception becomes a 500 without details and is passed to `onUnhandled`, which by default logs it through
`System.Logger`. Errors that are not an `Exception`, such as an `OutOfMemoryError`, propagate.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/ProblemDetails.kt#problem-details -->
```kotlin
import io.github.mrlarkyy.http4k.extras.problem.Problem
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import io.github.mrlarkyy.http4k.extras.problem.problemFor
import org.http4k.core.HttpHandler
import org.http4k.core.Status
import org.http4k.core.then

/** Answers a missing item with 404 and every unmapped exception with a 500 without details. */
fun withProblemDetails(handler: HttpHandler): HttpHandler =
    ProblemDetailsFilter(listOf(problemFor<NoSuchElementException> { Problem(Status.NOT_FOUND) }))
        .then(handler)
```

An http4k contract answers its own errors, so give its renderer a `ProblemErrorResponseRenderer`. It needs
`org.http4k:http4k-api-openapi` on your classpath; this library does not bring it. The example below also needs
`org.http4k:http4k-format-kotlinx-serialization`. Mappers do not apply to these errors, and http4k still answers an
unsupported content type with its own empty 415.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/contract/ContractProblems.kt#contract-problems -->
```kotlin
import io.github.mrlarkyy.http4k.extras.problem.ProblemErrorResponseRenderer
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.format.KotlinxSerialization
import org.http4k.lens.Query
import org.http4k.lens.int

/** A contract whose own errors, such as a missing `limit` or an unknown path, are problem details. */
fun itemsContract(apiInfo: ApiInfo): HttpHandler {
    val limit = Query.int().required("limit")

    return contract {
        renderer = OpenApi3(apiInfo, KotlinxSerialization, errorResponseRenderer = ProblemErrorResponseRenderer())
        routes +=
            "/items" meta {
                queries += limit
            } bindContract GET to { request: Request -> Response(Status.OK).body("${limit(request)} items") }
    }
}
```

### Idempotency

`IdempotencyFilter` runs a request with an `Idempotency-Key` header once and replays the stored response to repeats.
A handler that throws, or answers with a response that is not stored (by default a 5xx, 408, 425 or 429), frees the
key: a retry runs it again, so effects made before the failure can happen twice.
Keys are separate per client, so `clientOf` has to return the identity that your authentication established. By default
(`IdempotencyOptions`):

- It covers `POST`, `PUT`, `PATCH` and `DELETE`; a request without a key passes (`required = false`).
- A key has up to 255 characters and the body of a request with a key up to 1 MiB.
- Responses below 500, except 408, 425 and 429, are replayed for 24 hours. Of a response body above 64 KiB only the fact
  that the request ran is kept, and a repeat gets a 409.
- A running request holds its key for 5 minutes. This has to exceed your slowest handler.

The default store, `InMemoryIdempotencyStore`, belongs to one instance and is lost on restart; it keeps at most 10000
entries and 64 MiB, so a full store can forget a response early. Implement `IdempotencyStore` to share keys between
instances.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/Idempotency.kt#idempotency -->
```kotlin
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.then

/**
 * Runs a request with an `Idempotency-Key` once per client.
 *
 * [principal] returns the identity that [authentication] established, never a header the caller chooses.
 */
fun withIdempotency(
    authentication: Filter,
    principal: (Request) -> String,
    handler: HttpHandler,
): HttpHandler =
    authentication
        .then(IdempotencyFilter(clientOf = principal))
        .then(handler)
```

### Request ids

`RequestIdPropagation` keeps a valid `X-Request-Id` of the incoming request or generates one, returns it in the response
and, with its `client` filter, adds it to outgoing requests. The id is bound to the thread that runs the handler: on
another thread, in a coroutine or while a response body is produced lazily, read `current()` while handling and pass it
to `withId` there.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/RequestIds.kt#request-ids -->
```kotlin
import io.github.mrlarkyy.http4k.extras.requestid.RequestIdPropagation
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.then

/** An app that calls [inventory] with the `X-Request-Id` of the request it is serving. */
fun withRequestIds(inventory: HttpHandler): HttpHandler {
    // Server and client have to come from the same instance.
    val requestIds = RequestIdPropagation()
    val outgoing = requestIds.client.then(inventory)
    return requestIds.server.then { outgoing(Request(Method.GET, "http://inventory/items")) }
}
```

### Conditional requests

`ConditionalRequestFilter` evaluates `If-Match` and `If-None-Match` (RFC 9110). A `GET` or `HEAD` whose `ETag` matches
`If-None-Match` is answered with 304; a write whose precondition does not hold is answered with 412 and does not reach
the handler. The check happens before the write, so two writes can both pass it: the write itself still has to compare
the version atomically.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/ConditionalRequests.kt#conditional-requests -->
```kotlin
import io.github.mrlarkyy.http4k.extras.conditional.ConditionalRequestFilter
import org.http4k.core.HttpHandler
import org.http4k.core.Method
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.etag.ETag
import org.http4k.core.then

/** One item that is read with `GET` and replaced with `PUT`, both guarded by its [version]. */
fun conditionalItem(
    version: () -> String,
    save: (String) -> Unit,
): HttpHandler =
    ConditionalRequestFilter { ETag(version(), weak = false) }
        .then { request ->
            // A real store compares the version in the write itself.
            if (request.method == Method.PUT) save(request.bodyString())
            Response(Status.OK).header("ETag", "\"${version()}\"")
        }
```

### Recommended order

From the outside in: request ids, so that every response carries one; problem details; authentication, so that 401 and
403 come before anything else; idempotency, which needs the authenticated client; conditional requests. A retry with the
same key is replayed without checking `If-Match` again, and a stored 412 is replayed too, so a retry with a newer
`If-Match` needs a new key.

<!-- snippet: samples/filters/src/main/kotlin/io/github/mrlarkyy/http4k/extras/samples/FilterStack.kt#filter-stack -->
```kotlin
import io.github.mrlarkyy.http4k.extras.conditional.ConditionalRequestFilter
import io.github.mrlarkyy.http4k.extras.idempotency.IdempotencyFilter
import io.github.mrlarkyy.http4k.extras.problem.ProblemDetailsFilter
import io.github.mrlarkyy.http4k.extras.requestid.RequestIdPropagation
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.etag.ETag
import org.http4k.core.then

/** All filters in the recommended order, the first one outermost. */
fun filterStack(
    authentication: Filter,
    principal: (Request) -> String,
    currentETag: (Request) -> ETag?,
    handler: HttpHandler,
): HttpHandler =
    RequestIdPropagation()
        .server
        .then(ProblemDetailsFilter())
        .then(authentication)
        .then(IdempotencyFilter(clientOf = principal))
        .then(ConditionalRequestFilter(currentETag))
        .then(handler)
```

### Supported http4k

The tests of the library, these examples included, run on all three entries of the version matrix. A linkage test
checks the http4k references of the library against each.

| Entry   | http4k   |
|---------|----------|
| lowest  | 6.0.0.0  |
| current | 6.61.0.0 |
| newest  | 6.61.0.0 |

## Known limitations

- Only the constructs listed in [What is supported](#what-is-supported) are rendered.
- Only the versions listed in [Supported versions](#supported-versions) are supported.
- A body without an example gets no schema.
- Without `KotlinxApiRenderer`, give every route a `description`. Without one, http4k 6.0.0.0 writes `null`, which is
  not valid OpenAPI (6.61.0.0 omits it).
- Declare a response on every route. Without one, http4k writes `"responses": {}`, which is not valid OpenAPI.
- Without `KotlinxApiRenderer`, declare one example per status and per request body. Several become a `oneOf` that the
  examples themselves can fail.
- With `KotlinxApiRenderer`, several examples of one type for one status or request body give the schema of that type.
  Examples of different types give an `anyOf` of their schemas: a body is valid when it matches any of them. The
  document says that the status or request body accepts each of these types, but not when which one is sent, and
  client generators may name such a union differently than a `oneOf`. A branch that http4k renders itself, such as one
  of a JSON element, requires no property. Use a sealed type when clients have to tell the types apart.
- Give a form body one example. With several, `KotlinxApiRenderer` writes `"type": "object"` without the fields of the
  form, because http4k leaves them out. Without the renderer, http4k writes an empty `oneOf`, which is not valid.
- Give each tag name one description. With two, http4k lists the tag twice, and tag names must be unique.
- Examples that http4k renders itself (every example without `KotlinxApiRenderer`, and for instance a JSON element
  with it) have these defects: an empty list in one makes rendering the document fail; a decimal such as `1.5` gives
  `"example": "1.5"` on a `number` property; and without `KotlinxApiRenderer`, http4k 6.0.0.0 gives an object schema
  `"required": []`, which is not valid OpenAPI 3.0.
- Contracts are checked against the official OpenAPI schemas for 3.0 and 3.1 on http4k 6.0.0.0 and 6.61.0.0, and for
  3.2.0, which 6.61.0.0 writes unless you choose a version, on 6.61.0.0; 6.0.0.0 cannot write 3.2.

## Modules

| Module  | Artifact                                                  | Contents                          |
|---------|-----------------------------------------------------------|-----------------------------------|
| `http4k`| `io.github.mrlarkyy:http4k-openapi-kotlinx`               | http4k contract integration       |
| `filters` | `io.github.mrlarkyy:http4k-api-extras`                  | http4k server and client filters, independent of the OpenAPI modules |
| `gradle-plugin` | `io.github.mrlarkyy:http4k-openapi-gradle-plugin`, not published yet | Gradle plugin, Gradle 9.0 and newer |

The `linkage-check` module holds the checks behind the linkage tests and is not published.

The `tests` module holds cross-module tests and is not published. The modules under [`samples`](samples) hold the
examples of this file; they are compiled and tested, not published.
The modules under [`reference-service/`](reference-service/README.md) are an example service, not published either.
`docker compose up` in that directory starts it.

## Build

- `./gradlew build`: compile, ktlint, tests on all version entries (the Kotlin and Java samples on the lowest only, the filters samples with the tests of `filters`, the Gradle plugin and `linkage-check` in one test run each), API check (Kotlin ABI validation).
- `./gradlew ktlintFormat`: fix formatting.
- `./gradlew testCurrent`: one version matrix entry (`testNewest` likewise).
- `./gradlew apiCheck`: verify the public API against the committed dumps.
- `./gradlew apiDump`: update the dumps, only for a deliberate API change.
- `./gradlew :tests:check -PapproveGolden=true`: rewrite approved golden files (refused on CI).

A test compares every code block of this file with its source. Change a code block in `samples/` first, then copy it
here. See [CONTRIBUTING.md](CONTRIBUTING.md) for more.

## License

Apache License 2.0, see [LICENSE](LICENSE).
