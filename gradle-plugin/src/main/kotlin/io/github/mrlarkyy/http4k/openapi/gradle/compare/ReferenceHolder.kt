package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * What a member of a document is where references are looked for. It decides which of its own members can hold one:
 * OpenAPI gives a reference keyword no meaning in a value, such as an example or an extension.
 */
internal enum class ReferenceHolder {
    /** A schema or another object whose keys are keywords. */
    OBJECT,

    /** The components, where every key of `responses` is a name. */
    COMPONENTS,

    /** A map by names. */
    NAMES,

    /** A map by names or expressions that takes extensions too: the responses of an operation, a callback. */
    EXTENSIBLE_NAMES,

    /** The callbacks by their names. */
    CALLBACKS,

    /** The links by their names. */
    LINKS,

    /** A link, whose `parameters` and `requestBody` are values. */
    LINK,
    ;

    fun holds(key: String): Boolean =
        when (this) {
            OBJECT, COMPONENTS -> key == "links" || !RefResolver.holdsData(key)
            NAMES, CALLBACKS, LINKS -> true
            EXTENSIBLE_NAMES -> !key.startsWith("x-")
            LINK -> key == "\$ref"
        }

    /** What the member [key] is. The elements of an array are each an [OBJECT]. */
    fun member(key: String): ReferenceHolder =
        when (this) {
            OBJECT, COMPONENTS -> keywordMember(key)
            CALLBACKS -> EXTENSIBLE_NAMES
            LINKS -> LINK
            NAMES, EXTENSIBLE_NAMES, LINK -> OBJECT
        }

    private fun keywordMember(keyword: String): ReferenceHolder =
        when (keyword) {
            "components" -> COMPONENTS
            "links" -> LINKS
            "callbacks" -> CALLBACKS
            "responses" -> if (this == COMPONENTS) NAMES else EXTENSIBLE_NAMES
            in RefResolver.NAME_MAPS -> NAMES
            else -> OBJECT
        }
}
