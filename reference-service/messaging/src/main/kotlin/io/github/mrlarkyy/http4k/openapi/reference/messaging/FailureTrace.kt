package io.github.mrlarkyy.http4k.openapi.reference.messaging

import java.sql.SQLException

private const val MAX_CAUSES = 5

/**
 * The classes and stack frames of [failure] and its causes, with the SQL state of database failures. Messages are left
 * out, as they can quote a record or a row.
 */
internal fun failureTrace(failure: Throwable): String =
    generateSequence(failure) { it.cause }
        .take(MAX_CAUSES)
        .joinToString("\ncaused by ") { cause ->
            val state = (cause as? SQLException)?.sqlState?.let { " (SQL state $it)" }.orEmpty()
            cause.javaClass.name + state + cause.stackTrace.joinToString("") { "\n\tat $it" }
        }
