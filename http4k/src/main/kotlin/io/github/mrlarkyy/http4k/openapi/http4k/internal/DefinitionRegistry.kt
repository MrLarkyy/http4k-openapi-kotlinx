package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers which schema owns each schema name of one renderer, so a name is never shared by two different schemas when one of them comes from this renderer.
 *
 * A schema is identified by its source (a serial name, or [DELEGATED] for schemas that http4k rendered) and everything
 * its descriptor reaches. Instantiations of one generic class get the names `Box`, `Box-2` and so on, in the order they
 * arrive; [DocumentNames] replaces those in the document.
 *
 * Safe for concurrent use without locking: the first schema registered under a name wins and every other thread
 * compares against it.
 */
internal class DefinitionRegistry(
    private val maxDefinitions: Int,
    private val equivalence: DescriptorEquivalence,
) {
    private val owners = ConcurrentHashMap<String, SchemaOwner>()

    /**
     * Registers every definition of [schema] and returns their registry names by the names of the walk. The root is
     * called [rootOverride] when given, every other definition [prefix] and its schema name. Fails when a different
     * schema owns such a name or the registry is full.
     */
    fun register(
        schema: WalkedSchema,
        rootOverride: String?,
        prefix: String,
    ): Map<String, String> {
        val names = HashMap<String, String>(schema.definitions.size * 2)
        // What a variant is called after its subclass: the stem, with the number of its instantiation.
        val variantParts = HashMap<String, String>(schema.definitions.size * 2)
        val safePrefix = SchemaNames.sanitize(prefix)
        for ((local, definition) in schema.definitions) {
            if (definition.model is SchemaModel.Variant) continue
            val stem = definition.stem ?: local
            val override = rootOverride?.takeIf { local == schema.root }
            val base = override?.let(SchemaNames::sanitize) ?: (safePrefix + stem)
            val source = definition.descriptor.serialName
            val owner = SchemaOwner(source, base, safePrefix, stem, definition.descriptor, fixed = override != null)
            val name = claim(owner, numbered = true)
            names[local] = name
            variantParts[local] = stem + name.removePrefix(base)
        }
        for ((parent, definition) in schema.definitions) {
            val choice = definition.model as? SchemaModel.OneOf ?: continue
            for (local in choice.mapping.values) {
                val variant = schema.definitions.getValue(local)
                val model = variant.model as SchemaModel.Variant
                val base = safePrefix + (definition.stem ?: parent) + "_" + variantParts.getValue(model.ref)
                val source = variant.descriptor.serialName
                val owner = SchemaOwner(source, base, safePrefix, base, variant.descriptor, names.getValue(parent))
                owner.model.set(model.renamed(names::getValue))
                names[local] = claim(owner, numbered = false)
            }
        }
        for ((local, definition) in schema.definitions) {
            val name = names.getValue(local)
            val model = definition.model.renamed(names::getValue)
            val owner = owners.getValue(name)
            // A type that recurs to a root with a chosen name refers elsewhere than the same type without it.
            check(owner.model.compareAndSet(null, model) || owner.model.get() == model) {
                collision(name, owner.source, definition.descriptor.serialName)
            }
        }
        return names
    }

    /** Registers that http4k rendered the schema called [name]; fails like [register]. */
    fun registerDelegated(name: String) {
        claim(SchemaOwner(DELEGATED, name), numbered = false)
    }

    /** The owners of those [names] that this renderer built. */
    fun ownersOf(names: Set<String>): Map<String, SchemaOwner> {
        val result = LinkedHashMap<String, SchemaOwner>(names.size * 2)
        for (name in names) {
            val owner = owners[name]
            if (owner?.model?.get() != null) result[name] = owner
        }
        return result
    }

    /** The default values of the schema called [name], or null while no example has told them. */
    fun defaultsOf(name: String): Map<String, JsonElement>? = owners[name]?.defaults?.get()

    /**
     * Remembers the [defaults] of the registered schema called [name]. A property keeps its default only while every
     * call agrees on it, so the result does not depend on the order of the calls.
     */
    fun registerDefaults(
        name: String,
        defaults: Map<String, JsonElement>,
    ) {
        owners[name]?.defaults?.updateAndGet { known ->
            known?.filter { (property, value) -> defaults[property] == value } ?: defaults
        }
    }

    // The name of the candidate: its base, or with numbered the first free base-n when instantiations share the base.
    private fun claim(
        candidate: SchemaOwner,
        numbered: Boolean,
    ): String {
        val base = candidate.base
        var number = 1
        while (true) {
            val name = if (number == 1) base else "$base-$number"
            val owner = owners[name] ?: addOrGetOwner(name, candidate) ?: return name
            val mayMoveOn = numbered && !candidate.fixed
            if (owner.base == base) {
                if (sameSchema(owner, candidate)) {
                    if (candidate.fixed) owner.fixed = true
                    return name
                }
                check(mayMoveOn && isOtherInstantiation(owner, candidate)) { collision(name, owner.source, candidate.source) }
            } else {
                // A numbered slot of another base, or a class that is really called like one.
                check(mayMoveOn) { collision(name, owner.source, candidate.source) }
            }
            number++
        }
    }

    /** Schemas that http4k rendered may share a name with different JSON: http4k itself keeps the last one. */
    private fun sameSchema(
        owner: SchemaOwner,
        candidate: SchemaOwner,
    ): Boolean {
        if (owner.source != candidate.source) return false
        if (owner.source == DELEGATED) return true
        if (candidate.choice != null) return owner.model.get() == candidate.model.get()
        val known = owner.descriptor ?: return false
        val descriptor = candidate.descriptor ?: return false
        return owner.choice == null && equivalence.same(known, descriptor)
    }

    private fun isOtherInstantiation(
        owner: SchemaOwner,
        candidate: SchemaOwner,
    ): Boolean {
        val known = owner.descriptor ?: return false
        val descriptor = candidate.descriptor ?: return false
        return owner.choice == null && equivalence.isOtherInstantiation(known, descriptor)
    }

    private fun collision(
        name: String,
        first: String,
        second: String,
    ): String =
        "Schema name '${SchemaNames.shorten(name)}' is used by two different schemas: " +
            "'${SchemaNames.shorten(first)}' and '${SchemaNames.shorten(second)}'"

    private fun addOrGetOwner(
        name: String,
        candidate: SchemaOwner,
    ): SchemaOwner? {
        check(owners.size < maxDefinitions) {
            "${SchemaNames.shorten(candidate.source)}: more than $maxDefinitions schema definitions are not supported"
        }
        return owners.putIfAbsent(name, candidate)
    }

    internal companion object {
        /** The source of schemas that http4k rendered instead of this library. */
        const val DELEGATED = "http4k"
    }
}
