package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.JsonElement
import java.util.concurrent.atomic.AtomicReference

/**
 * The schema that owns one name of a [DefinitionRegistry]. The name is [base], with a number when another
 * instantiation of the same generic class came first; [base] is [prefix] and [stem] unless the caller chose it.
 */
internal class SchemaOwner(
    /** The serial name, or [DefinitionRegistry.DELEGATED]. */
    val source: String,
    val base: String,
    val prefix: String = "",
    val stem: String = base,
    val descriptor: SerialDescriptor? = null,
    /** For the variant of a polymorphic type, the name of that type's schema. */
    val choice: String? = null,
    fixed: Boolean = false,
    /** For the root of an overridden type, its model, which alone tells such schemas apart. */
    val overridden: SchemaModel? = null,
) {
    /** True once a caller has chosen this name, so the document keeps it. */
    @Volatile
    var fixed: Boolean = fixed

    /** The model with references by registry name; null for schemas that http4k rendered. */
    val model = AtomicReference<SchemaModel>()

    /** Default values by property, once an example has told them; no part of what makes two schemas the same. */
    val defaults = AtomicReference<Map<String, JsonElement>>()
}
