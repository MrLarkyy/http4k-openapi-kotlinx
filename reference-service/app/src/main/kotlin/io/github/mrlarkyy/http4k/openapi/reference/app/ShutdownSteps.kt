package io.github.mrlarkyy.http4k.openapi.reference.app

import org.slf4j.LoggerFactory
import java.time.Duration

/**
 * Closes what was added, the last first. Each step is bounded and runs even if an earlier one failed. An interrupt of
 * the closing thread skips nothing; the thread is interrupted again once every step had its turn.
 */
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
        var interrupted = false
        while (steps.isNotEmpty()) {
            val (name, step) = steps.removeFirst()
            if (run(name, step)) interrupted = true
        }
        if (interrupted) Thread.currentThread().interrupt()
    }

    /** Returns whether the wait for the step was interrupted. */
    private fun run(
        name: String,
        step: () -> Unit,
    ): Boolean {
        // A thread of its own, so that a step that hangs can be left behind.
        val thread =
            Thread.ofPlatform().daemon().name("shutdown $name").start {
                try {
                    step()
                } catch (e: Exception) {
                    log.warn("Closing the {} failed", name, e)
                }
            }
        val deadline = System.nanoTime() + timeout.toNanos()
        var interrupted = false
        while (true) {
            try {
                if (!thread.join(Duration.ofNanos(deadline - System.nanoTime()))) {
                    log.warn("Closing the {} did not finish within {}", name, timeout)
                }
                return interrupted
            } catch (_: InterruptedException) {
                interrupted = true
            }
        }
    }
}
