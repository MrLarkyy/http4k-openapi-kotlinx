package io.github.mrlarkyy.http4k.openapi.http4k

import org.junit.jupiter.api.Tag
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/**
 * The time budgets of generation for [ReferenceContract], far above what was measured (6.5 ms for the first
 * generation, 15 microseconds for a repeated one), so that only a slowdown of the code exceeds them on a busy machine.
 */
@Tag("benchmark")
class GenerationBudgetTest {
    @Test
    fun `the first generation of a renderer stays within its budget`() {
        val median = medianOf { ReferenceContract.schema(ReferenceContract.renderer()) }

        assertTrue(median <= FIRST_BUDGET, "first generation took $median, budget $FIRST_BUDGET")
    }

    @Test
    fun `a repeated generation stays within its budget`() {
        val used = ReferenceContract.renderer()

        val median = medianOf { ReferenceContract.schema(used) }

        assertTrue(median <= REPEATED_BUDGET, "repeated generation took $median, budget $REPEATED_BUDGET")
    }

    private fun medianOf(generate: () -> Unit): Duration {
        repeat(WARM_UP) { generate() }
        return List(SAMPLES) { measureTime(generate) }.sorted()[SAMPLES / 2]
    }

    private companion object {
        const val WARM_UP = 500
        const val SAMPLES = 201
        val FIRST_BUDGET = 40.milliseconds
        val REPEATED_BUDGET = 200.microseconds
    }
}
