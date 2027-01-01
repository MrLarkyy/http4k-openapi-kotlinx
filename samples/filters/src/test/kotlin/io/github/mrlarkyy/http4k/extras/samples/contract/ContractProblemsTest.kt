package io.github.mrlarkyy.http4k.extras.samples.contract

import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals

class ContractProblemsTest {
    private val app = itemsContract(SampleApiInfo.create("Items API", "1.0.0"))

    @Test
    fun `a missing query parameter is answered with a 400 problem`() {
        val response = app(Request(Method.GET, "/items"))

        assertEquals(Status.BAD_REQUEST, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
    }

    @Test
    fun `an unknown path is answered with a 404 problem`() {
        val response = app(Request(Method.GET, "/unknown"))

        assertEquals(Status.NOT_FOUND, response.status)
        assertEquals("application/problem+json", response.header("content-type"))
    }
}
