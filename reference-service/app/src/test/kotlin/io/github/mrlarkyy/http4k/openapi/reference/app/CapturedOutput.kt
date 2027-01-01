package io.github.mrlarkyy.http4k.openapi.reference.app

import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * Runs [block] and returns its result with everything written meanwhile to standard output, where SLF4J logs, to
 * standard error and to java.util.logging at any level, parameters and stack traces included.
 */
internal fun <T> capturingOutput(block: () -> T): Pair<T, String> {
    val output = ByteArrayOutputStream()
    val stream = PrintStream(output, true, Charsets.UTF_8)
    val handler =
        object : Handler() {
            override fun publish(record: LogRecord) {
                stream.println("${record.message} ${record.parameters.orEmpty().joinToString()}")
                record.thrown?.let { stream.println(it.stackTraceToString()) }
            }

            override fun flush() = Unit

            override fun close() = Unit
        }
    val rootLogger = Logger.getLogger("")
    val level = rootLogger.level
    val standardOut = System.out
    val standardError = System.err
    System.setOut(stream)
    System.setErr(stream)
    rootLogger.addHandler(handler)
    rootLogger.level = Level.ALL
    return try {
        block() to output.toString(Charsets.UTF_8)
    } finally {
        rootLogger.level = level
        rootLogger.removeHandler(handler)
        System.setOut(standardOut)
        System.setErr(standardError)
    }
}
