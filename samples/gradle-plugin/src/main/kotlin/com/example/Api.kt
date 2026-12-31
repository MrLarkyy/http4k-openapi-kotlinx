package com.example

import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.OpenApiVersion
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.Jackson

/** The contract whose OpenAPI document the build generates and checks. */
fun api(): HttpHandler =
    contract {
        renderer =
            OpenApi3(
                ApiInfo("Items API", "1.0.0"),
                Jackson,
                version = OpenApiVersion._3_1_0,
            )
        descriptionPath = "/openapi.json"
        routes +=
            "/items" meta {
                summary = "List the items"
                description = "Lists all items."
                returning(OK to "The items.")
            } bindContract GET to { _: Request -> Response(OK) }
    }
