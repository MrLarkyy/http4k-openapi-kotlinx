package io.github.mrlarkyy.http4k.openapi.http4k.internal

import kotlinx.serialization.json.JsonElement

/**
 * How to add an entry to the collections at a place, whose size a default may tell, and how to order the entries
 * otherwise, which a default may compare.
 *
 * @property ways each adds what its second argument makes of the last entry: one for a list, one for each other key of a
 * map. A collection that cannot be changed that way is returned as it is.
 * @property entries the changes of the added entry, in the order to try them: first those that change every property.
 * @property inFront the orders to try with the last entry in front.
 * @property isFull whether one of the collections has every entry that there is, such as a set of all values of an enum,
 * so that none larger has to be seen. Any accepted change of it then counts.
 */
internal class CollectionGrowth(
    val ways: List<(JsonElement, (JsonElement) -> JsonElement) -> JsonElement>,
    val entries: List<(JsonElement) -> JsonElement>,
    val inFront: List<(JsonElement) -> JsonElement>,
    val isFull: Boolean,
)
