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
 * Safe for concurrent use: the first schema registered under a name wins and every other thread compares against it.
 * Only the registration of a new name takes a lock, so there are never more than [maxDefinitions] names.
 */
internal class DefinitionRegistry(
    private val maxDefinitions: Int,
    private val equivalence: DescriptorEquivalence,
) {
    private val owners = ConcurrentHashMap<String, SchemaOwner>()

    // Bounded by the owners, which every name is claimed among first.
    private val delegated = ConcurrentHashMap<String, JsonElement>()

    // By source, the defaults that all owners of that serial name agree on.
    private val agreed = ConcurrentHashMap<String, Map<String, JsonElement>>()

    /**
     * Registers every definition of [schema] and returns their registry names by the names of the walk. The root is
     * called [rootOverride] when given, every other definition [prefix] and its schema name. A definition that refers
     * back to a root renamed that way, directly or not, is another schema than elsewhere and is called [rootOverride]`_`
     * and its schema name. Fails when a different schema owns such a name or the registry is full.
     */
    fun register(
        schema: WalkedSchema,
        rootOverride: String?,
        prefix: String,
    ): Map<String, String> {
        val names = HashMap<String, String>(schema.definitions.size * 2)
        // What a variant is called after its base and subclass: the stem, with the number of its instantiation.
        val variantParts = HashMap<String, String>(schema.definitions.size * 2)
        val safePrefix = SchemaNames.sanitize(prefix)
        val chosen = rootOverride?.let(SchemaNames::sanitize)
        val rootStem = schema.definitions.getValue(schema.root).stem ?: schema.root
        val scoped = if (chosen == null || chosen == safePrefix + rootStem) emptySet() else reachingRoot(schema) - schema.root

        fun prefixOf(local: String): String = if (local in scoped) "${chosen}_" else safePrefix
        val rootDescriptor = schema.definitions.getValue(schema.root).descriptor
        val root = rootDescriptor.serialName

        for ((local, definition) in schema.definitions) {
            if (definition.model is SchemaModel.Variant) continue
            val stem = definition.stem ?: local
            val override = chosen?.takeIf { local == schema.root }
            val ownPrefix = prefixOf(local)
            val base = override ?: (ownPrefix + stem)
            val source = definition.descriptor.serialName
            // Only the alias of an override stands for a descriptor that wraps nothing.
            val overridden = definition.model.takeIf { it is SchemaModel.Alias && !definition.descriptor.isInline }
            val owner =
                SchemaOwner(source, base, ownPrefix, stem, definition.descriptor, fixed = override != null, overridden = overridden)
            val name = claim(owner, numbered = true, root)
            names[local] = name
            variantParts[local] = stem + name.removePrefix(base)
        }
        for ((parent, definition) in schema.definitions) {
            val choice = definition.model as? SchemaModel.OneOf ?: continue
            for (local in choice.mapping.values) {
                val variant = schema.definitions.getValue(local)
                val model = variant.model as SchemaModel.Variant
                val ownPrefix = prefixOf(parent)
                // The number of the base too: a subclass that ignores the type argument is one schema under every base.
                val base = ownPrefix + variantParts.getValue(parent) + "_" + variantParts.getValue(model.ref)
                val source = variant.descriptor.serialName
                val owner = SchemaOwner(source, base, ownPrefix, base, variant.descriptor, names.getValue(parent))
                owner.model.set(model.renamed(names::getValue))
                names[local] = claim(owner, numbered = false, root)
            }
        }
        for ((local, definition) in schema.definitions) {
            val name = names.getValue(local)
            val model = definition.model.renamed(names::getValue)
            val owner = owners.getValue(name)
            // A chosen name can equal a scoped one, whose schema refers elsewhere.
            check(owner.model.compareAndSet(null, model) || owner.model.get() == model) {
                collision(name, owner.source, definition.descriptor.serialName)
            }
        }
        return names
    }

    // The definitions from which the root can be reached, the root included.
    private fun reachingRoot(schema: WalkedSchema): Set<String> {
        val referrers = HashMap<String, MutableList<String>>()
        for ((local, definition) in schema.definitions) {
            definition.model.renamed { target -> target.also { referrers.getOrPut(it) { ArrayList() }.add(local) } }
        }
        val reaching = hashSetOf(schema.root)
        val open = ArrayDeque(listOf(schema.root))
        while (open.isNotEmpty()) {
            referrers[open.removeLast()]?.forEach { if (reaching.add(it)) open.add(it) }
        }
        return reaching
    }

    /** Registers that http4k rendered [schema] under [name], the last one as http4k keeps it; fails like [register]. */
    fun registerDelegated(
        name: String,
        schema: JsonElement,
    ) {
        claim(SchemaOwner(DELEGATED, name), numbered = false, name)
        delegated[name] = schema
    }

    /** The schema that http4k rendered under [name], or null when it did not. */
    fun delegatedSchema(name: String): JsonElement? = delegated[name]

    /** The owners of those [names] that this renderer built. */
    fun ownersOf(names: Set<String>): Map<String, SchemaOwner> {
        val result = LinkedHashMap<String, SchemaOwner>(names.size * 2)
        for (name in names) {
            val owner = owners[name]
            if (owner?.model?.get() != null) result[name] = owner
        }
        return result
    }

    /**
     * The default values of the schema called [name], or null while no example has told them. A value counts only while
     * every other schema of the same serial name that an example has told about has it too.
     */
    fun defaultsOf(name: String): Map<String, JsonElement>? {
        val owner = owners[name] ?: return null
        val own = owner.defaults.get() ?: return null
        val shared = agreed[owner.source].orEmpty()
        return own.filter { (property, value) -> shared[property] == value }
    }

    /**
     * Remembers the [defaults] of the registered schema called [name]. A property keeps its default only while every
     * call agrees on it, so the result does not depend on the order of the calls.
     */
    fun registerDefaults(
        name: String,
        defaults: Map<String, JsonElement>,
    ) {
        val owner = owners[name] ?: return
        agreed.merge(owner.source, defaults) { known, told -> known.filter { (property, value) -> told[property] == value } }
        owner.defaults.updateAndGet { known ->
            known?.filter { (property, value) -> defaults[property] == value } ?: defaults
        }
    }

    // The name of the candidate: its base, or with numbered the first free base-n when instantiations share the base.
    private fun claim(
        candidate: SchemaOwner,
        numbered: Boolean,
        root: String,
    ): String {
        val base = candidate.base
        var number = 1
        while (true) {
            val name = if (number == 1) base else "$base-$number"
            val owner = owners[name] ?: addOrGetOwner(name, candidate, root) ?: return name
            val mayMoveOn = numbered && !candidate.fixed
            if (owner.base == base) {
                if (sameSchema(owner, candidate)) {
                    if (candidate.fixed) owner.fixed = true
                    return name
                }
                check(mayMoveOn && isOtherInstantiation(owner, candidate)) { collision(name, owner.source, candidate.source) }
            } else {
                // A numbered slot of another base, or a class that is really called like one. A name that a caller
                // chose, or one of http4k, fails here as it does when it comes after the numbered schema.
                val chosen = owner.base == name && (owner.fixed || owner.source == DELEGATED)
                check(mayMoveOn && !chosen) { collision(name, owner.source, candidate.source) }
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
        if (owner.overridden != null || candidate.overridden != null) return owner.overridden == candidate.overridden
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

    private fun addOrGetOwner(
        name: String,
        candidate: SchemaOwner,
        root: String,
    ): SchemaOwner? =
        // Only new names come here; the count and the insert are one step, so the limit cannot be passed.
        synchronized(owners) {
            owners[name] ?: run {
                require(owners.size < maxDefinitions) {
                    "${SchemaNames.shorten(root)}: more than $maxDefinitions schema definitions are not supported, at " +
                        "'${SchemaNames.shorten(candidate.source)}'"
                }
                owners[name] = candidate
                null
            }
        }

    internal companion object {
        /** The source of schemas that http4k rendered instead of this library. */
        const val DELEGATED = "http4k"

        /** The message when the schemas of the sources [first] and [second] both take [name]. */
        fun collision(
            name: String,
            first: String,
            second: String,
        ): String =
            "Schema name '${SchemaNames.shorten(name)}' is used by two different schemas: " +
                "'${SchemaNames.shorten(first)}' and '${SchemaNames.shorten(second)}'"
    }
}
