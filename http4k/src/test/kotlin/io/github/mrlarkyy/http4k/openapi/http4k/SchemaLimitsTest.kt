package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaFixtures
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SealedSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.http4k.format.KotlinxSerialization
import kotlin.test.Test
import kotlin.test.assertContains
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

        assertContains(failure.message.orEmpty(), "more than 1 definitions")
    }

    @Test
    fun `a limit outside its range is rejected`() {
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDepth = 0) }
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDepth = 257) }
        assertFailsWith<IllegalArgumentException> { SchemaLimits(maxDefinitions = 0) }
    }
}
