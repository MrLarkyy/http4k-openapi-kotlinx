package io.github.mrlarkyy.http4k.openapi.reference.app

import io.github.mrlarkyy.http4k.openapi.reference.api.referenceApi
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.Transactor
import io.github.mrlarkyy.http4k.openapi.reference.domain.port.UnitOfWork
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.CancelOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.FindPayment
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PayOrder
import io.github.mrlarkyy.http4k.openapi.reference.domain.usecase.PlaceOrder
import java.net.Socket
import java.time.Clock
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals

class JettyServerTest {
    // None of these requests may reach a use case.
    private val untouched =
        object : Transactor {
            override fun <T> inTransaction(block: (UnitOfWork) -> T): T = error("No transaction expected")
        }
    private val api =
        referenceApi(
            PlaceOrder(untouched, Clock.systemUTC(), UUID::randomUUID),
            FindOrder(untouched),
            CancelOrder(untouched, Clock.systemUTC()),
            PayOrder(untouched, Clock.systemUTC(), UUID::randomUUID),
            FindPayment(untouched),
        )

    @Test
    fun `a request the server or http4k would answer alone still gets a request id and a problem body`() {
        val requests =
            listOf(
                "PROPFIND /orders HTTP/1.1",
                "GET /orders/%zz HTTP/1.1",
                "GET /orders HTTP/1.1\r\nX-Large: ${"a".repeat(20_000)}",
            )
        val server = jettyServer(api, "127.0.0.1", 0).start()

        val answers =
            try {
                requests.map { answer(server.port(), it) }
            } finally {
                server.stop()
            }

        assertEquals(
            listOf(
                """404 id=true application/problem+json {"type":"about:blank","title":"Not Found","status":404}""",
                """400 id=true application/problem+json {"type":"about:blank","title":"Bad Request","status":400}""",
                """431 id=true application/problem+json {"type":"about:blank","title":""" +
                    """"Request Header Fields Too Large","status":431}""",
            ),
            answers,
        )
    }

    // A raw socket: no HTTP client sends a malformed URI.
    private fun answer(
        port: Int,
        head: String,
    ): String {
        val response =
            Socket("127.0.0.1", port).use { socket ->
                socket.soTimeout = 10_000
                socket.getOutputStream().write("$head\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray())
                socket.getInputStream().readAllBytes().decodeToString()
            }
        val lines = response.substringBefore("\r\n\r\n").lines()
        val headers = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val identified = !headers["x-request-id"].isNullOrEmpty()
        val body = response.substringAfter("\r\n\r\n")
        return "${lines.first().split(' ')[1]} id=$identified ${headers["content-type"]?.substringBefore(';')} $body"
    }
}
