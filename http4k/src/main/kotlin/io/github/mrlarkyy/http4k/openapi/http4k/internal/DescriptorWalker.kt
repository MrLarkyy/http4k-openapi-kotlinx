package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.nonNullOriginal

/**
 * Walks a root descriptor into [SchemaModel] definitions.
 *
 * Supports classes and objects whose elements are primitives, enums or further classes and objects, each nullable or
 * not. An element is required unless it is optional, or nullable while [explicitNulls] is off. Anything else fails
 * with an [IllegalArgumentException] naming the serial name and the element. A type met again while it is being walked
 * becomes a reference, so recursive types terminate.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DescriptorWalker(
    private val explicitNulls: Boolean = true,
    private val maxDepth: Int = MAX_DEPTH,
    private val maxDefinitions: Int = MAX_DEFINITIONS,
) {
    /** Walks [root], which must be a class or an object but not a value class, whose JSON is its single property. */
    fun walk(root: SerialDescriptor): WalkedSchema {
        require(!isJsonType(root)) { "${SchemaNames.shorten(root.serialName)}: JSON element types are not supported yet" }
        require(!root.isInline) { "${SchemaNames.shorten(root.serialName)}: inline ${root.kind} not supported yet" }
        require(isObjectLike(root.kind)) { "${SchemaNames.shorten(root.serialName)}: ${root.kind} not supported yet" }
        val run = Run()
        val rootName = run.visit(root, 0)
        return WalkedSchema(rootName, run.definitions.toSortedMap())
    }

    private inner class Run {
        val definitions = LinkedHashMap<String, WalkedSchema.Definition>()
        private val seen = HashMap<String, SerialDescriptor>()

        fun visit(
            descriptor: SerialDescriptor,
            depth: Int,
        ): String {
            val name = SchemaNames.of(descriptor)
            val known = seen[name]
            if (known != null) {
                check(known == descriptor && sameElements(known, descriptor)) {
                    "Schema name '${SchemaNames.shorten(name)}' is used by two descriptors: " +
                        "'${SchemaNames.shorten(known.serialName)}' and '${SchemaNames.shorten(descriptor.serialName)}'"
                }
                return name
            }
            require(depth <= maxDepth) {
                "${SchemaNames.shorten(descriptor.serialName)}: nesting deeper than $maxDepth levels is not supported"
            }
            require(seen.size < maxDefinitions) {
                "${SchemaNames.shorten(descriptor.serialName)}: more than $maxDefinitions definitions are not supported"
            }
            seen[name] = descriptor
            definitions[name] = WalkedSchema.Definition(descriptor, objectModel(descriptor, depth))
            return name
        }

        private fun objectModel(
            descriptor: SerialDescriptor,
            depth: Int,
        ): SchemaModel.Object {
            val properties = LinkedHashMap<String, SchemaModel.Property>(descriptor.elementsCount * 2)
            val required = ArrayList<String>(descriptor.elementsCount)
            for (index in 0 until descriptor.elementsCount) {
                val element = descriptor.getElementName(index)
                val child = descriptor.getElementDescriptor(index)
                unsupportedReason(child)?.let { reason ->
                    throw IllegalArgumentException(
                        "${SchemaNames.shorten(descriptor.serialName)}.${SchemaNames.shorten(element)}: $reason not supported yet",
                    )
                }
                properties[element] = SchemaModel.Property(elementModel(child.nonNullOriginal, depth), child.isNullable)
                // Without explicit nulls a null property is left out of the JSON.
                val omittable = descriptor.isElementOptional(index) || (child.isNullable && !explicitNulls)
                if (!omittable) required += element
            }
            return SchemaModel.Object(properties, required)
        }

        private fun elementModel(
            child: SerialDescriptor,
            depth: Int,
        ): SchemaModel =
            when (child.kind) {
                PrimitiveKind.STRING -> SchemaModel.Primitive("string")
                PrimitiveKind.CHAR -> SchemaModel.Primitive("string", fixedLength = 1)
                PrimitiveKind.BOOLEAN -> SchemaModel.Primitive("boolean")
                PrimitiveKind.BYTE, PrimitiveKind.SHORT, PrimitiveKind.INT -> SchemaModel.Primitive("integer", "int32")
                PrimitiveKind.LONG -> SchemaModel.Primitive("integer", "int64")
                PrimitiveKind.FLOAT -> SchemaModel.Primitive("number", "float")
                PrimitiveKind.DOUBLE -> SchemaModel.Primitive("number", "double")
                SerialKind.ENUM -> SchemaModel.Enum(entryNames(child))
                else -> SchemaModel.Ref(visit(child, depth + 1))
            }
    }

    private fun unsupportedReason(child: SerialDescriptor): String? =
        when {
            isJsonType(child) -> SchemaNames.shorten(child.nonNullOriginal.serialName)
            child.isInline -> "inline ${child.kind}"
            child.kind == SerialKind.ENUM && child.elementsCount == 0 -> "enum without entries"
            child.kind is PrimitiveKind || child.kind == SerialKind.ENUM || isObjectLike(child.kind) -> null
            else -> child.kind.toString()
        }

    // Their kinds (a string, a sealed class) say nothing about the JSON they stand for.
    private fun isJsonType(descriptor: SerialDescriptor): Boolean = descriptor.nonNullOriginal.serialName.startsWith(JSON_PACKAGE)

    private fun entryNames(descriptor: SerialDescriptor): List<String> = List(descriptor.elementsCount, descriptor::getElementName)

    // Descriptor equality ignores element names, optionality and enum entries, so two types with one serial name would
    // otherwise be taken as one.
    private fun sameElements(
        first: SerialDescriptor,
        second: SerialDescriptor,
    ): Boolean =
        (0 until first.elementsCount).all { index ->
            val element = first.getElementDescriptor(index)
            first.getElementName(index) == second.getElementName(index) &&
                first.isElementOptional(index) == second.isElementOptional(index) &&
                (element.kind != SerialKind.ENUM || entryNames(element) == entryNames(second.getElementDescriptor(index)))
        }

    private fun isObjectLike(kind: SerialKind): Boolean = kind == StructureKind.CLASS || kind == StructureKind.OBJECT

    internal companion object {
        /** Deepest nesting of distinct classes before a descriptor is rejected. */
        const val MAX_DEPTH = 32

        /** Most definitions one walk, and one renderer, accepts. */
        const val MAX_DEFINITIONS = 4096

        private const val JSON_PACKAGE = "kotlinx.serialization.json."
    }
}
