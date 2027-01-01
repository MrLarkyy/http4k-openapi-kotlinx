package io.github.mrlarkyy.http4k.extras.samples

import org.http4k.core.Method
import org.http4k.core.Request
import org.http4k.core.Status
import kotlin.test.Test
import kotlin.test.assertEquals

class ConditionalRequestsTest {
    @Test
    fun `a write with a stale If-Match is rejected before the item is saved`() {
        val saved = mutableListOf<String>()
        val app = conditionalItem(version = { "v2" }, save = { saved += it })

        val response = app(Request(Method.PUT, "/items/1").header("If-Match", "\"v1\"").body("pen"))

        assertEquals(Status.PRECONDITION_FAILED, response.status)
        assertEquals(emptyList(), saved)
    }

    @Test
    fun `a read with a matching If-None-Match is answered with 304`() {
        val app = conditionalItem(version = { "v2" }, save = {})

        val response = app(Request(Method.GET, "/items/1").header("If-None-Match", "\"v2\""))

        assertEquals(Status.NOT_MODIFIED, response.status)
    }
}
