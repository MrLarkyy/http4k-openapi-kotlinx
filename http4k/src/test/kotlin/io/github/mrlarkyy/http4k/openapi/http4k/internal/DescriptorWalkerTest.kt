package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.internal.SchemaFixtures.Item
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.descriptors.listSerialDescriptor
import kotlinx.serialization.descriptors.mapSerialDescriptor
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)
class DescriptorWalkerTest {
    private val walker = DescriptorWalker()

    @Test
    fun `primitives and nested classes keep declaration order`() {
        val walked = walker.walk(Item.serializer().descriptor)

        assertEquals("Item", walked.root)
        val item = modelOf(walked, "Item")
        assertEquals(listOf("name", "count", "big", "price", "ok", "inner"), item.properties.keys.toList())
        assertEquals(property(SchemaModel.Ref("Inner")), item.properties["inner"])
        assertEquals(item.properties.keys.toList(), item.required)
        assertEquals(
            SchemaModel.Object(mapOf("id" to property(SchemaModel.Primitive("string"))), listOf("id")),
            modelOf(walked, "Inner"),
        )
    }

    @Test
    fun `every primitive kind and an enum get their type and format`() {
        val walked = walker.walk(SchemaFixtures.Kinds.serializer().descriptor)

        assertEquals(
            mapOf(
                "byte" to property(SchemaModel.Primitive("integer", "int32")),
                "short" to property(SchemaModel.Primitive("integer", "int32")),
                "int" to property(SchemaModel.Primitive("integer", "int32")),
                "long" to property(SchemaModel.Primitive("integer", "int64")),
                "float" to property(SchemaModel.Primitive("number", "float")),
                "double" to property(SchemaModel.Primitive("number", "double")),
                "char" to property(SchemaModel.Primitive("string", fixedLength = 1)),
                "text" to property(SchemaModel.Primitive("string")),
                "flag" to property(SchemaModel.Primitive("boolean")),
                "color" to property(SchemaModel.Enum(listOf("dark-red", "GREEN"))),
            ),
            modelOf(walked, "Kinds").properties,
        )
    }

    @Test
    fun `optional properties are not required`() {
        val walked = walker.walk(SchemaFixtures.Presence.serializer().descriptor)

        assertEquals(listOf("plain", "nullable"), modelOf(walked, "Presence").required)
    }

    @Test
    fun `nullable properties are not required without explicit nulls`() {
        val walked = DescriptorWalker(Json { explicitNulls = false }).walk(SchemaFixtures.Presence.serializer().descriptor)

        assertEquals(listOf("plain"), modelOf(walked, "Presence").required)
    }

    @Test
    fun `a nullable self reference is one definition named without the question mark`() {
        val walked = walker.walk(SchemaFixtures.Tree.serializer().descriptor)

        assertEquals(listOf("Tree"), walked.definitions.keys.toList())
        assertEquals(
            SchemaModel.Property(SchemaModel.Ref("Tree"), nullable = true),
            modelOf(walked, "Tree").properties["child"],
        )
    }

    @Test
    fun `two classes with one serial name but different enum entries are numbered apart`() {
        fun tagged(entry: String) =
            buildClassSerialDescriptor("Tagged") {
                element("mode", buildSerialDescriptor("Mode", SerialKind.ENUM) { element(entry, String.serializer().descriptor) })
            }
        val holder =
            buildClassSerialDescriptor("Holder") {
                element("first", tagged("A"))
                element("second", tagged("B"))
            }

        val walked = walker.walk(holder)

        assertEquals(listOf("Holder", "Tagged", "Tagged-2"), walked.definitions.keys.toList())
    }

    @Test
    fun `definitions are sorted by name and a second walk is equal`() {
        val first = walker.walk(SchemaFixtures.Wrapper.serializer().descriptor)
        val second = walker.walk(SchemaFixtures.Wrapper.serializer().descriptor)

        assertEquals(listOf("Inner", "Wrapper"), first.definitions.keys.toList())
        assertEquals(first, second)
    }

    @Test
    fun `an object without properties is an empty object schema`() {
        val walked = walker.walk(SchemaFixtures.Marker.serializer().descriptor)

        assertEquals(SchemaModel.Object(), walked.definitions.getValue("Marker").model)
    }

    @Test
    fun `a self reference terminates with a reference`() {
        val walked = walker.walk(SchemaFixtures.Recursive.serializer().descriptor)

        assertEquals(listOf("Recursive"), walked.definitions.keys.toList())
        val model = modelOf(walked, "Recursive")
        assertEquals(property(SchemaModel.Ref("Recursive")), model.properties["self"])
    }

    @Test
    fun `unsupported kinds fail naming the serial name and the property`() {
        val cases: List<Triple<KSerializer<*>, String, String>> =
            listOf(
                Triple(
                    SchemaFixtures.WithJsonPrimitive.serializer(),
                    "WithJsonPrimitive.value",
                    "kotlinx.serialization.json.JsonPrimitive",
                ),
                Triple(
                    SchemaFixtures.WithJsonElement.serializer(),
                    "WithJsonElement.value",
                    "kotlinx.serialization.json.JsonElement",
                ),
                Triple(SchemaFixtures.WithJsonObject.serializer(), "WithJsonObject.value", "kotlinx.serialization.json.JsonObject"),
                Triple(SchemaFixtures.WithJsonArray.serializer(), "WithJsonArray.value", "kotlinx.serialization.json.JsonArray"),
            )

        for ((serializer, location, kind) in cases) {
            val failure = assertFailsWith<IllegalArgumentException>(location) { walker.walk(serializer.descriptor) }
            assertTrue(failure.message.orEmpty().contains("$location: $kind not supported yet"), failure.message)
        }
    }

    @Test
    fun `a map with class keys fails naming its path`() {
        val holder =
            buildClassSerialDescriptor("Order") {
                element(
                    "lines",
                    listSerialDescriptor(mapSerialDescriptor(Item.serializer().descriptor, String.serializer().descriptor)),
                )
            }

        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(holder) }

        assertTrue(failure.message.orEmpty().startsWith("Order.lines[]: map key "), failure.message)
    }

    @Test
    fun `a map with a nullable key fails without suggesting an override`() {
        val holder =
            buildClassSerialDescriptor("Order") {
                element("counts", mapSerialDescriptor(String.serializer().nullable.descriptor, Int.serializer().descriptor))
            }

        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(holder) }

        assertEquals("Order.counts: map key kotlin.String? not supported yet", failure.message)
    }

    @Test
    fun `an unsigned short is an integer of at least zero`() {
        val holder = buildClassSerialDescriptor("Ports") { element("port", UShort.serializer().descriptor) }

        val walked = walker.walk(holder)

        assertEquals(property(SchemaModel.Primitive("integer", "int32", minimum = 0)), modelOf(walked, "Ports").properties["port"])
    }

    @Test
    fun `two classes with one serial name but different list items are numbered apart`() {
        fun same(item: SerialDescriptor) = buildClassSerialDescriptor("Same") { element("values", listSerialDescriptor(item)) }
        val holder =
            buildClassSerialDescriptor("Holder") {
                element("first", same(Int.serializer().descriptor))
                element("second", same(String.serializer().descriptor))
            }

        val walked = walker.walk(holder)

        assertEquals(listOf("Holder", "Same", "Same-2"), walked.definitions.keys.toList())
    }

    @Test
    fun `a polymorphic property that cannot be told apart fails naming its path`() {
        val cases: List<Triple<DescriptorWalker, KSerializer<*>, String>> =
            listOf(
                Triple(walker, SchemaFixtures.WithSealed.serializer(), "has no registered subclasses"),
                Triple(walker, SchemaFixtures.WithOpen.serializer(), "Polymorphic<Unregistered> has no registered subclasses"),
                Triple(walker, SchemaFixtures.WithClash.serializer(), "named like the discriminator 'type'"),
                Triple(
                    DescriptorWalker(Json { useArrayPolymorphism = true }),
                    SchemaFixtures.WithSealed.serializer(),
                    "useArrayPolymorphism is not supported",
                ),
                Triple(
                    DescriptorWalker(Json { classDiscriminatorMode = ClassDiscriminatorMode.NONE }),
                    SchemaFixtures.WithSealed.serializer(),
                    "classDiscriminatorMode NONE is not supported",
                ),
            )

        for ((walker, serializer, reason) in cases) {
            val failure = assertFailsWith<IllegalArgumentException>(reason) { walker.walk(serializer.descriptor) }
            val message = failure.message.orEmpty()
            assertTrue(message.contains(".shape: ") && message.contains(reason), message)
        }
    }

    @Test
    fun `a root that is not a class or object fails naming it`() {
        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(ListSerializer(String.serializer()).descriptor) }

        assertTrue(failure.message.orEmpty().contains("not supported yet"), failure.message)
    }

    @Test
    fun `a value class root is a definition of what it wraps`() {
        val walked = walker.walk(SchemaFixtures.Id.serializer().descriptor)

        assertEquals(
            SchemaModel.Alias(SchemaModel.Property(SchemaModel.Primitive("string"))),
            walked.definitions.getValue(walked.root).model,
        )
    }

    @Test
    fun `a value class with a nullable value stays required without explicit nulls`() {
        val walked = DescriptorWalker(Json { explicitNulls = false }).walk(SchemaFixtures.WithMaybe.serializer().descriptor)

        assertEquals(
            SchemaModel.Object(
                mapOf("id" to SchemaModel.Property(SchemaModel.Primitive("string"), nullable = true)),
                listOf("id"),
            ),
            walked.definitions.getValue("WithMaybe").model,
        )
    }

    @Test
    fun `a value class as a sealed subtype fails naming the discriminator`() {
        val failure =
            assertFailsWith<IllegalArgumentException> { walker.walk(SchemaFixtures.WithValueVariant.serializer().descriptor) }

        assertContains(failure.message.orEmpty(), "is a value class, whose JSON has no place for the discriminator")
    }

    @Test
    fun `a value class over a list of itself stops at the depth limit`() {
        val failure =
            assertFailsWith<IllegalArgumentException> { walker.walk(SchemaFixtures.SelfList.serializer().descriptor) }

        assertContains(failure.message.orEmpty(), "nesting deeper than 32 levels is not supported")
    }

    @Test
    fun `two classes with one serial name but different properties fail`() {
        val failure = assertFailsWith<IllegalStateException> { walker.walk(SchemaFixtures.WrapsSame.serializer().descriptor) }

        assertTrue(failure.message.orEmpty().contains("Schema name 'Same' is used by two descriptors"), failure.message)
    }

    @Test
    fun `a long serial name is shortened in the message`() {
        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(SchemaFixtures.LongNamed.serializer().descriptor) }

        val message = failure.message.orEmpty()
        assertTrue(message.contains("...") && message.length < 300, message)
    }

    @Test
    fun `nesting deeper than 32 levels fails and 32 levels still walk`() {
        assertEquals(33, walker.walk(chain(33)).definitions.size)

        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(chain(34)) }
        assertTrue(failure.message.orEmpty().contains("deeper than 32"), failure.message)
    }

    @Test
    fun `more definitions than the limit fail`() {
        val failure = assertFailsWith<IllegalArgumentException> { DescriptorWalker(maxDefinitions = 1).walk(Item.serializer().descriptor) }

        val message = failure.message.orEmpty()
        assertTrue(message.contains("SchemaFixtures.Item.inner: ") && message.contains("Inner: more than 1 definitions"), message)
    }

    @Test
    fun `a recursive generic type with one or two self references is one definition`() {
        val chain = walker.walk(SchemaFixtures.Chain.serializer(Int.serializer()).descriptor)
        val tree = walker.walk(SchemaFixtures.BinTree.serializer(Int.serializer()).descriptor)

        assertEquals(listOf("Chain"), chain.definitions.keys.toList())
        assertEquals(listOf("BinTree"), tree.definitions.keys.toList())
    }

    @Test
    fun `two instantiations of a recursive generic type stay two definitions`() {
        val walked = walker.walk(SchemaFixtures.Forest.serializer().descriptor)

        assertEquals(listOf("BinTree", "BinTree-2", "Forest"), walked.definitions.keys.toList())
    }

    // The second Both differs only in an enum entry two classes below a pair that was already found equal.
    @Test
    fun `classes that differ only deep below equal type arguments are numbered apart`() {
        val walked = walker.walk(SchemaFixtures.TwinHolder.serializer().descriptor)

        assertEquals(listOf("Both", "Both-2", "Box", "Box-2", "Twin", "Twin-2", "TwinHolder"), walked.definitions.keys.toList())
    }

    @Test
    fun `a recursive generic type is told apart by what lies deeper than a repeated pair`() {
        val walked = walker.walk(SchemaFixtures.NestHolder.serializer().descriptor)

        assertEquals(listOf("Nest", "Nest-2", "Nest-3", "NestHolder", "Twin", "Twin-2"), walked.definitions.keys.toList())
    }

    @Test
    fun `hand written generic descriptors that differ below a repeated pair are numbered apart`() {
        fun box(item: SerialDescriptor) = buildClassSerialDescriptor("test.Box") { element("items", listSerialDescriptor(item)) }
        val holder =
            buildClassSerialDescriptor("Holder") {
                element("numbers", box(box(Int.serializer().descriptor)))
                element("texts", box(box(String.serializer().descriptor)))
            }

        val walked = walker.walk(holder)

        assertEquals(listOf("Box", "Box-2", "Box-3", "Box-4", "Holder"), walked.definitions.keys.toList())
    }

    @Test
    fun `instantiations that differ deeper than the depth limit stay apart`() {
        val walked = DescriptorWalker(maxDepth = 2).walk(SchemaFixtures.DeepRoot.serializer().descriptor)

        assertTrue(walked.definitions.keys.containsAll(listOf("A", "A-2")), walked.definitions.keys.toString())
    }

    @Test
    fun `sealed types that differ only in their discriminator do not share a schema`() {
        val failure = assertFailsWith<IllegalStateException> { walker.walk(SchemaFixtures.TwoShapes.serializer().descriptor) }

        assertTrue(failure.message.orEmpty().contains("Shape"), failure.message)
    }

    @Test
    fun `two classes with one schema name fail naming both serial names`() {
        val holder =
            buildClassSerialDescriptor("Holder") {
                element("first", SchemaFixtures.DupFirst.serializer().descriptor)
                element("second", SchemaFixtures.DupSecond.serializer().descriptor)
            }

        val failure = assertFailsWith<IllegalStateException> { walker.walk(holder) }

        val message = failure.message.orEmpty()
        assertTrue(message.contains("first.Dup") && message.contains("second.Dup"), message)
    }

    @Test
    fun `names are the serial name after the last dot with unsafe characters replaced`() {
        val walked = walker.walk(SchemaFixtures.Renamed.serializer().descriptor)

        assertEquals("Order_Item_", walked.root)
    }

    @Test
    fun `serial names in messages are shortened`() {
        val descriptor =
            buildClassSerialDescriptor("T".repeat(500)) {
                val contextual =
                    SchemaFixtures.WithJsonElement
                        .serializer()
                        .descriptor
                        .getElementDescriptor(0)
                element("e".repeat(500), contextual)
            }

        val failure = assertFailsWith<IllegalArgumentException> { walker.walk(descriptor) }

        assertTrue(failure.message.orEmpty().length < 600, failure.message)
    }

    private fun property(schema: SchemaModel): SchemaModel.Property = SchemaModel.Property(schema)

    private fun modelOf(
        walked: WalkedSchema,
        name: String,
    ): SchemaModel.Object = assertIs<SchemaModel.Object>(walked.definitions.getValue(name).model)

    private fun chain(length: Int): SerialDescriptor {
        var next: SerialDescriptor =
            buildClassSerialDescriptor("N${length - 1}") { element("value", String.serializer().descriptor) }
        for (index in length - 2 downTo 0) {
            val child = next
            next = buildClassSerialDescriptor("N$index") { element("next", child) }
        }
        return next
    }
}
