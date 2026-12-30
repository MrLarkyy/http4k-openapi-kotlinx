package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.SerialDescriptor

/**
 * The result of walking one root descriptor: the [root] definition name and every reachable definition, sorted by name.
 */
internal data class WalkedSchema(
    val root: String,
    val definitions: Map<String, Definition>,
) {
    /** One named schema together with the descriptor it came from. */
    data class Definition(
        val descriptor: SerialDescriptor,
        val model: SchemaModel,
    ) {
        /** The names of the elements of an object that may be left out of the JSON because they have a default. */
        @OptIn(ExperimentalSerializationApi::class)
        val optionalElements: List<String> =
            if (model is SchemaModel.Object) {
                (0 until descriptor.elementsCount).filter(descriptor::isElementOptional).map(descriptor::getElementName)
            } else {
                emptyList()
            }
    }
}
