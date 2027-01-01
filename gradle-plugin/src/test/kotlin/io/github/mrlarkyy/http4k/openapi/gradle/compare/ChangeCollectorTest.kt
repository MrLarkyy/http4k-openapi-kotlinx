package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ChangeCollectorTest {
    /** `/paths/~1a/get` has `old` in the baseline alone and `new` in the current document alone. */
    private val baseline = document("""{"paths":{"/a":{"get":{"old":{"x":1}}}},"components":{"schemas":{"S":{"type":"string"}}}}""")
    private val current = document("""{"paths":{"/a":{"get":{"new":{"y":1},"list":[{"z":1}]}}}}""")
    private val at = "/paths/~1a/get"

    private fun document(json: String): JsonObject = Json.parseToJsonElement(json) as JsonObject

    private fun listed(
        old: JsonObject = baseline,
        new: JsonObject = current,
        changes: ChangeCollector.() -> Unit,
    ): List<Pair<String, String>> =
        ChangeCollector(DocumentSide(old, "baseline"), DocumentSide(new, "current"))
            .apply(changes)
            .changes()
            .map { it.pointer to it.message }

    private fun pointer(
        written: String,
        message: String,
    ): String = listed { breaking(written, message) }.single().first

    @Test
    fun `what was removed is listed at the nearest element of the baseline`() {
        assertEquals("$at/old/x", pointer("$at/old/x", "x was removed"))
        assertEquals(at, pointer("$at/new/y", "y was removed"))
        assertEquals("/paths", pointer("/paths/~1b/get/servers", "a server was removed"))
    }

    @Test
    fun `what was added is listed at the nearest element of the current document`() {
        assertEquals("$at/new/y", pointer("$at/new/y", "y was added"))
        assertEquals(at, pointer("$at/old/x", "x was added"))
        assertEquals("$at/list", pointer("$at/list/1/z", "z was added"))
    }

    @Test
    fun `any other change is listed at the nearest element of either document`() {
        assertEquals("$at/old/x", pointer("$at/old/x", "changed"))
        assertEquals("$at/new/y", pointer("$at/new/y", "changed"))
        assertEquals("$at/old", pointer("$at/old/type", "changed"))
        assertEquals("$at/new", pointer("$at/new/type", "changed"))
    }

    @Test
    fun `a pointer that leads through a reference is kept`() {
        val referring = document("""{"a":{"${'$'}ref":"#/components/schemas/S"},"components":{"schemas":{"S":{"type":"string"}}}}""")

        val changes = listed(referring, referring) { breaking("/a/type", "changed") }

        assertEquals(listOf("/a/type" to "changed"), changes)
    }

    @Test
    fun `a change at the element that covers an added one names the added one`() {
        val changes =
            listed {
                covered("$at/new", "$at/old") {
                    breaking("$at/old/x", "x was removed")
                    breaking("$at/new/y", "y changed")
                    breaking("$at/older", "changed")
                }
            }

        assertEquals(
            listOf(
                at to "changed",
                "$at/new/y" to "y changed",
                "$at/old/x" to "for the added $at/new: x was removed",
            ),
            changes,
        )
    }

    @Test
    fun `a change of a removed element is listed there when the baseline has the place`() {
        val changes =
            listed {
                covered("$at/old", "$at/new", isRemoved = true) {
                    breaking("$at/new/x", "x changed")
                    breaking("$at/new/y", "y was added")
                }
            }

        assertEquals(
            listOf("$at/new/y" to "for the removed $at/old: y was added", "$at/old/x" to "x changed"),
            changes,
        )
    }
}
