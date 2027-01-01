package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * What a member of a document is, which decides which of its own members can hold a reference: OpenAPI gives a reference
 * keyword no meaning in a value, such as an example or an extension.
 */
internal enum class DocumentMember {
    /** A schema or another object whose keys are keywords. */
    OBJECT,

    /** The components, where every key of `responses` is a name. */
    COMPONENTS,

    /** A map by names. */
    NAMES,

    /** A map by names or expressions that takes extensions too: the paths, the responses of an operation, a callback. */
    EXTENSIBLE_NAMES,

    /** The callbacks by their names. */
    CALLBACKS,

    /** The links by their names. */
    LINKS,

    /** A link, whose `parameters` and `requestBody` are values and whose `operationRef` refers to an operation. */
    LINK,

    /** The security requirements, whose elements name schemes. */
    SECURITY,

    /** Inside a value, where no key is a keyword. */
    VALUE,
    ;

    fun holds(key: String): Boolean =
        when (this) {
            OBJECT, COMPONENTS -> key == "links" || !RefResolver.holdsData(key)
            NAMES, CALLBACKS, LINKS, SECURITY -> true
            EXTENSIBLE_NAMES -> !key.startsWith("x-")
            LINK -> key == "\$ref" || key == OPERATION_REF
            VALUE -> false
        }

    /** What the member [key] is. */
    fun member(key: String): DocumentMember =
        when (this) {
            OBJECT, COMPONENTS -> keywordMember(key)
            LINK -> if (key == "parameters" || key == "requestBody") VALUE else keywordMember(key)
            NAMES, EXTENSIBLE_NAMES, SECURITY -> OBJECT
            CALLBACKS -> EXTENSIBLE_NAMES
            LINKS -> LINK
            VALUE -> VALUE
        }

    /** What each element is of an array that is this member. */
    fun element(): DocumentMember =
        when (this) {
            SECURITY -> NAMES
            VALUE -> VALUE
            else -> OBJECT
        }

    private fun keywordMember(keyword: String): DocumentMember =
        when (keyword) {
            "enum", "const" -> VALUE
            "components" -> COMPONENTS
            "links" -> LINKS
            "callbacks" -> CALLBACKS
            "paths" -> EXTENSIBLE_NAMES
            "responses" -> if (this == COMPONENTS) NAMES else EXTENSIBLE_NAMES
            "security" -> SECURITY
            "variables", "mapping", "scopes", "dependentRequired", in RefResolver.NAME_MAPS -> NAMES
            else -> OBJECT
        }

    internal companion object {
        /** The reference of a [LINK] to an operation, in this document or in another one. */
        const val OPERATION_REF: String = "operationRef"
    }
}
