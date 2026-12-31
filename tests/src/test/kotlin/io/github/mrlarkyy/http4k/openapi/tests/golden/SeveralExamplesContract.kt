package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.lens.BiDiBodyLens

/** One contract whose bodies have several examples: of one type, of types that overlap and of JSON elements. */
object SeveralExamplesContract {
    @Serializable
    data class Entry(
        val id: String,
    )

    @Serializable
    data class Extended(
        val id: String,
        val note: String,
    )

    @Serializable
    sealed interface Shape

    @Serializable
    @SerialName("circle")
    data class Circle(
        val radius: Int,
    ) : Shape

    @Serializable
    @SerialName("square")
    data class Square(
        val side: Int,
    ) : Shape

    @Serializable
    data class Holder(
        val shape: Shape,
    )

    private val entry = Body.auto<Entry>().toLens()
    private val extended = Body.auto<Extended>().toLens()
    private val entries = Body.auto<List<Entry>>().toLens()
    private val holder = Body.auto<Holder>().toLens()
    private val element = Body.auto<JsonElement>().toLens()

    private val first = Entry("1")
    private val second = Entry("2")
    private val noted = Extended("3", "x")
    private val firstList = listOf(first)
    private val secondList = listOf(second, first)
    private val circle = Holder(Circle(1))
    private val square = Holder(Square(2))
    private val count = buildJsonObject { put("count", 1) }
    private val label = buildJsonObject { put("label", JsonPrimitive("a")) }

    /** The bodies that the lenses write for the examples of the request and of the response of [path]. */
    fun encoded(path: String): List<String> =
        when (path) {
            "/entries" -> listOf(encode(entry, first), encode(entry, second))
            "/entry-lists" -> listOf(encode(entries, firstList), encode(entries, secondList))
            "/overlapping" -> listOf(encode(entry, first), encode(extended, noted))
            "/shapes" -> listOf(encode(holder, circle), encode(holder, square))
            "/elements" -> listOf(encode(element, count), encode(element, label))
            else -> error("No route $path")
        }

    fun routes(): List<ContractRoute> =
        listOf(
            "/entries" meta {
                description = "One type twice."
                receiving(entry to first)
                receiving(entry to second)
                returning(OK, entry to first)
                returning(OK, entry to second)
            } bindContract POST to { _: Request -> Response(OK) },
            "/entry-lists" meta {
                description = "Two lists of one type."
                receiving(entries to firstList)
                receiving(entries to secondList)
                returning(OK, entries to firstList)
                returning(OK, entries to secondList)
            } bindContract POST to { _: Request -> Response(OK) },
            "/overlapping" meta {
                description = "Two types, one of which has all that the other requires."
                receiving(entry to first)
                receiving(extended to noted)
                returning(OK, entry to first)
                returning(OK, extended to noted)
            } bindContract POST to { _: Request -> Response(OK) },
            "/shapes" meta {
                description = "A sealed property."
                receiving(holder to circle)
                receiving(holder to square)
                returning(OK, holder to circle)
                returning(OK, holder to square)
            } bindContract POST to { _: Request -> Response(OK) },
        )

    /**
     * Kept apart from [routes]: http4k 6.0.0.0 writes an empty `required` list into the schema it builds for a JSON
     * element, which OpenAPI 3.0 does not allow.
     */
    fun elementRoute(): ContractRoute =
        "/elements" meta {
            description = "Two JSON elements."
            receiving(element to count)
            receiving(element to label)
            returning(OK, element to count)
            returning(OK, element to label)
        } bindContract POST to { _: Request -> Response(OK) }

    private fun <T : Any> encode(
        lens: BiDiBodyLens<T>,
        value: T,
    ): String = Response(OK).with(lens of value).bodyString()
}
