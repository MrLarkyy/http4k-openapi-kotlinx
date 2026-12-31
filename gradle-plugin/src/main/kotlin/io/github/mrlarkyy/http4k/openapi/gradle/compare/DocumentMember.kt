package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * What a member of a document is, which decides what its own members mean: which of them can hold a reference (OpenAPI
 * gives a reference keyword no meaning in a value, such as an example or an extension) and which are keywords without a
 * meaning for a client.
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

    /** A link, whose `parameters` and `requestBody` are values. */
    LINK,

    /** The security requirements, whose elements name schemes. */
    SECURITY,

    /** The variables of a server by their names. */
    SERVER_VARIABLES,

    /** A server variable, whose `default` is what a client calls without a choice of its own. */
    SERVER_VARIABLE,

    /** Inside a value, where no key is a keyword. */
    VALUE,
    ;

    fun holds(key: String): Boolean =
        when (this) {
            OBJECT, COMPONENTS, SERVER_VARIABLE -> key == "links" || !RefResolver.holdsData(key)
            NAMES, CALLBACKS, LINKS, SECURITY, SERVER_VARIABLES -> true
            EXTENSIBLE_NAMES -> !key.startsWith("x-")
            LINK -> key == "\$ref"
            VALUE -> false
        }

    fun meaningless(key: String): Boolean =
        when (this) {
            OBJECT, COMPONENTS, LINK -> key in MEANINGLESS || key.startsWith("x-")
            SERVER_VARIABLE -> key != "default" && (key in MEANINGLESS || key.startsWith("x-"))
            EXTENSIBLE_NAMES -> key.startsWith("x-")
            NAMES, CALLBACKS, LINKS, SECURITY, SERVER_VARIABLES, VALUE -> false
        }

    /** What the member [key] is. */
    fun member(key: String): DocumentMember =
        when (this) {
            OBJECT, COMPONENTS, SERVER_VARIABLE -> keywordMember(key)
            LINK -> if (key == "parameters" || key == "requestBody") VALUE else keywordMember(key)
            NAMES, EXTENSIBLE_NAMES, SECURITY -> OBJECT
            CALLBACKS -> EXTENSIBLE_NAMES
            LINKS -> LINK
            SERVER_VARIABLES -> SERVER_VARIABLE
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
            "variables" -> SERVER_VARIABLES
            "mapping", "scopes", "dependentRequired", in RefResolver.NAME_MAPS -> NAMES
            else -> OBJECT
        }

    private companion object {
        private val MEANINGLESS =
            setOf(
                "info",
                "tags",
                "externalDocs",
                "summary",
                "description",
                "title",
                "deprecated",
                "example",
                "examples",
                "default",
            )
    }
}
