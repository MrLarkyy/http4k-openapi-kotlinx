package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.http4k.contract.ContractRoute
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.format.KotlinxSerialization.auto

/**
 * One contract with a generic sealed type as a property: with two type arguments, nested in itself, recursive, and
 * inside generic classes, where the compiler plugin of kotlinx.serialization drops the type argument.
 */
object GenericSealedContract {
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
    data class Envelope<T>(
        val outcome: Outcome<T>,
    )

    @Serializable
    data class Batch<T>(
        val outcomes: List<Outcome<T>>,
    )

    @Serializable
    data class Page<T>(
        val items: List<T>,
        val first: T,
    )

    @Serializable
    sealed interface Search<T>

    @Serializable
    @SerialName("found")
    data class Found<T>(
        val page: Page<T>,
    ) : Search<T>

    @Serializable
    sealed interface Chain<T>

    @Serializable
    @SerialName("link")
    data class Link<T>(
        val value: T,
        val next: Chain<T>?,
    ) : Chain<T>

    @Serializable
    data class IntOutcome(
        val outcome: Outcome<Int>,
    )

    @Serializable
    data class TextOutcome(
        val outcome: Outcome<String>,
    )

    @Serializable
    data class NestedOutcome(
        val outcome: Outcome<Outcome<Int>>,
    )

    @Serializable
    data class IntEnvelope(
        val envelope: Envelope<Int>,
    )

    @Serializable
    data class TextEnvelope(
        val envelope: Envelope<String>,
    )

    @Serializable
    data class IntBatch(
        val batch: Batch<Int>,
    )

    @Serializable
    data class IntSearch(
        val search: Search<Int>,
    )

    @Serializable
    data class SearchHolder<T>(
        val search: Search<T>,
    )

    @Serializable
    data class HeldSearch(
        val holder: SearchHolder<Int>,
    )

    @Serializable
    data class IntChain(
        val chain: Chain<Int>,
    )

    /** A [route] that answers with the class called [component], and the [body] that its lens writes. */
    class Answer(
        val component: String,
        val body: String,
        val route: ContractRoute,
    )

    fun answers(): List<Answer> =
        listOf(
            answer("IntOutcome", IntOutcome(Ok(5))),
            answer("TextOutcome", TextOutcome(Ok("five"))),
            answer("NestedOutcome", NestedOutcome(Ok(Ok(5)))),
            answer("IntEnvelope", IntEnvelope(Envelope(Ok(5)))),
            answer("TextEnvelope", TextEnvelope(Envelope(Ok("five")))),
            answer("IntBatch", IntBatch(Batch(listOf(Ok(5), Err("no"))))),
            answer("IntSearch", IntSearch(Found(Page(listOf(5, 6), 5)))),
            answer("HeldSearch", HeldSearch(SearchHolder(Found(Page(listOf(5, 6), 5))))),
            answer("IntChain", IntChain(Link(1, Link(2, Link(3, null))))),
        )

    private inline fun <reified T : Any> answer(
        component: String,
        example: T,
    ): Answer {
        val lens = Body.auto<T>().toLens()
        val route =
            "/$component" meta {
                summary = "Read $component"
                tags += RouteTags.of("outcomes", "Outcome operations")
                description = "Returns one $component."
                returning(OK, lens to example)
            } bindContract GET to { _: Request -> Response(OK) }
        return Answer(component, Response(OK).with(lens of example).bodyString(), route)
    }
}
