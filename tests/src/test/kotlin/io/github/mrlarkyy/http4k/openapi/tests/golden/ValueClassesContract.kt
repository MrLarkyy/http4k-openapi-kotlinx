package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.Serializable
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

/** One contract with value classes wherever a value can be, and as the body itself. */
object ValueClassesContract {
    @Serializable
    @JvmInline
    value class Id(
        val value: String,
    )

    @Serializable
    @JvmInline
    value class MaybeId(
        val value: String?,
    )

    @Serializable
    @JvmInline
    value class Wrapped(
        val id: Id,
    )

    @Serializable
    data class Point(
        val x: Int,
    )

    @Serializable
    @JvmInline
    value class Location(
        val point: Point,
    )

    @Serializable
    data class Values(
        val id: Id,
        val optional: Id?,
        val inside: MaybeId,
        val wrapped: Wrapped,
        val location: Location,
        val small: UByte,
        val count: UInt,
        val total: ULong,
        val ids: List<Id>,
        val byName: Map<String, Id>,
        val byId: Map<Id, Int>,
        val fallback: Id = Id("none"),
        val retries: UInt = 3u,
    )

    private val values = Body.auto<Values>().toLens()
    private val id = Body.auto<Id>().toLens()
    private val maybe = Body.auto<MaybeId>().toLens()
    private val ids = Body.auto<List<Id>>().toLens()

    private val full =
        Values(
            id = Id("a"),
            optional = null,
            inside = MaybeId(null),
            wrapped = Wrapped(Id("w")),
            location = Location(Point(1)),
            small = 200u,
            count = 4000000000u,
            total = 18000000000000000000uL,
            ids = listOf(Id("b")),
            byName = mapOf("first" to Id("c")),
            byId = mapOf(Id("d") to 1),
        )

    /** The path of each route with the body that its lens writes for the example of its request and response. */
    fun encoded(): Map<String, String> =
        mapOf(
            "/values" to encode(values, full),
            "/id" to encode(id, Id("a")),
            "/maybe" to encode(maybe, MaybeId(null)),
            "/ids" to encode(ids, listOf(Id("a"))),
        )

    fun routes(): List<ContractRoute> =
        listOf(
            route("/values", "Value classes as properties.", values, full),
            route("/id", "A value class as the body.", id, Id("a")),
            route("/maybe", "A value class of a nullable value as the body.", maybe, MaybeId(null)),
            route("/ids", "A list of a value class as the body.", ids, listOf(Id("a"))),
        )

    private fun <T : Any> route(
        path: String,
        text: String,
        lens: BiDiBodyLens<T>,
        example: T,
    ): ContractRoute =
        path meta {
            description = text
            receiving(lens to example)
            returning(OK, lens to example)
        } bindContract POST to { _: Request -> Response(OK) }

    private fun <T : Any> encode(
        lens: BiDiBodyLens<T>,
        value: T,
    ): String = Response(OK).with(lens of value).bodyString()
}
