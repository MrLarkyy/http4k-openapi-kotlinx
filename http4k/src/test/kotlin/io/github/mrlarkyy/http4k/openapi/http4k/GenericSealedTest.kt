package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRendererTest.Box
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
import kotlin.test.assertContains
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

    // A documented limitation, pinned so that a change of it is noticed: the descriptor of Outcome<Int?> equals that of
    // Outcome<Int>, so the schema says a value is never null although the JSON can hold null.
    @Test
    fun `a nullable type argument of a generic sealed type is described as non-null`() {
        val json = Json.encodeToString<Outcome<Int?>>(Ok(null))

        val schemas = schemas(answer("/maybe", MaybeReply(Err("no"))))

        assertEquals("""{"type":"ok","value":null}""", json)
        assertEquals(
            Json.parseToJsonElement(
                """{"type":"object","properties":{"value":{"type":"integer","format":"int32"}},"required":["value"]}""",
            ),
            schemas.getValue("ok"),
        )
    }

    // The descriptor of the inner chain claims Unit values where the JSON holds numbers.
    @Test
    fun `a recursive generic sealed type fails instead of rendering values of the wrong type`() {
        val failure = assertFailsWith<IllegalArgumentException> { schemas(answer("/numbers", IntChain(Stop("end")))) }

        assertContains(failure.message.orEmpty(), "IntChain.chain.link.next")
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
