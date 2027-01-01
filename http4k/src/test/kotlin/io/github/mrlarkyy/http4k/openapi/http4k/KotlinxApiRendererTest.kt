package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.JsonSchemaAccess
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaFixtures
import io.github.mrlarkyy.http4k.openapi.http4k.internal.definitionOrder
import io.github.mrlarkyy.http4k.openapi.http4k.internal.node
import kotlinx.serialization.Contextual
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonClassDiscriminator
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.modules.SerializersModule
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindWebhook
import org.http4k.contract.contract
import org.http4k.contract.jsonschema.JsonSchema
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiRenderer
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.Api
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.contract.webhook
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.routing.bind
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalSerializationApi::class)
class KotlinxApiRendererTest {
    enum class Side { LEFT }

    @Serializable
    data class Label(
        val text: String,
    )

    @Serializable
    @JvmInline
    value class Sku(
        val value: String,
    )

    @Serializable
    data class Priced(
        val sku: Sku,
        @Contextual val at: java.time.Instant,
    )

    @Serializable
    data class Note(
        val title: String,
        val body: String?,
    )

    @Serializable
    data class Coded(
        @Serializable(with = NumberWhenBad::class)
        val code: String,
        val size: Int = 1,
    )

    // Writes a number for "bad", which its descriptor does not say.
    object NumberWhenBad : KSerializer<String> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("NumberWhenBad", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: String,
        ) = if (value == "bad") encoder.encodeInt(1) else encoder.encodeString(value)

        override fun deserialize(decoder: Decoder): String = decoder.decodeString()
    }

    object InstantText : KSerializer<java.time.Instant> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("probe.Instant", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: java.time.Instant,
        ) = encoder.encodeString(value.toString())

        override fun deserialize(decoder: Decoder): java.time.Instant = java.time.Instant.parse(decoder.decodeString())
    }

    @Serializable
    data class Shelf(
        val numbers: List<Int>,
        val words: Set<String>,
        val rows: List<List<Label?>>,
        val byId: Map<Int, Label>,
        val bySide: Map<Side, Long>,
    )

    @Serializable
    data class Author(
        val books: List<Book>,
    )

    @Serializable
    data class Book(
        val author: Author?,
        val sequels: List<Book>,
    )

    @Serializable
    sealed interface Payment

    @Serializable
    @SerialName("cash")
    data class Cash(
        val amount: Int,
    ) : Payment

    @Serializable
    @SerialName("card")
    data class Card(
        val last4: String,
    ) : Payment

    @Serializable
    data class Rated(
        val country: String,
        val rate: Int = if (country == "CZ") 21 else 0,
    )

    @Serializable
    @SerialName("Name")
    data class NameInt(
        val value: Int,
    )

    @Serializable
    @SerialName("Name")
    data class NameText(
        val value: String,
    )

    @Serializable
    @SerialName("Name")
    data class NameLong(
        val value: Long,
    )

    @Serializable(with = IntCodeSerializer::class)
    data class IntCode(
        val value: Int,
    )

    @Serializable(with = TextCodeSerializer::class)
    data class TextCode(
        val value: String,
    )

    object IntCodeSerializer : KSerializer<IntCode> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Code", PrimitiveKind.INT)

        override fun serialize(
            encoder: Encoder,
            value: IntCode,
        ): Unit = encoder.encodeInt(value.value)

        override fun deserialize(decoder: Decoder): IntCode = IntCode(decoder.decodeInt())
    }

    object TextCodeSerializer : KSerializer<TextCode> {
        override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("Code", PrimitiveKind.STRING)

        override fun serialize(
            encoder: Encoder,
            value: TextCode,
        ): Unit = encoder.encodeString(value.value)

        override fun deserialize(decoder: Decoder): TextCode = TextCode(decoder.decodeString())
    }

    @Serializable
    data class Codes(
        val numbers: Box<IntCode>,
        val texts: Box<TextCode>,
    )

    @Serializable
    data class Till(
        val payment: Payment,
    )

    @Serializable
    @JsonClassDiscriminator("tag")
    sealed interface Tagged

    @Serializable
    @SerialName("alias")
    data class Alias(
        val name: String,
    ) : Tagged

    @Serializable
    data class Named(
        val value: Tagged,
    )

    @Serializable
    data class Box<T>(
        val value: T,
    )

    @Serializable
    data class Crate(
        val plain: Box<Int>,
        val nested: Box<Box<Int>>,
    )

    @Serializable
    data class Sack(
        val plain: Box<String>,
        val nested: Box<Box<String>>,
    )

    @Serializable
    data class Present(
        val box: Box<Int>,
        val label: String = "present",
    )

    @Serializable
    data class Absent(
        val box: Box<Int?>,
    )

    @Serializable
    @SerialName("Card")
    data class NumberCard(
        val value: Int,
    )

    @Serializable
    @SerialName("Card")
    data class TextCard(
        val value: String,
    )

    @Serializable
    data class Ping(
        val pongs: List<Pong>,
    )

    @Serializable
    data class Pong(
        val pings: List<Ping>,
    )

    @Serializable
    data class Node(
        val steps: List<Step>,
    )

    @Serializable
    sealed interface Step

    @Serializable
    data class Hop(
        val nodes: List<Node>,
    ) : Step

    @Serializable
    data object Stop : Step

    private val subject = KotlinxApiRenderer(KotlinxSerialization)
    private val http4k = OpenApi3ApiRenderer(KotlinxSerialization)
    private val item = SchemaFixtures.Item("a", 1, 2L, 1.5, true, SchemaFixtures.Inner("x"))

    @Test
    fun `a serializable example becomes a reference with its definitions`() {
        val schema = subject.toSchema(item, null, null)

        assertEquals(ref("Item"), JsonSchemaAccess.node(schema))
        assertEquals(listOf("Inner", "Item"), JsonSchemaAccess.definitionOrder(schema))
        val definitions = JsonSchemaAccess.definitions(schema)
        assertEquals(
            parse("""{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""),
            definitions.getValue("Inner"),
        )
        assertEquals(
            parse(
                """
                {"type":"object","properties":{
                  "name":{"type":"string"},"count":{"type":"integer","format":"int32"},
                  "big":{"type":"integer","format":"int64"},"price":{"type":"number","format":"double"},
                  "ok":{"type":"boolean"},"inner":{"${'$'}ref":"#/components/schemas/Inner"}},
                 "required":["name","count","big","price","ok","inner"]}
                """.trimIndent(),
            ),
            definitions.getValue("Item"),
        )
    }

    @Test
    fun `an object without properties has no required list`() {
        val schema = subject.toSchema(SchemaFixtures.Marker, null, null)

        assertEquals(
            mapOf("Marker" to parse("""{"type":"object","properties":{}}""")),
            JsonSchemaAccess.definitions(schema),
        )
    }

    @Test
    fun `the same type again gives the same output and a shared type is accepted`() {
        val first = subject.toSchema(item, null, null)
        val again = subject.toSchema(item, null, null)
        val sharing = subject.toSchema(SchemaFixtures.Wrapper(SchemaFixtures.Inner("y"), "l"), null, null)

        assertEquals(first, again)
        assertEquals(listOf("Inner", "Wrapper"), JsonSchemaAccess.definitionOrder(sharing))
        assertEquals(JsonSchemaAccess.definitions(first).getValue("Inner"), JsonSchemaAccess.definitions(sharing).getValue("Inner"))
    }

    @Test
    fun `an override id names the root and a prefix names every schema`() {
        val overridden = subject.toSchema(item, "Custom", null)
        val prefixed = KotlinxApiRenderer(KotlinxSerialization).toSchema(item, null, "api_")

        assertEquals(ref("Custom"), JsonSchemaAccess.node(overridden))
        assertEquals(listOf("Custom", "Inner"), JsonSchemaAccess.definitionOrder(overridden))
        assertEquals(ref("api_Item"), JsonSchemaAccess.node(prefixed))
        assertEquals(listOf("api_Inner", "api_Item"), JsonSchemaAccess.definitionOrder(prefixed))
        assertEquals(
            ref("api_Inner"),
            JsonSchemaAccess
                .definitions(prefixed)
                .getValue("api_Item")
                .jsonObject
                .getValue("properties")
                .jsonObject
                .getValue("inner"),
        )
    }

    @Test
    fun `an override id that another schema already uses fails`() {
        val failure = assertFailsWith<IllegalStateException> { subject.toSchema(item, "Inner", null) }

        assertTrue(failure.message.orEmpty().contains("Inner"), failure.message)
    }

    @Test
    fun `json elements are rendered as http4k renders them`() {
        val example: JsonElement = parse("""{"name":"a","count":1,"nested":{"id":"x"}}""")

        assertEquals(http4k.toSchema(example, null, null), subject.toSchema(example, null, null))
        assertEquals(http4k.toSchema(JsonPrimitive("a"), "Id", "p"), subject.toSchema(JsonPrimitive("a"), "Id", "p"))
    }

    @Test
    fun `examples that are not classes or objects are rendered as http4k renders them`() {
        assertEquals(outcome { http4k.toSchema("text", null, null) }, outcome { subject.toSchema("text", null, null) })
        assertEquals(outcome { http4k.toSchema(42, null, null) }, outcome { subject.toSchema(42, null, null) })
    }

    @Test
    fun `a class without a serializer is rendered as http4k renders it`() {
        val example = SchemaFixtures.NotSerializable("a")

        assertEquals(outcome { http4k.toSchema(example, null, null) }, outcome { subject.toSchema(example, null, null) })
    }

    @Test
    fun `an anonymous object, which http4k uses as a probe, is answered with an empty object schema`() {
        val probe = object {}

        assertEquals(http4k.toSchema(JsonObject(emptyMap()), null, "p"), subject.toSchema(probe, null, "p"))
    }

    @Test
    fun `two types with one schema name fail naming both serial names`() {
        subject.toSchema(SchemaFixtures.DupFirst("a"), null, null)

        val failure = assertFailsWith<IllegalStateException> { subject.toSchema(SchemaFixtures.DupSecond("b"), null, null) }

        val message = failure.message.orEmpty()
        assertTrue(message.contains("first.Dup") && message.contains("second.Dup"), message)
    }

    @Test
    fun `two classes with one serial name but different properties fail instead of sharing a schema`() {
        subject.toSchema(SchemaFixtures.SameV1("a"), null, null)

        val failure = assertFailsWith<IllegalStateException> { subject.toSchema(SchemaFixtures.SameV2("b"), null, null) }

        assertTrue(failure.message.orEmpty().contains("Schema name 'Same' is used by two different schemas"), failure.message)
    }

    @Test
    fun `a schema that http4k renders under a name this renderer uses fails`() {
        subject.toSchema(item, null, null)
        val example: JsonElement = parse("""{"other":1}""")

        val failure = assertFailsWith<IllegalStateException> { subject.toSchema(example, "Item", null) }

        assertTrue(failure.message.orEmpty().contains("Schema name 'Item' is used by two different schemas"), failure.message)
    }

    @Test
    fun `a long schema name is shortened in the message`() {
        val long = "x".repeat(300)
        subject.toSchema(item, long, null)

        val failure =
            assertFailsWith<IllegalStateException> {
                subject.toSchema(SchemaFixtures.Wrapper(SchemaFixtures.Inner("y"), "l"), long, null)
            }

        val message = failure.message.orEmpty()
        assertTrue(message.contains("...") && !message.contains("x".repeat(250)), message)
    }

    @Test
    fun `an unsupported property fails naming the type and the property`() {
        val example = SchemaFixtures.WithJsonElement(null)

        val failure = assertFailsWith<IllegalArgumentException> { subject.toSchema(example, null, null) }

        assertTrue(
            failure.message.orEmpty().contains("WithJsonElement.value: kotlinx.serialization.json.JsonElement not supported yet"),
            failure.message,
        )
    }

    @Test
    fun `lists and sets are arrays and maps are objects with their item and value schemas`() {
        val example = Shelf(listOf(1), setOf("a"), listOf(listOf(Label("x"), null)), mapOf(1 to Label("y")), mapOf(Side.LEFT to 2L))

        val schemas = JsonSchemaAccess.definitions(subject.toSchema(example, null, null))

        assertEquals(
            parse(
                """
                {"numbers":{"type":"array","items":{"type":"integer","format":"int32"}},
                 "words":{"type":"array","items":{"type":"string"}},
                 "rows":{"type":"array","items":{"type":"array","items":{"anyOf":[{"${'$'}ref":"#/components/schemas/Label"},
                   {"type":"object","nullable":true,"enum":[null]}]}}},
                 "byId":{"type":"object","additionalProperties":{"${'$'}ref":"#/components/schemas/Label"}},
                 "bySide":{"type":"object","additionalProperties":{"type":"integer","format":"int64"}}}
                """.trimIndent(),
            ),
            schemas.getValue("Shelf").jsonObject.getValue("properties"),
        )
    }

    @Test
    fun `types that recur through lists and nullable properties refer to each other`() {
        val schemas = JsonSchemaAccess.definitions(subject.toSchema(Author(listOf(Book(null, emptyList()))), null, null))

        assertEquals(setOf("Author", "Book"), schemas.keys)
        assertEquals(
            parse(
                """
                {"author":{"anyOf":[{"${'$'}ref":"#/components/schemas/Author"},{"type":"object","nullable":true,"enum":[null]}]},
                 "sequels":{"type":"array","items":{"${'$'}ref":"#/components/schemas/Book"}}}
                """.trimIndent(),
            ),
            schemas.getValue("Book").jsonObject.getValue("properties"),
        )
    }

    @Test
    fun `an openapi 3_0 document writes null with the nullable keyword`() {
        assertEquals(
            parse(
                """
                {"type":"object","properties":{
                  "text":{"type":"string","nullable":true},
                  "color":{"type":"string","enum":["dark-red","GREEN",null],"nullable":true},
                  "inner":{"anyOf":[{"${'$'}ref":"#/components/schemas/Inner"},
                    {"type":"object","nullable":true,"enum":[null]}]}},
                 "required":["text","color","inner"]}
                """.trimIndent(),
            ),
            formsSchema(OpenApiVersion._3_0_0),
        )
    }

    @Test
    fun `an openapi 3_1 document writes null as a type`() {
        assertEquals(
            parse(
                """
                {"type":"object","properties":{
                  "text":{"type":["string","null"]},
                  "color":{"type":["string","null"],"enum":["dark-red","GREEN",null]},
                  "inner":{"anyOf":[{"${'$'}ref":"#/components/schemas/Inner"},{"type":"null"}]}},
                 "required":["text","color","inner"]}
                """.trimIndent(),
            ),
            formsSchema(OpenApiVersion._3_1_0),
        )
    }

    @OptIn(ExperimentalSerializationApi::class)
    @Test
    fun `a sealed property is a choice of one variant per subclass under the configured discriminator`() {
        val renderer = KotlinxApiRenderer(ConfigurableKotlinxSerialization(json = { classDiscriminator = "kind" }))

        val schema = renderer.toSchema(Till(Cash(1)), null, null)

        assertEquals(
            parse(
                """
                {"oneOf":[{"${'$'}ref":"#/components/schemas/Payment_card"},{"${'$'}ref":"#/components/schemas/Payment_cash"}],
                 "discriminator":{"propertyName":"kind","mapping":{
                   "card":"#/components/schemas/Payment_card","cash":"#/components/schemas/Payment_cash"}}}
                """.trimIndent(),
            ),
            JsonSchemaAccess.definitions(schema).getValue("Payment"),
        )
        assertEquals(
            parse(
                """
                {"allOf":[{"${'$'}ref":"#/components/schemas/cash"},
                 {"type":"object","properties":{"kind":{"type":"string","enum":["cash"]}},"required":["kind"]}]}
                """.trimIndent(),
            ),
            JsonSchemaAccess.definitions(schema).getValue("Payment_cash"),
        )
    }

    @Test
    fun `the discriminator of the base class wins over the configured one`() {
        val renderer = KotlinxApiRenderer(ConfigurableKotlinxSerialization(json = { classDiscriminator = "kind" }))

        val schema = renderer.toSchema(Named(Alias("a")), null, null)

        val discriminator =
            JsonSchemaAccess
                .definitions(schema)
                .getValue("Tagged")
                .jsonObject
                .getValue("discriminator")
        assertEquals(parse("""{"propertyName":"tag","mapping":{"alias":"#/components/schemas/Tagged_alias"}}"""), discriminator)
    }

    @Test
    fun `a json that puts a discriminator on every class is rejected`() {
        val failure =
            assertFailsWith<IllegalArgumentException> {
                KotlinxApiRenderer(
                    ConfigurableKotlinxSerialization(json = { classDiscriminatorMode = ClassDiscriminatorMode.ALL_JSON_OBJECTS }),
                )
            }

        assertTrue(failure.message.orEmpty().contains("ALL_JSON_OBJECTS"), failure.message)
    }

    @Test
    fun `a json with a naming strategy is rejected`() {
        val snakeCase = ConfigurableKotlinxSerialization(json = { namingStrategy = JsonNamingStrategy.SnakeCase })

        assertFailsWith<IllegalArgumentException> { KotlinxApiRenderer(snakeCase) }
    }

    @Test
    fun `two renderers of one class each follow their own json`() {
        val lenient = ConfigurableKotlinxSerialization(json = { explicitNulls = false })
        val note = Note("a", null)

        val strict = KotlinxApiRenderer().toSchema(note, null, null)
        val relaxed = KotlinxApiRenderer(lenient).toSchema(note, null, null)

        assertEquals(parse("""["title","body"]"""), required(strict, "Note"))
        assertEquals(parse("""["title"]"""), required(relaxed, "Note"))
    }

    @Test
    fun `a rejected example does not change what the next one of its class renders`() {
        val used = KotlinxApiRenderer()
        assertFailsWith<IllegalArgumentException> { used.toSchema(Coded("bad"), null, null) }

        val after = used.toSchema(Coded("ok"), null, null)

        assertEquals(snapshot(KotlinxApiRenderer().toSchema(Coded("ok"), null, null)), snapshot(after))
    }

    @Test
    fun `eight threads rendering at once produce the same output as one`() {
        val wrapper = SchemaFixtures.Wrapper(SchemaFixtures.Inner("y"), "l")
        val priced = Priced(Sku("a"), java.time.Instant.EPOCH)
        val format =
            ConfigurableKotlinxSerialization(
                json = { serializersModule = SerializersModule { contextual(java.time.Instant::class, InstantText) } },
            )
        val overrides =
            SchemaOverrides
                .Builder()
                .type(java.time.Instant::class.java, buildJsonObject { put("type", "string") })
                .build()

        fun renderer() = KotlinxApiRenderer(format, SchemaLimits(), overrides)
        val expected =
            renderer().let {
                listOf(item, wrapper, priced).map { example -> snapshot(it.toSchema(example, null, null)) }
            }
        val shared = renderer()
        val barrier = CyclicBarrier(THREADS)
        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val futures =
                (1..THREADS).map { index ->
                    pool.submit<List<Snapshot>> {
                        barrier.await(30, TimeUnit.SECONDS)
                        val examples = listOf(item, wrapper, priced)
                        val order = if (index % 2 == 0) examples else examples.reversed()
                        val rendered = order.associateWith { snapshot(shared.toSchema(it, null, null)) }
                        examples.map { rendered.getValue(it) }
                    }
                }

            futures.forEach { assertEquals(expected, it.get(30, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `eight threads rendering generics with defaults at once produce the document of one`() {
        val answers = arrayOf(answer("/numbers", Crate(Box(1), Box(Box(2)))), answer("/present", Present(Box(1))))
        val expected = document(*answers)
        val shared = service(*answers)
        val barrier = CyclicBarrier(THREADS)
        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val futures =
                (1..THREADS).map {
                    pool.submit<JsonObject> {
                        barrier.await(30, TimeUnit.SECONDS)
                        described(shared)
                    }
                }

            futures.forEach { assertEquals(expected, it.get(30, TimeUnit.SECONDS)) }
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `a contract renders request and response schemas once under components`() {
        val lens = Body.auto<SchemaFixtures.Item>().toLens()
        for (version in listOf(OpenApiVersion._3_0_0, OpenApiVersion._3_1_0)) {
            val handler =
                contract {
                    renderer =
                        OpenApi3(
                            TestApiInfo.create("kotlinx", "v1"),
                            KotlinxSerialization,
                            apiRenderer = KotlinxApiRenderer(),
                            version = version,
                        )
                    descriptionPath = "/openapi.json"
                    routes +=
                        "/items" meta {
                            receiving(lens to item)
                            returning(OK, lens to item)
                        } bindContract POST to { _: Request -> Response(OK) }
                    routes +=
                        "/items" meta {
                            returning(OK, lens to item)
                        } bindContract GET to { _: Request -> Response(OK) }
                }

            val document = Json.parseToJsonElement(handler(Request(GET, "/openapi.json")).bodyString()).jsonObject

            val components = document.getValue("components").jsonObject
            val schemas = components.getValue("schemas").jsonObject
            assertEquals(listOf("Inner", "Item"), schemas.keys.toList(), version.toString())
            val paths = document.getValue("paths").jsonObject
            val operations = paths.getValue("/items").jsonObject
            val post = operations.getValue("post").jsonObject
            val responses = post.getValue("responses").jsonObject
            assertEquals(ref("Item"), content(post.getValue("requestBody")))
            assertEquals(ref("Item"), content(responses.getValue("200")))
        }
    }

    @Test
    fun `two routes sharing a definition id for examples that differ in values render as http4k renders them`() {
        val lens = Body.auto<JsonElement>().toLens()

        fun document(apiRenderer: ApiRenderer<Api<JsonElement>, JsonElement>): JsonElement {
            val handler =
                contract {
                    renderer = OpenApi3(TestApiInfo.create("kotlinx", "v1"), KotlinxSerialization, apiRenderer = apiRenderer)
                    descriptionPath = "/openapi.json"
                    routes +=
                        "/a" meta {
                            description = "First."
                            receiving(lens to parse("""{"name":"one"}"""), "Shared")
                        } bindContract POST to { _: Request -> Response(OK) }
                    routes +=
                        "/b" meta {
                            description = "Second."
                            receiving(lens to parse("""{"name":"two"}"""), "Shared")
                        } bindContract POST to { _: Request -> Response(OK) }
                }
            return Json.parseToJsonElement(handler(Request(GET, "/openapi.json")).bodyString())
        }

        // http4k 6.0.0.0 writes an empty required list, which OpenAPI 3.0 does not allow.
        val asHttp4k = document(OpenApi3ApiRenderer(KotlinxSerialization)).toString().replace("\"required\":[],", "")

        assertEquals(Json.parseToJsonElement(asHttp4k), document(KotlinxApiRenderer()))
    }

    @Test
    fun `generic instantiations get names from their element types whatever the route order`() {
        val numbers = answer("/numbers", Crate(Box(1), Box(Box(2))))
        val texts = answer("/texts", Sack(Box("a"), Box(Box("b"))))

        val document = document(numbers, texts)
        val swapped = document(texts, numbers)

        val schemas = schemas(document)
        assertEquals(
            listOf("Box_Box_Int", "Box_Box_String", "Box_Int", "Box_String", "Crate", "Sack"),
            schemas.keys.toList(),
        )
        assertEquals(document.getValue("components"), swapped.getValue("components"))
        assertEquals(
            parse("""{"type":"object","properties":{"value":${ref("Box_String")}},"required":["value"]}"""),
            schemas.getValue("Box_Box_String"),
        )
        assertEquals(
            parse(
                """{"type":"object","properties":{"plain":${ref("Box_Int")},"nested":${ref("Box_Box_Int")}},""" +
                    """"required":["plain","nested"]}""",
            ),
            schemas.getValue("Crate"),
        )
    }

    @Test
    fun `instantiations with equal element labels are told apart by a digest whatever the route order`() {
        val present = answer("/present", Present(Box(1)))
        val absent = answer("/absent", Absent(Box(null)))

        val schemas = schemas(document(present, absent))

        assertEquals(schemas, schemas(document(absent, present)))
        val boxes = schemas.keys.filter { it.startsWith("Box") }
        assertEquals(2, boxes.size)
        assertTrue(boxes.all { it.matches(Regex("Box_Int_[0-9a-f]{8}")) }, boxes.toString())
    }

    @Test
    fun `a root list and a single item share one schema and the list is an array of it`() {
        val document = document(answer("/one", item), answer("/many", listOf(item, item)))

        assertEquals(listOf("Inner", "Item"), schemas(document).keys.toList())
        assertEquals(parse("""{"type":"array","items":${ref("Item")}}"""), answered(document, "/many"))
    }

    // http4k hands the renderer only the objects, so the declared type of the list is not known here.
    @Test
    fun `a root list holding one subclass of a sealed type is an array of that class without a discriminator`() {
        val document = document(answer<List<Payment>>("/payments", listOf(Cash(5))))

        assertEquals(listOf("cash"), schemas(document).keys.toList())
        assertEquals(parse("""{"type":"array","items":${ref("cash")}}"""), answered(document, "/payments"))
    }

    @Test
    fun `the references of the paths follow a schema that the document renames`() {
        val document = document(answer("/numbers", NumberCard(1)), answer("/texts", listOf(TextCard("a"))))

        assertEquals(listOf("Card_Int", "Card_String"), schemas(document).keys.toList())
        assertEquals(ref("Card_Int"), answered(document, "/numbers"))
        assertEquals(parse("""{"type":"array","items":${ref("Card_String")}}"""), answered(document, "/texts"))
    }

    @Test
    fun `types that refer back to a renamed type are named after it in either route order`() {
        val renamed = answer("/first", Ping(emptyList()), "First")
        val plain = answer("/plain", Ping(emptyList()))

        val document = document(renamed, plain)
        val schemas = schemas(document)

        assertEquals(listOf("First", "First_Pong", "Ping", "Pong"), schemas.keys.toList())
        assertEquals(listOf(ref("First_Pong"), ref("First"), ref("Pong"), ref("Ping")), schemas.keys.map { items(schemas, it) })
        assertEquals(document.getValue("components"), document(plain, renamed).getValue("components"))
    }

    @Test
    fun `two ids for one recursive type give each its own cycle`() {
        val first = answer("/first", Ping(emptyList()), "First")
        val second = answer("/second", Ping(emptyList()), "Second")

        val schemas = schemas(document(first, second))

        assertEquals(listOf("First", "First_Pong", "Second", "Second_Pong"), schemas.keys.toList())
        assertEquals(
            listOf(ref("First_Pong"), ref("First"), ref("Second_Pong"), ref("Second")),
            schemas.keys.map { items(schemas, it) },
        )
    }

    @Test
    fun `a polymorphic type that refers back to a renamed type is named after it with its variants`() {
        val schemas = schemas(document(answer("/start", Node(emptyList()), "Start"), answer("/node", Node(emptyList()))))

        assertEquals(
            listOf("Hop", "Node", "Start", "Start_Hop", "Start_Step", "Start_Step_Hop", "Start_Step_Stop") +
                listOf("Step", "Step_Hop", "Step_Stop", "Stop"),
            schemas.keys.toList(),
        )
        assertEquals(ref("Start"), items(schemas, "Start_Hop"))
    }

    @Test
    fun `an id equal to a numbered name fails whichever comes first`() {
        val generics = Crate(Box(1), Box(Box(2)))
        subject.toSchema(generics, null, null)
        val other = KotlinxApiRenderer(KotlinxSerialization)
        other.toSchema(SchemaFixtures.Marker, "Box-2", null)

        assertFailsWith<IllegalStateException> { subject.toSchema(SchemaFixtures.Marker, "Box-2", null) }
        assertFailsWith<IllegalStateException> { other.toSchema(generics, null, null) }
    }

    @Test
    fun `a default that differs under another definition id is left out in either route order`() {
        val chosen = answer("/czech", Rated("CZ"), "Czech")
        val plain = answer("/other", Rated("US"))

        val schemas = schemas(document(chosen, plain))

        val expected = parse("""{"country":{"type":"string"},"rate":{"type":"integer","format":"int32"}}""")
        assertEquals(expected, child(schemas, "Rated").getValue("properties"))
        assertEquals(expected, child(schemas, "Czech").getValue("properties"))
        assertEquals(schemas, schemas(document(plain, chosen)))
    }

    @Test
    fun `an id equal to a serial name that several classes share fails in every route order`() {
        val id = answer("/id", NameInt(1), "Name")
        val text = answer("/text", NameText("a"))
        val long = answer("/long", NameLong(2L))
        val orders =
            listOf(
                listOf(id, text, long),
                listOf(id, long, text),
                listOf(text, id, long),
                listOf(text, long, id),
                listOf(long, id, text),
                listOf(long, text, id),
            )

        val messages = orders.map { order -> assertFailsWith<IllegalStateException> { document(*order.toTypedArray()) }.message }

        assertEquals(List(6) { "Schema name 'Name' is used by two different schemas: 'Name' and 'Name'" }, messages)
    }

    @Test
    fun `instantiations over primitives that share a serial name but not a kind are told apart`() {
        val document = document(answer("/codes", Codes(Box(IntCode(1)), Box(TextCode("a")))))

        assertEquals(2, schemas(document).keys.count { it.startsWith("Box") })
    }

    @Test
    fun `every reference of a webhook body resolves to a component schema`() {
        val till = Body.auto<Till>().toLens()
        val json = Body.auto<JsonElement>().toLens()
        val handler =
            contract {
                renderer =
                    OpenApi3(
                        TestApiInfo.create("kotlinx", "v1"),
                        KotlinxSerialization,
                        apiRenderer = KotlinxApiRenderer(),
                        version = OpenApiVersion._3_1_0,
                    )
                descriptionPath = "/openapi.json"
                webhook("paid") { "/paid" meta { receiving(till to Till(Cash(1))) } bindWebhook POST }
                webhook("raw") { "/raw" meta { receiving(json to parse("""{"inner":{"id":1}}""")) } bindWebhook POST }
            }

        val document = described(handler)

        val paid = child(child(child(document, "webhooks"), "paid"), "post")
        val raw = child(child(child(document, "webhooks"), "raw"), "post")
        assertEquals(ref("Till"), content(paid.getValue("requestBody")))
        assertTrue(references(raw).isNotEmpty())
        assertEquals(emptySet(), references(document) - schemas(document).keys)
    }

    // The component names that any $ref below element points to.
    private fun references(element: JsonElement): Set<String> =
        when (element) {
            is JsonObject -> {
                element.entries.flatMapTo(mutableSetOf()) { (key, value) ->
                    if (key == "\$ref") setOf(value.jsonPrimitive.content.substringAfterLast('/')) else references(value)
                }
            }

            is JsonArray -> {
                element.flatMapTo(mutableSetOf(), ::references)
            }

            else -> {
                emptySet()
            }
        }

    // The item reference of the only property, an array, of the schema called name.
    private fun items(
        schemas: JsonObject,
        name: String,
    ): JsonElement {
        val property = child(child(schemas, name), "properties").values.single()
        return child(property.jsonObject, "items")
    }

    private fun answered(
        document: JsonObject,
        path: String,
    ): JsonElement {
        val operation = child(child(document, "paths"), path).getValue("get")
        return content(child(operation.jsonObject, "responses").getValue("200"))
    }

    private inline fun <reified T : Any> answer(
        path: String,
        example: T,
        definitionId: String? = null,
    ): ContractRoute {
        val lens = Body.auto<T>().toLens()
        return path meta {
            returning(OK, lens to example, definitionId = definitionId)
        } bindContract GET to { _: Request -> Response(OK) }
    }

    private fun child(
        node: JsonObject,
        key: String,
    ): JsonObject = node.getValue(key).jsonObject

    private fun schemas(document: JsonObject): JsonObject = child(child(document, "components"), "schemas")

    private fun document(vararg answers: ContractRoute): JsonObject = described(service(*answers))

    private fun service(vararg answers: ContractRoute): HttpHandler =
        contract {
            renderer = OpenApi3(TestApiInfo.create("kotlinx", "v1"), KotlinxSerialization, apiRenderer = KotlinxApiRenderer())
            descriptionPath = "/openapi.json"
            answers.forEach { routes += it }
        }

    private fun described(service: HttpHandler): JsonObject =
        Json.parseToJsonElement(service(Request(GET, "/openapi.json")).bodyString()).jsonObject

    private fun formsSchema(version: OpenApiVersion): JsonElement {
        val lens = Body.auto<SchemaFixtures.Forms>().toLens()
        val handler =
            contract {
                renderer =
                    OpenApi3(
                        TestApiInfo.create("kotlinx", "v1"),
                        KotlinxSerialization,
                        apiRenderer = KotlinxApiRenderer(),
                        version = version,
                    )
                descriptionPath = "/openapi.json"
                routes +=
                    "/forms" meta {
                        returning(OK, lens to SchemaFixtures.Forms("a", null, null))
                    } bindContract GET to { _: Request -> Response(OK) }
            }

        val document = Json.parseToJsonElement(handler(Request(GET, "/openapi.json")).bodyString()).jsonObject
        return document
            .getValue("components")
            .jsonObject
            .getValue("schemas")
            .jsonObject
            .getValue("Forms")
    }

    private fun content(message: JsonElement): JsonElement =
        message.jsonObject
            .getValue("content")
            .jsonObject
            .getValue("application/json")
            .jsonObject
            .getValue("schema")

    private fun required(
        schema: JsonSchema<JsonElement>,
        name: String,
    ): JsonElement =
        JsonSchemaAccess
            .definitions(schema)
            .getValue(name)
            .jsonObject
            .getValue("required")

    private fun ref(name: String): JsonElement = parse("""{"${'$'}ref":"#/components/schemas/$name"}""")

    private fun parse(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun outcome(block: () -> JsonSchema<JsonElement>): Any = runCatching(block).fold({ it }, { it.javaClass })

    private fun snapshot(schema: JsonSchema<JsonElement>): Snapshot =
        Snapshot(JsonSchemaAccess.node(schema), JsonSchemaAccess.definitionOrder(schema), JsonSchemaAccess.definitions(schema))

    private data class Snapshot(
        val node: JsonElement,
        val order: List<String>,
        val definitions: Map<String, JsonElement>,
    )

    private companion object {
        const val THREADS = 8
    }
}
