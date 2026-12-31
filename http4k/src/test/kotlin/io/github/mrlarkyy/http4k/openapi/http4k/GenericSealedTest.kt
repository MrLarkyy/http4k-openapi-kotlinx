package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRendererTest.Box
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import org.http4k.contract.ContractRoute
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.ConfigurableKotlinxSerialization
import org.http4k.format.KotlinxSerialization
import org.http4k.routing.bind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class GenericSealedTest {
    @Serializable
    sealed interface Outcome<T>

    @Serializable
    @SerialName("ok")
    data class Ok<T>(
        val value: T,
    ) : Outcome<T>

    @Serializable
    @SerialName("err")
    data class Err<T>(
        val message: String,
    ) : Outcome<T>

    @Serializable
    data class IntReply(
        val outcome: Outcome<Int>,
    )

    @Serializable
    data class TextReply(
        val outcome: Outcome<String>,
    )

    @Serializable
    data class MaybeReply(
        val outcome: Outcome<Int?>,
    )

    @Serializable
    data class MaybeBoxReply(
        val outcome: Outcome<Box<Int>?>,
    )

    @Serializable
    data class ListReply(
        val outcome: Outcome<List<Int>>,
    )

    @Serializable
    data class SetReply(
        val outcome: Outcome<Set<Int>>,
    )

    @Serializable
    data class IntBoxReply(
        val box: Box<Outcome<Int>>,
    )

    @Serializable
    data class TextBoxReply(
        val box: Box<Outcome<String>>,
    )

    @Serializable
    data class NestedReply(
        val outcome: Outcome<Outcome<Int>>,
    )

    @Serializable
    data class Wrapped<T>(
        val outcome: Outcome<T>,
    )

    @Serializable
    data class IntWrapped(
        val wrapped: Wrapped<Int>,
    )

    @Serializable
    data class TextWrapped(
        val wrapped: Wrapped<String>,
    )

    @Serializable
    data class Titled<T>(
        val outcome: Outcome<T>,
        val title: String = "none",
    )

    @Serializable
    data class TitledReply(
        val titled: Titled<Int>,
    )

    @Serializable
    data class DoneReply(
        val done: Unit,
        val maybe: Unit?,
    )

    @Serializable
    sealed interface Chain<T>

    @Serializable
    @SerialName("link")
    data class Link<T>(
        val value: T,
        val next: Chain<T>?,
    ) : Chain<T>

    @Serializable
    @SerialName("stop")
    data class Stop<T>(
        val note: String,
    ) : Chain<T>

    @Serializable
    data class IntChain(
        val chain: Chain<Int>,
    )

    @Serializable
    data class TextChain(
        val chain: Chain<String>,
    )

    @Serializable
    @SerialName("Reply")
    sealed interface NumberAnswer

    @Serializable
    @SerialName("answer")
    data class NumberValue(
        val number: Int,
    ) : NumberAnswer

    @Serializable
    @SerialName("Reply")
    sealed interface TextAnswer

    @Serializable
    @SerialName("answer")
    data class TextContent(
        val text: String,
    ) : TextAnswer

    @Serializable
    data class NumberEnvelope(
        val answer: NumberAnswer,
    )

    @Serializable
    data class TextEnvelope(
        val answer: TextAnswer,
    )

    @Serializable
    abstract class Shape<T>

    @Serializable
    @SerialName("circle")
    data class Circle(
        val radius: Int,
    ) : Shape<Int>()

    @Serializable
    @SerialName("square")
    data class Square(
        val name: String,
    ) : Shape<String>()

    @Serializable
    data class IntShape(
        val shape: Shape<Int>,
    )

    @Serializable
    data class TextShape(
        val shape: Shape<String>,
    )

    object Shapes : ConfigurableKotlinxSerialization({
        serializersModule =
            SerializersModule {
                polymorphic(Shape::class) {
                    subclass(Circle::class, Circle.serializer())
                    subclass(Square::class, Square.serializer())
                }
            }
    })

    @Test
    fun `instantiations of a generic sealed type have their own variants whatever the route order`() {
        val numbers = answer("/numbers", IntReply(Err("no")))
        val texts = answer("/texts", TextReply(Err("no")))

        val schemas = schemas(numbers, texts)

        assertEquals(
            listOf("IntReply", "Outcome_Int", "Outcome_Int_err", "Outcome_Int_ok_Int", "Outcome_String") +
                listOf("Outcome_String_err", "Outcome_String_ok_String", "TextReply", "err", "ok_Int", "ok_String"),
            schemas.keys.toList(),
        )
        assertEquals(
            mapOf("err" to target("Outcome_Int_err"), "ok" to target("Outcome_Int_ok_Int")),
            mapping(schemas, "Outcome_Int"),
        )
        assertEquals(
            mapOf("err" to target("Outcome_String_err"), "ok" to target("Outcome_String_ok_String")),
            mapping(schemas, "Outcome_String"),
        )
        assertEquals(ref("err"), subclassOf(schemas, "Outcome_Int_err"))
        assertEquals(ref("err"), subclassOf(schemas, "Outcome_String_err"))
        assertEquals(ref("ok_Int"), subclassOf(schemas, "Outcome_Int_ok_Int"))
        assertEquals(ref("ok_String"), subclassOf(schemas, "Outcome_String_ok_String"))
        assertEquals(schemas, schemas(texts, numbers))
    }

    @Test
    fun `a generic class around a generic sealed type is named after it whatever the route order`() {
        val numbers = answer("/numbers", IntBoxReply(Box(Err("no"))))
        val texts = answer("/texts", TextBoxReply(Box(Err("no"))))

        val schemas = schemas(numbers, texts)

        assertEquals(
            listOf("Box_Outcome_Int", "Box_Outcome_String"),
            schemas.keys.filter { it.startsWith("Box") },
        )
        assertEquals(schemas, schemas(texts, numbers))
    }

    @Test
    fun `sealed instantiations with equal labels and their variants are told apart by a digest`() {
        val lists = answer("/lists", ListReply(Err("no")))
        val sets = answer("/sets", SetReply(Err("no")))

        val schemas = schemas(lists, sets)

        val variants = schemas.keys.filter { it.matches(Regex("Outcome_IntList_[0-9a-f]{8}_err")) }
        assertEquals(2, variants.size, schemas.keys.toString())
        assertEquals(
            variants.map { target(it) },
            variants.map { mapping(schemas, it.removeSuffix("_err")).getValue("err") },
        )
        assertEquals(schemas, schemas(sets, lists))
    }

    @Test
    fun `a definition id on one holder of a generic sealed type keeps both instantiations`() {
        val numbers = answer("/numbers", IntReply(Err("no")), "Numbers")
        val texts = answer("/texts", TextReply(Err("no")))

        val schemas = schemas(numbers, texts)

        assertEquals(
            listOf("Numbers", "Outcome_Int", "Outcome_Int_err", "Outcome_Int_ok_Int", "Outcome_String") +
                listOf("Outcome_String_err", "Outcome_String_ok_String", "TextReply", "err", "ok_Int", "ok_String"),
            schemas.keys.toList(),
        )
        assertEquals(schemas, schemas(texts, numbers))
    }

    // The descriptor of a property of type Outcome<Int?> equals that of Outcome<Int>, and so does what its serializer
    // accepts. Pinned so that a change in kotlinx.serialization is noticed.
    @Test
    fun `a nullable type argument of a generic sealed property is non-null like the JSON it can hold`() {
        val schemas = schemas(answer("/maybe", MaybeReply(Err("no"))))

        assertEquals(
            Json.parseToJsonElement(
                """{"type":"object","properties":{"value":{"type":"integer","format":"int32"}},"required":["value"]}""",
            ),
            schemas.getValue("ok"),
        )
        assertFailsWith<NullPointerException> { Json.encodeToString(MaybeReply(Ok(null))) }
        assertFailsWith<NullPointerException> { Json.encodeToString(MaybeBoxReply(Ok(null))) }
        assertFailsWith<SerializationException> {
            Json.decodeFromString<MaybeReply>("""{"outcome":{"type":"ok","value":null}}""")
        }
    }

    @Test
    fun `only the serializer of the generic sealed type itself writes null for a nullable type argument`() {
        assertEquals("""{"type":"ok","value":null}""", Json.encodeToString<Outcome<Int?>>(Ok(null)))
    }

    // Kotlin 2.4.21 describes the type argument as Unit there, although the JSON holds the real value. A compiler that
    // keeps it, such as 2.5.0, gives other schemas here and in the tests of the recursive type and the defaults.
    @Test
    fun `a generic sealed type inside a generic class has values of any type whatever the route order`() {
        val numbers = answer("/numbers", IntWrapped(Wrapped(Ok(5))))
        val texts = answer("/texts", TextWrapped(Wrapped(Ok("a"))))
        val direct = answer("/direct", IntReply(Ok(5)))

        val schemas = schemas(numbers, texts, direct)

        assertEquals(
            listOf("IntReply", "IntWrapped", "Outcome_Any", "Outcome_Any_err", "Outcome_Any_ok_Any", "Outcome_Int") +
                listOf("Outcome_Int_err", "Outcome_Int_ok_Int", "TextWrapped", "Wrapped", "err", "ok_Any", "ok_Int"),
            schemas.keys.toList(),
        )
        assertEquals(
            Json.parseToJsonElement("""{"type":"object","properties":{"value":{}},"required":["value"]}"""),
            schemas.getValue("ok_Any"),
        )
        assertEquals(schemas, schemas(direct, texts, numbers))
    }

    @Test
    fun `a recursive generic sealed type has values of any type below its first level whatever the route order`() {
        val numbers = answer("/numbers", IntChain(Link(1, Link(2, Stop("end")))))
        val texts = answer("/texts", TextChain(Link("a", Stop("end"))))

        val schemas = schemas(numbers, texts)

        assertEquals(
            listOf("Chain_Any_Chain", "Chain_Int_Chain_Any_Chain", "Chain_String_Chain_Any_Chain"),
            schemas.keys.filter { it.startsWith("Chain") && "link" !in it && "stop" !in it },
        )
        assertEquals(
            Json.parseToJsonElement("""{"type":"integer","format":"int32"}"""),
            properties(schemas, "link_Int_Chain_Any_Chain").getValue("value"),
        )
        assertEquals(JsonObject(emptyMap()), properties(schemas, "link_Any_Chain_Any_Chain").getValue("value"))
        assertEquals(schemas, schemas(texts, numbers))
    }

    @Test
    fun `a generic sealed type nested in itself keeps the type of the inner value`() {
        val nested = answer("/nested", NestedReply(Ok(Ok(5))))
        val numbers = answer("/numbers", IntReply(Ok(5)))

        val schemas = schemas(nested, numbers)

        assertEquals(ref("Outcome_Int"), properties(schemas, "ok_Outcome_Int").getValue("value"))
        assertEquals(
            Json.parseToJsonElement("""{"type":"integer","format":"int32"}"""),
            properties(schemas, "ok_Int").getValue("value"),
        )
        assertEquals(schemas, schemas(numbers, nested))
    }

    // kotlinx.serialization writes the value of a dropped type argument but cannot read it back.
    @Test
    fun `an example with a value of a dropped type argument tells no defaults`() {
        val schemas = schemas(answer("/titled", TitledReply(Titled(Ok(5)))))

        assertEquals(Json.parseToJsonElement("""{"type":"string"}"""), properties(schemas, "Titled").getValue("title"))
        assertFailsWith<SerializationException> {
            Json.decodeFromString<TitledReply>("""{"titled":{"outcome":{"type":"ok","value":5}}}""")
        }
    }

    @Test
    fun `a property of type Unit accepts any JSON`() {
        val schemas = schemas(answer("/done", DoneReply(Unit, null)))

        assertEquals(
            Json.parseToJsonElement("""{"type":"object","properties":{"done":{},"maybe":{}},"required":["done","maybe"]}"""),
            schemas.getValue("DoneReply"),
        )
    }

    @Test
    fun `sealed types with one serial name but other subclass properties fail instead of sharing a schema`() {
        val numbers = answer("/numbers", NumberEnvelope(NumberValue(1)))
        val texts = answer("/texts", TextEnvelope(TextContent("a")))

        assertFailsWith<IllegalStateException> { schemas(numbers, texts) }
    }

    // The serializer of an open base carries no type argument, so there is nothing to tell the two apart by.
    @Test
    fun `instantiations of a generic base of open polymorphism are one schema`() {
        val circle = answer("/circle", IntShape(Circle(1)), format = Shapes)
        val square = answer("/square", TextShape(Square("a")), format = Shapes)

        val schemas = schemas(circle, square, format = Shapes)

        assertEquals(
            listOf("IntShape", "Shape", "Shape_circle", "Shape_square", "TextShape", "circle", "square"),
            schemas.keys.toList(),
        )
        assertEquals(
            mapOf("circle" to target("Shape_circle"), "square" to target("Shape_square")),
            mapping(schemas, "Shape"),
        )
    }

    private inline fun <reified T : Any> answer(
        path: String,
        example: T,
        definitionId: String? = null,
        format: ConfigurableKotlinxSerialization = KotlinxSerialization,
    ): ContractRoute {
        val lens = format.run { Body.auto<T>().toLens() }
        return path meta {
            returning(OK, lens to example, definitionId = definitionId)
        } bindContract GET to { _: Request -> Response(OK) }
    }

    private fun schemas(
        vararg answers: ContractRoute,
        format: ConfigurableKotlinxSerialization = KotlinxSerialization,
    ): JsonObject {
        val service =
            contract {
                renderer = OpenApi3(TestApiInfo.create("kotlinx", "v1"), format, apiRenderer = KotlinxApiRenderer(format))
                descriptionPath = "/openapi.json"
                answers.forEach { routes += it }
            }
        val document = Json.parseToJsonElement(service(Request(GET, "/openapi.json")).bodyString()).jsonObject
        return document
            .getValue("components")
            .jsonObject
            .getValue("schemas")
            .jsonObject
    }

    private fun properties(
        schemas: JsonObject,
        name: String,
    ): JsonObject =
        schemas
            .getValue(name)
            .jsonObject
            .getValue("properties")
            .jsonObject

    private fun mapping(
        schemas: JsonObject,
        name: String,
    ): Map<String, String> =
        schemas
            .getValue(name)
            .jsonObject
            .getValue("discriminator")
            .jsonObject
            .getValue("mapping")
            .jsonObject
            .mapValues { it.value.jsonPrimitive.content }

    private fun subclassOf(
        schemas: JsonObject,
        variant: String,
    ): JsonElement =
        schemas
            .getValue(variant)
            .jsonObject
            .getValue("allOf")
            .jsonArray
            .first()

    private fun target(name: String): String = "#/components/schemas/$name"

    private fun ref(name: String): JsonElement = Json.parseToJsonElement("""{"${'$'}ref":"${target(name)}"}""")
}
