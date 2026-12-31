package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * How a [SchemaShape] was written, where that does not change what the schema accepts by itself but matters to one around
 * it or to the report. All instances are equal, so that shapes with one meaning stay equal.
 */
internal data class WrittenSchema(
    /** Whether an OpenAPI 3.0 schema accepts null by `nullable` without listing it in its `enum`. */
    val unlistedNull: Boolean = false,
    /** Whether null is accepted besides what the rest of the schema accepts, as "this or null" says. */
    val orNull: Boolean = false,
    /** Whether null is accepted exactly when the rest of the schema does not accept it, as a `oneOf` of the two says. */
    val eitherNull: Boolean = false,
    /** Whether `type` and `enum` accept null; `null` without them. */
    val valueNull: Boolean? = null,
    /** How many branches for null alone the `oneOf` has, which the shape leaves out. */
    val oneOfNulls: Int = 0,
    /** Whether the `anyOf` has a branch for null alone, which the shape leaves out. */
    val anyOfNull: Boolean = false,
    /** What a schema says of null whose references are joined into it; `null` for any other. */
    val joinedNull: NullAcceptance.Rule? = null,
    /** Whether `items` accepts everything, which the shape leaves out. */
    val anyItems: Boolean = false,
    /** Whether `additionalProperties` accepts everything, which the shape leaves out. */
    val anyProperties: Boolean = false,
    /** The `allOf` of one member that the schema stands for; `null` when it was not written as one. */
    val onlyMemberOf: SchemaShape? = null,
) {
    /**
     * This schema as the only other branch of a union with null: of an `anyOf` when [orNull], of a `oneOf` around that
     * or alone when [eitherNull]. A `oneOf` of null and a `oneOf` of null accepts null exactly when the schema inside
     * does, so two of them cancel out.
     */
    fun besideNull(
        orNull: Boolean,
        eitherNull: Boolean,
    ): WrittenSchema =
        copy(
            orNull = this.orNull || orNull,
            eitherNull = (this.eitherNull && !orNull) != eitherNull,
        )

    override fun equals(other: Any?): Boolean = other is WrittenSchema

    override fun hashCode(): Int = 0
}
