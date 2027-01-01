package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.capturedKClass
import java.security.MessageDigest

/**
 * The names of the schemas in one document, which depend only on the schemas it has, not on the order they were
 * registered in. A generic class or sealed type with one instantiation in the document keeps its schema name; several
 * are each called after their element types, such as `Box_Int` (a sealed type after those of its subclasses), with a
 * digest of their structure where those are equal. A name the caller chose stays.
 *
 * [owners] are the schemas of the document that this renderer built, by registry name.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class DocumentNames(
    private val owners: Map<String, SchemaOwner>,
) {
    private val instantiations: Set<String> =
        owners.entries
            .filter { (_, owner) -> owner.choice == null && !owner.fixed }
            .groupBy { (_, owner) -> owner.base }
            .values
            .filter { it.size > 1 }
            .flatMapTo(HashSet()) { group -> group.map { it.key } }

    private val stems = HashMap<Pair<String, Int>, String>()

    /**
     * The document name of each of the [owners] by registry name. Fails when a name that a caller chose is also the name
     * of another schema, which would otherwise depend on which of the two came first.
     */
    fun resolve(): Map<String, String> {
        checkChosenNames()
        val labelled = instantiations.groupBy { owners.getValue(it).prefix + stemOf(it, 0) }
        val digests = HashMap<String, String>()
        for (group in labelled.values) {
            if (group.size > 1) group.forEach { digests[it] = "_" + digest(it) }
        }
        return owners.mapValues { (name, owner) ->
            val choice = owner.choice
            when {
                choice != null -> {
                    val subclass = (owner.model.get() as SchemaModel.Variant).ref
                    val base = stemOf(choice, 0) + digests[choice].orEmpty()
                    owner.prefix + base + "_" + stemOf(subclass, 0) + digests[subclass].orEmpty()
                }

                name in instantiations -> {
                    owner.prefix + stemOf(name, 0) + digests[name].orEmpty()
                }

                else -> {
                    owner.base
                }
            }
        }
    }

    private fun checkChosenNames() {
        val byBase = owners.values.filter { it.choice == null }.groupBy { it.base }
        for ((base, group) in byBase.toSortedMap()) {
            check(group.size == 1 || group.none { it.fixed }) {
                val sources = group.map { it.source }.sorted()
                DefinitionRegistry.collision(base, sources.first(), sources.last())
            }
        }
    }

    // The schema name without prefix; depth counts the references followed, which ends recursive labels.
    private fun stemOf(
        name: String,
        depth: Int,
    ): String {
        val owner = owners.getValue(name)
        if (name !in instantiations) return owner.stem
        stems[name to depth]?.let { return it }
        val model = owner.model.get()
        val labels =
            if (model is SchemaModel.OneOf) {
                // A sealed type is told apart by those of its subclasses that have several instantiations themselves.
                model.mapping.values
                    .map { (owners.getValue(it).model.get() as SchemaModel.Variant).ref }
                    .filter { it in instantiations }
                    .flatMap { labelsOf(it, setOf(it, name), depth) }
                    .distinct()
            } else {
                labelsOf(name, setOf(name), depth)
            }
        val stem = (listOf(owner.stem) + labels).joinToString("_").take(MAX_NAME_LENGTH)
        stems[name to depth] = stem
        return stem
    }

    // One label per property of the class schema called name; holders are the schemas that are being labelled.
    private fun labelsOf(
        name: String,
        holders: Set<String>,
        depth: Int,
    ): List<String> {
        val owner = owners.getValue(name)
        val descriptor = requireNotNull(owner.descriptor)
        val model = owner.model.get()
        if (model is SchemaModel.Alias) {
            // The alias of an overridden class has no wrapped type to be told apart by.
            if (!descriptor.isInline) return emptyList()
            return listOf(label(descriptor.getElementDescriptor(0), model.use.schema, holders, depth))
        }
        check(model is SchemaModel.Object) { "Schema '${SchemaNames.shorten(name)}' has no properties to label" }
        return (0 until descriptor.elementsCount).map { index ->
            val property = model.properties.getValue(descriptor.getElementName(index))
            label(descriptor.getElementDescriptor(index), property.schema, holders, depth)
        }
    }

    private fun label(
        descriptor: SerialDescriptor,
        model: SchemaModel,
        holders: Set<String>,
        depth: Int,
    ): String {
        descriptor.capturedKClass?.let { return SchemaNames.sanitize(it.java.simpleName).take(MAX_NAME_LENGTH) }
        // A value class says more than what it wraps.
        if (descriptor.isInline) return SchemaNames.of(descriptor).take(MAX_NAME_LENGTH)
        return when (model) {
            is SchemaModel.Array -> {
                label(descriptor.getElementDescriptor(0), model.items.schema, holders, depth) + "List"
            }

            is SchemaModel.Dictionary -> {
                val key = descriptor.getElementDescriptor(0)
                (key.capturedKClass?.let { SchemaNames.sanitize(it.java.simpleName) } ?: SchemaNames.of(key)) +
                    label(descriptor.getElementDescriptor(1), model.values.schema, holders, depth) + "Map"
            }

            is SchemaModel.Ref -> {
                if (model.name in holders || depth >= MAX_LABEL_DEPTH) {
                    owners.getValue(model.name).stem
                } else {
                    stemOf(model.name, depth + 1)
                }
            }

            SchemaModel.Unknown -> {
                "Any"
            }

            else -> {
                SchemaNames.of(descriptor)
            }
        }.take(MAX_NAME_LENGTH)
    }

    private fun digest(name: String): String {
        val structure = StringBuilder()
        describe(name, HashMap(), structure)
        val hash = MessageDigest.getInstance("SHA-256").digest(structure.toString().toByteArray())
        return hash.take(DIGEST_BYTES).joinToString("") { "%02x".format(it) }
    }

    // Everything reachable from a schema, with registry names replaced by the order they are met in.
    private fun describe(
        name: String,
        met: MutableMap<String, Int>,
        out: StringBuilder,
    ) {
        met[name]?.let {
            out.append('#').append(it)
            return
        }
        met[name] = met.size
        val owner = owners.getValue(name)
        out.text(owner.source)
        when (val model = owner.model.get()) {
            is SchemaModel.Object -> {
                val descriptor = requireNotNull(owner.descriptor)
                model.required.forEach { out.text(it) }
                for (index in 0 until descriptor.elementsCount) {
                    val element = descriptor.getElementName(index)
                    out.text(element)
                    describe(descriptor.getElementDescriptor(index), model.properties.getValue(element), met, out)
                }
            }

            is SchemaModel.Alias -> {
                val descriptor = requireNotNull(owner.descriptor)
                describe(if (descriptor.isInline) descriptor.getElementDescriptor(0) else descriptor, model.use, met, out)
            }

            is SchemaModel.OneOf -> {
                out.text(model.discriminator)
                model.mapping.forEach { (value, variant) ->
                    out.text(value)
                    describe(variant, met, out)
                }
            }

            is SchemaModel.Variant -> {
                out.text(model.discriminator)
                describe(model.ref, met, out)
            }

            else -> {
                error("Schema '${SchemaNames.shorten(name)}' is no definition")
            }
        }
    }

    private fun describe(
        descriptor: SerialDescriptor,
        use: SchemaModel.Property,
        met: MutableMap<String, Int>,
        out: StringBuilder,
    ) {
        out.identity(descriptor)
        // A custom serializer may keep one serial name for a nullable and a non-null descriptor. The mark is outside the
        // length-prefixed name, and names that end in it already, as those of kotlinx.serialization do, stay as they are.
        if (use.nullable && !descriptor.serialName.endsWith("?")) out.append('?')
        if (descriptor.isInline) {
            describe(descriptor.getElementDescriptor(0), use, met, out)
            return
        }
        when (val model = use.schema) {
            is SchemaModel.Array -> {
                describe(descriptor.getElementDescriptor(0), model.items, met, out)
            }

            is SchemaModel.Dictionary -> {
                out.identity(descriptor.getElementDescriptor(0))
                describe(descriptor.getElementDescriptor(1), model.values, met, out)
            }

            is SchemaModel.Ref -> {
                describe(model.name, met, out)
            }

            is SchemaModel.Enum -> {
                model.values.forEach { out.text(it) }
            }

            // Custom serializers may give one serial name to primitives of different kinds.
            is SchemaModel.Primitive -> {
                out.text(descriptor.kind.toString())
            }

            is SchemaModel.Override -> {
                out.text(model.schema.toString())
            }

            // Nothing below them but the serial name written above.
            is SchemaModel.Object, is SchemaModel.OneOf, is SchemaModel.Variant, is SchemaModel.Alias, SchemaModel.Unknown -> {}
        }
    }

    // The serial name, and the class of a contextual descriptor, whose serial name holds only its simple name.
    private fun StringBuilder.identity(descriptor: SerialDescriptor) {
        text(descriptor.serialName)
        descriptor.capturedKClass?.let { text(it.java.name) }
    }

    private fun StringBuilder.text(value: String) {
        append(value.length).append(':').append(value)
    }

    private companion object {
        const val MAX_NAME_LENGTH = 128
        const val MAX_LABEL_DEPTH = 4
        const val DIGEST_BYTES = 4
    }
}
