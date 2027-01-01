package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * What one renderer learned about each class, for at most [capacity] classes: the walk of its descriptor and what its
 * examples told about defaults. A class beyond the bound gets an entry that is not kept.
 *
 * Walking and probing run user code, which may call the renderer again. A thread that does so never waits for another
 * entry, so two threads whose classes render each other cannot deadlock.
 */
internal class ClassCache(
    private val capacity: Int,
) {
    private val entries = ConcurrentHashMap<Class<*>, Entry>()
    private val adding = ReentrantLock()
    private val busy = ConcurrentHashMap.newKeySet<Thread>()

    /** The number of classes that are kept. */
    val size: Int get() = entries.size

    /** The entry of [type]; ask once for each rendering, so that a class beyond the bound has one entry during it. */
    fun entryOf(type: Class<*>): Entry =
        entries[type]
            ?: adding.withLock {
                entries[type] ?: Entry(type).also { if (!isBusy() && entries.size < capacity) entries[type] = it }
            }

    private fun isBusy(): Boolean = Thread.currentThread() in busy

    private inline fun <T> busyWith(block: () -> T): T {
        val entered = busy.add(Thread.currentThread())
        try {
            return block()
        } finally {
            if (entered) busy.remove(Thread.currentThread())
        }
    }

    /** What is known about one class. */
    inner class Entry(
        private val type: Class<*>,
    ) {
        private val walking = ReentrantLock()

        @Volatile
        private var walked: WalkedSchema? = null
        private val examples = ProbedExamples()

        /**
         * The walk of the class, done by [walk] for the first caller while the others wait. A walk that fails is not
         * kept, and neither is this entry.
         */
        fun walk(walk: () -> WalkedSchema): WalkedSchema {
            walked?.let { return it }
            if (isBusy()) return walk()
            var result: WalkedSchema? = null
            try {
                return walking.withLock {
                    val schema = walked ?: busyWith(walk).also { walked = it }
                    result = schema
                    schema
                }
            } finally {
                // By identity, as another caller may have put a new entry there since.
                if (result == null) entries.remove(type, this)
            }
        }

        /** As [ProbedExamples.defaultsOf]. */
        fun defaultsOf(
            example: JsonObject,
            probe: (DecodingBudget) -> Map<String, Map<String, JsonElement>>,
        ): Map<String, Map<String, JsonElement>>? =
            examples.defaultsOf(example, mayWait = !isBusy()) { budget -> busyWith { probe(budget) } }
    }
}
