package io.github.mrlarkyy.http4k.openapi.gradle.compare

/**
 * The parts of a document that the comparison opens. Only in these does it skip a member as one without a meaning for a
 * client; what it does not open is [WHOLE], where any difference counts, also one of a description. The same holds for
 * [UNMODELLED], below a schema keyword that it does not model, where it reads the references only while the keyword is
 * equal in both documents.
 */
internal enum class ComparedPart(
    /** The keywords without a meaning for a client, besides the extensions. */
    val meaningless: Set<String> = emptySet(),
    /** What every member is, when the keys are names. */
    private val named: ComparedPart? = null,
    /** What every element is, when the part is an array. */
    private val listed: ComparedPart? = null,
    private val extensible: Boolean = named == null && listed == null,
) {
    /** Compared by equality only, or not at all. */
    WHOLE(extensible = false),

    /** What is below a schema keyword that the comparison does not model; so are all its members and elements. */
    UNMODELLED(extensible = false),

    DOCUMENT(setOf("info", "tags", "externalDocs")),
    COMPONENTS(setOf("examples")),
    PATH_ITEM(setOf("summary", "description")),
    OPERATION(setOf("tags", "summary", "description", "externalDocs", "deprecated")),
    PARAMETER(setOf("description", "deprecated", "example", "examples")),
    REQUEST_BODY(setOf("description")),
    RESPONSE(setOf("summary", "description")),
    MEDIA_TYPE(setOf("example", "examples")),
    SCHEMA(setOf("description", "example", "examples", "title", "default", "deprecated", "externalDocs")),
    SERVER(setOf("description")),
    SECURITY_SCHEME(setOf("description", "deprecated")),

    PATHS(named = PATH_ITEM, extensible = true),
    PATH_ITEMS(named = PATH_ITEM),
    OPERATIONS(named = OPERATION),
    PARAMETERS_BY_NAME(named = PARAMETER),
    REQUEST_BODIES(named = REQUEST_BODY),
    RESPONSES_BY_STATUS(named = RESPONSE, extensible = true),
    RESPONSES_BY_NAME(named = RESPONSE),
    MEDIA_TYPES(named = MEDIA_TYPE),
    SCHEMAS(named = SCHEMA),
    SECURITY_SCHEMES(named = SECURITY_SCHEME),

    PARAMETERS(listed = PARAMETER),
    SERVERS(listed = SERVER),
    BRANCHES(listed = SCHEMA),
    ;

    fun isMeaningless(key: String): Boolean = key in meaningless || (extensible && key.startsWith("x-"))

    /** What the member [key] is. */
    fun member(key: String): ComparedPart =
        named ?: when (this) {
            DOCUMENT -> documentMember(key)
            COMPONENTS -> componentsMember(key)
            PATH_ITEM -> pathItemMember(key)
            OPERATION -> operationMember(key)
            PARAMETER, MEDIA_TYPE -> contentMember(key)
            REQUEST_BODY, RESPONSE -> if (key == "content") MEDIA_TYPES else WHOLE
            SCHEMA -> schemaMember(key)
            UNMODELLED -> UNMODELLED
            else -> WHOLE
        }

    /** What the member [key] is; `null` for one without a meaning for a client. */
    fun meaningful(key: String): ComparedPart? = if (isMeaningless(key)) null else member(key)

    /** What each element is of an array that is this part. */
    fun element(): ComparedPart = listed ?: if (this == UNMODELLED) UNMODELLED else WHOLE

    private fun documentMember(key: String): ComparedPart =
        when (key) {
            "paths" -> PATHS
            "components" -> COMPONENTS
            "servers" -> SERVERS
            else -> WHOLE
        }

    private fun componentsMember(key: String): ComparedPart =
        when (key) {
            "schemas" -> SCHEMAS
            "parameters" -> PARAMETERS_BY_NAME
            "requestBodies" -> REQUEST_BODIES
            "responses" -> RESPONSES_BY_NAME
            "mediaTypes" -> MEDIA_TYPES
            "pathItems" -> PATH_ITEMS
            "securitySchemes" -> SECURITY_SCHEMES
            else -> WHOLE
        }

    private fun pathItemMember(key: String): ComparedPart =
        when (key) {
            in DocumentSide.METHODS -> OPERATION
            "additionalOperations" -> OPERATIONS
            "parameters" -> PARAMETERS
            "servers" -> SERVERS
            else -> WHOLE
        }

    private fun operationMember(key: String): ComparedPart =
        when (key) {
            "parameters" -> PARAMETERS
            "requestBody" -> REQUEST_BODY
            "responses" -> RESPONSES_BY_STATUS
            "servers" -> SERVERS
            else -> WHOLE
        }

    private fun contentMember(key: String): ComparedPart =
        when (key) {
            "schema" -> SCHEMA
            "content" -> if (this == PARAMETER) MEDIA_TYPES else WHOLE
            "itemSchema" -> if (this == MEDIA_TYPE) SCHEMA else WHOLE
            else -> WHOLE
        }

    // Not `UNMODELLED` for a discriminator: the comparison reads no reference in it.
    private fun schemaMember(key: String): ComparedPart =
        when (key) {
            "items", "additionalProperties" -> SCHEMA
            "properties" -> SCHEMAS
            "oneOf", "anyOf", "allOf" -> BRANCHES
            "discriminator" -> WHOLE
            else -> UNMODELLED
        }
}
