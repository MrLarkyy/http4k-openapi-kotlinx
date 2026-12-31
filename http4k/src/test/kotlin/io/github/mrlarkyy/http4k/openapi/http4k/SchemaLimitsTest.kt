package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.DefinitionRegistry
import io.github.mrlarkyy.http4k.openapi.http4k.internal.DescriptorEquivalence
import io.github.mrlarkyy.http4k.openapi.http4k.internal.PolymorphicDescriptors
import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaFixtures
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SealedSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import org.http4k.format.KotlinxSerialization
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalSerializationApi::class)
class SchemaLimitsTest {
    @Serializable(with = EndlessSerializer::class)
    class Endless

    object EndlessSerializer : KSerializer<Endless> {
        override val descriptor: SerialDescriptor = level(0)

        override fun serialize(
            encoder: Encoder,
            value: Endless,
        ): Unit = throw UnsupportedOperationException()

        override fun deserialize(decoder: Decoder): Endless = throw UnsupportedOperationException()

        // Each level is a new type that is built only when asked for, so the walk never meets a type again.
        @OptIn(SealedSerializationApi::class)
        private fun level(number: Int): SerialDescriptor {
            val shape = buildClassSerialDescriptor("N$number") { element("next", buildClassSerialDescriptor("Any")) }
            return object : SerialDescriptor by shape {
                override fun getElementDescriptor(index: Int): SerialDescriptor = level(number + 1)
            }
        }
    }

    @Serializable(with = ForkingSerializer::class)
    class Forking

    object ForkingSerializer : KSerializer<Forking> {
        override val descriptor: SerialDescriptor = fork(0)

        override fun serialize(
            encoder: Encoder,
            value: Forking,
        ): Unit = throw UnsupportedOperationException()

        override fun deserialize(decoder: Decoder): Forking = throw UnsupportedOperationException()

        @OptIn(SealedSerializationApi::class)
        private fun fork(level: Int): SerialDescriptor {
            if (level == 20) return buildClassSerialDescriptor("Fork$level")
            val shape =
                buildClassSerialDescriptor("Fork$level") {
                    element("left", buildClassSerialDescriptor("Any"))
                    element("right", buildClassSerialDescriptor("Any"))
                }
            return object : SerialDescriptor by shape {
                override fun getElementDescriptor(index: Int): SerialDescriptor = fork(level + 1)
            }
        }
    }

    @Test
    fun `a type that never ends fails at the configured depth naming the path`() {
        for (maxDepth in listOf(1, 32, 256)) {
            val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDepth = maxDepth))

            val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(Endless(), null, null) }

            val message = failure.message.orEmpty()
            assertTrue(message.startsWith("N0.next"), message)
            assertContains(message, "nesting deeper than $maxDepth levels")
        }
    }

    @Test
    fun `more schemas than the configured limit fail`() {
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDefinitions = 1))
        val example = SchemaFixtures.Wrapper(SchemaFixtures.Inner("i"), "l")

        val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(example, null, null) }

        val message = failure.message.orEmpty()
        assertContains(message, "SchemaFixtures.Wrapper.inner: ")
        assertContains(message, "more than 1 definitions")
    }

    // Branches twice at every level with descriptors that are equal to themselves only, so no pair is ever met again.
    @Test
    fun `descriptors that need too many comparisons fail naming the type`() {
        val renderer = KotlinxApiRenderer()

        val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(Forking(), null, null) }

        assertContains(failure.message.orEmpty(), "more than 65536 descriptor comparisons")
    }

    @Test
    fun `schemas of several types over the limit together fail naming the type`() {
        val renderer = KotlinxApiRenderer(KotlinxSerialization, SchemaLimits(maxDefinitions = 2))
        renderer.toSchema(SchemaFixtures.Wrapper(SchemaFixtures.Inner("i"), "l"), null, null)

        val failure = assertFailsWith<IllegalArgumentException> { renderer.toSchema(SchemaFixtures.Marker, null, null) }

        assertContains(failure.message.orEmpty(), "Marker: more than 2 schema definitions")
    }

    // Real threads, as the defect is a race; repeated because one round rarely meets it.
    @Test
    fun `concurrent registrations never exceed the schema limit`() {
        val threads = Executors.newFixedThreadPool(8)

        val accepted =
            try {
                List(2000) { acceptedAtOnce(threads, names = 8, limit = 4) }
            } finally {
                threads.shutdown()
            }

        assertEquals(List(2000) { 4 }, accepted)
    }

    /** How many of [names] distinct registrations, started together, a registry with [limit] accepts. */
    private fun acceptedAtOnce(
        threads: ExecutorService,
        names: Int,
        limit: Int,
    ): Int {
        val equivalence = DescriptorEquivalence(PolymorphicDescriptors(Json), maxDepth = 32, maxDefinitions = limit)
        val registry = DefinitionRegistry(limit, equivalence)
        val start = CountDownLatch(1)
        val registrations =
            List(names) { index ->
                threads.submit<Boolean> {
                    start.await()
                    runCatching { registry.registerDelegated("Name$index", JsonNull) }.isSuccess
                }
            }
        start.countDown()
        return registrations.count { it.get() }
    }

    @Test
    fun `a limit outside its range is rejected`() {
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDepth = 0) }
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDepth = 257) }
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDefinitions = 0) }
    }
}
