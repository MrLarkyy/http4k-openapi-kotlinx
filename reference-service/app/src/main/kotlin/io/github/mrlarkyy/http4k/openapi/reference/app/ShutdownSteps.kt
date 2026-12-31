package io.github.mrlarkyy.http4k.openapi.reference.app

import org.slf4j.LoggerFactory
import java.time.Duration

/** Closes what was added, the last first. Each step is bounded and runs even if an earlier one failed. */
internal class ShutdownSteps(
    private val timeout: Duration = Duration.ofSeconds(20),
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(ShutdownSteps::class.java)
    private val steps = ArrayDeque<Pair<String, () -> Unit>>()

    fun add(
        name: String,
        step: () -> Unit,
    ) {
        steps.addFirst(name to step)
    }

    @Synchronized
    override fun close() {
        while (steps.isNotEmpty()) {
            val (name, step) = steps.removeFirst()
            run(name, step)
        }
    }

    private fun run(
        name: String,
        step: () -> Unit,
    ) {
        // A thread of its own, so that a step that hangs can be left behind.
        val thread =
            Thread.ofPlatform().daemon().name("shutdown $name").start {
                try {
                    step()
                } catch (e: Exception) {
                    log.warn("Closing the {} failed", name, e)
                }
            }
        if (!thread.join(timeout)) log.warn("Closing the {} did not finish within {}", name, timeout)
    }
}
