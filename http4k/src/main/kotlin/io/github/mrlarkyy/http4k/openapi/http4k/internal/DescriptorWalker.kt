package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json

/**
 * Walks a root descriptor into [SchemaModel] definitions.
 *
 * Supports classes and objects whose elements are primitives, enums, further classes and objects, sealed and open
 * polymorphic types, lists, sets and maps with primitive or enum keys, each nullable or not. A polymorphic type is a
 * choice of one variant per concrete subclass, which is the subclass with the discriminator of [json]. An element is
 * required unless it is optional, or nullable while [json] has no explicit nulls. Anything else fails with an
 * [IllegalArgumentException]. Every failure starts with the path to the type, such as `Order.lines[].product`. A type
 * met again becomes a reference, so recursive types terminate.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DescriptorWalker(
    private val json: Json = Json,
    private val maxDepth: Int = MAX_DEPTH,
    private val maxDefinitions: Int = MAX_DEFINITIONS,
) {
    private val explicitNulls = json.configuration.explicitNulls
    private val polymorphic = PolymorphicDescriptors(json)

    /** Walks [root], which must be a class or an object but not a value class, whose JSON is its single property. */
    fun walk(root: SerialDescriptor): WalkedSchema {
        require(!isJsonType(root)) { "${SchemaNames.shorten(root.serialName)}: JSON element types are not supported yet" }
        require(!root.isInline) { "${SchemaNames.shorten(root.serialName)}: inline ${root.kind} not supported yet" }
        require(isObjectLike(root.kind)) { "${SchemaNames.shorten(root.serialName)}: ${root.kind} not supported yet" }
        val run = Run()
        val rootName = run.visit(root, 0, SchemaNames.shorten(root.serialName))
        return WalkedSchema(rootName, run.definitions.toSortedMap())
    }

    private inner class Run {
        val definitions = LinkedHashMap<String, WalkedSchema.Definition>()
        private val seen = HashMap<String, SerialDescriptor>()
        private val variants = HashSet<String>()

        fun visit(
            descriptor: SerialDescriptor,
            depth: Int,
            location: String,
        ): String {
            val isPolymorphic = descriptor.kind is PolymorphicKind
            val name = located(location) { if (isPolymorphic) polymorphic.nameOf(descriptor) else SchemaNames.of(descriptor) }
            val known = seen[name]
            if (known != null) {
                check(same(known, descriptor)) { collision(location, name, known, descriptor) }
                return name
            }
            check(name !in variants) { collision(location, name, null, descriptor) }
            claim(descriptor, depth, location)
            seen[name] = descriptor
            val model = if (isPolymorphic) oneOf(name, descriptor, depth, location) else objectModel(descriptor, depth, location)
            definitions[name] = WalkedSchema.Definition(descriptor, model)
            return name
        }

        private fun claim(
            descriptor: SerialDescriptor,
            depth: Int,
            location: String,
        ) {
            checkDepth(descriptor, depth, location)
            require(seen.size + variants.size < maxDefinitions) {
                "${SchemaNames.shorten(location)}: ${SchemaNames.shorten(descriptor.serialName)}: " +
                    "more than $maxDefinitions definitions are not supported"
            }
        }

        private fun checkDepth(
            descriptor: SerialDescriptor,
            depth: Int,
            location: String,
        ) {
            require(depth <= maxDepth) {
                "${SchemaNames.shorten(location)}: ${SchemaNames.shorten(descriptor.serialName)}: " +
                    "nesting deeper than $maxDepth levels is not supported"
            }
        }

        private fun <T> located(
            location: String,
            block: () -> T,
        ): T =
            try {
                block()
            } catch (failure: IllegalArgumentException) {
                throw IllegalArgumentException("${SchemaNames.shorten(location)}: ${failure.message}", failure)
            }

        private fun oneOf(
            name: String,
            base: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.OneOf {
            val type = "${SchemaNames.shorten(location)}: ${SchemaNames.shorten(base.serialName)}"
            val configuration = json.configuration
            require(!configuration.useArrayPolymorphism) { "$type: useArrayPolymorphism is not supported" }
            require(configuration.classDiscriminatorMode == ClassDiscriminatorMode.POLYMORPHIC) {
                "$type: classDiscriminatorMode ${configuration.classDiscriminatorMode} is not supported"
            }
            val discriminator = polymorphic.discriminator(base)
            val subclasses = located(location) { polymorphic.subclasses(base) }
            require(subclasses.isNotEmpty()) { "$type has no registered subclasses" }
            val mapping = LinkedHashMap<String, String>(subclasses.size * 2)
            for (subclass in subclasses) {
                val subclassName = SchemaNames.shorten(subclass.serialName)
                require(isObjectLike(subclass.kind) && !subclass.isInline && !isJsonType(subclass)) {
                    "$type: subclass $subclassName is not a class or object"
                }
                require((0 until subclass.elementsCount).none { subclass.getElementName(it) == discriminator }) {
                    "$type: subclass $subclassName has a property named like the discriminator " +
                        "'${SchemaNames.shorten(discriminator)}'"
                }
                val ref = visit(subclass, depth + 1, "$location.$subclassName")
                val variant = "${name}_$ref"
                check(variant !in seen && variant !in variants) { collision(location, variant, seen[variant], subclass) }
                claim(subclass, depth, location)
                variants += variant
                definitions[variant] =
                    WalkedSchema.Definition(subclass, SchemaModel.Variant(ref, discriminator, subclass.serialName))
                mapping[subclass.serialName] = variant
            }
            return SchemaModel.OneOf(discriminator, mapping)
        }

        private fun collision(
            location: String,
            name: String,
            known: SerialDescriptor?,
            descriptor: SerialDescriptor,
        ): String =
            "${SchemaNames.shorten(location)}: Schema name '${SchemaNames.shorten(name)}' is used by two descriptors: " +
                "'${SchemaNames.shorten(known?.serialName ?: "a subclass variant")}' and " +
                "'${SchemaNames.shorten(descriptor.serialName)}'"

        private fun objectModel(
            descriptor: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.Object {
            val properties = LinkedHashMap<String, SchemaModel.Property>(descriptor.elementsCount * 2)
            val required = ArrayList<String>(descriptor.elementsCount)
            for (index in 0 until descriptor.elementsCount) {
                val element = descriptor.getElementName(index)
                val child = descriptor.getElementDescriptor(index)
                properties[element] = property(child, depth, "$location.${SchemaNames.shorten(element)}")
                // Without explicit nulls a null property is left out of the JSON.
                val omittable = descriptor.isElementOptional(index) || (child.isNullable && !explicitNulls)
                if (!omittable) required += element
            }
            return SchemaModel.Object(properties, required)
        }

        /** The use of [child], which sits in a class, list or map at [depth], as a property, item or value. */
        private fun property(
            child: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.Property {
            unsupportedReason(child)?.let { reason ->
                throw IllegalArgumentException("${SchemaNames.shorten(location)}: $reason not supported yet")
            }
            return SchemaModel.Property(elementModel(child.nonNullOriginal, depth + 1, location), child.isNullable)
        }

        private fun dictionary(
            map: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.Dictionary {
            val key = map.getElementDescriptor(0)
            // JSON object keys are strings, which only primitives and enums are written as.
            require(!key.isNullable && unsupportedReason(key) == null && (key.kind is PrimitiveKind || key.kind == SerialKind.ENUM)) {
                "${SchemaNames.shorten(location)}: map key ${SchemaNames.shorten(key.serialName)} not supported yet"
            }
            return SchemaModel.Dictionary(property(map.getElementDescriptor(1), depth, "$location{}"))
        }

        private fun elementModel(
            child: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel =
            when (child.kind) {
                is PrimitiveKind -> {
                    primitive(child.kind as PrimitiveKind)
                }

                SerialKind.ENUM -> {
                    SchemaModel.Enum(entryNames(child))
                }

                StructureKind.LIST -> {
                    checkDepth(child, depth, location)
                    SchemaModel.Array(property(child.getElementDescriptor(0), depth, "$location[]"))
                }

                StructureKind.MAP -> {
                    checkDepth(child, depth, location)
                    dictionary(child, depth, location)
                }

                else -> {
                    SchemaModel.Ref(visit(child, depth, location))
                }
            }
    }

    private fun primitive(kind: PrimitiveKind): SchemaModel.Primitive =
        when (kind) {
            PrimitiveKind.STRING -> SchemaModel.Primitive("string")
            PrimitiveKind.CHAR -> SchemaModel.Primitive("string", fixedLength = 1)
            PrimitiveKind.BOOLEAN -> SchemaModel.Primitive("boolean")
            PrimitiveKind.BYTE, PrimitiveKind.SHORT, PrimitiveKind.INT -> SchemaModel.Primitive("integer", "int32")
            PrimitiveKind.LONG -> SchemaModel.Primitive("integer", "int64")
            PrimitiveKind.FLOAT -> SchemaModel.Primitive("number", "float")
            PrimitiveKind.DOUBLE -> SchemaModel.Primitive("number", "double")
        }

    private fun unsupportedReason(child: SerialDescriptor): String? =
        when {
            isJsonType(child) -> SchemaNames.shorten(child.nonNullOriginal.serialName)
            child.isInline -> "inline ${child.kind}"
            child.kind == SerialKind.ENUM && child.elementsCount == 0 -> "enum without entries"
            child.kind is PrimitiveKind || child.kind is PolymorphicKind -> null
            child.kind == SerialKind.ENUM || isObjectLike(child.kind) -> null
            child.kind == StructureKind.LIST || child.kind == StructureKind.MAP -> null
            else -> child.kind.toString()
        }

    // Their kinds (a string, a sealed class) say nothing about the JSON they stand for.
    private fun isJsonType(descriptor: SerialDescriptor): Boolean = descriptor.nonNullOriginal.serialName.startsWith(JSON_PACKAGE)

    private fun entryNames(descriptor: SerialDescriptor): List<String> = List(descriptor.elementsCount, descriptor::getElementName)

    private fun same(
        known: SerialDescriptor,
        descriptor: SerialDescriptor,
    ): Boolean {
        if (known != descriptor) return false
        if (known.kind !is PolymorphicKind) return sameElements(known, descriptor)
        val first = polymorphic.subclasses(known)
        val second = polymorphic.subclasses(descriptor)
        return first == second && first.indices.all { sameElements(first[it], second[it]) }
    }

    // Descriptor equality ignores element names, optionality and enum entries, so two types with one serial name would
    // otherwise be taken as one.
    private fun sameElements(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        (0 until first.elementsCount).all { index ->
            first.getElementName(index) == second.getElementName(index) &&
                first.isElementOptional(index) == second.isElementOptional(index) &&
                sameType(first.getElementDescriptor(index), second.getElementDescriptor(index), 0)
        }

    // All lists have one serial name, as all maps have, so their items and values are compared too.
    private fun sameType(
        first: SerialDescriptor,
        second: SerialDescriptor,
        depth: Int,
    ): Boolean =
        when (first.kind) {
            SerialKind.ENUM -> {
                entryNames(first) == entryNames(second)
            }

            StructureKind.LIST, StructureKind.MAP -> {
                depth >= maxDepth ||
                    (0 until first.elementsCount).all { index ->
                        val item = first.getElementDescriptor(index)
                        val other = second.getElementDescriptor(index)
                        item.serialName == other.serialName && item.kind == other.kind && sameType(item, other, depth + 1)
                    }
            }

            else -> {
                true
            }
        }

    private fun isObjectLike(kind: SerialKind): Boolean = kind == StructureKind.CLASS || kind == StructureKind.OBJECT

    internal companion object {
        /** Deepest nesting of classes, lists and maps before a descriptor is rejected. */
        const val MAX_DEPTH = 32

        /** Most definitions one walk, and one renderer, accepts. */
        const val MAX_DEFINITIONS = 4096

        private const val JSON_PACKAGE = "kotlinx.serialization.json."
    }
}
