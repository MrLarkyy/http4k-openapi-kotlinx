package io.github.mrlarkyy.http4k.openapi.tests.golden

import kotlinx.serialization.Serializable
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindCallback
import org.http4k.contract.bindContract
import org.http4k.contract.meta
import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization.auto
import org.http4k.lens.FormField
import org.http4k.lens.Query
import org.http4k.lens.Validator
import org.http4k.lens.webForm

/** One contract whose routes, query parameter, tag, form field and callback have no description. */
object MissingDescriptionsContract {
    @Serializable
    data class Item(
        val name: String,
    )

    fun routes(): List<ContractRoute> {
        val item = Body.auto<Item>().toLens()
        val form = Body.webForm(Validator.Strict, FormField.required("name")).toLens()
        val create =
            "/items" meta {
                tags += RouteTags.of("items", null)
                queries += Query.required("filter")
                receiving(item to Item("pen"))
                returning(OK, item to Item("pen"))
                callback("created") {
                    "{\$request.query.filter}" meta {
                        receiving(item to Item("pen"))
                        returning(OK)
                    } bindCallback POST
                }
            } bindContract POST to { _: Request -> Response(OK) }
        val submit =
            "/forms" meta {
                receiving(form)
                returning(OK)
            } bindContract POST to { _: Request -> Response(OK) }
        return listOf(create, submit)
    }
}
