package io.github.mrlarkyy.http4k.openapi.http4k

import io.github.mrlarkyy.http4k.openapi.http4k.internal.DescriptorWalker

/**
 * How large the schemas of one [KotlinxApiRenderer] may get. Rendering a type beyond a limit fails with an
 * [IllegalArgumentException] that names the path to it.
 *
 * @param maxDepth the deepest nesting of classes, lists and maps below the class of an example, from 1 to 256 (default
 * 32). A type that is already on the way down is a reference and does not count again.
 * @param maxDefinitions the most schemas under `components/schemas`, at least 1 (default 4096).
 * @throws IllegalArgumentException when a limit is outside its range.
 */
public class SchemaLimits
    @JvmOverloads
    public constructor(
        maxDepth: Int = DescriptorWalker.MAX_DEPTH,
        maxDefinitions: Int = DescriptorWalker.MAX_DEFINITIONS,
    ) {
        internal val maxDepth: Int = maxDepth
        internal val maxDefinitions: Int = maxDefinitions

        init {
            require(maxDepth in 1..HIGHEST_MAX_DEPTH) { "maxDepth must be from 1 to $HIGHEST_MAX_DEPTH, not $maxDepth" }
            require(maxDefinitions >= 1) { "maxDefinitions must be at least 1, not $maxDefinitions" }
        }

        private companion object {
            // Schemas are walked recursively; this stays well clear of a stack overflow.
            const val HIGHEST_MAX_DEPTH = 256
        }
    }
