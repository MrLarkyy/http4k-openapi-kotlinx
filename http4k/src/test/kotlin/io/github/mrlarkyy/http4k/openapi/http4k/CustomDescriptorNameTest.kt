package io.github.mrlarkyy.http4k.openapi.http4k

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import kotlin.test.Test
import kotlin.test.assertEquals

class CustomDescriptorNameTest {
    @Serializable(with = RenamedSerializer::class)
    data class Renamed<T>(
        val value: T,
    )

    /** Keeps one serial name for every type argument, so only the descriptor tells whether `null` is written. */
    @OptIn(ExperimentalSerializationApi::class)
    class RenamedSerializer<T>(
        private val inner: KSerializer<T>,
    ) : KSerializer<Renamed<T>> {
        override val descriptor: SerialDescriptor = SerialDescriptor("probe.Renamed", inner.descriptor)

        override fun serialize(
            encoder: Encoder,
            value: Renamed<T>,
        ) = inner.serialize(encoder, value.value)

        override fun deserialize(decoder: Decoder): Renamed<T> = Renamed(inner.deserialize(decoder))
    }

    @Serializable
    data class Holder<T>(
        val value: T,
    )

    @Serializable
    data class Plain(
        val holder: Holder<Renamed<Int>>,
    )

    @Serializable
    data class Maybe(
        val holder: Holder<Renamed<Int?>>,
    )

    private val plain: ContractRoute =
        "/plain" meta {
            returning(OK, Body.auto<Plain>().toLens() to Plain(Holder(Renamed(1))))
        } bindContract GET to { _: Request -> Response(OK) }

    private val maybe: ContractRoute =
        "/maybe" meta {
            returning(OK, Body.auto<Maybe>().toLens() to Maybe(Holder(Renamed<Int?>(null))))
        } bindContract GET to { _: Request -> Response(OK) }

    @Test
    fun `instantiations that differ only in nullability under one custom descriptor name get two schemas`() {
        val schemas = schemas(plain, maybe)

        val values =
            schemas
                .filterKeys { it.startsWith("Holder_Renamed_") }
                .values
                .map {
                    it.jsonObject
                        .getValue("properties")
                        .jsonObject
                        .getValue("value")
                }
        val expected =
            setOf(
                Json.parseToJsonElement("""{"type":"integer","format":"int32"}"""),
                Json.parseToJsonElement("""{"type":"integer","format":"int32","nullable":true}"""),
            )
        assertEquals(expected, values.toSet())
        assertEquals(schemas, schemas(maybe, plain))
    }

    private fun schemas(vararg answers: ContractRoute): JsonObject {
        val service =
            contract {
                renderer =
                    OpenApi3(
                        TestApiInfo.create("kotlinx", "v1"),
                        KotlinxSerialization,
                        apiRenderer = KotlinxApiRenderer(KotlinxSerialization),
                        version = OpenApiVersion._3_0_0,
                    )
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
}
