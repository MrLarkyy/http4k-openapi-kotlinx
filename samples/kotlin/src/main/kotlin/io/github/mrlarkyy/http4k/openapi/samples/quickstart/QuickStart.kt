package io.github.mrlarkyy.http4k.openapi.samples.quickstart

// snippet:start quick-start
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
// snippet:end quick-start
