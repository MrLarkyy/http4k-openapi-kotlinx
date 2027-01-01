package io.github.mrlarkyy.http4k.openapi.gradle.compare

/** Where the two schemas of one comparison are, [was] in the baseline and [now] in the current document. */
internal class SchemaPlaces(
    val was: SchemaPlace,
    val now: SchemaPlace,
) {
    /** Where the [keyword] is in the current document, or where it was in the baseline. */
    fun keyword(keyword: String): String = now.keyword(keyword) ?: before(keyword)

    /** Where the [keyword] was in the baseline, or where it is in the current document. */
    fun before(keyword: String): String = was.keyword(keyword) ?: now.keyword(keyword) ?: "${now.inner}/${SchemaPlace.escaped(keyword)}"
}
