package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import io.github.mrlarkyy.http4k.openapi.http4k.internal.definitionOrder
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class DefaultValuesTest {
    private companion object {
        val constructed = AtomicInteger()
    }

    @Serializable
    enum class Size { SMALL, LARGE }

    @Serializable
    data class Settings(
        val name: String,
        val limit: Int = 10,
        val label: String? = null,
        val size: Size = Size.LARGE,
        val nested: Nested = Nested(),
    )

    @Serializable
    data class Nested(
        val depth: Int = 3,
    )

    @Serializable
    data class Holder(
        val child: Child?,
    )

    @Serializable
    data class Child(
        val id: String,
        val mode: String = "auto",
    )

    @Serializable
    data class Varying(
        val name: String,
        val size: Size,
        val random: Long = Random.nextLong(),
        val clock: Long = System.currentTimeMillis(),
        val slug: String = name,
        val shout: String = size.name,
        val fixed: Int = 7,
    )

    @Serializable
    data class Checked(
        val code: String,
        val copy: String = code,
        val fixed: Int = 7,
    ) {
        init {
            require(code == "ok") { "bad code" }
        }
    }

    @Serializable
    data class Page(
        val size: Int = 20,
        val limit: Int = size,
        val sort: String = "id",
    )

    @Serializable
    data class Taxed(
        val country: String,
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    data class Unfinished(
        val code: String,
        val fixed: Int = 7,
    ) {
        init {
            if (code != "ok") TODO()
        }
    }

    @Serializable
    data class Rejecting(
        val name: String = "",
    ) {
        init {
            constructed.incrementAndGet()
            require(name.isNotEmpty()) { "name is empty" }
        }
    }

    @Serializable
    data class Chain(
        val next: List<Chain>,
        val mark: Int = 1,
    )

    @Serializable
    data class Strict(
        val name: String = "",
    ) {
        init {
            require(name.isNotEmpty()) { "name is empty" }
        }
    }

    @Serializable
    data class Huge(
        val text: String = "x".repeat(5000),
        val short: String = "s",
    )

    @Serializable
    data class Owner(
        val name: String,
    )

    @Serializable
    data class Tagged(
        val owner: Owner,
        val nick: String?,
        val label: String = owner.name,
        val shown: String = nick ?: "none",
        val fixed: Int = 7,
    )

    @Serializable
    data class Cart(
        val items: List<String>,
        val prices: Map<Int, String>,
        val count: Int = items.size,
        val head: String = items.firstOrNull() ?: "none",
        val priced: Int = prices.size,
        val fixed: Int = 7,
    )

    @Serializable
    data class Catalog(
        val children: List<Child?>,
        val nested: Map<String, Nested>,
    )

    // The hash follows the mode, so another default moves the item within a hash set.
    @Serializable
    data class Hashed(
        val id: String,
        val mode: String = "auto",
    ) {
        override fun hashCode(): Int = mode.length
    }

    @Serializable
    data class Bag(
        val items: HashSet<Hashed>,
    )

    @Serializable
    @SerialName("Twin")
    data class FirstTwin(
        val same: Int = 1,
        val differs: Int = 2,
    )

    @Serializable
    @SerialName("Twin")
    data class SecondTwin(
        val same: Int = 1,
        val differs: Int = 3,
    )

    @Serializable
    sealed interface Shape

    @Serializable
    @SerialName("circle")
    data class Circle(
        val radius: Int,
        val unit: String = "cm",
    ) : Shape

    @Serializable
    @SerialName("dot")
    data object Dot : Shape

    @Serializable
    data class Outline(
        val shape: Shape,
        val frame: Shape?,
        val round: Boolean = shape is Circle,
        val framed: Boolean = frame != null,
    )

    @Serializable
    data class Canvas(
        val shape: Shape,
        val caption: String = shape.toString(),
    )

    @Test
    fun `a default of a sealed subclass is found and one read from that subclass is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Canvas(Circle(1, "mm")))

        assertEquals(parse("""{"type":"string","default":"cm"}"""), property(schemas, "circle", "unit"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Canvas", "caption"))
    }

    @Test
    fun `a default read from the subclass or the presence of a polymorphic value is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Outline(Circle(1), frame = null))

        assertEquals(parse("""{"type":"boolean"}"""), property(schemas, "Outline", "round"))
        assertEquals(parse("""{"type":"boolean"}"""), property(schemas, "Outline", "framed"))
    }

    @Test
    fun `defaults are the constructor values whatever the example holds and the format encodes`() {
        val example = Settings("a", limit = 99, label = "set", size = Size.SMALL, nested = Nested(8))

        for (encodeDefaults in listOf(true, false)) {
            val format = ConfigurableKotlinxSerialization(json = { this.encodeDefaults = encodeDefaults })
            val schemas = definitions(KotlinxApiRenderer(format), example)

            assertEquals(
                parse(
                    """
                    {"limit":{"type":"integer","format":"int32","default":10},
                     "label":{"type":"string","nullable":true,"default":null},
                     "size":{"type":"string","enum":["SMALL","LARGE"],"default":"LARGE"},
                     "nested":{"allOf":[{"${'$'}ref":"#/components/schemas/Nested"}],"default":{"depth":3}},
                     "name":{"type":"string"}}
                    """.trimIndent(),
                ),
                schemas.getValue("Settings").jsonObject.getValue("properties"),
            )
            assertEquals(
                parse("""{"depth":{"type":"integer","format":"int32","default":3}}"""),
                schemas.getValue("Nested").jsonObject.getValue("properties"),
            )
        }
    }

    @Test
    fun `a nested default is found by the first example that holds the nested object`() {
        val renderer = KotlinxApiRenderer()

        val without = definitions(renderer, Holder(null))
        val with = definitions(renderer, Holder(Child("1", "manual")))
        val after = definitions(renderer, Holder(null))

        assertEquals(parse("""{"type":"string"}"""), property(without, "Child", "mode"))
        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(with, "Child", "mode"))
        assertEquals(with, after)
    }

    @Test
    fun `a default that is not a constant is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Varying("a", Size.SMALL))

        assertEquals(parse("""{"type":"integer","format":"int64"}"""), property(schemas, "Varying", "random"))
        assertEquals(parse("""{"type":"integer","format":"int64"}"""), property(schemas, "Varying", "clock"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Varying", "slug"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Varying", "shout"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Varying", "fixed"))
    }

    @Test
    fun `a constructor that rejects changed values still gives the constant defaults`() {
        val schemas = definitions(KotlinxApiRenderer(), Checked("ok"))

        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Checked", "fixed"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Checked", "copy"))
    }

    @Test
    fun `a default copied from another optional property is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Page())

        assertEquals(parse("""{"type":"integer","format":"int32","default":20}"""), property(schemas, "Page", "size"))
        assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Page", "limit"))
        assertEquals(parse("""{"type":"string","default":"id"}"""), property(schemas, "Page", "sort"))
    }

    @Test
    fun `a default that two examples disagree on is left out whatever the order`() {
        for (examples in listOf(listOf(Taxed("CZ"), Taxed("US")), listOf(Taxed("US"), Taxed("CZ")))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }
            val schemas = definitions(renderer, examples.first())

            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Taxed", "rate"))
        }
    }

    @Test
    fun `a constructor with a TODO for other values still renders the constant defaults`() {
        val schemas = definitions(KotlinxApiRenderer(), Unfinished("ok"))

        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Unfinished", "fixed"))
    }

    @Test
    fun `an example is not decoded again for a second document`() {
        val renderer = KotlinxApiRenderer()
        val example = Rejecting("a")
        definitions(renderer, example)
        val afterFirst = constructed.get()

        definitions(renderer, example)

        assertEquals(afterFirst, constructed.get())
    }

    @Test
    fun `a default inside the items of a root list body is found`() {
        val schemas = definitions(KotlinxApiRenderer(), listOf(Child("1", "manual")))

        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(schemas, "Child", "mode"))
    }

    @Test
    fun `a deeply nested example of single item lists is read in reasonable time`() {
        val example = (1..40).fold(Chain(emptyList())) { child, _ -> Chain(listOf(child)) }

        val schemas = definitions(KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDepth = 100)), example)

        assertEquals(parse("""{"type":"integer","format":"int32","default":1}"""), property(schemas, "Chain", "mark"))
    }

    @Test
    fun `a constructor that rejects its own defaults renders the schema without them`() {
        val schemas = definitions(KotlinxApiRenderer(), Strict("a"))

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Strict", "name"))
    }

    @Test
    fun `a default longer than 4096 characters is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Huge())

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Huge", "text"))
        assertEquals(parse("""{"type":"string","default":"s"}"""), property(schemas, "Huge", "short"))
    }

    @Test
    fun `a default read from a nested object is left out`() {
        val schemas = definitions(KotlinxApiRenderer(), Tagged(Owner("a"), nick = null))

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Tagged", "label"))
        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Tagged", "shown"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Tagged", "fixed"))
    }

    @Test
    fun `a default read from the size or an entry of a list or map is left out`() {
        for (example in listOf(Cart(listOf("a"), mapOf(1 to "b")), Cart(emptyList(), emptyMap()))) {
            val schemas = definitions(KotlinxApiRenderer(), example)

            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Cart", "count"))
            assertEquals(parse("""{"type":"string"}"""), property(schemas, "Cart", "head"))
            assertEquals(parse("""{"type":"integer","format":"int32"}"""), property(schemas, "Cart", "priced"))
            assertEquals(parse("""{"type":"integer","format":"int32","default":7}"""), property(schemas, "Cart", "fixed"))
        }
    }

    @Test
    fun `defaults are found inside list items and map values`() {
        val example = Catalog(listOf(null, Child("1", "manual")), mapOf("a" to Nested(8)))

        val schemas = definitions(KotlinxApiRenderer(), example)

        assertEquals(parse("""{"type":"string","default":"auto"}"""), property(schemas, "Child", "mode"))
        assertEquals(parse("""{"type":"integer","format":"int32","default":3}"""), property(schemas, "Nested", "depth"))
    }

    @Test
    fun `a set that reorders its items gives no default read from another item`() {
        val example = Bag(hashSetOf(Hashed("a", "x"), Hashed("b", "yy")))

        val schemas = definitions(KotlinxApiRenderer(), example)

        assertEquals(parse("""{"type":"string"}"""), property(schemas, "Hashed", "mode"))
    }

    @Test
    fun `classes that share a schema keep no default they disagree on whatever the order`() {
        val expected =
            parse(
                """{"same":{"type":"integer","format":"int32","default":1},
                    "differs":{"type":"integer","format":"int32"}}""",
            )

        for (examples in listOf(listOf(FirstTwin(), SecondTwin()), listOf(SecondTwin(), FirstTwin()))) {
            val renderer = KotlinxApiRenderer()
            examples.forEach { definitions(renderer, it) }
            val schemas = definitions(renderer, examples.first())

            assertEquals(expected, schemas.getValue("Twin").jsonObject.getValue("properties"))
        }
    }

    private fun definitions(
        renderer: KotlinxApiRenderer,
        example: Any,
    ): Map<String, JsonElement> {
        val schema = renderer.toSchema(example, null, null)
        val definitions = JsonSchemaAccess.definitions(schema)
        return JsonSchemaAccess.definitionOrder(schema).associateWith(definitions::getValue)
    }

    private fun property(
        schemas: Map<String, JsonElement>,
        type: String,
        name: String,
    ): JsonElement =
        schemas
            .getValue(type)
            .jsonObject
            .getValue("properties")
            .jsonObject
            .getValue(name)

    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)
}
