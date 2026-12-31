package sample

import io.github.mrlarkyy.http4k.openapi.http4k.KotlinxApiRenderer
import org.http4k.contract.contract
import org.http4k.contract.meta
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.format.KotlinxSerialization
import org.http4k.format.KotlinxSerialization.auto
import java.io.File
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** A working provider. */
public fun api(): HttpHandler = contractOf("sample", "/items")

/** For a provider written in the test build's own source. */
public fun contractAt(path: String): HttpHandler = contractOf("sample", path)

/** The title names the process that ran the provider. */
public fun processIdApi(): HttpHandler = contractOf(ProcessHandle.current().pid().toString(), "/items")

/** The title is the text of a file that is named relative to the project. */
public fun fileTitleApi(): HttpHandler = contractOf(File("config/title.txt").readText(), "/items")

/** Throws. */
public fun broken(): HttpHandler = error("the sample contract is broken")

/** Throws with a stack trace longer than the build logs. */
public fun verbose(): HttpHandler = error("x".repeat(30_000))

/** Returns no handler. */
public fun wrongType(): String = "not a handler"

/** Ends the JVM successfully before anything is written. */
public fun exiting(): HttpHandler = exitProcess(0)

/** Leaves a thread behind that would keep the JVM alive for ever. */
public fun lingering(): HttpHandler {
    thread(isDaemon = false) { Thread.sleep(Long.MAX_VALUE) }
    return api()
}

private fun contractOf(
    title: String,
    path: String,
): HttpHandler {
    val item = Item("pen", 3)
    val lens = Body.auto<Item>().toLens()

    return contract {
        renderer =
            OpenApi3(
                SampleApiInfo.create(title),
                KotlinxSerialization,
                apiRenderer = KotlinxApiRenderer(KotlinxSerialization),
            )
        descriptionPath = "/openapi.json"
        routes +=
            path meta {
                receiving(lens to item)
                returning(OK, lens to item)
            } bindContract POST to { _: Request -> Response(OK) }
    }
}
