package io.github.mrlarkyy.http4k.openapi.gradle.runner

import org.http4k.core.Method
import org.http4k.core.Request
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.system.exitProcess

/**
 * Entry point of the forked JVM, which runs in the project directory. Arguments are the provider and the document path.
 * Standard input is the absolute path, in UTF-8, of the directory for the results: files with fixed names, which
 * `GenerateOpenApiTask` reads.
 */
internal object RunnerMain {
    private const val MAX_FAILURE_LENGTH = 2000
    private const val MAX_TRACE_LENGTH = 20_000

    @JvmStatic
    fun main(args: Array<String>) {
        // Read to its end before the provider runs, which could read standard input too.
        val results = File(System.`in`.readBytes().decodeToString())
        var exitCode = 1
        try {
            generate(args[0], args[1], results)
            exitCode = 0
        } catch (failure: Throwable) {
            report(unwrap(failure), results)
        } finally {
            // Threads the user's code started must not keep the build waiting.
            exitProcess(exitCode)
        }
    }

    private fun generate(
        provider: String,
        documentPath: String,
        results: File,
    ) {
        val response = ContractProvider(provider).handler()(Request(Method.GET, documentPath))
        check(response.status.code in 200..299) {
            "GET $documentPath answered ${response.status.code}; documentPath must be the descriptionPath of the " +
                "contract"
        }
        response.body.stream.use {
            Files.copy(it, results.resolve("document.json").toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun report(
        failure: Throwable,
        results: File,
    ) {
        results.resolve("stacktrace.txt").writeText(failure.stackTraceToString().take(MAX_TRACE_LENGTH))
        results.resolve("failure.txt").writeText(failure.toString().take(MAX_FAILURE_LENGTH))
    }

    private tailrec fun unwrap(failure: Throwable): Throwable {
        val wrapper = failure is InvocationTargetException || failure is ExceptionInInitializerError
        val cause = failure.cause
        return if (wrapper && cause != null) unwrap(cause) else failure
    }
}
