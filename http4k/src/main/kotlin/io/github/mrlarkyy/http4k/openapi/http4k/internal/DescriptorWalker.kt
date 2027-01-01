package io.github.mrlarkyy.http4k.openapi.http4k.internal

import io.github.mrlarkyy.http4k.openapi.http4k.SchemaOverrides
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.capturedKClass
import kotlinx.serialization.descriptors.nonNullOriginal
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Walks a root descriptor into [SchemaModel] definitions.
 *
 * Supports classes and objects whose elements are primitives, enums, further classes and objects, sealed and open
 * polymorphic types, lists, sets and maps with primitive or enum keys, each nullable or not. A value class is what it
 * wraps, and `null` is allowed when any level allows it. A polymorphic type is a
 * choice of one variant per concrete subclass, which is the subclass with the discriminator of [json]. An element is
 * required unless it is optional, or nullable while [json] has no explicit nulls. Anything else fails with an
 * [IllegalArgumentException]. Every failure starts with the path to the type, such as `Order.lines[].product`. A type
 * met again becomes a reference, so recursive types terminate. Further instantiations of a generic class are called
 * `Box-2` and so on. An element of type `kotlin.Unit` accepts any JSON, see [isUnknownType]. A type with an override
 * is that schema, and nothing behind it is walked.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DescriptorWalker(
    private val json: Json = Json,
    private val maxDepth: Int = MAX_DEPTH,
    private val maxDefinitions: Int = MAX_DEFINITIONS,
    overrides: SchemaOverrides = SchemaOverrides.Builder().build(),
) {
    private val explicitNulls = json.configuration.explicitNulls
    private val polymorphic = PolymorphicDescriptors(json)
    private val equivalence = DescriptorEquivalence(polymorphic, maxDepth, maxDefinitions)
    private val resolver = ElementResolver(maxDepth, overrides)
    private val omittedDefaults = overrides.omittedDefaults

    /**
     * Walks [root], which must be a class, an object, a value class or overridden; [type] is the class of the example
     * it belongs to. The root definition of a value class is the class it wraps when its JSON is never `null`,
     * otherwise a [SchemaModel.Alias] of what it wraps. That of an overridden type is an alias of the override.
     */
    fun walk(
        root: SerialDescriptor,
        type: Class<*>? = null,
    ): WalkedSchema {
        val run = Run()
        val location = SchemaNames.shorten(root.serialName)
        val resolved = resolver.resolve(root, type)
        val override = resolved.override
        if (override != null) {
            val name = run.aliasRoot(root, location, SchemaModel.Property(overridden(override), resolved.nullable))
            return WalkedSchema(name, run.definitions.toSortedMap())
        }
        require(!isJsonType(root)) {
            "${SchemaNames.shorten(root.serialName)}: JSON element types are not supported yet${root.overrideHint()}"
        }
        require(root.isInline || isObjectLike(root.kind)) {
            "${SchemaNames.shorten(root.serialName)}: ${root.kind} not supported yet${root.overrideHint()}"
        }
        val rootName = if (root.isInline) run.valueRoot(root, location) else run.visit(root, 0, location)
        return WalkedSchema(rootName, run.definitions.toSortedMap())
    }

    // An empty override says nothing about the JSON, not even that it is no null.
    private fun overridden(override: JsonObject): SchemaModel =
        if (override.isEmpty()) SchemaModel.Unknown else SchemaModel.Override(override)

    private inner class Run {
        val definitions = LinkedHashMap<String, WalkedSchema.Definition>()
        private val seen = HashMap<String, SerialDescriptor>()
        private val variants = HashSet<String>()

        // The names of each schema name: more than one for the instantiations of a generic class or sealed type.
        private val named = HashMap<String, MutableList<String>>()

        fun valueRoot(
            root: SerialDescriptor,
            location: String,
        ): String {
            val use = property(root, 0, location)
            val schema = use.schema
            if (schema is SchemaModel.Ref && !use.nullable) return schema.name
            return aliasRoot(root, location, use)
        }

        /** The definition of [root] that is what [use] is. */
        fun aliasRoot(
            root: SerialDescriptor,
            location: String,
            use: SchemaModel.Property,
        ): String {
            val name = located(location) { SchemaNames.of(root) }
            check(name !in seen && name !in variants) { collision(location, name, seen[name], root) }
            claim(root, 0, location)
            seen[name] = root
            definitions[name] = WalkedSchema.Definition(root, SchemaModel.Alias(use))
            return name
        }

        fun visit(
            descriptor: SerialDescriptor,
            depth: Int,
            location: String,
        ): String {
            val isPolymorphic = descriptor.kind is PolymorphicKind
            val stem = located(location) { if (isPolymorphic) polymorphic.nameOf(descriptor) else SchemaNames.of(descriptor) }
            val known = named.getOrPut(stem) { ArrayList() }
            located(location) { known.firstOrNull { equivalence.same(seen.getValue(it), descriptor) } }?.let { return it }
            known.forEach {
                val other = seen.getValue(it)
                check(equivalence.isOtherInstantiation(other, descriptor)) { collision(location, stem, other, descriptor) }
            }
            check(known.isNotEmpty() || stem !in variants) { collision(location, stem, null, descriptor) }
            claim(descriptor, depth, location)
            var name = stem
            var number = 2
            while (name in seen || name in variants) name = "$stem-${number++}"
            known += name
            seen[name] = descriptor
            val model = if (isPolymorphic) oneOf(name, descriptor, depth, location) else objectModel(descriptor, depth, location)
            definitions[name] = WalkedSchema.Definition(descriptor, model, stem.takeIf { it != name })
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
                require(resolver.overrideOf(subclass) == null) {
                    "$type: subclass $subclassName has a schema override, which cannot carry the discriminator; " +
                        "override the base type instead"
                }
                require(!subclass.isInline) {
                    "$type: subclass $subclassName is a value class, whose JSON has no place for the discriminator"
                }
                require(isObjectLike(subclass.kind) && !isJsonType(subclass)) {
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
            requireOmittedProperties(descriptor, location)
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

        // A misspelt property would leave the default in the document that was meant to be kept out.
        private fun requireOmittedProperties(
            descriptor: SerialDescriptor,
            location: String,
        ) {
            val omitted = omittedDefaults[descriptor.serialName] ?: return
            val names = entryNames(descriptor).toHashSet()
            omitted.forEach {
                require(it in names) {
                    "${SchemaNames.shorten(location)}: ${SchemaNames.shorten(descriptor.serialName)} has no property " +
                        "'${SchemaNames.shorten(it)}' whose default withoutDefault could leave out"
                }
            }
        }

        /** The use of [child], which sits in a class, list or map at [depth], as a property, item or value. */
        private fun property(
            child: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.Property {
            val resolved = located(location) { resolver.resolve(child) }
            resolved.override?.let { return SchemaModel.Property(overridden(it), resolved.nullable) }
            unsupportedReason(resolved.descriptor)?.let { reason ->
                throw IllegalArgumentException(
                    "${SchemaNames.shorten(location)}: $reason not supported yet${resolved.descriptor.overrideHint(location)}",
                )
            }
            val model = unsigned(resolved.inline) ?: elementModel(resolved.descriptor, depth + 1, location)
            return SchemaModel.Property(model, resolved.nullable)
        }

        // Kotlin's unsigned integers are value classes over signed ones, but are written as their unsigned value.
        private fun unsigned(inline: SerialDescriptor?): SchemaModel.Primitive? =
            when (inline?.serialName) {
                "kotlin.UByte", "kotlin.UShort" -> SchemaModel.Primitive("integer", "int32", minimum = 0)
                "kotlin.UInt" -> SchemaModel.Primitive("integer", "int64", minimum = 0)
                "kotlin.ULong" -> SchemaModel.Primitive("integer", minimum = 0)
                else -> null
            }

        private fun dictionary(
            map: SerialDescriptor,
            depth: Int,
            location: String,
        ): SchemaModel.Dictionary {
            val key = map.getElementDescriptor(0)
            val resolved = located(location) { resolver.resolve(key) }
            val written = resolved.descriptor
            // JSON object keys are strings, which only primitives and enums are written as.
            val override = resolved.override
            val scalar =
                if (override != null) {
                    isScalar(override)
                } else {
                    unsupportedReason(written) == null && (written.kind is PrimitiveKind || written.kind == SerialKind.ENUM)
                }
            require(!resolved.nullable && scalar) {
                "${SchemaNames.shorten(location)}: map key ${SchemaNames.shorten(key.serialName)} not supported yet" +
                    // No override makes a nullable key work.
                    if (resolved.nullable) "" else written.overrideHint()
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
                    if (child.isUnknownType()) SchemaModel.Unknown else SchemaModel.Ref(visit(child, depth, location))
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

    private fun isScalar(override: JsonObject): Boolean {
        val type = override["type"]?.let { (it as JsonPrimitive).content }
        return type == "string" || type == "number" || type == "integer" || type == "boolean"
    }

    private fun unsupportedReason(child: SerialDescriptor): String? =
        when {
            isJsonType(child) -> SchemaNames.shorten(child.nonNullOriginal.serialName)
            child.kind == SerialKind.CONTEXTUAL && child.capturedKClass != null -> contextualReason(child)
            child.kind == SerialKind.ENUM && child.elementsCount == 0 -> "enum without entries"
            child.kind is PrimitiveKind || child.kind is PolymorphicKind -> null
            child.kind == SerialKind.ENUM || isObjectLike(child.kind) -> null
            child.kind == StructureKind.LIST || child.kind == StructureKind.MAP -> null
            else -> child.kind.toString()
        }

    private fun contextualReason(child: SerialDescriptor): String {
        val name =
            child.capturedKClass
                ?.java
                ?.name
                .orEmpty()
        return "contextual serializer of ${SchemaNames.shorten(name)}"
    }

    // Their kinds (a string, a sealed class) say nothing about the JSON they stand for.
    private fun isJsonType(descriptor: SerialDescriptor): Boolean = descriptor.nonNullOriginal.serialName.startsWith(JSON_PACKAGE)

    private fun entryNames(descriptor: SerialDescriptor): List<String> = List(descriptor.elementsCount, descriptor::getElementName)

    private fun isObjectLike(kind: SerialKind): Boolean = kind == StructureKind.CLASS || kind == StructureKind.OBJECT

    internal companion object {
        /** Deepest nesting of classes, lists and maps before a descriptor is rejected. */
        const val MAX_DEPTH = 32

        /** Most definitions one walk, and one renderer, accepts. */
        const val MAX_DEFINITIONS = 4096

        private const val JSON_PACKAGE = "kotlinx.serialization.json."
    }
}
