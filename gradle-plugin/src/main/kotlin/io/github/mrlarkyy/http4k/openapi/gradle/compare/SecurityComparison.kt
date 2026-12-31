package io.github.mrlarkyy.http4k.openapi.gradle.compare

import kotlinx.serialization.json.JsonObject

/** Compares who may call an operation, and how. */
internal class SecurityComparison(
    private val collector: ChangeCollector,
) {
    /** The `security` of an operation, its own or the one of the document. */
    fun requirements(
        old: JsonObject,
        new: JsonObject,
        pointer: String,
    ) {
        val before = alternatives(collector.before, old, pointer)
        val after = alternatives(collector.after, new, pointer)
        // A client of the baseline still gets in when it sends everything some current alternative asks for.
        val insufficient =
            before.any { sent ->
                after.none { asked -> asked.all { (scheme, scopes) -> sent[scheme]?.containsAll(scopes) == true } }
            }
        if (insufficient) {
            collector.breaking("$pointer/security", "security requirements became stricter")
        } else if (before.toSet() != after.toSet()) {
            collector.compatible("$pointer/security", "security requirements changed")
        }
    }

    /** The definitions of the schemes both documents declare. */
    fun schemes() {
        val old = schemes(collector.before)
        val new = schemes(collector.after)
        for (name in old.keys.intersect(new.keys).sorted()) {
            val pointer = "/components/securitySchemes/${name.replace("~", "~0").replace("/", "~1")}"
            val before = collector.before.dereference(old.getValue(name), pointer)
            val after = collector.after.dereference(new.getValue(name), pointer)
            for (field in WIRE_FIELDS) {
                if (before[field] != after[field]) collector.breaking("$pointer/$field", "security scheme changed")
            }
            collector.uncompared(before["flows"], after["flows"], "$pointer/flows")
        }
    }

    private fun schemes(side: DocumentSide): JsonObject =
        side.child(side.child(side.root, "components", ""), "securitySchemes", "/components")

    /** Scheme names with their scopes; one empty alternative stands for anonymous access. */
    private fun alternatives(
        side: DocumentSide,
        operation: JsonObject,
        pointer: String,
    ): List<Map<String, Set<String>>> {
        val at = "$pointer/security"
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
    }
}
