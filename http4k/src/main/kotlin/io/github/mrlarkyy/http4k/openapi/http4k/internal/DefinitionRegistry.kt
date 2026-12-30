package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.descriptors.SerialDescriptor
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers which schema owns each schema name of one renderer, so a name is never shared by two different schemas when one of them comes from this renderer.
 *
 * A schema is identified by its source (a serial name, or [DELEGATED] for schemas that http4k rendered) and its model,
 * because kotlinx descriptors of two types with one serial name compare equal even when their elements differ.
 *
 * Safe for concurrent use without locking: the first schema registered under a name wins and every other thread
 * compares against it.
 */
internal class DefinitionRegistry(
    private val maxDefinitions: Int = DescriptorWalker.MAX_DEFINITIONS,
) {
    private class Owner(
        val source: String,
        val descriptor: SerialDescriptor? = null,
        val model: SchemaModel? = null,
    ) {
        /** Schemas that http4k rendered may share a name with different JSON: http4k itself keeps the last one. */
        fun sameAs(other: Owner): Boolean = source == other.source && (source == DELEGATED || model == other.model)
    }

    private val owners = ConcurrentHashMap<String, Owner>()

    /**
     * Registers the [model] that [source] renders from [descriptor] under [name], with references by document name;
     * fails when a different schema owns [name] or the registry is full.
     */
    fun register(
        name: String,
        source: String,
        descriptor: SerialDescriptor,
        model: SchemaModel,
    ) {
        register(name, Owner(source, descriptor, model))
    }

    /** Registers that http4k rendered the schema called [name]; fails like [register]. */
    fun registerDelegated(name: String) {
        register(name, Owner(DELEGATED))
    }

    /** The model of the schema called [name], or null when this renderer did not build it. */
    fun modelOf(name: String): SchemaModel? = owners[name]?.model

    private fun register(
        name: String,
        candidate: Owner,
    ) {
        val owner = owners[name] ?: addOrGetOwner(name, candidate)
        check(owner == null || owner.sameAs(candidate)) {
            "Schema name '${SchemaNames.shorten(name)}' is used by two different schemas: " +
                "'${SchemaNames.shorten(owner?.source.orEmpty())}' and '${SchemaNames.shorten(candidate.source)}'"
        }
    }

    private fun addOrGetOwner(
        name: String,
        candidate: Owner,
    ): Owner? {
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
