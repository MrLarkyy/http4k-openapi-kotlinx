package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.Collections
import java.util.IdentityHashMap

/** Compares who may call an operation, and how. */
internal class SecurityComparison(
    private val collector: ChangeCollector,
) {
    /**
     * The `security` of an operation, its own or the one of the document. The [new] operation is at [pointer], the [old]
     * one at [baselinePointer]. Inherited by both, a change is one of the document.
     */
    fun requirements(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
        baselinePointer: String,
    ) {
        val oldPlace = place(old, baselinePointer)
        val newPlace = place(new, pointer)
        val before = alternatives(collector.before, old, oldPlace)
        val after = alternatives(collector.after, new, newPlace)
        val at = if ("security" in new) newPlace else oldPlace
        // A client of the baseline still gets in when it sends everything some current alternative asks for.
        val insufficient =
            before.any { sent ->
                after.none { asked -> asked.all { (scheme, scopes) -> sent[scheme]?.containsAll(scopes) == true } }
            }
        if (insufficient) {
            collector.breaking(at, "security requirements became stricter")
        } else if (before.toSet() != after.toSet()) {
            collector.compatible(at, "security requirements changed")
        }
    }

    /** Where the `security` is that applies to the [operation] at [pointer]. */
    private fun place(
        operation: JsonObject,
        pointer: String,
    ): String = if ("security" in operation) "$pointer/security" else "/security"

    /** The definitions of the schemes of the baseline: changed, or gone from the current document. */
    fun schemes() {
        val old = collector.before.components("securitySchemes")
        val new = collector.after.components("securitySchemes")
        val required = if (new.keys.containsAll(old.keys)) emptySet() else required()
        for (name in old.keys.sorted()) {
            val pointer = "/components/securitySchemes/${escaped(name)}"
            if (name !in new) {
                if (name in required) {
                    collector.breaking(pointer, "security scheme removed while 'security' still names it")
                } else {
                    collector.compatible(pointer, "security scheme removed")
                }
                continue
            }
            val (before, after) = collector.dereferenced(old.getValue(name), new.getValue(name), pointer)
            for (field in WIRE_FIELDS) {
                if (before[field] != after[field]) collector.breaking("$pointer/$field", "security scheme changed")
            }
            collector.uncompared(before["flows"], after["flows"], "$pointer/flows")
            collector.otherMembers(before, after, HANDLED_MEMBERS, pointer)
        }
    }

    /**
     * The scheme names a `security` of the current document asks for: its own one and those of every operation of its
     * paths, webhooks and callbacks.
     */
    private fun required(): Set<String> {
        val side = collector.after
        val names = HashSet<String>()
        side.root["security"]?.let { names += names(side, it, "/security") }
        val items = ArrayDeque<Pair<JsonElement, String>>()

        fun add(
            holder: Map<String, JsonElement>,
            pointer: String,
        ) = holder.forEach { (key, item) -> if (!key.startsWith("x-")) items.add(item to "$pointer/${escaped(key)}") }

        add(side.child(side.root, "paths", ""), "/paths")
        add(side.child(side.root, "webhooks", ""), "/webhooks")
        // Callbacks can lead back through a `$ref`; an operation is the same instance however it is reached.
        val seen = Collections.newSetFromMap(IdentityHashMap<JsonObject, Boolean>())
        while (items.isNotEmpty()) {
            val (element, pointer) = items.removeFirst()
            for ((method, operation) in side.operations(side.pathItem(element, pointer).merged, pointer)) {
                if (!seen.add(operation)) continue
                val at = "$pointer/$method"
                operation["security"]?.let { names += names(side, it, "$at/security") }
                for ((name, callback) in side.child(operation, "callbacks", at)) {
                    val callbackAt = "$at/callbacks/${escaped(name)}"
                    // A callback may be a reference object, whose strings are not path items.
                    val members =
                        side.dereference(callback, callbackAt).filterNot { (key, value) ->
                            key in REFERENCE_MEMBERS && value is JsonPrimitive
                        }
                    add(members, callbackAt)
                }
            }
        }
        return names
    }

    private fun names(
        side: DocumentSide,
        security: JsonElement,
        at: String,
    ): List<String> = side.array(security, at).flatMap { side.obj(it, at).keys }

    private fun escaped(token: String): String = token.replace("~", "~0").replace("/", "~1")

    /** Scheme names with their scopes, declared [at] a place; one empty alternative stands for anonymous access. */
    private fun alternatives(
        side: DocumentSide,
        operation: JsonObject,
        at: String,
    ): List<Map<String, Set<String>>> {
        val declared = operation["security"] ?: side.root["security"]
        val alternatives =
            declared?.let { security ->
                side.array(security, at).map { alternative ->
                    side.obj(alternative, at).mapValues { (_, scopes) ->
                        side.array(scopes, at).mapTo(HashSet()) { side.string(it, at) }
                    }
                }
            }
        return alternatives?.takeUnless { it.isEmpty() } ?: listOf(emptyMap())
    }

    private companion object {
        private val WIRE_FIELDS = listOf("type", "in", "name", "scheme", "openIdConnectUrl", "oauth2MetadataUrl")
        private val REFERENCE_MEMBERS = setOf("\$ref", "summary", "description")
        private val HANDLED_MEMBERS = WIRE_FIELDS.toSet() + "flows" + ComparedPart.SECURITY_SCHEME.meaningless
    }
}
