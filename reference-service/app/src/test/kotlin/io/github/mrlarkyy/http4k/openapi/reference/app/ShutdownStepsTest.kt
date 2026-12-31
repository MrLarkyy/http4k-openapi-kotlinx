package io.github.mrlarkyy.http4k.openapi.reference.app

import kotlin.test.Test
import kotlin.test.assertEquals

class ShutdownStepsTest {
    @Test
    fun `an interrupted close still runs every step and leaves the thread interrupted`() {
        val closed = mutableListOf<String>()
        val steps = ShutdownSteps()
        steps.add("pool") { closed.add("pool") }
        steps.add("server") { closed.add("server") }

        Thread.currentThread().interrupt()
        steps.close()
        val interrupted = Thread.interrupted()

        assertEquals(listOf("server", "pool") to true, closed to interrupted)
    }
}
