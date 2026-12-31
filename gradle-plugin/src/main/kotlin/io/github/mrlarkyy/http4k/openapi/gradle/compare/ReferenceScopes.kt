package io.github.mrlarkyy.http4k.openapi.gradle.compare

import io.github.mrlarkyy.http4k.openapi.gradle.internal.DocumentException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URI

/**
 * Makes every `$ref` of a document mean the same wherever it stands. A schema with an `$id` is a resource of its own, and
 * a `$ref` in it is relative to that `$id`, so both are written out in full: `#Key` becomes `<id>#Key`.
 *
 * That copies an `$id` into everything below it, so the length of one and all the text added are limited.
 */
internal class ReferenceScopes private constructor(
    /** Which document this is, for error messages. */
    private val document: String,
) {
    private var added = 0L

    /** A [schema] with an `$id`, which is [uri] when written out. */
    private class Scope(
        val uri: String,
        val schema: JsonObject,
    ) {
        /** What a reference in the schema is relative to; `null` when [uri] is no valid URI. */
        val base: URI? =
            try {
                val parsed = URI.create(uri)
                // `URI` joins `https://host` and `name` without a slash.
                if (parsed.rawAuthority != null && parsed.rawPath.isEmpty()) parsed.resolve("/") else parsed
            } catch (invalid: IllegalArgumentException) {
                null
            }
    }

    private fun schema(
        schema: JsonObject,
        outer: Scope?,
    ): JsonObject {
        val id = RefResolver.resourceId(schema) ?: return members(schema, outer)
        val uri = limited(if (outer == null) id else resolved(outer, limited(id, "\$id")), "\$id")
        val scope = Scope(counted(id, uri), schema)
        return JsonObject(members(schema, scope) + ("\$id" to JsonPrimitive(uri)))
    }

    private fun members(
        holder: JsonObject,
        scope: Scope?,
    ): JsonObject =
        JsonObject(
            holder.mapValues { (keyword, value) ->
                val ref = if (keyword == "\$ref") RefResolver.string(value) else null
                when {
                    RefResolver.holdsData(keyword) -> value
                    ref != null && scope != null -> JsonPrimitive(counted(ref, reference(ref, scope)))
                    else -> nested(value, keyword in RefResolver.NAME_MAPS, scope)
                }
            },
        )

    /** [named] marks a map whose keys are names, so none of them is read as a keyword. */
    private fun nested(
        element: JsonElement,
        named: Boolean,
        scope: Scope?,
    ): JsonElement =
        when {
            element is JsonArray -> JsonArray(element.map { nested(it, false, scope) })
            element !is JsonObject -> element
            named -> JsonObject(element.mapValues { nested(it.value, false, scope) })
            else -> schema(element, scope)
        }

    /** OpenAPI documents use `#/components/...` in a schema with an `$id` too, so a pointer it lacks is left to the root. */
    private fun reference(
        ref: String,
        scope: Scope,
    ): String =
        when {
            ref.startsWith("#/") && !hasTarget(scope.schema, ref) -> {
                ref
            }

            ref.isEmpty() || ref.startsWith("#") -> {
                scope.uri + ref
            }

            else -> {
                limited(ref.substringBefore('#'), "\$ref")
                resolved(scope, ref)
            }
        }

    private fun hasTarget(
        schema: JsonObject,
        ref: String,
    ): Boolean =
        try {
            RefResolver.pointed(schema, ref.removePrefix("#")) != null
        } catch (invalid: IllegalArgumentException) {
            // Left as it is, the `$ref` fails with a message when it is followed.
            false
        }

    /** What [reference] means in the [scope]; one that is no valid URI is only ever compared by its text. */
    private fun resolved(
        scope: Scope,
        reference: String,
    ): String =
        try {
            scope.base?.resolve(reference)?.toString() ?: reference
        } catch (invalid: IllegalArgumentException) {
            reference
        }

    /** The [uri] of a [keyword]; checked before it is resolved, which takes quadratic time for one of many `../`. */
    private fun limited(
        uri: String,
        keyword: String,
    ): String {
        if (uri.length > MAX_ID_LENGTH) fail("the URI of a $keyword in the $document document is longer than $MAX_ID_LENGTH characters")
        return uri
    }

    private fun counted(
        old: String,
        new: String,
    ): String {
        added += (new.length - old.length).coerceAtLeast(0)
        if (added > MAX_ADDED) {
            fail("the \$id values in the $document document add more than $MAX_ADDED characters to what refers to them")
        }
        return new
    }

    private fun fail(reason: String): Nothing = throw DocumentException("Cannot compare the OpenAPI documents: $reason")

    internal companion object {
        private const val MAX_ID_LENGTH = 2000
        private const val MAX_ADDED = 32 * 1024 * 1024

        /** [root] with every `$id`, and every `$ref` in a schema with one, written out in full. */
        fun qualified(
            root: JsonObject,
            document: String,
        ): JsonObject = ReferenceScopes(document).members(root, null)
    }
}
