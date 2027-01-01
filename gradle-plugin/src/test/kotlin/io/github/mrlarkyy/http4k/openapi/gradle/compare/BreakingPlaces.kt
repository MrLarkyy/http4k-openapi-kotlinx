package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * Where a change of [SchemaMutations] breaks although it passes at the other places of the documents that
 * [OpenApiMutationTest] makes it in. Each group of places says why.
 */
internal object BreakingPlaces {
    private const val KEYWORDS = "Keywords/properties"

    /** A reference or null, which is read as the target itself. A keyword or a branch more makes it a union again. */
    private val nullable =
        setOf(
            "Catalog/properties/gaps/items",
            "Drawing/properties/dot",
            "Kinds/properties/maybeOwner",
            "Ping/properties/pong",
            "Tree/properties/next",
        )
    private val nullableReferences = nullable.map { "$it/anyOf/0" }.toSet()

    /** The branch for null alone, which is one only as long as it says nothing else. */
    private val nulls = nullable.map { "$it/anyOf/1" }.toSet()

    private const val NAMELESS_WITH_COUNT = "$KEYWORDS/shapes/anyOf/2"
    private val namelessWithProperty = setOf("$KEYWORDS/shapes/anyOf/0", "$KEYWORDS/shapes/anyOf/1")
    private val namelessProperties = setOf("$KEYWORDS/shapes/anyOf/0/properties/side", "$KEYWORDS/shapes/anyOf/1/properties/radius")

    /** Branches that are no reference. Nothing tells which one became which, so an edited one is a removed and an added one. */
    private val nameless =
        (0..2).flatMap { listOf("$KEYWORDS/any/anyOf/$it", "$KEYWORDS/one/oneOf/$it") }.toSet() +
            namelessWithProperty + namelessProperties + NAMELESS_WITH_COUNT

    /** Branches that the mapping of a `discriminator` names. It names a schema outside the union once one is wrapped. */
    private val mapped =
        setOf("Animal/oneOf/0", "Payment/oneOf/0", "Polygon/oneOf/0", "Shape/oneOf/0", "Shape/oneOf/1", "Shape/oneOf/2")

    /** Unions whose branches leave their type to an `allOf`, so nothing tells them apart from a branch of another type. */
    private val untypedUnions = setOf("Animal", "Payment", "Polygon", "Shape")

    /** Compositions with a member that declares a property, which is not known any more without it. */
    private val subtypes = setOf("Animal_dog", "Payment_cash", "Polygon_square", "Shape_circle", "Shape_point", "Shape_square")
    private const val PARTS = "$KEYWORDS/parts"

    /** Has a `not`, which is not understood, so that no change beside it is known to be harmless. */
    private const val UNREAD = "$KEYWORDS/except"

    /** Schemas that apply to the same object as one with properties, which their `additionalProperties` would reject. */
    private val besideProperties =
        untypedUnions + subtypes + (subtypes - "Shape_point").map { "$it/allOf/1" } +
            setOf("Owner", "cash", "circle", "dog", "point", "square") +
            setOf(PARTS, "$PARTS/allOf/1", "$PARTS/allOf/2", "$KEYWORDS/shapes")

    /** Schemas with an `enum`, whose values are gone after a `const` of another one. */
    private val enums =
        subtypes.map { "$it/allOf/1/properties/${if (it == "Payment_cash") "method" else "type"}" } +
            listOf("color", "defaultColor", "maybeColor").map { "Kinds/properties/$it" } + "$KEYWORDS/choice"

    /** References to an object with properties, which are not known any more where anything is accepted. */
    private val objectReferences =
        listOf("Catalog", "Contract", "Drawing", "Keywords", "Kinds").map { "Item/properties/$it" } +
            listOf("byName/additionalProperties", "counted", "items/items", "maybeItems/items", "ping", "titled", "tree")
                .map { "Catalog/properties/$it" } +
            listOf("corner", "outline", "payment", "pet").map { "Drawing/properties/$it" } +
            subtypes.map { "$it/allOf/0" } +
            listOf("Contract/properties/inner", "Kinds/properties/owner", "Pong/properties/pings/items", "Tree/properties/children/items") +
            listOf("$KEYWORDS/owner", "$PARTS/allOf/0")

    /** Lists of such objects. */
    private val objectLists =
        setOf("Catalog/properties/gaps", "Catalog/properties/items", "Catalog/properties/maybeItems") +
            setOf("Pong/properties/pings", "Tree/properties/children")

    private val additions =
        listOf(
            "add additionalProperties",
            "add allOf",
            "add format",
            "add items",
            "add maxItems",
            "add maxLength",
            "add maxProperties",
            "add maximum",
            "add minItems",
            "add minLength",
            "add minimum",
            "add required",
            "add a required property",
        )

    private fun both(): List<Pair<Set<String>, List<String>>> =
        listOf(
            nullable + nulls + nameless + UNREAD to listOf("add an optional property"),
            mapped to listOf("wrap in one allOf", "wrap in one anyOf", "wrap in one oneOf"),
            nulls to listOf("wrap in one anyOf", "wrap in one oneOf"),
        )

    private fun request(is31: Boolean): List<Pair<Set<String>, List<String>>> =
        listOf(
            nameless to listOf("remove type", "accept null in the type"),
            nameless + mapped to listOf("accept null by anyOf", "accept null by oneOf"),
            namelessProperties + "$KEYWORDS/any/anyOf/1" + "$KEYWORDS/one/oneOf/1" to listOf("integer to number"),
            setOf(NAMELESS_WITH_COUNT) to listOf("lower minProperties", "remove minProperties"),
            nullable to listOf("add an anyOf branch"),
            nulls to if (is31) listOf("remove type") else listOf("add an enum value", "remove enum"),
            untypedUnions to listOf("add a oneOf branch of another type"),
            subtypes + PARTS to listOf("remove allOf"),
            setOf(PARTS) to listOf("drop an allOf branch"),
            nullableReferences + mapped + objectReferences to listOf("remove \$ref"),
            (if (is31) setOf("$KEYWORDS/beside") else emptySet()) to listOf("remove \$ref"),
            objectLists to listOf("remove items"),
            setOf("Catalog/properties/byName") to listOf("remove additionalProperties"),
        )

    private fun response(is31: Boolean): List<Pair<Set<String>, List<String>>> =
        listOf(
            nullable + UNREAD to additions + "add enum" + "add minProperties" + "add type",
            nulls + nameless to additions,
            nameless + (if (is31) nulls else emptySet()) to listOf("add enum"),
            nulls + (nameless - NAMELESS_WITH_COUNT) to listOf("add minProperties"),
            namelessWithProperty to listOf("require a property"),
            setOf(NAMELESS_WITH_COUNT) to listOf("raise minProperties"),
            besideProperties to listOf("add additionalProperties"),
            // The mapping of its discriminator still names the branch.
            setOf("Shape") to listOf("drop a oneOf branch"),
            if (is31) {
                nullable + nulls + nameless + enums + UNREAD to listOf("add const")
            } else {
                nulls to listOf("drop null from the enum")
            },
        )

    /** The places by the name of the change, for the changes that pass anywhere else in [direction]. */
    fun of(
        version: String,
        direction: Direction,
    ): Map<String, Set<String>> {
        val is31 = version == "3.1"
        val groups = both() + if (direction == Direction.REQUEST) request(is31) else response(is31)
        return groups
            .flatMap { (places, mutations) -> mutations.flatMap { mutation -> places.map { mutation to it } } }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, places) -> places.toSet() }
    }
}
