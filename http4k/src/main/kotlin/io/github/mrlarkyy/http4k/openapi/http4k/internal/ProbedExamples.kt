package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.locks.ReentrantLock

/**
 * What the examples of one class told about defaults, by their JSON, so that each is read once, also when it told
 * nothing. The number of examples and the work to read all of them are bounded.
 */
internal class ProbedExamples {
    // Examples of one class are read one after another, so that they share the budget and none is read twice.
    private val lock = ReentrantLock()
    private val known = HashMap<JsonObject, Map<String, Map<String, JsonElement>>>()
    private val budget = DecodingBudget()

    /**
     * The defaults that [example] told, read by [probe] when it is new, or null once the class has more than
     * [MAX_EXAMPLES] different examples or they are too large to be read, after which it has no defaults.
     *
     * Without [mayWait], a caller that finds another thread reading reads [example] by itself and keeps nothing.
     */
    fun defaultsOf(
        example: JsonObject,
        mayWait: Boolean,
        probe: (DecodingBudget) -> Map<String, Map<String, JsonElement>>,
    ): Map<String, Map<String, JsonElement>>? {
        if (mayWait) {
            lock.lock()
        } else if (!lock.tryLock()) {
            return ProbedExamples().defaultsOf(example, true, probe)
        }
        try {
            if (isOverLimit()) return null
            val defaults = known[example] ?: probe(budget).also { known[example] = it }
            return defaults.takeUnless { isOverLimit() }
        } finally {
            lock.unlock()
        }
    }

    private fun isOverLimit(): Boolean = budget.isSpent || known.size > MAX_EXAMPLES

    private companion object {
        const val MAX_EXAMPLES = 256
    }
}
