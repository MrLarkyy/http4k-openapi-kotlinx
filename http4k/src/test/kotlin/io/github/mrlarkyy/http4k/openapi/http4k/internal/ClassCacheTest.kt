package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ClassCacheTest {
    private val cache = ClassCache(capacity = 2)
    private val walks = AtomicInteger()
    private val pool: ExecutorService = Executors.newFixedThreadPool(THREADS) { Thread(it).apply { isDaemon = true } }

    @AfterTest
    fun stop() {
        pool.shutdownNow()
    }

    @Test
    fun `a class asked for again is not walked again`() {
        walkOf(String::class.java)
        walkOf(String::class.java)

        assertEquals(1, walks.get())
    }

    @Test
    fun `a caller that arrives during a walk waits for its result`() {
        val walking = CountDownLatch(1)
        val release = CountDownLatch(1)
        val first =
            pool.submit<WalkedSchema> {
                walkOf(String::class.java) {
                    walking.countDown()
                    release.await()
                }
            }
        walking.await(TIMEOUT, TimeUnit.SECONDS)
        val second = FutureTask { walkOf(String::class.java) }
        val waiter = thread(isDaemon = true) { second.run() }

        awaitParked(waiter)
        release.countDown()

        assertSame(first.get(TIMEOUT, TimeUnit.SECONDS), second.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(1, walks.get())
    }

    @Test
    fun `a walk that fails leaves no entry and is tried again`() {
        assertFailsWith<IllegalArgumentException> { walkOf(String::class.java) { require(false) { "unsupported" } } }
        val kept = cache.size
        walkOf(String::class.java)

        assertEquals(0, kept)
        assertEquals(2, walks.get())
    }

    @Test
    fun `classes beyond the capacity are walked without being kept also with parallel callers`() {
        val types = listOf(String::class.java, Int::class.java, Long::class.java, Char::class.java)
        val start = CountDownLatch(1)
        val results =
            (1..THREADS).map { index ->
                pool.submit<WalkedSchema> {
                    start.await()
                    walkOf(types[index % types.size])
                }
            }

        start.countDown()

        assertEquals(List(THREADS) { SCHEMA }, results.map { it.get(TIMEOUT, TimeUnit.SECONDS) })
        assertEquals(2, cache.size)
    }

    @Test
    fun `two threads walking classes that ask for each other finish`() {
        val inside = CountDownLatch(2)

        fun walkBoth(
            outer: Class<*>,
            inner: Class<*>,
        ) = pool.submit<WalkedSchema> {
            walkOf(outer) {
                inside.countDown()
                inside.await()
                walkOf(inner)
            }
        }

        val first = walkBoth(String::class.java, Int::class.java)
        val second = walkBoth(Int::class.java, String::class.java)

        assertEquals(SCHEMA, first.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(SCHEMA, second.get(TIMEOUT, TimeUnit.SECONDS))
    }

    @Test
    fun `two threads reading examples of classes that ask for each other finish`() {
        val text = cache.entryOf(String::class.java)
        val number = cache.entryOf(Int::class.java)
        val inside = CountDownLatch(2)

        fun readBoth(
            outer: ClassCache.Entry,
            inner: ClassCache.Entry,
        ) = pool.submit<Any> {
            outer.defaultsOf(JsonObject(emptyMap())) {
                inside.countDown()
                inside.await()
                inner.defaultsOf(JsonObject(emptyMap())) { emptyMap() }.orEmpty()
            }
        }

        val first = readBoth(text, number)
        val second = readBoth(number, text)

        assertEquals(emptyMap<String, Any>(), first.get(TIMEOUT, TimeUnit.SECONDS))
        assertEquals(emptyMap<String, Any>(), second.get(TIMEOUT, TimeUnit.SECONDS))
    }

    private fun walkOf(
        type: Class<*>,
        during: () -> Unit = {},
    ): WalkedSchema =
        cache.entryOf(type).walk {
            walks.incrementAndGet()
            during()
            WalkedSchema(SCHEMA.root, emptyMap())
        }

    private fun awaitParked(waiter: Thread) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT)
        while (waiter.state != Thread.State.WAITING && System.nanoTime() < deadline) Thread.onSpinWait()
        assertEquals(Thread.State.WAITING, waiter.state)
    }

    private companion object {
        const val THREADS = 8
        const val TIMEOUT = 30L
        val SCHEMA = WalkedSchema("Root", emptyMap())
    }
}
